package io.github.daisukikaffuchino.hoshimi

import android.app.Activity
import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Bundle
import android.webkit.WebView
import dagger.hilt.android.HiltAndroidApp
import io.github.daisukikaffuchino.hoshimi.data.prefs.BrowserPreferences
import io.github.daisukikaffuchino.hoshimi.routing.RoutingFastPrefsCache
import io.github.daisukikaffuchino.hoshimi.settings.AppNightModeHelper
import io.github.daisukikaffuchino.hoshimi.tabs.IncognitoProfileManager
import io.github.daisukikaffuchino.hoshimi.ui.NipponThemeColors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltAndroidApp
class HoshimiApplication : Application() {

    @Inject
    lateinit var preferences: BrowserPreferences

    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onCreate() {
        super.onCreate()
        registerActivityLifecycleCallbacks(object : DefaultActivityLifecycleCallbacks {
            override fun onActivityPreCreated(activity: Activity, savedInstanceState: Bundle?) {
                NipponThemeColors.applyToActivity(activity)
            }
        })
        createNotificationChannels()
        // Delete any stale incognito WebView Profile on the UI thread before any Activity opens one
        // (short-circuits on a SharedPreferences dirty flag to avoid pre-warming Chromium unnecessarily).
        runCatching { IncognitoProfileManager.createDefault(this).deleteStaleProfileIfNeeded() }
        appScope.launch {
            var didInitialSync = false
            preferences.settingsFlow.collect { snapshot ->
                RoutingFastPrefsCache.save(
                    context = this@HoshimiApplication,
                    disableCustomTabs = snapshot.disableCustomTabs,
                    defaultSearchEngineUrl = snapshot.defaultSearchEngineUrl
                )
                if (!didInitialSync) {
                    didInitialSync = true
                    NipponThemeColors.saveCachedId(this@HoshimiApplication, snapshot.themeColorId)
                    AppNightModeHelper.apply(this@HoshimiApplication, snapshot.nightMode)
                    WebView.setWebContentsDebuggingEnabled(snapshot.webDebuggingEnabled)
                }
            }
        }
    }

    private fun createNotificationChannels() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        val channels = listOf(
            NotificationChannel(
                CHANNEL_DOWNLOADS,
                getString(R.string.channel_downloads_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.channel_downloads_desc)
            },
            NotificationChannel(
                CHANNEL_READ_ALOUD,
                getString(R.string.channel_read_aloud_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.channel_read_aloud_desc)
            },
            NotificationChannel(
                CHANNEL_ALERTS,
                getString(R.string.channel_alerts_name),
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = getString(R.string.channel_alerts_desc)
            }
        )
        manager.createNotificationChannels(channels)
    }

    companion object {
        const val CHANNEL_DOWNLOADS = "hoshimi_downloads"
        const val CHANNEL_READ_ALOUD = "hoshimi_read_aloud"
        const val CHANNEL_ALERTS = "hoshimi_alerts"
    }
}

private interface DefaultActivityLifecycleCallbacks : Application.ActivityLifecycleCallbacks {
    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
    override fun onActivityStarted(activity: Activity) = Unit
    override fun onActivityResumed(activity: Activity) = Unit
    override fun onActivityPaused(activity: Activity) = Unit
    override fun onActivityStopped(activity: Activity) = Unit
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
    override fun onActivityDestroyed(activity: Activity) = Unit
}

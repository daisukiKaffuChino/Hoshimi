package io.github.daisukikaffuchino.hoshimi.ui

import android.app.Activity
import android.content.res.Configuration
import android.graphics.Color
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat

fun Activity.isNightModeActive(): Boolean =
    (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
        Configuration.UI_MODE_NIGHT_YES

fun Activity.syncEdgeToEdgeSystemBars(
    lightStatusBars: Boolean = !isNightModeActive(),
    lightNavigationBars: Boolean = !isNightModeActive()
) {
    val controller = WindowCompat.getInsetsController(window, window.decorView)
    controller.isAppearanceLightStatusBars = lightStatusBars
    controller.isAppearanceLightNavigationBars = lightNavigationBars
}

fun ComponentActivity.enableEdgeToEdgeAndSyncBars(
    lightStatusBars: Boolean = !isNightModeActive(),
    lightNavigationBars: Boolean = !isNightModeActive()
) {
    enableEdgeToEdge(
        statusBarStyle = transparentBarStyle(lightBar = lightStatusBars),
        navigationBarStyle = transparentBarStyle(lightBar = lightNavigationBars)
    )
}

private fun transparentBarStyle(lightBar: Boolean): SystemBarStyle =
    if (lightBar) {
        SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
    } else {
        SystemBarStyle.dark(Color.TRANSPARENT)
    }

/**
 * Applies system-bar/cutout/optional-IME insets relative to the initial XML padding of
 * [headerView] (top) and [contentView] (left, right, bottom). If [headerView] is null,
 * the top inset is applied to [contentView] as well.
 */
fun View.applySystemBarInsets(
    headerView: View? = null,
    contentView: View = this,
    includeIme: Boolean = false
) {
    val baseHeaderTop = headerView?.paddingTop ?: 0
    val baseHeaderLeft = headerView?.paddingLeft ?: 0
    val baseHeaderRight = headerView?.paddingRight ?: 0
    val baseHeaderBottom = headerView?.paddingBottom ?: 0
    val baseContentLeft = contentView.paddingLeft
    val baseContentTop = contentView.paddingTop
    val baseContentRight = contentView.paddingRight
    val baseContentBottom = contentView.paddingBottom
    val typeMask = WindowInsetsCompat.Type.systemBars() or
        WindowInsetsCompat.Type.displayCutout() or
        (if (includeIme) WindowInsetsCompat.Type.ime() else 0)

    ViewCompat.setOnApplyWindowInsetsListener(this) { _, insets ->
        val bars = insets.getInsets(typeMask)
        if (headerView != null) {
            headerView.setPadding(
                baseHeaderLeft,
                baseHeaderTop + bars.top,
                baseHeaderRight,
                baseHeaderBottom
            )
            contentView.setPadding(
                baseContentLeft + bars.left,
                baseContentTop,
                baseContentRight + bars.right,
                baseContentBottom + bars.bottom
            )
        } else {
            contentView.setPadding(
                baseContentLeft + bars.left,
                baseContentTop + bars.top,
                baseContentRight + bars.right,
                baseContentBottom + bars.bottom
            )
        }
        insets
    }
    ViewCompat.requestApplyInsets(this)
}

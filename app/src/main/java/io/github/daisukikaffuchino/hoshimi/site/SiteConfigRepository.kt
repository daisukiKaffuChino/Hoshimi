package io.github.daisukikaffuchino.hoshimi.site

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.daisukikaffuchino.hoshimi.data.db.dao.SiteConfDao
import io.github.daisukikaffuchino.hoshimi.data.db.entity.SiteConfEntity
import io.github.daisukikaffuchino.hoshimi.data.model.SiteConfig
import io.github.daisukikaffuchino.hoshimi.data.prefs.BrowserSettingsSnapshot
import io.github.daisukikaffuchino.hoshimi.network.NetworkStateHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * In-memory reactive mirror of the Room `conf` table so per-site configuration lookups on
 * WebView callbacks execute lock-free in O(1) without blocking the UI/JS thread.
 */
@Singleton
class SiteConfigRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val siteConfDao: SiteConfDao
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _configsByDomain = MutableStateFlow<Map<String, SiteConfig>>(emptyMap())
    val configsByDomain: StateFlow<Map<String, SiteConfig>> = _configsByDomain.asStateFlow()

    init {
        scope.launch {
            siteConfDao.observeAll().collect { rows ->
                val mapped = LinkedHashMap<String, SiteConfig>(rows.size)
                rows.forEach { entity ->
                    runCatching { SiteConfig.fromJson(entity.data) }
                        .onSuccess { mapped[entity.domain.lowercase()] = it }
                }
                _configsByDomain.value = mapped
            }
        }
    }

    fun getOverrideSync(domain: String?): SiteConfig? {
        if (domain.isNullOrBlank()) return null
        return _configsByDomain.value[domain.lowercase()]
    }

    fun resolveForUrl(url: String?, global: BrowserSettingsSnapshot): EffectiveSiteConfig {
        val domain = SiteSettingsResolver.extractDomain(url).orEmpty()
        val override = if (domain.isNotEmpty()) getOverrideSync(domain) else null
        return SiteSettingsResolver.resolve(
            domain = domain,
            global = global,
            override = override,
            isWifiConnected = NetworkStateHelper.isWifiConnected(context)
        )
    }

    suspend fun saveOverride(domain: String, config: SiteConfig) {
        val normalized = domain.trim().lowercase()
        if (normalized.isEmpty()) return
        withContext(Dispatchers.IO) {
            siteConfDao.upsert(SiteConfEntity(domain = normalized, data = config.toJson()))
        }
    }

    suspend fun clearOverride(domain: String) {
        val normalized = domain.trim().lowercase()
        if (normalized.isEmpty()) return
        withContext(Dispatchers.IO) {
            siteConfDao.deleteByDomain(normalized)
        }
    }
}

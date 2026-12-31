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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * In-memory reactive mirror of the Room `conf` table so per-site configuration lookups on
 * WebView callbacks execute lock-free in O(1) without blocking the UI/JS thread.
 *
 * Writes are serialized with [writeMutex] so rapid or concurrent updates across fields
 * never overwrite each other.
 */
@Singleton
class SiteConfigRepository internal constructor(
    private val siteConfDao: SiteConfDao,
    private val isWifiConnectedProvider: () -> Boolean,
    observeOnInit: Boolean
) {
    @Inject
    constructor(
        @ApplicationContext context: Context,
        siteConfDao: SiteConfDao
    ) : this(
        siteConfDao = siteConfDao,
        isWifiConnectedProvider = { NetworkStateHelper.isWifiConnected(context) },
        observeOnInit = true
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val writeMutex = Mutex()
    private val _configsByDomain = MutableStateFlow<Map<String, SiteConfig>>(emptyMap())
    val configsByDomain: StateFlow<Map<String, SiteConfig>> = _configsByDomain.asStateFlow()

    init {
        if (observeOnInit) {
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
            isWifiConnected = isWifiConnectedProvider()
        )
    }

    suspend fun updateOverride(
        domain: String,
        transform: (SiteConfig?) -> SiteConfig
    ): SiteConfig? {
        val normalized = domain.trim().lowercase()
        if (normalized.isEmpty()) return null
        return withContext(Dispatchers.IO) {
            writeMutex.withLock {
                val existing = siteConfDao.getByDomain(normalized)
                    ?.let { runCatching { SiteConfig.fromJson(it.data) }.getOrNull() }
                    ?: _configsByDomain.value[normalized]
                val updated = transform(existing)
                siteConfDao.upsert(SiteConfEntity(domain = normalized, data = updated.toJson()))
                _configsByDomain.value = _configsByDomain.value + (normalized to updated)
                updated
            }
        }
    }

    suspend fun saveOverride(domain: String, config: SiteConfig) {
        val normalized = domain.trim().lowercase()
        if (normalized.isEmpty()) return
        withContext(Dispatchers.IO) {
            writeMutex.withLock {
                siteConfDao.upsert(SiteConfEntity(domain = normalized, data = config.toJson()))
                _configsByDomain.value = _configsByDomain.value + (normalized to config)
            }
        }
    }

    suspend fun clearOverride(domain: String) {
        val normalized = domain.trim().lowercase()
        if (normalized.isEmpty()) return
        withContext(Dispatchers.IO) {
            writeMutex.withLock {
                siteConfDao.deleteByDomain(normalized)
                _configsByDomain.value = _configsByDomain.value - normalized
            }
        }
    }
}

package io.github.daisukikaffuchino.hoshimi.settings

import android.webkit.CookieManager
import android.webkit.WebStorage
import io.github.daisukikaffuchino.hoshimi.cache.FaviconCache
import io.github.daisukikaffuchino.hoshimi.data.db.dao.HistoryDao
import io.github.daisukikaffuchino.hoshimi.data.db.dao.PasswordDao
import io.github.daisukikaffuchino.hoshimi.data.prefs.BrowserSettingsSnapshot
import io.github.daisukikaffuchino.hoshimi.search.SearchHistoryStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

enum class ClearTimeRange {
    LAST_HOUR,
    TODAY,
    TODAY_AND_YESTERDAY,
    LAST_7_DAYS,
    ALL_TIME;

    fun computeSinceEpochMs(
        nowMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): Long? = when (this) {
        LAST_HOUR -> nowMs - 3_600_000L
        TODAY -> Instant.ofEpochMilli(nowMs)
            .atZone(zoneId)
            .toLocalDate()
            .atStartOfDay(zoneId)
            .toInstant()
            .toEpochMilli()
        TODAY_AND_YESTERDAY -> Instant.ofEpochMilli(nowMs)
            .atZone(zoneId)
            .toLocalDate()
            .minusDays(1)
            .atStartOfDay(zoneId)
            .toInstant()
            .toEpochMilli()
        LAST_7_DAYS -> nowMs - 7L * 86_400_000L
        ALL_TIME -> null
    }
}

/**
 * Cleans selected browser data buckets (cache, cookies, site storage, history, search history,
 * site icons, saved passwords) with optional time-range filtering for history buckets.
 */
@Singleton
class BrowserDataCleaner @Inject constructor(
    private val historyDao: HistoryDao,
    private val passwordDao: PasswordDao,
    private val faviconCache: FaviconCache,
    private val searchHistoryStore: SearchHistoryStore
) {
    suspend fun clear(
        mask: Int,
        timeRange: ClearTimeRange = ClearTimeRange.ALL_TIME,
        onClearWebViewCache: () -> Unit = {}
    ) {
        if (mask == 0) return
        val sinceMs = timeRange.computeSinceEpochMs()
        if ((mask and BrowserSettingsSnapshot.CLEAR_CACHE) != 0) {
            withContext(Dispatchers.Main) {
                runCatching { onClearWebViewCache() }
            }
        }
        if ((mask and BrowserSettingsSnapshot.CLEAR_FAVICONS) != 0) {
            withContext(Dispatchers.IO) {
                runCatching { faviconCache.clearAll() }
            }
        }
        if ((mask and BrowserSettingsSnapshot.CLEAR_COOKIES) != 0) {
            withContext(Dispatchers.Main) {
                runCatching {
                    val cm = CookieManager.getInstance()
                    cm.removeAllCookies { runCatching { cm.flush() } }
                }
            }
        }
        if ((mask and BrowserSettingsSnapshot.CLEAR_STORAGE) != 0) {
            withContext(Dispatchers.Main) {
                runCatching { WebStorage.getInstance().deleteAllData() }
            }
        }
        if ((mask and BrowserSettingsSnapshot.CLEAR_HISTORY) != 0) {
            withContext(Dispatchers.IO) {
                if (sinceMs == null) historyDao.clearAll() else historyDao.deleteSince(sinceMs)
            }
        }
        if ((mask and BrowserSettingsSnapshot.CLEAR_SEARCH_HISTORY) != 0) {
            withContext(Dispatchers.IO) {
                if (sinceMs == null) searchHistoryStore.clearAll() else searchHistoryStore.clearSince(sinceMs)
            }
        }
        if ((mask and BrowserSettingsSnapshot.CLEAR_PASSWORDS) != 0) {
            withContext(Dispatchers.IO) { passwordDao.clearAll() }
        }
    }
}

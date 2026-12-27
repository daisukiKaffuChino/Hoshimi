package io.github.daisukikaffuchino.hoshimi.settings

import android.webkit.CookieManager
import android.webkit.WebStorage
import io.github.daisukikaffuchino.hoshimi.cache.FaviconCache
import io.github.daisukikaffuchino.hoshimi.data.db.dao.HistoryDao
import io.github.daisukikaffuchino.hoshimi.data.db.dao.PasswordDao
import io.github.daisukikaffuchino.hoshimi.data.prefs.BrowserSettingsSnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Cleans selected browser data buckets (cache, cookies, site storage, history, saved passwords).
 */
@Singleton
class BrowserDataCleaner @Inject constructor(
    private val historyDao: HistoryDao,
    private val passwordDao: PasswordDao,
    private val faviconCache: FaviconCache
) {
    suspend fun clear(mask: Int, onClearWebViewCache: () -> Unit = {}) {
        if (mask == 0) return
        if ((mask and BrowserSettingsSnapshot.CLEAR_CACHE) != 0) {
            withContext(Dispatchers.Main) {
                runCatching { onClearWebViewCache() }
            }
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
            withContext(Dispatchers.IO) { historyDao.clearAll() }
        }
        if ((mask and BrowserSettingsSnapshot.CLEAR_PASSWORDS) != 0) {
            withContext(Dispatchers.IO) { passwordDao.clearAll() }
        }
    }
}

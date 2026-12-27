package io.github.daisukikaffuchino.hoshimi.tabs

import android.content.Context
import android.os.Bundle
import android.os.Parcel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.FileOutputStream
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Persists and restores WebView `saveState(Bundle)` blobs in `files/tabs/<tabId>.state`
 * for frozen normal tabs (and `cacheDir/incognito_tabs/` for transient frozen incognito tabs,
 * immediately purged when the incognito tab or profile closes).
 */
@Singleton
class TabStateStorage @Inject constructor(
    @ApplicationContext context: Context
) {
    private val persistentDir = File(context.filesDir, "tabs")
    private val incognitoTempDir = File(context.cacheDir, "incognito_tabs")

    fun saveBundle(tabId: String, bundle: Bundle, isIncognito: Boolean): String? {
        val dir = if (isIncognito) incognitoTempDir else persistentDir
        if (!dir.exists() && !dir.mkdirs()) return null
        val target = File(dir, "${sanitizeId(tabId)}.state")
        val tmp = File(dir, "${sanitizeId(tabId)}.state.tmp")

        val parcel = Parcel.obtain()
        return try {
            bundle.writeToParcel(parcel, 0)
            val bytes = parcel.marshall()
            FileOutputStream(tmp).use { out ->
                out.write(bytes)
                out.fd.sync()
            }
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
            target.absolutePath
        } catch (_: Throwable) {
            runCatching { tmp.delete() }
            null
        } finally {
            parcel.recycle()
        }
    }

    fun readBundle(stateFilePath: String?): Bundle? {
        if (stateFilePath.isNullOrBlank()) return null
        val file = File(stateFilePath)
        if (!file.isFile || file.length() <= 0L) return null

        val parcel = Parcel.obtain()
        return try {
            val bytes = file.readBytes()
            parcel.unmarshall(bytes, 0, bytes.size)
            parcel.setDataPosition(0)
            val bundle = Bundle()
            bundle.readFromParcel(parcel)
            bundle
        } catch (_: Throwable) {
            null
        } finally {
            parcel.recycle()
        }
    }

    fun deleteState(stateFilePath: String?) {
        if (stateFilePath.isNullOrBlank()) return
        runCatching { File(stateFilePath).delete() }
    }

    fun purgeAllIncognitoStates() {
        runCatching {
            incognitoTempDir.listFiles()?.forEach { it.delete() }
        }
    }

    fun pruneOrphanPersistentStates(activeTabIds: Set<String>) {
        val validNames = activeTabIds.mapTo(HashSet()) { "${sanitizeId(it)}.state" }
        runCatching {
            persistentDir.listFiles()?.forEach { file ->
                if (file.name !in validNames) {
                    file.delete()
                }
            }
        }
    }

    private fun sanitizeId(id: String): String =
        id.replace(Regex("[^a-zA-Z0-9_-]"), "_")
}

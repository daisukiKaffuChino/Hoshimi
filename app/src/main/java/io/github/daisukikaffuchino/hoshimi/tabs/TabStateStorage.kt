package io.github.daisukikaffuchino.hoshimi.tabs

import android.content.Context
import android.os.Bundle
import android.os.Parcel
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.daisukikaffuchino.hoshimi.util.writeAtomicBytes
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Persists and restores WebView `saveState(Bundle)` blobs in `files/tabs/<tabId>.state`
 * strictly for normal tabs. Frozen incognito tabs reside exclusively in memory inside
 * [TabManager] and never touch disk.
 */
@Singleton
class TabStateStorage @Inject constructor(
    @ApplicationContext context: Context
) {
    private val persistentDir = File(context.filesDir, "tabs")

    fun saveBundle(tabId: String, bundle: Bundle): String? {
        val target = File(persistentDir, "${sanitizeId(tabId)}.state")

        val parcel = Parcel.obtain()
        return try {
            bundle.writeToParcel(parcel, 0)
            target.writeAtomicBytes(parcel.marshall())
            target.absolutePath
        } catch (_: Throwable) {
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

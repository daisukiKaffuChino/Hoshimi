package io.github.daisukikaffuchino.hoshimi.download

import android.content.Context
import android.net.Uri
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.daisukikaffuchino.hoshimi.bridge.BridgeBootstrapScript
import io.github.daisukikaffuchino.hoshimi.bridge.BridgeGrant
import io.github.daisukikaffuchino.hoshimi.bridge.BridgeTokenRegistry
import io.github.daisukikaffuchino.hoshimi.data.db.dao.DownloadDao
import io.github.daisukikaffuchino.hoshimi.data.db.entity.DownloadTaskEntity
import io.github.daisukikaffuchino.hoshimi.data.prefs.BrowserPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.OutputStream
import java.util.Base64
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Handles `blob:` URL downloads that OkHttp cannot fetch directly.
 *
 * Injects a closure-isolated chunked `fetch(blobUrl)` + `FileReader` script authenticated with a
 * one-time 128-bit token (`BridgePermissions.BLOB_DOWNLOAD`). Chunks (512 KB each) stream into
 * MediaStore / SAF storage without peak cross-bridge memory spikes, then register in Room `tasks`.
 */
@Singleton
class BlobDownloadController @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val storageManager: DownloadStorageManager,
    private val downloadDao: DownloadDao,
    private val preferences: BrowserPreferences
) {
    private class ActiveBlobSession(
        val sessionId: String,
        val token: String,
        val tabId: String?,
        val fileName: String,
        val initialMimeType: String,
        val targetUri: Uri,
        val isMediaStorePending: Boolean,
        val outputStream: OutputStream,
        var totalBytes: Long = 0L
    )

    private val sessions = ConcurrentHashMap<String, ActiveBlobSession>()

    suspend fun startSession(
        token: String,
        blobUrl: String,
        fileName: String,
        mimeType: String,
        tabId: String? = null
    ): Pair<String, String> = withContext(Dispatchers.IO) {
        val sessionId = "blob-${UUID.randomUUID()}"
        val safeMime = mimeType.ifBlank { "application/octet-stream" }
        val safeName = ChunkPlanner.resolveFileName(blobUrl, null, safeMime)
            .let { if (fileName.isNotBlank()) fileName else it }
        val safTree = preferences.settingsFlow.first().downloadTreeUri.takeIf { it.isNotBlank() }

        val (uri, isMediaStore) = storageManager.createDirectMediaStoreOrSafUri(
            fileName = safeName,
            mimeType = safeMime,
            safTreeUriString = safTree
        )
        val out = requireNotNull(context.contentResolver.openOutputStream(uri, "w")) {
            "Unable to open OutputStream for blob target $uri"
        }
        sessions[sessionId] = ActiveBlobSession(
            sessionId = sessionId,
            token = token,
            tabId = tabId,
            fileName = safeName,
            initialMimeType = safeMime,
            targetUri = uri,
            isMediaStorePending = isMediaStore,
            outputStream = out
        )
        sessionId to buildFetchScript(
            token = token,
            sessionId = sessionId,
            blobUrl = blobUrl
        )
    }

    fun appendBase64Chunk(sessionId: String, token: String, base64Data: String): Boolean {
        val session = sessions[sessionId] ?: return false
        if (session.token != token) return false
        return synchronized(session) {
            runCatching {
                val bytes = Base64.getDecoder().decode(base64Data)
                session.outputStream.write(bytes)
                session.totalBytes += bytes.size
                true
            }.getOrDefault(false)
        }
    }

    suspend fun finishSession(
        sessionId: String,
        grant: BridgeGrant,
        reportedMimeType: String,
        tokenRegistry: BridgeTokenRegistry
    ): Long? = withContext(Dispatchers.IO) {
        val session = sessions[sessionId] ?: return@withContext null
        if (session.token != grant.token) return@withContext null
        if (!sessions.remove(sessionId, session)) return@withContext null
        tokenRegistry.revokeToken(grant.token)

        val totalBytes = synchronized(session) {
            runCatching { session.outputStream.flush() }
            runCatching { session.outputStream.close() }
            session.totalBytes
        }
        if (session.isMediaStorePending) {
            storageManager.markMediaStoreCompleted(session.targetUri)
        }
        val finalMime = reportedMimeType.ifBlank { session.initialMimeType }
        val now = System.currentTimeMillis()
        downloadDao.insertTask(
            DownloadTaskEntity(
                name = session.fileName,
                url = "blob://saved/${session.fileName}",
                mimetype = finalMime,
                fileUri = session.targetUri.toString(),
                downloadedSize = totalBytes,
                totalSize = totalBytes,
                chunks = 1,
                state = DownloadState.COMPLETED,
                createdAt = now,
                updatedAt = now
            )
        )
    }

    fun abortSession(
        sessionId: String,
        grant: BridgeGrant,
        tokenRegistry: BridgeTokenRegistry
    ) {
        val session = sessions[sessionId] ?: return
        if (session.token != grant.token) return
        if (!sessions.remove(sessionId, session)) return
        tokenRegistry.revokeToken(grant.token)
        synchronized(session) {
            runCatching { session.outputStream.close() }
        }
        storageManager.deleteArtifacts(session.targetUri.toString(), null)
    }

    fun abortSessionsForTab(tabId: String, tokenRegistry: BridgeTokenRegistry) {
        val matches = sessions.values.filter { it.tabId == tabId }
        for (session in matches) {
            if (sessions.remove(session.sessionId, session)) {
                tokenRegistry.revokeToken(session.token)
                synchronized(session) {
                    runCatching { session.outputStream.close() }
                }
                storageManager.deleteArtifacts(session.targetUri.toString(), null)
            }
        }
    }

    fun abortAllSessions(tokenRegistry: BridgeTokenRegistry) {
        val all = sessions.values.toList()
        for (session in all) {
            if (sessions.remove(session.sessionId, session)) {
                tokenRegistry.revokeToken(session.token)
                synchronized(session) {
                    runCatching { session.outputStream.close() }
                }
                storageManager.deleteArtifacts(session.targetUri.toString(), null)
            }
        }
    }

    companion object {
        const val SLICE_BYTES = 512 * 1024 // 512 KB per bridge slice

        fun buildFetchScript(
            token: String,
            sessionId: String,
            blobUrl: String,
            sliceBytes: Int = SLICE_BYTES
        ): String {
            val qToken = BridgeBootstrapScript.quoteJs(token)
            val qSession = BridgeBootstrapScript.quoteJs(sessionId)
            val qUrl = BridgeBootstrapScript.quoteJs(blobUrl)
            val nativeName = BridgeBootstrapScript.NATIVE_INTERFACE_NAME

            return """
                (function(hToken, hSession, hUrl, hSlice) {
                  'use strict';
                  const nativeBridge = window.$nativeName;
                  if (!nativeBridge || typeof nativeBridge.send !== 'function') return;

                  function post(action, params) {
                    nativeBridge.send(hToken, JSON.stringify({ id: '', action: action, params: params }));
                  }

                  fetch(hUrl).then(function(resp) {
                    return resp.blob();
                  }).then(function(blob) {
                    let offset = 0;
                    function readNext() {
                      if (offset >= blob.size) {
                        post('blob.finish', { sessionId: hSession, mimeType: blob.type || '' });
                        return;
                      }
                      const slice = blob.slice(offset, offset + hSlice);
                      const reader = new FileReader();
                      reader.onloadend = function() {
                        const result = typeof reader.result === 'string' ? reader.result : '';
                        const comma = result.indexOf(',');
                        const b64 = comma >= 0 ? result.slice(comma + 1) : '';
                        if (b64.length > 0) {
                          post('blob.chunk', { sessionId: hSession, data: b64 });
                        }
                        offset += hSlice;
                        readNext();
                      };
                      reader.onerror = function() {
                        post('blob.error', { sessionId: hSession, message: 'FileReader failed' });
                      };
                      reader.readAsDataURL(slice);
                    }
                    readNext();
                  }).catch(function(err) {
                    post('blob.error', { sessionId: hSession, message: String(err && err.message || err) });
                  });
                })($qToken, $qSession, $qUrl, $sliceBytes);
            """.trimIndent()
        }
    }
}

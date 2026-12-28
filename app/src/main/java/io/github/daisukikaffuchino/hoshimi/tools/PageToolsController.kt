package io.github.daisukikaffuchino.hoshimi.tools

import android.content.Context
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.print.PrintAttributes
import android.print.PrintManager
import android.webkit.WebView
import org.json.JSONTokener
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Page tools suite:
 * - MHT offline archive saving (`WebView.saveWebArchive` -> SAF Uri)
 * - System Print / Save as PDF (`PrintManager` / `PdfDocument`)
 * - Free text selection unlocking (`enableFreeSelect`)
 */
@Singleton
class PageToolsController @Inject constructor() {
    fun sanitizeFileBase(title: String, fallback: String): String =
        title.ifBlank { fallback }
            .replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_")
            .trim()
            .ifBlank { fallback }
            .take(48)

    fun printOrSavePdf(context: Context, webView: WebView, title: String): Boolean {
        val printManager = context.getSystemService(PrintManager::class.java) ?: return false
        val jobName = sanitizeFileBase(title, "Hoshimi Page")
        return runCatching {
            val adapter = webView.createPrintDocumentAdapter(jobName)
            printManager.print(jobName, adapter, PrintAttributes.Builder().build())
            true
        }.getOrDefault(false)
    }

    /**
     * Renders [webView] pages into an A4 PDF document on the main thread and writes the bytes
     * to [targetUri] on a background thread.
     */
    fun saveWebViewAsPdfToUri(
        context: Context,
        webView: WebView,
        targetUri: Uri,
        onComplete: (Boolean) -> Unit
    ) {
        val mainHandler = Handler(Looper.getMainLooper())
        val appContext = context.applicationContext
        val document = PdfDocument()
        val okRendered = runCatching {
            val pageWidth = 595
            val pageHeight = 842
            val viewWidth = webView.width.coerceAtLeast(1)
            val density = webView.resources.displayMetrics.density
            @Suppress("DEPRECATION")
            val contentHeightPx = (webView.contentHeight * density).toInt()
            val totalHeightPx = maxOf(webView.height, contentHeightPx).coerceAtLeast(1)
            val scale = pageWidth.toFloat() / viewWidth.toFloat()
            val pageSlicePx = (pageHeight.toFloat() / scale).toInt().coerceAtLeast(1)
            val pageCount = ((totalHeightPx + pageSlicePx - 1) / pageSlicePx).coerceIn(1, 30)
            val origScrollX = webView.scrollX
            val origScrollY = webView.scrollY
            try {
                for (p in 0 until pageCount) {
                    val info = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, p + 1).create()
                    val page = document.startPage(info)
                    val canvas = page.canvas
                    canvas.save()
                    canvas.scale(scale, scale)
                    canvas.translate(0f, -(p * pageSlicePx).toFloat())
                    webView.scrollTo(0, 0)
                    webView.draw(canvas)
                    canvas.restore()
                    document.finishPage(page)
                }
            } finally {
                webView.scrollTo(origScrollX, origScrollY)
            }
            true
        }.getOrDefault(false)

        if (!okRendered) {
            runCatching { document.close() }
            mainHandler.post { onComplete(false) }
            return
        }

        Thread {
            val written = runCatching {
                appContext.contentResolver.openOutputStream(targetUri, "w")?.use { output ->
                    document.writeTo(output)
                } ?: error("null outputStream")
                true
            }.getOrDefault(false).also {
                runCatching { document.close() }
            }
            mainHandler.post { onComplete(written) }
        }.start()
    }

    fun saveOfflineMhtToUri(
        context: Context,
        webView: WebView,
        targetUri: Uri,
        onComplete: (Boolean) -> Unit
    ) {
        val mainHandler = Handler(Looper.getMainLooper())
        val appContext = context.applicationContext
        val cacheDir = File(appContext.cacheDir, "archives").apply { mkdirs() }
        val tempFile = File(cacheDir, "archive_${System.currentTimeMillis()}.mht")

        webView.saveWebArchive(tempFile.absolutePath, false) { savedPath ->
            if (savedPath.isNullOrBlank() || !File(savedPath).isFile) {
                runCatching { tempFile.delete() }
                mainHandler.post { onComplete(false) }
                return@saveWebArchive
            }
            Thread {
                val ok = runCatching {
                    File(savedPath).inputStream().use { input ->
                        appContext.contentResolver.openOutputStream(targetUri, "w")?.use { output ->
                            input.copyTo(output)
                        } ?: error("null outputStream")
                    }
                    true
                }.getOrDefault(false).also {
                    runCatching { File(savedPath).delete() }
                    runCatching { tempFile.delete() }
                }
                mainHandler.post { onComplete(ok) }
            }.start()
        }
    }

    fun enableFreeSelect(webView: WebView, onViewportTextReady: (String) -> Unit) {
        val js = """
            (function() {
              var id = 'hoshimi-free-select-style';
              if (!document.getElementById(id)) {
                var s = document.createElement('style');
                s.id = id;
                s.textContent = '*{-webkit-user-select:text!important;user-select:text!important;-webkit-touch-callout:default!important;}';
                (document.head || document.documentElement).appendChild(s);
              }
              ['copy','selectstart','contextmenu'].forEach(function(ev){
                document.addEventListener(ev, function(e){ e.stopPropagation(); }, true);
              });
              var sel = (window.getSelection && window.getSelection().toString()) || '';
              if (sel.trim()) return sel.trim();
              return (document.body && document.body.innerText || '').trim().slice(0, 4000);
            })();
        """.trimIndent()
        webView.evaluateJavascript(js) { raw ->
            val text = decodeJsString(raw).trim()
            onViewportTextReady(text)
        }
    }

    private fun decodeJsString(raw: String?): String {
        if (raw.isNullOrBlank() || raw == "null") return ""
        return runCatching { JSONTokener(raw).nextValue().toString() }.getOrDefault("")
    }
}

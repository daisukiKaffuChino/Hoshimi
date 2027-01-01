package io.github.daisukikaffuchino.hoshimi.video

import android.content.pm.ActivityInfo
import android.webkit.WebView
import io.github.daisukikaffuchino.hoshimi.routing.isHttpOrHttpsUrl
import org.json.JSONTokener
import java.util.Locale
import kotlin.math.abs

data class VideoInfo(
    val duration: Double,
    val playbackRate: Float,
    val videoWidth: Int,
    val videoHeight: Int,
    val paused: Boolean,
    val currentTime: Double
)

/**
 * Clean-room HTML5 video inspection and playback control helpers.
 * Locates the active `<video>` element across the main document, fullscreen containers,
 * and same-origin iframes without polluting global page namespaces.
 */
object VideoPlaybackBridge {

    val SPEED_PRESETS: FloatArray = floatArrayOf(5.0f, 3.0f, 2.0f, 1.5f, 1.25f, 1.0f, 0.75f, 0.5f)

    private const val FIND_VIDEO_FN = """
        function __hoshimiVisibleArea(v) {
          if (!v || !v.ownerDocument || !v.ownerDocument.defaultView) return 0;
          var doc = v.ownerDocument;
          var win = doc.defaultView;
          var rect = v.getBoundingClientRect();
          var x = Math.max(0, Math.min(win.innerWidth, rect.right) - Math.max(0, rect.left));
          var y = Math.max(0, Math.min(win.innerHeight, rect.bottom) - Math.max(0, rect.top));
          return x * y;
        }
        function __hoshimiBestVideo(root) {
          var list = root.tagName === 'VIDEO' ? [root] : root.querySelectorAll('video');
          var best = null;
          var bestScore = -1;
          for (var i = 0; i < list.length; i++) {
            var v = list[i];
            var area = __hoshimiVisibleArea(v);
            var score = (v.paused ? 0 : 1e9) + area + (v.videoWidth > 0 ? 100 : 0);
            if (score > bestScore) {
              bestScore = score;
              best = v;
            }
          }
          return best;
        }
        function __hoshimiFindVideo() {
          function walk(node) {
            if (!node) return null;
            var root = node.fullscreenElement || node.webkitFullscreenElement || node;
            var hit = __hoshimiBestVideo(root);
            if (hit) return hit;
            var frames = root.tagName === 'IFRAME' ? [root] : (root.getElementsByTagName ? root.getElementsByTagName('iframe') : []);
            for (var i = 0; i < frames.length; i++) {
              try {
                var childDoc = frames[i].contentDocument;
                if (childDoc) {
                  var inner = walk(childDoc);
                  if (inner) return inner;
                }
              } catch (_) {}
            }
            return null;
          }
          return walk(document);
        }
    """

    fun formatSpeedLabel(rate: Float): String {
        val safe = rate.coerceIn(0.25f, 10.0f)
        val roundedInt = safe.toInt()
        return if (abs(safe - roundedInt) < 0.01f) {
            "${roundedInt}X"
        } else {
            val formatted = String.format(Locale.US, "%.2f", safe).trimEnd('0').trimEnd('.')
            "${formatted}X"
        }
    }

    fun formatSeekDelta(deltaSec: Int): String {
        val sign = if (deltaSec >= 0) "+" else "-"
        val total = abs(deltaSec)
        val minutes = total / 60
        val seconds = total % 60
        return String.format(Locale.US, "%s%02d:%02d", sign, minutes, seconds)
    }

    fun resolveHoldSpeed(currentRate: Float): Float =
        if (currentRate <= 2.5f) 3.0f else 0.5f

    fun resolveAutoOrientation(videoWidth: Int, videoHeight: Int): Int {
        if (videoWidth > 0 && videoHeight > 0) {
            return if (videoWidth >= videoHeight) {
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            } else {
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
            }
        }
        return ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
    }

    fun parseVideoInfoCsv(rawJsResult: String?): VideoInfo? {
        if (rawJsResult.isNullOrBlank()) return null
        val cleaned = rawJsResult.trim().removeSurrounding("\"")
        if (cleaned.isEmpty() || cleaned == "null") return null
        val parts = cleaned.split(',')
        if (parts.size < 6) return null
        val duration = parts[0].toDoubleOrNull() ?: -1.0
        val rate = parts[1].toFloatOrNull() ?: 1.0f
        val width = parts[2].toIntOrNull() ?: 0
        val height = parts[3].toIntOrNull() ?: 0
        val paused = parts[4] == "1"
        val currentTime = parts[5].toDoubleOrNull() ?: 0.0
        return VideoInfo(
            duration = if (duration.isFinite() && duration >= 0.0) duration else -1.0,
            playbackRate = rate.coerceIn(0.25f, 10.0f),
            videoWidth = width.coerceAtLeast(0),
            videoHeight = height.coerceAtLeast(0),
            paused = paused,
            currentTime = if (currentTime.isFinite() && currentTime >= 0.0) currentTime else 0.0
        )
    }

    fun queryVideoInfo(webView: WebView?, onResult: (VideoInfo?) -> Unit) {
        if (webView == null) {
            onResult(null)
            return
        }
        val js = "(function(){$FIND_VIDEO_FN var v=__hoshimiFindVideo();if(!v)return '';var d=isFinite(v.duration)?v.duration:-1;var ct=isFinite(v.currentTime)?v.currentTime:0;return [d,v.playbackRate||1,v.videoWidth||0,v.videoHeight||0,v.paused?1:0,ct].join(',');})();"
        webView.evaluateJavascript(js) { raw ->
            onResult(parseVideoInfoCsv(raw))
        }
    }

    fun seekBy(webView: WebView?, deltaSeconds: Float) {
        if (webView == null || deltaSeconds == 0f) return
        val delta = String.format(Locale.US, "%.2f", deltaSeconds)
        val js = "(function(){$FIND_VIDEO_FN var v=__hoshimiFindVideo();if(!v)return;try{var next=Math.max(0,(v.currentTime||0)+($delta));if(isFinite(v.duration)&&v.duration>0){next=Math.min(next,v.duration);}v.currentTime=next;}catch(_){}})();"
        webView.evaluateJavascript(js, null)
    }

    fun setPlaybackRate(webView: WebView?, rate: Float) {
        if (webView == null) return
        val safe = String.format(Locale.US, "%.2f", rate.coerceIn(0.25f, 10.0f))
        val js = "(function(){$FIND_VIDEO_FN var v=__hoshimiFindVideo();if(!v)return;try{v.playbackRate=$safe;}catch(_){}})();"
        webView.evaluateJavascript(js, null)
    }

    fun startHoldSpeed(webView: WebView?, holdRate: Float) {
        if (webView == null) return
        val safe = String.format(Locale.US, "%.2f", holdRate.coerceIn(0.25f, 10.0f))
        val js = "(function(){$FIND_VIDEO_FN var k=Symbol.for('hoshimi.video.hold');var prev=window[k];if(prev){window.removeEventListener('pagehide',prev.restore);prev.restore();}var v=__hoshimiFindVideo();if(!v)return;var orig=v.playbackRate||1;var entry={restore:function(){try{v.playbackRate=orig;}catch(_){}}};window[k]=entry;window.addEventListener('pagehide',entry.restore,{once:true});try{v.playbackRate=$safe;}catch(_){entry.restore();}})();"
        webView.evaluateJavascript(js, null)
    }

    fun endHoldSpeed(webView: WebView?) {
        if (webView == null) return
        val js = "(function(){var k=Symbol.for('hoshimi.video.hold');var prev=window[k];if(prev){window[k]=null;window.removeEventListener('pagehide',prev.restore);prev.restore();}})();"
        webView.evaluateJavascript(js, null)
    }

    fun togglePlayPause(webView: WebView?, onPausedChanged: (Boolean?) -> Unit) {
        if (webView == null) {
            onPausedChanged(null)
            return
        }
        val js = "(function(){$FIND_VIDEO_FN var v=__hoshimiFindVideo();if(!v)return '';try{if(v.paused){var p=v.play();if(p&&p.catch)p.catch(function(){});return '0';}else{v.pause();return '1';}}catch(_){return '';}})();"
        webView.evaluateJavascript(js) { raw ->
            val cleaned = raw?.trim()?.removeSurrounding("\"")
            when (cleaned) {
                "1" -> onPausedChanged(true)
                "0" -> onPausedChanged(false)
                else -> onPausedChanged(null)
            }
        }
    }

    fun parseExternalVideoUrl(rawJsResult: String?): String? {
        if (rawJsResult.isNullOrBlank()) return null
        val decoded = runCatching {
            val token = JSONTokener(rawJsResult.trim()).nextValue()
            token?.toString()
        }.getOrNull() ?: rawJsResult.trim().removeSurrounding("\"")
        val clean = decoded.trim()
        return clean.takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) && it.isHttpOrHttpsUrl() }
    }

    fun inferVideoMimeType(url: String): String {
        val path = url.substringBefore('?').substringBefore('#')
        val ext = path.substringAfterLast('/', "").substringAfterLast('.', "").lowercase()
        return when (ext) {
            "m3u8" -> "application/vnd.apple.mpegurl"
            "mpd" -> "application/dash+xml"
            "webm" -> "video/webm"
            "mkv" -> "video/x-matroska"
            "mp4", "m4v" -> "video/mp4"
            "mov" -> "video/quicktime"
            else -> "video/*"
        }
    }

    fun queryVideoSourceUrl(webView: WebView?, onResult: (String?) -> Unit) {
        if (webView == null) {
            onResult(null)
            return
        }
        val js = "(function(){$FIND_VIDEO_FN var v=__hoshimiFindVideo();if(!v)return '';var src=v.currentSrc||v.src||'';if(!src){var s=v.querySelector&&v.querySelector('source[src]');if(s)src=s.src||s.getAttribute('src')||'';}return src;})();"
        webView.evaluateJavascript(js) { raw ->
            onResult(parseExternalVideoUrl(raw))
        }
    }

    fun pauseActiveVideo(webView: WebView?) {
        if (webView == null) return
        val js = "(function(){$FIND_VIDEO_FN var v=__hoshimiFindVideo();if(!v)return;try{if(!v.paused)v.pause();}catch(_){}})();"
        webView.evaluateJavascript(js, null)
    }
}

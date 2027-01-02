package io.github.daisukikaffuchino.hoshimi.dev

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import io.github.daisukikaffuchino.hoshimi.scanner.QrCodeGenerator
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.util.Base64
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import androidx.core.graphics.createBitmap
import androidx.core.graphics.toColorInt

/**
 * Debug-only loopback HTTP/1.1 server bound strictly to `127.0.0.1:0` (ephemeral port).
 * Serves `assets/devtest/index.html` and offline endpoints covering headers, cookies, Basic Auth,
 * redirects, Range & non-Range downloads, userscript installs, synthetic PNGs, QR image, and ad probe.
 */
object DebugLabServer {
    private const val RANGE_TOTAL_BYTES = 2 * 1024 * 1024
    private const val NO_RANGE_TOTAL_BYTES = 512 * 1024
    private const val MAX_REQUEST_BODY_BYTES = 8 * 1024
    private const val SOCKET_TIMEOUT_MS = 5_000
    private const val BASIC_AUTH_TOKEN = "dGVzdDoxMjM0" // test:1234

    private val lock = Any()
    private val running = AtomicBoolean(false)
    private val executor = Executors.newCachedThreadPool { r ->
        Thread(r, "hoshimi-dev-lab-worker").apply { isDaemon = true }
    }

    @Volatile
    private var serverSocket: ServerSocket? = null

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var cachedHtml: ByteArray? = null

    @Volatile
    private var cachedCard1: ByteArray? = null

    @Volatile
    private var cachedCard2: ByteArray? = null

    @Volatile
    private var cachedQr: ByteArray? = null

    private val patternBlock: ByteArray by lazy {
        ByteArray(4096) { idx -> ('A'.code + (idx % 26)).toByte() }
    }

    fun ensureStarted(context: Context? = null): String? = synchronized(lock) {
        if (context != null) {
            appContext = context.applicationContext
        }
        val existing = serverSocket
        if (running.get() && existing != null && !existing.isClosed) {
            return@synchronized "http://127.0.0.1:${existing.localPort}/"
        }
        return@synchronized runCatching {
            val socket = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
            serverSocket = socket
            running.set(true)
            val port = socket.localPort
            Thread(
                { acceptLoop(socket) },
                "hoshimi-dev-lab-accept"
            ).apply {
                isDaemon = true
                start()
            }
            "http://127.0.0.1:$port/"
        }.getOrNull()
    }

    fun stop() = synchronized(lock) {
        running.set(false)
        val socket = serverSocket
        serverSocket = null
        runCatching { socket?.close() }
    }

    fun currentUrl(): String? {
        val socket = serverSocket
        return if (running.get() && socket != null && !socket.isClosed) {
            "http://127.0.0.1:${socket.localPort}/"
        } else {
            null
        }
    }

    fun isRunning(): Boolean {
        val socket = serverSocket
        return running.get() && socket != null && !socket.isClosed
    }

    private fun acceptLoop(server: ServerSocket) {
        while (running.get() && !server.isClosed) {
            val client = try {
                server.accept()
            } catch (_: SocketException) {
                break
            } catch (_: Throwable) {
                continue
            }
            executor.execute {
                client.use { sock ->
                    runCatching {
                        sock.soTimeout = SOCKET_TIMEOUT_MS
                        handleClient(sock)
                    }
                }
            }
        }
    }

    private fun handleClient(socket: Socket) {
        val input = BufferedInputStream(socket.getInputStream())
        val output = socket.getOutputStream()
        val requestLine = readLineAscii(input) ?: return
        val parts = requestLine.split(' ')
        if (parts.size < 2) {
            writeResponse(output, 400, "Bad Request", "text/plain; charset=utf-8", "Bad Request".toByteArray())
            return
        }
        val method = parts[0].uppercase()
        val rawTarget = parts[1]
        val path = rawTarget.substringBefore('?').ifEmpty { "/" }

        val headers = LinkedHashMap<String, String>()
        while (true) {
            val line = readLineAscii(input) ?: break
            if (line.isEmpty()) break
            val colon = line.indexOf(':')
            if (colon > 0) {
                val key = line.substring(0, colon).trim().lowercase()
                val value = line.substring(colon + 1).trim()
                headers[key] = value
            }
        }

        if (method == "POST") {
            val contentLen = headers["content-length"]?.toIntOrNull()?.coerceIn(0, MAX_REQUEST_BODY_BYTES) ?: 0
            if (contentLen > 0) {
                drainBytes(input, contentLen)
            }
        }

        val isHead = method == "HEAD"
        when (path) {
            "/", "/index.html" -> {
                val bytes = loadPlaygroundHtml()
                writeResponse(
                    output = output,
                    status = 200,
                    reason = "OK",
                    contentType = "text/html; charset=utf-8",
                    body = bytes,
                    headOnly = isHead
                )
            }

            "/api/headers" -> {
                val headersObj = JSONObject()
                headers.forEach { (k, v) -> headersObj.put(k, v) }
                val payload = JSONObject()
                    .put("method", method)
                    .put("path", rawTarget)
                    .put("userAgent", headers["user-agent"].orEmpty())
                    .put("dnt", headers["dnt"].orEmpty())
                    .put("secGpc", headers["sec-gpc"].orEmpty())
                    .put("cookie", headers["cookie"].orEmpty())
                    .put("referer", headers["referer"].orEmpty())
                    .put("headers", headersObj)
                    .toString(2)
                    .toByteArray(Charsets.UTF_8)
                writeResponse(
                    output = output,
                    status = 200,
                    reason = "OK",
                    contentType = "application/json; charset=utf-8",
                    body = payload,
                    extraHeaders = mapOf("Cache-Control" to "no-store"),
                    headOnly = isHead
                )
            }

            "/api/set-cookie" -> {
                val cookieValue = "hoshimi_dev=ok_${System.currentTimeMillis() / 1000L}"
                val payload = JSONObject()
                    .put("ok", true)
                    .put("cookie", cookieValue)
                    .toString()
                    .toByteArray(Charsets.UTF_8)
                writeResponse(
                    output = output,
                    status = 200,
                    reason = "OK",
                    contentType = "application/json; charset=utf-8",
                    body = payload,
                    extraHeaders = mapOf(
                        "Set-Cookie" to "$cookieValue; Path=/; SameSite=Lax",
                        "Cache-Control" to "no-store"
                    ),
                    headOnly = isHead
                )
            }

            "/auth" -> {
                val auth = headers["authorization"].orEmpty()
                val expected = "Basic $BASIC_AUTH_TOKEN"
                val decodedMatches = if (auth.startsWith("Basic ", ignoreCase = true)) {
                    val token = auth.substring(6).trim()
                    token == BASIC_AUTH_TOKEN || runCatching {
                        String(Base64.getDecoder().decode(token), Charsets.UTF_8) == "test:1234"
                    }.getOrDefault(false)
                } else {
                    false
                }
                if (auth == expected || decodedMatches) {
                    val html = simpleHtmlPage(
                        "Basic Auth 通过",
                        "<p>身份验证成功（账号：<code>test</code>）。</p>"
                    )
                    writeResponse(output, 200, "OK", "text/html; charset=utf-8", html, headOnly = isHead)
                } else {
                    val html = simpleHtmlPage("需要身份验证", "<p>请输入测试账号 <code>test</code> / <code>1234</code>。</p>")
                    writeResponse(
                        output = output,
                        status = 401,
                        reason = "Unauthorized",
                        contentType = "text/html; charset=utf-8",
                        body = html,
                        extraHeaders = mapOf("WWW-Authenticate" to "Basic realm=\"Hoshimi Dev Lab\""),
                        headOnly = isHead
                    )
                }
            }

            "/redirect" -> {
                writeResponse(
                    output = output,
                    status = 302,
                    reason = "Found",
                    contentType = "text/plain; charset=utf-8",
                    body = ByteArray(0),
                    extraHeaders = mapOf("Location" to "https://example.com/"),
                    headOnly = isHead
                )
            }

            "/login" -> {
                val html = simpleHtmlPage(
                    "表单已提交",
                    "<p>已接收 POST 登录请求（服务端未记录任何凭证内容）。</p>"
                )
                writeResponse(output, 200, "OK", "text/html; charset=utf-8", html, headOnly = isHead)
            }

            "/download/range.bin" -> {
                serveDeterministicBinary(
                    output = output,
                    totalBytes = RANGE_TOTAL_BYTES,
                    fileName = "hoshimi_range_2mb.bin",
                    rangeHeader = headers["range"],
                    allowRange = true,
                    headOnly = isHead
                )
            }

            "/download/no-range.bin" -> {
                serveDeterministicBinary(
                    output = output,
                    totalBytes = NO_RANGE_TOTAL_BYTES,
                    fileName = "hoshimi_norange_512k.bin",
                    rangeHeader = null,
                    allowRange = false,
                    headOnly = isHead
                )
            }

            "/download/sample.txt" -> {
                val text = "Hoshimi Dev Lab sample download file.\nTimestamp: ${System.currentTimeMillis()}\n"
                    .toByteArray(Charsets.UTF_8)
                writeResponse(
                    output = output,
                    status = 200,
                    reason = "OK",
                    contentType = "text/plain; charset=utf-8",
                    body = text,
                    extraHeaders = mapOf("Content-Disposition" to "attachment; filename=\"sample_from_server.txt\""),
                    headOnly = isHead
                )
            }

            "/download/demo.user.js" -> {
                val script = """
                    // ==UserScript==
                    // @name         Hoshimi Dev Demo
                    // @namespace    hoshimi-dev-lab
                    // @version      1.0
                    // @description  Local loopback demo script for testing install and execution.
                    // @match        http://127.0.0.1/*
                    // @grant        none
                    // ==/UserScript==
                    (function() {
                      'use strict';
                      console.log('[Hoshimi Dev Demo] script executed on', location.href);
                    })();
                """.trimIndent().toByteArray(Charsets.UTF_8)
                writeResponse(
                    output = output,
                    status = 200,
                    reason = "OK",
                    contentType = "application/javascript; charset=utf-8",
                    body = script,
                    headOnly = isHead
                )
            }

            "/ads/tracker.js" -> {
                val js = "window.__hoshimiAdProbe = 'loaded';"
                    .toByteArray(Charsets.UTF_8)
                writeResponse(
                    output = output,
                    status = 200,
                    reason = "OK",
                    contentType = "application/javascript; charset=utf-8",
                    body = js,
                    extraHeaders = mapOf("Cache-Control" to "no-store"),
                    headOnly = isHead
                )
            }

            "/img/card1.png" -> {
                val bytes = cachedCard1 ?: generateCardPng(
                    title = "Hoshimi Test Image #1",
                    subtitle = "640x400 · Gallery / Copy / Share",
                    startColor = "#2A4C65".toColorInt(),
                    endColor = "#4F7C9E".toColorInt()
                ).also { cachedCard1 = it }
                writeResponse(output, 200, "OK", "image/png", bytes, headOnly = isHead)
            }

            "/img/card2.png" -> {
                val bytes = cachedCard2 ?: generateCardPng(
                    title = "Hoshimi Test Image #2",
                    subtitle = "640x400 · Long-Press Save / Search",
                    startColor = "#6D3D4A".toColorInt(),
                    endColor = "#A56777".toColorInt()
                ).also { cachedCard2 = it }
                writeResponse(output, 200, "OK", "image/png", bytes, headOnly = isHead)
            }

            "/img/qr.png" -> {
                val bytes = cachedQr ?: generateQrPng(
                    "https://github.com/daisukiKaffuChino/Hoshimi"
                ).also { cachedQr = it }
                writeResponse(output, 200, "OK", "image/png", bytes, headOnly = isHead)
            }

            else -> {
                val body = "404 Not Found: $path".toByteArray(Charsets.UTF_8)
                writeResponse(output, 404, "Not Found", "text/plain; charset=utf-8", body, headOnly = isHead)
            }
        }
    }

    private fun serveDeterministicBinary(
        output: OutputStream,
        totalBytes: Int,
        fileName: String,
        rangeHeader: String?,
        allowRange: Boolean,
        headOnly: Boolean
    ) {
        var start = 0
        var end = totalBytes - 1
        var partial = false

        if (allowRange && !rangeHeader.isNullOrBlank() && rangeHeader.startsWith("bytes=", ignoreCase = true)) {
            val spec = rangeHeader.substring(6).substringBefore(',').trim()
            val dash = spec.indexOf('-')
            if (dash >= 0) {
                val startStr = spec.substring(0, dash).trim()
                val endStr = spec.substring(dash + 1).trim()
                val parsedStart = startStr.toIntOrNull()
                val parsedEnd = endStr.toIntOrNull()
                if (parsedStart != null && parsedStart in 0 until totalBytes) {
                    start = parsedStart
                    end = parsedEnd?.coerceIn(start, totalBytes - 1) ?: (totalBytes - 1)
                    partial = true
                }
            }
        }

        val length = (end - start + 1).coerceAtLeast(0)
        val header = StringBuilder().apply {
            if (partial) {
                append("HTTP/1.1 206 Partial Content\r\n")
                append("Content-Range: bytes $start-$end/$totalBytes\r\n")
            } else {
                append("HTTP/1.1 200 OK\r\n")
            }
            if (allowRange) {
                append("Accept-Ranges: bytes\r\n")
            }
            append("Content-Type: application/octet-stream\r\n")
            append("Content-Disposition: attachment; filename=\"$fileName\"\r\n")
            append("Content-Length: $length\r\n")
            append("Connection: close\r\n\r\n")
        }.toString().toByteArray(Charsets.US_ASCII)

        output.write(header)
        if (!headOnly && length > 0) {
            var remaining = length
            var offset = start % patternBlock.size
            while (remaining > 0) {
                val chunk = minOf(remaining, patternBlock.size - offset)
                output.write(patternBlock, offset, chunk)
                remaining -= chunk
                offset = 0
            }
        }
        output.flush()
    }

    private fun writeResponse(
        output: OutputStream,
        status: Int,
        reason: String,
        contentType: String,
        body: ByteArray,
        extraHeaders: Map<String, String> = emptyMap(),
        headOnly: Boolean = false
    ) {
        val header = StringBuilder().apply {
            append("HTTP/1.1 $status $reason\r\n")
            append("Content-Type: $contentType\r\n")
            append("Content-Length: ${body.size}\r\n")
            extraHeaders.forEach { (k, v) ->
                append("$k: $v\r\n")
            }
            append("Connection: close\r\n\r\n")
        }.toString().toByteArray(Charsets.US_ASCII)
        output.write(header)
        if (!headOnly && body.isNotEmpty()) {
            output.write(body)
        }
        output.flush()
    }

    private fun loadPlaygroundHtml(): ByteArray {
        cachedHtml?.let { return it }
        val ctx = appContext
        val bytes = if (ctx != null) {
            runCatching {
                ctx.assets.open("devtest/index.html").use { it.readBytes() }
            }.getOrNull()
        } else {
            null
        } ?: simpleHtmlPage("Hoshimi Dev Lab", "<p>无法加载 devtest/index.html 资源。</p>")
        cachedHtml = bytes
        return bytes
    }

    private fun generateCardPng(
        title: String,
        subtitle: String,
        startColor: Int,
        endColor: Int
    ): ByteArray {
        val width = 640
        val height = 400
        val bitmap = createBitmap(width, height, Bitmap.Config.ARGB_8888)
        return try {
            val canvas = Canvas(bitmap)
            val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    0f, 0f, width.toFloat(), height.toFloat(),
                    startColor, endColor, Shader.TileMode.CLAMP
                )
            }
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)

            val decorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(38, 255, 255, 255)
            }
            canvas.drawCircle(width - 90f, 90f, 110f, decorPaint)
            canvas.drawCircle(90f, height - 70f, 140f, decorPaint)

            val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = 42f
                textAlign = Paint.Align.CENTER
                isFakeBoldText = true
            }
            val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(220, 255, 255, 255)
                textSize = 24f
                textAlign = Paint.Align.CENTER
            }
            canvas.drawText(title, width / 2f, height / 2f - 8f, titlePaint)
            canvas.drawText(subtitle, width / 2f, height / 2f + 36f, subPaint)

            ByteArrayOutputStream().use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                out.toByteArray()
            }
        } finally {
            bitmap.recycle()
        }
    }

    private fun generateQrPng(content: String): ByteArray {
        val bitmap = QrCodeGenerator.generate(content, sizePx = 420)
            ?: return generateCardPng("QR Error", content, Color.DKGRAY, Color.GRAY)
        return try {
            ByteArrayOutputStream().use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                out.toByteArray()
            }
        } finally {
            bitmap.recycle()
        }
    }

    private fun simpleHtmlPage(title: String, bodyHtml: String): ByteArray = """
        <!doctype html>
        <html lang="zh-CN">
        <head>
          <meta charset="utf-8">
          <meta name="viewport" content="width=device-width,initial-scale=1">
          <title>$title</title>
          <style>
            body{font-family:system-ui,sans-serif;max-width:640px;margin:48px auto;padding:0 20px;line-height:1.6}
            a{color:#2A5C8A}
            code{background:#eee;padding:2px 6px;border-radius:4px}
          </style>
        </head>
        <body>
          <h1>$title</h1>
          $bodyHtml
          <p><a href="/">返回测试页</a></p>
        </body>
        </html>
    """.trimIndent().toByteArray(Charsets.UTF_8)

    private fun readLineAscii(input: InputStream): String? {
        val sb = StringBuilder()
        var any = false
        while (sb.length < 4096) {
            val ch = input.read()
            if (ch == -1) return if (any) sb.toString() else null
            any = true
            if (ch == '\n'.code) break
            if (ch != '\r'.code) sb.append(ch.toChar())
        }
        return sb.toString()
    }

    private fun drainBytes(input: InputStream, count: Int) {
        var remaining = count
        val buf = ByteArray(1024)
        while (remaining > 0) {
            val read = input.read(buf, 0, minOf(remaining, buf.size))
            if (read <= 0) break
            remaining -= read
        }
    }
}

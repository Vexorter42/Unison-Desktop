package com.musichub.playback

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.UUID
import java.util.Collections
import java.util.concurrent.Executors

/**
 * Локальный HTTP-прокси между VLC и сервисами. VLC ходит на 127.0.0.1, а настоящий запрос делает OkHttp:
 * с нашим DNS (DoH, когда VPN ломает системный), нужным User-Agent для googlevideo и поддержкой Range для перемотки.
 */
class StreamProxy(private val http: OkHttpClient) : AutoCloseable {

    private val routes = Collections.synchronizedMap(object : LinkedHashMap<String, String>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean = size > MAX_ROUTES
    })

    private val server: HttpServer = HttpServer.create(InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0).apply {
        executor = Executors.newCachedThreadPool { r -> Thread(r, "stream-proxy").apply { isDaemon = true } }
        createContext("/s/") { ex -> runCatching { handle(ex) }; ex.close() }
        start()
    }

    /** HLS-сегменты и вложенные плейлисты получают отдельные ограниченные маршруты. */
    fun register(upstream: String): String {
        val url = upstream.toHttpUrlOrNull() ?: throw IllegalArgumentException("Некорректный адрес потока")
        val id = UUID.randomUUID().toString()
        routes[id] = upstream
        val suffix = if (url.encodedPath.endsWith(".m3u8", ignoreCase = true)) ".m3u8" else ""
        return "http://127.0.0.1:${server.address.port}/s/$id$suffix"
    }

    override fun close() = server.stop(0)

    private fun handle(ex: HttpExchange) {
        val id = ex.requestURI.path.removePrefix("/s/").removeSuffix(".m3u8")
        val upstream = routes[id] ?: return ex.sendResponseHeaders(404, -1)
        val head = ex.requestMethod.equals("HEAD", ignoreCase = true)
        val req = Request.Builder().url(upstream)
            .apply { if (!ex.requestURI.path.endsWith(".m3u8")) ex.requestHeaders.getFirst("Range")?.let { header("Range", it) } }
            .apply { if (head) head() }
            .build()
        try {
            http.newCall(req).execute().use { resp ->
                val out = ex.responseHeaders
                val type = resp.header("Content-Type").orEmpty()
                val isPlaylist = resp.isSuccessful && !head && (resp.request.url.encodedPath.endsWith(".m3u8", true) || type.contains("mpegurl", true))
                if (isPlaylist) {
                    val bytes = resp.body?.byteStream()?.readNBytes(MAX_PLAYLIST_BYTES + 1) ?: ByteArray(0)
                    if (bytes.size > MAX_PLAYLIST_BYTES) return ex.sendResponseHeaders(502, -1)
                    val text = bytes.toString(Charsets.UTF_8)
                    val result = if (text.trimStart('\uFEFF', ' ', '\r', '\n').startsWith("#EXTM3U"))
                        rewritePlaylist(text, resp.request.url).toByteArray(Charsets.UTF_8) else bytes
                    out.set("Content-Type", "application/vnd.apple.mpegurl")
                    ex.sendResponseHeaders(resp.code, result.size.toLong())
                    ex.responseBody.use { it.write(result) }
                    return
                }
                for (name in listOf("Content-Type", "Content-Range", "Accept-Ranges", "Last-Modified", "ETag")) {
                    resp.header(name)?.let { out.set(name, it) }
                }
                if (out.getFirst("Accept-Ranges") == null) out.set("Accept-Ranges", "bytes")
                val length = resp.body?.contentLength() ?: -1L
                when {
                    head || resp.code == 416 -> ex.sendResponseHeaders(resp.code, -1)
                    else -> {
                        // 0 — длина неизвестна, отдаём chunked
                        ex.sendResponseHeaders(resp.code, if (length > 0) length else 0)
                        resp.body?.byteStream()?.use { input -> ex.responseBody.use { input.copyTo(it, 64 * 1024) } }
                    }
                }
            }
        } catch (e: IOException) {
            // VLC закрыл соединение (перемотка или следующий трек) — это нормально
            runCatching { ex.sendResponseHeaders(502, -1) }
        }
    }

    private fun rewritePlaylist(text: String, base: HttpUrl): String {
        fun rewrite(ref: String): String {
            val target = base.resolve(ref) ?: throw IOException("Неподдерживаемый адрес сегмента")
            if (target.host != base.host && isLocalHost(target.host)) throw IOException("Недопустимый адрес сегмента")
            return register(target.toString())
        }
        return text.split('\n').joinToString("\n") { line ->
            val trimmed = line.trim()
            when {
                trimmed.isEmpty() -> line
                trimmed.startsWith("#") -> URI_ATTRIBUTE.replace(line) { m -> "URI=\"${rewrite(m.groupValues[1])}\"" }
                else -> rewrite(trimmed)
            }
        }
    }

    private fun isLocalHost(host: String): Boolean {
        if (host.equals("localhost", true) || host.endsWith(".localhost", true) || host.endsWith(".local", true)) return true
        if (':' !in host && !host.matches(Regex("[0-9.]+"))) return false
        return runCatching { InetAddress.getByName(host) }.getOrNull()?.let {
            val bytes = it.address
            val uniqueLocalV6 = bytes.size == 16 && (bytes[0].toInt() and 0xfe) == 0xfc
            it.isAnyLocalAddress || it.isLoopbackAddress || it.isLinkLocalAddress || it.isSiteLocalAddress || it.isMulticastAddress || uniqueLocalV6
        } ?: false
    }

    private companion object {
        const val MAX_ROUTES = 8192
        const val MAX_PLAYLIST_BYTES = 2 * 1024 * 1024
        val URI_ATTRIBUTE = Regex("URI=\"([^\"]+)\"")
    }
}

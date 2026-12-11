package com.musichub.playback

import com.sun.net.httpserver.HttpServer
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.Assume.assumeTrue
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.CopyOnWriteArrayList
import uk.co.caprica.vlcj.player.base.MediaPlayer
import uk.co.caprica.vlcj.player.base.MediaPlayerEventAdapter

class StreamProxyHlsTest {
    @Test fun proxiesPlaylistSegmentsAndKeyUsingResolvedUpstreamUrls() {
        val upstream = HttpServer.create(InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0)
        upstream.createContext("/music/") { ex ->
            val content = when (ex.requestURI.path) {
                "/music/index.m3u8" -> "#EXTM3U\n#EXT-X-KEY:METHOD=AES-128,URI=\"key.bin?x=1\"\n#EXTINF:2,\nsegment.ts?quality=1\n"
                "/music/bad.m3u8" -> "#EXTM3U\n#EXTINF:2,\nfile:///C:/private.txt\n"
                "/music/key.bin" -> "key"
                "/music/segment.ts" -> "segment"
                else -> "missing"
            }.toByteArray()
            ex.responseHeaders.add("Content-Type", if (ex.requestURI.path.endsWith("m3u8")) "application/vnd.apple.mpegurl" else "application/octet-stream")
            ex.sendResponseHeaders(200, content.size.toLong())
            ex.responseBody.use { it.write(content) }
        }
        upstream.start()
        val client = OkHttpClient()
        val proxy = StreamProxy(client)
        try {
            val playlistUrl = proxy.register("http://127.0.0.1:${upstream.address.port}/music/index.m3u8?auth=x")
            assertTrue(playlistUrl.substringBefore('?').endsWith(".m3u8"))
            fun get(url: String): String = client.newCall(Request.Builder().url(url).build()).execute().use {
                assertEquals(200, it.code)
                it.body!!.string()
            }
            val manifest = get(playlistUrl)
            val keyUrl = Regex("URI=\"([^\"]+)\"").find(manifest)!!.groupValues[1]
            val segmentUrl = manifest.lineSequence().first { it.startsWith("http") }
            assertEquals("key", get(keyUrl))
            assertEquals("segment", get(segmentUrl))
            val bad = proxy.register("http://127.0.0.1:${upstream.address.port}/music/bad.m3u8")
            client.newCall(Request.Builder().url(bad).build()).execute().use { assertEquals(502, it.code) }
        } finally {
            proxy.close()
            upstream.stop(0)
        }
    }

    @Test fun bundledVlcAdvancesThroughProxiedHls() {
        val fixture = File("build/vk-hls-check")
        assumeTrue("Run the HLS fixture setup first", File(fixture, "index.m3u8").isFile)
        val factory = Vlc.createFactory()
        assumeTrue("VLC is not available on this host", factory != null)
        val upstream = HttpServer.create(InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0)
        val events = CopyOnWriteArrayList<String>()
        upstream.createContext("/") { ex ->
            val name = ex.requestURI.path.removePrefix("/")
            events += "request:$name"
            val file = File(fixture, name)
            if (!file.isFile || '/' in name || '\\' in name) ex.sendResponseHeaders(404, -1)
            else {
                val data = file.readBytes()
                ex.responseHeaders.add("Content-Type", if (name.endsWith(".m3u8")) "application/vnd.apple.mpegurl" else "video/mp2t")
                ex.sendResponseHeaders(200, data.size.toLong())
                ex.responseBody.use { it.write(data) }
            }
            ex.close()
        }
        upstream.start()
        val proxy = StreamProxy(OkHttpClient())
        val player = factory!!.mediaPlayers().newMediaPlayer()
        val advanced = CountDownLatch(1)
        try {
            player.audio().setVolume(0)
            player.events().addMediaPlayerEventListener(object : MediaPlayerEventAdapter() {
                override fun timeChanged(mediaPlayer: MediaPlayer, newTime: Long) { if (newTime > 200) advanced.countDown() }
                override fun playing(mediaPlayer: MediaPlayer) { events += "playing" }
                override fun error(mediaPlayer: MediaPlayer) { events += "error" }
                override fun finished(mediaPlayer: MediaPlayer) { events += "finished" }
            })
            assertTrue(player.media().play(proxy.register("http://127.0.0.1:${upstream.address.port}/index.m3u8"), ":no-video", ":aout=dummy"))
            val progressed = advanced.await(15, TimeUnit.SECONDS)
            assertTrue("VLC did not advance through proxied HLS: ${events.joinToString()}", progressed)
        } finally {
            player.release()
            factory.release()
            proxy.close()
            upstream.stop(0)
        }
    }
}

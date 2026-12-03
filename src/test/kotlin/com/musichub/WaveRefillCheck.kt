package com.musichub

import com.musichub.desktop.AppGraph
import com.musichub.playback.PlaybackEngine
import com.musichub.playback.StreamProxy
import com.musichub.playback.StreamResolver
import com.musichub.playback.Vlc
import com.musichub.yandex.YandexApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import java.io.ByteArrayInputStream
import java.io.File
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.ConcurrentLinkedQueue
import javax.sound.sampled.AudioFileFormat
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioInputStream
import javax.sound.sampled.AudioSystem

/** Real VLC playback with a local fake Yandex response arriving after the first track ends. */
fun main() {
    try { runBlocking { checkWaveRefill() } }
    catch (e: Throwable) { e.printStackTrace(); kotlin.system.exitProcess(1) }
    kotlin.system.exitProcess(0)
}

private suspend fun checkWaveRefill() {
    val dir = Files.createTempDirectory("unison-wave-check-").toFile()
    System.setProperty("unison.dataDir", dir.absolutePath)
    System.setProperty("compose.application.resources.dir", File("build/vlc-resources/windows").absolutePath)
    val audio = File(dir, "sample.wav")
    val rate = 44100
    val bytes = ByteArray(rate * 4 * 2)
    AudioInputStream(ByteArrayInputStream(bytes), AudioFormat(rate.toFloat(), 16, 1, true, false), (bytes.size / 2).toLong()).use {
        AudioSystem.write(it, AudioFileFormat.Type.WAVE, audio)
    }
    val calls = AtomicInteger()
    val feedback = ConcurrentLinkedQueue<Pair<String, String?>>()
    val fast = System.getProperty("unison.wave.fast") == "true"
    val http = OkHttpClient.Builder().addInterceptor { chain ->
        val request = chain.request()
        if (request.url.encodedPath.endsWith("/feedback")) {
            val payload = Buffer().also { request.body?.writeTo(it) }.readUtf8()
            feedback.add(payload to request.url.queryParameter("batch-id"))
        }
        val body = if (request.url.encodedPath.endsWith("/tracks")) {
            val n = calls.incrementAndGet()
            if (n == 2 && !fast) Thread.sleep(7000)
            val id = if (n == 1) "1" else "2"
            """{"result":{"batchId":"batch$id","sequence":[{"track":{"id":"$id","title":"Track $id","artists":[{"name":"Test"}],"durationMs":4000}}]}}"""
        } else """{"result":{}}"""
        Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
            .body(body.toResponseBody("application/json".toMediaType())).build()
    }.build()
    val graph = AppGraph()
    graph.settings.update { it.copy(yandexToken = "test", yandexUid = 1, sphereMotion = false, crossfadeEnabled = false, mixYoutubeInWave = false) }
    val yandex = YandexApi(http, graph.settings)
    val resolver = StreamResolver(graph.settings, yandex, graph.vk, graph.youtube, graph.soundcloud) { audio }
    val factory = Vlc.createFactory() ?: error("VLC unavailable")
    val engine = PlaybackEngine(factory, graph.settings, resolver, StreamProxy(http), yandex, graph.vk, graph.youtube, graph.favorites, graph.stats)
    try {
        engine.startWave()
        withTimeout(20_000) { engine.state.first { it.track?.sourceId == "1" && it.isPlaying } }
        val resumed = withTimeout(25_000) { engine.state.first { it.track?.sourceId == "2" && it.isPlaying } }
        check(calls.get() >= 2)
        withTimeout(5_000) {
            while (feedback.none { (body, batch) -> body.contains("trackFinished") && body.contains("\"trackId\":\"1\"") && batch == "batch1" }) delay(50)
        }
        println("Delayed wave refill resumed VLC automatically at index ${resumed.index}")
        println("First track feedback used its original batch after prefetch")
    } finally {
        engine.release()
        graph.scope.cancel()
    }
}

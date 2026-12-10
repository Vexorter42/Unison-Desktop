package com.musichub.vk

import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class VkStreamUrlTest {
    @Test fun preservesHlsUrlAndQuery() {
        val response = Json.parseToJsonElement("""[{"url":"https://example.com/audio/index.m3u8?extra=abc"}]""")
        assertEquals("https://example.com/audio/index.m3u8?extra=abc", vkStreamUrl(response))
    }

    @Test fun preservesProgressiveUrl() {
        val response = Json.parseToJsonElement("""[{"url":"https://example.com/audio.mp3"}]""")
        assertEquals("https://example.com/audio.mp3", vkStreamUrl(response))
    }

    @Test fun rejectsUnavailableTrack() {
        assertFailsWith<VkException> { vkStreamUrl(Json.parseToJsonElement("""[{"url":""}]""")) }
        assertFailsWith<VkException> { vkStreamUrl(Json.parseToJsonElement("[]")) }
    }
}

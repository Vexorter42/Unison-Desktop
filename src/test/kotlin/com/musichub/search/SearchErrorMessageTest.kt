package com.musichub.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchErrorMessageTest {
    @Test fun `youtube html error is readable and does not expose request URL`() {
        val text = searchErrorMessage("YouTube", Exception("Got HTML document, expected JSON response (latest url was: \"https://music.youtube.com/youtubei/v1/search\")"))
        assertTrue(text.contains("подключение"))
        assertFalse(text.contains("https://"))
    }

    @Test fun `service prefix is not repeated`() {
        assertEquals("ВК: ошибка 1117", searchErrorMessage("ВК", Exception("ВК: ошибка 1117")))
        assertEquals("Яндекс: offline", searchErrorMessage("Яндекс", Exception("offline")))
    }
}

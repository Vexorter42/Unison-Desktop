package com.musichub.ui.screens

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runDesktopComposeUiTest
import com.musichub.data.model.Source
import com.musichub.search.SearchCategory
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalTestApi::class)
class SearchSourceSelectorTest {
    @Test fun `selecting VK invokes callback and unsupported categories hide it`() = runDesktopComposeUiTest(width = 1000, height = 300) {
        var selected: Source? = null
        setContent { SearchSourceSelector(SearchCategory.TRACKS, null) { selected = it } }
        onNodeWithText("ВКонтакте").performClick()
        assertEquals(Source.VK, selected)
    }

    @Test fun `artist search does not show unsupported VK filter`() = runDesktopComposeUiTest(width = 1000, height = 300) {
        setContent { SearchSourceSelector(SearchCategory.ARTISTS, null) { } }
        onNodeWithText("ВКонтакте").assertDoesNotExist()
    }
}

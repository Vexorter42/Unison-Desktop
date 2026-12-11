package com.musichub

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runDesktopComposeUiTest
import com.musichub.data.model.Source
import com.musichub.data.model.Track
import com.musichub.desktop.AppGraph
import com.musichub.search.SearchCategory
import com.musichub.ui.LocalEngine
import com.musichub.ui.LocalGraph
import com.musichub.ui.PlayerBar
import com.musichub.ui.SidePanel
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.file.Files

@OptIn(ExperimentalTestApi::class)
class PlayerSearchActionsTest {
    @Test fun playerActionsRequestCorrectSearch() {
        val dir = Files.createTempDirectory("unison-player-search-").toFile()
        System.setProperty("unison.dataDir", dir.path)
        val graph = AppGraph()
        val engine = graph.engine ?: error("VLC не найден")
        val track = Track(Source.LOCAL, "missing-test-track", "MONTAGEM ZETORIA XST", "XST, DJ K3YVE, ZxK",
            artistNames = listOf("XST", "DJ K3YVE", "ZxK"))
        try {
            runDesktopComposeUiTest(width = 1200, height = 600, testTimeout = kotlin.time.Duration.parse("20s")) {
                setContent {
                    CompositionLocalProvider(LocalGraph provides graph, LocalEngine provides engine) {
                        PlayerBar(SidePanel.NONE, onPanel = {}, onOpenPlayer = {}, onOpenEqualizer = {})
                    }
                }
                engine.playTracks(listOf(track))
                waitUntil(timeoutMillis = 5000) { engine.state.value.track != null }
                onNodeWithText("MONTAGEM ZETORIA XST").performClick()
                assertEquals(SearchCategory.TRACKS, graph.pendingSearch.value?.category)
                assertEquals("MONTAGEM ZETORIA XST XST, DJ K3YVE, ZxK", graph.pendingSearch.value?.query)
                graph.pendingSearch.value = null
                onNodeWithText("XST, DJ K3YVE, ZxK").performClick()
                onNodeWithText("XST").performClick()
                waitUntil(timeoutMillis = 5000) { graph.pendingSearch.value != null }
                assertEquals(SearchCategory.ARTISTS, graph.pendingSearch.value?.category)
                assertEquals("XST", graph.pendingSearch.value?.query)
            }
        } finally {
            engine.release()
            graph.scope.cancel()
            dir.deleteRecursively()
            System.clearProperty("unison.dataDir")
        }
    }
}

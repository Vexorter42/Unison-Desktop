package com.musichub.search

import com.musichub.data.model.Source
import com.musichub.data.model.Track
import kotlin.test.Test
import kotlin.test.assertEquals
import com.musichub.ui.screens.SearchState

class SearchRequestTest {
    @Test fun trackTitleOpensTrackSearchWithArtists() {
        val track = Track(Source.YANDEX, "123:1", "MONTAGEM ZETORIA XST", "XST, DJ K3YVE, ZxK")
        val request = SearchRequest.forTrack(track)
        assertEquals(SearchCategory.TRACKS, request.category)
        assertEquals("MONTAGEM ZETORIA XST XST, DJ K3YVE, ZxK", request.query)
    }

    @Test fun artistSelectionOpensArtistSearch() {
        val request = SearchRequest.forArtist("XST")
        assertEquals(SearchCategory.ARTISTS, request.category)
        assertEquals("XST", request.query)
        val state = SearchState()
        state.open(request)
        assertEquals(SearchCategory.ARTISTS, state.category)
        assertEquals("XST", state.query)
        assertEquals(1, state.autoRun)
    }
}

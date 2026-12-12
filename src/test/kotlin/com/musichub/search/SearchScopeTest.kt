package com.musichub.search

import com.musichub.data.model.Source
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import com.musichub.ui.screens.SearchState

class SearchScopeTest {
    @Test fun `explicit VK selection only queries VK even when other services are enabled`() {
        assertEquals(listOf(Source.VK), searchSourcesFor(SearchCategory.TRACKS, Source.VK, true, true, true))
    }

    @Test fun `all respects service preferences while explicit selection overrides them`() {
        assertEquals(listOf(Source.YANDEX, Source.VK), searchSourcesFor(SearchCategory.TRACKS, null, true, false, false))
        assertEquals(listOf(Source.YOUTUBE), searchSourcesFor(SearchCategory.TRACKS, Source.YOUTUBE, false, false, false))
    }

    @Test fun `artist and album searches expose only providers that support them`() {
        assertEquals(listOf(Source.YANDEX, Source.YOUTUBE), supportedSearchSources(SearchCategory.ARTISTS))
        assertEquals(emptyList<Source>(), searchSourcesFor(SearchCategory.ALBUMS, Source.VK, true, true, true))
    }

    @Test fun `opening artist search clears an incompatible track source`() {
        val state = SearchState().apply { source = Source.VK }
        state.open(SearchRequest("artist", SearchCategory.ARTISTS))
        assertNull(state.source)
        assertEquals(SearchCategory.ARTISTS, state.category)
    }
}

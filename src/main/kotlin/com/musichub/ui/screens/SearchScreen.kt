package com.musichub.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.musichub.data.model.Track
import com.musichub.data.model.Source
import com.musichub.search.CollectionSearchResult
import com.musichub.search.SearchCategory
import com.musichub.search.SearchRequest
import com.musichub.search.SearchResult
import com.musichub.search.supportedSearchSources
import com.musichub.ui.Hint
import com.musichub.ui.LocalEngine
import com.musichub.ui.LocalGraph
import com.musichub.ui.TrackRow
import com.musichub.ui.glassFill
import com.musichub.ui.onEnter
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Состояние поиска живёт выше экрана, чтобы результаты не пропадали при переходах. */
class SearchState {
    var query by mutableStateOf("")
    var category by mutableStateOf(SearchCategory.TRACKS)
    var source by mutableStateOf<Source?>(null)
    var results by mutableStateOf(SearchResult())
    var errors by mutableStateOf<List<String>>(emptyList())
    var loading by mutableStateOf(false)
    var searched by mutableStateOf(false)
    /** Счётчик «запустить поиск снаружи» (клик по исполнителю): экран следит и запускает. */
    var autoRun by mutableStateOf(0)

    fun open(request: SearchRequest) {
        category = request.category
        if (source != null && source !in supportedSearchSources(category)) source = null
        query = request.query
        autoRun++
    }
}

@Composable
fun SearchScreen(state: SearchState, openCollection: (CollectionSearchResult) -> Unit) {
    val graph = LocalGraph.current
    val engine = LocalEngine.current
    val history by graph.searchHistory.items.collectAsState()
    val scope = rememberCoroutineScope()
    var job by remember { mutableStateOf<Job?>(null) }
    val focus = remember { FocusRequester() }
    val displayedTracks = state.results.tracks
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    fun run() {
        val q = state.query.trim()
        if (q.isEmpty()) return
        val category = state.category
        val source = state.source
        job?.cancel()
        job = scope.launch {
            graph.searchHistory.add(q)
            state.loading = true
            state.results = SearchResult()
            state.errors = emptyList()
            val r = graph.search.search(q, category, source) { partial ->
                state.results = partial
                state.errors = partial.errors
            }
            state.results = r
            state.errors = r.errors
            state.loading = false
            state.searched = true
        }
    }

    // Клик по исполнителю в плеере или меню трека — запрос уже вписан, осталось запустить
    LaunchedEffect(state.autoRun) { if (state.autoRun > 0) run() }

    Column(Modifier.fillMaxSize().padding(horizontal = 32.dp, vertical = 24.dp)) {
        Text("Поиск", fontSize = 32.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(16.dp))
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(glassFill(strong = true)).padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.Search, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.size(10.dp))
            Box(Modifier.weight(1f)) {
                if (state.query.isEmpty()) Text("Трек, автор, альбом или плейлист", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 16.sp)
                BasicTextField(
                    value = state.query,
                    onValueChange = { state.query = it },
                    singleLine = true,
                    textStyle = TextStyle(color = MaterialTheme.colorScheme.onSurface, fontSize = 16.sp),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.onSurface),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus).onEnter { run() },
                )
            }
            if (state.loading) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onSurface)
        }
        if (state.errors.isNotEmpty()) {
            Text(
                state.errors.joinToString("\n"),
                color = MaterialTheme.colorScheme.error,
                fontSize = 12.sp,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SearchCategory.entries.forEach { category ->
                com.musichub.ui.GlassChip(category.label, selected = state.category == category) {
                    state.category = category
                    if (state.source != null && state.source !in supportedSearchSources(category)) state.source = null
                    run()
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        SearchSourceSelector(state.category, state.source) { selected ->
            state.source = selected
            run()
        }
        Spacer(Modifier.height(8.dp))
        when {
            state.query.isBlank() && history.isNotEmpty() -> LazyColumn(contentPadding = PaddingValues(bottom = 16.dp)) {
                item {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("История поиска", fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        TextButton(onClick = graph.searchHistory::clear) { Text("Очистить") }
                    }
                }
                itemsIndexed(history, key = { _, query -> query.lowercase() }) { _, query ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { state.query = query; run() }
                            .padding(start = 10.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.History, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(query, Modifier.weight(1f).padding(horizontal = 12.dp), maxLines = 1)
                        IconButton(onClick = { graph.searchHistory.remove(query) }) {
                            Icon(Icons.Rounded.Close, "Удалить запрос", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
            state.results.tracks.isNotEmpty() || state.results.artists.isNotEmpty() || state.results.albums.isNotEmpty() || state.results.playlists.isNotEmpty() -> LazyColumn(contentPadding = PaddingValues(bottom = 16.dp)) {
                when (state.category) {
                    SearchCategory.TRACKS -> itemsIndexed(displayedTracks, key = { _, t -> t.key }) { i, t ->
                        TrackRow(t, index = i, onPlay = {
                            if (graph.settings.current.radioFromSearch) engine.startRadio(t)
                            else engine.playTracks(displayedTracks, i)
                        })
                    }
                    SearchCategory.ARTISTS -> itemsIndexed(state.results.artists, key = { _, a -> "${a.source}:${a.id}" }) { _, artist ->
                        androidx.compose.material3.ListItem(
                            headlineContent = { Text(artist.name) },
                            supportingContent = { Text(artist.subtitle) },
                            leadingContent = { Icon(Icons.Rounded.Person, null, tint = MaterialTheme.colorScheme.primary) },
                            modifier = Modifier.clickable {
                                state.category = SearchCategory.TRACKS
                                state.query = artist.name
                                run()
                            },
                        )
                    }
                    SearchCategory.ALBUMS -> itemsIndexed(state.results.albums, key = { _, a -> "${a.source}:${a.id}" }) { _, album ->
                        CollectionRow(album) { openCollection(album) }
                    }
                    SearchCategory.PLAYLISTS -> itemsIndexed(state.results.playlists, key = { _, p -> "${p.source}:${p.id}" }) { _, playlist ->
                        CollectionRow(playlist) { openCollection(playlist) }
                    }
                }
            }
            state.searched && !state.loading -> Hint(if (state.errors.isNotEmpty()) "Не удалось выполнить поиск" else "Ничего не нашлось")
            !state.searched -> Hint("Одинаковые треки из разных сервисов склеиваются в одну строку — значки показывают, где ещё он есть")
        }
    }
}

@Composable
internal fun SearchSourceSelector(category: SearchCategory, selected: Source?, onSelect: (Source?) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        com.musichub.ui.GlassChip("Все", selected = selected == null) { onSelect(null) }
        supportedSearchSources(category).forEach { source ->
            com.musichub.ui.GlassChip(source.label, selected = selected == source) { onSelect(source) }
        }
    }
}

@Composable
private fun CollectionRow(item: CollectionSearchResult, onClick: () -> Unit) {
    androidx.compose.material3.ListItem(
        headlineContent = { Text(item.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = { Text(item.subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        leadingContent = {
            Icon(if (item.kind.name == "ALBUM") Icons.Rounded.Album else Icons.Rounded.PlaylistPlay, null, tint = MaterialTheme.colorScheme.primary)
        },
        modifier = Modifier.clickable(onClick = onClick),
    )
}

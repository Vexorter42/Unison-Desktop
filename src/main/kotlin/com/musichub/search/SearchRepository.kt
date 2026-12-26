package com.musichub.search

import com.musichub.data.SettingsRepository
import com.musichub.data.model.Source
import com.musichub.data.model.Track
import com.musichub.data.model.TrackRef
import com.musichub.soundcloud.SoundCloudApi
import com.musichub.vk.VkApi
import com.musichub.yandex.YandexApi
import com.musichub.youtube.YouTubeApi
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

/** Единый поиск: Яндекс + ВК + YouTube + SoundCloud, одинаковые треки склеиваются в один. */
class SearchRepository(
    private val yandex: YandexApi,
    private val vk: VkApi,
    private val youtube: YouTubeApi,
    private val soundcloud: SoundCloudApi,
    private val settings: SettingsRepository,
) {
    suspend fun search(query: String, category: SearchCategory = SearchCategory.TRACKS, source: Source? = null, onPartial: (SearchResult) -> Unit = {}): SearchResult = coroutineScope {
        val s = settings.current
        val requested = searchSourcesFor(category, source, s.searchVk, s.searchYoutube, s.searchSoundcloud)
        when (category) {
            SearchCategory.TRACKS -> searchTracks(query, s, requested, source != null, onPartial)
            SearchCategory.ARTISTS -> {
                val sources: List<Pair<String, suspend () -> List<ArtistSearchResult>>> = buildList {
                    if (Source.YANDEX in requested) add("Яндекс" to { yandex.searchArtists(query) })
                    if (Source.YOUTUBE in requested) add("YouTube" to { youtube.searchArtists(query) })
                }
                searchSources(sources, onPartial) { results ->
                SearchResult(
                    artists = SearchRelevance.rank(query, results.flatMap { it.second.getOrDefault(emptyList()) }.distinctBy { "${it.source}:${it.id}" }) { it.name },
                    errors = results.mapNotNull { (name, r) -> r.exceptionOrNull()?.let { searchErrorMessage(name, it) } },
                )
                }
            }
            SearchCategory.ALBUMS -> {
                val sources: List<Pair<String, suspend () -> List<CollectionSearchResult>>> = buildList {
                    if (Source.YANDEX in requested) add("Яндекс" to { yandex.searchAlbums(query) })
                    if (Source.YOUTUBE in requested) add("YouTube" to { youtube.searchAlbums(query) })
                }
                searchSources(sources, onPartial) { results ->
                SearchResult(
                    albums = results.flatMap { it.second.getOrDefault(emptyList()) }.distinctBy { "${it.source}:${it.id}" },
                    errors = results.mapNotNull { (name, r) -> r.exceptionOrNull()?.let { searchErrorMessage(name, it) } },
                )
                }
            }
            SearchCategory.PLAYLISTS -> {
                val sources: List<Pair<String, suspend () -> List<CollectionSearchResult>>> = buildList {
                    if (Source.YANDEX in requested) add("Яндекс" to { yandex.searchPlaylists(query) })
                    if (Source.YOUTUBE in requested) add("YouTube" to { youtube.searchPlaylists(query) })
                }
                searchSources(sources, onPartial) { results ->
                SearchResult(
                    playlists = results.flatMap { it.second.getOrDefault(emptyList()) }.distinctBy { "${it.source}:${it.id}" },
                    errors = results.mapNotNull { (name, r) -> r.exceptionOrNull()?.let { searchErrorMessage(name, it) } },
                )
                }
            }
        }
    }

    private suspend fun <T> searchSources(
        sources: List<Pair<String, suspend () -> T>>,
        onPartial: (SearchResult) -> Unit,
        combine: (List<Pair<String, Result<T>>>) -> SearchResult,
    ): SearchResult = combine(collectSearchSources(sources) { onPartial(combine(it)) })

    private suspend fun searchTracks(query: String, s: com.musichub.data.AppSettings, requested: List<Source>, explicitlySelected: Boolean, onPartial: (SearchResult) -> Unit): SearchResult {
        fun combine(results: List<Pair<String, Result<List<Track>>>>): SearchResult {
        var merged = emptyList<Track>()
        for ((_, r) in results) merged = merge(merged, r.getOrDefault(emptyList()))
        return SearchResult(
            tracks = SearchRelevance.rankTracks(query, merged),
            errors = results.mapNotNull { (name, r) -> r.exceptionOrNull()?.let { searchErrorMessage(name, it) } },
        )
        }
        val sources: List<Pair<String, suspend () -> List<Track>>> = buildList {
            if (Source.YANDEX in requested) add("Яндекс" to { yandex.search(query) })
            if (Source.VK in requested) add("ВК" to {
                if (s.vkLoggedIn) vk.search(query)
                else if (explicitlySelected) throw IllegalStateException("Войдите во ВКонтакте в настройках")
                else emptyList()
            })
            if (Source.YOUTUBE in requested) add("YouTube" to { youtube.search(query) })
            if (Source.SOUNDCLOUD in requested) add("SoundCloud" to { soundcloud.search(query) })
        }
        return combine(collectSearchSources(sources) { onPartial(combine(it)) })
    }

    suspend fun loadCollection(item: CollectionSearchResult): List<Track> = when (item.source) {
        Source.YANDEX -> when (item.kind) {
            CollectionKind.ALBUM -> yandex.albumTracks(item.id)
            CollectionKind.PLAYLIST -> item.id.split(':').let { yandex.playlistTracks(it[0], it[1].toLong()) }
        }
        Source.YOUTUBE -> youtube.playlist(item.url ?: item.id).second
        else -> emptyList()
    }

    fun merge(base: List<Track>, extra: List<Track>): List<Track> {
        val result = base.toMutableList()
        val added = mutableListOf<Track>()
        for (t in extra) {
            val idx = result.indexOfFirst { existing ->
                existing.source != t.source && existing.alternates.none { it.source == t.source } && TrackMatcher.canMerge(existing, t)
            }
            if (idx >= 0) {
                val e = result[idx]
                result[idx] = e.copy(alternates = e.alternates + TrackRef(t.source, t.sourceId))
            } else {
                added += t
            }
        }
        return result + added
    }

    /**
     * Похожие треки: станция Яндекса «радио по треку» (если есть вход) + похожие с YouTube.
     * Трек из любого сервиса сначала сопоставляется с Яндексом/YouTube.
     */
    suspend fun similar(seed: Track): List<Track> = coroutineScope {
        val ya = async {
            runCatching {
                if (!settings.current.yandexLoggedIn) return@runCatching emptyList()
                val yandexId = when (seed.source) {
                    Source.YANDEX -> seed.yandexId
                    else -> seed.alternates.firstOrNull { it.source == Source.YANDEX }?.sourceId?.substringBefore(':')
                        ?: findOnYandex(seed)?.yandexId
                } ?: return@runCatching emptyList()
                yandex.stationTracks("track:$yandexId", seed.yandexId).tracks
            }.getOrDefault(emptyList())
        }
        val yt = async {
            runCatching {
                val videoId = when (seed.source) {
                    Source.YOUTUBE -> seed.sourceId
                    else -> seed.alternates.firstOrNull { it.source == Source.YOUTUBE }?.sourceId
                        ?: youtube.findMatch(seed)?.sourceId
                } ?: return@runCatching emptyList()
                youtube.related(videoId)
            }.getOrDefault(emptyList())
        }
        (ya.await() + yt.await()).filter { it.key != seed.key }.distinctBy { it.key }
    }

    private suspend fun findOnYandex(t: Track): Track? {
        val q = TrackMatcher.splitYoutube(t)
        val results = runCatching { yandex.search("${q.artists} ${q.title}") }.getOrNull() ?: return null
        return TrackMatcher.best(q, results, threshold = 0.65)
    }
}

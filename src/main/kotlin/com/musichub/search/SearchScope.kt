package com.musichub.search

import com.musichub.data.model.Source

internal fun supportedSearchSources(category: SearchCategory): List<Source> = when (category) {
    SearchCategory.TRACKS -> listOf(Source.YANDEX, Source.VK, Source.YOUTUBE, Source.SOUNDCLOUD)
    SearchCategory.ARTISTS, SearchCategory.ALBUMS, SearchCategory.PLAYLISTS -> listOf(Source.YANDEX, Source.YOUTUBE)
}

internal fun searchSourcesFor(
    category: SearchCategory,
    selected: Source?,
    vkEnabled: Boolean,
    youtubeEnabled: Boolean,
    soundcloudEnabled: Boolean,
): List<Source> {
    val supported = supportedSearchSources(category)
    if (selected != null) return supported.filter { it == selected }
    return supported.filter { source ->
        when (source) {
            Source.YANDEX -> true
            Source.VK -> vkEnabled
            Source.YOUTUBE -> youtubeEnabled
            Source.SOUNDCLOUD -> soundcloudEnabled
            Source.LOCAL -> false
        }
    }
}

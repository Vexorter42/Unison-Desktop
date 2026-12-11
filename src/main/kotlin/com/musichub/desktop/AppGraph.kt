package com.musichub.desktop

import com.musichub.data.Favorites
import com.musichub.data.Backup
import com.musichub.data.MyPlaylists
import com.musichub.data.OfflineDownloads
import com.musichub.data.PlayStats
import com.musichub.cloud.UnisonAccountSync
import com.musichub.data.SettingsRepository
import com.musichub.lyrics.LyricsRepository
import com.musichub.net.FallbackDns
import com.musichub.playback.PlaybackEngine
import com.musichub.playback.StreamProxy
import com.musichub.playback.StreamResolver
import com.musichub.playback.Vlc
import com.musichub.search.SearchRepository
import com.musichub.search.SearchRequest
import com.musichub.search.SearchHistory
import com.musichub.soundcloud.SoundCloudApi
import com.musichub.transfer.Sources
import com.musichub.transfer.TransferRepository
import com.musichub.ui.ImageLoader
import com.musichub.update.Updater
import com.musichub.vk.VkApi
import com.musichub.yandex.YandexApi
import com.musichub.youtube.YouTubeApi
import com.musichub.youtube.YtMusicApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.swing.Swing
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/** Ручной DI: все синглтоны приложения в одном месте. */
class AppGraph {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Swing)

    /** DNS с запасным DoH: VPN вроде Happ может ломать системный DNS только для приложений. */
    val dns = FallbackDns()

    val http: OkHttpClient = OkHttpClient.Builder()
        .dns(dns)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .addInterceptor(YouTubeApi.streamUserAgentInterceptor)
        .build()

    /** Для потоков: читать можно долго (пауза), а VLC сам решает, когда закрыть соединение. */
    private val streamHttp: OkHttpClient = http.newBuilder().readTimeout(5, TimeUnit.MINUTES).build()

    val settings = SettingsRepository()
    val yandex = YandexApi(http, settings)
    internal val vkHttp = com.musichub.vk.vkSafeClient(http)
    val vk = VkApi(vkHttp, settings)
    val youtube = YouTubeApi()
    val soundcloud = SoundCloudApi()
    val ytMusic = YtMusicApi(http) { settings.current.ytCookie }
    val lyrics = LyricsRepository(http)
    val search = SearchRepository(yandex, vk, youtube, soundcloud, settings)
    val searchHistory = SearchHistory()
    val favorites = Favorites(yandex, youtube, ytMusic, vk)
    val images = ImageLoader(http)
    val myPlaylists = MyPlaylists()
    val stats = PlayStats()
    val backup by lazy { Backup(settings, favorites, myPlaylists, stats) }
    val accountSync by lazy { UnisonAccountSync(this) }
    val sources by lazy { Sources(this) }
    val transfer by lazy { TransferRepository(this) }
    val browserLogin = BrowserLogin(http)
    val updater = Updater(http)

    /** Закрыть приложение так же, как крестиком окна (ставит Main). */
    var requestExit: () -> Unit = {}

    /** Запрос, который надо открыть в поиске (клик по исполнителю). */
    val pendingSearch = kotlinx.coroutines.flow.MutableStateFlow<SearchRequest?>(null)

    /** Трек, для которого надо показать экран похожих (клик по названию). */
    val pendingSimilar = kotlinx.coroutines.flow.MutableStateFlow<com.musichub.data.model.Track?>(null)

    private val resolver: StreamResolver = StreamResolver(settings, yandex, vk, youtube, soundcloud) { key -> offlineDownloads.pathFor(key) }
    val offlineDownloads: OfflineDownloads by lazy { OfflineDownloads(streamHttp, { track -> resolver.resolve(track).url }) }
    private val proxy = StreamProxy(streamHttp)

    /** null — не нашёлся VLC: интерфейс покажет, что делать. Ленивый: VLC запускается в фоне, уже после показа окна. */
    val engine: PlaybackEngine? by lazy {
        Vlc.createFactory()?.let { factory ->
            PlaybackEngine(factory, settings, resolver, proxy, yandex, vk, youtube, favorites, stats)
        }
    }
}

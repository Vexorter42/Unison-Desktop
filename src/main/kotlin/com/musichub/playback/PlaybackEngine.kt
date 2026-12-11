package com.musichub.playback

import com.musichub.data.Favorites
import com.musichub.data.EqualizerConfig
import com.musichub.data.PlayEvent
import com.musichub.data.PlayStats
import com.musichub.data.SettingsRepository
import com.musichub.data.WaveSource
import com.musichub.data.model.Source
import com.musichub.data.model.Track
import com.musichub.search.TrackMatcher
import com.musichub.yandex.YandexApi
import com.musichub.vk.VkApi
import com.musichub.youtube.YouTubeApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uk.co.caprica.vlcj.factory.MediaPlayerFactory
import uk.co.caprica.vlcj.player.base.MediaPlayer
import uk.co.caprica.vlcj.player.base.MediaPlayerEventAdapter
import uk.co.caprica.vlcj.player.base.Equalizer
import java.util.concurrent.Executors
import java.io.File
import com.musichub.data.AppDirs
import com.musichub.data.writeAtomic

@kotlinx.serialization.Serializable
enum class RepeatMode { OFF, ALL, ONE }

data class PlayerState(
    val track: Track? = null,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val crossfading: Boolean = false,
    val error: String? = null,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val hasNext: Boolean = false,
    val waveMode: Boolean = false,
    val waveSource: WaveSource? = null,
    /** «Моя волна», «Радио: …» или null, если играет обычная очередь. */
    val radioTitle: String? = null,
    val viaFallback: Boolean = false,
    val shuffle: Boolean = false,
    val repeat: RepeatMode = RepeatMode.OFF,
    val volume: Int = 80,
    val queue: List<Track> = emptyList(),
    val index: Int = -1,
)

/**
 * Сердце плеера: libVLC + очередь + Моя волна с отзывами Яндексу + замена источника, если трек не играет.
 * Вся логика крутится на одном потоке [engineThread], чтобы не ловить гонок с событиями VLC.
 */
class PlaybackEngine(
    private val vlcFactory: MediaPlayerFactory,
    private val settings: SettingsRepository,
    private val resolver: StreamResolver,
    private val proxy: StreamProxy,
    private val yandex: YandexApi,
    private val vk: VkApi,
    private val youtube: YouTubeApi,
    private val favorites: Favorites,
    private val stats: PlayStats,
) {
    private val engineThread = Executors.newSingleThreadExecutor { r -> Thread(r, "playback").apply { isDaemon = true } }
        .asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + engineThread)
    private val lastPlaybackFile = File(AppDirs.root, "last-playback.json")
    private val snapshotFile = File(AppDirs.root, "playback-snapshot.json")

    private val player: MediaPlayer = vlcFactory.mediaPlayers().newMediaPlayer()
    private val equalizerApi = vlcFactory.equalizer()
    val equalizerFrequencies: List<Float> = equalizerApi.bands()
    private var activeEqualizer: Equalizer? = null
    private var appliedEqualizer: EqualizerConfig? = null

    /**
     * Звук через приложение, чтобы сфера Моей волны видела басы. Включается при запуске, если включена
     * «Живая сфера»; иначе (или если звуковое устройство не открылось) звук выводит сам VLC.
     */
    private val bassMeter: BassMeter? = if (settings.current.sphereMotion) BassMeter.open(settings.current.volume) else null
    private var vlcOutputVolume = settings.current.volume

    /** Сила басов 0..1 (0, если звук выводит VLC). */
    val bassLevel: Float get() = bassMeter?.level ?: 0f

    /** Сколько блоков звука прошло через приложение (для проверки). */
    val audioBlocks: Long get() = bassMeter?.blocks ?: 0

    /** Пик сигнала, ушедшего в звуковую карту (для проверки). */
    val audioOutputPeak: Int get() = bassMeter?.outputPeak ?: 0

    /** Сфера может реагировать на басы — звук идёт через приложение. */
    val bassAvailable: Boolean get() = bassMeter != null

    private val _state = MutableStateFlow(PlayerState(volume = settings.current.volume))
    val state: StateFlow<PlayerState> = _state.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    // ---------- Очередь ----------

    private var queue: List<Track> = emptyList()
    /** Порядок воспроизведения: индексы [queue] (при перемешивании — случайный). */
    private var order: List<Int> = emptyList()
    private var pos = -1
    private var shuffle = false
    private var repeat = RepeatMode.OFF
    private var loadJob: Job? = null
    /** Адрес потока, который сейчас открыт в VLC. */
    @Volatile private var currentMrl: String? = null
    private var handledEndMrl: String? = null
    private var viaFallback = false
    /** Попытка проиграть текущий трек: 0 — свой сервис, 1 — уже пробуем замену. */
    private var attempt = 0
    private var consecutiveErrors = 0
    private var buffering = false
    private var playbackError: String? = null
    private var restorePositionMs: Long? = null
    private var restoreIndex: Int? = null
    private var restoreTrackKey: String? = null
    private var fadeJob: Job? = null
    private var fadePlayer: MediaPlayer? = null
    private var fadeTrackKey: String? = null
    private var fadePreparedUrl: String? = null
    private var fadeFailedKey: String? = null
    private var fadeStarted = false
    private var fadeStartRemaining = 0L
    private var fadeGain = 1f

    // ---------- Моя волна ----------

    private var waveMode = false
    private val radioSession = RadioSession()
    private var radioProvider: WaveSource? = null
    private var waveSource: WaveSource? = null
    /** Станция Яндекса текущего радио (null — радио из похожих на YouTube) и его название. */
    private var radioStation: String? = null
    private var radioTitle: String? = null
    private var waveBatchId: String? = null
    private var waveLoadingToken: Long? = null
    private var waveWaiting = false
    private var waveAtEnd = false
    private val waveBatches = mutableMapOf<String, String?>()
    private val recentKeys = ArrayDeque<String>()

    // ---------- Текущее прослушивание (для отзывов волне) ----------

    private var cur: Track? = null
    private var curPlayedMs = 0L
    private var curStartedAt = 0L
    /** Счётчик треков волны — для подмешивания YouTube через каждые mixEvery. */
    private var waveCounter = 0
    private var curFromWave = false
    private var curStation: String? = null
    private var curBatchId: String? = null

    private val current: Track? get() = order.getOrNull(pos)?.let { queue.getOrNull(it) }

    init {
        val saved = runCatching { snapshotJson.decodeFromString(PlaybackSnapshot.serializer(), snapshotFile.readText()) }.getOrNull()
        if (saved != null && saved.tracks.isNotEmpty()) {
            queue = saved.tracks
            order = queue.indices.toList()
            pos = saved.index.coerceIn(order.indices)
            shuffle = saved.shuffle
            repeat = saved.repeat
            waveMode = saved.waveMode && saved.provider != null
            radioProvider = saved.provider
            waveSource = saved.waveSource
            radioStation = saved.station
            radioTitle = saved.title
            waveBatchId = saved.batchId
            restorePositionMs = saved.positionMs.coerceAtLeast(0)
            restoreIndex = pos
            restoreTrackKey = current?.key
            publish()
        } else runCatching { Track.fromJson(lastPlaybackFile.readText()) }.getOrNull()?.let { track ->
            queue = listOf(track); order = listOf(0); pos = 0; publish()
        }
        // Громкость применяет BassMeter (true — VLC передаёт её в setVolume, а не режет сэмплы сам)
        bassMeter?.let { player.audio().callback(BassMeter.VLC_FORMAT, BassMeter.RATE, BassMeter.CHANNELS, it, true) }
        player.events().addMediaPlayerEventListener(object : MediaPlayerEventAdapter() {
            override fun playing(mediaPlayer: MediaPlayer) = post {
                restorePositionMs?.let { position ->
                    if (restoreIndex == pos && position > 0) player.controls().setTime(position)
                    restorePositionMs = null
                    restoreIndex = null
                    restoreTrackKey = null
                }
                buffering = false
                consecutiveErrors = 0
                applyVolume()
                publish()
            }

            override fun paused(mediaPlayer: MediaPlayer) = post { publish() }
            override fun stopped(mediaPlayer: MediaPlayer) = post { publish() }
            override fun buffering(mediaPlayer: MediaPlayer, newCache: Float) = post {
                val b = newCache < 100f
                if (b != buffering) {
                    buffering = b
                    publish()
                }
            }

            // События старого трека могут прийти, когда уже грузится следующий, — их пропускаем
            override fun finished(mediaPlayer: MediaPlayer) = post { handleTrackEndedIfNeeded(fromEvent = true) }
            override fun error(mediaPlayer: MediaPlayer) = post { if (isCurrentMedia()) onTrackError() }
        })
        scope.launch { tickLoop() }
        if (bassMeter == null) scope.launch { volumeLoop() }
        scope.launch {
            settings.flow.map { it.equalizer }.distinctUntilChanged().collect { applyEqualizer(it) }
        }
    }

    private fun applyEqualizer(config: EqualizerConfig) {
        if (!config.enabled) {
            if (activeEqualizer != null) player.audio().setEqualizer(null)
            fadePlayer?.audio()?.setEqualizer(null)
            activeEqualizer = null
            appliedEqualizer = config
            return
        }
        val previous = appliedEqualizer
        val eq = activeEqualizer ?: equalizerApi.newEqualizer().also { fresh ->
            fresh.setPreamp(config.appliedPreamp())
            repeat(fresh.bandCount()) { i -> fresh.setAmp(i, config.bands.getOrElse(i) { 0f }.coerceIn(-12f, 12f)) }
            player.audio().setEqualizer(fresh)
            activeEqualizer = fresh
        }
        if (previous != null && activeEqualizer === eq && previous.enabled) {
            val preamp = config.appliedPreamp()
            if (previous.appliedPreamp() != preamp) eq.setPreamp(preamp)
            repeat(eq.bandCount()) { i ->
                val gain = config.bands.getOrElse(i) { 0f }.coerceIn(-12f, 12f)
                if (previous.bands.getOrElse(i) { 0f } != gain) eq.setAmp(i, gain)
            }
        }
        appliedEqualizer = config
        fadePlayer?.audio()?.setEqualizer(activeEqualizer)
    }

    private fun isCurrentMedia(): Boolean {
        val expected = currentMrl ?: return false
        val actual = player.media().info()?.mrl()
        val sameFile = actual?.startsWith("file:") == true && runCatching {
            java.io.File(java.net.URI(actual)).canonicalFile == java.io.File(expected).canonicalFile
        }.getOrDefault(false)
        return actual == expected || sameFile || (actual == null && player.status().state() == uk.co.caprica.vlcj.player.base.State.ENDED)
    }

    private fun playbackMrl(url: String): String =
        if (url.startsWith("file:")) java.io.File(java.net.URI(url)).absolutePath else proxy.register(url)

    /** VLC can miss its finished event on a few streams; poll ENDED as a backup and de-duplicate both paths. */
    private fun handleTrackEndedIfNeeded(fromEvent: Boolean = false) {
        val mrl = currentMrl ?: return
        if (handledEndMrl == mrl || !isCurrentMedia()) return
        val state = player.status().state()
        if (state != uk.co.caprica.vlcj.player.base.State.ENDED && !(fromEvent && state == uk.co.caprica.vlcj.player.base.State.STOPPED)) return
        handledEndMrl = mrl
        onTrackEnded()
    }

    private fun post(block: () -> Unit) {
        scope.launch { block() }
    }

    // ---------- Управление ----------

    fun playTracks(tracks: List<Track>, startIndex: Int = 0, shuffle: Boolean = false) = post {
        if (tracks.isEmpty()) return@post
        stopRadio()
        this.shuffle = shuffle
        queue = tracks
        val start = if (shuffle) tracks.indices.random() else startIndex.coerceIn(tracks.indices)
        if (shuffle) {
            order = listOf(start) + tracks.indices.filter { it != start }.shuffled()
            load(0)
        } else {
            order = tracks.indices.toList()
            load(start)
        }
    }

    fun playNext(t: Track) = post {
        if (queue.isEmpty()) return@post playNow(listOf(t))
        insertAfterCurrent(t)
        _messages.tryEmit("Следующим: ${t.title}")
        publish()
        savePlayback()
    }

    fun playFromSource(original: Track, selected: Track) = post {
        if (current?.key == original.key) {
            val index = order.getOrNull(pos) ?: return@post
            queue = queue.toMutableList().also { it[index] = selected }
            load(pos)
        } else playNow(listOf(selected))
    }

    fun enqueue(t: Track) = post {
        if (queue.isEmpty()) return@post playNow(listOf(t))
        queue = queue + t
        order = order + queue.lastIndex
        _messages.tryEmit("Добавлено в очередь: ${t.title}")
        publish()
        savePlayback()
    }

    private fun playNow(tracks: List<Track>) {
        queue = tracks
        order = tracks.indices.toList()
        load(0)
    }

    private fun insertAfterCurrent(t: Track) {
        queue = queue + t
        order = order.toMutableList().apply { add((pos + 1).coerceAtMost(size), queue.lastIndex) }
    }

    fun togglePlay() = post {
        when {
            player.status().isPlaying -> { savePlayback(); player.controls().setPause(true); fadePlayer?.controls()?.setPause(true) }
            current == null -> Unit
            player.status().state() == uk.co.caprica.vlcj.player.base.State.PAUSED -> { player.controls().setPause(false); fadePlayer?.controls()?.setPause(false) }
            waveMode && waveAtEnd -> { waveWaiting = true; maybeRefillWave() }
            else -> load(pos)
        }
        publish()
    }

    fun retryPlayback() = post { if (current != null) load(pos) }

    fun next() = post {
        cancelCrossfade()
        finishCurrent()
        advance(userSkip = true)
    }

    fun previous() = post {
        cancelCrossfade()
        if (player.status().time() > 3000 || pos <= 0) {
            player.controls().setTime(0)
        } else {
            finishCurrent()
            load(pos - 1)
        }
    }

    fun seekTo(ms: Long) = post {
        cancelCrossfade()
        if (restoreIndex == pos && currentMrl == null) restorePositionMs = ms.coerceAtLeast(0)
        else player.controls().setTime(ms.coerceAtLeast(0))
        _state.update { it.copy(positionMs = ms) }
        savePlayback()
    }

    /** Перейти к треку очереди (индекс в порядке воспроизведения, как в [PlayerState.queue]). */
    fun skipTo(index: Int) = post {
        if (index !in order.indices) return@post
        finishCurrent()
        load(index)
    }

    fun moveQueueItem(from: Int, to: Int) = post {
        if (from !in order.indices || to !in order.indices || from == to) return@post
        val currentIndex = order[pos]
        order = order.toMutableList().apply { add(to, removeAt(from)) }
        pos = order.indexOf(currentIndex)
        restoreIndex = restoreIndex?.let { pos }
        publish()
        savePlayback()
    }

    fun removeQueueItem(index: Int) = post {
        if (index !in order.indices || index == pos) return@post
        val removed = order[index]
        queue = queue.toMutableList().apply { removeAt(removed) }
        order = order.filterIndexed { i, _ -> i != index }.map { if (it > removed) it - 1 else it }
        if (index < pos) pos--
        restoreIndex = restoreIndex?.let { pos }
        publish()
        savePlayback()
    }

    fun setVolume(v: Int) = post {
        val vol = v.coerceIn(0, 100)
        _state.update { it.copy(volume = vol) }
        applyVolume()
        scope.launch(Dispatchers.IO) { settings.update { it.copy(volume = vol) } }
    }

    fun toggleShuffle() = post {
        if (waveMode) return@post
        shuffle = !shuffle
        val curIdx = order.getOrNull(pos)
        order = if (shuffle) {
            listOfNotNull(curIdx) + queue.indices.filter { it != curIdx }.shuffled()
        } else {
            queue.indices.toList()
        }
        pos = curIdx?.let { order.indexOf(it) } ?: -1
        if (restoreIndex != null) restoreIndex = pos
        publish()
        savePlayback()
    }

    fun cycleRepeat() = post {
        repeat = when (repeat) {
            RepeatMode.OFF -> RepeatMode.ALL
            RepeatMode.ALL -> RepeatMode.ONE
            RepeatMode.ONE -> RepeatMode.OFF
        }
        publish()
        savePlayback()
    }

    fun notify(message: String) {
        _messages.tryEmit(message)
    }

    // ---------- Моя волна и радио ----------

    fun startWave() = post {
        val token = radioSession.next()
        when (settings.current.waveSource) {
            WaveSource.YANDEX -> startYandexStation(YandexApi.WAVE, "Моя волна", seed = null, token = token, personalWave = true)
            WaveSource.YOUTUBE -> scope.launch { startYoutubeWave(token) }
            WaveSource.VK -> startVkWave(token)
        }
    }

    /**
     * Бесконечное радио «похожее на этот трек». Для Яндекса — его станция по треку (учится на пропусках),
     * для остального трек сначала ищется в Яндексе, иначе — похожие с YouTube.
     */
    fun startRadio(track: Track) = post {
        stopRadio()
        shuffle = false
        repeat = RepeatMode.OFF
        playNow(listOf(track))
        val token = radioSession.next()
        val title = "Радио: ${track.title}"
        scope.launch {
            val loggedIn = settings.current.yandexLoggedIn
            val yandexId = when {
                track.source == Source.YANDEX -> track.yandexId
                !loggedIn -> null
                else -> track.alternates.firstOrNull { it.source == Source.YANDEX }?.sourceId?.substringBefore(':')
                    ?: findOnYandex(track)?.yandexId
            }
            if (!radioSession.isCurrent(token)) return@launch
            if (yandexId != null && loggedIn) startYandexStation("track:$yandexId", title, seed = track, token = token)
            else startYoutubeRadio(track, title, token)
        }
    }

    private fun startYandexStation(station: String, title: String, seed: Track?, token: Long, personalWave: Boolean = false) = post {
        if (!settings.current.yandexLoggedIn) {
            _messages.tryEmit("Войдите в Яндекс, чтобы включить ${if (seed == null) "Мою волну" else "радио"}")
            return@post
        }
        scope.launch {
            try {
                if (personalWave) {
                    val s = settings.current
                    yandex.setWaveSettings(s.waveMood, s.waveDiversity, s.waveLanguage)
                }
                if (!radioSession.isCurrent(token)) return@launch
                val batch = yandex.stationTracks(station, seed?.yandexId)
                if (!radioSession.isCurrent(token)) return@launch
                if (batch.tracks.isEmpty()) {
                    _messages.tryEmit("Станция вернула пустой список")
                    return@launch
                }
                val keepSeed = seed != null && !personalWave
                if (keepSeed && !canAttachRadioSeed(seed.key, current?.key, queue.size, radioSession.isCurrent(token))) return@launch
                if (!keepSeed) finishCurrent()
                beginRadio(WaveSource.YANDEX, station, title, batch.batchId, personalWave, token)
                batch.tracks.forEach { waveBatches[it.key] = batch.batchId }
                scope.launch { yandex.waveFeedback("radioStarted", batch.batchId, station = station) }
                setRadioQueue(listOfNotNull(seed) + batch.tracks.filter { it.key != seed?.key }, keepSeed)
                if (personalWave && station == YandexApi.WAVE) scheduleMix(batch.tracks, token)
            } catch (e: Exception) {
                _messages.tryEmit("Не удалось запустить радио: ${e.message}")
            }
        }
    }

    private suspend fun startYoutubeRadio(seed: Track, title: String, token: Long, personalWave: Boolean = false) {
        try {
            val videoId = if (seed.source == Source.YOUTUBE) seed.sourceId
            else seed.alternates.firstOrNull { it.source == Source.YOUTUBE }?.sourceId ?: youtube.findMatch(seed)?.sourceId
            val related = videoId?.let { youtube.related(it) }.orEmpty()
            if (!radioSession.isCurrent(token)) return
            if (related.isEmpty()) {
                _messages.tryEmit("Не нашёл похожих треков для радио")
                return
            }
            val keepSeed = !personalWave
            if (keepSeed && !canAttachRadioSeed(seed.key, current?.key, queue.size, radioSession.isCurrent(token))) return
            if (!keepSeed) finishCurrent()
            beginRadio(WaveSource.YOUTUBE, station = null, title = title, batchId = null, personalWave = personalWave, token = token)
            setRadioQueue(listOf(seed) + related.filter { it.key != seed.key }.distinctBy { it.key }, keepSeed)
        } catch (e: Exception) {
            _messages.tryEmit("Не удалось запустить радио: ${e.message}")
        }
    }

    private suspend fun startYoutubeWave(token: Long) {
        val seed = state.value.track ?: stats.all().maxByOrNull { it.startedAt }
            ?.let { runCatching { Track.fromJson(it.trackJson) }.getOrNull() }
        if (seed == null) {
            if (radioSession.isCurrent(token)) _messages.tryEmit("Чтобы запустить волну YouTube, сначала включите любой трек")
            return
        }
        startYoutubeRadio(seed, "Моя волна", token, personalWave = true)
    }

    private fun startVkWave(token: Long) {
        if (!settings.current.vkLoggedIn) {
            _messages.tryEmit("Войдите во ВКонтакте, чтобы включить его рекомендации")
            return
        }
        scope.launch {
            try {
                val fresh = vk.recommendations()
                if (!radioSession.isCurrent(token)) return@launch
                if (fresh.isEmpty()) { _messages.tryEmit("ВК не вернул рекомендации"); return@launch }
                val tracks = uniqueRadioTracks(fresh, emptyList(), recentKeys)
                if (tracks.isEmpty()) { _messages.tryEmit("ВК пока не дал новых рекомендаций"); return@launch }
                finishCurrent()
                beginRadio(WaveSource.VK, null, "Моя волна", null, personalWave = true, token = token)
                setRadioQueue(tracks)
            } catch (e: Exception) {
                if (radioSession.isCurrent(token)) _messages.tryEmit("Волна ВК: ${e.message}")
            }
        }
    }

    private fun beginRadio(provider: WaveSource, station: String?, title: String, batchId: String?, personalWave: Boolean, token: Long) {
        if (!radioSession.isCurrent(token)) return
        waveCounter = 0
        waveMode = true
        radioProvider = provider
        waveSource = provider.takeIf { personalWave }
        radioStation = station
        radioTitle = title
        waveBatchId = batchId
        waveBatches.clear()
        waveWaiting = false
        waveAtEnd = false
    }

    private fun stopRadio() {
        radioSession.next()
        finishCurrent()
        waveMode = false
        radioProvider = null
        waveSource = null
        radioStation = null
        radioTitle = null
        waveBatches.clear()
        waveWaiting = false
        waveAtEnd = false
    }

    private fun setRadioQueue(tracks: List<Track>, keepSeed: Boolean = false) {
        val seedEnded = keepSeed && player.status().state() == uk.co.caprica.vlcj.player.base.State.ENDED
        shuffle = false
        repeat = RepeatMode.OFF
        queue = tracks
        order = tracks.indices.toList()
        if (!keepSeed) load(0)
        else if (seedEnded && tracks.size > 1) load(1)
        else { publish(); savePlayback() }
    }

    private fun maybeRefillWave() {
        if (!waveMode || order.size - pos > 3) return
        val token = radioSession.current()
        if (waveLoadingToken == token) return
        waveLoadingToken = token
        val provider = radioProvider
        val station = radioStation
        val initialCursor = when (provider) {
            WaveSource.YANDEX -> queue.lastOrNull { it.source == Source.YANDEX }?.yandexId
            WaveSource.YOUTUBE -> queue.lastOrNull { it.source == Source.YOUTUBE }?.sourceId
            else -> null
        }
        scope.launch {
            try {
                val batch = fetchRadioCandidates(initialCursor,
                    queued = { order.drop(pos.coerceAtLeast(0)).mapNotNull { queue.getOrNull(it)?.key } },
                    recent = { recentKeys }, isCurrent = { waveMode && radioSession.isCurrent(token) },
                    fetch = { cursor -> when (provider) {
                        WaveSource.YANDEX -> station?.let { yandex.stationTracks(it, cursor) }
                            ?.let { RadioBatch(it.tracks, it.batchId) } ?: RadioBatch(emptyList())
                        WaveSource.YOUTUBE -> RadioBatch(cursor?.let { youtube.related(it).take(10) }.orEmpty())
                        WaveSource.VK -> RadioBatch(vk.recommendations())
                        null -> RadioBatch(emptyList())
                    } })
                if (!waveMode || !radioSession.isCurrent(token)) return@launch
                val add = batch.tracks
                if (add.isEmpty()) { waveWaiting = false; _messages.tryEmit("Радио: не удалось получить новые треки. Нажмите воспроизведение, чтобы повторить."); return@launch }
                if (provider == WaveSource.YANDEX) {
                    waveBatchId = batch.batchId ?: waveBatchId
                    add.forEach { waveBatches[it.key] = batch.batchId ?: waveBatchId }
                }
                val base = queue.size
                queue = queue + add
                order = order + add.indices.map { base + it }
                publish()
                if (waveWaiting && waveAtEnd && pos + 1 < order.size) {
                    waveWaiting = false
                    load(pos + 1)
                }
                if (waveSource == WaveSource.YANDEX && radioStation == YandexApi.WAVE) scheduleMix(add, token)
            } catch (e: Exception) {
                if (radioSession.isCurrent(token)) { waveWaiting = false; _messages.tryEmit("Радио: ${e.message}. Нажмите воспроизведение, чтобы повторить.") }
            } finally {
                if (waveLoadingToken == token) waveLoadingToken = null
            }
        }
    }

    /** Подмешивание YouTube в волну, как в Android-версии: после каждого N-го трека — похожий трек с YouTube. */
    private fun scheduleMix(batch: List<Track>, token: Long) {
        val s = settings.current
        if (!s.mixYoutubeInWave) return
        val seeds = batch.filter { ++waveCounter % s.mixEvery.coerceAtLeast(2) == 0 }
        if (seeds.isEmpty()) return
        scope.launch {
            for (seed in seeds) {
                val extra = runCatching { youtubeNeighbour(seed) }.getOrNull() ?: continue
                if (!waveMode || !radioSession.isCurrent(token)) return@launch
                val seedIndex = queue.indexOfFirst { it.key == seed.key }
                val at = order.indexOf(seedIndex)
                if (seedIndex < 0 || at < pos) continue
                queue = queue + extra.copy(mixed = true)
                order = order.toMutableList().apply { add(at + 1, queue.size - 1) }
                publish()
            }
        }
    }

    private suspend fun youtubeNeighbour(seed: Track): Track? {
        val match = youtube.findMatch(seed) ?: return null
        val skip = queue.mapTo(HashSet()) { it.key } + recentKeys
        return youtube.related(match.sourceId).firstOrNull { it.key !in skip }
    }

    private suspend fun findOnYandex(t: Track): Track? {
        val q = TrackMatcher.splitYoutube(t)
        val results = runCatching { yandex.search("${q.artists} ${q.title}") }.getOrNull() ?: return null
        return TrackMatcher.best(q, results, threshold = 0.65)
    }

    // ---------- Лайки ----------

    /** Сердечко всегда обновляет «Любимое Unison» и по желанию отправляет новый лайк в сервис. */
    fun toggleLike(track: Track? = null) {
        val t = track ?: _state.value.track ?: return
        scope.launch {
            val added = favorites.toggle(t)
            _messages.tryEmit(if (added) "Добавлено в «Любимое»" else "Убрано из «Любимого»")
            if (added) {
                val target = settings.current.likeTarget
                if (target != com.musichub.data.LikeTarget.UNISON) {
                    val loggedIn = when (target) {
                        com.musichub.data.LikeTarget.YANDEX -> settings.current.yandexLoggedIn
                        com.musichub.data.LikeTarget.YOUTUBE -> settings.current.ytLoggedIn
                        com.musichub.data.LikeTarget.VK -> settings.current.vkLoggedIn
                        com.musichub.data.LikeTarget.UNISON -> true
                    }
                    if (!loggedIn || !favorites.syncLike(t, target)) _messages.tryEmit("Лайк сохранён в Unison, но не отправлен в ${target.label}")
                }
            }
        }
    }

    /** «Не нравится»: дизлайк в Яндексе (волна учтёт) и следующий трек. */
    fun dislike() = post {
        val t = current ?: return@post
        if (t.source == Source.YANDEX && settings.current.yandexLoggedIn) {
            scope.launch { runCatching { yandex.dislike(t) } }
        }
        finishCurrent()
        advance(userSkip = true)
    }

    // ---------- Внутреннее ----------

    /** Загрузить и проиграть трек на позиции [index] порядка воспроизведения. */
    private fun load(index: Int, skipPrimary: Boolean = false) {
        waveAtEnd = false
        cancelCrossfade()
        fadeFailedKey = null
        playbackError = null
        attempt = if (skipPrimary) 1 else 0
        pos = if (index in order.indices) index else 0
        val t = current ?: return
        if (restoreIndex != pos || restoreTrackKey != t.key) { restorePositionMs = null; restoreIndex = null; restoreTrackKey = null }
        runCatching {
            lastPlaybackFile.parentFile?.mkdirs()
            lastPlaybackFile.writeText(t.toJson())
        }
        if (cur?.key != t.key) beginCurrent(t)
        loadJob?.cancel()
        currentMrl = null
        handledEndMrl = null
        player.controls().stop()
        savePlayback()
        buffering = true
        viaFallback = false
        publish()
        maybeRefillWave()
        loadJob = scope.launch {
            val result = withContext(Dispatchers.IO) {
                if (skipPrimary) resolver.forget(t)
                runCatching { resolver.resolve(t, skipPrimary) }
            }
            if (current?.key != t.key) return@launch
            result.onSuccess { stream ->
                viaFallback = stream.viaFallback
                if (stream.viaFallback) _messages.tryEmit("«${t.title}» играет из замены")
                val mrl = playbackMrl(stream.url)
                currentMrl = mrl
                applyVolume()
                val ok = player.media().play(mrl, ":no-video", ":http-reconnect")
                applyVolume()
                if (!ok) onTrackError()
                publish()
            }.onFailure { e ->
                buffering = false
                playbackError = playbackProblem(generateSequence<Throwable>(e) { it.cause }.joinToString(" ") { "${it.javaClass.simpleName} ${it.message.orEmpty()}" })
                _messages.tryEmit("Не удалось воспроизвести «${t.title}»: ${e.message}")
                skipAfterError()
            }
        }
    }

    private fun onTrackEnded() {
        val nextTrack = order.getOrNull(pos + 1)?.let { queue.getOrNull(it) }
        val advanced = fadePlayer?.takeIf { fadeStarted && nextTrack?.key == fadeTrackKey && it.status().isPlaying }?.status()?.time()?.coerceAtLeast(0)
        cancelCrossfade()
        finishCurrent()
        if (repeat == RepeatMode.ONE) return load(pos)
        if (advanced != null && nextTrack != null) {
            restoreIndex = pos + 1
            restoreTrackKey = nextTrack.key
            restorePositionMs = advanced
            return load(pos + 1)
        }
        advance(userSkip = false)
    }

    private fun advance(userSkip: Boolean) {
        when {
            pos + 1 < order.size -> load(pos + 1)
            repeat == RepeatMode.ALL || (userSkip && !waveMode && order.isNotEmpty()) -> load(0)
            waveMode -> {
                waveAtEnd = true
                waveWaiting = true
                maybeRefillWave()
            }
            else -> {
                // Обычная очередь доиграла до конца — по желанию продолжаем похожими на последний трек
                val last = queue.lastOrNull()
                if (settings.current.autoContinueSimilar && last != null && order.isNotEmpty()) {
                    _messages.tryEmit("Очередь кончилась — играю похожие на «${last.title}»")
                    startRadio(last)
                } else {
                    player.controls().stop()
                    publish()
                }
            }
        }
    }

    /** VLC не смог открыть поток: пробуем замену из других сервисов, потом — следующий трек. */
    private fun onTrackError() {
        val t = current ?: return
        if (attempt == 0 && settings.current.fallbackToOthers) return load(pos, skipPrimary = true)
        playbackError = playbackProblem(null)
        _messages.tryEmit("Не удалось воспроизвести «${t.title}»")
        skipAfterError()
    }

    private fun skipAfterError() {
        buffering = false
        // Пропускаем битый трек, но не бесконечно (например, без интернета)
        if (++consecutiveErrors < 5 && pos + 1 < order.size) load(pos + 1) else publish()
    }

    private fun beginCurrent(t: Track) {
        finishCurrent()
        cur = t
        curPlayedMs = 0
        curStartedAt = System.currentTimeMillis()
        curFromWave = waveMode
        curStation = radioStation
        curBatchId = waveBatches[t.key] ?: waveBatchId
        recentKeys.addLast(t.key)
        if (recentKeys.size > 200) recentKeys.removeFirst()
        // Заранее ищем ссылку на поток следующего трека — переключение будет без паузы
        order.getOrNull(pos + 1)?.let { queue.getOrNull(it) }
            ?.takeIf { it.source != Source.LOCAL }
            ?.let { next -> scope.launch(Dispatchers.IO) { runCatching { resolver.resolve(next) } } }
        val station = curStation
        if (curFromWave && station != null && t.source == Source.YANDEX) {
            val batch = curBatchId
            scope.launch { yandex.waveFeedback("trackStarted", batch, t.sourceId, station = station) }
        }
    }

    private fun isSkip(t: Track, played: Long) = played < 30_000 && (t.durationMs <= 0 || played < t.durationMs / 2)

    /** Отзыв волне: дослушал или пропустил. */
    private fun finishCurrent() {
        val t = cur ?: return
        cur = null
        val played = curPlayedMs
        // В статистику — как в Android-версии: прослушивания короче 5 секунд не считаются
        if (played >= 5_000) {
            val event = PlayEvent(
                trackKey = t.key,
                title = t.title,
                artists = t.artists,
                source = t.source.name,
                startedAt = curStartedAt,
                playedMs = played,
                durationMs = t.durationMs,
                skipped = isSkip(t, played),
                fromWave = curFromWave,
                trackJson = t.copy(alternates = emptyList(), mixed = false).toJson(),
            )
            runCatching { stats.record(event) }
        }
        val station = curStation
        if (curFromWave && station != null && t.source == Source.YANDEX) {
            val type = if (isSkip(t, played)) "skip" else "trackFinished"
            val batch = curBatchId
            scope.launch { yandex.waveFeedback(type, batch, t.sourceId, played / 1000.0, station) }
        }
    }

    private fun applyVolume() {
        bassMeter?.setVolume(_state.value.volume)
        bassMeter?.setFadeGain(fadeGain)
        player.audio().setVolume(if (bassMeter != null) _state.value.volume else fadedVolume(vlcOutputVolume, fadeGain))
    }

    private fun fadedVolume(volume: Int, gain: Float): Int = (volume * Math.cbrt(gain.coerceIn(0f, 1f).toDouble())).toInt().coerceIn(0, 100)

    /** Когда звук выводит сам VLC, двигаем его громкость небольшими шагами. */
    private suspend fun volumeLoop() {
        while (true) {
            delay(20)
            val target = _state.value.volume
            if (vlcOutputVolume != target) {
                val difference = target - vlcOutputVolume
                vlcOutputVolume += if (difference > 0) maxOf(1, (difference * 0.18f).toInt())
                    else minOf(-1, (difference * 0.18f).toInt())
                applyVolume()
            }
        }
    }

    private suspend fun tickLoop() {
        var last = System.nanoTime()
        var lastSnapshot = last
        while (true) {
            delay(50)
            val now = System.nanoTime()
            val playing = player.status().isPlaying
            if (!playing && player.status().state() == uk.co.caprica.vlcj.player.base.State.ENDED) {
                handleTrackEndedIfNeeded()
            }
            if (playing) curPlayedMs += (now - last) / 1_000_000
            if (playing && now - lastSnapshot >= 5_000_000_000L) { savePlayback(); lastSnapshot = now }
            last = now
            if (playing) {
                updateCrossfade()
                // VLC иногда сбрасывает громкость при старте потока — держим нашу
                val expected = if (bassMeter != null) _state.value.volume else fadedVolume(vlcOutputVolume, fadeGain)
                if (player.audio().volume() != expected && player.audio().volume() >= 0) applyVolume()
                val len = player.status().length()
                _state.update {
                    it.copy(
                        positionMs = player.status().time().coerceAtLeast(0),
                        durationMs = if (len > 0) len else it.durationMs,
                        isPlaying = true,
                        crossfading = fadeStarted,
                    )
                }
            }
        }
    }

    private fun publish() {
        val t = current
        val len = player.status().length()
        val isPlaying = player.status().isPlaying
        _state.update {
            PlayerState(
                track = t,
                isPlaying = isPlaying,
                isBuffering = buffering && t != null,
                crossfading = fadeStarted,
                error = playbackError,
                positionMs = restorePositionMs ?: if (t?.key == it.track?.key) player.status().time().coerceAtLeast(0) else 0,
                durationMs = if (len > 0) len else (t?.durationMs ?: 0),
                hasNext = pos + 1 < order.size,
                waveMode = waveMode,
                waveSource = waveSource,
                radioTitle = radioTitle,
                viaFallback = viaFallback,
                shuffle = shuffle,
                repeat = repeat,
                volume = it.volume,
                queue = order.mapNotNull { i -> queue.getOrNull(i) },
                index = pos,
            )
        }
    }

    private fun savePlayback() {
        if (pos !in order.indices) return
        val ordered = order.mapNotNull { queue.getOrNull(it) }
        if (ordered.size != order.size) return
        val snapshot = PlaybackSnapshot(ordered, pos, restorePositionMs ?: player.status().time().coerceAtLeast(0),
            waveMode, radioProvider, waveSource, radioStation, radioTitle, waveBatchId, shuffle, repeat)
        runCatching { writeAtomic(snapshotFile, snapshotJson.encodeToString(PlaybackSnapshot.serializer(), snapshot)) }
    }

    private fun updateCrossfade() {
        val fadeSettings = settings.current
        val fadeMs = if (fadeSettings.crossfadeEnabled) fadeSettings.fadeSeconds.coerceIn(0, 12) * 1000L else 0L
        val duration = player.status().length()
        val remaining = (duration - player.status().time()).coerceAtLeast(0)
        val next = order.getOrNull(pos + 1)?.let { queue.getOrNull(it) }
        if (fadeMs == 0L || duration <= fadeMs * 2 || repeat == RepeatMode.ONE || next == null ||
            (fadeTrackKey != null && fadeTrackKey != next.key)) {
            cancelCrossfade()
            return
        }
        if (next.durationMs in 1..fadeMs) {
            cancelCrossfade()
            fadeFailedKey = next.key
            return
        }
        if (remaining <= fadeMs + 8_000 && fadePlayer == null && fadeJob == null && fadePreparedUrl == null && fadeFailedKey != next.key) {
            fadeTrackKey = next.key
            fadeJob = scope.launch {
                val result = withContext(Dispatchers.IO) { runCatching { resolver.resolve(next) } }
                if (fadeTrackKey == next.key && order.getOrNull(pos + 1)?.let { queue.getOrNull(it)?.key } == next.key) {
                    result.onSuccess { stream ->
                        fadePreparedUrl = stream.url
                    }.onFailure { fadeFailedKey = next.key; fadeTrackKey = null }
                }
                fadeJob = null
            }
        }
        val prepared = fadePreparedUrl
        if (remaining <= fadeMs && fadePlayer == null && prepared != null && fadeTrackKey == next.key) {
            fadePreparedUrl = null
            val preview = vlcFactory.mediaPlayers().newMediaPlayer()
            fadePlayer = preview
            preview.audio().setVolume(0)
            preview.audio().setEqualizer(activeEqualizer)
            val mrl = playbackMrl(prepared)
            val started = preview.media().play(mrl, ":no-video", ":http-reconnect")
            preview.audio().setVolume(0)
            if (!started) { cancelCrossfade(); fadeFailedKey = next.key }
        }
        val preview = fadePlayer
        if (preview != null && preview.status().state() in setOf(uk.co.caprica.vlcj.player.base.State.ENDED, uk.co.caprica.vlcj.player.base.State.ERROR)) {
            cancelCrossfade()
            fadeFailedKey = next.key
            return
        }
        if (preview != null && preview.status().isPlaying) {
            if (!fadeStarted) { fadeStarted = true; fadeStartRemaining = remaining.coerceAtLeast(1) }
            val fraction = (1f - remaining.toFloat() / fadeStartRemaining).coerceIn(0f, 1f)
            fadeGain = 1f - fraction
            applyVolume()
            preview.audio().setVolume(fadedVolume(_state.value.volume, fraction))
        }
    }

    private fun cancelCrossfade() {
        fadeJob?.cancel()
        fadeJob = null
        fadePlayer?.let { preview -> runCatching { preview.controls().stop() }; runCatching { preview.release() } }
        fadePlayer = null
        fadeTrackKey = null
        fadePreparedUrl = null
        fadeStarted = false
        fadeStartRemaining = 0
        if (fadeGain != 1f) { fadeGain = 1f; applyVolume() }
    }

    /** Останавливает плеер на его же потоке, чтобы опрос позиции не обратился к уже освобождённому VLC. */
    fun release() {
        runBlocking(engineThread) {
            cancelCrossfade()
            savePlayback()
            finishCurrent() // дослушанное до закрытия окна тоже попадает в статистику
            scope.coroutineContext[Job]?.cancelAndJoin()
            runCatching { player.controls().stop() }
            runCatching { player.release() }
            bassMeter?.close()
        }
    }
}

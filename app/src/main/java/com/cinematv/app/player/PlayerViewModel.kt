@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.cinematv.app.player

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.cinematv.app.CinemaApp
import com.cinematv.app.data.model.Subtitle
import com.cinematv.app.data.model.TranscodedFile
import com.cinematv.app.data.model.UserListKind
import com.cinematv.app.data.model.Video
import com.cinematv.app.data.repo.ProgressEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.Charset

data class PlayerUi(
    val loading: Boolean = true,
    val error: String? = null,
    val video: Video? = null,
    val title: String = "",
    val subtitleLine: String = "",
    val streams: List<TranscodedFile> = emptyList(),
    val streamIndex: Int = 0,
    val subtitles: List<Subtitle> = emptyList(),
    val subtitleIndex: Int = -1,           // -1 = off
    val next: Video? = null,
    val isPlaying: Boolean = false,
    val buffering: Boolean = false,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val bufferedMs: Long = 0,
    val skipRange: LongRange? = null,      // seconds; set while inside an intro range
    val ended: Boolean = false,
)

class PlayerViewModel(initialId: String, private val initialStartMs: Long) : ViewModel() {
    private val app = CinemaApp.instance
    private val repo = app.repo

    val player: ExoPlayer = ExoPlayer.Builder(app)
        .setMediaSourceFactory(
            DefaultMediaSourceFactory(
                // DefaultDataSource handles file:// (our cached subtitles) and delegates http(s) to OkHttp.
                DefaultDataSource.Factory(app, OkHttpDataSource.Factory(app.network.mediaHttp))
            )
        )
        .setSeekBackIncrementMs(10_000)
        .setSeekForwardIncrementMs(10_000)
        .build()

    private val _ui = MutableStateFlow(PlayerUi())
    val ui: StateFlow<PlayerUi> = _ui

    /** Current subtitle text; drawn by our own Compose overlay so it can be fully styled. */
    private val _cues = MutableStateFlow("")
    val cues: StateFlow<String> = _cues

    private var currentId = initialId
    private var episodes: List<Video> = emptyList()
    private var seriesRoot: Video? = null
    private var addedToHistory = false
    private var subtitleFallbackTried = false
    private var upNextSaved = false
    private var ticker: Job? = null
    private var lastSaved = 0L

    init {
        player.addListener(object : Player.Listener {
            override fun onCues(cueGroup: androidx.media3.common.text.CueGroup) {
                _cues.value = cueGroup.cues.mapNotNull { it.text?.toString()?.trim()?.takeIf { t -> t.isNotEmpty() } }
                    .joinToString("\n")
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                _ui.value = _ui.value.copy(isPlaying = isPlaying)
                if (!isPlaying) saveProgress(force = true)
            }

            override fun onPlaybackStateChanged(state: Int) {
                _ui.value = _ui.value.copy(
                    buffering = state == Player.STATE_BUFFERING,
                    ended = state == Player.STATE_ENDED,
                    durationMs = player.duration.takeIf { it > 0 } ?: _ui.value.durationMs,
                )
                if (state == Player.STATE_ENDED) onEnded()
            }

            override fun onPlayerError(error: PlaybackException) {
                // Fall back to the next lower quality before giving up.
                val s = _ui.value
                if (s.subtitleIndex >= 0 && !subtitleFallbackTried) {
                    subtitleFallbackTried = true
                    _ui.value = s.copy(subtitleIndex = -1)
                    viewModelScope.launch { prepare(player.currentPosition, true) }
                } else if (s.streamIndex + 1 < s.streams.size) {
                    switchStream(s.streamIndex + 1, keepPosition = true)
                } else {
                    _ui.value = s.copy(
                        error = "Playback failed: ${error.errorCodeName}" + (error.cause?.message?.let { "\n$it" } ?: ""),
                        loading = false,
                    )
                }
            }
        })
        load(initialId, initialStartMs)
    }

    fun load(id: String, startMs: Long) {
        saveProgress(force = true)
        currentId = id
        addedToHistory = false
        subtitleFallbackTried = false
        upNextSaved = false
        _ui.value = PlayerUi(loading = true)
        viewModelScope.launch {
            runCatching {
                val video = repo.info(id)
                val streams = repo.streams(id)
                if (streams.isEmpty()) error("No playable files for this title")
                if (video.isSeries || !video.rootSeries.isNullOrBlank() && video.rootSeries != "0") {
                    val root = video.rootSeries?.takeIf { it.isNotBlank() && it != "0" } ?: video.id
                    if (episodes.isEmpty() || episodes.none { it.id == id }) {
                        episodes = runCatching { repo.episodes(root) }.getOrDefault(emptyList())
                        seriesRoot = runCatching { repo.info(root) }.getOrNull()
                    }
                }
                Triple(video, streams, episodes)
            }.onSuccess { (video, streams, eps) ->
                val settings = app.stores.currentSettings()
                val ar = settings.preferArabicTitles
                val idx = eps.indexOfFirst { it.id == id }
                val next = if (idx >= 0) eps.getOrNull(idx + 1) else null
                val isEpisode = idx >= 0
                val showTitle = seriesRoot?.title(ar)?.takeIf { isEpisode && it.isNotBlank() } ?: video.title(ar)
                val subs = video.subtitles
                val subIdx = if (!settings.subtitlesEnabled || subs.isEmpty()) -1
                    else subs.indexOfFirst { it.isArabic }.takeIf { it >= 0 } ?: 0
                // Prefer 1080p or lower by default (smoother on most TV boxes), else the best available.
                val streamIdx = streams.indexOfFirst { it.height in 1..1080 }.takeIf { it >= 0 } ?: 0
                _ui.value = _ui.value.copy(
                    video = video, title = showTitle,
                    subtitleLine = if (isEpisode) "S${video.seasonNo}:E${video.episodeNo}  ${video.title(ar).takeIf { it != showTitle }.orEmpty()}".trim() else listOfNotNull(video.year).joinToString(),
                    streams = streams, streamIndex = streamIdx,
                    subtitles = subs, subtitleIndex = subIdx, next = next, error = null,
                )
                val start = when {
                    startMs >= 0 -> startMs
                    else -> app.stores.progressFor(id)?.takeIf { it.isInProgress }?.positionMs ?: 0L
                }
                prepare(start, playWhenReady = true)
                startTicker()
            }.onFailure {
                _ui.value = _ui.value.copy(loading = false, error = it.message ?: "Couldn't load this video")
            }
        }
    }

    private suspend fun prepare(positionMs: Long, playWhenReady: Boolean) {
        val s = _ui.value
        val stream = s.streams.getOrNull(s.streamIndex) ?: return
        val sub = s.subtitles.getOrNull(s.subtitleIndex)
        val subUri = sub?.let { localSubtitle(it) }
        val builder = MediaItem.Builder().setUri(cleanUrl(stream.videoUrl.orEmpty()))
        if (sub != null && subUri != null) {
            builder.setSubtitleConfigurations(
                listOf(
                    MediaItem.SubtitleConfiguration.Builder(subUri)
                        .setMimeType(mimeFor(sub.extension))
                        .setLanguage("ar")
                        .setLabel(sub.name)
                        .setSelectionFlags(C.SELECTION_FLAG_DEFAULT or C.SELECTION_FLAG_FORCED)
                        .build()
                )
            )
        }
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, sub == null)
            .setPreferredTextLanguage("ar")
            .build()
        _cues.value = ""
        player.setMediaItem(builder.build(), positionMs)
        player.prepare()
        player.playWhenReady = playWhenReady
        _ui.value = _ui.value.copy(loading = false)
    }

    private fun mimeFor(ext: String) = when (ext.lowercase()) {
        "vtt", "webvtt" -> MimeTypes.TEXT_VTT
        "ass", "ssa" -> MimeTypes.TEXT_SSA
        "ttml", "xml", "dfxp" -> MimeTypes.APPLICATION_TTML
        else -> MimeTypes.APPLICATION_SUBRIP
    }

    /**
     * Downloads the subtitle and re-encodes it as UTF-8. Many Arabic .srt files are
     * Windows-1256, which ExoPlayer would otherwise render as gibberish.
     */
    private suspend fun localSubtitle(sub: Subtitle): Uri? = withContext(Dispatchers.IO) {
        runCatching {
            val file = File(app.cacheDir, "subs/${sub.url.hashCode()}.${sub.extension.ifBlank { "srt" }}")
            if (!file.exists()) {
                val bytes = app.network.mediaHttp.newCall(Request.Builder().url(cleanUrl(sub.url)).build()).execute().use { r ->
                    if (!r.isSuccessful) error("HTTP ${r.code}")
                    r.body!!.bytes()
                }
                file.parentFile?.mkdirs()
                file.writeText(decodeSubtitle(bytes), Charsets.UTF_8)
            }
            Uri.fromFile(file)
        }.getOrElse { Uri.parse(cleanUrl(sub.url)) }
    }

    /** Fixes URLs the API sometimes returns with spaces or without a scheme. */
    private fun cleanUrl(raw: String): String {
        var u = raw.trim().replace(" ", "%20")
        if (u.startsWith("//")) u = "https:$u"
        else if (!u.startsWith("http://") && !u.startsWith("https://") && !u.startsWith("file:")) u = "https://$u"
        return u
    }

    private fun decodeSubtitle(bytes: ByteArray): String {
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) return String(bytes, Charsets.UTF_16LE).drop(1)
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) return String(bytes, Charsets.UTF_16BE).drop(1)
        val utf8 = runCatching {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes)).toString()
        }.getOrNull()
        val text = utf8 ?: String(bytes, Charset.forName("windows-1256"))
        return text.removePrefix("\uFEFF")
    }

    // ------------------------------------------------------------ controls

    fun togglePlay() { if (player.isPlaying) player.pause() else { if (player.playbackState == Player.STATE_ENDED) player.seekTo(0); player.play() } }
    fun seekBy(deltaMs: Long) {
        val dur = player.duration.takeIf { it > 0 } ?: Long.MAX_VALUE
        player.seekTo((player.currentPosition + deltaMs).coerceIn(0, dur))
        tick()
    }
    fun seekTo(ms: Long) { player.seekTo(ms.coerceAtLeast(0)); tick() }

    fun skipIntro() { _ui.value.skipRange?.let { seekTo((it.last + 1) * 1000) } }

    fun switchStream(index: Int, keepPosition: Boolean = true) {
        val pos = if (keepPosition) player.currentPosition else 0
        _ui.value = _ui.value.copy(streamIndex = index, error = null)
        viewModelScope.launch { prepare(pos, true) }
    }

    fun selectSubtitle(index: Int) {
        if (index == _ui.value.subtitleIndex) return
        val pos = player.currentPosition
        _ui.value = _ui.value.copy(subtitleIndex = index)
        viewModelScope.launch { prepare(pos, player.playWhenReady) }
    }

    fun playNext() { _ui.value.next?.let { load(it.id, -1) } }

    private fun onEnded() {
        saveProgress(force = true, finished = true)
        saveUpNext()
        viewModelScope.launch {
            if (_ui.value.next != null && app.stores.currentSettings().autoplayNext) {
                delay(800)
                if (_ui.value.ended) playNext()
            }
        }
    }

    // ------------------------------------------------------------ progress / history

    private fun startTicker() {
        ticker?.cancel()
        ticker = viewModelScope.launch {
            while (isActive) { tick(); delay(500) }
        }
    }

    private fun tick() {
        val pos = player.currentPosition
        val dur = player.duration.takeIf { it > 0 } ?: 0
        val secs = pos / 1000
        val video = _ui.value.video
        val range = video?.skipRanges?.firstOrNull { secs >= it.first && secs < it.last - 2 }
        _ui.value = _ui.value.copy(positionMs = pos, durationMs = dur, bufferedMs = player.bufferedPosition, skipRange = range)
        // In the credits (or finished): queue the next episode in Continue watching.
        if (dur > 0 && pos.toFloat() / dur >= 0.93f) saveUpNext()
        if (player.isPlaying) {
            if (pos - lastSaved > 10_000 || lastSaved - pos > 10_000) saveProgress()
            if (!addedToHistory && pos > 60_000) {
                addedToHistory = true
                val id = currentId
                // Same as the official app: the watched episode/movie goes into history.
                viewModelScope.launch { repo.addTo(UserListKind.WATCHED, id) }
            }
        }
    }

    private fun saveProgress(force: Boolean = false, finished: Boolean = false) {
        val video = _ui.value.video ?: return
        val dur = player.duration.takeIf { it > 0 } ?: return
        val pos = if (finished) dur else player.currentPosition
        if (!force && pos < 5_000) return
        lastSaved = pos
        val entry = ProgressEntry(
            videoId = video.id,
            positionMs = pos,
            durationMs = dur,
            updatedAt = System.currentTimeMillis(),
            title = _ui.value.title.ifBlank { video.title() },
            image = seriesRoot?.thumb ?: video.thumb,
            seriesId = seriesRoot?.id,
            season = video.seasonNo,
            episode = video.episodeNo,
        )
        // appScope (not viewModelScope) so the final save in onCleared still runs.
        app.appScope.launch { app.stores.saveProgress(entry) }
    }

    private fun saveUpNext() {
        if (upNextSaved) return
        val next = _ui.value.next ?: return
        upNextSaved = true
        val title = _ui.value.title
        val image = seriesRoot?.thumb ?: next.thumb ?: _ui.value.video?.thumb
        val root = seriesRoot?.id
        app.appScope.launch {
            val existing = app.stores.progressFor(next.id)
            if (existing?.isInProgress == true) return@launch   // already started: keep the real position
            app.stores.saveProgress(
                ProgressEntry(
                    videoId = next.id, positionMs = 0, durationMs = 0,
                    updatedAt = System.currentTimeMillis() + 1,
                    title = title, image = image, seriesId = root,
                    season = next.seasonNo, episode = next.episodeNo, upNext = true,
                )
            )
        }
    }

    override fun onCleared() {
        saveProgress(force = true)
        ticker?.cancel()
        player.release()
    }
}

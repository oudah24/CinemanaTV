@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.cinematv.app.player

import com.cinematv.app.attempt

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.cinematv.app.CinemaApp
import com.cinematv.app.data.model.Subtitle
import com.cinematv.app.data.model.TranscodedFile
import com.cinematv.app.data.model.Video
import com.cinematv.app.data.repo.AppSettings
import com.cinematv.app.data.repo.ProgressEntry
import com.cinematv.app.data.repo.ProgressOrder
import com.cinematv.app.ui.t
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Errors that mean the connection dropped (worth trying the same file again). */
private val NETWORK_ERRORS = setOf(
    PlaybackException.ERROR_CODE_TIMEOUT,
    PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
)

/** What went wrong, in plain words (the player's own code under it, for reporting). */
private fun playbackMessage(e: PlaybackException): String = when (e.errorCode) {
    in NETWORK_ERRORS -> t("Can't reach Cinemana. Check the connection and try again.")
    PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS, PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND ->
        t("Cinemana couldn't send this video right now. Try again later.")
    in 4000..4999 -> t("This TV can't play this video's format.")
    else -> t("Something went wrong while playing.")
} + "\n" + e.errorCodeName

/**
 * [block], tried again by itself when the connection fails (an [java.io.IOException]): after each of [waits] in turn,
 * then its failure goes to the page. Anything else (the app's own refusals, a request for another account, a stop)
 * goes through at once.
 */
internal suspend fun <T> triedAgain(waits: List<Long> = LOAD_WAITS, block: suspend () -> T): T {
    for (wait in waits) {
        try {
            return block()
        } catch (e: java.io.IOException) {
            if (e is com.cinematv.app.data.repo.AccountChanged) throw e
            delay(wait)
        }
    }
    return block()
}

/**
 * Cinemana answered, with nothing in it (the JSON reader's "End of input at line 1 column 1"): its servers failing
 * for a title, not the connection. The owner's TV, 24 Dec, on the way to Bob's Burgers' next episode; the official
 * app failed on the same show at the same time.
 */
internal fun emptyAnswer(e: Throwable): Boolean =
    // (the reader's own words for an answer with nothing in it: a connection cut mid-answer also ends in an
    // EOFException, with other words, and isn't Cinemana's empty answer)
    generateSequence(e) { it.cause }.any { it is java.io.EOFException && it.message.orEmpty().startsWith("End of input at line 1 column 1") }

/** A request of a title's load that failed: [what] it asked for, for the line under the error. */
internal class LoadFailed(val what: String, cause: java.io.IOException) : java.io.IOException(cause.message, cause)

/** [block], its connection failure named [what] (a request for another account goes through as it is). */
internal suspend fun <T> asking(what: String, block: suspend () -> T): T = try {
    block()
} catch (e: java.io.IOException) {
    if (e is com.cinematv.app.data.repo.AccountChanged || e is LoadFailed) throw e
    throw LoadFailed(what, e)
}

/** How long a title's load waits before trying again (on top of the network's own quick tries). */
internal val LOAD_WAITS = listOf(2_000L, 5_000L)

/** What failed, in a few words, for the line under an error (its kind, and its own message when that's short). */
/**
 * The line under an error message: what failed ([failureName]), kept left to right as one piece (in Arabic, a
 * right-to-left line, its "$" and its numbers would otherwise move: render 79, 24 Dec).
 */
internal fun reasonLine(e: Throwable): String = "\u2066" + failureName(e) + "\u2069"

internal fun failureName(e: Throwable): String =
    if (e is LoadFailed && e.cause != null) e.what + " · " + failureName(e.cause!!)
    else e.javaClass.simpleName + (e.message?.trim()?.takeIf { it.isNotEmpty() && it.length <= 40 }?.let { ": $it" } ?: "")

/** A file's intros (seconds) and where its end credits start (ms, 0 = not known). */
private class Scenes(val intros: List<LongRange>, val creditsAtMs: Long)
private val NO_SCENES = Scenes(emptyList(), 0L)

/** How many seconds before an intro's end (as Cinemana gives it) Skip intro lands. */
private const val SKIP_EARLY_S = 3L

/** The intro whose Skip intro button shows at [secs]: inside it, not in its last [SKIP_EARLY_S] seconds, not passed. */
internal fun skipButtonRange(secs: Long, intros: List<LongRange>, passed: Set<LongRange>): LongRange? =
    intros.firstOrNull { secs >= it.first && secs < it.last - SKIP_EARLY_S && it !in passed }

/**
 * The intro skipped by itself at [secs] (for shows where that's on), only when playback runs into its start (its first
 * 3 seconds): never when a seek, a resume or another skip lands in its middle, never one over 3 minutes long or starting
 * after the first quarter of the [durMs] (the Skip intro button is there for those), each once ([done]: skipped or
 * passed), so seeking back into it works; a message says so, and ◀ undoes it.
 */
internal fun autoSkipRange(secs: Long, durMs: Long, intros: List<LongRange>, done: Set<LongRange>): LongRange? =
    intros.firstOrNull {
        secs >= it.first && secs <= it.first + 3 && secs < it.last - SKIP_EARLY_S && it.last - it.first <= 180 &&
            it.first * 1000 <= durMs / 4 && it !in done
    }

/**
 * How far back a title goes on after a break, as YouTube does: nothing after a short pause, about 5
 * seconds after several minutes, about 10 after an hour or more (the next day…). Used when a saved
 * place is resumed (Continue watching, a title's page, Watch Next); in the player, only after being
 * away (see [PlayerViewModel.onStopped]).
 */
internal fun resumeStepBackMs(breakMs: Long): Long = when {
    breakMs >= 60 * 60_000L -> 10_000L
    breakMs >= 3 * 60_000L -> 5_000L
    else -> 0L
}

/**
 * The file the player starts with: the quality picked for this show in the player's Quality panel, else the
 * highest the TV's screen shows ([maxHeight]: 1080 on a Full HD TV, 2160 on a 4K one: [maxStartHeight]).
 */
internal fun pickStream(streams: List<com.cinematv.app.data.model.TranscodedFile>, qualityHeight: Int?, maxHeight: Int = 1080): Int =
    qualityHeight?.takeIf { it > 0 }?.let { h -> streams.indexOfFirst { it.height == h }.takeIf { it >= 0 } }
        ?: streams.indexOfFirst { it.height in 1..maxHeight }.takeIf { it >= 0 } ?: 0

/** The highest quality a title starts in on a screen [screenHeight] tall: the screen's own, never below 1080p. */
internal fun startHeightFor(screenHeight: Int): Int = maxOf(1080, screenHeight)

/**
 * The highest quality a title starts in on this TV ([startHeightFor] its screen: the tallest of its modes, their
 * shorter side): 4K files only on a 4K TV; 1080p on a Full HD TV, or when the screen can't be read.
 */
internal val maxStartHeight: Int by lazy {
    startHeightFor(runCatching {
        val d = CinemaApp.instance.getSystemService(android.hardware.display.DisplayManager::class.java)
            .getDisplay(android.view.Display.DEFAULT_DISPLAY)
        (d.supportedModes.toList() + d.mode).maxOf { minOf(it.physicalWidth, it.physicalHeight) }
    }.getOrDefault(0))
}

/** One quality lower than [current] among [streams] (the highest below it); null when it's the lowest already. */
internal fun stepDown(streams: List<com.cinematv.app.data.model.TranscodedFile>, current: Int): Int? {
    val cur = streams.getOrNull(current) ?: return null
    return streams.indices.filter { streams[it].height in 1 until cur.height }.maxByOrNull { streams[it].height }
}

object Start {
    const val RESUME = -1L   // resume silently (Continue watching, History)
    const val ASK = -2L      // ask "Resume or start over?" when there is a saved position
}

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
    val isPlaying: Boolean = false,        // video is actually moving
    val wantPlay: Boolean = false,         // what the user asked for (drives the Play/Pause icon)
    val buffering: Boolean = false,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val bufferedMs: Long = 0,
    val skipRange: LongRange? = null,      // seconds; set while inside an intro range
    val ended: Boolean = false,
    val askResumeAt: Long? = null,         // saved position to offer before starting
    val scrubMs: Long? = null,             // target while the user is still pressing ◀/▶
    val speed: Float = 1f,
    val audioTracks: List<String> = emptyList(),
    val audioIndex: Int = 0,
    val stillWatching: Boolean = false,    // "Are you still watching?"
    val exit: Boolean = false,             // close the player (long pause / not watching)
    val episodes: List<Video> = emptyList(),   // all episodes of the show (Episodes panel)
    val currentId: String = "",
    val autoSkip: Boolean = false,         // this show skips its intros by itself (chosen per show)
    val canAutoSkip: Boolean = false,      // a series (the choice is remembered per show)
    val introSkippedAt: Long = 0L,         // when an intro was just skipped automatically (◀ undoes it)
    val creditsAtMs: Long = 0L,            // where the end credits start (Cinemana's data), 0 = not known
    val hasMarkedScenes: Boolean = false,  // Cinemana marks scenes in this title as unsuitable for families
    val sceneSkippedAt: Long = 0L,         // when such a scene was just skipped ("Skip inappropriate scenes")
    val extras: com.cinematv.app.data.repo.EpisodeExtras = com.cinematv.app.data.repo.EpisodeExtras(),   // TVmaze / TMDB names and stills
    val subDelayMs: Long = 0L,             // the subtitles moved later (+) or earlier (−), for this title only
    val sleepAt: Long = 0L,                // sleep timer: when playback stops (clock time; 0 = off)
    val sleepAtEnd: Boolean = false,       // sleep timer: stop when this title ends
    val sleepMinutes: Int = 0,             // the sleep timer chosen: minutes, -1 = the end of this title, 0 = off
    val steppedDownAt: Long = 0L,          // when playback, stopping to load again and again, went one quality lower
    val steppedDownTo: String = "",        // ... to which quality (its label)
)

class PlayerViewModel(initialId: String, private val initialStartMs: Long) : ViewModel() {
    private val app = CinemaApp.instance
    private val repo = app.repo
    /**
     * Whose watching this is: the account signed in when the player opened (or the guest). Its places, its history
     * and its alerts are saved to it, also those saved after it signs out (the player closing, a save that lands late).
     */
    private val owner = app.stores.ownerNow()

    val player: ExoPlayer = ExoPlayer.Builder(app)
        .setMediaSourceFactory(
            DefaultMediaSourceFactory(
                // DefaultDataSource handles file:// (our cached subtitles) and gives http(s) to the video
                // cache: the TV's copy where there is one, else the internet.
                DefaultDataSource.Factory(app, MediaCache.playerSource())
            )
        )
        // Loads up to a minute and a half ahead, then rests until half a minute is left: the rests are
        // when the rest of the file downloads to the TV ([Filler]). It starts playing once a second and a
        // half is loaded (three after it had to stop and load): the picture comes sooner.
        .setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(30_000, 90_000, 1_500, 3_000).build())
        .setSeekBackIncrementMs(10_000)
        .setSeekForwardIncrementMs(10_000)
        // Plays along with the TV's other sounds properly: pauses while the voice assistant listens (and
        // goes on after), lowers its volume under a notification.
        .setAudioAttributes(
            androidx.media3.common.AudioAttributes.Builder()
                .setUsage(androidx.media3.common.C.USAGE_MEDIA).setContentType(androidx.media3.common.C.AUDIO_CONTENT_TYPE_MOVIE).build(),
            true,
        )
        .build()
        // while it loads, the background download waits
        .also { it.setPriorityTaskManager(MediaCache.priority) }

    /** Downloads the rest of the file playing to the TV while the player rests, then the next episodes (#121). */
    private val filler = Filler(viewModelScope) { id, fresh -> fileToKeep(id, fresh) }
    /** The file in the player, as the cache knows it. */
    private var currentKey = ""
    private var currentUrl = ""
    /** The TV's copy of this title was dropped once already (it didn't play). */
    private var cacheCleared = false

    private val _ui = MutableStateFlow(PlayerUi())
    val ui: StateFlow<PlayerUi> = _ui

    /** Current subtitle text; drawn by our own Compose overlay so it can be fully styled. */
    private val _cues = MutableStateFlow("")
    val cues: StateFlow<String> = _cues

    private var settings = AppSettings()
    private var currentId = initialId
    private var episodes: List<Video> = emptyList()
    private var seriesRoot: Video? = null
    private var logged = false
    private var playedMs = 0L          // real playback time of the current title (for the history log)
    private var finishedHandled = false
    private var subtitleFallbackTried = false
    private var ticker: Job? = null
    private var scrubJob: Job? = null
    private var lastSaved = 0L
    private var skippedRanges = HashSet<LongRange>()
    /** Ranges a skip landed inside: never offered or skipped afterwards (one skip never sets off another). */
    private var passedRanges = HashSet<LongRange>()
    /** True once the current file is playing at its position (set when it becomes ready). */
    private var started = false

    private var scenesCache: Pair<String, Scenes>? = null
    /** Scenes Cinemana marks as unsuitable for families (skipped only with "Skip inappropriate scenes"). */
    private var markedScenes: List<LongRange> = emptyList()

    /**
     * Cinemana's intro list for this file ("introSkipping", what the official app's Skip intro uses):
     * a range starting in the first half is an intro (or a recap); one starting in the last fifth and
     * running to the end is the end credits. Ranges outside the file are dropped.
     */
    private fun scenes(video: Video?, durMs: Long): Scenes {
        video ?: return NO_SCENES
        val durS = durMs / 1000
        val key = video.id + ":" + durS / 10
        scenesCache?.let { if (it.first == key) return it.second }
        val all = video.introScenes.filter { it.first >= 0 && it.last <= durS + 2 && it.last - it.first >= 3 }.distinct().sortedBy { it.first }
        val intros = all.filter { it.first < durS / 2 && it.last - it.first <= 600 }
        val credits = all.lastOrNull { it.first >= durS * 0.8 && it.last >= durS * 0.9 }
        return Scenes(intros, credits?.let { it.first * 1000 } ?: 0L).also { scenesCache = key to it }
    }
    /**
     * The file in the player is the current title's and has started playing at its position. Only
     * then does anything about it count — saved position, "finished", "up next", history — so the
     * previous file (or a reload still on its way) can never be written down as this title.
     */
    private fun playingCurrent(): Boolean =
        started && player.currentMediaItem?.mediaId == currentId && _ui.value.video?.id == currentId

    private var audioGroups: List<Tracks.Group> = emptyList()
    /** Subtitle index → label of its track in the current video (every subtitle is attached at once). */
    private var attachedSubs: Map<Int, String> = emptyMap()
    /** The chosen subtitle is read from Cinemana by the player (its download failed earlier). */
    private var remoteSubtitle = false
    private var lastAutoSkip: LongRange? = null
    private var loadJob: Job? = null
    /** Bumped by every [prepare]: a slower, older one (still fetching subtitles) then gives way. */
    private var prepareGen = 0

    // subtitle timing: the chosen subtitle's own lines, shown by the app while their timing is moved
    private var ownLines: List<TimedText>? = null
    private var ownLinesFor = ""
    private var timingJob: Job? = null
    // sleep timer
    private var sleepJob: Job? = null
    // a slow connection: when playback had to stop to load (not after a seek or a start)
    private val stalls = ArrayList<Long>()
    // measured for the details panel (Playback → Playback details): when the file was last started (a title, or a
    // new quality), how long its picture took, and how often this title stopped to load
    private var preparedAt = 0L
    private var pictureInMs = -1L
    /** Playback details' download speed (see VideoTraffic). */
    private val speedMeter = SpeedMeter()
    private var stopsThisTitle = 0
    private var stallSince = 0L
    private var lastSeekAt = 0L

    // "Still watching?" / sleep bookkeeping
    private var lastInteraction = System.currentTimeMillis()
    // reconnecting after the connection dropped
    private var netRetries = 0
    private var lastNetError = 0L
    private var retryJob: Job? = null
    private var autoPlayedInRow = 0
    private var pausedSince = 0L
    /** The player left the screen while paused (the screensaver came on, the TV slept, another app opened). */
    private var awayDuringPause = false
    // Declared before init (which loads the first title): declared after it, their initial values
    // would overwrite what that first load set (the first title of every viewing had session 0).
    private var session = 0L
    private var finishSaved = false

    init {
        viewModelScope.launch { app.stores.settings.collect { settings = it } }
        player.addListener(object : Player.Listener {
            override fun onCues(cueGroup: androidx.media3.common.text.CueGroup) {
                if (timingJob?.isActive == true) return          // moved: the app shows the lines itself
                _cues.value = cueText(cueGroup.cues)
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                _ui.value = _ui.value.copy(isPlaying = isPlaying)
                if (!isPlaying) saveProgress(force = true)
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                _ui.value = _ui.value.copy(wantPlay = playWhenReady)
                pausedSince = if (playWhenReady) 0L else System.currentTimeMillis()
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                // playback stopping to load while it was playing (not a seek, a start or a new quality)
                val now = System.currentTimeMillis()
                if (playbackState == Player.STATE_BUFFERING && started && player.playWhenReady && now - lastSeekAt > 3_000) {
                    stallSince = now
                    stalls += now
                    stopsThisTitle++
                    stalls.removeAll { now - it > 120_000 }
                    if (stalls.size >= 3) stepDownForSlowInternet()      // three stops within two minutes
                } else if (playbackState != Player.STATE_BUFFERING) stallSince = 0L
                if (playbackState == Player.STATE_READY && !started) {
                    started = true
                    fillAhead()
                    _ui.value.next?.let { PlayWarmer.warm(it.id) }
                }
                _ui.value = _ui.value.copy(
                    buffering = playbackState == Player.STATE_BUFFERING,
                    ended = playbackState == Player.STATE_ENDED,
                    durationMs = player.duration.takeIf { it > 0 } ?: _ui.value.durationMs,
                )
                if (playbackState == Player.STATE_ENDED) onEnded()
            }

            override fun onRenderedFirstFrame() {
                if (pictureInMs < 0 && preparedAt > 0) pictureInMs = android.os.SystemClock.elapsedRealtime() - preparedAt
            }

            override fun onTracksChanged(tracks: Tracks) {
                applySubtitleChoice(tracks)
                audioGroups = tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO && it.length > 0 }
                val labels = audioGroups.mapIndexed { i, g ->
                    val f = g.getTrackFormat(0)
                    f.label ?: f.language?.let { java.util.Locale(it).displayLanguage.ifBlank { it } } ?: "Track ${i + 1}"
                }
                val sel = audioGroups.indexOfFirst { it.isSelected }.coerceAtLeast(0)
                // The picker only appears when a file really has more than one audio track.
                _ui.value = _ui.value.copy(audioTracks = if (labels.size > 1) labels else emptyList(), audioIndex = sel)
            }

            override fun onPlayerError(error: PlaybackException) {
                val s = _ui.value
                val network = error.errorCode in NETWORK_ERRORS
                when {
                    // The chosen subtitle couldn't be downloaded beforehand, so the player fetches it
                    // itself: when that fails, carry on without it before blaming the connection.
                    network && remoteSubtitle && !subtitleFallbackTried -> {
                        subtitleFallbackTried = true
                        _ui.value = s.copy(subtitleIndex = -1)
                        viewModelScope.launch { prepare(player.currentPosition, true) }
                    }
                    // The connection dropped (Wi-Fi blip, router restart): try the same file again at the
                    // same spot, waiting a little longer each time, for about a minute. Nothing about
                    // the video changes (it used to turn the subtitles off, then lower the quality).
                    network && netRetries < 8 -> {
                        netRetries++
                        lastNetError = System.currentTimeMillis()
                        _ui.value = s.copy(buffering = true)
                        retryJob?.cancel()
                        retryJob = viewModelScope.launch {
                            delay(minOf(2_000L * netRetries, 10_000L))
                            player.prepare()          // the same file, from where it stopped
                        }
                    }
                    network -> _ui.value = s.copy(error = playbackMessage(error), loading = false)
                    // The TV's copy of the file doesn't play (damaged, or the file changed on Cinemana):
                    // dropped, and the same file read again from Cinemana.
                    !cacheCleared && currentKey.isNotEmpty() && MediaCache.has(currentKey) -> {
                        cacheCleared = true
                        filler.stop()
                        val key = currentKey
                        val at = player.currentPosition
                        viewModelScope.launch {
                            withContext(Dispatchers.IO) { MediaCache.forget(key) }
                            prepare(at, true)
                        }
                    }
                    // A subtitle file the player can't read: carry on without it.
                    s.subtitleIndex >= 0 && !subtitleFallbackTried -> {
                        subtitleFallbackTried = true
                        _ui.value = s.copy(subtitleIndex = -1)
                        viewModelScope.launch { prepare(player.currentPosition, true) }
                    }
                    // This file can't be played (missing on the server, or a format this TV can't
                    // decode): the next quality.
                    s.streamIndex + 1 < s.streams.size -> switchStream(s.streamIndex + 1, userChoice = false)
                    else -> _ui.value = s.copy(error = playbackMessage(error), loading = false)
                }
            }
        })
        load(initialId, initialStartMs)
    }

    fun load(id: String, startMs: Long) {
        saveProgress(force = true)               // where the title we're leaving got to
        // The previous file stops at once: it never keeps playing, and never counts as the new
        // title, while the new one loads (its subtitles can take a few seconds).
        started = false
        prepareGen++
        if (player.mediaItemCount > 0) { player.stop(); player.clearMediaItems() }
        session = System.currentTimeMillis()
        finishSaved = false
        filler.stop()
        cacheCleared = false
        currentId = id
        logged = false
        playedMs = 0L
        lastSaved = 0L
        finishedHandled = false
        subtitleFallbackTried = false
        skippedRanges = HashSet()
        passedRanges = HashSet()
        markedScenes = emptyList()
        // (a sleep timer carries on into the next title; "at the end of this one" was for that one)
        _ui.value = _ui.value.let { o ->
            PlayerUi(loading = true, speed = o.speed, episodes = o.episodes, currentId = id, sleepAt = o.sleepAt, sleepMinutes = if (o.sleepAt > 0) o.sleepMinutes else 0)
        }
        timingJob?.cancel(); ownLines = null; ownLinesFor = ""
        stalls.clear(); stallSince = 0L; stopsThisTitle = 0
        // Picking episodes quickly one after another: only the last one loads (an older, slower answer
        // can never replace it).
        loadJob?.cancel()
        retryJob?.cancel()
        netRetries = 0
        loadJob = viewModelScope.launch {
            attempt {
                settings = app.stores.currentSettings()
                // the title's details and its files at the same time (one wait instead of two)
                // (its files usually got ready while its page was open: see [PlayWarmer])
                // (tried again by itself when the connection fails, as playback is: the next episode starting on its own
                // at night isn't stopped by a moment's trouble)
                val (video, streams) = triedAgain {
                    kotlinx.coroutines.coroutineScope {
                        val v = async { asking("details") { repo.catalog.info(id) } }
                        val f = async { asking("files") { repo.catalog.freshStreams(id) ?: repo.catalog.streams(id) } }
                        v.await() to f.await()
                    }
                }
                if (streams.isEmpty()) error(t("No playable files for this title"))
                if (video.isSeries || video.isEpisode) {
                    val root = video.showId
                    if (episodes.isEmpty() || episodes.none { it.id == id }) {
                        // the show's details and its episodes at the same time
                        kotlinx.coroutines.coroutineScope {
                            val r = async { attempt { repo.catalog.info(root) }.getOrNull() }
                            val e = async { attempt { repo.catalog.episodes(root) }.getOrDefault(emptyList()) }
                            seriesRoot = r.await()?.also { repo.episodeInfo.warm(it) }
                            episodes = e.await()
                        }
                    }
                } else {
                    episodes = emptyList(); seriesRoot = null
                }
                Triple(video, streams, episodes)
            }.onSuccess { (video, streams, eps) ->
                if (!isActive) return@launch            // another episode was picked meanwhile
                markedScenes = video.markedScenes
                val ar = settings.preferArabicTitles
                val idx = eps.indexOfFirst { it.id == id }
                val next = if (idx >= 0) eps.getOrNull(idx + 1) else null
                val isEpisode = idx >= 0
                val showTitle = seriesRoot?.title(ar)?.takeIf { isEpisode && it.isNotBlank() } ?: video.title(ar)
                val subs = video.subtitles
                val prefs = seriesRoot?.let { app.stores.showPrefs(it.id) }
                lastAutoSkip = null

                // Subtitles: this show's last choice, else Arabic by default.
                var subIdx = if (!settings.subtitlesEnabled || subs.isEmpty()) -1
                    else subs.indexOfFirst { it.isArabic }.takeIf { it >= 0 } ?: 0
                when (val p = prefs?.subtitle) {
                    null -> Unit
                    "off" -> subIdx = -1
                    else -> subs.indexOfFirst { it.label == p }.takeIf { it >= 0 }
                        ?.let { subIdx = it }
                        ?: subs.indexOfFirst { it.name == p.substringBefore(" · ") }.takeIf { it >= 0 }?.let { subIdx = it }
                }
                // Quality: the one picked for this show, else the highest the screen shows.
                val streamIdx = pickStream(streams, prefs?.qualityHeight, maxStartHeight)

                val root = seriesRoot
                fun line(x: com.cinematv.app.data.repo.EpisodeExtras) =
                    if (isEpisode) (com.cinematv.app.ui.Labels.episode(video.seasonNo, video.episodeNo) + "  " +
                        com.cinematv.app.data.repo.episodeName(video.title(ar).takeIf { it != showTitle }, x.names[id], ar).orEmpty()).trim()
                    else listOfNotNull(video.year).joinToString()
                val known = if (root != null && isEpisode) repo.episodeLooks.cachedEpisodeExtras(root, eps) else com.cinematv.app.data.repo.EpisodeExtras()
                _ui.value = _ui.value.copy(
                    video = video, title = showTitle, extras = known,
                    subtitleLine = line(known),
                    streams = streams, streamIndex = streamIdx,
                    subtitles = subs, subtitleIndex = subIdx, next = next, error = null,
                    episodes = eps, currentId = id,
                    autoSkip = prefs?.autoSkipIntro == true, canAutoSkip = seriesRoot != null,
                    hasMarkedScenes = markedScenes.isNotEmpty(),
                )
                // episode names arrive in the background (looked up once per show)
                if (root != null && isEpisode && known.isEmpty()) launch {
                    val found = attempt { repo.episodeLooks.episodeExtras(root, eps) }.getOrNull()
                    if (found != null && !found.isEmpty() && currentId == id) _ui.value = _ui.value.copy(extras = found, subtitleLine = line(found))
                }
                val mine = app.stores.progressOf(owner)
                // a place kept under this episode's earlier copy (Cinemana replaced it: a new id) is this one's, as its
                // page showed it: it starts there, and it's kept under this id from now on (until 1.64 it started at
                // the beginning, and the old copy's place stayed behind)
                val earlier = if (isEpisode) com.cinematv.app.data.repo.WatchedRule.earlierCopy(mine, video.showId, eps, video) else null
                if (earlier != null) app.stores.movePlaceFor(owner, earlier.videoId, id)
                val own = mine[id] ?: earlier?.copy(videoId = id)
                // after a long break it starts a few seconds earlier, to pick up the thread (as YouTube does)
                val saved = own?.takeIf { it.isInProgress }?.let { e ->
                    (e.positionMs - resumeStepBackMs(System.currentTimeMillis() - e.updatedAt)).coerceAtLeast(0L)
                }
                // rewound near its start and left there: it simply goes on from there (nothing to ask)
                val keptAt = own?.takeIf { !it.isInProgress && it.inContinue }?.positionMs
                when {
                    startMs >= 0 -> begin(startMs)
                    startMs == Start.ASK && saved != null -> _ui.value = _ui.value.copy(loading = false, askResumeAt = saved)
                    else -> begin(saved ?: keptAt ?: 0L)
                }
            }.onFailure {
                _ui.value = _ui.value.copy(
                    loading = false,
                    // (what failed under it, as under a playback error: for reporting)
                    error = when {
                        // Cinemana answered with nothing: it's Cinemana, not the connection
                        it is java.io.IOException && emptyAnswer(it) -> t("Cinemana sent an empty answer. Try again in a moment.") + "\n" + reasonLine(it)
                        it is java.io.IOException -> t("Can't reach Cinemana. Check the connection and try again.") + "\n" + reasonLine(it)
                        it is IllegalStateException -> it.message ?: t("Couldn't load this video")   // the app's own words
                        else -> t("Couldn't load this video") + "\n" + reasonLine(it)
                    },
                )
            }
        }
    }

    /** Answer to "Resume or start over?". */
    fun chooseStart(resume: Boolean) {
        val at = _ui.value.askResumeAt ?: return
        _ui.value = _ui.value.copy(askResumeAt = null)
        viewModelScope.launch { begin(if (resume) at else 0L) }
    }

    private suspend fun begin(positionMs: Long) {
        player.setPlaybackSpeed(_ui.value.speed)
        prepare(positionMs, playWhenReady = true)
        startTicker()
    }

    /**
     * Loads the current file. Every subtitle of the video is attached at once (downloaded in
     * parallel, cached), so switching subtitles later is instant: no reload, no buffering.
     */
    private suspend fun prepare(positionMs: Long, playWhenReady: Boolean) {
        preparedAt = android.os.SystemClock.elapsedRealtime(); pictureInMs = -1L
        val gen = ++prepareGen
        val forId = currentId
        val s = _ui.value
        val stream = s.streams.getOrNull(s.streamIndex) ?: return
        val subs = s.subtitles
        val local = kotlinx.coroutines.coroutineScope {
            // the chosen one may take a while; the others never hold up the start for long (a slow one
            // keeps downloading in the background and is ready next time)
            subs.mapIndexed { i, sub ->
                async { i to kotlinx.coroutines.withTimeoutOrNull(if (i == s.subtitleIndex) 10_000L else 1_500L) { SubtitleFiles.local(sub) } }
            }.map { it.await() }
        }
        if (gen != prepareGen || forId != currentId) return   // a newer choice (or another title) took over meanwhile
        val configs = ArrayList<MediaItem.SubtitleConfiguration>()
        val attached = HashMap<Int, String>()
        for ((i, uri) in local) {
            val sub = subs[i]
            // Files that downloaded fine are attached; one that didn't only if it's the one chosen (as
            // before: if it then fails, the video carries on without subtitles).
            if (uri == null || (uri.scheme != "file" && i != s.subtitleIndex)) continue
            val label = "cinemana-sub-$i"
            configs += MediaItem.SubtitleConfiguration.Builder(uri)
                .setId(label)
                .setMimeType(mimeFor(sub.extension))
                .setLanguage(if (sub.isArabic) "ar" else "en")
                .setLabel(label)
                .build()
            attached[i] = label
        }
        attachedSubs = attached
        remoteSubtitle = local.any { (i, uri) -> i == s.subtitleIndex && uri != null && uri.scheme != "file" }
        currentUrl = cleanUrl(stream.videoUrl.orEmpty())
        currentKey = MediaCache.key(forId, stream)
        keptMs = 0L; keptCheckedAt = 0L
        val builder = MediaItem.Builder().setUri(currentUrl).setMediaId(forId).setCustomCacheKey(currentKey)
        if (configs.isNotEmpty()) builder.setSubtitleConfigurations(configs)
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_TEXT)
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, s.subtitleIndex !in attached)
            .build()
        _cues.value = ""
        started = false
        player.setMediaItem(builder.build(), positionMs)
        player.prepare()
        player.playWhenReady = playWhenReady
        _ui.value = _ui.value.copy(loading = false, wantPlay = playWhenReady)
    }

    /** Shows the chosen subtitle (or none) using the tracks already attached to the video. */
    private fun applySubtitleChoice(tracks: Tracks = player.currentTracks): Boolean {
        val index = _ui.value.subtitleIndex
        val params = player.trackSelectionParameters.buildUpon()
        if (index < 0) {
            player.trackSelectionParameters = params.clearOverridesOfType(C.TRACK_TYPE_TEXT).setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
            _cues.value = ""
            return true
        }
        val label = attachedSubs[index] ?: return false
        val text = tracks.groups.filter { it.type == C.TRACK_TYPE_TEXT && it.length > 0 }
        if (text.isEmpty()) return tracks.groups.isEmpty()   // tracks not known yet: applied when they arrive
        val f = { g: Tracks.Group -> g.getTrackFormat(0) }
        // by its label/id; else by position (attached files come after any built into the video, in order)
        val group = text.firstOrNull { f(it).label == label || f(it).id?.endsWith(label) == true }
            ?: attachedSubs.keys.sorted().indexOf(index).let { pos -> text.takeLast(attachedSubs.size).getOrNull(pos) }
            ?: return false
        if (group.isSelected && !player.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT)) return true
        player.trackSelectionParameters = params
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, 0))
            .build()
        _cues.value = ""
        return true
    }

    private fun mimeFor(ext: String) = when (ext.lowercase()) {
        "vtt", "webvtt" -> MimeTypes.TEXT_VTT
        "ass", "ssa" -> MimeTypes.TEXT_SSA
        "ttml", "xml", "dfxp" -> MimeTypes.APPLICATION_TTML
        else -> MimeTypes.APPLICATION_SUBRIP
    }

    /**
     * The rest of the file playing, from about where it's watched, onto the TV (in the background); then the
     * next episodes (#121).
     */
    private fun fillAhead() {
        val dur = player.duration.takeIf { it > 0 } ?: return
        if (currentKey.isEmpty() || player.currentMediaItem?.mediaId != currentId) return
        filler.next = episodesAfter(episodes, currentId)
        filler.start(currentUrl, currentKey, player.currentPosition.toDouble() / dur)
    }

    /**
     * The file episode [id] will play when its turn comes, picked as [load] picks it (the quality picked for this
     * show, else the highest the screen shows), to get it ready on the TV (#121). [fresh]: asked from Cinemana again.
     */
    private suspend fun fileToKeep(id: String, fresh: Boolean): FileToKeep? = attempt {
        val streams = (if (fresh) null else repo.catalog.freshStreams(id)) ?: repo.catalog.streams(id)
        val prefs = seriesRoot?.let { app.stores.showPrefs(it.id) }
        val stream = streams.getOrNull(pickStream(streams, prefs?.qualityHeight, maxStartHeight)) ?: return null
        val url = cleanUrl(stream.videoUrl.orEmpty())
        if (MediaCache.canKeep(url)) FileToKeep(url, MediaCache.key(id, stream)) else null
    }.getOrNull()

    private var keptMs = 0L
    private var keptCheckedAt = 0L

    /** Up to where (ms) the TV has the file without a gap from [pos] (asked every 2 seconds); 0 = not known. */
    private fun keptUntil(pos: Long, dur: Long): Long {
        val now = android.os.SystemClock.uptimeMillis()
        if (now - keptCheckedAt > 2_000) {
            keptCheckedAt = now
            keptMs = if (currentKey.isEmpty() || dur <= 0) 0L else MediaCache.keptAhead(currentKey, pos, dur)
        }
        return if (keptMs > 0) (pos + keptMs).coerceAtMost(dur) else 0L
    }

    /** After a jump further than the download has got, it carries on from the new spot. */
    private fun fillFrom(ms: Long) {
        keptCheckedAt = 0L                    // the timeline's "loaded" part is asked again at the new spot
        val dur = player.duration.takeIf { it > 0 } ?: return
        filler.moveTo(ms.toDouble() / dur)
    }

    // ------------------------------------------------------------ controls

    /** Any remote press: resets the "still watching" and sleep clocks. */
    fun interaction() {
        lastInteraction = System.currentTimeMillis()
        autoPlayedInRow = 0
    }

    fun togglePlay() {
        interaction()
        if (player.playWhenReady) player.pause()
        else {
            if (player.playbackState == Player.STATE_ENDED) player.seekTo(0)
            else stepBackAfterBreak()
            player.play()
        }
        _ui.value = _ui.value.copy(wantPlay = player.playWhenReady)
    }

    /**
     * Play after a pause: a few seconds back only when you were really away — the player left the screen
     * during the pause (the screensaver came on, the TV slept, another app opened), or the pause lasted 30
     * minutes or more (see [resumeStepBackMs]). Otherwise it goes on exactly where it stopped.
     */
    private fun stepBackAfterBreak() {
        val away = awayDuringPause
        awayDuringPause = false
        if (pausedSince <= 0L) return
        val pause = System.currentTimeMillis() - pausedSince
        val back = when {
            away -> maxOf(5_000L, resumeStepBackMs(pause))
            pause >= 30 * 60_000L -> resumeStepBackMs(pause)
            else -> 0L
        }
        if (back <= 0L) return
        val to = (player.currentPosition - back).coerceAtLeast(0L)
        player.setSeekParameters(SeekParameters.EXACT)
        player.seekTo(to)
        _ui.value = _ui.value.copy(positionMs = to)
    }

    fun pause() { if (player.playWhenReady) togglePlay() }

    /** The player is no longer on screen (lifecycle stop): it pauses, and Play later steps back a little. */
    fun onStopped() {
        awayDuringPause = true
        player.pause()
    }

    /**
     * ◀/▶ while seeking: the target moves immediately on screen, and the player seeks once the
     * presses stop. Works the same while paused (it loads and shows the new spot).
     */
    fun seekBy(deltaMs: Long) {
        interaction()
        lastSeekAt = System.currentTimeMillis()
        val dur = player.duration.takeIf { it > 0 } ?: Long.MAX_VALUE
        val base = _ui.value.scrubMs ?: player.currentPosition
        val target = (base + deltaMs).coerceIn(0, dur)
        _ui.value = _ui.value.copy(scrubMs = target, positionMs = target)
        scrubJob?.cancel()
        scrubJob = viewModelScope.launch {
            delay(450)
            // Skipping lands on the nearest spot the video can start from at once (at most 4 seconds further
            // in the direction pressed), instead of decoding its way to the exact second: much quicker.
            val back = target < player.currentPosition
            player.setSeekParameters(if (back) SeekParameters(4_000_000L, 0L) else SeekParameters(0L, 4_000_000L))
            player.seekTo(target)
            fillFrom(target)
            delay(150)
            _ui.value = _ui.value.copy(scrubMs = null)
        }
    }

    fun seekTo(ms: Long) {
        lastSeekAt = System.currentTimeMillis()
        scrubJob?.cancel()
        _ui.value = _ui.value.copy(scrubMs = null)
        player.setSeekParameters(SeekParameters.EXACT)        // skipping an intro or a scene: to the exact second
        player.seekTo(ms.coerceAtLeast(0)); tick()
        fillFrom(ms)
    }

    fun skipIntro() { interaction(); _ui.value.skipRange?.let { skipPast(it, auto = false) } }

    /**
     * Jumps to the end of [range], [SKIP_EARLY_S] seconds before the end Cinemana gives (it's often a little
     * late: nothing of the episode is missed), never before the intro's start; the button isn't offered in
     * those last seconds. Other ranges the jump lands inside count as passed (no chain of skips).
     */
    private fun skipPast(range: LongRange, auto: Boolean) {
        val landing = maxOf(range.first, range.last - SKIP_EARLY_S)
        skippedRanges += range
        passedRanges += scenes(_ui.value.video, player.duration.coerceAtLeast(0)).intros.filter { it != range && landing in it }
        if (auto) {
            lastAutoSkip = range
            _ui.value = _ui.value.copy(introSkippedAt = System.currentTimeMillis())
        }
        seekTo(landing * 1000)
    }

    fun switchStream(index: Int, userChoice: Boolean = true) {
        val pos = player.currentPosition
        lastSeekAt = System.currentTimeMillis()
        stalls.clear(); stallSince = 0L
        _ui.value = _ui.value.copy(streamIndex = index, error = null)
        if (userChoice) {
            val h = _ui.value.streams.getOrNull(index)?.height ?: 0
            seriesRoot?.id?.let { root -> app.appScope.launch { app.stores.saveShowPrefs(root) { it.copy(qualityHeight = h) } } }
        }
        viewModelScope.launch { prepare(pos, true) }
    }

    fun selectSubtitle(index: Int) {
        val s = _ui.value
        seriesRoot?.id?.let { root ->
            val label = s.subtitles.getOrNull(index)?.label ?: "off"
            app.appScope.launch { app.stores.saveShowPrefs(root) { it.copy(subtitle = label) } }
        }
        if (index == s.subtitleIndex) return
        // another subtitle has its own timing: back to the file's
        timingJob?.cancel()
        _ui.value = s.copy(subtitleIndex = index, subDelayMs = 0L)
        // Already attached to the video: switch instantly. Otherwise (its file failed earlier) reload.
        if (!applySubtitleChoice()) {
            val pos = player.currentPosition
            viewModelScope.launch { prepare(pos, player.playWhenReady) }
        }
    }

    /** The text of the player's own subtitle lines. */
    private fun cueText(cues: List<androidx.media3.common.text.Cue>): String =
        cues.mapNotNull { it.text?.toString()?.trim()?.takeIf { t -> t.isNotEmpty() } }.joinToString("\n")

    /**
     * Moves the subtitles [steps] half-seconds later (+) or earlier (−), for this title. The app then
     * shows the chosen file's lines itself at the moved times (the player can't show a line before its
     * time); back at 0 the player shows them again.
     */
    fun shiftSubtitles(steps: Int) {
        interaction()
        val s = _ui.value
        if (s.subtitleIndex < 0) return
        val delay = (s.subDelayMs + steps * 500L).coerceIn(-60_000L, 60_000L)
        _ui.value = s.copy(subDelayMs = delay)
        timingJob?.cancel()
        if (delay == 0L) { _cues.value = cueText(player.currentCues.cues); return }
        val sub = s.subtitles.getOrNull(s.subtitleIndex) ?: return
        timingJob = viewModelScope.launch {
            val lines = ownLines.takeIf { ownLinesFor == sub.url } ?: readLines(sub)?.also { ownLines = it; ownLinesFor = sub.url }
            if (lines == null) {
                _ui.value = _ui.value.copy(subDelayMs = 0L)
                com.cinematv.app.ui.components.Toaster.show(t("This subtitle's timing can't be changed"))
                return@launch
            }
            while (isActive) {
                _cues.value = SubtitleLines.at(lines, player.currentPosition - _ui.value.subDelayMs)
                delay(60)
            }
        }
    }

    /** The subtitle file's lines (the copy kept on the TV, downloaded if need be); null = not a .srt / .vtt. */
    private suspend fun readLines(sub: Subtitle): List<TimedText>? = withContext(Dispatchers.IO) {
        attempt {
            val uri = SubtitleFiles.local(sub) ?: return@attempt null
            if (uri.scheme != "file") return@attempt null
            SubtitleLines.parse(File(uri.path!!).readText(Charsets.UTF_8))
        }.getOrNull()
    }

    /**
     * Sleep timer: [minutes] from now the sound fades out and playback pauses (the TV can then sleep);
     * -1 = when this title ends (nothing plays next by itself); 0 = off.
     */
    fun setSleep(minutes: Int) {
        interaction()
        sleepJob?.cancel()
        _ui.value = when {
            minutes == 0 -> _ui.value.copy(sleepAt = 0L, sleepAtEnd = false, sleepMinutes = 0)
            minutes < 0 -> _ui.value.copy(sleepAt = 0L, sleepAtEnd = true, sleepMinutes = -1)
            else -> _ui.value.copy(sleepAt = System.currentTimeMillis() + minutes * 60_000L, sleepAtEnd = false, sleepMinutes = minutes)
        }
        if (minutes > 0) sleepJob = viewModelScope.launch {
            while (isActive) {
                val left = _ui.value.sleepAt - System.currentTimeMillis()
                if (_ui.value.sleepAt == 0L) return@launch
                if (left <= 0) break
                delay(left.coerceAtMost(30_000L))
            }
            fallAsleep()
        }
    }

    /** The sleep timer ran out: the sound fades out over a few seconds, then the video pauses. */
    private suspend fun fallAsleep() {
        val volume = player.volume
        repeat(20) { i -> player.volume = volume * (1f - (i + 1) / 20f); delay(150) }
        player.pause()
        player.volume = volume
        _ui.value = _ui.value.copy(sleepAt = 0L, sleepAtEnd = false, sleepMinutes = 0)
        saveProgress(force = true)
    }

    /** What the details panel shows now (asked once a second while it's on). */
    fun stats(): PlaybackStats {
        val f = player.videoFormat
        val dur = player.duration.takeIf { it > 0 } ?: _ui.value.durationMs
        // the video's own bitrate; when it doesn't say, the file's average: its size over its length
        val bps = f?.averageBitrate?.takeIf { it > 0 }?.toLong() ?: f?.bitrate?.takeIf { it > 0 }?.toLong()
            ?: MediaCache.knownLength(currentKey)?.takeIf { dur > 0 }?.let { it * 8_000 / dur } ?: 0L
        val counters = player.videoDecoderCounters?.also { it.ensureUpdated() }
        val pos = player.currentPosition
        // the timeline's own answer (the copy is asked at most every 2 seconds): the panel adds no lookups of its own
        val kept = if (currentKey.isEmpty() || dur <= 0) -1L else (keptUntil(pos, dur) - pos).coerceAtLeast(0L)
        return PlaybackStats(
            video = if (f == null) "—" else videoText(f.width, f.height, f.frameRate, codecName(f.codecs, f.sampleMimeType), bps),
            dropped = counters?.let { droppedText(it.droppedBufferCount, it.renderedOutputBufferCount) } ?: "—",
            loaded = durationText(player.totalBufferedDuration),
            onTv = when {
                kept < 0 -> "—"
                pos + kept >= dur - 1_000 -> t("all of the rest")
                else -> durationText(kept)
            },
            // what the videos' downloads bring in now: the player's own and the background's (the rest of the title)
            speed = downloadText(speedMeter.read(android.os.SystemClock.elapsedRealtime(), com.cinematv.app.data.repo.VideoTraffic.bytes())),
            pictureIn = durationText(pictureInMs),
            stops = stopsThisTitle.toString(),
        )
    }

    /** The TV has a connection to the internet (Android says so); true when it can't tell. */
    private fun online(): Boolean = runCatching {
        val cm = app.getSystemService(android.net.ConnectivityManager::class.java)
        cm.getNetworkCapabilities(cm.activeNetwork)?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
    }.getOrDefault(true)

    /**
     * Playback keeps stopping to load (3 times in 2 minutes, or once for over 8 seconds): one quality lower from the
     * same spot, said on screen. For this title only: not kept for the show (the next title starts at its highest
     * again, as a quality picked in the Quality panel is). Again one lower if it still keeps stopping.
     */
    private fun stepDownForSlowInternet() {
        // no internet at all (not a slow one): a lower quality wouldn't load either; the player's own retries carry on
        if (!online()) return
        val s = _ui.value
        val lower = stepDown(s.streams, s.streamIndex) ?: return
        switchStream(lower, userChoice = false)
        _ui.value = _ui.value.copy(steppedDownAt = System.currentTimeMillis(), steppedDownTo = s.streams[lower].label)
    }

    fun setSpeed(speed: Float) {
        player.setPlaybackSpeed(speed)
        _ui.value = _ui.value.copy(speed = speed)
    }

    fun selectAudio(index: Int) {
        val g = audioGroups.getOrNull(index) ?: return
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, 0))
            .build()
        _ui.value = _ui.value.copy(audioIndex = index)
    }

    /** Skip this show's intros automatically (remembered for this show only). */
    fun setAutoSkip(on: Boolean) {
        val root = seriesRoot ?: return
        _ui.value = _ui.value.copy(autoSkip = on)
        val title = _ui.value.title
        app.appScope.launch { app.stores.saveShowPrefs(root.id) { it.copy(autoSkipIntro = on, title = title) } }
    }

    /** ◀ right after an automatic skip: back to the start of the intro (it won't be skipped again). */
    fun undoAutoSkip(): Boolean {
        val r = lastAutoSkip ?: return false
        if (System.currentTimeMillis() - _ui.value.introSkippedAt > 6_000) return false
        lastAutoSkip = null
        _ui.value = _ui.value.copy(introSkippedAt = 0L)
        seekTo(r.first * 1000)
        return true
    }

    /**
     * The error's Retry: the title that failed again, where it was. (Until 1.64 it was the title the player was opened
     * with, once a next episode had failed to load: Retry played the one just watched again from its start.)
     */
    fun retry() = load(currentId, Start.RESUME)

    fun playNext(auto: Boolean = false) {
        val next = _ui.value.next ?: return
        if (auto) autoPlayedInRow++ else interaction()
        load(next.id, Start.RESUME)
    }

    /** Episodes panel: play another episode of this show (resumes where you left it). */
    fun playEpisode(id: String) {
        if (id == currentId) return
        interaction()
        autoPlayedInRow = 0
        load(id, Start.RESUME)
    }

    /** "Are you still watching?" → Continue. */
    fun stillHere() {
        interaction()
        _ui.value = _ui.value.copy(stillWatching = false)
        stepBackAfterBreak()
        player.play()
    }

    private fun onEnded() {
        if (!playingCurrent()) return
        // A file cut short (it stops long before its length) isn't "watched", and nothing plays next
        // by itself; the Up next card still offers the next episode.
        val dur = player.duration
        if (dur > 0 && player.currentPosition < dur * 0.9) { saveProgress(force = true); return }
        saveFinished(); onFinishedOnce(); logToHistory()     // (each happens once per title)
        // sleep timer "at the end of this one": nothing plays next by itself
        if (_ui.value.sleepAtEnd) { _ui.value = _ui.value.copy(sleepAtEnd = false, sleepMinutes = 0); player.pause(); return }
        viewModelScope.launch {
            if (_ui.value.next != null && settings.autoplayNext) {
                delay(800)
                if (_ui.value.ended && !_ui.value.stillWatching) playNext(auto = true)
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
        val current = playingCurrent()
        // the timeline shows the current title's file only (nothing while the next one loads)
        val ours = player.currentMediaItem?.mediaId == currentId
        val pos = if (ours) player.currentPosition else 0L
        val dur = if (ours) player.duration.takeIf { it > 0 } ?: 0 else 0
        val secs = pos / 1000
        val video = _ui.value.video
        // Only once the video has really started at its position (a resume never shows the intro button
        // from a stale 0:00), and only for ranges that can be an intro.
        val sc = if (current && dur > 0) scenes(video, dur) else NO_SCENES
        val intros = sc.intros
        val range = skipButtonRange(secs, intros, passedRanges)
        val autoRange = if (!_ui.value.autoSkip) null else autoSkipRange(secs, dur, intros, skippedRanges + passedRanges)
        val scrubbing = _ui.value.scrubMs != null
        _ui.value = _ui.value.copy(
            positionMs = _ui.value.scrubMs ?: pos, durationMs = dur,
            bufferedMs = if (ours) maxOf(player.bufferedPosition, keptUntil(pos, dur)) else 0L, creditsAtMs = sc.creditsAtMs,
            // no Skip intro button for an intro that is about to go by itself
            skipRange = range?.takeIf { it != autoRange },
        )
        if (autoRange != null && !scrubbing && player.isPlaying) skipPast(autoRange, auto = true)
        // Scenes Cinemana marks as unsuitable for families: skipped whenever "Skip inappropriate scenes"
        // is on, as in the official app (also after seeking back into one). A short message says so.
        if (current && dur > 0 && settings.skipMarkedScenes && !scrubbing && player.isPlaying) {
            markedScenes.firstOrNull { pos >= it.first * 1000 - 250 && pos < it.last * 1000 + 250 }?.let { r ->
                _ui.value = _ui.value.copy(sceneSkippedAt = System.currentTimeMillis())
                seekTo((r.last * 1000 + 250).coerceAtMost(dur))
            }
        }
        if (current && dur > 0 && (pos.toFloat() / dur >= 0.93f || (sc.creditsAtMs > 0 && pos >= sc.creditsAtMs))) {
            saveFinished()        // credits: this episode is done, the next one goes to Continue watching
            onFinishedOnce()
            logToHistory()
        }
        // Only real watching goes into the Cinemana history: ~2 minutes of playback (less for very short
        // videos). Opening an episode by mistake no longer marks it or moves "Up next" forward.
        if (current && player.isPlaying && !logged) {
            playedMs += 500
            val needed = if (dur > 0) minOf(120_000L, dur / 3) else 120_000L
            if (playedMs >= needed) logToHistory()
        }
        // one long stop to load (over 8 seconds) is enough to go one quality lower
        if (stallSince > 0 && _ui.value.buffering && System.currentTimeMillis() - stallSince > 8_000) stepDownForSlowInternet()
        if (player.isPlaying) {
            if (netRetries > 0 && System.currentTimeMillis() - lastNetError > 30_000) netRetries = 0
            if (current && (pos - lastSaved > 10_000 || lastSaved - pos > 10_000)) saveProgress()
            // "Are you still watching?": 3 episodes in a row, or 2½ hours, without a button press.
            val idle = System.currentTimeMillis() - lastInteraction
            if (!_ui.value.stillWatching && (autoPlayedInRow >= 3 || idle > 150 * 60_000L)) {
                player.pause()
                _ui.value = _ui.value.copy(stillWatching = true)
            }
        }
        // Paused for 30 minutes (or the question unanswered for 5): close so the TV can sleep.
        if (!player.playWhenReady && pausedSince > 0) {
            val limit = if (_ui.value.stillWatching) 5 * 60_000L else 30 * 60_000L
            if (System.currentTimeMillis() - pausedSince > limit && !_ui.value.exit) {
                saveProgress(force = true)
                _ui.value = _ui.value.copy(exit = true)
            }
        }
    }

    private fun logToHistory() {
        if (logged) return
        logged = true
        val id = currentId
        val v = _ui.value.video?.takeIf { it.id == id }
        val show = seriesRoot?.id
        // appScope: the retries keep going even if the player is closed.
        app.appScope.launch {
            repo.library.logWatched(id, owner)
            repo.subscriptions.clearNewEpisode(id, owner, show, v?.seasonNo ?: 0, v?.episodeNo ?: 0)
        }
    }

    /** Last available episode watched → remember it, to flag a new season/episode later. */
    private fun onFinishedOnce() {
        if (finishedHandled) return
        finishedHandled = true
        val root = seriesRoot ?: return
        val v = _ui.value.video ?: return
        if (_ui.value.next != null || episodes.isEmpty()) return
        val title = _ui.value.title
        val count = episodes.size
        app.appScope.launch {
            repo.subscriptions.rememberFinishedShow(root.id, title, root.thumb ?: v.thumb, v.id, count, season = v.seasonNo, episode = v.episodeNo, owner = owner)
        }
    }


    /** "Finished" and "next episode" are written together, in one step, so one can't land without the other. */
    private fun saveFinished() {
        if (finishSaved) return
        val done = progressEntry(finished = true) ?: return     // (only the current title's file counts)
        finishSaved = true
        val next = upNextEntry()
        app.appScope.launch {
            val existing = next?.let { app.stores.progressOf(owner)[it.videoId] }
            if (next != null && existing?.isInProgress != true) app.stores.saveProgressFor(owner, done, next)
            else app.stores.saveProgressFor(owner, done)
        }
    }

    private fun upNextEntry(): ProgressEntry? {
        val next = _ui.value.next ?: return null
        return ProgressOrder.stamp(ProgressEntry(
            videoId = next.id, positionMs = 0, durationMs = 0,
            updatedAt = System.currentTimeMillis() + 1,
            title = _ui.value.title, image = seriesRoot?.thumb ?: next.thumb ?: _ui.value.video?.thumb,
            seriesId = seriesRoot?.id, season = next.seasonNo, episode = next.episodeNo, upNext = true,
        ))
    }

    /** Where the current title is (or "finished"), as it's saved; null when nothing of it can count yet. */
    private fun progressEntry(finished: Boolean = false): ProgressEntry? {
        if (!playingCurrent()) return null
        val video = _ui.value.video ?: return null
        val dur = player.duration.takeIf { it > 0 } ?: return null
        // (numbered now, as it's made: a save that lands late never undoes a later one)
        return ProgressOrder.stamp(ProgressEntry(
            videoId = video.id, positionMs = if (finished) dur else player.currentPosition, durationMs = dur,
            updatedAt = System.currentTimeMillis(),
            title = _ui.value.title.ifBlank { video.title() },
            image = seriesRoot?.thumb ?: video.thumb,
            seriesId = seriesRoot?.id, season = video.seasonNo, episode = video.episodeNo,
            session = session,
        ))
    }

    private fun saveProgress(force: Boolean = false) {
        val entry = progressEntry() ?: return
        if (!force && entry.positionMs < 5_000) return
        lastSaved = entry.positionMs
        // appScope (not viewModelScope) so the final save in onCleared still runs.
        app.appScope.launch { app.stores.saveProgressFor(owner, entry) }
    }

    override fun onCleared() {
        saveProgress(force = true)
        ticker?.cancel()
        filler.stop()
        player.setPriorityTaskManager(null)
        player.release()
    }
}

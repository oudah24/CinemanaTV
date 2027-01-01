@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.cinematv.app.player

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.cinematv.app.CinemaApp
import com.cinematv.app.asking
import com.cinematv.app.attempt
import com.cinematv.app.data.model.TranscodedFile
import com.cinematv.app.data.model.Video
import com.cinematv.app.data.repo.AppSettings
import com.cinematv.app.triedAgain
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

class PlayerViewModel(initialId: String, private val initialStartMs: Long) : ViewModel() {
    private val app = CinemaApp.instance
    private val repo = app.repo

    /** What the player itself reads from the internet (not the TV's copy, not the background download). */
    private val playerReads = NetworkCount()

    val player: ExoPlayer = ExoPlayer.Builder(app)
        .setMediaSourceFactory(
            DefaultMediaSourceFactory(
                // DefaultDataSource handles file:// (our cached subtitles) and gives http(s) to the video
                // cache: the TV's copy where there is one, else the internet.
                DefaultDataSource.Factory(app, MediaCache.playerSource(playerReads))
            )
        )
        .setLoadControl(VideoLoadControl(videoMemory(Runtime.getRuntime().maxMemory())))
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

    /** The TV's copy of the file playing, filled in the background while the player rests, then the next episodes'. */
    private val tvCopy = TvCopy(viewModelScope, playerReads) { id, fresh -> fileToKeep(id, fresh) }

    private val _ui = MutableStateFlow(PlayerUi())
    val ui: StateFlow<PlayerUi> = _ui

    /** The subtitle and audio tracks of the title playing. */
    private val playerTracks = PlayerTracks(player, viewModelScope)
    /** The subtitle text on screen now; drawn by the app's own overlay so it can be fully styled. */
    val cues: StateFlow<String> = playerTracks.cues

    private var settings = AppSettings()
    private var currentId = initialId
    private var episodes: List<Video> = emptyList()
    private var seriesRoot: Video? = null
    private var ticker: Job? = null
    private var scrubJob: Job? = null
    private var skippedRanges = HashSet<LongRange>()
    /** Ranges a skip landed inside: never offered or skipped afterwards (one skip never sets off another). */
    private var passedRanges = HashSet<LongRange>()
    /** True once the current file is playing at its position (set when it becomes ready). */
    private var started = false

    private var scenesCache: Pair<String, Scenes>? = null
    /** Scenes Cinemana marks as unsuitable for families (skipped only with "Skip inappropriate scenes"). */
    private var markedScenes: List<LongRange> = emptyList()

    /** This file's intros and end credits ([scenesOf]), worked out once per title and length (asked every tick). */
    private fun scenes(video: Video?, durMs: Long): Scenes {
        video ?: return NO_SCENES
        val key = video.id + ":" + durMs / 1000 / 10
        scenesCache?.let { if (it.first == key) return it.second }
        return scenesOf(video.introScenes, durMs).also { scenesCache = key to it }
    }
    /**
     * The file in the player is the current title's and has started playing at its position. Only
     * then does anything about it count — saved position, "finished", "up next", history — so the
     * previous file (or a reload still on its way) can never be written down as this title.
     */
    private fun playingCurrent(): Boolean =
        started && player.currentMediaItem?.mediaId == currentId && _ui.value.video?.id == currentId

    private var lastAutoSkip: LongRange? = null
    private var loadJob: Job? = null
    /** Bumped by every [prepare]: a slower, older one (still fetching subtitles) then gives way. */
    private var prepareGen = 0

    // sleep timer
    private var sleepJob: Job? = null
    /** Tries again after the connection dropped, and stops to load while playing (a slow one). */
    private val connection = ConnectionWatch()
    /** Which quality to play as the connection changes. */
    private val quality = QualityControl()
    private var fileBytes = LongArray(0)
    private var sizesJob: Job? = null
    /** The tallest quality the next episode starts in, and is got ready in ([QualityControl.nextAtMost]); read by the download too. */
    @Volatile private var nextAtMost = Int.MAX_VALUE
    private var settleJob: Job? = null
    // measured for the details panel (Playback → Playback details): when the file was last started (a title, or a
    // new quality) and how long its picture took (how often this title stopped to load: [connection])
    private var preparedAt = 0L
    private var pictureInMs = -1L
    private var openedInMs = -1L
    /** Play pressed (or the title asked for, when it starts by itself), and how long its picture took from then. */
    private var playPressedAt = 0L
    private var sincePlayMs = -1L
    /** The TV's decoder: its name, whether it keeps up, and the tallest quality it's trusted with while the player is open. */
    private var decoderName = ""
    private val decoder = DecoderWatch()
    @Volatile private var decodesAtMost = Int.MAX_VALUE
    private var usualLabel = ""
    /** The last change of quality made by itself (Playback details). */
    private var changedText = ""
    /** The place a title taken up partway starts at, until its file is open ([START_EARLIER_US]); -1: none. */
    private var takenUpAt = -1L
    /** Playback details' download speed (see VideoTraffic). */
    private val speedMeter = SpeedMeter()
    private val backgroundMeter = SpeedMeter()

    // "Still watching?" / sleep bookkeeping
    private var lastInteraction = System.currentTimeMillis()
    /** The same file tried again after the connection dropped (waiting its turn). */
    private var retryJob: Job? = null
    private var autoPlayedInRow = 0
    private var pausedSince = 0L
    /** The player left the screen while paused (the screensaver came on, the TV slept, another app opened). */
    private var awayDuringPause = false
    /** The app isn't on screen: a title still loading then waits, paused, and no next one starts. */
    private var offScreen = false
    /**
     * What's written down about the title playing (its place, finished, the history), for the account the player was
     * opened for. Declared before init, which loads the first title: declared after it, its start would overwrite what
     * that first load set (once, the first title of every viewing had session 0).
     */
    private val record = WatchRecord(app.stores, repo.library, repo.subscriptions, app.appScope) {
        NowPlaying(currentId, playingCurrent(), _ui.value.video, _ui.value.title, seriesRoot, _ui.value.next, episodes,
            player.currentPosition, player.duration)
    }

    init {
        viewModelScope.launch { app.stores.settings.collect { settings = it } }
        player.addAnalyticsListener(object : androidx.media3.exoplayer.analytics.AnalyticsListener {
            override fun onVideoDecoderInitialized(
                eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime, decoderName: String, initializedTimestampMs: Long, initializationDurationMs: Long,
            ) { this@PlayerViewModel.decoderName = decoderName }
        })
        player.addListener(object : Player.Listener {
            override fun onCues(cueGroup: androidx.media3.common.text.CueGroup) = playerTracks.onCues(cueGroup.cues)

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                _ui.value = _ui.value.copy(isPlaying = isPlaying)
                if (!isPlaying) record.save(force = true)
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                _ui.value = _ui.value.copy(wantPlay = playWhenReady, asleep = _ui.value.asleep && !playWhenReady)
                pausedSince = if (playWhenReady) 0L else System.currentTimeMillis()
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                // playback stopping to load while it was playing (not a seek, a start or a new quality): what
                // that asks for is weighed at the next tick ([watchQuality])
                val loading = playbackState == Player.STATE_BUFFERING
                connection.loading(loading, started && player.playWhenReady, System.currentTimeMillis())
                if (playbackState == Player.STATE_READY && !started) {
                    started = true
                    fillAhead()
                    _ui.value.next?.let { PlayWarmer.warm(it.id, minOf(nextAtMost, decodesAtMost)) }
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
                if (sincePlayMs < 0 && playPressedAt > 0) sincePlayMs = System.currentTimeMillis() - playPressedAt
            }

            override fun onTracksChanged(tracks: Tracks) {
                if (!tracks.isEmpty()) opened()
                playerTracks.show(_ui.value.subtitleIndex, tracks)
                val (audio, playing) = playerTracks.audioIn(tracks)
                _ui.value = _ui.value.copy(audioTracks = audio, audioIndex = playing)
            }

            override fun onPlayerError(error: PlaybackException) {
                val s = _ui.value
                val step = recoveryFor(
                    network = error.errorCode in NETWORK_ERRORS,
                    // the chosen subtitle couldn't be downloaded beforehand, so the player fetches it itself
                    subtitleFromCinemana = playerTracks.chosenFromCinemana, subtitleDropped = playerTracks.chosenDropped,
                    netTries = connection.tries,
                    canDropTvCopy = tvCopy::canDrop,
                    subtitleOn = s.subtitleIndex >= 0,
                    streamIndex = s.streamIndex, streamCount = s.streams.size,
                )
                when (step) {
                    Recovery.WithoutSubtitle -> {
                        playerTracks.dropChosen()
                        playerTracks.stopMoving()            // (moved lines would go on showing with the subtitle off)
                        _ui.value = s.copy(subtitleIndex = -1, subDelayMs = 0L)
                        viewModelScope.launch { prepare(player.currentPosition, true) }
                    }
                    // (a Wi-Fi blip, a router restarting: nothing about the video changes; it used to turn the subtitles
                    // off, then lower the quality)
                    is Recovery.SameFileAgain -> {
                        connection.failed(System.currentTimeMillis())
                        quality.connectionFailed(android.os.SystemClock.elapsedRealtime())
                        _ui.value = s.copy(buffering = true)
                        retryJob?.cancel()
                        retryJob = viewModelScope.launch {
                            delay(step.afterMs)
                            player.prepare()          // the same file, from where it stopped
                        }
                    }
                    Recovery.WithoutTvCopy -> {
                        val key = tvCopy.drop()
                        val at = player.currentPosition
                        viewModelScope.launch {
                            withContext(Dispatchers.IO) { MediaCache.forget(key) }
                            prepare(at, true)
                        }
                    }
                    is Recovery.NextQuality -> {
                        quality.cantPlayAbove(s.streams[step.index].height)
                        if (error.errorCode in 4000..4999) {
                            // its format, which the next episodes have too: they start below it
                            decodesAtMost = minOf(decodesAtMost, s.streams[step.index].height)
                            changeQuality(step.index, Stepped.TV_CANT)
                        } else {
                            changedText = Stepped.NOT_SENT.words() + " " + s.streams[step.index].label
                            switchStream(step.index, userChoice = false)
                        }
                    }
                    Recovery.GiveUp -> _ui.value = s.copy(error = playbackMessage(error), loading = false)
                }
            }
        })
        load(initialId, initialStartMs)
    }

    fun load(id: String, startMs: Long) {
        record.save(force = true)               // where the title we're leaving got to
        // the next episode starts in what the connection has just kept up; the same title again, in its usual quality
        val atMost = if (id != currentId) nextAtMost else Int.MAX_VALUE
        settleJob?.cancel()
        // The previous file stops at once: it never keeps playing, and never counts as the new
        // title, while the new one loads (its subtitles can take a few seconds).
        started = false
        prepareGen++
        if (player.mediaItemCount > 0) { player.stop(); player.clearMediaItems() }
        record.newTitle(System.currentTimeMillis())
        tvCopy.newTitle()
        currentId = id
        playerTracks.newTitle()
        skippedRanges = HashSet()
        passedRanges = HashSet()
        markedScenes = emptyList()
        // (a sleep timer carries on into the next title; "at the end of this one" was for that one)
        _ui.value = _ui.value.let { o ->
            PlayerUi(loading = true, speed = o.speed, episodes = o.episodes, currentId = id, sleepAt = o.sleepAt, sleepMinutes = if (o.sleepAt > 0) o.sleepMinutes else 0)
        }
        connection.newTitle()
        changedText = ""
        // (Play: the press that opened the player or chose the episode; by itself: from now)
        playPressedAt = com.cinematv.app.ui.components.KeyLog.okPressedAt(within = 3_000) ?: System.currentTimeMillis()
        sincePlayMs = -1L
        // Picking episodes quickly one after another: only the last one loads (an older, slower answer
        // can never replace it).
        loadJob?.cancel()
        retryJob?.cancel()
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
                        // its subtitles start downloading as soon as they're known (the start waits for them: [prepare])
                        val d = v.await().also { app.appScope.launch { SubtitleFiles.warm(it.subtitles) } }
                        d to f.await()
                    }
                }
                if (streams.isEmpty()) error(t("No playable files for this title"))
                if (video.isSeries || video.isEpisode) {
                    val root = video.showId
                    if (episodes.isEmpty() || episodes.none { it.id == id }) {
                        // the show's details and its episodes at the same time (often known already: [PlayWarmer])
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
                val subIdx = startingSubtitle(subs, settings.subtitlesEnabled, prefs?.subtitle)
                // Quality: the one picked for this show, else the highest the screen shows, or what the connection kept
                // up a moment ago, in the episode before.
                val usual = pickStream(streams, prefs?.qualityHeight, maxStartHeight)
                val streamIdx = startIndex(id, streams, prefs?.qualityHeight, atMost)
                usualLabel = streams.getOrNull(usual)?.label.orEmpty()

                quality.newTitle(minOf(streams.getOrNull(usual)?.height ?: 0, decodesAtMost), now = android.os.SystemClock.elapsedRealtime(),
                    byHand = pickedByHand(streams, prefs?.qualityHeight, maxStartHeight))
                measureFiles(id, streams, usual)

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
                val mine = app.stores.progressOf(record.owner)
                // a place kept under this episode's earlier copy (Cinemana replaced it: a new id) is this one's, as its
                // page showed it: it starts there, and it's kept under this id from now on (until 1.64 it started at
                // the beginning, and the old copy's place stayed behind)
                val earlier = if (isEpisode) com.cinematv.app.data.repo.WatchedRule.earlierCopy(mine, video.showId, eps, video) else null
                if (earlier != null) app.stores.movePlaceFor(record.owner, earlier.videoId, id)
                val own = mine[id] ?: earlier?.copy(videoId = id)
                when (val at = whereToStart(startMs, own, System.currentTimeMillis())) {
                    is StartAt.Begin -> begin(at.ms)
                    is StartAt.Ask -> _ui.value = _ui.value.copy(loading = false, askResumeAt = at.savedMs)
                }
            }.onFailure {
                // (what failed under it, as under a playback error: for reporting)
                _ui.value = _ui.value.copy(loading = false, error = loadMessage(it))
            }
        }
    }

    /** Up next shows: the episode's files are asked for again if they've aged, in the quality it will start in. */
    fun warmNext(id: String) = PlayWarmer.warm(id, minOf(nextAtMost, decodesAtMost))

    /** Answer to "Resume or start over?". */
    fun chooseStart(resume: Boolean) {
        val at = _ui.value.askResumeAt ?: return
        playPressedAt = System.currentTimeMillis()
        _ui.value = _ui.value.copy(askResumeAt = null)
        viewModelScope.launch { begin(if (resume) at else 0L) }
    }

    /** The file is open (its index is read): where the video can start from is known now, not before. */
    private fun opened() {
        if (openedInMs < 0 && preparedAt > 0) openedInMs = android.os.SystemClock.elapsedRealtime() - preparedAt
        val at = takenUpAt
        takenUpAt = -1L
        // (not when another place was asked for meanwhile)
        if (at <= 0 || started || _ui.value.scrubMs != null || kotlin.math.abs(player.currentPosition - at) > 1_000) return
        player.setSeekParameters(SeekParameters(START_EARLIER_US, 0L))
        player.seekTo(at)
    }

    private suspend fun begin(positionMs: Long) {
        player.setPlaybackSpeed(_ui.value.speed)
        prepare(positionMs, playWhenReady = true, takenUp = true)
        startTicker()
    }

    /**
     * Loads the current file. Every subtitle of the video is attached at once (downloaded in
     * parallel, cached), so switching subtitles later is instant: no reload, no buffering.
     */
    private suspend fun prepare(positionMs: Long, playWhenReady: Boolean, takenUp: Boolean = false) {
        preparedAt = android.os.SystemClock.elapsedRealtime(); pictureInMs = -1L; openedInMs = -1L
        takenUpAt = -1L
        val gen = ++prepareGen
        IndexReader.stop()                    // the player reads the file itself now, on from what's there
        val forId = currentId
        val s = _ui.value
        val stream = s.streams.getOrNull(s.streamIndex) ?: return
        val local = playerTracks.download(s.subtitles, s.subtitleIndex)
        if (gen != prepareGen || forId != currentId) return   // a newer choice (or another title) took over meanwhile
        val configs = playerTracks.attach(s.subtitles, s.subtitleIndex, local)
        tvCopy.playing(cleanUrl(stream.videoUrl.orEmpty()), MediaCache.key(forId, stream))
        val builder = MediaItem.Builder().setUri(tvCopy.url).setMediaId(forId).setCustomCacheKey(tvCopy.key)
        if (configs.isNotEmpty()) builder.setSubtitleConfigurations(configs)
        player.trackSelectionParameters = playerTracks.startWith(player.trackSelectionParameters.buildUpon(), s.subtitleIndex).build()
        playerTracks.clearText()
        started = false
        decoder.newFile()
        if (takenUp) takenUpAt = positionMs
        player.setMediaItem(builder.build(), positionMs)
        player.prepare()
        player.playWhenReady = playWhenReady && !offScreen
        _ui.value = _ui.value.copy(loading = false, wantPlay = playWhenReady && !offScreen)
    }

    /**
     * The file a title starts in ([startStream]): within what the connection carries now ([atMost]), and what this TV has
     * shown it can decode (then not the taller file either when it's on the TV already).
     */
    private fun startIndex(id: String, streams: List<TranscodedFile>, picked: Int?, atMost: Int): Int =
        startStream(streams, picked, maxStartHeight, minOf(atMost, decodesAtMost)) {
            streams[it].height <= decodesAtMost && MediaCache.whole(MediaCache.key(id, streams[it]))
        }

    /**
     * The background download: this file from where it's loaded to, and the next episodes (#121), in [fillPlan]'s order;
     * whole ones only when they play by themselves.
     */
    private fun fillAhead() {
        val dur = player.duration.takeIf { it > 0 } ?: return
        if (tvCopy.key.isEmpty() || player.currentMediaItem?.mediaId != currentId) return
        tvCopy.fill(player.currentPosition.toDouble() / dur, dur, episodesAfter(episodes, currentId), settings.autoplayNext && !_ui.value.sleepAtEnd)
    }

    /**
     * The file episode [id] will play when its turn comes, picked as [load] picks it (the quality picked for this
     * show, else the highest the screen shows, within what the connection keeps up now), to get it ready on the TV (#121). [fresh]: asked from Cinemana again.
     */
    private suspend fun fileToKeep(id: String, fresh: Boolean): FileToKeep? = attempt {
        val streams = (if (fresh) null else repo.catalog.freshStreams(id)) ?: repo.catalog.streams(id)
        val prefs = seriesRoot?.let { app.stores.showPrefs(it.id) }
        val stream = streams.getOrNull(startIndex(id, streams, prefs?.qualityHeight, nextAtMost)) ?: return null
        val url = cleanUrl(stream.videoUrl.orEmpty())
        if (MediaCache.canKeep(url)) FileToKeep(url, MediaCache.key(id, stream)) else null
    }.getOrNull()

    /** A jump: the background download stops at once, and goes on at the new place when it has settled there. */
    private fun jumping(loaded: Boolean) {
        tvCopy.jumping(loaded)
        settleJob?.cancel()
        settleJob = viewModelScope.launch { delay(JUMP_SETTLED_MS); if (started && _ui.value.scrubMs == null) fillAhead() }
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

    /** Play after a pause: a few seconds back when you were really away ([stepBackAfterPause]). */
    private fun stepBackAfterBreak() {
        val away = awayDuringPause
        awayDuringPause = false
        if (pausedSince <= 0L) return
        val back = stepBackAfterPause(System.currentTimeMillis() - pausedSince, away)
        if (back <= 0L) return
        val to = (player.currentPosition - back).coerceAtLeast(0L)
        player.setSeekParameters(SeekParameters.EXACT)
        player.seekTo(to)
        _ui.value = _ui.value.copy(positionMs = to)
    }

    fun pause() { if (player.playWhenReady) togglePlay() }

    /** The player is no longer on screen (lifecycle stop): it pauses, and Play later steps back a little. */
    fun onStopped() {
        offScreen = true
        awayDuringPause = true
        player.pause()
    }

    /** The player is on screen (again). */
    fun onStarted() { offScreen = false }

    /**
     * ◀/▶ while seeking: the target moves immediately on screen, and the player seeks once the
     * presses stop. Works the same while paused (it loads and shows the new spot).
     */
    fun seekBy(deltaMs: Long) {
        interaction()
        connection.sought(System.currentTimeMillis())
        val dur = player.duration.takeIf { it > 0 } ?: Long.MAX_VALUE
        val base = _ui.value.scrubMs ?: player.currentPosition
        val target = (base + deltaMs).coerceIn(0, dur)
        // the background download stops at the first press, and goes on where the last one ends ([jumping])
        settleJob?.cancel()
        tvCopy.stop()
        _ui.value = _ui.value.copy(scrubMs = target, positionMs = target)
        scrubJob?.cancel()
        scrubJob = viewModelScope.launch {
            delay(jumpAfterMs(here = true))
            // (only the last place asked for is ever opened)
            val loaded = target in player.currentPosition..player.bufferedPosition
            val here = loaded || tvCopy.hasAt(target, dur)
            if (!here) delay(jumpAfterMs(here = false) - jumpAfterMs(here = true))
            // Skipping lands on the nearest spot the video can start from at once (at most 4 seconds further
            // in the direction pressed), instead of decoding its way to the exact second: much quicker.
            val back = target < player.currentPosition
            // the place isn't loaded: the file is read again there anyway, so a recovered connection goes up again now
            val better = if (here) null else quality.atJump(target, _ui.value.streams, _ui.value.streamIndex, bitrates(dur))
            if (better != null && player.playWhenReady && online()) {
                changeQuality(better, Stepped.RECOVERED, target)
                delay(150)
                _ui.value = _ui.value.copy(scrubMs = null)
                return@launch
            }
            quality.jumped()
            player.setSeekParameters(if (back) SeekParameters(4_000_000L, 0L) else SeekParameters(0L, 4_000_000L))
            jumping(loaded)
            player.seekTo(target)
            delay(150)
            _ui.value = _ui.value.copy(scrubMs = null)
        }
    }

    fun seekTo(ms: Long) {
        connection.sought(System.currentTimeMillis())
        quality.jumped()
        scrubJob?.cancel()
        _ui.value = _ui.value.copy(scrubMs = null)
        player.setSeekParameters(SeekParameters.EXACT)        // skipping an intro or a scene: to the exact second
        jumping(loaded = ms in player.currentPosition..player.bufferedPosition)
        player.seekTo(ms.coerceAtLeast(0)); tick()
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

    fun switchStream(index: Int, userChoice: Boolean = true, atMs: Long = player.currentPosition) {
        connection.sought(System.currentTimeMillis())
        connection.newQuality(System.currentTimeMillis())
        val heights = _ui.value.streams.map { it.height }
        quality.changed(heights.getOrElse(_ui.value.streamIndex) { 0 }, heights.getOrElse(index) { 0 }, android.os.SystemClock.elapsedRealtime())
        if (userChoice) quality.picked()
        _ui.value = _ui.value.copy(streamIndex = index, error = null)
        if (userChoice) {
            val h = _ui.value.streams.getOrNull(index)?.height ?: 0
            seriesRoot?.id?.let { root -> app.appScope.launch { app.stores.saveShowPrefs(root) { it.copy(qualityHeight = h) } } }
        }
        viewModelScope.launch { prepare(atMs, true) }
    }

    fun selectSubtitle(index: Int) {
        val s = _ui.value
        seriesRoot?.id?.let { root ->
            val label = s.subtitles.getOrNull(index)?.label ?: "off"
            app.appScope.launch { app.stores.saveShowPrefs(root) { it.copy(subtitle = label) } }
        }
        if (index == s.subtitleIndex) return
        // another subtitle has its own timing: back to the file's
        playerTracks.stopMoving()
        _ui.value = s.copy(subtitleIndex = index, subDelayMs = 0L)
        // Already attached to the video: switch instantly. Otherwise (its file failed earlier) reload.
        if (!playerTracks.show(index)) {
            val pos = player.currentPosition
            viewModelScope.launch { prepare(pos, player.playWhenReady) }
        }
    }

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
        playerTracks.move(s.subtitles.getOrNull(s.subtitleIndex), delayMs = { _ui.value.subDelayMs }) {
            _ui.value = _ui.value.copy(subDelayMs = 0L)
            com.cinematv.app.ui.components.Toaster.show(t("This subtitle's timing can't be changed"))
        }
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
        _ui.value = _ui.value.copy(sleepAt = 0L, sleepAtEnd = false, sleepMinutes = 0, asleep = true)
        record.save(force = true)
    }

    /** What the details panel shows now (asked once a second while it's on). */
    fun stats(): PlaybackStats {
        val f = player.videoFormat
        val dur = player.duration.takeIf { it > 0 } ?: _ui.value.durationMs
        // the video's own bitrate; when it doesn't say, the file's average: its size over its length
        val bps = f?.averageBitrate?.takeIf { it > 0 }?.toLong() ?: f?.bitrate?.takeIf { it > 0 }?.toLong()
            ?: tvCopy.knownLength()?.takeIf { dur > 0 }?.let { it * 8_000 / dur } ?: 0L
        val counters = player.videoDecoderCounters?.also { it.ensureUpdated() }
        val pos = player.currentPosition
        // the timeline's own answer (the copy is asked at most every 2 seconds): the panel adds no lookups of its own
        val kept = if (tvCopy.key.isEmpty() || dur <= 0) -1L else (tvCopy.keptUntil(pos, player.bufferedPosition, dur) - pos).coerceAtLeast(0L)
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
            speed = android.os.SystemClock.elapsedRealtime().let { now ->
                loadSpeedText(speedMeter.read(now, com.cinematv.app.data.repo.VideoTraffic.bytes()), backgroundMeter.read(now, MediaCache.downloads.bytes), t("in the background:"))
            },
            pictureIn = pictureInText(pictureInMs, openedInMs, sincePlayMs, t("file open:"), t("from Play:")),
            stops = stopsText(connection.stops, connection.waited(System.currentTimeMillis())),
            quality = _ui.value.let { s ->
                val now = s.streams.getOrNull(s.streamIndex)?.label.orEmpty()
                if (now.isEmpty()) "—" else now + " (" + (if (quality.byHand) t("picked by you") else t("preferred:") + " " + usualLabel) + ")"
            },
            decoder = if (decoderName.isEmpty()) "—" else decoderName + " (" + (if (hardware(decoderName)) t("the TV's chip") else t("software")) + ")" +
                if (decoder.behind) " · " + t("can't keep up") else "",
            changed = changedText,
        )
    }

    /** The TV has a connection to the internet (Android says so); true when it can't tell. */
    private fun online(): Boolean = runCatching {
        val cm = app.getSystemService(android.net.ConnectivityManager::class.java)
        cm.getNetworkCapabilities(cm.activeNetwork)?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
    }.getOrDefault(true)

    /** The files' sizes, asked once the title is under way: with its length, how much each quality needs. */
    private fun measureFiles(id: String, streams: List<TranscodedFile>, startIndex: Int) {
        fileBytes = LongArray(streams.size)
        sizesJob?.cancel()
        val top = streams.getOrNull(startIndex)?.height ?: return
        if (streams.count { it.height in 1..top } < 2) return           // nothing to change to
        val bytes = fileBytes
        sizesJob = viewModelScope.launch {
            delay(3_000)                                                // the picture comes first
            for (i in streams.indices.filter { streams[it].height in 1..top }.sortedByDescending { streams[it].height }) {
                val url = cleanUrl(streams[i].videoUrl.orEmpty())
                if (!MediaCache.canKeep(url)) continue
                bytes[i] = withContext(Dispatchers.IO) { MediaCache.knownLength(MediaCache.key(id, streams[i])) ?: MediaCache.remoteLength(url) } ?: 0L
            }
        }
    }

    private fun bitrates(durMs: Long): List<Long> = fileBytes.map { bitrateOf(it, durMs) }

    /** The connection as it is now, and what [QualityControl] says to do about it. */
    private fun watchQuality(posMs: Long, durMs: Long) {
        val s = _ui.value
        if (s.scrubMs != null || s.streams.isEmpty()) return
        val now = System.currentTimeMillis()
        val to = quality.step(
            Reading(
                now = android.os.SystemClock.elapsedRealtime(), positionMs = posMs, durationMs = durMs,
                bufferedToMs = player.bufferedPosition, keptToMs = tvCopy.keptUntil(posMs, player.bufferedPosition, durMs), speed = s.speed,
                loading = player.isLoading, fromNetwork = playerReads.active, wantsToPlay = player.playWhenReady,
                playerBytes = playerReads.bytes + MediaCache.indexReads.bytes, downloadBytes = MediaCache.downloads.bytes,
                stoppedMs = connection.stoppedFor(s.buffering, now), stoppedTooLong = connection.stoppedTooLong(s.buffering, now),
                threeStops = connection.threeStops(now), openMs = pictureInMs,
            ),
            s.streams, s.streamIndex, bitrates(durMs),
        )
        // the next episode is got ready in the quality it will start in: when that changes, so does what's downloaded
        val limit = quality.nextAtMost(s.streams, s.streamIndex)
        if (limit != nextAtMost) {
            nextAtMost = limit
            if (started && s.next != null) { tvCopy.stop(); fillAhead() }
        }
        if (to == null) {
            // a change is likely soon: its file's index is read meanwhile, so the picture holds for less
            quality.preparing?.let { i -> IndexReader.read(cleanUrl(s.streams[i].videoUrl.orEmpty()), MediaCache.key(currentId, s.streams[i])) }
            return
        }
        // no internet at all (not a slow one): another quality wouldn't load either; the player's own tries carry on
        if (online()) changeQuality(to, if (s.streams[to].height > (s.streams.getOrNull(s.streamIndex)?.height ?: 0)) Stepped.RECOVERED else Stepped.SLOW)
    }

    /**
     * The quality changes by itself, from the same spot (or [atMs]), said on screen. For this title only: not kept for
     * the show; the next episode starts in it only if the connection still can't carry more ([nextAtMost]).
     */
    private fun changeQuality(index: Int, why: Stepped, atMs: Long = player.currentPosition) {
        val label = _ui.value.streams[index].label
        changedText = why.words() + " " + label
        switchStream(index, userChoice = false, atMs = atMs)
        _ui.value = _ui.value.copy(steppedAt = System.currentTimeMillis(), steppedTo = label, steppedWhy = why)
    }

    /**
     * The TV's decoder can't keep up with this file ([DecoderWatch]: proven over half a minute, with enough loaded: it isn't
     * the connection): one quality down, once while the player is open, and the next episodes start there too. A quality
     * picked by hand stays (the details panel says what's happening).
     */
    private fun watchDecoder(posMs: Long) {
        val s = _ui.value
        val counts = player.videoDecoderCounters ?: return
        val undisturbed = player.isPlaying && s.scrubMs == null && s.speed <= 1f && player.bufferedPosition - posMs >= 5_000
        if (!decoder.step(android.os.SystemClock.elapsedRealtime(), counts.renderedOutputBufferCount, counts.droppedBufferCount, undisturbed)) return
        if (quality.byHand || decodesAtMost != Int.MAX_VALUE) return
        val to = easierFor(s.streams.map { it.height }, s.streamIndex) ?: return
        decodesAtMost = s.streams[to].height
        quality.cantPlayAbove(decodesAtMost)
        changeQuality(to, Stepped.TV_BEHIND)
    }

    fun setSpeed(speed: Float) {
        player.setPlaybackSpeed(speed)
        _ui.value = _ui.value.copy(speed = speed)
    }

    fun selectAudio(index: Int) {
        if (playerTracks.selectAudio(index)) _ui.value = _ui.value.copy(audioIndex = index)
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
        // A file cut short isn't "watched", and nothing plays next by itself; the Up next card still offers the next
        // episode.
        if (cutShort(player.currentPosition, player.duration)) { record.save(force = true); if (_ui.value.sleepAtEnd) sleepsHere(); return }
        record.finished()     // (once per title)
        // sleep timer "at the end of this one": nothing plays next by itself
        if (_ui.value.sleepAtEnd) { sleepsHere(); return }
        viewModelScope.launch {
            if (_ui.value.next != null && settings.autoplayNext) {
                delay(800)
                // (not once the app has been left in that moment: the next one would start behind the screensaver)
                if (_ui.value.ended && !_ui.value.stillWatching && !offScreen) playNext(auto = true)
            }
        }
    }

    /** The sleep timer's "end of this one" is here: nothing goes on by itself, and the app opens on Home next. */
    private fun sleepsHere() {
        player.pause()
        _ui.value = _ui.value.copy(sleepAtEnd = false, sleepMinutes = 0, asleep = true)
    }

    // ------------------------------------------------------------ as it plays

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
            bufferedMs = if (ours) maxOf(player.bufferedPosition, tvCopy.keptUntil(pos, player.bufferedPosition, dur)) else 0L, creditsAtMs = sc.creditsAtMs,
            // no Skip intro button for an intro that is about to go by itself
            skipRange = range?.takeIf { it != autoRange },
        )
        if (autoRange != null && !scrubbing && player.isPlaying) skipPast(autoRange, auto = true)
        // Scenes Cinemana marks as unsuitable for families: skipped whenever "Skip inappropriate scenes"
        // is on, as in the official app (also after seeking back into one). A short message says so.
        if (current && dur > 0 && settings.skipMarkedScenes && !scrubbing && player.isPlaying) {
            markedSceneAt(pos, markedScenes)?.let { r ->
                _ui.value = _ui.value.copy(sceneSkippedAt = System.currentTimeMillis())
                seekTo(pastScene(r, dur))
            }
        }
        // credits: this episode is done, the next one goes to Continue watching
        if (current && finishedAt(pos, dur, sc.creditsAtMs)) record.finished()
        // only real watching goes into the Cinemana history
        if (current && player.isPlaying) record.played(500, dur)
        if (ours) {
            val playing = _ui.value.streamIndex
            watchQuality(pos, dur)
            if (_ui.value.streamIndex == playing) watchDecoder(pos)      // (one change at a time)
        }
        if (current && !scrubbing && tvCopy.endedEarly()) fillAhead()
        if (player.isPlaying) {
            connection.playing(System.currentTimeMillis())
            if (current && record.saveDue(pos)) record.save()
            // "Are you still watching?": 3 episodes in a row, or 2½ hours, without a button press.
            val idle = System.currentTimeMillis() - lastInteraction
            if (!_ui.value.stillWatching && asksStillWatching(autoPlayedInRow, idle)) {
                player.pause()
                _ui.value = _ui.value.copy(stillWatching = true)
            }
        }
        // Paused for 30 minutes (or the question unanswered for 5): close so the TV can sleep.
        if (!player.playWhenReady && pausedSince > 0) {
            if (System.currentTimeMillis() - pausedSince > closesAfterPauseMs(_ui.value.stillWatching) && !_ui.value.exit) {
                record.save(force = true)
                _ui.value = _ui.value.copy(exit = true)
            }
        }
    }

    override fun onCleared() {
        record.save(force = true)
        ticker?.cancel()
        tvCopy.stop()
        IndexReader.stop()
        player.setPriorityTaskManager(null)
        player.release()
    }
}

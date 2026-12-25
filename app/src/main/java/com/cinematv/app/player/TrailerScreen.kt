@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.cinematv.app.player

import com.cinematv.app.ui.components.tryFocus
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.view.KeyEvent as AndroidKeyEvent
import android.view.TextureView
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.AudioAttributes
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import coil.compose.AsyncImage
import com.cinematv.app.CinemaApp
import com.cinematv.app.ui.Strings
import com.cinematv.app.ui.components.AppDialog
import com.cinematv.app.ui.components.DialogAction
import com.cinematv.app.ui.components.PosterWarmer
import com.cinematv.app.ui.components.Toaster
import com.cinematv.app.ui.t
import com.cinematv.app.ui.theme.Ui
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject
import com.cinematv.app.ui.theme.C as Palette

/** Where the small trailer starts from the top, and the room the controls take under it. */
private val FRAME_TOP = 28.dp
private val CONTROLS_ROOM = 198.dp
/** How long the controls stay after the last key while the trailer plays. */
private const val CONTROLS_MS = 4_000L

/** Arrows and OK. */
private val TRAILER_KEYS = setOf(
    AndroidKeyEvent.KEYCODE_DPAD_UP, AndroidKeyEvent.KEYCODE_DPAD_DOWN, AndroidKeyEvent.KEYCODE_DPAD_LEFT,
    AndroidKeyEvent.KEYCODE_DPAD_RIGHT, AndroidKeyEvent.KEYCODE_DPAD_CENTER, AndroidKeyEvent.KEYCODE_ENTER,
    AndroidKeyEvent.KEYCODE_NUMPAD_ENTER,
)

/**
 * A title's trailer, played inside the app with the player's own controls: Cinemana's own copy with
 * the app's player, else the YouTube video in YouTube's player (embedded).
 *
 * YouTube doesn't let anything be drawn over its player, so the controls never cover the trailer:
 * while they show, the trailer goes on playing in a smaller frame above them, and grows back to the
 * whole screen a few seconds after the last key. They show while it loads (it takes the whole screen
 * a moment after it starts), after any key (OK also pauses, as in the player; ◀ ▶ land on the
 * timeline), and stay while it's paused; a paused YouTube trailer shows the title's picture in its
 * frame (YouTube's own paused screen, with links that can't be reached with the remote, never
 * shows). Back hides them, or closes the page; it closes by itself when the trailer ends.
 *
 * A YouTube video that can't be played here (some may only be watched on YouTube itself) gives way to
 * the next one; when none can, the YouTube app opens instead.
 */
@Composable
fun TrailerScreen(file: String?, youtube: List<String>, title: String, picture: String?, exit: () -> Unit) {
    // pictures being got ready for the pages wait while the trailer plays (all the bandwidth for it)
    DisposableEffect(Unit) {
        PosterWarmer.playerOpened()
        onDispose { PosterWarmer.playerClosed() }
    }
    val context = LocalContext.current
    val leave by rememberUpdatedState(exit)
    // Cinemana's own copy first; YouTube when there's none, or it can't be played
    var fromFile by rememberSaveable { mutableStateOf(file != null) }
    var failed by remember { mutableStateOf(file == null && youtube.isEmpty()) }
    var attempt by remember { mutableIntStateOf(0) }
    val state = remember(fromFile, attempt) { TrailerState() }
    val ownFile = if (fromFile) file else null
    val own = ownFile != null

    var controls by remember { mutableStateOf(true) }
    var keyAt by remember { mutableLongStateOf(0L) }
    var swallowUp by remember { mutableStateOf<Int?>(null) }     // the key whose release must be ignored
    var aim by remember { mutableStateOf("play") }                // where the highlight goes as they open
    var opened by remember { mutableIntStateOf(0) }
    var focused by remember { mutableStateOf<String?>(null) }     // the control that has the highlight
    var anyFocus by remember { mutableStateOf(false) }
    var rootSelf by remember { mutableStateOf(false) }            // the page itself (no control) has it
    val rootFocus = remember { FocusRequester() }
    val playFocus = remember { FocusRequester() }
    val seekFocus = remember { FocusRequester() }

    fun show(on: String = "play") {
        if (!controls || focused == null) { aim = on; opened++ }
        controls = true
        keyAt = System.currentTimeMillis()
    }
    fun toggle() { if (state.started) state.play(!state.wantPlay) }
    fun Modifier.track(name: String) = onFocusChanged {
        if (it.isFocused) focused = name else if (focused == name) focused = null
    }

    // the controls go a few seconds after the last key while it plays (never while paused or loading)
    LaunchedEffect(controls, keyAt, state.playing, failed) {
        if (controls && state.playing && !failed) { delay(CONTROLS_MS); controls = false }
    }
    // as it starts (no key pressed while it loaded): the trailer soon takes the whole screen
    LaunchedEffect(state.started) {
        if (!state.started || keyAt != 0L) return@LaunchedEffect
        delay(1_200)
        if (keyAt == 0L && state.playing && !failed) controls = false
    }
    // paused, by the remote or by itself: the controls show
    LaunchedEffect(state.started, state.wantPlay) {
        if (state.started && !state.wantPlay) show()
    }
    // the highlight: on Play (or the timeline) as the controls open, on the page itself while they're away
    LaunchedEffect(controls, opened, failed) {
        if (failed) return@LaunchedEffect
        if (!controls) {
            repeat(10) { delay(if (it == 0) 16 else 60); if (rootFocus.tryFocus()) return@LaunchedEffect }
            return@LaunchedEffect
        }
        val target = if (aim == "seek") seekFocus else playFocus
        repeat(20) { i ->
            delay(if (i == 0) 40 else 60)
            if (focused != null) return@LaunchedEffect
            runCatching { target.requestFocus() }
        }
    }
    // safety net: the highlight is never lost
    LaunchedEffect(anyFocus, controls, failed) {
        if (anyFocus || failed) return@LaunchedEffect
        delay(250)
        if (!anyFocus) runCatching { if (controls) playFocus.requestFocus() else rootFocus.requestFocus() }
    }
    // the TV stays awake while it plays
    val view = LocalView.current
    DisposableEffect(state.playing) {
        view.keepScreenOn = state.playing
        onDispose { view.keepScreenOn = false }
    }
    // the app going to the background pauses it
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, state) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_STOP && state.started) state.play(false) }
        lifecycle.addObserver(obs)
        onDispose { lifecycle.removeObserver(obs) }
    }
    // Back: the controls go (while it plays), else the page closes
    BackHandler(enabled = !failed) { if (controls && state.playing) controls = false else leave() }

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(Palette.Bg)
            .onPreviewKeyEvent { e ->
                // one press = one action: the release of a key that was already used is ignored
                if (e.type == KeyEventType.KeyUp && e.nativeKeyEvent.keyCode == swallowUp) {
                    swallowUp = null; return@onPreviewKeyEvent true
                }
                if (e.type == KeyEventType.KeyDown) keyAt = System.currentTimeMillis()
                false
            }
            .onFocusChanged { anyFocus = it.hasFocus; rootSelf = it.isFocused }
            .focusRequester(rootFocus)
            .focusable()
            .onKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown || failed) return@onKeyEvent false
                val code = e.nativeKeyEvent.keyCode
                when (code) {
                    AndroidKeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, AndroidKeyEvent.KEYCODE_MEDIA_PLAY, AndroidKeyEvent.KEYCODE_MEDIA_PAUSE -> {
                        val on = when (code) {
                            AndroidKeyEvent.KEYCODE_MEDIA_PLAY -> true
                            AndroidKeyEvent.KEYCODE_MEDIA_PAUSE -> false
                            else -> !state.wantPlay
                        }
                        if (state.started && on != state.wantPlay) state.play(on)
                        show(); true
                    }
                    AndroidKeyEvent.KEYCODE_MEDIA_FAST_FORWARD, AndroidKeyEvent.KEYCODE_MEDIA_REWIND -> {
                        state.seekBy(if (code == AndroidKeyEvent.KEYCODE_MEDIA_FAST_FORWARD) 10_000L else -10_000L)
                        show("seek"); true
                    }
                    in TRAILER_KEYS -> when {
                        // away: the first press only brings the controls (◀ ▶ onto the timeline, OK also pauses)
                        !controls -> {
                            when (code) {
                                AndroidKeyEvent.KEYCODE_DPAD_LEFT, AndroidKeyEvent.KEYCODE_DPAD_RIGHT -> show("seek")
                                AndroidKeyEvent.KEYCODE_DPAD_UP, AndroidKeyEvent.KEYCODE_DPAD_DOWN -> show()
                                else -> { if (state.started && state.wantPlay) state.play(false); show() }
                            }
                            swallowUp = code; true
                        }
                        // shown, but the highlight is on the page itself: the press brings it onto them
                        rootSelf -> { show(); runCatching { playFocus.requestFocus() }; swallowUp = code; true }
                        else -> false
                    }
                    else -> false
                }
            }
    ) {
        // the trailer's frame: the whole screen, or smaller above the controls
        val small = ((maxHeight - CONTROLS_ROOM - FRAME_TOP) / maxHeight).coerceIn(0.45f, 0.72f)
        val k by animateFloatAsState(
            if (controls && !failed) 1f else 0f, animationSpec = spring(dampingRatio = 1f, stiffness = 300f), label = "trailerFrame",
        )
        val density = LocalDensity.current
        val topPx = with(density) { FRAME_TOP.toPx() }
        val cornerPx = with(density) { Ui.RadiusL.toPx() }
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val s = 1f - (1f - small) * k
                    scaleX = s; scaleY = s
                    transformOrigin = TransformOrigin(0.5f, 0f)
                    translationY = topPx * k
                    shape = if (k > 0f) RoundedCornerShape(cornerPx * k / s) else RectangleShape
                    clip = k > 0f
                }
                .background(Color.Black),
        ) {
            if (!failed) key(fromFile, attempt) {
                if (ownFile != null) {
                    FileTrailer(ownFile, state, onEnd = { leave() }, onFail = { if (youtube.isNotEmpty()) fromFile = false else failed = true })
                } else {
                    YouTubeTrailer(youtube, state, onEnd = { leave() }, onFail = {
                        // none of the videos can be played here: the YouTube app plays it (Back returns to the title)
                        if (openOnYouTube(context, youtube.first())) { Toaster.show(t("Opening YouTube…")); leave() } else failed = true
                    })
                }
            }
            // a paused YouTube trailer: the picture in its frame (the player itself isn't shown then)
            AnimatedVisibility(state.veiled && !failed, enter = fadeIn(tween(160)), exit = ExitTransition.None) {
                PausedPicture(
                    listOfNotNull(picture, state.key?.let { thumbnail(it, "maxresdefault") }, state.key?.let { thumbnail(it, "hqdefault") })
                )
            }
            // Cinemana's own copy loading while the controls are away: the player's ring (never over YouTube's)
            if (own && !failed && !controls && (!state.started || state.waiting)) {
                CircularProgressIndicator(color = Palette.Accent, strokeWidth = 3.dp, modifier = Modifier.align(Alignment.Center).size(44.dp))
            }
        }

        // the controls, in the player's style, under the trailer
        AnimatedVisibility(
            controls && !failed,
            enter = fadeIn(tween(240, delayMillis = 60)) + slideInVertically(tween(320)) { it / 4 },
            exit = fadeOut(tween(160)) + slideOutVertically(tween(220)) { it / 4 },
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            Column(Modifier.fillMaxWidth().padding(start = Ui.Edge, end = Ui.Edge, bottom = Ui.EdgeBottom)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                    )
                    Text(com.cinematv.app.ui.Labels.SEP + t("Trailer"), style = MaterialTheme.typography.titleMedium, color = Palette.TextDim, maxLines = 1)
                }
                Spacer(Modifier.height(10.dp))
                // ◀ ▶ skip along it (holding goes faster), OK plays / pauses, ▲ hides the controls
                SeekBar(
                    state.positionMs, state.durationMs, state.bufferedMs,
                    onSeek = { state.seekBy(it) }, onClick = { toggle() }, onUp = { if (state.playing) controls = false },
                    modifier = Modifier.focusRequester(seekFocus).track("seek"),
                )
                Spacer(Modifier.height(8.dp))      // as in the player
                Row(Modifier.align(Alignment.CenterHorizontally), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ControlButton(Icons.Default.Replay10, t("Back 10s"), Modifier.track("back")) { state.seekBy(-10_000L) }
                    // the icon shows what was asked for; a ring around it while it loads
                    ControlButton(
                        if (state.wantPlay) Icons.Default.Pause else Icons.Default.PlayArrow,
                        if (state.wantPlay) t("Pause") else t("Play"),
                        Modifier.focusRequester(playFocus).track("play"),
                        busy = !state.started || state.waiting || (state.veiled && state.wantPlay), big = true,
                    ) { toggle() }
                    ControlButton(Icons.Default.Forward10, t("Forward 10s"), Modifier.track("fwd")) { state.seekBy(10_000L) }
                }
            }
        }

        if (failed) AppDialog(
            t("Couldn't play the trailer"), subtitle = title.takeIf { it.isNotBlank() },
            actions = buildList {
                if (file != null || youtube.isNotEmpty()) add(DialogAction(t("Retry"), Icons.Default.Refresh) {
                    fromFile = file != null; failed = false; controls = true; attempt++
                })
                add(DialogAction(t("Back"), Icons.AutoMirrored.Filled.ArrowBack) { leave() })
            },
        )
    }
}

/** What the remote asks of whichever player shows the trailer. */
private interface TrailerControls {
    fun play(on: Boolean)
    fun seekTo(ms: Long)
}

/** The trailer's playback, as the screen shows it. */
@Stable
private class TrailerState {
    /** What was asked for last (the screen follows it at once): playing, or paused. */
    var wantPlay by mutableStateOf(true)
    /** The picture is moving. */
    var playing by mutableStateOf(false)
    /** The trailer itself has started (its first picture showed). */
    var started by mutableStateOf(false)
    /** Loading (a ring shows). */
    var waiting by mutableStateOf(true)
    /** A paused YouTube trailer: its frame shows the picture instead of YouTube's player. */
    var veiled by mutableStateOf(false)
    /** The YouTube video being played. */
    var key by mutableStateOf<String?>(null)
    var positionMs by mutableLongStateOf(0L)
    var durationMs by mutableLongStateOf(0L)
    var bufferedMs by mutableLongStateOf(0L)
    var controls: TrailerControls? = null
    /** When play / pause was last asked for, and the last skip (the player catches up a moment later). */
    var askedAt = 0L
    var seekedAt = 0L

    fun play(on: Boolean) {
        wantPlay = on
        askedAt = System.currentTimeMillis()
        controls?.play(on)
    }

    fun seekBy(ms: Long) {
        if (!started) return
        val end = if (durationMs > 0) (durationMs - 500).coerceAtLeast(0L) else Long.MAX_VALUE
        val to = (positionMs + ms).coerceIn(0L, end)
        positionMs = to                                  // the timeline moves at once
        seekedAt = System.currentTimeMillis()
        controls?.seekTo(to)
    }
}

/** Cinemana's own copy of the trailer, with the app's player (its picture can be made smaller). */
@Composable
private fun FileTrailer(url: String, state: TrailerState, onEnd: () -> Unit, onFail: () -> Unit) {
    val context = LocalContext.current
    val ended by rememberUpdatedState(onEnd)
    val failed by rememberUpdatedState(onFail)
    var aspect by remember { mutableFloatStateOf(16f / 9f) }
    val player = remember {
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(
                DefaultMediaSourceFactory(DefaultDataSource.Factory(context, OkHttpDataSource.Factory(CinemaApp.instance.network.videoHttp)))
            )
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(androidx.media3.common.C.USAGE_MEDIA).setContentType(androidx.media3.common.C.AUDIO_CONTENT_TYPE_MOVIE).build(),
                true,
            )
            .build()
    }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) { state.playing = isPlaying }
            override fun onPlaybackStateChanged(playbackState: Int) {
                state.waiting = playbackState == Player.STATE_BUFFERING || playbackState == Player.STATE_IDLE
                if (playbackState == Player.STATE_ENDED) ended()
            }
            override fun onRenderedFirstFrame() { state.started = true }
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0)
                    aspect = videoSize.width * videoSize.pixelWidthHeightRatio / videoSize.height
            }
            override fun onPlayerError(error: PlaybackException) { failed() }
        }
        player.addListener(listener)
        state.controls = object : TrailerControls {
            override fun play(on: Boolean) { player.playWhenReady = on }
            override fun seekTo(ms: Long) { player.seekTo(ms) }
        }
        player.setMediaItem(MediaItem.fromUri(url))
        player.prepare()
        player.playWhenReady = true
        onDispose {
            state.controls = null
            player.removeListener(listener)
            player.release()
        }
    }
    LaunchedEffect(player) {
        // nothing came in time: the next way to play it
        launch { delay(25_000); if (!state.started) failed() }
        while (true) {
            val now = System.currentTimeMillis()
            if (now - state.seekedAt > 1_000) state.positionMs = player.currentPosition.coerceAtLeast(0L)
            state.durationMs = player.duration.coerceAtLeast(0L)
            state.bufferedMs = player.bufferedPosition.coerceAtLeast(0L)
            if (now - state.askedAt > 1_000) state.wantPlay = player.playWhenReady
            delay(400)
        }
    }
    // drawn like the rest of the page (a TextureView), so it shrinks and grows with the frame
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        AndroidView(
            factory = { ctx -> TextureView(ctx).also { player.setVideoTextureView(it) } },
            onRelease = { runCatching { player.clearVideoTextureView(it) } },
            modifier = Modifier.aspectRatio(aspect),
        )
    }
}

/** The WebView showing YouTube's player, once it's made. */
private class WebHolder { var view: WebView? = null }

/**
 * YouTube's own player, embedded the way YouTube asks of TV and phone apps: the page says which app
 * it's in (the app's id as its address, which YouTube receives with every request), so the videos
 * that may be shown elsewhere play here. YouTube's own buttons are off (the app's controls are under
 * it); while paused it isn't shown at all. The page reports how playback goes; the app asks it a few
 * times a second (nothing on the page can reach the app).
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun YouTubeTrailer(keys: List<String>, state: TrailerState, onEnd: () -> Unit, onFail: () -> Unit) {
    val ended by rememberUpdatedState(onEnd)
    val failed by rememberUpdatedState(onFail)
    val holder = remember { WebHolder() }
    DisposableEffect(holder) {
        state.key = keys.first()
        state.controls = object : TrailerControls {
            override fun play(on: Boolean) {
                // paused: the player steps aside at once (its paused screen never shows); back once it plays again
                if (!on) state.veiled = true
                holder.view?.evaluateJavascript("tvPlay($on)", null)
            }
            override fun seekTo(ms: Long) { holder.view?.evaluateJavascript("tvSeekTo(${ms / 1000.0})", null) }
        }
        onDispose { state.controls = null }
    }
    LaunchedEffect(holder) {
        var index = 0
        var loadedAt = System.currentTimeMillis()
        var errorsSeen = 0
        var nudgedAt = 0L
        var playingSince = 0L
        var done = false
        // this video can't be played here (or nothing came in time): the next one, else give up
        fun next() {
            index++
            if (index < keys.size) {
                loadedAt = System.currentTimeMillis()
                state.started = false; state.waiting = true; state.positionMs = 0L; state.durationMs = 0L
                state.key = keys[index]
                holder.view?.evaluateJavascript("tvLoad('${keys[index]}')", null)
            } else {
                done = true
                failed()
            }
        }
        while (!done) {
            // quicker while it comes back from a pause (the picture gives way as soon as it plays)
            delay(if (state.veiled && state.wantPlay) 100 else 300)
            val web = holder.view ?: continue
            web.evaluateJavascript("tvState()") { json ->
                val j = runCatching { JSONObject(json) }.getOrNull()
                if (done || j == null) return@evaluateJavascript
                val now = System.currentTimeMillis()
                // YouTube's player itself couldn't be loaded
                if (j.optInt("x") == 1) { done = true; failed(); return@evaluateJavascript }
                val errors = j.optInt("n")
                if (errors > errorsSeen) { errorsSeen = errors; next(); return@evaluateJavascript }
                val s = j.optInt("s", -2)       // -1 not started, 0 ended, 1 playing, 2 paused, 3 loading, 5 ready
                if (s == 1) state.started = true
                if (s == 0 && state.started) { done = true; ended(); return@evaluateJavascript }
                state.playing = s == 1
                // once it plays, YouTube shows its own sign while it loads more (never two at once)
                state.waiting = false
                playingSince = if (s != 1) 0L else if (playingSince == 0L) now else playingSince
                if (state.started) {
                    if (now - state.seekedAt > 1_200) state.positionMs = (j.optDouble("t", 0.0) * 1000).toLong()
                    state.durationMs = (j.optDouble("d", 0.0) * 1000).toLong()
                    state.bufferedMs = (j.optDouble("f", 0.0) * state.durationMs).toLong()
                    // paused or playing again by itself (not just asked, not loading after a skip): the screen follows
                    if ((s == 1 || s == 2) && now - state.askedAt > 1_000 && now - state.seekedAt > 1_200 && (s == 1) != state.wantPlay) {
                        state.wantPlay = s == 1
                        if (s == 2) state.veiled = true
                    }
                    // playing again after a pause: the player comes back (once its paused screen is gone)
                    if (state.veiled && state.wantPlay && playingSince > 0L && now - playingSince >= 80) state.veiled = false
                } else if (j.optInt("r") != 1) {
                    // YouTube's player itself never came (no other video would do better)
                    if (now - loadedAt > 20_000) { done = true; failed() }
                } else if (now - loadedAt > 15_000) {
                    next()                      // this video never started
                } else if ((s == 5 || s == -1) && now - nudgedAt > 2_500) {
                    // ready, but the TV didn't start it by itself
                    nudgedAt = now
                    web.evaluateJavascript("tvPlay(true)", null)
                }
            }
        }
    }
    AndroidView(
        factory = { ctx ->
            runCatching {
                WebView(ctx).apply {
                    layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    setBackgroundColor(android.graphics.Color.BLACK)
                    // the remote talks to the app, never to the page
                    isFocusable = false
                    isFocusableInTouchMode = false
                    descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.mediaPlaybackRequiresUserGesture = false
                    // YouTube's player keeps its own cookies, as it does on any website
                    android.webkit.CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                    webViewClient = WebViewClient()
                    webChromeClient = object : WebChromeClient() {
                        // no grey "play" sign before the video's first picture
                        override fun getDefaultVideoPoster(): Bitmap = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
                    }
                    // the address is the app's id: YouTube gets it with every request (it asks apps for that)
                    loadDataWithBaseURL("https://${ctx.packageName}/", youtubePage(keys.first()), "text/html", "utf-8", null)
                }
            }.getOrElse {
                // this TV has no working WebView: the YouTube app instead
                android.view.View(ctx).apply { post { failed() } }
            }.also { holder.view = it as? WebView }
        },
        onRelease = { v ->
            holder.view = null
            (v as? WebView)?.run { stopLoading(); loadUrl("about:blank"); destroy() }
        },
        // paused: the player isn't shown at all (the picture is, in its place)
        modifier = Modifier.fillMaxSize().graphicsLayer { alpha = if (state.veiled) 0f else 1f },
    )
}

/** A paused YouTube trailer's frame: the title's picture (else the video's own), with the pause sign. */
@Composable
private fun PausedPicture(urls: List<String>) {
    var at by remember(urls) { mutableIntStateOf(0) }
    Box(Modifier.fillMaxSize().background(Palette.Surface), contentAlignment = Alignment.Center) {
        urls.getOrNull(at)?.let { url ->
            AsyncImage(
                model = url, contentDescription = null, imageLoader = CinemaApp.instance.bigPictures,
                contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(), onError = { at++ },
            )
        }
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.3f)))
        Box(Modifier.size(130.dp).background(Color.Black.copy(alpha = 0.55f), CircleShape), contentAlignment = Alignment.Center) {
            Icon(Icons.Default.Pause, null, tint = Color.White, modifier = Modifier.size(76.dp))
        }
    }
}

private fun thumbnail(key: String, size: String) = "https://i.ytimg.com/vi/$key/$size.jpg"

/** The page with YouTube's player: it starts at once, without YouTube's buttons, related videos only from the same channel. */
private fun youtubePage(first: String): String {
    val lang = if (Strings.arabic) "ar" else "en"
    return """<!DOCTYPE html><html><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<meta name="referrer" content="strict-origin-when-cross-origin">
<style>html,body{margin:0;padding:0;width:100%;height:100%;background:#000;overflow:hidden}#p{position:absolute;left:0;top:0;width:100%;height:100%;border:0}</style>
</head><body><div id="p"></div><script>
var player=null,tv={r:0,s:-2,e:0,n:0,t:0,d:0,f:0,x:0};
function tvState(){try{if(player&&player.getCurrentTime){tv.t=+player.getCurrentTime()||0;tv.d=+player.getDuration()||0;tv.f=+player.getVideoLoadedFraction()||0;}}catch(e){}return tv;}
function tvPlay(on){try{if(on)player.playVideo();else player.pauseVideo();}catch(e){}}
function tvSeekTo(t){try{player.seekTo(t,true);}catch(e){}}
function tvLoad(k){tv.s=-1;try{player.loadVideoById(k);}catch(e){}}
function onYouTubeIframeAPIReady(){
 player=new YT.Player('p',{width:'100%',height:'100%',videoId:'$first',
  playerVars:{autoplay:1,controls:0,disablekb:1,fs:0,iv_load_policy:3,rel:0,playsinline:1,hl:'$lang',origin:location.origin},
  events:{onReady:function(e){tv.r=1;e.target.playVideo();},
   onStateChange:function(e){tv.s=e.data;},
   onError:function(e){tv.e=e.data;tv.n++;}}});
}
</script><script src="https://www.youtube.com/iframe_api" onerror="tv.x=1"></script></body></html>"""
}

/** The YouTube app (else whatever on the TV opens YouTube links); false when nothing can. */
private fun openOnYouTube(context: Context, key: String): Boolean =
    listOf("vnd.youtube:$key", "https://www.youtube.com/watch?v=$key").any { link ->
        runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(link))
            if (context !is android.app.Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        }.isSuccess
    }

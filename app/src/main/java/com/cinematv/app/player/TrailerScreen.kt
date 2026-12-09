@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.cinematv.app.player

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.view.KeyEvent as AndroidKeyEvent
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalContext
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
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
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

/**
 * A title's trailer, played inside the app: Cinemana's own copy with the app's player, else the
 * YouTube video in YouTube's own player (embedded, full screen, nothing of the app's drawn over it).
 * The remote works as in the player: OK pauses, ◀ ▶ skip 10 seconds, Back closes; the page closes by
 * itself when the trailer ends. A YouTube video that can't be played here (some may only be watched on
 * YouTube itself) gives way to the next one; when none can, the YouTube app opens instead.
 */
@Composable
fun TrailerScreen(file: String?, youtube: List<String>, title: String, exit: () -> Unit) {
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

    var controls by remember { mutableStateOf(true) }
    var poked by remember { mutableLongStateOf(0L) }
    var flash by remember { mutableStateOf<Pair<Boolean, Long>?>(null) }      // (playing?, time) for the centre icon
    var seekFlash by remember { mutableStateOf<Pair<Int, Long>?>(null) }      // (-1 / +1, time) after a skip
    val rootFocus = remember { FocusRequester() }
    fun poke() { controls = true; poked = System.currentTimeMillis() }

    // the title and the timeline show for a moment after a key, and stay while it's paused or loading
    LaunchedEffect(controls, poked, state.playing) {
        if (controls && state.playing) { delay(3_500); controls = false }
    }
    LaunchedEffect(failed) {
        if (failed) return@LaunchedEffect
        repeat(20) { delay(if (it == 0) 30 else 60); if (runCatching { rootFocus.requestFocus() }.isSuccess) return@LaunchedEffect }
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
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_STOP) state.play(false) }
        lifecycle.addObserver(obs)
        onDispose { lifecycle.removeObserver(obs) }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(rootFocus)
            .focusable()
            .onKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown || failed) return@onKeyEvent false
                val code = e.nativeKeyEvent.keyCode
                val repeat = e.nativeKeyEvent.repeatCount
                when (code) {
                    AndroidKeyEvent.KEYCODE_DPAD_CENTER, AndroidKeyEvent.KEYCODE_ENTER, AndroidKeyEvent.KEYCODE_NUMPAD_ENTER,
                    AndroidKeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, AndroidKeyEvent.KEYCODE_MEDIA_PLAY, AndroidKeyEvent.KEYCODE_MEDIA_PAUSE -> {
                        val on = when (code) {
                            AndroidKeyEvent.KEYCODE_MEDIA_PLAY -> true
                            AndroidKeyEvent.KEYCODE_MEDIA_PAUSE -> false
                            else -> !state.wantPlay
                        }
                        if (repeat == 0 && state.started && on != state.wantPlay) {
                            state.play(on)
                            flash = on to System.currentTimeMillis()
                        }
                        poke(); true
                    }
                    AndroidKeyEvent.KEYCODE_DPAD_LEFT, AndroidKeyEvent.KEYCODE_DPAD_RIGHT,
                    AndroidKeyEvent.KEYCODE_MEDIA_REWIND, AndroidKeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                        val back = code == AndroidKeyEvent.KEYCODE_DPAD_LEFT || code == AndroidKeyEvent.KEYCODE_MEDIA_REWIND
                        val dir = if (back) -1 else 1
                        if (state.started) {
                            state.seekBy(dir * seekStep(repeat))
                            seekFlash = dir to System.currentTimeMillis()
                        }
                        poke(); true
                    }
                    AndroidKeyEvent.KEYCODE_DPAD_UP, AndroidKeyEvent.KEYCODE_DPAD_DOWN -> { poke(); true }
                    else -> false
                }
            }
    ) {
        val ownPlayer = fromFile && file != null
        if (!failed) key(fromFile, attempt) {
            if (ownPlayer && file != null) {
                FileTrailer(file, state, onEnd = { leave() }, onFail = { if (youtube.isNotEmpty()) fromFile = false else failed = true })
            } else {
                YouTubeTrailer(youtube, state, onEnd = { leave() }, onFail = {
                    // none of the videos can be played here: the YouTube app plays it (Back returns to the title)
                    if (openOnYouTube(context, youtube.first())) { Toaster.show(t("Opening YouTube…")); leave() } else failed = true
                })
            }
        }

        // Over YouTube's player nothing of the app's is ever drawn (YouTube's rule for embedded players):
        // it shows its own loading sign, title and timeline. Cinemana's own copy gets the player's signs.
        if (ownPlayer && !failed) {
            // black until the trailer itself plays
            AnimatedVisibility(!state.started, enter = fadeIn(tween(150)), exit = fadeOut(tween(300))) {
                Box(Modifier.fillMaxSize().background(Color.Black))
            }
            // paused: the picture dims
            AnimatedVisibility(state.started && !state.wantPlay, enter = fadeIn(tween(200)), exit = fadeOut(tween(200))) {
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)))
            }
            if (!state.started || state.waiting) {
                CircularProgressIndicator(color = Palette.Accent, strokeWidth = 3.dp, modifier = Modifier.align(Alignment.Center).size(44.dp))
            }
            // every play/pause press and every skip gets visible feedback, as in the player
            flash?.let { (playing, at) -> CenterFlash(playing, at, Modifier.align(Alignment.Center)) }
            seekFlash?.let { (dir, at) ->
                SeekRipple(dir, at, Modifier.align(if (dir < 0) Alignment.CenterStart else Alignment.CenterEnd).padding(horizontal = 90.dp))
            }
            // the title and the timeline at the bottom; always there while paused
            AnimatedVisibility(
                controls || (state.started && !state.wantPlay), enter = fadeIn(tween(200)), exit = fadeOut(tween(220)),
                modifier = Modifier.align(Alignment.BottomCenter),
            ) {
                Column(
                    Modifier.fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f))))
                        .padding(start = Ui.Edge, end = Ui.Edge, top = 72.dp, bottom = Ui.EdgeBottom + 8.dp)
                ) {
                    Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(t("Trailer"), style = MaterialTheme.typography.bodyMedium, color = Palette.TextDim, maxLines = 1)
                    if (state.started && state.durationMs > 0) {
                        Spacer(Modifier.height(14.dp))
                        SeekBar(state.positionMs, state.durationMs, state.bufferedMs, focusable = false, onSeek = {}, onClick = {})
                    }
                }
            }
        }

        if (failed) AppDialog(
            t("Couldn't play the trailer"), subtitle = title.takeIf { it.isNotBlank() },
            actions = buildList {
                if (file != null || youtube.isNotEmpty()) add(DialogAction(t("Retry"), Icons.Default.Refresh) {
                    fromFile = file != null; failed = false; attempt++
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
    /** The trailer's first picture has shown. */
    var started by mutableStateOf(false)
    /** Loading (the ring shows). */
    var waiting by mutableStateOf(true)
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
        val end = if (durationMs > 0) (durationMs - 500).coerceAtLeast(0L) else Long.MAX_VALUE
        val to = (positionMs + ms).coerceIn(0L, end)
        positionMs = to                                  // the timeline moves at once
        seekedAt = System.currentTimeMillis()
        controls?.seekTo(to)
    }
}

/** Cinemana's own copy of the trailer, with the app's player. */
@Composable
private fun FileTrailer(url: String, state: TrailerState, onEnd: () -> Unit, onFail: () -> Unit) {
    val context = LocalContext.current
    val ended by rememberUpdatedState(onEnd)
    val failed by rememberUpdatedState(onFail)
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
    AndroidView(
        factory = { ctx ->
            PlayerView(ctx).apply {
                layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                useController = false
                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                isFocusable = false
                descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
                setShutterBackgroundColor(android.graphics.Color.BLACK)
                this.player = player
            }
        },
        onRelease = { it.player = null },
        modifier = Modifier.fillMaxSize(),
    )
}

/** The WebView showing YouTube's player, once it's made. */
private class WebHolder { var view: WebView? = null }

/**
 * YouTube's own player, embedded the way YouTube asks of TV and phone apps: the page says which app
 * it's in (the app's id as its address, which YouTube receives with every request), so the videos
 * that may be shown elsewhere play here. The page reports how playback goes; the app asks it a few
 * times a second (nothing on the page can reach the app).
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun YouTubeTrailer(keys: List<String>, state: TrailerState, onEnd: () -> Unit, onFail: () -> Unit) {
    val ended by rememberUpdatedState(onEnd)
    val failed by rememberUpdatedState(onFail)
    val holder = remember { WebHolder() }
    DisposableEffect(holder) {
        state.controls = object : TrailerControls {
            override fun play(on: Boolean) { holder.view?.evaluateJavascript("tvPlay($on)", null) }
            override fun seekTo(ms: Long) { holder.view?.evaluateJavascript("tvSeekTo(${ms / 1000.0})", null) }
        }
        onDispose { state.controls = null }
    }
    LaunchedEffect(holder) {
        var index = 0
        var loadedAt = System.currentTimeMillis()
        var errorsSeen = 0
        var nudgedAt = 0L
        var done = false
        // this video can't be played here (or nothing came in time): the next one, else give up
        fun next() {
            index++
            if (index < keys.size) {
                loadedAt = System.currentTimeMillis()
                state.started = false; state.waiting = true; state.positionMs = 0L; state.durationMs = 0L
                holder.view?.evaluateJavascript("tvLoad('${keys[index]}')", null)
            } else {
                done = true
                failed()
            }
        }
        while (!done) {
            delay(300)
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
                if (state.started) {
                    if (now - state.seekedAt > 1_200) state.positionMs = (j.optDouble("t", 0.0) * 1000).toLong()
                    state.durationMs = (j.optDouble("d", 0.0) * 1000).toLong()
                    state.bufferedMs = (j.optDouble("f", 0.0) * state.durationMs).toLong()
                    if (now - state.askedAt > 1_000) state.wantPlay = s == 1 || s == 3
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
        modifier = Modifier.fillMaxSize(),
    )
}

/** The page with YouTube's player: it starts at once, with YouTube's own timeline and no related videos from others. */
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
  playerVars:{autoplay:1,controls:1,disablekb:1,fs:0,iv_load_policy:3,rel:0,playsinline:1,hl:'$lang',origin:location.origin},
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

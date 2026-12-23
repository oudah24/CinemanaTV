@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@file:kotlin.OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class, androidx.compose.animation.ExperimentalAnimationApi::class)

package com.cinematv.app.player

import com.cinematv.app.ui.t
import android.view.KeyEvent as AndroidKeyEvent
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.cinematv.app.CinemaApp
import com.cinematv.app.data.repo.AppSettings
import com.cinematv.app.ui.components.*
import com.cinematv.app.ui.theme.Motion
import com.cinematv.app.ui.theme.Ui
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.ui.unit.IntOffset
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import com.cinematv.app.ui.theme.C as Palette
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import com.cinematv.app.ui.theme.Plex
import androidx.compose.ui.draw.drawBehind
import androidx.compose.material.icons.outlined.ClosedCaption
import androidx.compose.material.icons.outlined.ClosedCaptionDisabled
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.ui.layout.layout

internal enum class Menu { SUBTITLES, SUB_STYLE, QUALITY, MORE, SPEED, AUDIO, SLEEP, EPISODES }

/** The panels opened from the buttons at the bottom's start sit at the screen's start; Episodes at its end. */
private fun panelAtStart(m: Menu) = m != Menu.EPISODES

private val SPEEDS = listOf(0.75f, 1f, 1.25f, 1.5f)
/** The sleep timer's choices (minutes). */
private val SLEEP_MINUTES = listOf(15, 30, 45, 60, 90)

/** A sleep timer that is on: how long is left ("28 min left"), or "End of this episode"; null when off. */
private fun sleepLabel(ui: PlayerUi): String? = when {
    ui.sleepAtEnd -> t(if (ui.episodes.size > 1) "End of this episode" else "End of this title")
    ui.sleepAt > 0 -> "\u2066${((ui.sleepAt - System.currentTimeMillis()) / 60_000 + 1).coerceAtLeast(1)}\u2069 " + t("min left")
    else -> null
}
private fun speedLabel(s: Float) = if (s == 1f) t("Normal") else speedText(s)

@Composable
fun PlayerScreen(videoId: String, startMs: Long, exit: () -> Unit) {
    val vm: PlayerViewModel = viewModel(key = "player_$videoId") { PlayerViewModel(videoId, startMs) }
    // pictures being got ready for the pages wait while the video plays (all the bandwidth for the video)
    DisposableEffect(Unit) {
        com.cinematv.app.ui.components.PosterWarmer.playerOpened()
        onDispose { com.cinematv.app.ui.components.PosterWarmer.playerClosed() }
    }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val cues by vm.cues.collectAsStateWithLifecycle()
    val settings by CinemaApp.instance.stores.settings.collectAsStateWithLifecycle(AppSettings())
    // The TV's refresh rate matched to the video while the player is open (#257; Settings → Playback).
    val videoView = remember { arrayOfNulls<PlayerView>(1) }
    MatchFrameRate(vm.player, settings.matchFrameRate) { videoView[0]?.videoSurfaceView as? android.view.SurfaceView }

    var controls by remember { mutableStateOf(false) }
    var lastPoke by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var peekUntil by remember { mutableLongStateOf(0L) }
    var menu by remember { mutableStateOf<Menu?>(null) }
    var flash by remember { mutableStateOf<Pair<Boolean, Long>?>(null) }   // (playing?, time) for the centre icon
    var swallowUp by remember { mutableStateOf<Int?>(null) }              // key whose release must be ignored
    var seekFlash by remember { mutableStateOf<Pair<Int, Long>?>(null) }  // (+1 / -1, time) ripple when skipping with controls hidden
    var lastMenu by remember { mutableStateOf<Menu?>(null) }
    if (menu != null) lastMenu = menu
    val progressMap by CinemaApp.instance.stores.progress.collectAsStateWithLifecycle(emptyMap())
    var peeking by remember { mutableStateOf(false) }

    val rootFocus = remember { FocusRequester() }
    val playFocus = remember { FocusRequester() }
    // buttons that open panels: the highlight returns to them when the panel closes
    val subsFocus = remember { FocusRequester() }
    val qualityFocus = remember { FocusRequester() }
    val moreFocus = remember { FocusRequester() }
    val episodesFocus = remember { FocusRequester() }
    var focusedControl by remember { mutableStateOf<String?>(null) }
    var returnTo by remember { mutableStateOf<String?>(null) }
    var anyFocus by remember { mutableStateOf(false) }
    var rootSelf by remember { mutableStateOf(false) }      // the screen itself (not a button) has the highlight
    // Which button really has the highlight right now (cleared when it loses it, so a panel closing
    // can't be mistaken for "the highlight is back on its button").
    fun Modifier.trackFocus(key: String) = onFocusChanged {
        if (it.isFocused) focusedControl = key else if (focusedControl == key) focusedControl = null
    }
    val controlsFocus = remember { ControlsFocus(playFocus, subsFocus, qualityFocus, moreFocus, episodesFocus) { key -> Modifier.trackFocus(key) } }
    val skipFocus = remember { FocusRequester() }
    val nextFocus = remember { FocusRequester() }

    fun poke() { controls = true; lastPoke = System.currentTimeMillis() }
    fun toggle() {
        vm.togglePlay()
        flash = (vm.player.playWhenReady) to System.currentTimeMillis()
    }

    val dialog = ui.askResumeAt != null || ui.stillWatching || ui.error != null
    val remainingMs = (ui.durationMs - ui.positionMs).coerceAtLeast(0)
    // Up next: from the start of the end credits when Cinemana marks them, else in the last 25 seconds.
    val inCredits = ui.creditsAtMs > 0 && ui.positionMs >= ui.creditsAtMs
    val showNext = ui.next != null && ui.durationMs > 0 && (remainingMs <= 25_000 || ui.ended || inCredits) && !ui.loading && !dialog
    // Also with auto-skip on: it only acts as playback reaches an intro, so a resume or a seek into the
    // middle of one gets the button (where auto-skip acts, the intro is gone before the button shows).
    val showSkip = ui.skipRange != null && menu == null && !showNext && ui.error == null && !ui.loading && !dialog

    LaunchedEffect(ui.exit) { if (ui.exit) exit() }

    // the small seek bar shown for a moment after skipping with the controls hidden
    LaunchedEffect(peekUntil) {
        val left = peekUntil - System.currentTimeMillis()
        if (left > 0) { peeking = true; delay(left); peeking = false }
    }

    // auto-hide controls
    LaunchedEffect(controls, lastPoke, ui.isPlaying, menu) {
        if (controls && ui.isPlaying && menu == null) { delay(5_000); controls = false }
    }

    // ---- focus: only moved when the controls open / a panel closes, never while you are using them ----
    // After a panel, the highlight goes back to the button that opened it (Subtitles, Quality…); it
    // keeps trying while the video reloads (new subtitles / quality), so the controls always respond.
    LaunchedEffect(controls, menu, ui.loading, ui.error) {
        if (menu != null || !controls || ui.loading || dialog) return@LaunchedEffect
        val key = returnTo ?: "play"
        val target = when (key) { "subs" -> subsFocus; "quality" -> qualityFocus; "more" -> moreFocus; "episodes" -> episodesFocus; else -> playFocus }
        repeat(25) { i ->
            delay(if (i == 0) 50 else 80)
            runCatching { target.requestFocus() }
            delay(16)
            if (focusedControl == key) { returnTo = null; return@LaunchedEffect }
        }
        returnTo = null
        runCatching { playFocus.requestFocus() }.onFailure { runCatching { rootFocus.requestFocus() } }
    }
    // Safety net: if the highlight is ever lost (a panel vanished under it), give it back.
    LaunchedEffect(anyFocus) {
        if (anyFocus) return@LaunchedEffect
        delay(200)
        if (!anyFocus) runCatching { if (controls && menu == null && !dialog) playFocus.requestFocus() else rootFocus.requestFocus() }
    }
    // The highlight sits on the screen itself while the controls show (it would ignore the arrows):
    // put it on the buttons.
    LaunchedEffect(rootSelf, controls, menu, ui.loading) {
        if (!rootSelf || !controls || menu != null || dialog || ui.loading) return@LaunchedEffect
        repeat(10) {
            delay(150)
            if (!rootSelf || !controls || menu != null) return@LaunchedEffect
            runCatching { playFocus.requestFocus() }
        }
    }
    // An intro was skipped automatically: say so (◀ within a few seconds undoes it).
    LaunchedEffect(ui.introSkippedAt) {
        if (ui.introSkippedAt > 0) com.cinematv.app.ui.components.Toaster.show(t("Intro skipped · press ◀ to undo"), 5_000)
    }
    // Playback kept stopping to load: it went one quality lower by itself, for this title only (say which).
    LaunchedEffect(ui.steppedDownAt) {
        if (ui.steppedDownAt > 0) com.cinematv.app.ui.components.Toaster.show(t("Slow connection: switched to") + " " + ui.steppedDownTo, 4_000)
    }
    // A scene marked as unsuitable for families was skipped ("Skip inappropriate scenes" is on).
    LaunchedEffect(ui.sceneSkippedAt) {
        if (ui.sceneSkippedAt > 0) com.cinematv.app.ui.components.Toaster.show(t("Scene skipped"), 2_500)
    }
    // With the controls hidden, Skip intro / Next episode take focus so OK presses them.
    LaunchedEffect(controls, showSkip, showNext, menu, dialog) {
        if (controls || menu != null || dialog) return@LaunchedEffect
        delay(50)
        runCatching {
            when {
                showNext -> nextFocus.requestFocus()
                showSkip -> skipFocus.requestFocus()
                else -> rootFocus.requestFocus()
            }
        }.onFailure { runCatching { rootFocus.requestFocus() } }
    }

    // pause when the player leaves the screen (another app, the screensaver, the TV sleeping)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_STOP) vm.onStopped() }
        lifecycle.addObserver(obs)
        onDispose { lifecycle.removeObserver(obs) }
    }

    BackHandler {
        when {
            ui.error != null -> exit()
            ui.askResumeAt != null -> exit()
            ui.stillWatching -> exit()
            menu == Menu.SUB_STYLE -> menu = Menu.SUBTITLES
            menu == Menu.SPEED || menu == Menu.AUDIO || menu == Menu.SLEEP -> menu = Menu.MORE
            menu != null -> menu = null
            controls && ui.isPlaying -> controls = false
            else -> exit()
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .onPreviewKeyEvent { e ->
                // One press = one action: ignore the release of a key that was already used (the OK that
                // paused and opened the controls would otherwise "click" the Play button on release).
                if (e.type == KeyEventType.KeyUp && e.nativeKeyEvent.keyCode == swallowUp) {
                    swallowUp = null; return@onPreviewKeyEvent true
                }
                if (e.type == KeyEventType.KeyDown) vm.interaction()
                false
            }
            .onFocusChanged { anyFocus = it.hasFocus; rootSelf = it.isFocused }
            .focusRequester(rootFocus)
            .focusable()
            .onKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown || dialog) return@onKeyEvent false
                val code = e.nativeKeyEvent.keyCode
                val repeat = e.nativeKeyEvent.repeatCount
                when (code) {
                    AndroidKeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, AndroidKeyEvent.KEYCODE_MEDIA_PLAY, AndroidKeyEvent.KEYCODE_MEDIA_PAUSE -> {
                        toggle(); poke(); swallowUp = code; true
                    }
                    AndroidKeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> { vm.seekBy(30_000); peekUntil = System.currentTimeMillis() + 2500; true }
                    AndroidKeyEvent.KEYCODE_MEDIA_REWIND -> { vm.seekBy(-30_000); peekUntil = System.currentTimeMillis() + 2500; true }
                    AndroidKeyEvent.KEYCODE_MEDIA_NEXT -> { vm.playNext(); true }
                    else -> if (controls && menu == null && rootSelf && code in NAV_KEYS) {
                        // controls showing but no button highlighted: the press brings the highlight back
                        val target = when (focusedControl ?: returnTo) {
                            "subs" -> subsFocus; "quality" -> qualityFocus; "more" -> moreFocus; "episodes" -> episodesFocus; else -> playFocus
                        }
                        poke()
                        runCatching { target.requestFocus() }.onFailure { runCatching { playFocus.requestFocus() } }
                        swallowUp = code
                        true
                    } else if (!controls && menu == null) when (code) {
                        AndroidKeyEvent.KEYCODE_DPAD_CENTER, AndroidKeyEvent.KEYCODE_ENTER, AndroidKeyEvent.KEYCODE_NUMPAD_ENTER -> {
                            if (repeat == 0) { vm.pause(); flash = false to System.currentTimeMillis(); poke() }
                            swallowUp = code; true
                        }
                        AndroidKeyEvent.KEYCODE_DPAD_LEFT, AndroidKeyEvent.KEYCODE_DPAD_RIGHT -> {
                            val now = System.currentTimeMillis()
                            val dir = if (code == AndroidKeyEvent.KEYCODE_DPAD_LEFT) -1 else 1
                            if (dir < 0 && repeat == 0 && vm.undoAutoSkip()) { com.cinematv.app.ui.components.Toaster.hide(); return@onKeyEvent true }
                            // The first press only shows the timeline (a press by mistake moves nothing);
                            // pressing again while it shows, or holding, moves through it.
                            if (repeat == 0 && now >= peekUntil && ui.scrubMs == null) {
                                peekUntil = now + 3_000
                            } else {
                                vm.seekBy(dir * seekStep(repeat)); seekFlash = dir to now; peekUntil = now + 3_000
                            }
                            true
                        }
                        AndroidKeyEvent.KEYCODE_DPAD_UP, AndroidKeyEvent.KEYCODE_DPAD_DOWN -> { poke(); swallowUp = code; true }
                        else -> false
                    } else false
                }
            }
    ) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    useController = false
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    isFocusable = false
                    descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
                    setShutterBackgroundColor(android.graphics.Color.BLACK)
                    // changing quality / reloading keeps the last picture on screen instead of going black
                    setKeepContentOnPlayerReset(true)
                    player = vm.player
                    videoView[0] = this
                }
            },
            update = { view ->
                // Subtitles are drawn by SubtitleOverlay (fully stylable), not by PlayerView.
                view.subtitleView?.visibility = android.view.View.GONE
                // Keep the TV awake only while video is playing (or loading after Play): paused → normal sleep.
                view.keepScreenOn = ui.isPlaying || (ui.wantPlay && ui.buffering)
            },
            onRelease = { it.keepScreenOn = false; it.player = null },
            modifier = Modifier.fillMaxSize(),
        )

        val styling = menu == Menu.SUB_STYLE
        SubtitleOverlay(
            text = if (styling && cues.isBlank()) t("This is how subtitles will look") else if (ui.subtitleIndex >= 0) cues else "",
            s = settings,
            controls = controls && menu == null,
            // an open panel covers a side of the screen: the subtitles move into the part still in view
            startPad = if (menu?.let { panelAtStart(it) } == true) Ui.Panel + 32.dp else 80.dp,
            endPad = if (menu?.let { !panelAtStart(it) } == true) Ui.Panel + 32.dp else 80.dp,
            modifier = Modifier.align(Alignment.BottomCenter),
        )

        // One loading indicator: the ring around Play/Pause while the controls show, this matching
        // small ring in the middle only while they're hidden.
        val controlsShown = controls && ui.error == null && menu == null && !dialog
        val controlsActions = remember {
            ControlsActions(
                seekBy = { vm.seekBy(it) }, toggle = { toggle() }, hide = { controls = false },
                open = { m, back -> returnTo = back; menu = m }, next = { vm.playNext() },
            )
        }
        if (((ui.loading && ui.askResumeAt == null) || (ui.buffering && !ui.ended)) && !controlsShown) {
            CircularProgressIndicator(color = Palette.Accent, strokeWidth = 3.dp, modifier = Modifier.align(Alignment.Center).size(44.dp))
        }

        // centre flash: every play/pause press gets visible feedback (a real 60fps animation)
        flash?.let { (playing, at) -> CenterFlash(playing, at, Modifier.align(Alignment.Center)) }

        // ±10s ripple on the side you skipped to (controls hidden)
        seekFlash?.let { (dir, at) ->
            SeekRipple(dir, at, Modifier.align(rippleSide(dir)).padding(horizontal = 90.dp))
        }

        ui.error?.let { err ->
            AppDialog(
                t("Couldn't play this video"), subtitle = err,
                actions = listOf(
                    DialogAction(t("Retry"), Icons.Default.Refresh) { vm.load(ui.video?.id ?: videoId, Start.RESUME) },
                    DialogAction(t("Back"), Icons.AutoMirrored.Filled.ArrowBack, onClick = exit),
                ),
            )
        }

        // ---------- full controls (PlayerControls: drawn from the state alone, so the renders can show them) ----------
        AnimatedVisibility(controlsShown, enter = fadeIn(tween(200)), exit = fadeOut(tween(180))) {
            PlayerControls(ui, controlsFocus, controlsActions, onPoke = { lastPoke = System.currentTimeMillis() })
        }

        // ---------- seek "peek" when controls are hidden ----------
        if (!controls && (peeking || ui.scrubMs != null) && ui.durationMs > 0) {
            Column(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.8f))))
                    .padding(start = Ui.Edge, end = Ui.Edge, top = 40.dp, bottom = Ui.EdgeBottom + 8.dp)
            ) {
                SeekBar(ui.positionMs, ui.durationMs, ui.bufferedMs, focusable = false, onSeek = {}, onClick = {})
            }
        }

        // ---------- playback details (Playback → Playback details) ----------
        // It glides below the title while the controls show, so neither covers the other (moved when it's placed:
        // nothing is rebuilt while it moves).
        if (settings.playbackDetails) {
            val detailsDrop = animateDpAsState(if (controlsShown) Ui.EdgeTop + 64.dp - 28.dp else 0.dp, tween(220), label = "detailsDrop")
            PlaybackDetails(
                vm, Modifier.align(Alignment.TopStart).padding(start = Ui.Edge, top = 28.dp)
                    .offset { IntOffset(0, detailsDrop.value.roundToPx()) },
            )
        }

        // (a slide is measured on the screen, never mirrored: the end is the right, the left in Arabic)
        val endSign = if (androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl) -1 else 1

        // ---------- skip intro ----------
        // (it and Up next come in from the edge of the screen they sit at: the right, the left in Arabic)
        AnimatedVisibility(
            showSkip,
            enter = slideInHorizontally(tween(Motion.IN_MS)) { endSign * it } + fadeIn(tween(Motion.IN_MS)),
            exit = slideOutHorizontally(tween(Motion.OUT_MS)) { endSign * it } + fadeOut(tween(Motion.OUT_MS)),
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = Ui.Edge, bottom = if (controls) CONTROLS_CLEAR else 48.dp),
        ) {
            TvButton(t("Skip intro"), Icons.Default.FastForward, Modifier.focusRequester(skipFocus), primary = true) { vm.skipIntro() }
        }

        // ---------- next episode ----------
        // The next episode's picture and name with its button; while it will start by itself, the button's line fills
        // as the time to it runs out (from when the card came). Kept while it leaves (the next one may be gone by then).
        var shownNext by remember { mutableStateOf<com.cinematv.app.data.model.Video?>(null) }
        if (ui.next != null) shownNext = ui.next
        val upNextFrom = remember(showNext) { if (showNext) remainingMs.coerceAtLeast(1_000) else 1_000L }
        val sharedPictures = remember(ui.episodes) {
            com.cinematv.app.data.repo.sharedPictures(CinemaApp.instance.repo.cachedInfo(ui.video?.showId.orEmpty()), ui.episodes)
        }
        AnimatedVisibility(
            showNext,
            enter = slideInHorizontally(tween(Motion.IN_MS)) { endSign * it } + fadeIn(tween(Motion.IN_MS)),
            exit = slideOutHorizontally(tween(Motion.OUT_MS)) { endSign * it } + fadeOut(tween(Motion.OUT_MS)),
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = Ui.Edge, bottom = if (controls) CONTROLS_CLEAR else 48.dp),
        ) {
            val next = shownNext ?: return@AnimatedVisibility
            val secs = (remainingMs / 1000).coerceAtLeast(0)
            val counts = settings.autoplayNext && !ui.ended && !ui.sleepAtEnd
            UpNextCard(
                episode = com.cinematv.app.ui.Labels.episode(next.seasonNo, next.episodeNo),
                name = ui.extras.names[next.id],
                picture = com.cinematv.app.data.repo.episodePicture(next, ui.extras.images[next.id], sharedPictures),
                number = next.episodeNo,
                button = if (counts) t("Next episode in") + " " + com.cinematv.app.ui.Labels.seconds(secs) else t("Play next episode"),
                counting = if (counts) (1f - remainingMs.toFloat() / upNextFrom).coerceIn(0f, 1f) else null,
                focus = nextFocus, onPlay = { vm.playNext() },
            )
        }

        // ---------- side panels (the same style as Settings; controls are hidden while one is open) ----------
        // Solid, as every side panel, over an even dim (a little lighter than on the pages, so the paused
        // picture stays clear). A panel comes from the side of the button that opened it: Subtitles, Quality
        // and More (at the bottom's start) from the start, Episodes (at its end) from the end.
        AnimatedVisibility(menu != null, enter = fadeIn(tween(Motion.IN_MS)), exit = fadeOut(tween(Motion.OUT_MS))) {
            Box(Modifier.fillMaxSize().background(Ui.PlayerDim))
        }
        @Composable
        fun panel(m: Menu?) {
            when (m) {
                Menu.SUBTITLES -> SidePanel(t("Subtitles"), onDismiss = { menu = null }) {
                    ChoiceList(
                        listOf("-1" to t("Off")) + ui.subtitles.mapIndexed { i, sub -> i.toString() to sub.label },
                        ui.subtitleIndex.toString(),
                        onPick = { v -> vm.selectSubtitle(v.toInt()); menu = null; poke() },
                        extra = listOf(t("Subtitle style") to { menu = Menu.SUB_STYLE }),
                        extraIcon = Icons.Default.Tune,
                    )
                }
                Menu.QUALITY -> SidePanel(t("Quality"), onDismiss = { menu = null }) {
                    ChoiceList(ui.streams.mapIndexed { i, st -> i.toString() to st.label }, ui.streamIndex.toString(), onPick = { v ->
                        vm.switchStream(v.toInt()); menu = null; poke()
                    })
                }
                Menu.MORE -> {
                    val first = remember { FocusRequester() }
                    SidePanel(t("Playback"), onDismiss = { menu = null }, first = first) {
                        val hasAudio = ui.audioTracks.isNotEmpty()
                        Column {
                            val skipRow = ui.canAutoSkip
                            val scenesRow = ui.hasMarkedScenes
                            // the highlight stays inside the panel: no row lets it out sideways, the last one not down
                            fun keep(last: Boolean, top: Boolean = false) = Modifier.focusProperties {
                                left = FocusRequester.Cancel; right = FocusRequester.Cancel
                                if (top) up = FocusRequester.Cancel
                                if (last) down = FocusRequester.Cancel
                            }
                            OptionRow(
                                t("Speed"), Modifier.focusRequester(first).then(keep(false, top = true)),
                                value = speedLabel(ui.speed), chevron = true, icon = Icons.Default.Speed,
                            ) { menu = Menu.SPEED }
                            OptionRow(
                                t("Sleep timer"), keep(false),
                                value = sleepLabel(ui) ?: t("Off"), chevron = true, icon = Icons.Default.Bedtime,
                            ) { menu = Menu.SLEEP }
                            if (hasAudio) OptionRow(
                                t("Audio"), keep(false),
                                value = ui.audioTracks.getOrNull(ui.audioIndex).orEmpty(), chevron = true, icon = Icons.Default.Audiotrack,
                            ) { menu = Menu.AUDIO }
                            // Chosen per show: it never quietly applies to everything you watch.
                            if (skipRow) OptionRow(
                                t("Skip this show's intros"), keep(false),
                                sub = ui.title, switch = ui.autoSkip, icon = Icons.Default.FastForward,
                            ) { vm.setAutoSkip(!ui.autoSkip) }   // stays open so you see it flip
                            // Only offered on titles where Cinemana marks such scenes (as in the official app).
                            if (scenesRow) OptionRow(
                                t("Skip inappropriate scenes"), keep(false),
                                sub = t("Scenes Cinemana marks as unsuitable for families"), switch = settings.skipMarkedScenes,
                                icon = Icons.Default.FamilyRestroom,
                            ) {
                                CinemaApp.instance.appScope.launch { CinemaApp.instance.stores.updateSettings { it.copy(skipMarkedScenes = !it.skipMarkedScenes) } }
                            }
                            // the player's own numbers on screen, to see how a title really plays on this TV
                            OptionRow(
                                t("Playback details"), keep(true),
                                sub = t("Picture, frame rate, dropped frames and loading, on screen"), switch = settings.playbackDetails,
                                icon = Icons.Default.Insights, divider = false,
                            ) {
                                CinemaApp.instance.appScope.launch { CinemaApp.instance.stores.updateSettings { it.copy(playbackDetails = !it.playbackDetails) } }
                            }
                        }
                    }
                }
                Menu.SPEED -> SidePanel(t("Speed"), onDismiss = { menu = Menu.MORE }) {
                    ChoiceList(SPEEDS.map { it.toString() to speedLabel(it) }, ui.speed.toString(), onPick = { v ->
                        vm.setSpeed(v.toFloat()); menu = null; poke()
                    })
                }
                Menu.SLEEP -> SidePanel(t("Sleep timer"), onDismiss = { menu = Menu.MORE }, subtitle = t("The sound fades out, then the video pauses")) {
                    val current = ui.sleepMinutes.toString()
                    ChoiceList(
                        listOf("0" to t("Off"), "-1" to t(if (ui.episodes.size > 1) "At the end of this episode" else "At the end of this title")) +
                            SLEEP_MINUTES.map { it.toString() to "\u2066$it\u2069 " + t("minutes") },
                        current,
                        onPick = { v -> vm.setSleep(v.toInt()); menu = null; poke() },
                    )
                }
                Menu.AUDIO -> SidePanel(t("Audio"), onDismiss = { menu = Menu.MORE }) {
                    ChoiceList(ui.audioTracks.mapIndexed { i, a -> i.toString() to a }, ui.audioIndex.toString(), onPick = { v ->
                        vm.selectAudio(v.toInt()); menu = null; poke()
                    })
                }
                Menu.SUB_STYLE -> SubtitleStylePanel(
                    settings,
                    delayMs = ui.subDelayMs.takeIf { ui.subtitleIndex >= 0 },
                    onTiming = { vm.shiftSubtitles(it) },
                ) { t ->
                    CinemaApp.instance.appScope.launch { CinemaApp.instance.stores.updateSettings(t) }
                }
                Menu.EPISODES -> EpisodesPanel(ui.episodes, ui.currentId, progressMap, settings.preferArabicTitles, ui.title, ui.video?.showId.orEmpty(), ui.extras) { id ->
                    menu = null
                    vm.playEpisode(id)
                }
                null -> Unit
            }
        }
        for (atStart in listOf(true, false)) key(atStart) {
            val sign = if (atStart) -endSign else endSign
            AnimatedVisibility(
                visible = menu?.let { panelAtStart(it) == atStart } == true,
                enter = slideInHorizontally(tween(Motion.IN_MS)) { sign * it / 2 } + fadeIn(tween(Motion.IN_MS)),
                exit = slideOutHorizontally(tween(Motion.OUT_MS)) { sign * it / 2 } + fadeOut(tween(Motion.OUT_MS)),
                modifier = Modifier.align(if (atStart) Alignment.CenterStart else Alignment.CenterEnd),
            ) {
                CompositionLocalProvider(LocalPanelAtStart provides atStart) {
                    panel((menu ?: lastMenu)?.takeIf { panelAtStart(it) == atStart })
                }
            }
        }

        // ---------- "Resume or start over?" ----------
        ui.askResumeAt?.let { at ->
            AppDialog(
                ui.title, subtitle = ui.subtitleLine.takeIf { it.isNotBlank() },
                actions = listOf(
                    DialogAction(t("Resume from") + " ${clockText(at)}", Icons.Default.PlayArrow) { vm.chooseStart(true) },
                    DialogAction(t("Start from the beginning"), Icons.Default.Replay) { vm.chooseStart(false) },
                ),
            )
        }

        // ---------- "Are you still watching?" ----------
        if (ui.stillWatching) {
            AppDialog(
                t("Are you still watching?"), subtitle = ui.title,
                actions = listOf(
                    DialogAction(t("Continue watching"), Icons.Default.PlayArrow) { vm.stillHere() },
                    DialogAction(t("Stop"), Icons.Default.Close, onClick = exit),
                ),
            )
        }
    }
}

/** Arrows and OK (the keys that move or press the highlight). */
private val NAV_KEYS = setOf(
    AndroidKeyEvent.KEYCODE_DPAD_UP, AndroidKeyEvent.KEYCODE_DPAD_DOWN, AndroidKeyEvent.KEYCODE_DPAD_LEFT,
    AndroidKeyEvent.KEYCODE_DPAD_RIGHT, AndroidKeyEvent.KEYCODE_DPAD_CENTER, AndroidKeyEvent.KEYCODE_ENTER,
    AndroidKeyEvent.KEYCODE_NUMPAD_ENTER,
)

/** Holding left/right accelerates seeking: 10s → 20s → 30s → 60s. */
/** The controls' buttons that can be given the highlight, and how each notes that it has it ([PlayerScreen] keeps them). */
internal class ControlsFocus(
    val play: FocusRequester, val subs: FocusRequester, val quality: FocusRequester,
    val more: FocusRequester, val episodes: FocusRequester,
    val track: (String) -> Modifier,
)

/** What the controls ask of the player: move, play or pause, hide, open a panel (and the button to come back to), the next episode. */
internal class ControlsActions(
    val seekBy: (Long) -> Unit, val toggle: () -> Unit, val hide: () -> Unit,
    val open: (Menu, String) -> Unit, val next: () -> Unit,
)

/**
 * A shade that eases in and out (smoothstep), so no line shows where it starts; it is full from [reach] of the way on.
 */
private fun easedShade(from: Float, to: Float, reach: Float = 1f, steps: Int = 10): Array<Pair<Float, Color>> = Array(steps + 1) { i ->
    val y = i / steps.toFloat()
    val x = (y / reach).coerceAtMost(1f)
    y to Color.Black.copy(alpha = from + (to - from) * x * x * (3 - 2 * x))
}
private val TOP_SHADE = easedShade(0.72f, 0f)
/** Already deep at the timeline (about ¾): the times read over snow too. */
private val BOTTOM_SHADE = easedShade(0f, 0.9f, reach = 0.8f)
/** Between the circles of a group of buttons. */
private val BUTTON_GAP = 20.dp
/**
 * The height the controls take at the bottom, the time above a highlighted timeline included: what shows while they
 * do (subtitles, Skip intro, Up next) sits above it.
 */
internal val CONTROLS_CLEAR = 180.dp

/**
 * The player's controls, drawn from [ui] alone: the title and its line at the top (when the title will end at its other
 * end), the timeline and three groups of buttons at the bottom (settings, playback, what's next), the first and last
 * buttons on the page's margins as the times are. [onPoke]: something was done (the controls stay a while).
 */
@Composable
internal fun AnimatedVisibilityScope.PlayerControls(ui: PlayerUi, focus: ControlsFocus, act: ControlsActions, onPoke: () -> Unit) {
    Box(Modifier.fillMaxSize().onFocusChanged { if (it.hasFocus) onPoke() }) {
        // Eased shades: a light one for the title, a deeper one under the timeline and the buttons (the picture's
        // lights don't show through them).
        Box(Modifier.fillMaxWidth().height(150.dp).background(Brush.verticalGradient(*TOP_SHADE)))
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(320.dp).background(Brush.verticalGradient(*BOTTOM_SHADE)))
        Column(
            Modifier
                .animateEnterExit(enter = slideInVertically(tween(260)) { -it / 2 }, exit = slideOutVertically(tween(200)) { -it / 2 })
                .padding(start = Ui.Edge, end = Ui.Edge, top = Ui.EdgeTop)
                .fillMaxWidth(0.68f)   // the rest of the line is the corner's (when it ends)
        ) {
            // one line: a long name slides along until its end shows, as card names do
            com.cinematv.app.ui.components.CardTitleText(
                ui.title, focused = true, style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
            )
            if (ui.subtitleLine.isNotBlank()) Text(
                ui.subtitleLine, style = MaterialTheme.typography.bodyMedium, color = Palette.TextDim,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        // In the top corner: a sleep timer that is on, and when the title ends if it plays on now (at its speed). The
        // clock moves on while it's paused: the time follows it.
        val context = androidx.compose.ui.platform.LocalContext.current
        val is24h = remember(context) { android.text.format.DateFormat.is24HourFormat(context) }
        val tick by produceState(0) { while (true) { delay(20_000); value++ } }
        val endsAt = tick.let { endsAtMs(System.currentTimeMillis(), ui.positionMs, ui.durationMs, ui.speed) }
        val sleep = sleepLabel(ui)
        if (sleep != null || endsAt != null) Row(
            Modifier.align(Alignment.TopEnd)
                .animateEnterExit(enter = slideInVertically(tween(260)) { -it / 2 }, exit = slideOutVertically(tween(200)) { -it / 2 })
                .padding(end = Ui.Edge, top = Ui.EdgeTop + 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (sleep != null) {
                Icon(Icons.Default.Bedtime, null, tint = Palette.TextDim, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(sleep, style = MaterialTheme.typography.bodyMedium, color = Palette.TextDim)
            }
            if (sleep != null && endsAt != null) Text(com.cinematv.app.ui.Labels.SEP, style = MaterialTheme.typography.bodyMedium, color = Palette.TextFaint)
            if (endsAt != null) Text(
                t("Ends at") + " " + clockOfDay(endsAt, is24h, com.cinematv.app.ui.Strings.arabic),
                style = MaterialTheme.typography.bodyMedium, color = Palette.TextDim,
            )
        }
        // bottom: timeline with the times beside it, then three groups of buttons
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .animateEnterExit(enter = slideInVertically(tween(260)) { it / 3 }, exit = slideOutVertically(tween(200)) { it / 3 })
                .padding(start = Ui.Edge, end = Ui.Edge, bottom = Ui.EdgeBottom)
        ) {
            SeekBar(
                positionMs = ui.positionMs, durationMs = ui.durationMs, bufferedMs = ui.bufferedMs,
                onSeek = { delta -> act.seekBy(delta); onPoke() },
                onClick = { act.toggle(); onPoke() },
                onUp = { act.hide() },
            )
            Spacer(Modifier.height(10.dp))
            Box(Modifier.fillMaxWidth()) {
                // settings at the start, the first circle on the margin under the time; the quality in use shown as it is
                val subs = ui.subtitles.isNotEmpty()
                val quality = ui.streams.size > 1
                Row(Modifier.align(Alignment.TopStart), horizontalArrangement = Arrangement.spacedBy(BUTTON_GAP)) {
                    if (subs)
                        ControlButton(
                            if (ui.subtitleIndex >= 0) Icons.Outlined.ClosedCaption else Icons.Outlined.ClosedCaptionDisabled, subtitlesLabel(ui),
                            Modifier.focusRequester(focus.subs).then(focus.track("subs")), labelAt = LabelAt.Start,
                        ) { act.open(Menu.SUBTITLES, "subs") }
                    if (quality)
                        ControlButton(
                            null, t("Quality"), Modifier.focusRequester(focus.quality).then(focus.track("quality")),
                            text = ui.streams.getOrNull(ui.streamIndex)?.label.orEmpty(), labelAt = if (subs) LabelAt.Center else LabelAt.Start,
                        ) { act.open(Menu.QUALITY, "quality") }
                    ControlButton(
                        Icons.Default.Tune, t("More"), Modifier.focusRequester(focus.more).then(focus.track("more")),
                        labelAt = if (subs || quality) LabelAt.Center else LabelAt.Start,
                    ) { act.open(Menu.MORE, "more") }
                }
                // Playback in the middle, back on the left and forward on the right in Arabic too: the timeline above
                // runs left to right, and ◀ ▶ move along it.
                CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr) {
                    Row(Modifier.align(Alignment.TopCenter), horizontalArrangement = Arrangement.spacedBy(BUTTON_GAP)) {
                        ControlButton(Icons.Default.Replay10, t("Back 10s")) { act.seekBy(-10_000); onPoke() }
                        // The icon shows what you asked for; a ring around it while it loads after Play.
                        ControlButton(
                            if (ui.wantPlay) Icons.Default.Pause else Icons.Default.PlayArrow,
                            if (ui.wantPlay) t("Pause") else t("Play"),
                            Modifier.focusRequester(focus.play).then(focus.track("play")),
                            busy = (ui.wantPlay && !ui.isPlaying && !ui.ended) || ui.buffering, big = true,
                        ) { act.toggle(); onPoke() }
                        ControlButton(Icons.Default.Forward10, t("Forward 10s")) { act.seekBy(10_000); onPoke() }
                    }
                }
                // what to watch next at the end, the last circle on the margin under the time left
                val next = ui.next != null
                Row(Modifier.align(Alignment.TopEnd), horizontalArrangement = Arrangement.spacedBy(BUTTON_GAP)) {
                    if (ui.episodes.size > 1)
                        ControlButton(
                            Icons.Outlined.VideoLibrary, t("Episodes"),
                            Modifier.focusRequester(focus.episodes).then(focus.track("episodes")),
                            labelAt = if (next) LabelAt.Center else LabelAt.End,
                        ) { act.open(Menu.EPISODES, "episodes") }
                    if (next)
                        ControlButton(Icons.Default.SkipNext, t("Next episode"), labelAt = LabelAt.End) { act.next() }
                }
            }
        }
    }
}

internal fun seekStep(repeat: Int): Long = when {
    repeat > 30 -> 60_000
    repeat > 15 -> 30_000
    repeat > 5 -> 20_000
    else -> 10_000
}

@Composable
internal fun SeekBar(
    positionMs: Long,
    durationMs: Long,
    bufferedMs: Long,
    focusable: Boolean = true,
    onSeek: (Long) -> Unit,
    onClick: () -> Unit,
    onUp: () -> Unit = {},
    /** on the timeline itself (where the highlight goes): a focus requester, a focus watcher… */
    modifier: Modifier = Modifier,
) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val frac = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    val buf = if (durationMs > 0) (bufferedMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    val h by androidx.compose.animation.core.animateDpAsState(if (focused) 7.dp else 4.dp, tween(160), label = "seekH")
    val dot by androidx.compose.animation.core.animateDpAsState(if (focused) 16.dp else 10.dp, tween(160), label = "seekDot")
    // elapsed ━━━━━━ -remaining, on one line (times stay left-to-right in Arabic too)
    CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // a soft shadow under the times: they stay clear over a bright picture
            val timeStyle = androidx.compose.material3.LocalTextStyle.current.copy(shadow = Shadow(Color.Black.copy(alpha = 0.6f), Offset(0f, 1f), 6f))
            Text(clockText(positionMs), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium, style = timeStyle, modifier = Modifier.widthIn(min = 52.dp))
            Spacer(Modifier.width(12.dp))
            var m = Modifier.weight(1f).height(26.dp)
            if (focusable) m = m
                .then(modifier)
                .onKeyEvent { e ->
                    if (e.type != KeyEventType.KeyDown) return@onKeyEvent false
                    when (e.nativeKeyEvent.keyCode) {
                        AndroidKeyEvent.KEYCODE_DPAD_LEFT -> { onSeek(-seekStep(e.nativeKeyEvent.repeatCount)); true }
                        AndroidKeyEvent.KEYCODE_DPAD_RIGHT -> { onSeek(seekStep(e.nativeKeyEvent.repeatCount)); true }
                        AndroidKeyEvent.KEYCODE_DPAD_UP -> { onUp(); true }   // Up from the timeline hides the controls
                        else -> false
                    }
                }
                .clickable(interactionSource = source, indication = null, onClick = onClick)
            BoxWithConstraints(m, contentAlignment = Alignment.CenterStart) {
                Box(Modifier.fillMaxWidth().height(h).clip(RoundedCornerShape(4.dp)).background(Color.White.copy(alpha = 0.22f)))
                Box(Modifier.fillMaxWidth(buf).height(h).clip(RoundedCornerShape(4.dp)).background(Color.White.copy(alpha = 0.38f)))
                Box(Modifier.fillMaxWidth(frac).height(h).clip(RoundedCornerShape(4.dp)).background(Palette.Accent))
                // where the film is, always: a dot; larger and ringed in red, its time above it, while the timeline has the highlight
                Box(
                    Modifier.offset(x = (maxWidth * frac) - dot / 2).size(dot).background(Color.White, CircleShape)
                        .then(if (focused) Modifier.border(2.dp, Palette.Accent, CircleShape) else Modifier)
                )
                if (focused) {
                    // time bubble above the thumb while seeking. Its own size (never squeezed by the timeline's
                    // 26 dp strip) and its own line height (not the theme's 24 sp, taller than the bubble): the time
                    // inside was clipped away, leaving an empty white box (#260).
                    Box(
                        Modifier
                            .offset(x = ((maxWidth * frac) - 30.dp).coerceIn(0.dp, (maxWidth - 60.dp).coerceAtLeast(0.dp)), y = (-28).dp)
                            .requiredSize(width = 60.dp, height = 22.dp)
                            .background(Color.White, RoundedCornerShape(6.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            clockText(positionMs), color = Color.Black, fontSize = 13.sp, lineHeight = 16.sp,
                            fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false, textAlign = TextAlign.Center,
                            modifier = Modifier.wrapContentSize(unbounded = true),
                        )
                    }
                }
            }
            Spacer(Modifier.width(12.dp))
            Text(
                "\u2212" + clockText((durationMs - positionMs).coerceAtLeast(0)), color = Palette.TextDim, fontSize = 14.sp, style = timeStyle,
                textAlign = TextAlign.End, modifier = Modifier.widthIn(min = 58.dp),
            )
        }
    }
}

/** The name under the Subtitles button: the subtitles on now, or Off. */
private fun subtitlesLabel(ui: PlayerUi): String {
    val name = if (ui.subtitleIndex >= 0) ui.subtitles.getOrNull(ui.subtitleIndex)?.name?.trim().orEmpty() else t("Off")
    return if (name.isBlank()) t("Subtitles") else t("Subtitles") + com.cinematv.app.ui.Labels.SEP + com.cinematv.app.ui.Labels.own(name)
}

/** Where a button's name goes under it: centred, or (the first / last button of the row) from its start / to its end. */
internal enum class LabelAt(val anchor: Float, val align: Alignment) {
    Start(0f, Alignment.BottomStart), Center(0.5f, Alignment.BottomCenter), End(1f, Alignment.BottomEnd)
}

/**
 * Drawn at its full width but taking none ([anchor]: 0 from its start, ½ centred, 1 to its end). Placed by hand on
 * the side the line runs to: nothing mirrors a box with no width, so an Arabic name would run off the wrong side.
 */
private fun Modifier.noWidth(anchor: Float) = layout { m, c ->
    val p = m.measure(c.copy(minWidth = 0, maxWidth = androidx.compose.ui.unit.Constraints.Infinity))
    val a = if (layoutDirection == androidx.compose.ui.unit.LayoutDirection.Rtl) 1f - anchor else anchor
    layout(0, p.height) { p.place(kotlin.math.round(-p.width * a).toInt(), 0) }
}

/**
 * Round icon button, or with [text] a pill showing it (the quality in use). Its name appears under it only while it is
 * highlighted, taking no room: the buttons never move, and the names of the row's first and last buttons ([labelAt])
 * stay inside the page's margins.
 */
@Composable
internal fun ControlButton(
    icon: ImageVector?, label: String, modifier: Modifier = Modifier, busy: Boolean = false, big: Boolean = false,
    text: String? = null, labelAt: LabelAt = LabelAt.Center, onClick: () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    // lights up and grows like every other round button in the app
    val scale by androidx.compose.animation.core.animateFloatAsState(if (focused) Motion.GROW_ROUND else 1f, Motion.Grow, label = "cbS")
    val bg by androidx.compose.animation.animateColorAsState(
        if (focused) Color.White else Color.White.copy(alpha = 0.12f), tween(Motion.HIGHLIGHT_MS), label = "cbBg",
    )
    val fg = if (focused) Color.Black else Color.White
    val size = if (big) 48.dp else 40.dp
    // Room for the whole line (letters like p, y, g hang below it), sized with the TV's text size, kept even when empty.
    val labelH = with(androidx.compose.ui.platform.LocalDensity.current) { (13.sp * 1.7f).toDp() }
    Box(Modifier.height(60.dp + labelH)) {
        // The same height for every button, so all sit on one line; the loading ring goes around the circle, with
        // room kept for it whether it shows or not (nothing moves when it does).
        Box(
            Modifier.align(Alignment.TopCenter).height(58.dp).then(if (big) Modifier.width(size + 10.dp) else Modifier),
            contentAlignment = Alignment.Center,
        ) {
            if (busy) CircularProgressIndicator(color = Palette.Accent, strokeWidth = 2.5.dp, modifier = Modifier.size(size + 10.dp))
            Box(
                modifier
                    .height(size)
                    .widthIn(min = size)
                    .graphicsLayer { scaleX = scale; scaleY = scale }
                    .clip(CircleShape)
                    .drawBehind { drawRect(bg) }
                    .clickable(interactionSource = source, indication = null, onClick = onClick)
                    .padding(horizontal = if (text != null) 14.dp else 0.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (text != null) Text(
                    text, color = fg, fontSize = 14.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false,
                )
                else if (icon != null) Icon(icon, label, tint = fg, modifier = Modifier.size(if (big) 28.dp else 22.dp))
            }
        }
        Text(
            if (focused) label else "", color = Color.White, fontSize = 13.sp, lineHeight = 16.sp, maxLines = 1, softWrap = false,
            modifier = Modifier.align(labelAt.align).noWidth(labelAt.anchor).height(labelH),
        )
    }
}

@Composable
internal fun CenterFlash(playing: Boolean, at: Long, modifier: Modifier) {
    val k = remember(at) { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(at) { k.animateTo(1f, tween(480, easing = androidx.compose.animation.core.FastOutSlowInEasing)) }
    if (k.value >= 1f) return
    Box(
        modifier.size(96.dp)
            .graphicsLayer {
                val v = k.value
                alpha = if (v < 0.12f) v / 0.12f else (1f - (v - 0.12f) / 0.88f)
                scaleX = 0.85f + 0.3f * v; scaleY = scaleX
            }
            .background(Color.Black.copy(alpha = 0.55f), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(if (playing) Icons.Default.PlayArrow else Icons.Default.Pause, null, tint = Color.White, modifier = Modifier.size(56.dp))
    }
}

@Composable
internal fun SeekRipple(dir: Int, at: Long, modifier: Modifier) {
    val k = remember(at) { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(at) { k.animateTo(1f, tween(520, easing = androidx.compose.animation.core.LinearOutSlowInEasing)) }
    if (k.value >= 1f) return
    Box(
        modifier.size(110.dp)
            .graphicsLayer { val v = k.value; alpha = 1f - v; scaleX = 0.85f + 0.3f * v; scaleY = scaleX }
            .background(Color.White.copy(alpha = 0.18f), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(if (dir < 0) Icons.Default.FastRewind else Icons.Default.FastForward, null, tint = Color.White, modifier = Modifier.size(44.dp))
    }
}

@Composable
private fun SubtitleOverlay(text: String, s: AppSettings, controls: Boolean, startPad: androidx.compose.ui.unit.Dp, endPad: androidx.compose.ui.unit.Dp, modifier: Modifier) {
    if (text.isBlank()) return
    val screenH = LocalConfiguration.current.screenHeightDp.dp
    val bottom = ((if (controls) CONTROLS_CLEAR else 40.dp) + screenH * s.subLift).coerceAtLeast(6.dp)
    val size = (24f * s.subtitleScale).sp
    Box(
        modifier.fillMaxWidth().padding(start = startPad, end = endPad, bottom = bottom),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Text(
            text,
            color = when (s.subColor) { "yellow" -> Color(0xFFFFE14D); "cyan" -> Color(0xFF7FE7FF); else -> Color.White },
            fontSize = size,
            lineHeight = size * s.subLineSpacing,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            // Plex, as everywhere; each line takes its own direction from its first letter: an Arabic line's full
            // stop or comma at its end (on the left), in an English page too, and an English line's "?" at its end
            // in an Arabic one (with the page's direction, they came out at the line's start)
            style = TextStyle(
                fontFamily = Plex, textDirection = TextDirection.Content,
                shadow = Shadow(Color.Black, Offset(0f, 2f), if (s.subBgOpacity < 0.3f) 10f else 2f),
            ),
            modifier = Modifier
                .background(Color.Black.copy(alpha = s.subBgOpacity), RoundedCornerShape(6.dp))
                .padding(horizontal = 14.dp, vertical = 6.dp),
        )
    }
}

private fun step(v: Float, delta: Float, min: Float, max: Float): Float =
    (Math.round((v + delta) * 100f) / 100f).coerceIn(min, max)

/**
 * Subtitle style while watching: one row per setting, ◀ ▶ change the value, and the subtitles on
 * screen update live (a sample line shows if nothing is being said).
 */
@Composable
private fun SubtitleStylePanel(s: AppSettings, delayMs: Long?, onTiming: (Int) -> Unit, update: ((AppSettings) -> AppSettings) -> Unit) {
    val first = remember { FocusRequester() }
    val ch = SubtitleChoices
    fun trap(firstRow: Boolean = false, lastRow: Boolean = false) = Modifier.focusProperties {
        if (firstRow) up = FocusRequester.Cancel
        if (lastRow) down = FocusRequester.Cancel
    }
    SidePanel(t("Subtitle style"), subtitle = t("◀ ▶ to change"), first = first) {
        // for this title only: subtitles that come too early or too late, half a second at a time
        if (delayMs != null) OptionRow(
            t("Timing"), Modifier.focusRequester(first).then(trap(firstRow = true)), icon = Icons.Default.Schedule,
            value = ch.timing(delayMs), values = ch.timings(), onAdjust = { d -> onTiming(d) },
        )
        OptionRow(
            t("Text size"), (if (delayMs == null) Modifier.focusRequester(first) else Modifier).then(trap(firstRow = delayMs == null)),
            icon = Icons.Default.FormatSize, value = ch.size(s.subtitleScale), values = ch.sizes(),
            onAdjust = { d -> update { it.copy(subtitleScale = step(it.subtitleScale, 0.05f * d, 0.5f, 1.4f)) } },
        )
        OptionRow(
            t("Background"), trap(), icon = Icons.Default.CropSquare, value = ch.background(s.subBgOpacity), values = ch.backgrounds(),
            onAdjust = { d -> update { it.copy(subBgOpacity = step(it.subBgOpacity, 0.1f * d, 0f, 1f)) } },
        )
        OptionRow(
            t("Line spacing"), trap(), icon = Icons.Default.FormatLineSpacing, value = ch.spacing(s.subLineSpacing), values = ch.spacings(),
            onAdjust = { d -> update { it.copy(subLineSpacing = step(it.subLineSpacing, 0.05f * d, 0.9f, 2.0f)) } },
        )
        OptionRow(
            t("Position"), trap(), icon = Icons.Default.VerticalAlignBottom, value = ch.position(s.subLift), values = ch.positions(),
            onAdjust = { d -> update { it.copy(subLift = step(it.subLift, 0.01f * d, -0.06f, 0.5f)) } },
        )
        OptionRow(
            t("Colour"), trap(lastRow = true), icon = Icons.Default.Palette, value = ch.colour(s.subColor), values = ch.colours(), divider = false,
            onAdjust = { d ->
                val keys = ch.colourKeys
                val i = (keys.indexOf(s.subColor).coerceAtLeast(0) + d + keys.size) % keys.size
                update { it.copy(subColor = keys[i]) }
            },
        )
    }
}

/** Seasons on top, then every episode of that season; the highlight starts on the one playing. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun EpisodesPanel(
    episodes: List<com.cinematv.app.data.model.Video>,
    currentId: String,
    progress: Map<String, com.cinematv.app.data.repo.ProgressEntry>,
    ar: Boolean,
    showName: String,
    showId: String,
    extras: com.cinematv.app.data.repo.EpisodeExtras,
    onPick: (String) -> Unit,
) {
    val app = CinemaApp.instance
    val current = episodes.firstOrNull { it.id == currentId }
    val seasons = remember(episodes) { episodes.map { it.seasonNo }.distinct().sorted() }
    var season by remember { mutableIntStateOf(current?.seasonNo ?: seasons.firstOrNull() ?: 1) }
    val list = remember(episodes, season) { episodes.filter { it.seasonNo == season } }
    // Same "watched" rule and the same history as the show page, so both always agree. The history is
    // loaded here if it isn't yet (e.g. after opening the app straight into an episode).
    val server by app.repo.watchedList.collectAsStateWithLifecycle()
    // and exactly which of this show's episodes Cinemana counts as watched
    val inShow by produceState(app.repo.cachedWatchedInShow(showId), showId) { value = app.repo.watchedInShow(showId) }
    LaunchedEffect(Unit) { runCatching { app.repo.watchedServer() } }
    val watched = remember(episodes, progress, server, inShow) {
        val showTitle = current?.title(false).orEmpty()
        runCatching { app.repo.watchedEpisodeIds(showId, showTitle, episodes, progress, server) }.getOrDefault(emptySet())
    }
    // Cinemana often gives every episode the show's picture: then a clean numbered tile reads better.
    // Pictures: TVmaze still, else the episode's own (not one shared with other episodes), else a numbered tile.
    val showVideo = remember(showId) { app.repo.cachedInfo(showId) }
    val shared = remember(episodes, showVideo) { com.cinematv.app.data.repo.sharedPictures(showVideo, episodes) }
    // Most episodes just carry the show's name; that name is never repeated on each row.
    val commonTitle = remember(episodes, ar) { episodes.groupingBy { it.title(ar) }.eachCount().maxByOrNull { it.value }?.key }
    val start = list.indexOfFirst { it.id == currentId }.let { if (it >= 0) it else list.indexOfFirst { e -> e.id !in watched }.coerceAtLeast(0) }
    val listState = remember(season) { androidx.compose.foundation.lazy.LazyListState(firstVisibleItemIndex = (start - 2).coerceAtLeast(0)) }
    val first = remember(season) { FocusRequester() }
    // The highlight goes to the episode playing (or the first one not watched), asked again until a line of this season
    // has it (see giveHighlight); a season switched with ◀ ▶ puts it on the new list.
    var focusedIn by remember { mutableIntStateOf(-1) }      // the season of the line with the highlight
    LaunchedEffect(season) { giveHighlight(first) { focusedIn == season } }
    fun switchSeason(d: Int) {
        val i = seasons.indexOf(season) + d
        if (i in seasons.indices) season = seasons[i]
    }
    fun seasonName(n: Int) = com.cinematv.app.ui.Labels.season(n)
    SidePanel(t("Episodes"), subtitle = showName.takeIf { it.isNotBlank() }) {
        if (seasons.size > 1) {
            // ‹ Season N ›  – Left / Right on any episode switches season
            CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr) {
                Row(Modifier.padding(start = 2.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    val canPrev = seasons.indexOf(season) > 0
                    val canNext = seasons.indexOf(season) < seasons.lastIndex
                    Icon(Icons.Default.ChevronLeft, null, tint = if (canPrev) Color.White else Color.White.copy(alpha = 0.25f), modifier = Modifier.size(22.dp))
                    androidx.compose.animation.AnimatedContent(season, label = "season") { n ->
                        Text(seasonName(n), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 6.dp))
                    }
                    Icon(Icons.Default.ChevronRight, null, tint = if (canNext) Color.White else Color.White.copy(alpha = 0.25f), modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("${seasons.indexOf(season) + 1}/${seasons.size}", color = Palette.TextDim, fontSize = 13.sp)
                }
            }
        }
        CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides CenterPivot) {
            LazyColumn(
                state = listState, verticalArrangement = Arrangement.spacedBy(4.dp),
                contentPadding = PaddingValues(vertical = 14.dp), modifier = Modifier.fadeEdges(),
            ) {
                itemsIndexed(list, key = { _, e -> e.id }) { i, ep ->
                    val p = progress[ep.id]
                    val source = remember { MutableInteractionSource() }
                    val focused by source.collectIsFocusedAsState()
                    val playing = ep.id == currentId
                    val done = ep.id in watched
                    Row(
                        Modifier.fillMaxWidth()
                            .then(if (i == start) Modifier.focusRequester(first) else Modifier)
                            .focusProperties {
                                left = FocusRequester.Cancel; right = FocusRequester.Cancel
                                if (i == list.lastIndex) down = FocusRequester.Cancel
                                if (i == 0) up = FocusRequester.Cancel
                            }
                            .onKeyEvent { e ->
                                if (e.type != KeyEventType.KeyDown) return@onKeyEvent false
                                when (e.nativeKeyEvent.keyCode) {
                                    AndroidKeyEvent.KEYCODE_DPAD_LEFT -> { switchSeason(-1); true }
                                    AndroidKeyEvent.KEYCODE_DPAD_RIGHT -> { switchSeason(1); true }
                                    else -> false
                                }
                            }
                            .clip(Ui.ShapeM).background(if (focused) Color.White else if (playing) Palette.SurfaceHi else Color.Transparent)
                            .onFocusChanged { if (it.isFocused) focusedIn = ep.seasonNo }
                            .clickable(interactionSource = source, indication = null) { onPick(ep.id) }
                            .padding(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.width(112.dp).aspectRatio(16f / 9f).clip(Ui.ShapeS).background(Palette.Surface), contentAlignment = Alignment.Center) {
                            // a picture that fails falls back to the numbered tile instead of an empty box
                            val picture = com.cinematv.app.data.repo.episodePicture(ep, extras.images[ep.id], shared)
                            if (picture != null) com.cinematv.app.ui.components.FallbackImage(listOf(picture), null, Modifier.fillMaxSize()) {
                                EpisodeTile(ep.episodeNo, dimmed = done)
                            }
                            else EpisodeTile(ep.episodeNo, dimmed = done)
                            if (playing) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)), contentAlignment = Alignment.Center) {
                                Icon(Icons.Default.GraphicEq, null, tint = Color.White, modifier = Modifier.size(24.dp))
                            }
                            if (p != null && p.isInProgress) ProgressStrip(p.fraction, Modifier.align(Alignment.BottomStart))
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            val fg = if (focused) Color.Black else Color.White
                            val dim = if (focused) Color.Black.copy(alpha = 0.6f) else Palette.TextDim
                            // Only the episode's own name – never the show's name again.
                            val own = com.cinematv.app.data.repo.episodeName(
                                ep.title(ar).takeIf { it.isNotBlank() && !it.equals(showName, true) && it != commonTitle }, extras.names[ep.id], ar,
                            )
                            val status = when {
                                playing -> t("Playing now")
                                p != null && p.isInProgress -> com.cinematv.app.ui.Labels.minutesLeft(p)
                                ep.durationSeconds > 0 -> com.cinematv.app.ui.Labels.length(ep.durationSeconds)
                                else -> null
                            }
                            // The name gets the whole width and up to two lines (all of it on the highlighted
                            // row); the number and length go on the small line under it.
                            if (own != null) {
                                Text(
                                    own, color = fg, style = MaterialTheme.typography.titleMedium,
                                    maxLines = if (focused) 4 else 2, overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    listOfNotNull(com.cinematv.app.ui.Labels.episode(ep.seasonNo, ep.episodeNo, withSeason = false), status).joinToString(com.cinematv.app.ui.Labels.SEP),
                                    color = dim, fontSize = 13.sp, maxLines = 1,
                                )
                            } else {
                                Text(com.cinematv.app.ui.Labels.episode(ep.seasonNo, ep.episodeNo, withSeason = false), color = fg, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                                status?.let { Text(it, color = dim, fontSize = 13.sp, maxLines = 1) }
                            }
                        }
                        if (done && !playing)
                            Icon(Icons.Default.CheckCircle, t("Watched"), tint = if (focused) Color.Black else Color.White, modifier = Modifier.padding(start = 6.dp).size(20.dp))
                    }
                }
            }
        }
    }
}

/**
 * The details panel (Playback → Playback details): the player's own numbers for the title playing, once a second,
 * and the mode the screen is in (it shows whether the TV switched to the video's frame rate).
 */
@Composable
private fun PlaybackDetails(vm: PlayerViewModel, modifier: Modifier) {
    val view = androidx.compose.ui.platform.LocalView.current
    val stats by produceState<PlaybackStats?>(null) {
        while (true) { value = vm.stats(); delay(1_000) }
    }
    val s = stats ?: return
    val mode = view.display?.mode
    val screen = mode?.let { "${it.physicalWidth}×${it.physicalHeight} · ${fpsText(it.refreshRate)} Hz" } ?: "—"
    val lines = listOf(
        t("Video") to s.video, t("Screen") to screen, t("Dropped frames") to s.dropped,
        t("Loaded ahead") to s.loaded, t("On the TV") to s.onTv, t("Download speed") to s.speed,
        t("Picture in") to s.pictureIn, t("Stops to load") to s.stops,
        t("This TV") to "Android ${android.os.Build.VERSION.RELEASE} (API ${android.os.Build.VERSION.SDK_INT}) · ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}",
    )
    Column(
        modifier.background(Color.Black.copy(alpha = 0.72f), RoundedCornerShape(8.dp)).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        for ((label, value) in lines) Row {
            Text(label, color = Color.White.copy(alpha = 0.65f), fontSize = 13.sp, lineHeight = 17.sp, modifier = Modifier.width(140.dp))
            // kept left to right in Arabic too (numbers and units: "12 / 35212 (0.03 %)" would come out backwards)
            Text("\u2066$value\u2069", color = Color.White, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 1)
        }
    }
}

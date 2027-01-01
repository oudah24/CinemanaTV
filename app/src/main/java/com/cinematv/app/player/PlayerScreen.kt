@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@file:kotlin.OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class, androidx.compose.animation.ExperimentalAnimationApi::class)

package com.cinematv.app.player

import com.cinematv.app.ui.t
import android.view.KeyEvent as AndroidKeyEvent
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.unit.dp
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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import com.cinematv.app.ui.theme.C as Palette
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.ui.focus.focusProperties

internal enum class Menu { SUBTITLES, SUB_STYLE, QUALITY, MORE, SPEED, AUDIO, SLEEP, EPISODES }

/** The panels opened from the buttons at the bottom's start sit at the screen's start; Episodes at its end. */
private fun panelAtStart(m: Menu) = m != Menu.EPISODES

private val SPEEDS = listOf(0.75f, 1f, 1.25f, 1.5f)
/** The sleep timer's choices (minutes). */
private val SLEEP_MINUTES = listOf(15, 30, 45, 60, 90)

/** A sleep timer that is on: how long is left ("28 min left"), or "End of this episode"; null when off. */
internal fun sleepLabel(ui: PlayerUi): String? = when {
    ui.sleepAtEnd -> t(if (ui.episodes.size > 1) "End of this episode" else "End of this title")
    ui.sleepAt > 0 -> "\u2066${((ui.sleepAt - System.currentTimeMillis()) / 60_000 + 1).coerceAtLeast(1)}\u2069 " + t("min left")
    else -> null
}
private fun speedLabel(s: Float) = if (s == 1f) t("Normal") else speedText(s)

@Composable
fun PlayerScreen(videoId: String, startMs: Long, exit: () -> Unit, home: () -> Unit = exit, onAsleep: (Boolean) -> Unit = {}) {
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
    val frameRate = matchFrameRate(vm.player, settings.matchFrameRate) { videoView[0]?.videoSurfaceView as? android.view.SurfaceView }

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

    // (closed by itself after a long pause: on Home when the sleep timer had run out)
    LaunchedEffect(ui.exit) { if (ui.exit) { if (ui.asleep) home() else exit() } }
    // the sleep timer ran out here: the window goes back to Home once the TV sleeps (MainActivity)
    DisposableEffect(ui.asleep) { onAsleep(ui.asleep); onDispose { onAsleep(false) } }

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
    // The connection slowed, or recovered: the quality changed by itself, for this title only (say which).
    LaunchedEffect(ui.steppedAt) {
        if (ui.steppedAt > 0) com.cinematv.app.ui.components.Toaster.show(ui.steppedWhy.words() + " " + ui.steppedTo, 4_000)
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
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_STOP) vm.onStopped() else if (e == Lifecycle.Event.ON_START) vm.onStarted() }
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
            startPad = if (menu?.let { panelAtStart(it) } == true) Ui.PanelMax + Ui.PanelInset + 16.dp else 80.dp,
            endPad = if (menu?.let { !panelAtStart(it) } == true) Ui.PanelMax + Ui.PanelInset + 16.dp else 80.dp,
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
                    DialogAction(t("Retry"), Icons.Default.Refresh) { vm.retry() },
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
                vm, frameRate, Modifier.align(Alignment.TopStart).padding(start = Ui.Edge, top = 28.dp)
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
        // The next episode got ready again as Up next shows: the last time was as this one began, too long ago for its
        // files to be used (they're used for 2½ minutes), so it asked Cinemana again the moment it started. Now it starts
        // from what was got here, and a moment's trouble at Cinemana is more likely to have passed.
        LaunchedEffect(showNext, ui.next?.id) { if (showNext) ui.next?.id?.let { vm.warmNext(it) } }
        val sharedPictures = remember(ui.episodes) {
            com.cinematv.app.data.repo.sharedPictures(CinemaApp.instance.repo.catalog.cachedInfo(ui.video?.showId.orEmpty()), ui.episodes)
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
                // as wide as at its first second (the most figures, all one width): it never changes size on the way down
                buttonWidest = if (counts) t("Next episode in") + " " + com.cinematv.app.ui.Labels.seconds(maxOf(secs, upNextFrom / 1000)) else null,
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

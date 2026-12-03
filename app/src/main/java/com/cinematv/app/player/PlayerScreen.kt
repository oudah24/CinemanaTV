@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@file:kotlin.OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.cinematv.app.player

import android.graphics.Typeface
import com.cinematv.app.ui.t
import android.view.KeyEvent as AndroidKeyEvent
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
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
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import androidx.media3.ui.SubtitleView
import com.cinematv.app.CinemaApp
import com.cinematv.app.data.repo.AppSettings
import com.cinematv.app.ui.components.*
import com.cinematv.app.ui.theme.Ui
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import com.cinematv.app.ui.theme.C as Palette
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign

private enum class Menu { SUBTITLES, SUB_STYLE, QUALITY, MORE, SPEED, AUDIO, EPISODES }

private val SPEEDS = listOf(0.75f, 1f, 1.25f, 1.5f)
private fun speedLabel(s: Float) = if (s == 1f) t("Normal") else "${"%.2f".format(s).trimEnd('0').trimEnd('.')}×"

@Composable
fun PlayerScreen(videoId: String, startMs: Long, exit: () -> Unit) {
    val vm: PlayerViewModel = viewModel(key = "player_$videoId") { PlayerViewModel(videoId, startMs) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val cues by vm.cues.collectAsStateWithLifecycle()
    val settings by CinemaApp.instance.stores.settings.collectAsStateWithLifecycle(AppSettings())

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
    val now = remember { mutableLongStateOf(System.currentTimeMillis()) }

    val rootFocus = remember { FocusRequester() }
    val playFocus = remember { FocusRequester() }
    val skipFocus = remember { FocusRequester() }
    val nextFocus = remember { FocusRequester() }

    fun poke() { controls = true; lastPoke = System.currentTimeMillis() }
    fun toggle() {
        vm.togglePlay()
        flash = (vm.player.playWhenReady) to System.currentTimeMillis()
    }

    val dialog = ui.askResumeAt != null || ui.stillWatching || ui.error != null
    val remainingMs = (ui.durationMs - ui.positionMs).coerceAtLeast(0)
    val showNext = ui.next != null && ui.durationMs > 0 && (remainingMs <= 25_000 || ui.ended) && !ui.loading && !dialog
    val showSkip = ui.skipRange != null && menu == null && !showNext && ui.error == null && !ui.loading && !dialog &&
        !settings.autoSkipIntro

    LaunchedEffect(ui.exit) { if (ui.exit) exit() }

    // clock for the "peek" seek bar and the centre flash
    LaunchedEffect(Unit) { while (true) { now.longValue = System.currentTimeMillis(); delay(200) } }

    // auto-hide controls
    LaunchedEffect(controls, lastPoke, ui.isPlaying, menu) {
        if (controls && ui.isPlaying && menu == null) { delay(5_000); controls = false }
    }

    // ---- focus: only moved when the controls open / a menu closes, never while you are using them ----
    LaunchedEffect(controls, menu, ui.loading, ui.error) {
        if (menu != null || !controls || ui.loading || dialog) return@LaunchedEffect
        delay(50)
        runCatching { playFocus.requestFocus() }.onFailure { runCatching { rootFocus.requestFocus() } }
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

    // pause when the app goes to the background
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_STOP) vm.player.pause() }
        lifecycle.addObserver(obs)
        onDispose { lifecycle.removeObserver(obs) }
    }

    BackHandler {
        when {
            ui.error != null -> exit()
            ui.askResumeAt != null -> exit()
            ui.stillWatching -> exit()
            menu == Menu.SUB_STYLE -> menu = Menu.SUBTITLES
            menu == Menu.SPEED || menu == Menu.AUDIO -> menu = Menu.MORE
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
                    else -> if (!controls && menu == null) when (code) {
                        AndroidKeyEvent.KEYCODE_DPAD_CENTER, AndroidKeyEvent.KEYCODE_ENTER, AndroidKeyEvent.KEYCODE_NUMPAD_ENTER -> {
                            if (repeat == 0) { vm.pause(); flash = false to System.currentTimeMillis(); poke() }
                            swallowUp = code; true
                        }
                        AndroidKeyEvent.KEYCODE_DPAD_LEFT -> { vm.seekBy(-seekStep(repeat)); seekFlash = -1 to System.currentTimeMillis(); peekUntil = System.currentTimeMillis() + 2500; true }
                        AndroidKeyEvent.KEYCODE_DPAD_RIGHT -> { vm.seekBy(seekStep(repeat)); seekFlash = 1 to System.currentTimeMillis(); peekUntil = System.currentTimeMillis() + 2500; true }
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
                    player = vm.player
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
            endPad = if (styling) 500.dp else 80.dp,
            modifier = Modifier.align(Alignment.BottomCenter),
        )

        if ((ui.loading && ui.askResumeAt == null) || (ui.buffering && !ui.ended)) {
            CircularProgressIndicator(color = Palette.Accent, modifier = Modifier.align(Alignment.Center).size(56.dp))
        }

        // centre flash: every play/pause press gets visible feedback
        flash?.let { (playing, at) ->
            val age = now.longValue - at
            if (age < 700) {
                Box(
                    Modifier.align(Alignment.Center).size(96.dp)
                        .graphicsLayer { alpha = (1f - age / 700f).coerceIn(0f, 1f); scaleX = 1f + age / 2800f; scaleY = scaleX }
                        .background(Color.Black.copy(alpha = 0.55f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(if (playing) Icons.Default.PlayArrow else Icons.Default.Pause, null, tint = Color.White, modifier = Modifier.size(56.dp))
                }
            }
        }

        // ±10s ripple on the side you skipped to (controls hidden)
        seekFlash?.let { (dir, at) ->
            val age = now.longValue - at
            if (age < 650) {
                val k = (age / 650f).coerceIn(0f, 1f)
                Box(
                    Modifier.align(if (dir < 0) Alignment.CenterStart else Alignment.CenterEnd)
                        .padding(horizontal = 90.dp).size(110.dp)
                        .graphicsLayer { alpha = 1f - k; scaleX = 0.85f + 0.3f * k; scaleY = scaleX }
                        .background(Color.White.copy(alpha = 0.18f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(if (dir < 0) Icons.Default.FastRewind else Icons.Default.FastForward, null, tint = Color.White, modifier = Modifier.size(44.dp))
                }
            }
        }

        ui.error?.let { err ->
            AppDialog(
                t("Couldn't play this video"), subtitle = err,
                actions = listOf(
                    DialogAction(t("Retry"), Icons.Default.Refresh) { vm.load(ui.video?.id ?: videoId, Start.RESUME) },
                    DialogAction(t("Back"), Icons.AutoMirrored.Filled.ArrowBack, exit),
                ),
            )
        }

        // ---------- full controls ----------
        AnimatedVisibility(
            controls && ui.error == null && menu == null && !dialog,
            enter = fadeIn(tween(200)) + slideInVertically(tween(260)) { it / 10 },
            exit = fadeOut(tween(180)) + slideOutVertically(tween(220)) { it / 10 },
        ) {
            Box(Modifier.fillMaxSize().onFocusChanged { if (it.hasFocus) lastPoke = System.currentTimeMillis() }) {
                // top
                Box(Modifier.fillMaxWidth().height(160.dp).background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.85f), Color.Transparent))))
                Column(Modifier.padding(start = 56.dp, top = 36.dp)) {
                    Text(ui.title, style = MaterialTheme.typography.headlineSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (ui.subtitleLine.isNotBlank()) Text(ui.subtitleLine, style = MaterialTheme.typography.bodyLarge)
                }
                // bottom
                Column(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.9f))))
                        .padding(start = 56.dp, end = 56.dp, top = 60.dp, bottom = 32.dp)
                ) {
                    SeekBar(
                        positionMs = ui.positionMs, durationMs = ui.durationMs, bufferedMs = ui.bufferedMs,
                        onSeek = { delta -> vm.seekBy(delta); lastPoke = System.currentTimeMillis() },
                        onClick = { toggle(); lastPoke = System.currentTimeMillis() },
                        onUp = { controls = false },
                    )
                    Spacer(Modifier.height(18.dp))
                    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        // The icon shows what you asked for; a small spinner while it loads after Play.
                        ControlButton(
                            if (ui.wantPlay) Icons.Default.Pause else Icons.Default.PlayArrow,
                            if (ui.wantPlay) t("Pause") else t("Play"), Modifier.focusRequester(playFocus),
                            busy = ui.wantPlay && !ui.isPlaying && !ui.ended,
                        ) { toggle(); lastPoke = System.currentTimeMillis() }
                        ControlButton(Icons.Default.Replay10, t("Back 10s")) { vm.seekBy(-10_000); lastPoke = System.currentTimeMillis() }
                        ControlButton(Icons.Default.Forward10, t("Forward 10s")) { vm.seekBy(10_000); lastPoke = System.currentTimeMillis() }
                        if (ui.subtitles.isNotEmpty())
                            ControlButton(if (ui.subtitleIndex >= 0) Icons.Default.ClosedCaption else Icons.Default.ClosedCaptionDisabled, t("Subtitles")) { menu = Menu.SUBTITLES }
                        if (ui.streams.size > 1)
                            ControlButton(Icons.Default.HighQuality, t("Quality") + " · ${ui.streams.getOrNull(ui.streamIndex)?.label.orEmpty()}") { menu = Menu.QUALITY }
                        ControlButton(Icons.Default.Tune, t("More")) { menu = Menu.MORE }
                        if (ui.episodes.size > 1)
                            ControlButton(Icons.Default.VideoLibrary, t("Episodes")) { menu = Menu.EPISODES }
                        if (ui.next != null)
                            ControlButton(Icons.Default.SkipNext, t("Next episode")) { vm.playNext() }
                    }
                }
            }
        }

        // ---------- seek "peek" when controls are hidden ----------
        if (!controls && (now.longValue < peekUntil || ui.scrubMs != null) && ui.durationMs > 0) {
            Column(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.8f))))
                    .padding(horizontal = 56.dp, vertical = 32.dp)
            ) {
                SeekBar(ui.positionMs, ui.durationMs, ui.bufferedMs, focusable = false, onSeek = {}, onClick = {})
            }
        }

        // ---------- skip intro ----------
        AnimatedVisibility(
            showSkip,
            enter = slideInHorizontally(tween(260)) { it } + fadeIn(tween(200)),
            exit = slideOutHorizontally(tween(200)) { it } + fadeOut(tween(160)),
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = 56.dp, bottom = if (controls) 190.dp else 56.dp),
        ) {
            TvButton(t("Skip intro"), Icons.Default.FastForward, Modifier.focusRequester(skipFocus), primary = true) { vm.skipIntro() }
        }

        // ---------- next episode ----------
        AnimatedVisibility(
            showNext,
            enter = slideInHorizontally(tween(260)) { it } + fadeIn(tween(200)),
            exit = slideOutHorizontally(tween(200)) { it } + fadeOut(tween(160)),
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = 56.dp, bottom = if (controls) 190.dp else 56.dp),
        ) {
            val secs = (remainingMs / 1000).coerceAtLeast(0)
            Column(
                Modifier.background(Ui.PanelBg, Ui.ShapeL).padding(18.dp)
            ) {
                Text(t("Up next"), style = MaterialTheme.typography.labelMedium)
                Text(
                    ui.next?.let { "S${it.seasonNo}:E${it.episodeNo}" }.orEmpty(),
                    style = MaterialTheme.typography.titleMedium,
                )
                Spacer(Modifier.height(10.dp))
                TvButton(
                    if (settings.autoplayNext && !ui.ended) t("Next episode in") + " ${secs}s" else t("Play next episode"),
                    Icons.Default.SkipNext, Modifier.focusRequester(nextFocus), primary = true,
                ) { vm.playNext() }
            }
        }

        // ---------- side panels (the same style as Settings; controls are hidden while one is open) ----------
        AnimatedVisibility(menu != null, enter = fadeIn(tween(180)), exit = fadeOut(tween(150))) {
            Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.55f)))))
        }
        AnimatedVisibility(
            visible = menu != null,
            enter = slideInHorizontally(tween(220)) { it / 2 } + fadeIn(tween(220)),
            exit = slideOutHorizontally(tween(160)) { it / 2 } + fadeOut(tween(160)),
            modifier = Modifier.align(Alignment.CenterEnd),
        ) {
            when (menu ?: lastMenu) {
                Menu.SUBTITLES -> SidePanel(t("Subtitles")) {
                    ChoiceList(
                        listOf("-1" to t("Off")) + ui.subtitles.mapIndexed { i, sub -> i.toString() to sub.label },
                        ui.subtitleIndex.toString(),
                        onPick = { v -> vm.selectSubtitle(v.toInt()); menu = null; poke() },
                        extra = listOf(t("Subtitle style") to { menu = Menu.SUB_STYLE }),
                    )
                }
                Menu.QUALITY -> SidePanel(t("Quality")) {
                    ChoiceList(ui.streams.mapIndexed { i, st -> i.toString() to st.label }, ui.streamIndex.toString(), onPick = { v ->
                        vm.switchStream(v.toInt()); menu = null; poke()
                    })
                }
                Menu.MORE -> SidePanel(t("Playback")) {
                    val first = remember { FocusRequester() }
                    LaunchedEffect(Unit) { delay(60); runCatching { first.requestFocus() } }
                    val hasAudio = ui.audioTracks.isNotEmpty()
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        OptionRow(
                            t("Speed"), Modifier.focusRequester(first).focusProperties { up = FocusRequester.Cancel; left = FocusRequester.Cancel; right = FocusRequester.Cancel },
                            value = speedLabel(ui.speed), chevron = true, icon = Icons.Default.Speed, background = Color.Transparent,
                        ) { menu = Menu.SPEED }
                        if (hasAudio) OptionRow(
                            t("Audio"), Modifier.focusProperties { left = FocusRequester.Cancel; right = FocusRequester.Cancel },
                            value = ui.audioTracks.getOrNull(ui.audioIndex).orEmpty(), chevron = true, icon = Icons.Default.Audiotrack, background = Color.Transparent,
                        ) { menu = Menu.AUDIO }
                        OptionRow(
                            t("Skip intros automatically"), Modifier.focusProperties { down = FocusRequester.Cancel; left = FocusRequester.Cancel; right = FocusRequester.Cancel },
                            switch = settings.autoSkipIntro, icon = Icons.Default.FastForward, background = Color.Transparent,
                        ) { vm.setAutoSkip(!settings.autoSkipIntro) }   // stays open so you see it flip
                    }
                }
                Menu.SPEED -> SidePanel(t("Speed")) {
                    ChoiceList(SPEEDS.map { it.toString() to speedLabel(it) }, ui.speed.toString(), onPick = { v ->
                        vm.setSpeed(v.toFloat()); menu = null; poke()
                    })
                }
                Menu.AUDIO -> SidePanel(t("Audio")) {
                    ChoiceList(ui.audioTracks.mapIndexed { i, a -> i.toString() to a }, ui.audioIndex.toString(), onPick = { v ->
                        vm.selectAudio(v.toInt()); menu = null; poke()
                    })
                }
                Menu.SUB_STYLE -> SubtitleStylePanel(settings) { t ->
                    CinemaApp.instance.appScope.launch { CinemaApp.instance.stores.updateSettings(t) }
                }
                Menu.EPISODES -> EpisodesPanel(ui.episodes, ui.currentId, progressMap, settings.preferArabicTitles) { id ->
                    menu = null
                    vm.playEpisode(id)
                }
                null -> Unit
            }
        }

        // ---------- "Resume or start over?" ----------
        ui.askResumeAt?.let { at ->
            AppDialog(
                ui.title, subtitle = ui.subtitleLine.takeIf { it.isNotBlank() },
                actions = listOf(
                    DialogAction(t("Resume from") + " ${fmt(at)}", Icons.Default.PlayArrow) { vm.chooseStart(true) },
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
                    DialogAction(t("Stop"), Icons.Default.Close, exit),
                ),
            )
        }
    }
}

/** Holding left/right accelerates seeking: 10s → 20s → 30s → 60s. */
private fun seekStep(repeat: Int): Long = when {
    repeat > 30 -> 60_000
    repeat > 15 -> 30_000
    repeat > 5 -> 20_000
    else -> 10_000
}

private fun fmt(ms: Long): String {
    val t = (ms / 1000).coerceAtLeast(0)
    val h = t / 3600; val m = (t % 3600) / 60; val s = t % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

@Composable
private fun SeekBar(
    positionMs: Long,
    durationMs: Long,
    bufferedMs: Long,
    focusable: Boolean = true,
    onSeek: (Long) -> Unit,
    onClick: () -> Unit,
    onUp: () -> Unit = {},
) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val frac = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    val buf = if (durationMs > 0) (bufferedMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    Column {
        var m = Modifier.fillMaxWidth().height(28.dp)
        if (focusable) m = m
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
        Box(m, contentAlignment = Alignment.CenterStart) {
            val h = if (focused) 8.dp else 5.dp
            Box(Modifier.fillMaxWidth().height(h).clip(RoundedCornerShape(4.dp)).background(Color.White.copy(alpha = 0.25f)))
            Box(Modifier.fillMaxWidth(buf).height(h).clip(RoundedCornerShape(4.dp)).background(Color.White.copy(alpha = 0.4f)))
            Box(Modifier.fillMaxWidth(frac).height(h).clip(RoundedCornerShape(4.dp)).background(Palette.Accent))
            if (focused) {
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    Box(
                        Modifier.offset(x = (maxWidth * frac) - 10.dp).size(20.dp)
                            .background(Color.White, CircleShape).border(2.dp, Palette.Accent, CircleShape)
                    )
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
            Text(fmt(positionMs), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.weight(1f))
            Text("-" + fmt((durationMs - positionMs).coerceAtLeast(0)), color = Palette.TextDim, fontSize = 14.sp)
        }
    }
}

@Composable
private fun ControlButton(icon: ImageVector, label: String, modifier: Modifier = Modifier, busy: Boolean = false, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(84.dp)) {
        Box(
            modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(if (focused) Color.White else Color.White.copy(alpha = 0.12f))
                .clickable(interactionSource = source, indication = null, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, label, tint = if (focused) Color.Black else Color.White, modifier = Modifier.size(24.dp))
            if (busy) CircularProgressIndicator(
                color = if (focused) Palette.Accent else Color.White, strokeWidth = 2.dp, modifier = Modifier.fillMaxSize(),
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            if (focused) label else "", color = Color.White, fontSize = 12.sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun SubtitleOverlay(text: String, s: AppSettings, controls: Boolean, endPad: androidx.compose.ui.unit.Dp, modifier: Modifier) {
    if (text.isBlank()) return
    val screenH = LocalConfiguration.current.screenHeightDp.dp
    val bottom = ((if (controls) 190.dp else 40.dp) + screenH * s.subLift).coerceAtLeast(6.dp)
    val size = (24f * s.subtitleScale).sp
    Box(
        modifier.fillMaxWidth().padding(start = 80.dp, end = endPad, bottom = bottom),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Text(
            text,
            color = when (s.subColor) { "yellow" -> Color(0xFFFFE14D); "cyan" -> Color(0xFF7FE7FF); else -> Color.White },
            fontSize = size,
            lineHeight = size * s.subLineSpacing,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            style = TextStyle(shadow = Shadow(Color.Black, Offset(0f, 2f), if (s.subBgOpacity < 0.3f) 10f else 2f)),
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
private fun SubtitleStylePanel(s: AppSettings, update: ((AppSettings) -> AppSettings) -> Unit) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(80); runCatching { first.requestFocus() } }
    val colors = listOf("white", "yellow", "cyan")
    val colorLabel = mapOf("white" to t("White"), "yellow" to t("Yellow"), "cyan" to t("Cyan"))
    fun trap(firstRow: Boolean = false, lastRow: Boolean = false) = Modifier.focusProperties {
        if (firstRow) up = FocusRequester.Cancel
        if (lastRow) down = FocusRequester.Cancel
    }
    SidePanel(t("Subtitle style"), width = 460.dp, subtitle = t("◀ ▶ to change")) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            OptionRow(t("Text size"), Modifier.focusRequester(first).then(trap(firstRow = true)), value = "${Math.round(s.subtitleScale * 100)}%", background = Color.Transparent,
                onAdjust = { d -> update { it.copy(subtitleScale = step(it.subtitleScale, 0.05f * d, 0.5f, 1.4f)) } })
            OptionRow(t("Background"), trap(), value = if (s.subBgOpacity <= 0f) t("Off") else "${Math.round(s.subBgOpacity * 100)}%", background = Color.Transparent,
                onAdjust = { d -> update { it.copy(subBgOpacity = step(it.subBgOpacity, 0.1f * d, 0f, 1f)) } })
            OptionRow(t("Line spacing"), trap(), value = "×%.2f".format(s.subLineSpacing), background = Color.Transparent,
                onAdjust = { d -> update { it.copy(subLineSpacing = step(it.subLineSpacing, 0.05f * d, 0.9f, 2.0f)) } })
            val liftPct = Math.round(s.subLift * 100)
            OptionRow(t("Position"), trap(), value = when { liftPct == 0 -> t("Default"); liftPct > 0 -> "↑ $liftPct%"; else -> "↓ ${-liftPct}%" }, background = Color.Transparent,
                onAdjust = { d -> update { it.copy(subLift = step(it.subLift, 0.01f * d, -0.06f, 0.5f)) } })
            OptionRow(t("Colour"), trap(lastRow = true), value = colorLabel[s.subColor] ?: t("White"), background = Color.Transparent,
                onAdjust = { d ->
                    val i = (colors.indexOf(s.subColor).coerceAtLeast(0) + d + colors.size) % colors.size
                    update { it.copy(subColor = colors[i]) }
                })
        }
    }
}

/** Seasons on top, then every episode of that season; the highlight starts on the one playing. */
@Composable
private fun EpisodesPanel(
    episodes: List<com.cinematv.app.data.model.Video>,
    currentId: String,
    progress: Map<String, com.cinematv.app.data.repo.ProgressEntry>,
    ar: Boolean,
    onPick: (String) -> Unit,
) {
    val current = episodes.firstOrNull { it.id == currentId }
    val seasons = remember(episodes) { episodes.map { it.seasonNo }.distinct().sorted() }
    var season by remember { mutableIntStateOf(current?.seasonNo ?: seasons.firstOrNull() ?: 1) }
    val list = remember(episodes, season) { episodes.filter { it.seasonNo == season } }
    val start = list.indexOfFirst { it.id == currentId }.coerceAtLeast(0)
    val listState = androidx.compose.foundation.lazy.rememberLazyListState(initialFirstVisibleItemIndex = start)
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(80); runCatching { first.requestFocus() } }
    SidePanel(t("Episodes"), width = 560.dp, subtitle = current?.let { "S${it.seasonNo}:E${it.episodeNo}" }) {
        if (seasons.size > 1) {
            androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 12.dp)) {
                items(seasons.size) { i ->
                    val sNo = seasons[i]
                    com.cinematv.app.ui.components.Chip(if (sNo == 0) t("Specials") else t("Season") + " $sNo", sNo == season,
                        Modifier.focusProperties { up = FocusRequester.Cancel }) { season = sNo }
                }
            }
        }
        LazyColumn(state = listState, verticalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
            itemsIndexed(list, key = { _, e -> e.id }) { i, ep ->
                val p = progress[ep.id]
                val source = remember { MutableInteractionSource() }
                val focused by source.collectIsFocusedAsState()
                val playing = ep.id == currentId
                Row(
                    Modifier.fillMaxWidth()
                        .then(if (i == start) Modifier.focusRequester(first) else Modifier)
                        .focusProperties {
                            left = FocusRequester.Cancel; right = FocusRequester.Cancel
                            if (i == list.lastIndex) down = FocusRequester.Cancel
                            if (i == 0 && seasons.size <= 1) up = FocusRequester.Cancel
                        }
                        .clip(Ui.ShapeM).background(if (focused) Color.White else if (playing) Palette.SurfaceHi else Color.Transparent)
                        .clickable(interactionSource = source, indication = null) { onPick(ep.id) }
                        .padding(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.width(150.dp).aspectRatio(16f / 9f).clip(Ui.ShapeS).background(Palette.Surface)) {
                        coil.compose.AsyncImage(ep.thumb ?: ep.poster, null, contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.fillMaxSize())
                        if (playing) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)), contentAlignment = Alignment.Center) {
                            Icon(Icons.Default.GraphicEq, null, tint = Color.White, modifier = Modifier.size(28.dp))
                        }
                        if (p != null && p.isInProgress) com.cinematv.app.ui.components.ProgressStrip(p.fraction, Modifier.align(Alignment.BottomStart))
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        val fg = if (focused) Color.Black else Color.White
                        Text("${t("Episode")} ${ep.episodeNo}", color = if (focused) Color.Black.copy(alpha = 0.6f) else Palette.TextDim, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Text(ep.title(ar), color = fg, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    if (p != null && p.fraction >= 0.93f)
                        Icon(Icons.Default.CheckCircle, t("Watched"), tint = if (focused) Color.Black else Palette.Accent, modifier = Modifier.padding(start = 8.dp).size(22.dp))
                }
            }
        }
    }
}

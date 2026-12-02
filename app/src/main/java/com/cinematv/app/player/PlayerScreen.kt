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
import com.cinematv.app.ui.components.TvButton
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

private enum class Menu { SUBTITLES, SUB_STYLE, QUALITY, MORE, SPEED, AUDIO }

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

    val dialog = ui.askResumeAt != null || ui.stillWatching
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
        if (menu != null || !controls || ui.loading) return@LaunchedEffect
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
                        AndroidKeyEvent.KEYCODE_DPAD_LEFT -> { vm.seekBy(-seekStep(repeat)); peekUntil = System.currentTimeMillis() + 2500; true }
                        AndroidKeyEvent.KEYCODE_DPAD_RIGHT -> { vm.seekBy(seekStep(repeat)); peekUntil = System.currentTimeMillis() + 2500; true }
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
            text = if (styling && cues.isBlank()) "This is how subtitles will look\nهكذا ستظهر الترجمة" else if (ui.subtitleIndex >= 0) cues else "",
            s = settings,
            controls = controls && menu == null,
            endPad = if (styling) 520.dp else 80.dp,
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

        ui.error?.let { err ->
            Column(
                Modifier.align(Alignment.Center).background(Color.Black.copy(alpha = 0.8f), RoundedCornerShape(16.dp)).padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(err, style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TvButton("Retry", Icons.Default.Refresh, Modifier.focusRequester(playFocus), primary = true) { vm.load(ui.video?.id ?: videoId, Start.RESUME) }
                    TvButton("Back", onClick = exit)
                }
            }
        }

        // ---------- full controls ----------
        AnimatedVisibility(controls && ui.error == null && menu == null && !dialog, enter = fadeIn(), exit = fadeOut()) {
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
        if (showSkip) {
            TvButton(
                t("Skip intro"), Icons.Default.FastForward,
                Modifier.align(Alignment.BottomEnd).padding(end = 56.dp, bottom = if (controls) 190.dp else 56.dp).focusRequester(skipFocus),
                primary = true,
            ) { vm.skipIntro() }
        }

        // ---------- next episode ----------
        if (showNext) {
            val secs = (remainingMs / 1000).coerceAtLeast(0)
            Column(
                Modifier.align(Alignment.BottomEnd).padding(end = 56.dp, bottom = if (controls) 190.dp else 56.dp)
                    .background(Color.Black.copy(alpha = 0.75f), RoundedCornerShape(14.dp)).padding(18.dp)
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

        // ---------- side menus (controls are hidden while one is open) ----------
        when (menu) {
            Menu.SUBTITLES -> SideMenu(
                title = t("Subtitles"),
                options = listOf(t("Off")) + ui.subtitles.map { it.label } + t("Subtitle style…"),
                selected = ui.subtitleIndex + 1,
                modifier = Modifier.align(Alignment.CenterEnd),
            ) { i ->
                if (i == ui.subtitles.size + 1) {
                    menu = Menu.SUB_STYLE
                } else {
                    vm.selectSubtitle(i - 1); menu = null; poke()
                }
            }
            Menu.QUALITY -> SideMenu(
                title = t("Quality"),
                options = ui.streams.map { it.label },
                selected = ui.streamIndex,
                modifier = Modifier.align(Alignment.CenterEnd),
            ) { i -> vm.switchStream(i); menu = null; poke() }
            Menu.MORE -> {
                val items = buildList {
                    add(t("Speed") + " · ${speedLabel(ui.speed)}")
                    if (ui.audioTracks.isNotEmpty()) add(t("Audio") + " · ${ui.audioTracks.getOrNull(ui.audioIndex).orEmpty()}")
                    add(t("Skip intros automatically") + " · " + (if (settings.autoSkipIntro) t("On") else t("Off")))
                }
                SideMenu(title = t("Playback"), options = items, selected = -1, modifier = Modifier.align(Alignment.CenterEnd)) { i ->
                    when {
                        i == 0 -> menu = Menu.SPEED
                        i == 1 && ui.audioTracks.isNotEmpty() -> menu = Menu.AUDIO
                        else -> vm.setAutoSkip(!settings.autoSkipIntro)   // stays open so you see it flip
                    }
                }
            }
            Menu.SPEED -> SideMenu(
                title = t("Speed"),
                options = SPEEDS.map { speedLabel(it) },
                selected = SPEEDS.indexOf(ui.speed).coerceAtLeast(0),
                modifier = Modifier.align(Alignment.CenterEnd),
            ) { i -> vm.setSpeed(SPEEDS[i]); menu = null; poke() }
            Menu.AUDIO -> SideMenu(
                title = t("Audio"),
                options = ui.audioTracks,
                selected = ui.audioIndex,
                modifier = Modifier.align(Alignment.CenterEnd),
            ) { i -> vm.selectAudio(i); menu = null; poke() }
            Menu.SUB_STYLE -> SubtitleStylePanel(settings, Modifier.align(Alignment.CenterEnd)) { t ->
                CinemaApp.instance.appScope.launch { CinemaApp.instance.stores.updateSettings(t) }
            }
            null -> Unit
        }

        // ---------- "Resume or start over?" ----------
        ui.askResumeAt?.let { at ->
            PlayerDialog(
                title = ui.title,
                subtitle = ui.subtitleLine.takeIf { it.isNotBlank() },
                primary = t("Resume from") + " ${fmt(at)}" to Icons.Default.PlayArrow,
                secondary = t("Start from the beginning") to Icons.Default.Replay,
                onPrimary = { vm.chooseStart(true) },
                onSecondary = { vm.chooseStart(false) },
            )
        }

        // ---------- "Are you still watching?" ----------
        if (ui.stillWatching) {
            PlayerDialog(
                title = t("Are you still watching?"),
                subtitle = ui.title,
                primary = t("Continue watching") to Icons.Default.PlayArrow,
                secondary = t("Stop") to Icons.Default.Close,
                onPrimary = { vm.stillHere() },
                onSecondary = exit,
            )
        }
    }
}

@Composable
private fun PlayerDialog(
    title: String,
    subtitle: String?,
    primary: Pair<String, ImageVector>,
    secondary: Pair<String, ImageVector>,
    onPrimary: () -> Unit,
    onSecondary: () -> Unit,
) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(80); runCatching { first.requestFocus() } }
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.75f)), contentAlignment = Alignment.Center) {
        Column(
            Modifier.widthIn(min = 420.dp).background(Palette.Surface, RoundedCornerShape(18.dp)).padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(title, style = MaterialTheme.typography.headlineSmall, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
            subtitle?.let { Text(it, style = MaterialTheme.typography.bodyLarge, maxLines = 1) }
            Spacer(Modifier.height(24.dp))
            Column(verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                TvButton(
                    primary.first, primary.second,
                    Modifier.focusRequester(first).focusProperties { up = FocusRequester.Cancel; left = FocusRequester.Cancel; right = FocusRequester.Cancel },
                    primary = true, onClick = onPrimary,
                )
                TvButton(
                    secondary.first, secondary.second,
                    Modifier.focusProperties { down = FocusRequester.Cancel; left = FocusRequester.Cancel; right = FocusRequester.Cancel },
                    onClick = onSecondary,
                )
            }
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
private fun SideMenu(title: String, options: List<String>, selected: Int, modifier: Modifier, onPick: (Int) -> Unit) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(50); runCatching { first.requestFocus() } }
    Column(
        modifier.fillMaxHeight().width(380.dp).background(Color(0xF0101014)).padding(28.dp)
    ) {
        Text(title, style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(16.dp))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            itemsIndexed(options) { i, label ->
                val source = remember { MutableInteractionSource() }
                val focused by source.collectIsFocusedAsState()
                var m = Modifier.fillMaxWidth()
                if (i == selected.coerceIn(0, (options.size - 1).coerceAtLeast(0))) m = m.focusRequester(first)
                // keep focus inside the panel: Back closes it
                m = m.focusProperties {
                    left = FocusRequester.Cancel; right = FocusRequester.Cancel
                    if (i == 0) up = FocusRequester.Cancel
                    if (i == options.lastIndex) down = FocusRequester.Cancel
                }
                Row(
                    m.clip(RoundedCornerShape(10.dp))
                        .background(if (focused) Color.White else Color.Transparent)
                        .clickable(interactionSource = source, indication = null) { onPick(i) }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(24.dp)) {
                        if (i == selected) Icon(Icons.Default.Check, null, tint = if (focused) Color.Black else Palette.Accent)
                    }
                    Spacer(Modifier.width(12.dp))
                    Text(label, color = if (focused) Color.Black else Color.White, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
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

/** One focusable row: label on the left, value with − / + (or option chips) on the right. */
@Composable
private fun StepperRow(
    title: String,
    value: String,
    first: Boolean,
    last: Boolean,
    firstFocus: FocusRequester?,
    onMinus: () -> Unit,
    onPlus: () -> Unit,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(t(title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        var mMinus: Modifier = Modifier
        if (firstFocus != null) mMinus = mMinus.focusRequester(firstFocus)
        mMinus = mMinus.focusProperties {
            left = FocusRequester.Cancel
            if (first) up = FocusRequester.Cancel
            if (last) down = FocusRequester.Cancel
        }
        com.cinematv.app.ui.components.RoundIconButton(Icons.Default.Remove, "Less", mMinus, onClick = onMinus)
        Text(
            value, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center, modifier = Modifier.width(92.dp),
        )
        com.cinematv.app.ui.components.RoundIconButton(
            Icons.Default.Add, "More",
            Modifier.focusProperties {
                right = FocusRequester.Cancel
                if (first) up = FocusRequester.Cancel
                if (last) down = FocusRequester.Cancel
            },
            onClick = onPlus,
        )
    }
}

private fun step(v: Float, delta: Float, min: Float, max: Float): Float =
    (Math.round((v + delta) * 100f) / 100f).coerceIn(min, max)

@Composable
private fun SubtitleStylePanel(s: AppSettings, modifier: Modifier, update: ((AppSettings) -> AppSettings) -> Unit) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(80); runCatching { first.requestFocus() } }
    val colors = listOf("white" to "White", "yellow" to "Yellow", "cyan" to "Cyan")
    Column(
        modifier.fillMaxHeight().width(500.dp).background(Color(0xF2101014))
            .verticalScroll(rememberScrollState()).padding(horizontal = 28.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(t("Subtitle style"), style = MaterialTheme.typography.headlineSmall)
        StepperRow("Text size", "${Math.round(s.subtitleScale * 100)}%", first = true, last = false, firstFocus = first,
            onMinus = { update { it.copy(subtitleScale = step(it.subtitleScale, -0.05f, 0.5f, 1.4f)) } },
            onPlus = { update { it.copy(subtitleScale = step(it.subtitleScale, 0.05f, 0.5f, 1.4f)) } })
        StepperRow("Background", if (s.subBgOpacity <= 0f) t("Off") else "${Math.round(s.subBgOpacity * 100)}%", first = false, last = false, firstFocus = null,
            onMinus = { update { it.copy(subBgOpacity = step(it.subBgOpacity, -0.1f, 0f, 1f)) } },
            onPlus = { update { it.copy(subBgOpacity = step(it.subBgOpacity, 0.1f, 0f, 1f)) } })
        StepperRow("Line spacing", "×%.2f".format(s.subLineSpacing), first = false, last = false, firstFocus = null,
            onMinus = { update { it.copy(subLineSpacing = step(it.subLineSpacing, -0.05f, 0.9f, 2.0f)) } },
            onPlus = { update { it.copy(subLineSpacing = step(it.subLineSpacing, 0.05f, 0.9f, 2.0f)) } })
        val liftPct = Math.round(s.subLift * 100)
        StepperRow("Position", when { liftPct == 0 -> t("Default"); liftPct > 0 -> "↑ $liftPct%"; else -> "↓ ${-liftPct}%" },
            first = false, last = false, firstFocus = null,
            onMinus = { update { it.copy(subLift = step(it.subLift, -0.01f, -0.06f, 0.5f)) } },
            onPlus = { update { it.copy(subLift = step(it.subLift, 0.01f, -0.06f, 0.5f)) } })
        ChipRow("Colour", colors, s.subColor, last = true) { k -> update { it.copy(subColor = k) } }
    }
}

@Composable
private fun ChipRow(
    title: String,
    options: List<Pair<String, String>>,
    selected: String,
    last: Boolean,
    onPick: (String) -> Unit,
) {
    Column {
        Text(t(title), style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEachIndexed { i, (key, label) ->
                val m = Modifier.focusProperties {
                    if (i == 0) left = FocusRequester.Cancel
                    if (i == options.lastIndex) right = FocusRequester.Cancel
                    if (last) down = FocusRequester.Cancel
                }
                com.cinematv.app.ui.components.Chip(t(label), key == selected, m) { onPick(key) }
            }
        }
    }
}

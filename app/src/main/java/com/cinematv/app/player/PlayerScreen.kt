@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.cinematv.app.player

import android.graphics.Typeface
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

private enum class Menu { SUBTITLES, QUALITY }

@Composable
fun PlayerScreen(videoId: String, startMs: Long, exit: () -> Unit) {
    val vm: PlayerViewModel = viewModel(key = "player_$videoId") { PlayerViewModel(videoId, startMs) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val settings by CinemaApp.instance.stores.settings.collectAsStateWithLifecycle(AppSettings())

    var controls by remember { mutableStateOf(true) }
    var lastPoke by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var peekUntil by remember { mutableLongStateOf(0L) }
    var menu by remember { mutableStateOf<Menu?>(null) }
    val now = remember { mutableLongStateOf(System.currentTimeMillis()) }

    val rootFocus = remember { FocusRequester() }
    val playFocus = remember { FocusRequester() }
    val skipFocus = remember { FocusRequester() }
    val nextFocus = remember { FocusRequester() }

    fun poke() { controls = true; lastPoke = System.currentTimeMillis() }

    val remainingMs = (ui.durationMs - ui.positionMs).coerceAtLeast(0)
    val showNext = ui.next != null && ui.durationMs > 0 && (remainingMs <= 25_000 || ui.ended) && !ui.loading
    val showSkip = ui.skipRange != null && menu == null && !showNext && ui.error == null && !ui.loading

    // clock for "peek" seek bar
    LaunchedEffect(Unit) { while (true) { now.longValue = System.currentTimeMillis(); delay(250) } }

    // auto-hide controls
    LaunchedEffect(controls, lastPoke, ui.isPlaying, menu) {
        if (controls && ui.isPlaying && menu == null) { delay(5_000); controls = false }
    }

    // focus management
    LaunchedEffect(controls, menu, showSkip, showNext, ui.loading) {
        if (menu != null) return@LaunchedEffect
        delay(50)
        runCatching {
            when {
                controls && !ui.loading -> playFocus.requestFocus()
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
            menu != null -> menu = null
            controls && ui.isPlaying -> controls = false
            else -> exit()
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(rootFocus)
            .focusable()
            .onKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onKeyEvent false
                val repeat = e.nativeKeyEvent.repeatCount
                when (e.nativeKeyEvent.keyCode) {
                    AndroidKeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, AndroidKeyEvent.KEYCODE_MEDIA_PLAY, AndroidKeyEvent.KEYCODE_MEDIA_PAUSE -> {
                        vm.togglePlay(); poke(); true
                    }
                    AndroidKeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> { vm.seekBy(30_000); peekUntil = System.currentTimeMillis() + 2500; true }
                    AndroidKeyEvent.KEYCODE_MEDIA_REWIND -> { vm.seekBy(-30_000); peekUntil = System.currentTimeMillis() + 2500; true }
                    AndroidKeyEvent.KEYCODE_MEDIA_NEXT -> { vm.playNext(); true }
                    else -> if (!controls && menu == null) when (e.nativeKeyEvent.keyCode) {
                        AndroidKeyEvent.KEYCODE_DPAD_CENTER, AndroidKeyEvent.KEYCODE_ENTER, AndroidKeyEvent.KEYCODE_NUMPAD_ENTER -> {
                            vm.togglePlay(); poke(); true
                        }
                        AndroidKeyEvent.KEYCODE_DPAD_LEFT -> { vm.seekBy(-seekStep(repeat)); peekUntil = System.currentTimeMillis() + 2500; true }
                        AndroidKeyEvent.KEYCODE_DPAD_RIGHT -> { vm.seekBy(seekStep(repeat)); peekUntil = System.currentTimeMillis() + 2500; true }
                        AndroidKeyEvent.KEYCODE_DPAD_UP, AndroidKeyEvent.KEYCODE_DPAD_DOWN -> { poke(); true }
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
                    keepScreenOn = true
                    isFocusable = false
                    descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
                    setShutterBackgroundColor(android.graphics.Color.BLACK)
                    player = vm.player
                }
            },
            update = { view ->
                view.subtitleView?.apply {
                    setApplyEmbeddedStyles(false)
                    setStyle(
                        CaptionStyleCompat(
                            android.graphics.Color.WHITE, android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT,
                            CaptionStyleCompat.EDGE_TYPE_OUTLINE, android.graphics.Color.BLACK, Typeface.DEFAULT_BOLD,
                        )
                    )
                    setFractionalTextSize(SubtitleView.DEFAULT_TEXT_SIZE_FRACTION * 1.1f * settings.subtitleScale)
                    setBottomPaddingFraction(if (controls) 0.24f else 0.07f)
                }
            },
            onRelease = { it.player = null },
            modifier = Modifier.fillMaxSize(),
        )

        if (ui.loading || (ui.buffering && !ui.ended)) {
            CircularProgressIndicator(color = Palette.Accent, modifier = Modifier.align(Alignment.Center).size(56.dp))
        }

        ui.error?.let { err ->
            Column(
                Modifier.align(Alignment.Center).background(Color.Black.copy(alpha = 0.8f), RoundedCornerShape(16.dp)).padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(err, style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TvButton("Retry", Icons.Default.Refresh, Modifier.focusRequester(playFocus), primary = true) { vm.load(ui.video?.id ?: videoId, -1) }
                    TvButton("Back", onClick = exit)
                }
            }
        }

        // ---------- full controls ----------
        AnimatedVisibility(controls && ui.error == null, enter = fadeIn(), exit = fadeOut()) {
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
                        onClick = { vm.togglePlay(); lastPoke = System.currentTimeMillis() },
                    )
                    Spacer(Modifier.height(18.dp))
                    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        ControlButton(
                            if (ui.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            if (ui.isPlaying) "Pause" else "Play", Modifier.focusRequester(playFocus),
                        ) { vm.togglePlay(); lastPoke = System.currentTimeMillis() }
                        ControlButton(Icons.Default.Replay10, "Back 10s") { vm.seekBy(-10_000); lastPoke = System.currentTimeMillis() }
                        ControlButton(Icons.Default.Forward10, "Forward 10s") { vm.seekBy(10_000); lastPoke = System.currentTimeMillis() }
                        if (ui.subtitles.isNotEmpty())
                            ControlButton(if (ui.subtitleIndex >= 0) Icons.Default.ClosedCaption else Icons.Default.ClosedCaptionDisabled, "Subtitles") { menu = Menu.SUBTITLES }
                        if (ui.streams.size > 1)
                            ControlButton(Icons.Default.HighQuality, "Quality · ${ui.streams.getOrNull(ui.streamIndex)?.label.orEmpty()}") { menu = Menu.QUALITY }
                        if (ui.next != null)
                            ControlButton(Icons.Default.SkipNext, "Next episode") { vm.playNext() }
                    }
                }
            }
        }

        // ---------- seek "peek" when controls are hidden ----------
        if (!controls && now.longValue < peekUntil && ui.durationMs > 0) {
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
                "Skip intro", Icons.Default.FastForward,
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
                Text("Up next", style = MaterialTheme.typography.labelMedium)
                Text(
                    ui.next?.let { "S${it.seasonNo}:E${it.episodeNo}" }.orEmpty(),
                    style = MaterialTheme.typography.titleMedium,
                )
                Spacer(Modifier.height(10.dp))
                TvButton(
                    if (settings.autoplayNext && !ui.ended) "Next episode in ${secs}s" else "Play next episode",
                    Icons.Default.SkipNext, Modifier.focusRequester(nextFocus), primary = true,
                ) { vm.playNext() }
            }
        }

        // ---------- side menus ----------
        menu?.let { m ->
            val options: List<String>
            val selected: Int
            when (m) {
                Menu.SUBTITLES -> { options = listOf("Off") + ui.subtitles.map { it.name }; selected = ui.subtitleIndex + 1 }
                Menu.QUALITY -> { options = ui.streams.map { it.label }; selected = ui.streamIndex }
            }
            SideMenu(
                title = if (m == Menu.SUBTITLES) "Subtitles" else "Quality",
                options = options, selected = selected,
                modifier = Modifier.align(Alignment.CenterEnd),
            ) { i ->
                when (m) {
                    Menu.SUBTITLES -> vm.selectSubtitle(i - 1)
                    Menu.QUALITY -> vm.switchStream(i)
                }
                menu = null
                poke()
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
private fun ControlButton(icon: ImageVector, label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(96.dp)) {
        Box(
            modifier
                .size(54.dp)
                .clip(CircleShape)
                .background(if (focused) Color.White else Color.White.copy(alpha = 0.12f))
                .clickable(interactionSource = source, indication = null, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, label, tint = if (focused) Color.Black else Color.White, modifier = Modifier.size(30.dp))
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

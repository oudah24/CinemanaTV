@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@file:kotlin.OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class, androidx.compose.animation.ExperimentalAnimationApi::class)

package com.cinematv.app.player

import com.cinematv.app.ui.t
import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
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
import com.cinematv.app.ui.components.*
import com.cinematv.app.ui.theme.Motion
import com.cinematv.app.ui.theme.Ui
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import com.cinematv.app.ui.theme.C as Palette
import kotlinx.coroutines.delay
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.draw.drawBehind
import androidx.compose.material.icons.outlined.ClosedCaption
import androidx.compose.material.icons.outlined.ClosedCaptionDisabled
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.ui.layout.layout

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
        val endsAt = tick.let { endsAtMs(com.cinematv.app.ui.components.WallClock.now(), ui.positionMs, ui.durationMs, ui.speed) }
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

/** Holding left/right accelerates seeking: 10s → 20s → 30s → 60s. */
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

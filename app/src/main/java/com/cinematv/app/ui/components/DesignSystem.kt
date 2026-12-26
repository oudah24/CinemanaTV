@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.cinematv.app.ui.components

import com.cinematv.app.ui.theme.linesFor
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.animation.animateContentSize
import androidx.compose.ui.layout.layout
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.cinematv.app.ui.theme.C
import com.cinematv.app.ui.theme.Motion
import com.cinematv.app.ui.theme.Txt
import com.cinematv.app.ui.theme.Ui
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/*
 * The shared building blocks. Every list of options, side panel, switch, pop-up and empty screen in
 * the app (Settings, the player, filters, quick options) is drawn with these, so they all look and
 * behave the same:
 *  - a list is plain lines of words with a thin line between them, a small icon at the start of each,
 *    and its value, switch, ✓ or › at the far end (no filled blocks);
 *  - the highlighted line (and every other highlighted thing) is a white rounded pill with dark words;
 *  - ‹ value › choices line up one under the other, the value in the same width on every line;
 *  - the accent colour only says "on" (switches) and "how far" (bars), never "highlighted";
 *  - every side panel has the same width, about a third of the screen.
 */

/**
 * What opened the side panel / pop-up that's showing, so the highlight goes back to it when it
 * closes, even if the page behind is still reloading (it keeps trying for a moment).
 */
object PanelFocus {
    var opener: FocusRequester? = null
        private set
    private var openerFocused: (() -> Boolean)? = null
    /** What opened it is a card on the right half of the screen (its quick options then open on the left). */
    var openerOnRight = false
        private set
    fun set(requester: FocusRequester, onRight: Boolean = false, isFocused: () -> Boolean) {
        opener = requester; openerFocused = isFocused; openerOnRight = onRight
    }
    /** At once (before the panel closes), so the highlight is never left without a place. */
    fun giveBack() { runCatching { opener?.requestFocus() } }
    /** A new window: the last one's opener (a part of a closed window) let go ([UiSession]). */
    internal fun reset() { opener = null; openerFocused = null; openerOnRight = false }
    suspend fun restore() {
        repeat(20) { i ->
            delay(if (i == 0) 60 else 80)
            runCatching { opener?.requestFocus() }
            delay(16)
            if (openerFocused?.invoke() != false) return
        }
    }
}

/**
 * The ‹ value › lines of one list (a Settings page, a panel) share one width for their values, the
 * widest any of them can show, so their arrows line up one under the other. Provided by the list
 * ([PickerColumn]); a line outside one uses its own values' width.
 */
class PickerWidth {
    var px by mutableIntStateOf(0)
        private set
    fun report(w: Int) { if (w > px) px = w }
}

val LocalPickerWidth = staticCompositionLocalOf<PickerWidth?> { null }

/** Lines inside share one width for their ‹ value › (see [PickerWidth]). */
@Composable
fun PickerColumn(content: @Composable () -> Unit) {
    val w = remember { PickerWidth() }
    CompositionLocalProvider(LocalPickerWidth provides w, content = content)
}

/**
 * One line of a list: a small icon, the name (and a grey line under it when it needs explaining), and
 * at the far end the value, a switch, a ✓ or a ›. With [onAdjust], ◀ / ▶ on the highlighted line change
 * the value (‹ value ›); [values]: every value it can show, so the arrows stay put whatever is chosen.
 * Lines are plain, with a thin line between them ([divider]); the highlighted one is a white pill: the list's one
 * pill sliding from line to line when the list shares one ([LocalGlide]: its words and icons turn dark where it
 * lies, the switch keeps its colours), else the line's own.
 */
@Composable
fun OptionRow(
    label: String,
    modifier: Modifier = Modifier,
    value: String? = null,
    sub: String? = null,
    switch: Boolean? = null,
    checked: Boolean = false,
    chevron: Boolean = false,
    icon: ImageVector? = null,
    divider: Boolean = true,
    opensPanel: Boolean = true,              // false: choosing it closes its panel (it never becomes the panel's opener)
    values: List<String> = emptyList(),
    onAdjust: ((Int) -> Unit)? = null,
    onClick: (() -> Unit)? = null,
) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val self = remember { FocusRequester() }
    // the list's sliding highlight (null: this line draws its own)
    val glide = LocalGlide.current
    val glideKey = remember { Any() }
    val lit = focused && glide == null           // (highlighted, with its own pill)
    val bg by animateColorAsState(if (lit) Color.White else Color.Transparent, tween(Motion.HIGHLIGHT_MS), label = "rowBg")
    val fg = if (lit) Color.Black else C.Text
    val dim = if (lit) Color.Black.copy(alpha = 0.65f) else C.TextDim
    val ink = if (glide == null) Modifier else Modifier.glideInk(glide)
    val interactive = onClick != null || onAdjust != null
    // a ‹ value › line keeps ◀ ▶ while highlighted in a side panel (see PanelArrows)
    val arrows = if (onAdjust != null) LocalPanelArrows.current else null
    if (arrows != null) DisposableEffect(arrows) { onDispose { if (arrows.takenBy === glideKey) arrows.takenBy = null } }
    Row(
        modifier.fillMaxWidth()
            // the thin line under it: never on the highlight's edge. It gives way where the list's highlight covers it
            // or comes within a few dp of it (the line above the highlighted one lay along the pill's top, like a
            // shadow: the owner, 24 Dec), fading as the highlight slides near; a line with its own highlight hides it.
            .then(if (!divider) Modifier else Modifier.drawBehind {
                val near = if (glide != null) glide.nearLine(glideKey, size.height, 8.dp.toPx()) ?: (if (focused) 1f else 0f)
                    else if (focused) 1f else 0f
                if (near < 0.99f) {
                    val inset = 16.dp.toPx()
                    drawRect(Ui.Divider.copy(alpha = Ui.Divider.alpha * (1f - near)), topLeft = androidx.compose.ui.geometry.Offset(inset, size.height - 1.dp.toPx()),
                        size = androidx.compose.ui.geometry.Size(size.width - 2 * inset, 1.dp.toPx()))
                }
            })
            .clip(Ui.ShapeM).drawBehind { drawRect(bg) }
            .then(if (glide != null && interactive) Modifier.glideSpot(glide, glideKey) else Modifier)
            .then(
                if (!interactive) Modifier
                else Modifier
                    .focusRequester(self)
                    .then(
                        if (onAdjust == null) Modifier else Modifier.onFocusChanged { s ->
                            if (arrows != null) { if (s.isFocused) arrows.takenBy = glideKey else if (arrows.takenBy === glideKey) arrows.takenBy = null }
                        }.onKeyEvent { e ->
                            if (e.type != KeyEventType.KeyDown) return@onKeyEvent false
                            when (e.nativeKeyEvent.keyCode) {
                                android.view.KeyEvent.KEYCODE_DPAD_LEFT -> { onAdjust(-1); true }
                                android.view.KeyEvent.KEYCODE_DPAD_RIGHT -> { onAdjust(1); true }
                                else -> false
                            }
                        }
                    )
                    .pageSpot().clickable(interactionSource = source, indication = null) {
                        if (opensPanel) PanelFocus.set(self) { focused }
                        if (onClick != null) onClick() else onAdjust?.invoke(1)
                    }
            )
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
      // (the words and icons, dark under the list's highlight; the switch after them keeps its colours)
      Row(Modifier.weight(1f).then(ink), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) {
            Icon(icon, null, tint = if (lit) Color.Black else C.TextDim, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(14.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(label, color = fg, style = Txt.listLine, maxLines = 1, overflow = TextOverflow.Ellipsis)
            sub?.let { Text(it, color = dim, style = Txt.listNote.linesFor(it), maxLines = 2, overflow = TextOverflow.Ellipsis) }
        }
        if (onAdjust != null) {
            // ‹ value › always reads left-to-right, matching the ◀ ▶ keys (also in Arabic); the value has the
            // list's one width, so the arrows of every line sit one under the other
            val measurer = androidx.compose.ui.text.rememberTextMeasurer()
            val style = Txt.listValue
            val key = values.joinToString("\u0000") + "\u0000" + value.orEmpty()
            val own = remember(key) { (values + listOfNotNull(value)).maxOfOrNull { measurer.measure(it, style, maxLines = 1).size.width } ?: 0 }
            val shared = LocalPickerWidth.current
            SideEffect { shared?.report(own) }
            val widthPx = maxOf(own, shared?.px ?: 0)
            val width = with(androidx.compose.ui.platform.LocalDensity.current) { widthPx.toDp() + 4.dp }
            CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.ChevronLeft, null, tint = if (lit) Color.Black else C.TextFaint, modifier = Modifier.size(20.dp))
                    Text(value.orEmpty(), color = fg, style = style, textAlign = TextAlign.Center, maxLines = 1, modifier = Modifier.width(width))
                    Icon(Icons.Default.ChevronRight, null, tint = if (lit) Color.Black else C.TextFaint, modifier = Modifier.size(20.dp))
                }
            }
        } else if (value != null) {
            Spacer(Modifier.width(12.dp))
            Text(value, color = dim, style = Txt.listValue, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 240.dp))
        }
      }
        if (switch != null) { Spacer(Modifier.width(12.dp)); ToggleSwitch(switch, focused) }
        if (checked || chevron) Row(ink, verticalAlignment = Alignment.CenterVertically) {
            if (checked) Icon(Icons.Default.Check, null, tint = if (lit) Color.Black else Color.White, modifier = Modifier.padding(start = 10.dp).size(22.dp))
            if (chevron) Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = dim, modifier = Modifier.padding(start = 6.dp).size(22.dp))
        }
    }
}

/** On / off. On: the accent colour (the one place it means "on"). */
@Composable
fun ToggleSwitch(on: Boolean, focused: Boolean = false) {
    val track by animateColorAsState(
        if (on) C.Accent else if (focused) Color.Black.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.2f), tween(160), label = "track",
    )
    val offset by animateDpAsState(if (on) 20.dp else 0.dp, tween(160), label = "knob")
    Box(Modifier.width(46.dp).height(26.dp).clip(Ui.Pill).drawBehind { drawRect(track) }.padding(3.dp)) {
        Box(Modifier.offset { androidx.compose.ui.unit.IntOffset(offset.roundToPx(), 0) }.size(20.dp).clip(Ui.Pill).background(Color.White))
    }
}

/** A list of choices, shown in a side panel. */
class Picker(
    val title: String,
    val options: List<Pair<String, String>>,   // value -> label
    val selected: String,
    val onPick: (String) -> Unit,
)

/**
 * Which side of the screen the side panels inside sit on: false = the end (right; left in Arabic), as
 * everywhere; true = the start, for a panel opened by a button on that side (the player's Subtitles,
 * Quality and More).
 */
val LocalPanelAtStart = staticCompositionLocalOf { false }

/**
 * Gives [target] the highlight once it can take it: asked again every few frames until [has] says it is there, for about
 * a second. A single early try could come before the panel's list was laid out (a slow TV, a busy moment) and leave a
 * panel open with nothing highlighted. Once the highlight is inside ([has]: anywhere in the panel), it's never moved.
 */
suspend fun giveHighlight(target: FocusRequester, has: () -> Boolean) {
    repeat(14) { i ->
        delay(if (i == 0) 50L else 70L)
        if (has()) return
        runCatching { target.requestFocus() }
    }
}

/**
 * Side panel shell: slides in from the screen's edge (the end, or the start: [LocalPanelAtStart]), floating
 * clear of the edges with rounded corners ([Ui.PanelInset], [Ui.PanelShape]), solid dark, its title on top (and a grey line under it when it helps). Every panel has the same width
 * ([Ui.Panel]). Its ‹ value › lines line up (see [PickerColumn]).
 * [onDismiss]: the arrow pointing away from the panel (into the screen) closes it like Back.
 * [first]: the line that gets the highlight when the panel opens (see [giveHighlight]).
 */
/**
 * The line of a side panel that keeps ◀ ▶ for itself now (a ‹ value › line, highlighted): there the panel's arrow
 * pointing away changes the value instead of closing the panel (see [SidePanel], [OptionRow]).
 */
class PanelArrows { internal var takenBy: Any? = null }
val LocalPanelArrows = androidx.compose.runtime.staticCompositionLocalOf<PanelArrows?> { null }

@Composable
fun SidePanel(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    onDismiss: (() -> Unit)? = null,
    first: FocusRequester? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    // (kept per first line: a panel showing new lines in the same place hands the highlight to them)
    var inside by remember(first) { mutableStateOf(false) }
    if (first != null) LaunchedEffect(first) { giveHighlight(first) { inside } }
    val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
    // a panel at the screen's right: ◀ leads away from it; at its left: ▶
    val onRight = rtl == LocalPanelAtStart.current
    val away = if (onRight) android.view.KeyEvent.KEYCODE_DPAD_LEFT else android.view.KeyEvent.KEYCODE_DPAD_RIGHT
    val dismiss by rememberUpdatedState(onDismiss)
    val arrows = remember { PanelArrows() }
    Column(
        modifier
            .onPreviewKeyEvent { e ->
                val close = dismiss
                if (close != null && arrows.takenBy == null && e.type == androidx.compose.ui.input.key.KeyEventType.KeyDown && e.nativeKeyEvent.keyCode == away) {
                    if (e.nativeKeyEvent.repeatCount == 0) close()
                    true
                } else false
            }
            .onFocusChanged { inside = it.hasFocus }
            .padding(Ui.PanelInset)
            // as wide as its lines need (Ui.PanelMin…PanelMax); when they change, it stretches to its new width
            // keeping its rounded corners, its outer edge where it is
            .clip(Ui.PanelShape).background(Ui.PanelBg).panelEdge(Ui.PanelShape)
            .animateContentSize(tween(Motion.IN_MS), alignment = if (onRight) AbsoluteAlignment.TopRight else AbsoluteAlignment.TopLeft)
            .fitPanelWidth()
            .fillMaxHeight().padding(horizontal = 16.dp, vertical = 24.dp)
    ) {
        Text(title, style = Txt.panelTitle, modifier = Modifier.padding(horizontal = 16.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
        subtitle?.let {
            Text(it, style = Txt.listNote.linesFor(it), color = C.TextDim, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp))
        }
        Spacer(Modifier.height(16.dp))
        // (one white highlight slides from line to line: GlideHighlight; a list inside with its own takes over)
        val glide = rememberGlideHighlight(Ui.RadiusM)
        PickerColumn {
            CompositionLocalProvider(LocalGlide provides glide, LocalPanelArrows provides arrows) { Column(Modifier.glideGroup(glide), content = content) }
        }
    }
}

/**
 * A side panel's width: what its lines need to show in full (the widest, as each says: [IntrinsicSize]-style),
 * between [Ui.PanelMin] and [Ui.PanelMax]. A long list can't be asked line by line: it says what it needs itself
 * ([WantsWidth]); anything else that can't say gives the panel [Ui.Panel].
 */
private fun Modifier.fitPanelWidth(): Modifier = layout { measurable, constraints ->
    val natural = try {
        measurable.maxIntrinsicWidth(constraints.maxHeight)
    } catch (e: IllegalStateException) {
        Ui.Panel.roundToPx()
    }
    val w = natural.coerceIn(Ui.PanelMin.roundToPx(), Ui.PanelMax.roundToPx()).coerceIn(constraints.minWidth, constraints.maxWidth)
    val p = measurable.measure(constraints.copy(minWidth = w, maxWidth = w))
    layout(p.width, p.height) { p.place(0, 0) }
}

/**
 * [content] (a lazy list, which can't be asked how wide its lines are) needs [widthPx] to show them in full: what a
 * side panel asks of it (see [SidePanel]). Measured as it is otherwise.
 */
@Composable
fun WantsWidth(widthPx: Int, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val policy = remember(widthPx) { WantsWidthPolicy(widthPx) }
    androidx.compose.ui.layout.Layout(content, modifier, policy)
}

@Composable
fun WantsWidth(width: Dp, modifier: Modifier = Modifier, content: @Composable () -> Unit) =
    WantsWidth(with(androidx.compose.ui.platform.LocalDensity.current) { width.roundToPx() }, modifier, content)

private class WantsWidthPolicy(private val px: Int) : androidx.compose.ui.layout.MeasurePolicy {
    override fun androidx.compose.ui.layout.MeasureScope.measure(
        measurables: List<androidx.compose.ui.layout.Measurable>, constraints: androidx.compose.ui.unit.Constraints,
    ): androidx.compose.ui.layout.MeasureResult {
        val placed = measurables.map { it.measure(constraints) }
        val w = (placed.maxOfOrNull { it.width } ?: 0).coerceIn(constraints.minWidth, constraints.maxWidth)
        val h = (placed.maxOfOrNull { it.height } ?: 0).coerceIn(constraints.minHeight, constraints.maxHeight)
        return layout(w, h) { placed.forEach { it.place(0, 0) } }
    }
    // (a list's height is whatever it's given: it never asks for any)
    override fun androidx.compose.ui.layout.IntrinsicMeasureScope.minIntrinsicWidth(measurables: List<androidx.compose.ui.layout.IntrinsicMeasurable>, height: Int) = px
    override fun androidx.compose.ui.layout.IntrinsicMeasureScope.maxIntrinsicWidth(measurables: List<androidx.compose.ui.layout.IntrinsicMeasurable>, height: Int) = px
    override fun androidx.compose.ui.layout.IntrinsicMeasureScope.minIntrinsicHeight(measurables: List<androidx.compose.ui.layout.IntrinsicMeasurable>, width: Int) = 0
    override fun androidx.compose.ui.layout.IntrinsicMeasureScope.maxIntrinsicHeight(measurables: List<androidx.compose.ui.layout.IntrinsicMeasurable>, width: Int) = 0
}

/**
 * Keeps the highlighted row near the middle of a panel list (the list moves under it, like Fire TV's
 * own settings), quickly enough to keep up when a button is held. Lists stop exactly at their ends.
 */
object CenterPivot : GlidingSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float =
        offset - (containerSize - size) / 2f
}

/**
 * The toolkit's own way of bringing the highlight into view, with the rows' glide instead of its own
 * quicker, stiffer one. Given to the whole app (MainActivity), so every list and page that has no way
 * of its own (Settings' options, pop-ups…) moves like Home's rows.
 */
class GlideInView(private val base: androidx.compose.foundation.gestures.BringIntoViewSpec) : GlidingSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float =
        base.calculateScrollDistance(offset, size, containerSize)
}

/**
 * Soft fade at the top and bottom of a scrolling list ([scroll]) instead of rows being cut in half: only at an edge
 * where more of it is hidden. Drawn as a gradient in the panel's own colour on top of the list (no extra off-screen
 * layer: cheap on Fire TV). (Until 1.64 both edges were always faded, and a list's first and last lines, whose white
 * highlight sits within the fade, showed it greyed at its top or bottom: the owner, 24 Dec, "inner shadow".)
 */
fun Modifier.fadeEdges(scroll: androidx.compose.foundation.gestures.ScrollableState, edge: Dp = 26.dp, color: Color = Ui.PanelBg): Modifier = this
    .drawWithContent {
        drawContent()
        val h = edge.toPx().coerceAtMost(size.height * 0.3f)
        if (scroll.canScrollBackward) drawRect(
            androidx.compose.ui.graphics.Brush.verticalGradient(listOf(color, Color.Transparent), startY = 0f, endY = h),
            size = androidx.compose.ui.geometry.Size(size.width, h),
        )
        if (scroll.canScrollForward) drawRect(
            androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color.Transparent, color), startY = size.height - h, endY = size.height),
            topLeft = androidx.compose.ui.geometry.Offset(0f, size.height - h),
            size = androidx.compose.ui.geometry.Size(size.width, h),
        )
    }

/** A floating panel's hairline of light ([Ui.PanelEdge]) around [shape]. */
fun Modifier.panelEdge(shape: androidx.compose.ui.graphics.Shape): Modifier = this.border(1.dp, Ui.PanelEdge, shape)

/**
 * Choices with a ✓ on the current one. The highlight starts on the current choice, stays near the
 * middle while scrolling, and stays inside the list (Back closes the panel). [extra] rows
 * (e.g. "Subtitle style ›") follow the choices.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun ChoiceList(
    options: List<Pair<String, String>>,
    selected: String?,
    onPick: (String) -> Unit,
    extra: List<Pair<String, () -> Unit>> = emptyList(),
    extraIcon: ImageVector? = null,
) {
    val first = remember { FocusRequester() }
    val total = options.size + extra.size
    val start = options.indexOfFirst { it.first == selected }.coerceAtLeast(0)
    val state = androidx.compose.foundation.lazy.rememberLazyListState(initialFirstVisibleItemIndex = (start - 3).coerceAtLeast(0))
    var inside by remember { mutableStateOf(false) }
    LaunchedEffect(options, selected) { giveHighlight(first) { inside } }
    fun trap(i: Int) = Modifier.focusProperties {
        left = FocusRequester.Cancel; right = FocusRequester.Cancel
        if (i == 0) up = FocusRequester.Cancel
        if (i == total - 1) down = FocusRequester.Cancel
    }
    // (one white highlight slides from line to line, drawn again as the list scrolls under it)
    val glide = rememberGlideHighlight(Ui.RadiusM)
    SideEffect { glide.follow = { state.firstVisibleItemIndex; state.firstVisibleItemScrollOffset } }
    // how wide its lines are in full (as OptionRow lays them out: its padding, the name, the ✓; a ›, and its icon)
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    val density = androidx.compose.ui.platform.LocalDensity.current
    val linesPx = remember(options, extra, extraIcon, density) {
        fun name(s: String) = measurer.measure(s, Txt.listLine, maxLines = 1).size.width
        with(density) {
            val choices = (options.maxOfOrNull { name(it.second) } ?: 0) + (16 + 16 + 10 + 22).dp.roundToPx()
            val more = if (extra.isEmpty()) 0 else extra.maxOf { name(it.first) } + (16 + 16 + 6 + 22).dp.roundToPx() +
                (if (extraIcon != null) (20 + 14).dp.roundToPx() else 0)
            maxOf(choices, more)
        }
    }
    CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides CenterPivot, LocalGlide provides glide) {
      WantsWidth(linesPx) {
        androidx.compose.foundation.lazy.LazyColumn(
            state = state,
            modifier = Modifier.fadeEdges(state).clipToBounds().glideGroup(glide).onFocusChanged { inside = it.hasFocus },
            contentPadding = PaddingValues(vertical = 18.dp),
        ) {
            items(options.size, key = { "o" + options[it].first }) { i ->
                val (value, label) = options[i]
                OptionRow(
                    label, (if (i == start) Modifier.focusRequester(first) else Modifier).then(trap(i)),
                    checked = value == selected, opensPanel = false, divider = i < options.lastIndex || extra.isNotEmpty(),
                ) { onPick(value) }
            }
            items(extra.size, key = { "x$it" }) { j ->
                val (label, action) = extra[j]
                OptionRow(label, trap(options.size + j), icon = extraIcon, chevron = true, divider = j < extra.lastIndex, onClick = action)
            }
        }
      }
    }
}

/**
 * Dim + side panel for a [Picker]. Back closes it, and the highlight returns to the row that
 * opened it. Place it last inside a full-screen Box.
 */
@Composable
fun BoxScope.PickerOverlay(picker: Picker?, onClose: () -> Unit) {
    // Registered when the panel opens, so it always wins over Back handlers of the screen behind it.
    if (picker != null) androidx.activity.compose.BackHandler { onClose() }
    var wasOpen by remember { mutableStateOf(false) }
    LaunchedEffect(picker) {
        if (picker != null) wasOpen = true
        else if (wasOpen) { wasOpen = false; PanelFocus.restore() }
    }
    PanelLayer(picker != null) {
        var last by remember { mutableStateOf<Picker?>(null) }
        if (picker != null && picker !== last) last = picker
        last?.let { p ->
            SidePanel(p.title, onDismiss = onClose) { ChoiceList(p.options, p.selected, onPick = { v -> p.onPick(v); onClose() }) }
        }
    }
}

/**
 * How many of a page's own side panels are open (MainScreen's pages: a choice in Settings, a sort in Movies). Their
 * dim covers only the page, so the side menu's strip beside it dims with them (`SideRail`); until 1.65 it stayed lit,
 * a lighter strip down the screen's edge (the owner, 25 Dec). Panels above everything (a card's options) dim it all.
 */
val LocalPageShade = androidx.compose.runtime.staticCompositionLocalOf<MutableIntState?> { null }

/**
 * Every side panel's way in and out (pickers, quick options): the page dims and the panel slides in
 * from the screen's edge, from the right (from the left in Arabic, where panels sit on the left).
 * [atStart]: from the other side (a card's quick options when the card is on that side: it stays in view).
 * Place it last inside a full-screen Box.
 */
@Composable
fun BoxScope.PanelLayer(visible: Boolean, atStart: Boolean = false, content: @Composable () -> Unit) {
    AnimatedVisibility(visible, enter = fadeIn(tween(Motion.IN_MS)), exit = fadeOut(tween(Motion.OUT_MS))) {
        Box(Modifier.fillMaxSize().background(Ui.PanelDim))
    }
    // a page's own panel dims only the page: the side menu's strip beside it is told, and dims with it ([LocalPageShade])
    val shade = LocalPageShade.current
    if (visible && shade != null) DisposableEffect(shade) { shade.intValue++; onDispose { shade.intValue-- } }
    // a slide is measured on the screen (never mirrored): a panel at the right comes from the right
    val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
    val side = if (rtl != atStart) -1 else 1
    AnimatedVisibility(
        visible = visible,
        enter = slideInHorizontally(tween(Motion.IN_MS)) { side * it / 2 } + fadeIn(tween(Motion.IN_MS)),
        exit = slideOutHorizontally(tween(Motion.OUT_MS)) { side * it / 2 } + fadeOut(tween(Motion.OUT_MS)),
        modifier = Modifier.align(if (atStart) Alignment.CenterStart else Alignment.CenterEnd),
    ) { CompositionLocalProvider(LocalPanelAtStart provides atStart, content = content) }
}

/**
 * The pop-ups on screen (newest last). The newest one holds the highlight until it closes: a key
 * pressed while the highlight is anywhere else only brings it back to the pop-up (see MainActivity),
 * and nothing behind it can take the highlight away (see [AppDialog]).
 */
object OpenDialogs {
    class Entry(val first: FocusRequester) {
        var focused by mutableStateOf(false)
        /** One of its buttons was pressed: whatever that button does may move the highlight on. */
        @Volatile var closing = false
    }
    private val list = java.util.concurrent.CopyOnWriteArrayList<Entry>()
    fun open(e: Entry) { list += e }
    fun close(e: Entry) { list -= e }
    /** A new window: none of the last one's pop-ups is open ([UiSession]). */
    internal fun reset() { list.clear() }
    fun isTop(e: Entry) = list.lastOrNull() === e
    /** True when the key was caught: a pop-up is open but doesn't have the highlight; it takes it back. */
    fun reclaim(): Boolean {
        val top = list.lastOrNull() ?: return false
        if (top.focused) return false
        runCatching { top.first.requestFocus() }
        return true
    }
}

/** A button inside a pop-up. */
/**
 * [keepsOpen]: a menu action that leaves the menu open. [value] with [onAdjust]: a choice stepped through with ‹ ›
 * (◀ ▶ go back and forth, OK goes on), as the settings' lines are (Change picture, Episode names: before 1.62 only OK,
 * forward, round again to go back: "I need to smash ok 14 times or so to back to the one I liked"). [values]: every
 * value it can show (the line keeps the widest one's room).
 */
class DialogAction(
    val text: String,
    val icon: ImageVector? = null,
    val keepsOpen: Boolean = false,
    val value: androidx.compose.runtime.State<String>? = null,
    val values: List<String> = emptyList(),
    val onAdjust: ((Int) -> Unit)? = null,
    val onClick: () -> Unit,
)

/**
 * The one pop-up style (Resume / Still watching / Exit / Update): dimmed background, a card that
 * rises in, title, optional grey line, and its choices as a list (as in the panels).
 *
 * It holds the highlight until it closes: it takes it as soon as its buttons are there, takes it
 * back if it ever loses it, the arrows can't move it out, and the page behind can't take it away
 * (its own requests are refused while the pop-up is the newest one and none of its buttons was
 * pressed). A key pressed while the highlight is elsewhere only brings it back here.
 */
@Composable
fun AppDialog(
    title: String,
    subtitle: String? = null,
    actions: List<DialogAction>,
    body: (@Composable ColumnScope.() -> Unit)? = null,
) {
    val first = remember { FocusRequester() }
    val holder = remember { OpenDialogs.Entry(first) }
    DisposableEffect(holder) { OpenDialogs.open(holder); onDispose { OpenDialogs.close(holder) } }
    LaunchedEffect(holder) {
        delay(60)
        snapshotFlow { holder.focused }.collect {
            while (!holder.focused && OpenDialogs.isTop(holder)) {
                runCatching { first.requestFocus() }
                delay(100)
            }
        }
    }
    val shown = remember { MutableTransitionState(false).apply { targetState = true } }
    // Never taller than the screen: a long body scrolls (▲ on the first button, ▼ on the last), the
    // buttons always stay in view at the bottom.
    val maxH = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp.dp - 48.dp
    val bodyScroll = androidx.compose.foundation.rememberScrollState()
    val scope = rememberCoroutineScope()
    var onButton by remember { mutableIntStateOf(0) }
    val step = with(androidx.compose.ui.platform.LocalDensity.current) { 90.dp.toPx() }
    Box(Modifier.fillMaxSize().background(Ui.Scrim), contentAlignment = Alignment.Center) {
        AnimatedVisibility(shown, enter = fadeIn(tween(Motion.IN_MS)) + scaleIn(tween(Motion.IN_MS), initialScale = 0.94f)) {
            Column(
                Modifier.width(480.dp).heightIn(max = maxH)
                    .onPreviewKeyEvent { e ->
                        if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        when (e.nativeKeyEvent.keyCode) {
                            android.view.KeyEvent.KEYCODE_DPAD_UP -> (onButton == 0 && bodyScroll.canScrollBackward)
                                .also { if (it) scope.launch { bodyScroll.animateScrollBy(-step) } }
                            android.view.KeyEvent.KEYCODE_DPAD_DOWN -> (onButton == actions.lastIndex && bodyScroll.canScrollForward)
                                .also { if (it) scope.launch { bodyScroll.animateScrollBy(step) } }
                            else -> false
                        }
                    }
                    .onFocusChanged { holder.focused = it.hasFocus }
                    .focusProperties {
                        onExit = { if (OpenDialogs.isTop(holder) && !holder.closing) cancelFocusChange() }
                    }
                    .focusGroup()
                    .background(Ui.PanelBg, Ui.ShapeL).panelEdge(Ui.ShapeL).padding(horizontal = 16.dp, vertical = 26.dp),
            ) {
                Text(title, style = Txt.panelTitle.linesFor(title), maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 16.dp))
                subtitle?.let {
                    Spacer(Modifier.height(4.dp))
                    Text(it, style = Txt.listNote.linesFor(it), color = C.TextDim, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 16.dp))
                }
                body?.let { content ->
                    Spacer(Modifier.height(12.dp))
                    Column(
                        Modifier.weight(1f, fill = false).padding(horizontal = 16.dp)
                            .drawWithContent {
                                drawContent()
                                // a soft edge where more is hidden (never over a body that fits)
                                val h = 22.dp.toPx()
                                if (bodyScroll.canScrollBackward) drawRect(
                                    androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Ui.PanelBg, Color.Transparent), startY = 0f, endY = h),
                                    size = androidx.compose.ui.geometry.Size(size.width, h),
                                )
                                if (bodyScroll.canScrollForward) drawRect(
                                    androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color.Transparent, Ui.PanelBg), startY = size.height - h, endY = size.height),
                                    topLeft = androidx.compose.ui.geometry.Offset(0f, size.height - h),
                                    size = androidx.compose.ui.geometry.Size(size.width, h),
                                )
                            }
                            .verticalScroll(bodyScroll),
                        content = content,
                    )
                }
                Spacer(Modifier.height(18.dp))
                // (one white highlight slides from button to button: GlideHighlight)
                val glide = rememberGlideHighlight(Ui.RadiusM)
                CompositionLocalProvider(LocalGlide provides glide) { Column(Modifier.glideGroup(glide)) {
                    actions.forEachIndexed { i, a ->
                        OptionRow(
                            a.text,
                            (if (i == 0) Modifier.focusRequester(first) else Modifier).onFocusChanged { if (it.hasFocus) onButton = i }.focusProperties {
                                left = FocusRequester.Cancel; right = FocusRequester.Cancel
                                if (i == 0) up = FocusRequester.Cancel
                                if (i == actions.lastIndex) down = FocusRequester.Cancel
                            },
                            icon = a.icon, divider = i < actions.lastIndex,
                            onClick = { holder.closing = true; a.onClick() },
                        )
                    }
                } }
            }
        }
    }
}

/**
 * Empty or error screen, the same everywhere: a plain icon, a short message (and a grey line under it
 * when it helps: [note], else the message's own second line, as an error's "what failed"), and one optional button.
 */
@Composable
fun EmptyState(
    icon: ImageVector, text: String, actionLabel: String? = null, modifier: Modifier = Modifier,
    note: String? = null, onAction: (() -> Unit)? = null,
) {
    val message = if (note == null) text.substringBefore('\n') else text
    @Suppress("NAME_SHADOWING") val note = note ?: text.substringAfter('\n', "").takeIf { it.isNotBlank() }
    Column(
        modifier.fillMaxWidth().padding(vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, null, tint = C.TextDim, modifier = Modifier.size(40.dp))
        Spacer(Modifier.height(14.dp))
        Text(message, style = Txt.listLine.linesFor(message), color = C.Text, textAlign = TextAlign.Center, modifier = Modifier.widthIn(max = 520.dp))
        note?.let {
            Spacer(Modifier.height(4.dp))
            Text(it, style = Txt.listNote.linesFor(it), color = C.TextDim, textAlign = TextAlign.Center, modifier = Modifier.widthIn(max = 520.dp))
        }
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(18.dp))
            TvButton(actionLabel, primary = true, onClick = onAction)
        }
    }
}

/** The small ring beside a page's title or tabs while it refreshes (Movies / Series, search). */
@Composable
fun InlineSpinner(modifier: Modifier = Modifier) {
    androidx.compose.material3.CircularProgressIndicator(color = C.Accent, strokeWidth = 2.dp, modifier = modifier.size(18.dp))
}

/** "Genre: Action ▾" style button that opens a side panel. */
@Composable
fun FilterButton(label: String, value: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val self = remember { FocusRequester() }
    val bg by animateColorAsState(if (focused) Color.White else Color.White.copy(alpha = 0.12f), tween(Motion.HIGHLIGHT_MS), label = "filterBg")
    Row(
        modifier.focusRequester(self).clip(Ui.Pill).drawBehind { drawRect(bg) }
            .pageSpot().clickable(interactionSource = source, indication = null) { PanelFocus.set(self) { focused }; onClick() }
            .padding(start = 18.dp, end = 10.dp, top = 9.dp, bottom = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label + ": ", style = MaterialTheme.typography.labelLarge, color = if (focused) Color.Black.copy(alpha = 0.6f) else C.TextDim, maxLines = 1)
        Text(value, style = MaterialTheme.typography.labelLarge, color = if (focused) Color.Black else Color.White, maxLines = 1)
        Icon(Icons.Default.ArrowDropDown, null, tint = if (focused) Color.Black else Color.White, modifier = Modifier.size(22.dp))
    }
}

// A card's badge and note ([CardBadge], [CardNote]) and where [WideCard] puts them; [badgeRoom] adds up the same.
internal val BADGE_INSET = 8.dp          // from the card's corner
internal val BADGE_GAP = 6.dp            // between the note and the badge
private val BADGE_PAD = 7.dp             // inside a badge or a note, at its sides
private val BADGE_PAD_ICON = 5.dp        // … before an icon
private val BADGE_ICON = 14.dp
private val BADGE_ICON_GAP = 3.dp

/**
 * Small label on a card (UP NEXT, NEW EPISODE, WATCHED). [icon] is drawn before the words with the
 * same Material icons as everywhere else (WATCHED has the player's "watched" check), never a text ✓.
 */
@Composable
fun CardBadge(text: String, modifier: Modifier = Modifier, icon: ImageVector? = null) {
    Row(
        modifier.background(Color.White.copy(alpha = 0.93f), Ui.ShapeS)
            .padding(start = if (icon != null) BADGE_PAD_ICON else BADGE_PAD, end = BADGE_PAD, top = 2.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) Icon(icon, null, tint = Color.Black, modifier = Modifier.padding(end = BADGE_ICON_GAP).size(BADGE_ICON))
        Text(text, style = Txt.badge, color = Color.Black, maxLines = 1)
    }
}

/**
 * How much of a card's end its badge and note take, from the card's edge ([WideCard] puts them [BADGE_INSET] in, the
 * note [BADGE_GAP] before the badge), measured as [CardBadge] and [CardNote] draw them: a name in the same corner's
 * band ends before them ([BadgePlace.room]). 0 without either.
 */
@Composable
fun badgeRoom(badge: String?, icon: Boolean, note: String?): Dp {
    if (badge == null && note == null) return 0.dp
    val measurer = androidx.compose.ui.text.rememberTextMeasurer(cacheSize = 4)
    val density = androidx.compose.ui.platform.LocalDensity.current
    return remember(badge, icon, note, measurer, density) {
        with(density) {
            fun words(s: String) = measurer.measure(s, Txt.badge, maxLines = 1, softWrap = false).size.width.toDp()
            val b = badge?.let { (if (icon) BADGE_PAD_ICON + BADGE_ICON + BADGE_ICON_GAP else BADGE_PAD) + words(it) + BADGE_PAD } ?: 0.dp
            val n = note?.let { BADGE_PAD + words(it) + BADGE_PAD } ?: 0.dp
            BADGE_INSET + b + (if (badge != null && note != null) BADGE_GAP else 0.dp) + n
        }
    }
}

/**
 * A short detail on a card's picture, in the top corner opposite its badge (an episode's length): the
 * badge's size and shape, dark, so it reads as a detail and not as a sign.
 */
@Composable
fun CardNote(text: String, modifier: Modifier = Modifier) {
    Text(
        text, style = Txt.badge, color = Color.White, maxLines = 1,
        modifier = modifier.background(Color.Black.copy(alpha = 0.62f), Ui.ShapeS).padding(horizontal = BADGE_PAD, vertical = 2.dp),
    )
}

/** A left→right gradient written for left-to-right layouts; mirrored automatically in Arabic (right-to-left). */
@Composable
fun startToEndGradient(colors: List<Color>): androidx.compose.ui.graphics.Brush {
    val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
    return androidx.compose.ui.graphics.Brush.horizontalGradient(if (rtl) colors.reversed() else colors)
}

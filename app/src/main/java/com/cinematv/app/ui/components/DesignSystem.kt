@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.cinematv.app.ui.components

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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.focus.FocusRequester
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
import com.cinematv.app.ui.t
import com.cinematv.app.ui.theme.C
import com.cinematv.app.ui.theme.Txt
import com.cinematv.app.ui.theme.Ui
import kotlinx.coroutines.delay

/*
 * The shared building blocks. Every list of options, side panel, switch, pop-up and empty screen in
 * the app (Settings, the player, filters, quick options) is drawn with these, so they all look and
 * behave the same: white highlight, dark text when highlighted, the same corners and spacing.
 */

/** The element that opened a side panel; the highlight returns to it when the panel closes. */
/**
 * What opened the side panel / pop-up that's showing, so the highlight goes back to it when it
 * closes, even if the page behind is still reloading (it keeps trying for a moment).
 */
object PanelFocus {
    var opener: FocusRequester? = null
        private set
    private var openerFocused: (() -> Boolean)? = null
    fun set(requester: FocusRequester, isFocused: () -> Boolean) { opener = requester; openerFocused = isFocused }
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
 * One slim option row: name (and an optional line under it) on the left, the value, a switch, a ✓
 * or a › on the right. With [onAdjust], ◀ / ▶ on the highlighted row change the value (‹ value ›).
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
    background: Color = C.Surface,
    onAdjust: ((Int) -> Unit)? = null,
    onClick: (() -> Unit)? = null,
) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val self = remember { FocusRequester() }
    val bg by animateColorAsState(if (focused) Color.White else background, tween(140), label = "rowBg")
    val fg = if (focused) Color.Black else C.Text
    val dim = if (focused) Color.Black.copy(alpha = 0.65f) else C.TextDim
    val interactive = onClick != null || onAdjust != null
    Row(
        modifier.fillMaxWidth().clip(Ui.ShapeM).background(bg)
            .then(
                if (!interactive) Modifier
                else Modifier
                    .focusRequester(self)
                    .then(
                        if (onAdjust == null) Modifier else Modifier.onKeyEvent { e ->
                            if (e.type != KeyEventType.KeyDown) return@onKeyEvent false
                            when (e.nativeKeyEvent.keyCode) {
                                android.view.KeyEvent.KEYCODE_DPAD_LEFT -> { onAdjust(-1); true }
                                android.view.KeyEvent.KEYCODE_DPAD_RIGHT -> { onAdjust(1); true }
                                else -> false
                            }
                        }
                    )
                    .pageSpot().clickable(interactionSource = source, indication = null) {
                        PanelFocus.set(self) { focused }
                        if (onClick != null) onClick() else onAdjust?.invoke(1)
                    }
            )
            .padding(horizontal = 18.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, null, tint = fg, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(14.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(label, color = fg, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            sub?.let { Text(it, color = dim, style = MaterialTheme.typography.bodyMedium, maxLines = 2) }
        }
        if (onAdjust != null) {
            // ◀ value ▶ always reads left-to-right, matching the ◀ ▶ keys (also in Arabic)
            CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.ChevronLeft, null, tint = if (focused) Color.Black else C.TextFaint, modifier = Modifier.size(22.dp))
                    Text(value.orEmpty(), color = fg, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center, modifier = Modifier.widthIn(min = 70.dp))
                    Icon(Icons.Default.ChevronRight, null, tint = if (focused) Color.Black else C.TextFaint, modifier = Modifier.size(22.dp))
                }
            }
        } else if (value != null) {
            Text(value, color = dim, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 260.dp))
        }
        if (switch != null) { Spacer(Modifier.width(12.dp)); ToggleSwitch(switch, focused) }
        if (checked) Icon(Icons.Default.Check, null, tint = if (focused) Color.Black else C.Accent, modifier = Modifier.padding(start = 10.dp).size(22.dp))
        if (chevron) Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = dim, modifier = Modifier.padding(start = 6.dp).size(22.dp))
    }
}

@Composable
fun ToggleSwitch(on: Boolean, focused: Boolean = false) {
    val track by animateColorAsState(if (on) C.Accent else if (focused) Color(0xFFBDBDC4) else C.SurfaceHi, tween(160), label = "track")
    val offset by animateDpAsState(if (on) 20.dp else 0.dp, tween(160), label = "knob")
    Box(Modifier.width(46.dp).height(26.dp).clip(Ui.Pill).background(track).padding(3.dp)) {
        Box(Modifier.offset(x = offset).size(20.dp).clip(Ui.Pill).background(Color.White))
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
 * Side panel shell: slides in from the right edge (left in Arabic), dark, title on top.
 * [onDismiss]: ◀ (▶ in Arabic), away from the panel, closes it like Back.
 */
@Composable
fun SidePanel(
    title: String,
    modifier: Modifier = Modifier,
    width: Dp = 420.dp,
    subtitle: String? = null,
    onDismiss: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
    val away = if (rtl) android.view.KeyEvent.KEYCODE_DPAD_RIGHT else android.view.KeyEvent.KEYCODE_DPAD_LEFT
    val dismiss by rememberUpdatedState(onDismiss)
    Column(
        modifier
            .onPreviewKeyEvent { e ->
                val close = dismiss
                if (close != null && e.type == androidx.compose.ui.input.key.KeyEventType.KeyDown && e.nativeKeyEvent.keyCode == away) {
                    if (e.nativeKeyEvent.repeatCount == 0) close()
                    true
                } else false
            }
            .width(width).fillMaxHeight().background(Ui.PanelBg).padding(horizontal = 24.dp, vertical = 36.dp)
    ) {
        Text(title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(start = 6.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
        subtitle?.let { Text(it, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 6.dp, top = 2.dp)) }
        Spacer(Modifier.height(18.dp))
        content()
    }
}

/**
 * Keeps the highlighted row near the middle of a panel list (the list moves under it, like Fire TV's
 * own settings), quickly enough to keep up when a button is held. Lists stop exactly at their ends.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
object CenterPivot : androidx.compose.foundation.gestures.BringIntoViewSpec {
    @Suppress("DEPRECATION")
    override val scrollAnimationSpec: androidx.compose.animation.core.AnimationSpec<Float> =
        androidx.compose.animation.core.spring(stiffness = 900f)
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float =
        offset - (containerSize - size) / 2f
}

/**
 * Soft fade at the top and bottom of a scrolling list instead of rows being cut in half. Drawn as
 * a gradient in the panel's own colour on top of the list (no extra off-screen layer: cheap on Fire TV).
 */
fun Modifier.fadeEdges(edge: Dp = 26.dp, color: Color = Ui.PanelBg): Modifier = this
    .drawWithContent {
        drawContent()
        val h = edge.toPx().coerceAtMost(size.height * 0.3f)
        drawRect(
            androidx.compose.ui.graphics.Brush.verticalGradient(listOf(color, Color.Transparent), startY = 0f, endY = h),
            size = androidx.compose.ui.geometry.Size(size.width, h),
        )
        drawRect(
            androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color.Transparent, color), startY = size.height - h, endY = size.height),
            topLeft = androidx.compose.ui.geometry.Offset(0f, size.height - h),
            size = androidx.compose.ui.geometry.Size(size.width, h),
        )
    }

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
) {
    val first = remember { FocusRequester() }
    val total = options.size + extra.size
    val start = options.indexOfFirst { it.first == selected }.coerceAtLeast(0)
    val state = androidx.compose.foundation.lazy.rememberLazyListState(initialFirstVisibleItemIndex = (start - 3).coerceAtLeast(0))
    LaunchedEffect(options, selected) { delay(50); runCatching { first.requestFocus() } }
    fun trap(i: Int) = Modifier.focusProperties {
        left = FocusRequester.Cancel; right = FocusRequester.Cancel
        if (i == 0) up = FocusRequester.Cancel
        if (i == total - 1) down = FocusRequester.Cancel
    }
    CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides CenterPivot) {
        androidx.compose.foundation.lazy.LazyColumn(
            state = state,
            modifier = Modifier.fadeEdges(),
            contentPadding = PaddingValues(vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            items(options.size, key = { "o" + options[it].first }) { i ->
                val (value, label) = options[i]
                OptionRow(
                    label, (if (i == start) Modifier.focusRequester(first) else Modifier).then(trap(i)),
                    checked = value == selected, background = Color.Transparent,
                ) { onPick(value) }
            }
            items(extra.size, key = { "x$it" }) { j ->
                val (label, action) = extra[j]
                Column {
                    if (j == 0 && options.isNotEmpty()) Spacer(Modifier.height(8.dp))
                    OptionRow(label, trap(options.size + j), chevron = true, background = C.SurfaceHi, onClick = action)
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
    AnimatedVisibility(picker != null, enter = fadeIn(tween(160)), exit = fadeOut(tween(140))) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)))
    }
    AnimatedVisibility(
        visible = picker != null,
        enter = slideInHorizontally(tween(220)) { it / 2 } + fadeIn(tween(220)),
        exit = slideOutHorizontally(tween(160)) { it / 2 } + fadeOut(tween(160)),
        modifier = Modifier.align(Alignment.CenterEnd),
    ) {
        var last by remember { mutableStateOf<Picker?>(null) }
        if (picker != null && picker !== last) last = picker
        last?.let { p ->
            SidePanel(p.title, onDismiss = onClose) { ChoiceList(p.options, p.selected, onPick = { v -> p.onPick(v); onClose() }) }
        }
    }
}

/** A button inside a pop-up. */
class DialogAction(val text: String, val icon: ImageVector? = null, val onClick: () -> Unit)

/**
 * The one pop-up style (Resume / Still watching / Exit / Update): dimmed background, a card that
 * rises in, title, optional line, and full-width buttons stacked vertically.
 */
@Composable
fun AppDialog(
    title: String,
    subtitle: String? = null,
    actions: List<DialogAction>,
    body: (@Composable ColumnScope.() -> Unit)? = null,
) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(80); runCatching { first.requestFocus() } }
    val shown = remember { MutableTransitionState(false).apply { targetState = true } }
    Box(Modifier.fillMaxSize().background(Ui.Scrim), contentAlignment = Alignment.Center) {
        AnimatedVisibility(shown, enter = fadeIn(tween(200)) + scaleIn(tween(240), initialScale = 0.94f)) {
            Column(
                Modifier.width(480.dp).background(C.Surface, Ui.ShapeL).padding(horizontal = 28.dp, vertical = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(title, style = MaterialTheme.typography.headlineSmall, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                subtitle?.let {
                    Spacer(Modifier.height(4.dp))
                    Text(it, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                }
                body?.let { Spacer(Modifier.height(12.dp)); it() }
                Spacer(Modifier.height(22.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    actions.forEachIndexed { i, a ->
                        OptionRow(
                            a.text,
                            (if (i == 0) Modifier.focusRequester(first) else Modifier).focusProperties {
                                left = FocusRequester.Cancel; right = FocusRequester.Cancel
                                if (i == 0) up = FocusRequester.Cancel
                                if (i == actions.lastIndex) down = FocusRequester.Cancel
                            },
                            icon = a.icon, background = if (i == 0) C.SurfaceHi else Color.White.copy(alpha = 0.06f),
                            onClick = a.onClick,
                        )
                    }
                }
            }
        }
    }
}

/** Empty or error screen: icon, short message, one optional button. */
@Composable
fun EmptyState(icon: ImageVector, message: String, actionLabel: String? = null, modifier: Modifier = Modifier, onAction: (() -> Unit)? = null) {
    Column(
        modifier.fillMaxWidth().padding(vertical = 56.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(72.dp).clip(Ui.Pill).background(C.SurfaceHi), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = C.TextDim, modifier = Modifier.size(34.dp))
        }
        Spacer(Modifier.height(16.dp))
        Text(message, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center, modifier = Modifier.widthIn(max = 520.dp))
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(18.dp))
            TvButton(actionLabel, primary = true, onClick = onAction)
        }
    }
}

/** "Genre: Action ▾" style button that opens a side panel. */
@Composable
fun FilterButton(label: String, value: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val self = remember { FocusRequester() }
    val bg by animateColorAsState(if (focused) Color.White else C.SurfaceHi, tween(140), label = "filterBg")
    Row(
        modifier.focusRequester(self).clip(Ui.Pill).background(bg)
            .pageSpot().clickable(interactionSource = source, indication = null) { PanelFocus.set(self) { focused }; onClick() }
            .padding(start = 18.dp, end = 10.dp, top = 9.dp, bottom = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label + ": ", style = MaterialTheme.typography.labelLarge, color = if (focused) Color.Black.copy(alpha = 0.6f) else C.TextDim, maxLines = 1)
        Text(value, style = MaterialTheme.typography.labelLarge, color = if (focused) Color.Black else Color.White, maxLines = 1)
        Icon(Icons.Default.ArrowDropDown, null, tint = if (focused) Color.Black else Color.White, modifier = Modifier.size(22.dp))
    }
}

/** Small label on a card (NEXT, NEW SEASON, ★ 7.6). */
@Composable
fun CardBadge(text: String, modifier: Modifier = Modifier, light: Boolean = true, color: Color? = null) {
    Text(
        text, style = Txt.badge, color = color ?: if (light) Color.Black else Color.White, maxLines = 1,
        modifier = modifier.background(if (light) Color.White.copy(alpha = 0.93f) else Color.Black.copy(alpha = 0.7f), Ui.ShapeS)
            .padding(horizontal = 7.dp, vertical = 2.dp),
    )
}

/** A left→right gradient written for left-to-right layouts; mirrored automatically in Arabic (right-to-left). */
@Composable
fun startToEndGradient(colors: List<Color>): androidx.compose.ui.graphics.Brush {
    val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
    return androidx.compose.ui.graphics.Brush.horizontalGradient(if (rtl) colors.reversed() else colors)
}

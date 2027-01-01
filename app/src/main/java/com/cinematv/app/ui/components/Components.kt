@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.cinematv.app.ui.components

import com.cinematv.app.ui.t
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.layout.layout
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.unit.dp
import com.cinematv.app.data.model.Video
import com.cinematv.app.ui.theme.C
import com.cinematv.app.ui.theme.Motion
import com.cinematv.app.ui.theme.Txt
import com.cinematv.app.ui.theme.Ui

/** Focus-aware clickable: scales up and draws a white outline when focused with the D-pad. */
@Composable
fun Modifier.tvFocusable(
    shape: RoundedCornerShape = Ui.ShapeM,
    focusedScale: Float = Motion.GROW,
    ringOutside: Boolean = false,      // the highlight ring around the picture (with a small gap), not over it
    onFocus: (() -> Unit)? = null,
    onMenu: (() -> Unit)? = null,
    onClick: () -> Unit,
): Modifier {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val self = remember { FocusRequester() }
    var longFired by remember { mutableStateOf(false) }
    // where the card is (its quick options open on the other half of the screen, so it stays in view)
    val place = remember { arrayOfNulls<androidx.compose.ui.layout.LayoutCoordinates>(1) }
    fun onRight(): Boolean {
        val c = place[0]?.takeIf { it.isAttached } ?: return false
        val root = c.findRootCoordinates().size.width
        return root > 0 && c.boundsInRoot().center.x > root / 2f
    }
    // in a row with a fixed highlight the row draws the ring (it stays put while the cards slide)
    val rowRing = LocalRowRing.current
    val scale by animateFloatAsState(if (focused) focusedScale else 1f, Motion.Grow, label = "scale")
    LaunchedEffect(focused) { if (focused) onFocus?.invoke() }
    return this
        .then(
            // ☰ (Menu) or holding OK opens the quick options for this card
            if (onMenu == null) Modifier else Modifier.onPlaced { place[0] = it }.focusRequester(self).onPreviewKeyEvent { e ->
                val code = e.nativeKeyEvent.keyCode
                val ok = code == android.view.KeyEvent.KEYCODE_DPAD_CENTER || code == android.view.KeyEvent.KEYCODE_ENTER
                when {
                    e.type == KeyEventType.KeyDown && code == android.view.KeyEvent.KEYCODE_MENU -> { PanelFocus.set(self, onRight()) { focused }; onMenu(); true }
                    e.type == KeyEventType.KeyDown && ok && e.nativeKeyEvent.repeatCount == 0 -> { longFired = false; false }
                    e.type == KeyEventType.KeyDown && ok && e.nativeKeyEvent.repeatCount == 3 -> { longFired = true; QuickOptions.holdingOk = true; PanelFocus.set(self, onRight()) { focused }; onMenu(); true }
                    e.type == KeyEventType.KeyDown && ok && longFired -> true
                    e.type == KeyEventType.KeyUp && ok && longFired -> { longFired = false; true }
                    else -> false
                }
            }
        )
        .pageSpot().clickable(interactionSource = source, indication = null, onClick = onClick)
        // The card grows inside this step: where the card is, as the rows and pages see it (to bring it
        // into view, to move the highlight), stays its normal size and place. (Measured after growing, a
        // row placed every highlighted card a few dp too far in.)
        .then(LayoutStep)
        .graphicsLayer {
            scaleX = scale; scaleY = scale
            // the highlighted card lifts slightly off the page (a light shadow: cheaper to draw on Fire TV)
            shadowElevation = if (focused) 14f else 0f
            this.shape = shape
        }
        .then(
            if (rowRing) Modifier
            else if (!ringOutside) Modifier.border(if (focused) 3.dp else 0.dp, if (focused) C.Focus else Color.Transparent, shape)
            else Modifier.drawWithContent {
                drawContent()
                if (focused) {
                    val stroke = Ui.Ring.toPx()
                    val out = Ui.RingGap.toPx() + stroke / 2    // gap between the picture and the ring
                    val radius = shape.topStart.toPx(size, this) + out
                    drawRoundRect(
                        C.Focus,
                        topLeft = androidx.compose.ui.geometry.Offset(-out, -out),
                        size = androidx.compose.ui.geometry.Size(size.width + 2 * out, size.height + 2 * out),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(radius, radius),
                        style = androidx.compose.ui.graphics.drawscope.Stroke(stroke),
                    )
                }
            }
        )
        .clip(shape)
}

/**
 * A plain layout step (measures and places what follows as it is). Whatever comes before it in a
 * chain sees the card at its normal size, however what follows is drawn (grown, see [tvFocusable]).
 */
private val LayoutStep = Modifier.layout { measurable, constraints ->
    val p = measurable.measure(constraints)
    layout(p.width, p.height) { p.place(0, 0) }
}

/**
 * Pill button – solid white when focused, like Netflix / Prime. [compact] (with an icon): just the icon,
 * its words showing while it's highlighted (a title page's smaller buttons, so they all fit).
 * [progress]: how far a title was watched, as a thin line along the button's bottom.
 */
@Composable
fun TvButton(
    text: String,
    icon: ImageVector? = null,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    compact: Boolean = false,
    progress: Float? = null,
    /**
     * The widest text it will show in turn (a countdown's, at its start): the button keeps that width and its figures
     * are all one width, so it doesn't change size as the text changes (Up next's card grew and shrank with every
     * second of "Next episode in 22s": the owner, 24 Dec).
     */
    widest: String? = null,
    onFocus: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val textStyle = MaterialTheme.typography.labelLarge.let { if (widest != null) it.copy(fontFeatureSettings = "tnum") else it }
    val room = if (widest != null) widthOf(widest, textStyle) else null
    LaunchedEffect(focused) { if (focused) onFocus?.invoke() }
    val bg by androidx.compose.animation.animateColorAsState(
        when {
            focused -> Color.White
            primary -> Color.White.copy(alpha = 0.22f)
            else -> Color.White.copy(alpha = 0.12f)
        },
        androidx.compose.animation.core.tween(Motion.HIGHLIGHT_MS), label = "btnBg",
    )
    val fg = if (focused) Color.Black else Color.White
    val scale by animateFloatAsState(if (focused) Motion.GROW else 1f, Motion.Grow, label = "btn")
    val iconOnly = compact && icon != null
    val words = !iconOnly || focused
    Row(
        modifier
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(Ui.Pill)
            .drawBehind { drawRect(bg) }
            .then(
                if (progress == null) Modifier else Modifier.drawWithContent {
                    drawContent()
                    // a thin line along the bottom, inside the pill's round ends
                    val h = 4.dp.toPx()
                    val inset = size.height / 2
                    val w = (size.width - 2 * inset).coerceAtLeast(0f)
                    val y = size.height - h - 5.dp.toPx()
                    val r = androidx.compose.ui.geometry.CornerRadius(h / 2, h / 2)
                    drawRoundRect(if (focused) Color.Black.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.25f),
                        topLeft = androidx.compose.ui.geometry.Offset(inset, y), size = androidx.compose.ui.geometry.Size(w, h), cornerRadius = r)
                    // filled from the button's start: the right in Arabic, as the lines on the cards
                    val fill = w * progress.coerceIn(0f, 1f)
                    val x0 = if (layoutDirection == androidx.compose.ui.unit.LayoutDirection.Rtl) inset + w - fill else inset
                    drawRoundRect(C.Accent, topLeft = androidx.compose.ui.geometry.Offset(x0, y), size = androidx.compose.ui.geometry.Size(fill, h), cornerRadius = r)
                }
            )
            .pageSpot().clickable(interactionSource = source, indication = null, onClick = onClick)
            .animateContentSize(androidx.compose.animation.core.tween(Motion.IN_MS))
            .padding(horizontal = if (iconOnly && !focused) 13.dp else 22.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, null, tint = fg, modifier = Modifier.size(22.dp))
            if (words) Spacer(Modifier.width(8.dp))
        }
        if (words) Text(
            text, color = fg, style = textStyle, maxLines = 1, softWrap = false,
            modifier = if (room != null) Modifier.widthIn(min = room) else Modifier,
        )
    }
}

/** How wide [text] is on one line in [style]. */
@Composable
private fun widthOf(text: String, style: androidx.compose.ui.text.TextStyle): Dp {
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    val density = androidx.compose.ui.platform.LocalDensity.current
    return remember(text, style, density) {
        with(density) { measurer.measure(text, style, maxLines = 1, softWrap = false).size.width.toDp() }
    }
}

/**
 * A button among others in a line (a title's seasons). The chosen one stands out quietly (a lighter
 * pill, bold words), the highlighted one is white, as every button: the line's one white pill sliding from
 * button to button when the line shares one ([LocalGlide]: the words turn dark where it lies), else its own.
 */
@Composable
fun Chip(text: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val glide = LocalGlide.current
    val glideKey = remember { Any() }
    val lit = focused && glide == null           // (highlighted, with its own pill)
    val bg by androidx.compose.animation.animateColorAsState(
        when { lit -> Color.White; selected -> Color.White.copy(alpha = 0.22f); else -> Color.White.copy(alpha = 0.08f) },
        androidx.compose.animation.core.tween(Motion.HIGHLIGHT_MS), label = "chip",
    )
    val fg = when { lit -> Color.Black; selected -> Color.White; else -> C.TextDim }
    Box(
        modifier
            .clip(Ui.Pill)
            .drawBehind { drawRect(bg) }
            .then(if (glide != null) Modifier.glideSpot(glide, glideKey) else Modifier)
            .pageSpot().clickable(interactionSource = source, indication = null, onClick = onClick),
    ) {
        Text(
            text, color = fg, maxLines = 1, softWrap = false,
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = if (selected || focused) FontWeight.Bold else FontWeight.Medium),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            // (only the words turn dark under the sliding pill: the button's own lighter pill stays as it is)
            modifier = (if (glide != null) Modifier.glideInk(glide) else Modifier).padding(horizontal = 16.dp, vertical = 7.dp),
        )
    }
}

/**
 * A titled row of titles' wide cards with a fixed highlight (see [TvRow]). [home]: a Home row (goes
 * round, loads the rest of its category as you near the end, Back returns to its first card).
 * [bothWays]: goes round to the left too (More like this: no first or last title). [handle]: lets the
 * page put the highlight on the row from outside (Home's top row).
 */
@Composable
fun MediaRow(
    title: String,
    items: List<Video>,
    preferArabic: Boolean,
    onFocus: (Video) -> Unit,
    onClick: (Video) -> Unit,
    focusKeyPrefix: String? = null,
    home: Boolean = false,
    bothWays: Boolean = false,
    complete: Boolean = true,
    onNearEnd: (() -> Unit)? = null,
    handle: TvRowHandle? = null,
    menuExtra: (Video) -> List<DialogAction> = { emptyList() },   // more options on a card's ☰ (this row's own)
) {
    // Cards fade in one after another (a quick ripple) the first time the row appears; not while an
    // arrow is held (rows racing past would only flicker).
    val firstShow = remember { mutableStateOf(!KeyLog.holding()) }
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(900); firstShow.value = false }
    val shownAt = remember { android.os.SystemClock.uptimeMillis() }
    val unique = remember(items) { items.distinctBy { it.id } }
    // the row's first cards get their pictures ready, then the ones the highlight is going to, and when you rest the others
    val at = remember { IntArray(1) }
    LaunchedEffect(unique) { PosterWarmer.warm(unique) }
    // Entering the row returns to the card you left here; the first time, to its first card.
    val mem = rememberFocusMemory(focusKeyPrefix?.let { "row:$it" })
    Column(Modifier.fillMaxWidth().padding(bottom = Ui.RowSpace)) {
        RowTitle(title)
        TvRow(
            unique, key = { it.id }, frame = CardFrames.Wide, memory = mem,
            home = home, bothWays = bothWays, complete = complete, onNearEnd = onNearEnd, handle = handle,
        ) { v, index, slot ->
            val key = focusKeyPrefix?.let { "$it/$slot" }
            val returning = key != null && FocusRestore.isTarget(key)
            val reveal = remember { androidx.compose.animation.core.Animatable(if (firstShow.value && index in 0 until 8 && !returning) 0f else 1f) }
            LaunchedEffect(Unit) {
                // (from the row's own start: a card made a few frames after it doesn't wait as long again)
                if (reveal.value < 1f) { kotlinx.coroutines.delay(shownAt + index * 45L - android.os.SystemClock.uptimeMillis()); reveal.animateTo(1f, androidx.compose.animation.core.tween(Motion.IN_MS)) }
            }
            // (only a fade: a card that moved while it appeared would be brought to the wrong place)
            Box(Modifier.graphicsLayer { alpha = reveal.value }) {
                BannerCard(
                    v, preferArabic, focusKey = key,
                    onFocus = {
                        PosterWarmer.coming(comingCards(unique.size, at[0], index).map { unique[it] })
                        at[0] = index
                        onFocus(v)
                    }, onMenu = { QuickOptions.forVideo(v, preferArabic, menuExtra(v)) }, onClick = { onClick(v) },
                )
            }
        }
    }
}

/** Title above a row of cards: same size, margin and gap on every page. */
@Composable
fun RowTitle(title: String, modifier: Modifier = Modifier) {
    Text(
        title, style = Txt.rowTitle, maxLines = 1, overflow = TextOverflow.Ellipsis,
        modifier = modifier.padding(start = Ui.Edge, end = Ui.Edge, bottom = 4.dp),
    )
}

@Composable
fun ErrorState(message: String, onRetry: () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        EmptyState(Icons.Default.CloudOff, message, t("Try again"), onAction = onRetry)
    }
}

/**
 * A row of collections (franchises): each card is built from the collection's poster (else its first
 * title's) with its name, and says how many titles it has. OK opens its titles.
 */
@Composable
fun CollectionsRow(
    title: String,
    items: List<com.cinematv.app.data.model.CollectionItem>,
    focusKeyPrefix: String,
    onFocus: (com.cinematv.app.data.model.CollectionItem) -> Unit,
    handle: TvRowHandle? = null,
    onClick: (com.cinematv.app.data.model.CollectionItem) -> Unit,
) {
    val unique = remember(items) { items.filter { !it.id.isNullOrBlank() }.distinctBy { it.id } }
    LaunchedEffect(unique) { PosterWarmer.prefetch(unique.mapNotNull { collectionPictures(it).firstOrNull() }) }
    val mem = rememberFocusMemory("row:$focusKeyPrefix")
    Column(Modifier.fillMaxWidth().padding(bottom = Ui.RowSpace)) {
        RowTitle(title)
        // a Home row: goes round, Back returns to the first collection
        TvRow(unique, key = { it.id.orEmpty() }, frame = CardFrames.Wide, memory = mem, home = true, handle = handle) { c, _, slot ->
            val key = "$focusKeyPrefix/$slot"
            val count = c.content?.size ?: 0
            WideCard(
                title = c.name, subtitle = null, image = null, progress = 0f, focusKey = key,
                note = if (count > 0) "\u2066$count\u2069 " + com.cinematv.app.ui.t("titles") else null,
                art = { PosterBanner(collectionPictures(c), c.name) },
                lines = 0, shade = false,
                onFocus = { onFocus(c) }, onClick = { onClick(c) },
            )
        }
    }
}

/** A collection card's pictures, best first: the collection's own poster, else its first title's. */
fun collectionPictures(c: com.cinematv.app.data.model.CollectionItem): List<String> {
    val first = c.content?.firstOrNull()
    return listOf(c.imgMediumThumbObjUrl, c.imgObjUrl, c.imgThumbObjUrl, first?.imgMediumThumbObjUrl, first?.imgObjUrl)
        .mapNotNull { it?.takeIf { u -> u.isNotBlank() } }
}

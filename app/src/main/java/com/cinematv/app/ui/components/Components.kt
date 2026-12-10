@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.cinematv.app.ui.components

import androidx.compose.animation.core.animateDpAsState
import com.cinematv.app.ui.t
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.constrainWidth
import kotlinx.coroutines.launch
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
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
    // in a row with a fixed highlight the row draws the ring (it stays put while the cards slide)
    val rowRing = LocalRowRing.current
    val scale by animateFloatAsState(if (focused) focusedScale else 1f, Motion.Grow, label = "scale")
    LaunchedEffect(focused) { if (focused) onFocus?.invoke() }
    return this
        .then(
            // ☰ (Menu) or holding OK opens the quick options for this card
            if (onMenu == null) Modifier else Modifier.focusRequester(self).onPreviewKeyEvent { e ->
                val code = e.nativeKeyEvent.keyCode
                val ok = code == android.view.KeyEvent.KEYCODE_DPAD_CENTER || code == android.view.KeyEvent.KEYCODE_ENTER
                when {
                    e.type == KeyEventType.KeyDown && code == android.view.KeyEvent.KEYCODE_MENU -> { PanelFocus.set(self) { focused }; onMenu(); true }
                    e.type == KeyEventType.KeyDown && ok && e.nativeKeyEvent.repeatCount == 0 -> { longFired = false; false }
                    e.type == KeyEventType.KeyDown && ok && e.nativeKeyEvent.repeatCount == 3 -> { longFired = true; QuickOptions.holdingOk = true; PanelFocus.set(self) { focused }; onMenu(); true }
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

@Composable
fun PosterCard(
    video: Video,
    preferArabic: Boolean,
    modifier: Modifier = Modifier,
    width: Dp? = Ui.Poster,          // null = fill the grid cell
    progress: Float? = null,
    showEpisode: Boolean = false,
    episodePrefix: String = "",
    focusKey: String? = null,
    subtitle: String? = null,
    onFocus: () -> Unit = {},
    onMenu: (() -> Unit)? = null,           // ☰ / hold OK (by default: the title's quick options)
    onClick: () -> Unit,
) {
    val size = if (width != null) Modifier.width(width) else Modifier.fillMaxWidth()
    Column(modifier.then(size)) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .restoreFocus(focusKey)
                .tvFocusable(
                    ringOutside = true,
                    onFocus = { Prefetch.onFocus(video); onFocus() },
                    onMenu = onMenu ?: { QuickOptions.forVideo(video, preferArabic) },
                    onClick = { focusKey?.let { FocusRestore.save(it) }; onClick() },
                )
                .background(C.Surface)
        ) {
            PosterPicture(video, preferArabic)
            DubbedBadge(video, Modifier.align(Alignment.TopStart).padding(8.dp))
            if (progress != null && progress > 0f) ProgressStrip(progress, Modifier.align(Alignment.BottomStart))
        }
        Spacer(Modifier.height(12.dp))
        // The title on up to two lines, so it can be read in full without highlighting the card. The
        // room for two is always kept (every card of a row the same height: nothing moves while you
        // scroll); the rating stays at the end of the first line, never over the poster's artwork.
        CardTextBlock(lines = if (showEpisode) 3 else 2) {
            Row {
                Text(
                    video.title(preferArabic).ifBlank { " " }, style = Txt.cardTitle, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).alignByBaseline(),
                )
                video.stars?.toDoubleOrNull()?.takeIf { it > 0 }?.let { stars ->
                    Text(
                        com.cinematv.app.ui.Labels.stars(stars), style = Txt.cardMeta, color = C.Gold, maxLines = 1,
                        modifier = Modifier.padding(start = 6.dp).alignByBaseline(),
                    )
                }
            }
            if (showEpisode) Text(
                subtitle ?: if (video.episodeNo > 0) episodePrefix + com.cinematv.app.ui.Labels.episode(video.seasonNo, video.episodeNo) else " ",
                style = Txt.cardMeta, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * The words under a card's picture, always [lines] title lines tall whatever they say, so every card
 * of a row is the same height (a row never grows or shrinks while you scroll along it).
 */
@Composable
fun CardTextBlock(lines: Int, content: @Composable ColumnScope.() -> Unit) {
    Box(Modifier.fillMaxWidth()) {
        Text("", style = Txt.cardTitle, minLines = lines)        // keeps the room
        Column(Modifier.fillMaxWidth(), content = content)
    }
}

/** DUBBED on an Arabic-dubbed copy's poster (known from its name, or once its sharp poster was looked up). */
@Composable
private fun DubbedBadge(video: Video, modifier: Modifier) {
    if (!video.isArabicAudio) return
    val backdrops = com.cinematv.app.CinemaApp.instance.repo.backdrops
    val learnt by backdrops.languagesChanged.collectAsState()
    val dubbed = remember(video.id, learnt) { backdrops.isDubbed(video) }
    if (dubbed) CardBadge(com.cinematv.app.ui.t("DUBBED"), modifier)
}

/** A sharp poster found after its card appeared replaces Cinemana's only within this time (ms). */
private const val SWAP_WINDOW_MS = 1_200L

/**
 * A poster card's picture: its sharp poster (TMDB, Settings → Pictures) when known — usually it is,
 * looked up and downloaded ahead of time by [PosterWarmer] — else Cinemana's own poster straight
 * away. A sharp poster found while the card is already showing only takes over if it's ready within
 * a moment of the card appearing (or Cinemana's isn't there yet): never a swap seconds later. The
 * next time the card shows, it's the sharp one from the start.
 */
@Composable
private fun PosterPicture(video: Video, preferArabic: Boolean) {
    val sharp = rememberSharpPoster(video)
    val cinemana = listOf(video.imgMediumThumbObjUrl, video.imgObjUrl, video.imgThumbObjUrl)
    val appeared = remember(video.id) { android.os.SystemClock.uptimeMillis() }
    val baseShown = remember(video.id) { mutableStateOf(false) }
    // medium → full → small version; the title card only if Cinemana has no working image at all
    FallbackImage(
        if (sharp.second) listOfNotNull(sharp.first) + cinemana else cinemana,
        video.title(preferArabic), Modifier.fillMaxSize(), moreFor = video.showId.takeIf { it.isNotBlank() },
        onLoaded = { baseShown.value = true },
    ) { TitleArt(video.title(preferArabic)) }
    val late = sharp.first
    if (!sharp.second && late != null) {
        val ctx = androidx.compose.ui.platform.LocalContext.current
        val reveal = remember(late) { mutableStateOf(false) }
        AsyncImage(
            model = remember(late) { coil.request.ImageRequest.Builder(ctx).data(late).crossfade(300).build() },
            contentDescription = null, contentScale = ContentScale.Crop,
            onSuccess = {
                if (!baseShown.value || android.os.SystemClock.uptimeMillis() - appeared < SWAP_WINDOW_MS) reveal.value = true
            },
            modifier = Modifier.fillMaxSize().graphicsLayer { alpha = if (reveal.value) 1f else 0f },
        )
    }
}

/**
 * Landscape card (Continue watching, episodes, wide rows). The same rules everywhere: the bar at the
 * bottom shows how much was watched (full = watched), the badge says what the card is (UP NEXT, NEW
 * EPISODE…), and the ▶ in the middle shows on the highlighted card when OK plays it ([playable]).
 */
@Composable
fun WideCard(
    title: String,
    subtitle: String?,
    image: String?,
    progress: Float,
    modifier: Modifier = Modifier,
    badge: String? = null,
    badgeIcon: ImageVector? = null,            // drawn before the badge's words (the WATCHED check)
    note: String? = null,                      // a detail in the opposite top corner (an episode's length)
    playable: Boolean = false,
    focusKey: String? = null,
    onFocus: () -> Unit = {},
    onMenu: (() -> Unit)? = null,
    fallbackImages: List<String?> = emptyList(),
    moreFor: String? = null,
    art: (@Composable () -> Unit)? = null,     // drawn instead of a picture (numbered episode tiles)
    tile: (@Composable () -> Unit)? = null,    // shown if the picture fails (instead of the title card)
    scrollTitle: Boolean = true,               // a long title slides along while the card is highlighted
    scrollSubtitle: Boolean = false,           // … and the line under it (an episode's name)
    onClick: () -> Unit,
) {
    var cardFocused by remember { mutableStateOf(false) }
    Column(modifier.width(Ui.Wide)) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .restoreFocus(focusKey)
                .onFocusChanged { cardFocused = it.hasFocus }
                .tvFocusable(ringOutside = true, onFocus = onFocus, onMenu = onMenu, onClick = { focusKey?.let { FocusRestore.save(it) }; onClick() })
                .background(C.Surface)
        ) {
            if (art != null) art() else FallbackImage(listOf(image) + fallbackImages, title, Modifier.fillMaxSize(), moreFor = moreFor) { if (tile != null) tile() else TitleArt(title) }
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.75f)))))
            if (badge != null) CardBadge(badge, Modifier.align(Alignment.TopStart).padding(10.dp), icon = badgeIcon)
            if (note != null) CardNote(note, Modifier.align(Alignment.TopEnd).padding(10.dp))
            if (progress > 0f) ProgressStrip(if (progress >= 0.999f) 1f else progress, Modifier.align(Alignment.BottomStart))
            if (playable) {
                val shown by animateFloatAsState(if (cardFocused) 1f else 0f, androidx.compose.animation.core.tween(Motion.HIGHLIGHT_MS), label = "play")
                if (shown > 0f) Icon(
                    Icons.Default.PlayArrow, null, tint = Color.White,
                    modifier = Modifier.align(Alignment.Center).graphicsLayer { alpha = shown }.size(44.dp)
                        .background(Color.Black.copy(alpha = 0.45f), Ui.Pill).padding(8.dp)
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        CardTitleText(title, scrollTitle && cardFocused)
        // always reserve the subtitle line (fixed card height → rows never change height while scrolling)
        if (scrollSubtitle) CardTitleText(subtitle.orEmpty(), cardFocused, style = Txt.cardMeta)
        else Text(subtitle?.takeIf { it.isNotBlank() } ?: " ", style = Txt.cardMeta, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * A card's title on one line, with "…" where it doesn't fit. On the highlighted card ([focused]) a title
 * too long for the card slides along until its end shows, rests, and slides back, so every title can
 * be read in full. It starts and slides in the title's own reading direction (an Arabic title from its
 * right edge, an English one from its left), in either layout, so nothing jumps when the card lights up.
 */
@Composable
fun CardTitleText(
    text: String,
    focused: Boolean,
    modifier: Modifier = Modifier,
    style: androidx.compose.ui.text.TextStyle = Txt.cardTitle,
) {
    val shown = text.ifBlank { " " }
    if (!focused) {
        Text(shown, style = style, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = modifier)
        return
    }
    val layoutRtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
    val rtl = remember(shown, layoutRtl) { readsRightToLeft(shown) ?: layoutRtl }
    val shift = remember(shown) { androidx.compose.animation.core.Animatable(0f) }
    val over = remember(shown) { IntArray(1) }        // how much wider than the card the title is (px)
    val speed = with(androidx.compose.ui.platform.LocalDensity.current) { 42.dp.toPx() }   // px a second
    LaunchedEffect(shown) {
        kotlinx.coroutines.delay(900)                 // read the start first
        while (true) {
            val d = over[0]
            if (d <= 0) break                         // it fits: nothing to slide
            shift.animateTo(
                d.toFloat(),
                androidx.compose.animation.core.tween((d / speed * 1000).toInt().coerceIn(400, 9000), easing = androidx.compose.animation.core.LinearEasing),
            )
            kotlinx.coroutines.delay(1500)
            shift.animateTo(0f, androidx.compose.animation.core.tween(450, easing = androidx.compose.animation.core.FastOutSlowInEasing))
            kotlinx.coroutines.delay(1800)
        }
    }
    Text(
        shown, style = style, maxLines = 1, softWrap = false,
        modifier = modifier.clipToBounds().layout { m, c ->
            // the whole title on one line; the card shows as much of it as fits
            val p = m.measure(c.copy(minWidth = 0, maxWidth = androidx.compose.ui.unit.Constraints.Infinity))
            val w = c.constrainWidth(p.width)
            over[0] = p.width - w
            layout(w, p.height) {
                // the slide only moves the drawing (no new layout on every frame)
                p.placeWithLayer(if (rtl) w - p.width else 0, 0) { translationX = if (rtl) shift.value else -shift.value }
            }
        },
    )
}

/** The reading direction of [s] from its first letter: true = right to left (Arabic…), null = no letters. */
fun readsRightToLeft(s: String): Boolean? {
    for (ch in s) when (Character.getDirectionality(ch)) {
        Character.DIRECTIONALITY_RIGHT_TO_LEFT, Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC -> return true
        Character.DIRECTIONALITY_LEFT_TO_RIGHT -> return false
    }
    return null
}

/** Image addresses that failed this session (never retried while scrolling). */
object BrokenImages {
    val urls: MutableSet<String> = java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap())
}

/**
 * Shows the first working image of [urls]: when one fails to load, the next version is tried
 * (Cinemana sometimes lists a medium image that doesn't exist). [fallback] only if none work.
 */
@Composable
fun FallbackImage(
    urls: List<String?>,
    contentDescription: String?,
    modifier: Modifier,
    moreFor: String? = null,          // title id: when every picture fails, ask its details for more
    onLoaded: (() -> Unit)? = null,   // a picture is showing
    fallback: @Composable () -> Unit,
) {
    var extra by remember(urls, moreFor) { mutableStateOf(moreFor?.let { MorePictures.known(it) }.orEmpty()) }
    val list = remember(urls, extra) { (urls.mapNotNull { it?.takeIf { u -> u.isNotBlank() } } + extra).distinct() }
    fun firstFrom(i: Int): Int { var k = i; while (k < list.size && list[k] in BrokenImages.urls) k++; return k }
    var index by remember(list) { mutableIntStateOf(firstFrom(0)) }
    if (index >= list.size) {
        if (moreFor != null) LaunchedEffect(moreFor) {
            val found = MorePictures.lookUp(moreFor)
            if (found.any { it !in list }) extra = found
        }
        fallback(); return
    }
    val url = list[index]
    AsyncImage(
        model = url, contentDescription = contentDescription, contentScale = ContentScale.Crop,
        onSuccess = { onLoaded?.invoke() },
        onError = { BrokenImages.urls += url; index = firstFrom(index + 1) },
        modifier = modifier,
    )
}

/** Pictures found on a title's own page for cards whose pictures don't work (asked once per title). */
object MorePictures {
    private val found = java.util.concurrent.ConcurrentHashMap<String, List<String>>()
    fun known(id: String): List<String>? = found[id]
    suspend fun lookUp(id: String): List<String> =
        found[id] ?: com.cinematv.app.CinemaApp.instance.repo.picturesOf(id).also { found[id] = it }
}

/** Numbered tile for an episode that has no picture of its own (Cinemana often repeats the show's). */
@Composable
fun EpisodeTile(number: Int, modifier: Modifier = Modifier, dimmed: Boolean = false, big: Boolean = false) {
    Box(
        modifier.fillMaxSize().background(Brush.linearGradient(listOf(C.SurfaceHi, C.Surface))),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            "\u2066${number}\u2069", color = if (dimmed) C.TextDim else Color.White,
            fontSize = if (big) 44.sp else 26.sp, fontWeight = FontWeight.Black,
        )
    }
}


/** Stand-in for a missing poster: the title on a styled background. */
@Composable
fun TitleArt(title: String) {
    Box(
        Modifier.fillMaxSize().background(
            Brush.linearGradient(listOf(C.SurfaceHi, C.Surface, C.Accent.copy(alpha = 0.35f)))
        ).padding(12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            title.ifBlank { "CINEMANA" }, color = C.Text, fontWeight = FontWeight.Bold, fontSize = 17.sp,
            maxLines = 4, overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            lineHeight = 21.sp,
        )
    }
}

@Composable
fun ProgressStrip(progress: Float, modifier: Modifier = Modifier) {
    // Inset from the card edges so the white highlight outline never covers it.
    Box(
        modifier.padding(horizontal = 10.dp, vertical = 10.dp).fillMaxWidth().height(5.dp)
            .clip(Ui.Pill).background(Color.Black.copy(alpha = 0.55f))
    ) {
        Box(Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).fillMaxHeight().clip(Ui.Pill).background(C.Accent))
    }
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
    onFocus: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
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
            .background(bg)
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
                    drawRoundRect(C.Accent, topLeft = androidx.compose.ui.geometry.Offset(inset, y), size = androidx.compose.ui.geometry.Size(w * progress.coerceIn(0f, 1f), h), cornerRadius = r)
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
        if (words) Text(text, color = fg, style = MaterialTheme.typography.labelLarge, maxLines = 1, softWrap = false)
    }
}

@Composable
fun Chip(text: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val bg by androidx.compose.animation.animateColorAsState(
        when { focused -> Color.White; selected -> C.Accent; else -> C.SurfaceHi }, androidx.compose.animation.core.tween(Motion.HIGHLIGHT_MS), label = "chip",
    )
    val fg = if (focused) Color.Black else Color.White
    Text(
        text, color = fg, style = MaterialTheme.typography.labelLarge, maxLines = 1, softWrap = false,
        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        modifier = modifier
            .clip(Ui.Pill)
            .background(bg)
            .pageSpot().clickable(interactionSource = source, indication = null, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp)
    )
}

/**
 * A titled row of titles with a fixed highlight (see [TvRow]). [home]: a Home row (goes round, loads
 * the rest of its category as you near the end, Back returns to its first card). [bothWays]: goes round
 * to the left too (More like this: no first or last title). [episodePrefixOf]: words before a card's
 * episode line ("Up next: ").
 */
@Composable
fun MediaRow(
    title: String,
    items: List<Video>,
    preferArabic: Boolean,
    progressOf: (String) -> Float? = { null },
    onFocus: (Video) -> Unit,
    onClick: (Video) -> Unit,
    wide: Boolean = false,
    showEpisode: Boolean = false,
    episodePrefixOf: (Video) -> String = { "" },
    focusKeyPrefix: String? = null,
    home: Boolean = false,
    bothWays: Boolean = false,
    complete: Boolean = true,
    onNearEnd: (() -> Unit)? = null,
    menuExtra: (Video) -> List<DialogAction> = { emptyList() },   // more options on a card's ☰ (this row's own)
) {
    // Cards fade in one after another (a quick ripple) the first time the row appears; not while an
    // arrow is held (rows racing past would only flicker).
    val firstShow = remember { mutableStateOf(!KeyLog.holding()) }
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(900); firstShow.value = false }
    val unique = remember(items) { items.distinctBy { it.id } }
    // the cards further along the row get their pictures ready while you look at the first ones
    LaunchedEffect(unique, wide) { if (wide) PosterWarmer.prefetch(unique.mapNotNull { it.poster }) else PosterWarmer.warm(unique) }
    // Entering the row returns to the card you left here; the first time, to its first card.
    val mem = rememberFocusMemory(focusKeyPrefix?.let { "row:$it" })
    Column(Modifier.fillMaxWidth().padding(bottom = Ui.RowSpace)) {
        RowTitle(title)
        TvRow(
            unique, key = { it.id }, frame = if (wide) CardFrames.Wide else CardFrames.Poster, memory = mem,
            home = home, bothWays = bothWays, complete = complete, onNearEnd = onNearEnd,
        ) { v, index, slot ->
            val key = focusKeyPrefix?.let { "$it/$slot" }
            val returning = key != null && FocusRestore.isTarget(key)
            val reveal = remember { androidx.compose.animation.core.Animatable(if (firstShow.value && index in 0 until 8 && !returning) 0f else 1f) }
            LaunchedEffect(Unit) {
                if (reveal.value < 1f) { kotlinx.coroutines.delay(index * 45L); reveal.animateTo(1f, androidx.compose.animation.core.tween(Motion.IN_MS)) }
            }
            // (only a fade: a card that moved while it appeared would be brought to the wrong place)
            Box(Modifier.graphicsLayer { alpha = reveal.value }) {
                if (wide) WideCard(
                    v.title(preferArabic), v.year, v.poster, progressOf(v.id) ?: 0f, focusKey = key,
                    fallbackImages = listOf(v.imgMediumThumbObjUrl, v.imgThumbObjUrl), moreFor = v.showId.takeIf { it.isNotBlank() },
                    onFocus = { Prefetch.onFocus(v); onFocus(v) }, onMenu = { QuickOptions.forVideo(v, preferArabic, menuExtra(v)) }, onClick = { onClick(v) },
                )
                else PosterCard(
                    v, preferArabic, progress = progressOf(v.id), showEpisode = showEpisode, episodePrefix = episodePrefixOf(v),
                    focusKey = key, onFocus = { onFocus(v) }, onMenu = { QuickOptions.forVideo(v, preferArabic, menuExtra(v)) }, onClick = { onClick(v) },
                )
            }
        }
    }
}

/** Title above a row of cards: same size, margin and gap on every page. */
@Composable
fun RowTitle(title: String, modifier: Modifier = Modifier) {
    Text(
        title, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
        modifier = modifier.padding(start = Ui.Edge, end = Ui.Edge, bottom = 10.dp),
    )
}

@Composable
fun ErrorState(message: String, onRetry: () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        EmptyState(Icons.Default.CloudOff, message, t("Try again"), onAction = onRetry)
    }
}

/** Collapsible side navigation rail. It overlays the content (nothing behind it moves). */
data class RailItem(val key: String, val label: String, val icon: ImageVector)

val RAIL_COLLAPSED = 84.dp

/** Lets the main screen know whether the side menu is open, and close it (Back). */
class RailController {
    internal var closer: (() -> Unit)? = null
    /** On the page area (a focus group that remembers its last highlighted item). */
    val page = FocusRequester()
    var isOpen by mutableStateOf(false)
        internal set
    /** Gives the highlight back to the page. */
    fun close() { closer?.invoke() }
}

@Composable
fun SideRail(
    items: List<RailItem>,
    selected: String,
    onSelect: (String) -> Unit,
    controller: RailController? = null,
    onReselect: (String) -> Boolean = { false },     // the page you're on, chosen again: true when it starts over by itself
    header: @Composable (Boolean) -> Unit,
) {
    var railFocus by remember { mutableStateOf(false) }
    // The menu only opens when you press ◀ into it (▶ in Arabic). If the highlight lands on it any
    // other way (app starting, a page reloading, a card disappearing) it is handed straight back to
    // the page and the menu never opens.
    val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
    val towardMenu = if (rtl) android.view.KeyEvent.KEYCODE_DPAD_RIGHT else android.view.KeyEvent.KEYCODE_DPAD_LEFT
    val toPage = if (rtl) androidx.compose.ui.focus.FocusDirection.Left else androidx.compose.ui.focus.FocusDirection.Right
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    var userOpened by remember { mutableStateOf(false) }
    /**
     * Puts the highlight back on the page without imitating a key press: the item you were on (if it
     * is still on screen), else the page's top. False when the page has nothing to highlight yet.
     */
    fun backToPage(): Boolean =
        FocusMemories.page.requestLast() || runCatching { controller?.page?.requestFocus() }.isSuccess
    LaunchedEffect(railFocus) {
        if (!railFocus) { userOpened = false; return@LaunchedEffect }
        if (KeyLog.recent(towardMenu)) { userOpened = true; return@LaunchedEffect }
        // Landed here by accident (a page reloading, a card disappearing): hand it back.
        repeat(15) { i ->
            kotlinx.coroutines.delay(if (i == 0) 20 else 100)
            if (!railFocus || userOpened) return@LaunchedEffect
            if (KeyLog.recent(towardMenu)) { userOpened = true; return@LaunchedEffect }
            backToPage()
        }
    }
    val hasFocus = railFocus && userOpened && !FocusRestore.restoring
    val scope = rememberCoroutineScope()
    var handOver by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    /**
     * A section was chosen: the menu closes at once. The page you're already on gets the highlight back
     * where you were; a new page takes it itself (its first card, Home's Play, Search's keyboard,
     * Settings' first category). Until the page has something to highlight (still loading) the app
     * keeps offering it the highlight, at its top, and stops for good once the page has it or you open
     * the menu again yourself. Nothing here imitates a key press.
     */
    fun choose(key: String) {
        userOpened = false
        // The page you're on, chosen again: Home starts over (back to its top, where it puts the highlight
        // itself); any other page gets the highlight back where you were.
        val startsOver = key == selected && onReselect(key)
        if (key == selected && !startsOver && FocusMemories.page.requestLast()) return
        PageEntry.request(key)
        if (key != selected) onSelect(key)
        handOver?.cancel()
        handOver = scope.launch {
            repeat(150) { i ->
                kotlinx.coroutines.delay(100)
                if (!railFocus || userOpened) return@launch
                // A poster page waits up to 3 s for its first poster (it takes the highlight itself);
                // other pages get offered their top after a moment.
                val after = if (PageEntry.isGrid(key)) 30 else 5
                if (i >= after && i % 3 == 2) runCatching { controller?.page?.requestFocus() }
            }
        }
    }
    // Opening the menu yourself cancels any pending "first card" for the page.
    LaunchedEffect(userOpened) { if (userOpened) PageEntry.done() }
    val ease = androidx.compose.animation.core.FastOutSlowInEasing
    val width by animateDpAsState(if (hasFocus) 236.dp else RAIL_COLLAPSED, androidx.compose.animation.core.tween(260, easing = ease), label = "rail")
    val open by animateFloatAsState(if (hasFocus) 1f else 0f, androidx.compose.animation.core.tween(260, easing = ease), label = "railOpen")
    val requesters = remember(items) { items.associate { it.key to FocusRequester() } }
    // Entering the menu always lands on the section you're in (plain focus request, no experimental APIs).
    val currentSelected by rememberUpdatedState(selected)
    SideEffect {
        controller?.isOpen = hasFocus
        controller?.closer = { if (!backToPage()) focusManager.moveFocus(toPage) }
    }
    LaunchedEffect(hasFocus) {
        if (hasFocus) runCatching { requesters[currentSelected]?.requestFocus() }
    }

    Box(Modifier.fillMaxHeight()) {
        // soft shadow that fades in over the content while the menu is open
        if (open > 0.01f) Box(
            Modifier.fillMaxHeight().width(width + 260.dp).background(
                startToEndGradient(listOf(Color.Black.copy(alpha = 0.85f * open), Color.Black.copy(alpha = 0.45f * open), Color.Transparent))
            )
        )
        Column(
            Modifier
                .fillMaxHeight()
                .width(width)
                .background(androidx.compose.ui.graphics.lerp(C.Bg, Color(0xFF050507), open))
                .onFocusChanged { railFocus = it.hasFocus }
                // Entering the menu with the arrows lands straight on the section you're in (no other item
                // lights up first); a request made by the app itself goes exactly where it was asked to.
                .focusProperties {
                    enter = { if (it == androidx.compose.ui.focus.FocusDirection.Enter) FocusRequester.Default else requesters[currentSelected] ?: FocusRequester.Default }
                }
                .focusGroup()
                // If the highlight is stuck on the closed menu (the page had nothing to take it back),
                // any press other than "toward the page" opens the menu instead of moving an invisible highlight.
                .onPreviewKeyEvent { e ->
                    if (e.type != androidx.compose.ui.input.key.KeyEventType.KeyDown || !railFocus) return@onPreviewKeyEvent false
                    val code = e.nativeKeyEvent.keyCode
                    val towardPage = if (rtl) android.view.KeyEvent.KEYCODE_DPAD_LEFT else android.view.KeyEvent.KEYCODE_DPAD_RIGHT
                    when {
                        // ▶ out of the menu (open or not): back to the item you were on, else the page's top
                        code == towardPage -> { userOpened = false; backToPage() || focusManager.moveFocus(toPage); true }
                        // The highlight is stuck on the closed menu: any other press opens the menu instead
                        // of moving an invisible highlight.
                        !userOpened && code != android.view.KeyEvent.KEYCODE_BACK -> { userOpened = true; false }
                        else -> false
                    }
                }
                .verticalScroll(rememberScrollState())   // short screens (phones) can still reach every item
                .padding(vertical = 20.dp, horizontal = 14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            header(hasFocus)
            Spacer(Modifier.height(14.dp))
            items.forEach { item ->
                val source = remember { MutableInteractionSource() }
                val focused by source.collectIsFocusedAsState()
                val isSel = item.key == selected
                val bg by androidx.compose.animation.animateColorAsState(
                    if (focused) Color.White else Color.Transparent, androidx.compose.animation.core.tween(Motion.HIGHLIGHT_MS), label = "railBg",
                )
                Row(
                    Modifier
                        .fillMaxWidth()
                        .focusRequester(requesters.getValue(item.key))
                        .clip(Ui.ShapeM)
                        .background(bg)
                        .clickable(interactionSource = source, indication = null) { choose(item.key) }
                        .padding(start = 10.dp, end = 14.dp, top = 10.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // small red marker on the section you're in
                    val marker by animateFloatAsState(if (isSel && !focused) 1f else 0f, androidx.compose.animation.core.tween(200), label = "mark")
                    Box(
                        Modifier.offset(x = (-10).dp).width(4.dp).height(20.dp)
                            .graphicsLayer { alpha = marker; scaleY = 0.4f + 0.6f * marker }
                            .background(C.Accent, Ui.Pill)
                    )
                    Box(contentAlignment = Alignment.CenterStart) {
                        Icon(
                            item.icon, item.label,
                            tint = when { focused -> Color.Black; isSel -> Color.White; else -> C.TextDim },
                            modifier = Modifier.size(24.dp)
                        )
                    }
                    androidx.compose.animation.AnimatedVisibility(
                        visible = hasFocus,
                        enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(Motion.IN_MS, delayMillis = 60)),
                        exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(90)),
                    ) {
                        Text(
                            t(item.label), color = if (focused) Color.Black else if (isSel) Color.White else C.TextDim,
                            style = MaterialTheme.typography.titleMedium, maxLines = 1, softWrap = false,
                            modifier = Modifier.padding(start = 16.dp),
                        )
                    }
                }
            }
        }
    }
}

/**
 * A row of collections (franchises): each card shows the collection's poster (else its first title's)
 * with its name and how many titles it has. OK opens its titles.
 */
@Composable
fun CollectionsRow(
    title: String,
    items: List<com.cinematv.app.data.model.CollectionItem>,
    focusKeyPrefix: String,
    onFocus: (com.cinematv.app.data.model.CollectionItem) -> Unit,
    onClick: (com.cinematv.app.data.model.CollectionItem) -> Unit,
) {
    val unique = remember(items) { items.filter { !it.id.isNullOrBlank() }.distinctBy { it.id } }
    LaunchedEffect(unique) { PosterWarmer.prefetch(unique.mapNotNull { collectionPictures(it).firstOrNull() }) }
    val mem = rememberFocusMemory("row:$focusKeyPrefix")
    Column(Modifier.fillMaxWidth().padding(bottom = Ui.RowSpace)) {
        RowTitle(title)
        // a Home row: goes round, Back returns to the first collection
        TvRow(unique, key = { it.id.orEmpty() }, frame = CardFrames.Poster, memory = mem, home = true) { c, _, slot ->
            val key = "$focusKeyPrefix/$slot"
            Column(Modifier.width(Ui.Poster)) {
                Box(
                    Modifier.fillMaxWidth().aspectRatio(2f / 3f).restoreFocus(key)
                        .tvFocusable(
                            ringOutside = true,
                            onFocus = { onFocus(c) },
                            onClick = { FocusRestore.save(key); onClick(c) },
                        )
                        .background(C.Surface)
                ) {
                    FallbackImage(collectionPictures(c), c.name, Modifier.fillMaxSize()) { TitleArt(c.name) }
                }
                Spacer(Modifier.height(12.dp))
                // the name on up to two lines, like the posters' titles
                CardTextBlock(lines = 3) {
                    Text(c.name.ifBlank { " " }, style = Txt.cardTitle, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    val count = c.content?.size ?: 0
                    Text(
                        if (count > 0) "\u2066$count\u2069 " + com.cinematv.app.ui.t("titles") else com.cinematv.app.ui.t("Collection"),
                        style = Txt.cardMeta, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/** A collection card's pictures, best first: the collection's own poster, else its first title's. */
fun collectionPictures(c: com.cinematv.app.data.model.CollectionItem): List<String> {
    val first = c.content?.firstOrNull()
    return listOf(c.imgMediumThumbObjUrl, c.imgObjUrl, c.imgThumbObjUrl, first?.imgMediumThumbObjUrl, first?.imgObjUrl)
        .mapNotNull { it?.takeIf { u -> u.isNotBlank() } }
}

/** Small round icon button (carousel arrows etc.). */
@Composable
fun RoundIconButton(icon: ImageVector, description: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val scale by animateFloatAsState(if (focused) Motion.GROW_ROUND else 1f, Motion.Grow, label = "rib")
    val bg by androidx.compose.animation.animateColorAsState(
        if (focused) Color.White else Color.White.copy(alpha = 0.12f), androidx.compose.animation.core.tween(Motion.HIGHLIGHT_MS), label = "ribBg",
    )
    Box(
        modifier
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .size(40.dp)
            .clip(Ui.Pill)
            .background(bg)
            .pageSpot().clickable(interactionSource = source, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, description, tint = if (focused) Color.Black else Color.White, modifier = Modifier.size(24.dp))
    }
}

/** Round photo + name + role, used in t("Cast & crew"). */
@Composable
fun PersonCard(person: com.cinematv.app.data.model.Person, focusKey: String? = null, modifier: Modifier = Modifier, onClick: () -> Unit) {
    var cardFocused by remember { mutableStateOf(false) }
    Column(modifier.width(112.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(96.dp)
                .restoreFocus(focusKey)
                .onFocusChanged { cardFocused = it.hasFocus }
                .tvFocusable(shape = Ui.Pill, focusedScale = Motion.GROW_ROUND, onClick = { focusKey?.let { FocusRestore.save(it) }; onClick() })
                .background(C.SurfaceHi, Ui.Pill),
            contentAlignment = Alignment.Center,
        ) {
            Text(person.name.take(1).uppercase(), color = C.TextDim, fontSize = 32.sp, fontWeight = FontWeight.Bold)
            var failed by remember(person.image) { mutableStateOf(false) }
            if (!person.image.isNullOrBlank() && !failed) AsyncImage(
                model = person.image, contentDescription = person.name, contentScale = ContentScale.Crop,
                onError = { failed = true },
                modifier = Modifier.fillMaxSize().clip(Ui.Pill),
            )
        }
        Spacer(Modifier.height(8.dp))
        CardTitleText(person.name, cardFocused, style = Txt.cardTitle.copy(fontSize = 14.sp))
        Text(person.role.takeIf { it.isNotBlank() }?.let { com.cinematv.app.ui.t(it) } ?: " ", style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}


/**
 * The card's sharp poster (TMDB) when Settings → Pictures allows it, at card size: (address, known
 * when the card appeared). Not known yet: looked up for cards you rest on for a moment (usually
 * [PosterWarmer] has done it already).
 */
@Composable
fun rememberSharpPoster(video: Video): Pair<String?, Boolean> {
    val on = PictureSettings.hdPosters
    val repo = com.cinematv.app.CinemaApp.instance.repo
    // a series often comes as one of its episodes: its card shows its season's poster (or the show's)
    val id = video.showId
    val season = if (PictureSettings.seasonPosters && video.isEpisode) video.seasonNo else 0
    val known = remember(id, season, on) { if (on) repo.backdrops.cachedPoster(video, season)?.takeIf { it.isNotEmpty() } else null }
    val url by produceState(known, id, season, on) {
        if (!on || value != null) return@produceState
        // found meanwhile (by the warmer, or the saved list finished reading)
        repo.backdrops.cachedPoster(video, season)?.let { value = it.ifEmpty { null }; return@produceState }
        kotlinx.coroutines.delay(250)
        value = runCatching { repo.backdrops.poster(video, season) { repo.cachedInfo(id) ?: repo.info(id) } }.getOrNull()
    }
    return url?.let { repo.backdrops.cardPoster(it) } to (known != null)
}

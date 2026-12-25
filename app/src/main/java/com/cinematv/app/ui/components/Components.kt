@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.cinematv.app.ui.components

import androidx.compose.animation.core.animateDpAsState
import com.cinematv.app.ui.t
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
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
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.zIndex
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
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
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
import androidx.compose.foundation.layout.widthIn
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

/** "DUBBED" for a copy dubbed into Arabic (known from its name, or once its sharp poster was looked up); null otherwise. */
@Composable
fun dubbedLabel(video: Video): String? {
    if (!video.isArabicAudio) return null
    val backdrops = com.cinematv.app.CinemaApp.instance.repo.backdrops
    val learnt by backdrops.languagesChanged.collectAsState()
    val dubbed = remember(video.id, learnt) { backdrops.isDubbed(video) }
    return if (dubbed) com.cinematv.app.ui.t("DUBBED") else null
}

/**
 * Landscape card (every card of the app: titles' wide cards, Continue watching, episodes). The same
 * rules everywhere:
 *  - the top corner opposite the title (top right; top left in Arabic) says what the card is: its
 *    badge (UP NEXT, NEW EPISODE, WATCHED, DUBBED…), and a short detail before it ([note]: a year);
 *  - the bottom says where you are: a bar across the card of how much was watched ([progress], only
 *    where it means something: Continue watching, History and a title's episodes) with the time left at
 *    its far end, or just the length of what isn't started ([time]), and History's episode ([label]) at
 *    its start, over a darker bottom;
 *  - the title's name or logo goes on the picture itself (see [BannerArt]).
 *
 * [lines] under the picture: 0 (a title's card: its name is on the picture), 1 (Continue watching and
 * episodes: [subtitle], an episode's number and name) or 2 ([title] and [subtitle]). The room for them
 * is always kept, so every card of a row is the same height. [width]: null fills a grid's cell.
 * [shade]: the picture darkens towards its bottom (episode pictures).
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
    note: String? = null,                      // a short detail before the badge (a year)
    time: String? = null,                      // at the bottom: the time left (beside the bar), or a length
    label: String? = null,                     // at the bottom's start: the episode ("S2 · E4"; History)
    focusKey: String? = null,
    onFocus: () -> Unit = {},
    onMenu: (() -> Unit)? = null,
    fallbackImages: List<String?> = emptyList(),
    moreFor: String? = null,
    art: (@Composable () -> Unit)? = null,     // drawn instead of a picture (a title's card, numbered episode tiles)
    tile: (@Composable () -> Unit)? = null,    // shown if the picture fails (instead of the title card)
    scrollTitle: Boolean = true,               // a long title slides along while the card is highlighted
    scrollSubtitle: Boolean = false,           // … and the line under it (an episode's name)
    width: Dp? = Ui.Wide,
    lines: Int = 2,
    shade: Boolean = true,
    onClick: () -> Unit,
) {
    var cardFocused by remember { mutableStateOf(false) }
    val bottomLine = progress > 0f || time != null || label != null
    // where the badge goes: the top corner opposite the title, unless the picture has writing there (see BannerArt)
    val badgePlace = remember { BadgePlace() }
    badgePlace.wanted = badge != null || note != null
    badgePlace.bottomFree = !bottomLine
    // how much of the card's end the badge takes: a name in its corner's band ends before it (see BannerArt)
    badgePlace.room = badgeRoom(badge, badgeIcon != null, note)
    Column(modifier.then(if (width != null) Modifier.width(width) else Modifier.fillMaxWidth())) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .restoreFocus(focusKey)
                .onFocusChanged { cardFocused = it.hasFocus }
                .tvFocusable(ringOutside = true, onFocus = onFocus, onMenu = onMenu, onClick = { focusKey?.let { FocusRestore.save(it) }; onClick() })
                .background(C.Surface)
        ) {
            // the picture and its shade as one layer, so the card's rounded corners cut them cleanly (only
            // when there is a shade: a layer per card costs a little on the TV)
            Box(
                Modifier.fillMaxSize().then(
                    if (bottomLine || shade) Modifier.graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
                    else Modifier
                )
            ) {
                if (art != null) CompositionLocalProvider(LocalBadgePlace provides badgePlace) { art() }
                else FallbackImage(listOf(image) + fallbackImages, title, Modifier.fillMaxSize(), moreFor = moreFor) { if (tile != null) tile() else TitleArt(title) }
                // where the bar and the time go, the bottom darkens well (they read over any picture)
                if (bottomLine) Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.45f to Color.Transparent, 0.75f to Color.Black.copy(alpha = 0.45f), 1f to Color.Black.copy(alpha = 0.85f))))
                else if (shade) Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.75f)))))
            }
            if (badge != null || note != null) Row(
                Modifier.align(
                    when (badgePlace.at) {
                        BadgeAt.TOP_END -> Alignment.TopEnd
                        BadgeAt.TOP_START -> Alignment.TopStart
                        BadgeAt.BOTTOM_END -> Alignment.BottomEnd
                    }
                ).padding(BADGE_INSET),
                horizontalArrangement = Arrangement.spacedBy(BADGE_GAP), verticalAlignment = Alignment.CenterVertically,
            ) {
                note?.let { CardNote(it) }
                badge?.let { CardBadge(it, icon = badgeIcon) }
            }
            if (bottomLine) CardProgress(progress, time, Modifier.align(Alignment.BottomStart), label, poster = { badgePlace.poster })
            // the cards without the highlight sit a little in the dark; the highlighted one comes into the light at
            // once and the one it left fades back gently (read when drawn: nothing else is redrawn)
            val dim by animateFloatAsState(
                if (cardFocused) 0f else Ui.IdleDim, tween(if (cardFocused) Motion.HIGHLIGHT_MS else Motion.IN_MS), label = "dim",
            )
            Box(Modifier.matchParentSize().drawBehind { if (dim > 0f) drawRect(Color.Black, alpha = dim) })
        }
        if (lines > 0) Spacer(Modifier.height(8.dp))
        if (lines >= 2) CardTitleText(title, scrollTitle && cardFocused)
        // always reserve the line (fixed card height → rows never change height while scrolling)
        if (lines >= 1) {
            if (scrollSubtitle) CardTitleText(subtitle.orEmpty(), cardFocused, style = if (lines == 1) Txt.cardLine else Txt.cardMeta)
            else Text(subtitle?.takeIf { it.isNotBlank() } ?: " ", style = if (lines == 1) Txt.cardLine else Txt.cardMeta, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Where a card's badge goes (see [WideCard]). */
enum class BadgeAt { TOP_END, TOP_START, BOTTOM_END }

/**
 * A card's badge place, set by its picture ([BannerArt]): the top corner opposite the title, unless the text
 * reader found writing there (a title written at the top of the picture); then the other top corner, else the
 * bottom one when the card's bottom is free. [wanted]: the card has a badge (only then is the picture read for it).
 * [poster]: the card shows its title's poster at its end ([PosterBanner]); its bottom keeps clear of it.
 * [room]: how much of the card's end the badge takes ([badgeRoom]); the title's name, when it's in the same band (the
 * top, or the bottom), ends before it.
 */
class BadgePlace {
    var at by mutableStateOf(BadgeAt.TOP_END)
    var poster by mutableStateOf(false)
    var room by mutableStateOf(0.dp)
    internal var wanted = false
    internal var bottomFree = true
}

val LocalBadgePlace = staticCompositionLocalOf<BadgePlace?> { null }

/**
 * The bottom of a card: a bar across the card of how much was watched ([progress], 0 = none), with the
 * time at its far end ("15m left"); not started, the time alone at the far end (a length: "44m"). [label]
 * (History: the episode, "S2 · E4") comes first, at the start. The bar is a dim see-through track with
 * round ends; what was watched is a red segment, never shorter than a short dash (a title barely started
 * never shows a dot). Mirrored in Arabic.
 *
 * [poster]: whether the card shows its title's poster at its end (a title with no wide picture: [PosterBanner]).
 * Then all of this stays beside the poster, as the title's name does (1.62 and before: the time was written over
 * the poster's bottom), and with the episode at the start there's no room for the time too: the bar says how far.
 */
@Composable
fun CardProgress(progress: Float, time: String?, modifier: Modifier = Modifier, label: String? = null, poster: () -> Boolean = { false }) {
    val besidePoster = poster()
    val shownTime = if (besidePoster && label != null && progress > 0f) null else time
    Row(
        modifier.fillMaxWidth()
            .then(if (besidePoster) Modifier.layout { m, c ->
                val p = m.measure(c.copy(minWidth = 0, maxWidth = (c.maxWidth - posterRoom(c.maxWidth)).coerceAtLeast(0)))
                layout(c.maxWidth, p.height) { p.placeRelative(0, 0) }
            } else Modifier)
            .padding(start = 12.dp, end = 12.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (label != null) {
            Text(label, style = Txt.cardTime, maxLines = 1, softWrap = false)
            Spacer(Modifier.width(10.dp))
        }
        if (progress > 0f) {
            BoxWithConstraints(Modifier.weight(1f).height(5.dp).clip(Ui.Pill).background(Color.White.copy(alpha = 0.28f))) {
                val done = (maxWidth * progress.coerceIn(0f, 1f)).coerceIn(CARD_BAR_MIN.coerceAtMost(maxWidth), maxWidth)
                Box(Modifier.width(done).fillMaxHeight().clip(Ui.Pill).background(C.Accent))
            }
            if (shownTime != null) Spacer(Modifier.width(10.dp))
        } else Spacer(Modifier.weight(1f))
        if (shownTime != null) Text(shownTime, style = Txt.cardTime, maxLines = 1, softWrap = false)
    }
}

/** The shortest red segment on a card's bar (a title just started). */
private val CARD_BAR_MIN = 10.dp

/**
 * A title's wide card, the same everywhere (Home's rows, the grids, search, More like this): its
 * picture with its name on it (see [BannerArt]), nothing under it. [line]: Continue watching's one line
 * under the card (the episode). [titleTop]: the name or logo small in the top corner, for cards that say
 * where you are at the bottom (Continue watching, History). A copy dubbed into Arabic says so (DUBBED)
 * unless another [badge] shows.
 */
@Composable
fun BannerCard(
    video: Video,
    ar: Boolean,
    modifier: Modifier = Modifier,
    width: Dp? = Ui.Wide,
    progress: Float = 0f,
    badge: String? = null,
    badgeIcon: ImageVector? = null,
    note: String? = null,
    time: String? = null,
    label: String? = null,
    line: String? = null,
    titleTop: Boolean = false,
    focusKey: String? = null,
    onFocus: () -> Unit = {},
    onMenu: (() -> Unit)? = null,
    art: (@Composable () -> Unit)? = null,     // another picture (Continue watching: the episode's own)
    onClick: () -> Unit,
) {
    val sign = badge ?: dubbedLabel(video)
    // the picture this card draws, for the room's colour while it's highlighted (see Covers); a card showing
    // another picture (Continue watching: the episode's own, or the plain one) gives its title's own instead
    val cover = remember(video.showId) { CardCover(video.showId) }
    val ownPicture = art == null && !titleTop
    if (!ownPicture && cover.lit.value) TitleCover(video, ar, cover)
    androidx.compose.runtime.CompositionLocalProvider(LocalCardCover provides cover.takeIf { ownPicture }) {
        WideCard(
            title = cardName(video, ar), subtitle = line, image = null, progress = progress, modifier = modifier,
            badge = sign, badgeIcon = if (badge != null) badgeIcon else null, note = note, time = time, label = label, focusKey = focusKey,
            onFocus = { Prefetch.onFocus(video); cover.highlighted(); onFocus() }, onMenu = onMenu ?: { QuickOptions.forVideo(video, ar) },
            art = art ?: { BannerArt(video, ar, titleTop = titleTop) }, scrollSubtitle = line != null,
            width = width, lines = if (line != null) 1 else 0, shade = false,
            onClick = onClick,
        )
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
    val shown = com.cinematv.app.ui.Labels.own(text.ifBlank { " " })   // in its own direction (see Labels.own)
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
/**
 * Pictures that failed to load, so a card doesn't keep asking for them. One that isn't there (the server says so)
 * is left alone for the session; one that failed on the way (a weak connection) is tried again a little later,
 * when its card shows again.
 */
object BrokenImages {
    private val failed = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private const val GONE = Long.MAX_VALUE
    private const val RETRY_MS = 60_000L

    operator fun contains(url: String): Boolean {
        val at = failed[url] ?: return false
        if (at == GONE || System.currentTimeMillis() - at < RETRY_MS) return true
        failed.remove(url, at)
        return false
    }

    fun note(url: String, error: Throwable?) {
        val code = (error as? coil.network.HttpException)?.response?.code ?: 0
        failed[url] = if (code in 400..499) GONE else System.currentTimeMillis()
        if (failed.size > 2_000) failed.clear()
    }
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
    onShown: ((String) -> Unit)? = null,   // … and which
    fallback: @Composable () -> Unit,
) {
    var extra by remember(urls, moreFor) { mutableStateOf(moreFor?.let { MorePictures.known(it) }.orEmpty()) }
    val list = remember(urls, extra) { (urls.mapNotNull { it?.takeIf { u -> u.isNotBlank() } } + extra).distinct() }
    fun firstFrom(i: Int): Int { var k = i; while (k < list.size && list[k] in BrokenImages) k++; return k }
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
        onSuccess = { onLoaded?.invoke(); onShown?.invoke(url) },
        onError = { r -> BrokenImages.note(url, r.result.throwable); index = firstFrom(index + 1) },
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
        modifier.fillMaxSize().roomTile(),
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
        Modifier.fillMaxSize().roomTile().padding(12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            title.ifBlank { "CINEMANA" }, color = C.Text, fontWeight = FontWeight.Bold, fontSize = 17.sp,
            maxLines = 4, overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            lineHeight = if (com.cinematv.app.ui.theme.hasArabic(title)) (17 * com.cinematv.app.ui.theme.ARABIC_LINE).sp else 21.sp,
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
    val unique = remember(items) { items.distinctBy { it.id } }
    // the cards further along the row get their pictures ready while you look at the first ones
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
                if (reveal.value < 1f) { kotlinx.coroutines.delay(index * 45L); reveal.animateTo(1f, androidx.compose.animation.core.tween(Motion.IN_MS)) }
            }
            // (only a fade: a card that moved while it appeared would be brought to the wrong place)
            Box(Modifier.graphicsLayer { alpha = reveal.value }) {
                BannerCard(
                    v, preferArabic, focusKey = key,
                    onFocus = { onFocus(v) }, onMenu = { QuickOptions.forVideo(v, preferArabic, menuExtra(v)) }, onClick = { onClick(v) },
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
 * One entry of the side menu. [strip]: shown while the menu is closed too (the slim strip of icons:
 * Search, Home, Movies, Series; the page you're on also shows there). [bottom]: at the menu's bottom (Settings).
 */
data class RailItem(val key: String, val label: String, val icon: ImageVector, val strip: Boolean = false, val bottom: Boolean = false)

/** How far the pages start from the screen's edge (with their own margin, [Ui.PageStart]): the closed menu's strip fits there. */
val RAIL_COLLAPSED = Ui.PageStart - Ui.Edge

// the open menu: as wide as its longest name needs (its icon, the name and the highlight's room around them, the
// same margin after the longest highlight as before the first), between these (1.61 and before: 236 dp for any
// names, a wide empty band beside them: the owner, 24 Dec 08:53)
private val MENU_MIN = 168.dp
private val MENU_MAX = 280.dp
private val MENU_NAME_GAP = 16.dp    // between an entry's icon and its name
private val MENU_ICON = 20.dp
private val MENU_PILL_START = 8.dp   // the highlight from the panel's edge (closed: the icons' room from the screen's) …
private val MENU_PILL_PAD = 12.dp    // … and the icon inside it (closed, the icons' middle is 30 dp from the edge)
private val MENU_CLOSED = 60.dp      // the closed menu: just its strip of icons
// The menu opening: the strip grows into the panel, one motion with a long soft landing (closing, back into the strip)
private const val MENU_OPEN_MS = 340
/** The page you're on joining the strip waits this long: the strip makes room first. */
private const val MENU_JOIN_WAIT_MS = 120

private const val MENU_CLOSE_MS = 260
private val MenuEase = androidx.compose.animation.core.CubicBezierEasing(0.2f, 0f, 0f, 1f)
private val MENU_CAPSULE_X = 10.dp   // around the closed icons, the shape the panel grows from
private val MENU_CAPSULE_Y = 8.dp

/** 0 below [from], 1 above [to], easing in and out between (a part of the menu's opening). */
private fun ramp(from: Float, to: Float, x: Float): Float {
    val t = ((x - from) / (to - from)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

/** The panel as it grows out of the strip: [r] in the menu's own coordinates, its corners [radius]. */
private class MenuShape(private val r: androidx.compose.ui.geometry.Rect, private val radius: Float) : androidx.compose.ui.graphics.Shape {
    override fun createOutline(
        size: androidx.compose.ui.geometry.Size, layoutDirection: androidx.compose.ui.unit.LayoutDirection, density: androidx.compose.ui.unit.Density,
    ): androidx.compose.ui.graphics.Outline = androidx.compose.ui.graphics.Outline.Rounded(
        androidx.compose.ui.geometry.RoundRect(r, androidx.compose.ui.geometry.CornerRadius(radius, radius)),
    )
    override fun equals(other: Any?) = other is MenuShape && other.r == r && other.radius == radius
    override fun hashCode() = r.hashCode() * 31 + radius.hashCode()
}
private val MENU_ITEM = 36.dp        // one entry's height (and the highlight's)
private val MENU_PITCH = 6.dp        // between entries
private val MENU_MARGIN = Ui.PanelInset + 20.dp   // above the first entry and below Settings (inside the open menu's panel)
private val MENU_PILL_END = 18.dp    // after the name
private val MENU_CORNER = 10.dp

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

/**
 * The side menu, as on Prime Video. Closed: a slim strip of small icons at the screen's edge, centred on its height
 * (#176), no panel behind them (Search, Home, Movies, Series, and the page you're on under them).
 * Open (◀, ▶ in Arabic): it doesn't push the page. The strip itself becomes the menu, in one motion: a capsule around
 * its icons grows into the panel (full height, floating 16 dp from the edges, as every side panel), the icons riding
 * it to their places in the list, the other entries unfolding from behind the strip's last icon, the names uncovered
 * by the panel's edge as it widens, and the highlight settling on the page you're on; the page dims evenly behind.
 * Closing runs it back into the strip. (1.63: the icons rose from the middle while the panel slid in from the edge
 * and the names followed one after another, "a lot is going on"; the first 1.64 builds brought a second set of icons
 * in over the strip, then showed every icon all the time: the owner, 24 Dec.)
 * Back closes it, whatever page is behind.
 * One white highlight slides from entry to entry, the same width on every one, as in Settings, the words dark on it;
 * the page you're on has a white icon and name, the others grey.
 */
@Composable
fun SideRail(
    items: List<RailItem>,
    selected: String,
    onSelect: (String) -> Unit,
    controller: RailController? = null,
    onReselect: (String) -> Boolean = { false },     // the page you're on, chosen again: true when it starts over by itself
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
        FocusMemories.page.requestLast() || controller?.page?.tryFocus() == true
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
    // (one motion, a little longer than a side panel's slide: more changes shape in it)
    val ease = MenuEase
    val ms = if (hasFocus) MENU_OPEN_MS else MENU_CLOSE_MS
    // as wide as the longest name needs (measured as the names are written, in the bolder weight)
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    val nameStyle = androidx.compose.material3.LocalTextStyle.current.merge(
        androidx.compose.ui.text.TextStyle(fontSize = 17.sp, fontWeight = FontWeight.SemiBold),
    )
    val names = items.map { t(it.label) }
    val nameDensity = androidx.compose.ui.platform.LocalDensity.current
    val openWidth = remember(names, nameStyle, nameDensity) {
        val widest = names.maxOfOrNull { measurer.measure(it, nameStyle, maxLines = 1, softWrap = false).size.width } ?: 0
        with(nameDensity) { widest.toDp() } + MENU_PILL_START + MENU_PILL_PAD + MENU_ICON + MENU_NAME_GAP + MENU_PILL_END + MENU_PILL_START
    }.coerceIn(MENU_MIN, MENU_MAX)
    val openState = animateFloatAsState(if (hasFocus) 1f else 0f, androidx.compose.animation.core.tween(ms, easing = ease), label = "railOpen")
    // (read only while drawing and laying out: the menu isn't built again on every frame as it opens)
    val open by openState
    val showing by remember { derivedStateOf { openState.value > 0.01f } }
    // the entries are laid out as wide as the open menu from the moment it starts opening until it has closed (closed,
    // as narrow as the strip: what's beside it on the page is found by the arrows as beside it)
    val wide by remember { derivedStateOf { openState.value > 0.001f } }
    // the one highlight sliding from entry to entry (it comes and goes with the open menu, as one with it)
    val glide = rememberGlideHighlight(MENU_CORNER)
    val requesters = remember(items) { items.associate { it.key to FocusRequester() } }
    // Entering the menu always lands on the section you're in (plain focus request, no experimental APIs).
    val currentSelected by rememberUpdatedState(selected)
    SideEffect {
        controller?.isOpen = hasFocus
        controller?.closer = { if (!backToPage()) focusManager.moveFocus(toPage) }
    }
    // Back closes the open menu, whatever page is behind it: added as the menu opens, so it comes before the page's
    // own (Home's "back to the top" used to answer first: the owner, 24 Dec)
    if (hasFocus) androidx.activity.compose.BackHandler {
        userOpened = false
        if (!backToPage()) focusManager.moveFocus(toPage)
    }
    LaunchedEffect(hasFocus) {
        if (hasFocus) runCatching { requesters[currentSelected]?.requestFocus() }
    }
    // where each entry is placed in the open menu's list (counted from the top of the list, inside the menu's margin)
    val placedAt = remember { mutableStateMapOf<String, Float>() }
    val lastStrip = remember(items) { items.lastOrNull { it.strip }?.key }
    val firstStrip = remember(items) { items.firstOrNull { it.strip }?.key }
    val density = androidx.compose.ui.platform.LocalDensity.current
    val pitchPx = with(density) { (MENU_ITEM + MENU_PITCH).toPx() }
    val itemPx = with(density) { MENU_ITEM.toPx() }
    val marginPx = with(density) { MENU_MARGIN.toPx() }
    var menuHeight by remember { mutableIntStateOf(0) }
    // Closed, what shows (the strip, and the page you're on under it when it isn't one of them) is centred on the screen's
    // height: the hidden entries below it would otherwise push it up.
    val selectedOwn = items.firstOrNull { it.key == selected }?.let { !it.strip && !it.bottom } == true
    val stripTop = firstStrip?.let { placedAt[it] }
    val stripBottom = lastStrip?.let { placedAt[it] }?.plus(itemPx + if (selectedOwn) pitchPx else 0f)
    val centring = if (stripTop == null || stripBottom == null || menuHeight == 0) 0f
        else menuHeight / 2f - marginPx - (stripTop + stripBottom) / 2f
    // The page you're on joining the strip (History…) or leaving it (Back to Home): the strip glides to its new
    // centre instead of jumping (#261). Any other change (the menu first measured…) is taken at once.
    val centred = remember { androidx.compose.animation.core.Animatable(0f) }
    val centredYet = remember { BooleanArray(1) }
    val centredFor = remember { arrayOf<String?>(selected) }
    LaunchedEffect(centring) {
        val bySelection = centredFor[0] != selected
        // (the page you were on, under the strip, going away: the strip waits until it has gone, so nothing moves
        // while it fades and nothing crosses it: the owner, 25 Dec)
        val ownLeaving = items.firstOrNull { it.key == centredFor[0] }?.let { !it.strip && !it.bottom } == true
        centredFor[0] = selected
        if (!centredYet[0] || !bySelection) { centred.snapTo(centring); centredYet[0] = centring != 0f }
        else {
            if (ownLeaving) kotlinx.coroutines.delay(Motion.OUT_MS.toLong())
            centred.animateTo(centring, Motion.Glide)
        }
    }
    val bottomSelected = items.firstOrNull { it.key == selected }?.bottom == true
    val bottomKey = remember(items) { items.lastOrNull { it.bottom }?.key }
    val insetPx = with(density) { Ui.PanelInset.toPx() }
    val openWidthPx = with(density) { openWidth.toPx() }
    val iconClosedPx = with(density) { (MENU_PILL_START + MENU_PILL_PAD).toPx() }
    val iconPx = with(density) { MENU_ICON.toPx() }
    val capXPx = with(density) { MENU_CAPSULE_X.toPx() }
    val capYPx = with(density) { MENU_CAPSULE_Y.toPx() }
    val panelCornerPx = with(density) { Ui.PanelCorner.toPx() }
    /**
     * The panel at [e] (0: the capsule around the closed strip's icons; 1: the open panel), in the menu's own
     * coordinates ([w] wide, [h] high): read while drawing, so it follows the opening frame by frame.
     */
    fun panelAt(e: Float, w: Float, h: Float): androidx.compose.ui.geometry.Rect {
        val c = centred.value
        val top = marginPx + (stripTop ?: 0f) + c - capYPx
        val bottom = if (bottomSelected && bottomKey != null) marginPx + (placedAt[bottomKey] ?: 0f) + itemPx + capYPx
            else marginPx + (stripBottom ?: 0f) + c + capYPx
        val closed = androidx.compose.ui.geometry.Rect(iconClosedPx - capXPx, top, iconClosedPx + iconPx + capXPx, bottom)
        val open = androidx.compose.ui.geometry.Rect(insetPx, insetPx, insetPx + openWidthPx, h - insetPx)
        val r = androidx.compose.ui.geometry.lerp(closed, open, e)
        return if (rtl) androidx.compose.ui.geometry.Rect(w - r.right, r.top, w - r.left, r.bottom) else r
    }
    fun cornerAt(e: Float) = (iconPx / 2f + capXPx) + (panelCornerPx - (iconPx / 2f + capXPx)) * e
    // the highlight settles on the page you're on as the menu finishes opening, and follows its entry while it moves
    SideEffect {
        glide.groupAlpha = { ramp(0.6f, 1f, openState.value) }
        glide.follow = { openState.value; centred.value }
    }
    // the entries' order in the menu: the main ones in the middle, Settings at the bottom
    @Composable
    fun ColumnScope.inOrder(entry: @Composable (RailItem) -> Unit) {
        Spacer(Modifier.weight(1f))
        items.filter { !it.bottom }.forEachIndexed { i, item ->
            if (i > 0) Spacer(Modifier.height(MENU_PITCH))
            entry(item)
        }
        Spacer(Modifier.weight(1f))
        items.filter { it.bottom }.forEach { entry(it) }
    }

    Box(
        Modifier.fillMaxHeight()
            .onSizeChanged { menuHeight = it.height }
            // Open: the whole page dims evenly (as behind every side panel), under the panel too
            .drawBehind {
                if (open > 0.01f) {
                    val far = 20_000f
                    drawRect(
                        Ui.PanelDim.copy(alpha = Ui.PanelDim.alpha * open),
                        topLeft = androidx.compose.ui.geometry.Offset(-far, 0f),
                        size = androidx.compose.ui.geometry.Size(far * 2 + size.width, size.height),
                    )
                }
            }
    ) {
        // One set of entries: closed, the strip; open, the menu. Each entry has one path between the two.
        Column(
            Modifier
                .fillMaxHeight()
                .layout { m, c ->
                    val w = (if (wide) Ui.PanelInset + openWidth else MENU_CLOSED).roundToPx().coerceIn(c.minWidth, c.maxWidth)
                    val p = m.measure(c.copy(minWidth = w, maxWidth = w))
                    layout(w, p.height) { p.place(0, 0) }
                }
                // while it opens or closes, what's in it shows only inside the growing panel (the names come out
                // from under its edge as it widens)
                .graphicsLayer {
                    val e = openState.value
                    clip = e > 0.001f && e < 0.999f
                    if (clip) shape = MenuShape(panelAt(e, size.width, size.height), cornerAt(e))
                }
                // the panel itself: it takes shape around the strip's icons as it starts to grow
                .drawBehind {
                    val e = openState.value
                    if (e > 0.001f) {
                        val r = panelAt(e, size.width, size.height)
                        val k = cornerAt(e)
                        val a = ramp(0f, 0.25f, e)
                        drawRoundRect(Ui.PanelBg.copy(alpha = Ui.PanelBg.alpha * a), r.topLeft, r.size, androidx.compose.ui.geometry.CornerRadius(k, k))
                        // its hairline of light, as every floating panel has
                        val half = 0.5.dp.toPx()
                        drawRoundRect(
                            Ui.PanelEdge.copy(alpha = Ui.PanelEdge.alpha * a), androidx.compose.ui.geometry.Offset(r.left + half, r.top + half),
                            androidx.compose.ui.geometry.Size(r.width - 2 * half, r.height - 2 * half),
                            androidx.compose.ui.geometry.CornerRadius(k - half, k - half), style = androidx.compose.ui.graphics.drawscope.Stroke(2 * half),
                        )
                    }
                }
                .onFocusChanged { railFocus = it.hasFocus }
                // Entering the menu with the arrows lands straight on the section you're in (no other item
                // lights up first); a request made by the app itself goes exactly where it was asked to.
                .focusProperties {
                    enter = { if (it == androidx.compose.ui.focus.FocusDirection.Enter) FocusRequester.Default else requesters[currentSelected] ?: FocusRequester.Default }
                    // ▲ on the first entry and ▼ on Settings stay there (never into the page beside the menu)
                    exit = {
                        if (it == androidx.compose.ui.focus.FocusDirection.Up || it == androidx.compose.ui.focus.FocusDirection.Down) FocusRequester.Cancel
                        else FocusRequester.Default
                    }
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
                .glideGroup(glide)
                .padding(vertical = MENU_MARGIN),
        ) {
            inOrder { item ->
                val isSel = item.key == selected
                // the page you're on: a white icon and name; the others grey (dark on the highlight)
                val tint = if (isSel) Color.White else C.TextDim
                // closed, only the strip's icons show (and the page you're on). The page you're on, under the strip,
                // shrinks and fades where it is as it leaves, and the strip then settles (#261: it popped; then it
                // faded while the strip moved; then it slid behind the strip's last icon, crossing it: the owner,
                // 25 Dec). Joining, the strip makes room first, and it grows and fades in, in its place.
                val ownPage = !item.strip && !item.bottom
                val closedAlpha by androidx.compose.animation.core.animateFloatAsState(
                    if (item.strip || isSel) 1f else 0f,
                    when {
                        ownPage && isSel -> androidx.compose.animation.core.tween(Motion.IN_MS, delayMillis = MENU_JOIN_WAIT_MS)
                        item.strip || isSel -> androidx.compose.animation.core.tween(Motion.IN_MS)
                        else -> androidx.compose.animation.core.tween(Motion.OUT_MS)
                    },
                    label = "railShown",
                )
                // (the page you're on under the strip, joining it or leaving it)
                val tucking = ownPage && (isSel || closedAlpha > 0f)
                // the page you're on (when it isn't one of the strip's) sits right under the strip's last icon, no gap
                val own = placedAt[item.key]
                val anchor = lastStrip?.let { placedAt[it] }
                val liftNow = if (!item.strip && isSel && own != null && anchor != null) anchor + pitchPx - own else 0f
                // (a page that was just left stays where it was under the strip while it fades out)
                val heldLift = remember { FloatArray(1) }
                if (isSel) heldLift[0] = liftNow
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(MENU_ITEM)
                        .onGloballyPositioned { val y = it.positionInParent().y; if (placedAt[item.key] != y) placedAt[item.key] = y }
                        // what the strip shows stays above what unfolds from behind it
                        .zIndex(if (item.strip || isSel) 1f else 0f)
                        .graphicsLayer {
                            val e = openState.value
                            val c = centred.value
                            val listY = placedAt[item.key] ?: 0f
                            // closed, the others wait behind the strip's last icon (the page you're on, when it's under it)
                            val behind = (anchor ?: listY) + c + (if (selectedOwn) pitchPx else 0f) - listY
                            val closedDy = when {
                                item.bottom -> if (isSel) 0f else behind
                                item.strip -> c
                                isSel -> liftNow + c
                                closedAlpha > 0f -> heldLift[0] + c
                                else -> behind
                            }
                            translationY = closedDy * (1f - e)
                            // closed, the icons are nearer the edge than in the panel (it floats clear of the edge)
                            translationX = if (wide) (if (rtl) 1f else -1f) * insetPx * (1f - e) else 0f
                            // the others show once they've come apart from the strip (stacked behind it, their icons
                            // would show through one another), growing into place
                            alpha = maxOf(closedAlpha, ramp(0.45f, 0.8f, e))
                            val s = when {
                                item.strip -> 1f
                                // (shrinking where it is as it fades, growing as it comes)
                                tucking -> 1f - 0.3f * (1f - closedAlpha) * (1f - e)
                                !isSel -> 0.8f + 0.2f * ramp(0.4f, 0.9f, e)
                                else -> 1f
                            }
                            if (s != 1f) {
                                scaleX = s; scaleY = s
                                // (the page you're on about its icon's middle; the others from the strip's side)
                                transformOrigin = if (tucking) {
                                    val mid = ((if (wide) Ui.PanelInset else 0.dp) + MENU_PILL_START + MENU_PILL_PAD + MENU_ICON / 2).toPx() /
                                        size.width.coerceAtLeast(1f)
                                    androidx.compose.ui.graphics.TransformOrigin(if (rtl) 1f - mid else mid, 0.5f)
                                } else androidx.compose.ui.graphics.TransformOrigin(if (rtl) 1f else 0f, 0.5f)
                            }
                        }
                        .padding(start = if (wide) Ui.PanelInset + MENU_PILL_START else MENU_PILL_START, end = MENU_PILL_START),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // the entry itself, what the highlight wraps: as wide as the menu, whatever its name (one width
                    // for every entry, as in Settings: the owner, 24 Dec)
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .fillMaxHeight()
                            .focusRequester(requesters.getValue(item.key))
                            .glideItem(glide, item.key)
                            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { choose(item.key) }
                            .padding(start = MENU_PILL_PAD, end = if (wide) MENU_PILL_END else 0.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(item.icon, t(item.label), tint = tint, modifier = Modifier.size(MENU_ICON))
                        // the name: uncovered by the panel's edge as it widens
                        if (showing) Text(
                            t(item.label), color = tint,
                            fontSize = 17.sp, fontWeight = if (isSel) FontWeight.SemiBold else FontWeight.Medium,
                            maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(start = MENU_NAME_GAP).graphicsLayer { alpha = ramp(0.35f, 0.9f, openState.value) },
                        )
                    }
                }
            }
        }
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

/** Round photo + name + role, used in t("Cast & crew"). [photo]: another photo, for when Cinemana's is missing or fails. */
@Composable
fun PersonCard(
    person: com.cinematv.app.data.model.Person, focusKey: String? = null, modifier: Modifier = Modifier,
    photo: String? = null, onClick: () -> Unit,
) {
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
            val photos = remember(person.image, photo) { listOfNotNull(person.image, photo).filter { it.isNotBlank() }.distinct() }
            var failed by remember(photos) { mutableIntStateOf(0) }
            photos.getOrNull(failed)?.let { url ->
                AsyncImage(
                    model = url, contentDescription = person.name, contentScale = ContentScale.Crop,
                    onError = { failed++ },
                    modifier = Modifier.fillMaxSize().clip(Ui.Pill),
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        CardTitleText(person.name, cardFocused, style = Txt.cardTitle.copy(fontSize = 14.sp))
        Text(person.role.takeIf { it.isNotBlank() }?.let { com.cinematv.app.ui.t(it) } ?: " ", style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * A tile with no picture (a numbered episode, a title whose poster is missing): made of the room's own light, a little
 * brighter than the room (a neutral grey in a plain room, the title's colour on its page).
 */
private fun Modifier.roomTile(): Modifier = drawBehind {
    val room = RoomLight.color
    drawRect(Brush.linearGradient(listOf(androidx.compose.ui.graphics.lerp(room, Color.White, 0.085f), androidx.compose.ui.graphics.lerp(room, Color.White, 0.035f))))
}

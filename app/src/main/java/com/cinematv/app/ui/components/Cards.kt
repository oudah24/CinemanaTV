@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.cinematv.app.ui.components

import com.cinematv.app.ui.t
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.constrainWidth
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

// The app's cards and what's drawn on them: wide cards, banners, a card's title, badge, progress, its stand-ins when a
// picture is missing or broken, episode and person cards. Until 1.65 in Components.kt.

/** "DUBBED" for a copy dubbed into Arabic (known from its name, or once its sharp poster was looked up); null otherwise. */
@Composable
fun dubbedLabel(video: Video): String? {
    if (!video.isArabicAudio) return null
    val backdrops = com.cinematv.app.CinemaApp.instance.repo.backdrops
    val learnt by backdrops.languages.languagesChanged.collectAsState()
    val dubbed = remember(video.id, learnt) { backdrops.languages.isDubbed(video) }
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
        if (over[0] > 0) com.cinematv.app.perf.Moving.during("a long name") { while (true) {
            val d = over[0]
            if (d <= 0) break                         // it fits: nothing to slide
            shift.animateTo(
                d.toFloat(),
                androidx.compose.animation.core.tween((d / speed * 1000).toInt().coerceIn(400, 9000), easing = androidx.compose.animation.core.LinearEasing),
            )
            kotlinx.coroutines.delay(1500)
            shift.animateTo(0f, androidx.compose.animation.core.tween(450, easing = androidx.compose.animation.core.FastOutSlowInEasing))
            kotlinx.coroutines.delay(1800)
        } }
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
    alignment: Alignment = Alignment.Center,   // the part kept when it's cut to its place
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
        model = url, contentDescription = contentDescription, contentScale = ContentScale.Crop, alignment = alignment,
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
        found[id] ?: com.cinematv.app.CinemaApp.instance.repo.catalog.picturesOf(id).also { found[id] = it }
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

/** A person's card in "Cast & crew": [PersonPhoto], name, role. [photo]: another photo, for when Cinemana's is missing or fails. */
@Composable
fun PersonCard(
    person: com.cinematv.app.data.model.Person, focusKey: String? = null, modifier: Modifier = Modifier,
    photo: String? = null, onClick: () -> Unit,
) {
    var cardFocused by remember { mutableStateOf(false) }
    Column(modifier.width(Ui.Person)) {
        PersonPhoto(
            listOf(person.image, photo), person.name,
            Modifier.size(Ui.Person)
                .restoreFocus(focusKey)
                .onFocusChanged { cardFocused = it.hasFocus }
                .tvFocusable(onClick = { focusKey?.let { FocusRestore.save(it) }; onClick() }),
        )
        Spacer(Modifier.height(12.dp))          // (clear of the highlight's ring)
        CardTitleText(person.name, cardFocused, style = Txt.cardTitle.copy(fontSize = 14.sp))
        Text(person.role.takeIf { it.isNotBlank() }?.let { com.cinematv.app.ui.t(it) } ?: " ", style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * A person's photo, square, with the cards' corners (round until 1.67): the first of [photos] that loads, over the initial
 * of [name] (there while it loads, and when there's none). A portrait is cut from below: its face stays whole.
 */
@Composable
fun PersonPhoto(photos: List<String?>, name: String, modifier: Modifier, initial: androidx.compose.ui.unit.TextUnit = 34.sp) {
    Box(modifier.clip(Ui.ShapeM).background(C.SurfaceHi), contentAlignment = Alignment.Center) {
        Text(name.take(1).uppercase(), color = C.TextDim, fontSize = initial, fontWeight = FontWeight.Bold)
        FallbackImage(photos, name, Modifier.fillMaxSize(), alignment = FACE) {}
    }
}

/** The part of a portrait kept in a square: from a little below its top (a 2:3 photo's face is in its upper half). */
private val FACE = androidx.compose.ui.BiasAlignment(0f, -0.7f)

/**
 * A tile with no picture (a numbered episode, a title whose poster is missing): made of the room's own light, a little
 * brighter than the room (a neutral grey in a plain room, the title's colour on its page).
 */
private fun Modifier.roomTile(): Modifier = drawBehind {
    val room = RoomLight.color
    drawRect(Brush.linearGradient(listOf(androidx.compose.ui.graphics.lerp(room, Color.White, 0.085f), androidx.compose.ui.graphics.lerp(room, Color.White, 0.035f))))
}

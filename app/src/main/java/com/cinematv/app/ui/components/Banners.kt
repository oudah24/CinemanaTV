package com.cinematv.app.ui.components

import com.cinematv.app.attempt

import com.cinematv.app.stopIfCancelled

import com.cinematv.app.ui.theme.linesFor
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import kotlin.math.roundToInt
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.cinematv.app.CinemaApp
import com.cinematv.app.data.model.Video
import com.cinematv.app.data.repo.ArtKind
import com.cinematv.app.data.repo.ArtPick
import com.cinematv.app.data.repo.CardArt
import com.cinematv.app.data.repo.Corners
import com.cinematv.app.data.repo.Decision
import com.cinematv.app.ui.theme.C
import com.cinematv.app.ui.theme.Txt
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.onSubscription

/** No card pictures to be had (sharp card pictures off, TMDB not reachable): the card is built from Cinemana's poster. */
private val NO_ART = CardArt()

/** How long a card waits for the text reader's answer before showing the look TMDB's marks give (ms). */
private const val READER_PATIENCE_MS = 1_500L

/** How many times a card on screen asks for its pictures while TMDB doesn't answer (a minute or so apart). */
private const val ART_TRIES = 4

/**
 * A title's card pictures (TMDB): known now, else looked up a moment after the card appears (usually
 * [PosterWarmer] has done it already). Null while they're being looked up; empty when there are none
 * to be had (Settings → Pictures' sharp card pictures off, or TMDB not reachable). A lookup TMDB didn't
 * answer (busy, as when many cards ask at once just after an update) is asked again while the card is
 * still on screen: its poster gives way to its pictures once they come.
 */
@Composable
fun rememberCardArt(video: Video?): CardArt? {
    val on = PictureSettings.hdPosters
    val repo = CinemaApp.instance.repo
    val id = video?.showId.orEmpty()
    val known = remember(id, on) { if (!on || video == null || id.isBlank()) NO_ART else repo.backdrops.cards.cachedArt(video) }
    val art by produceKeyedState(known, id, on) {
        if (video == null || !on || id.isBlank()) return@produceKeyedState
        val cards = repo.backdrops.cards
        val show: suspend () -> Video? = { repo.catalog.cachedInfo(id) ?: repo.catalog.info(id) }
        if (value == null) cards.cachedArt(video)?.let { value = it }
        if (value == null) {
            delay(200)
            var n = 0
            while (true) {
                val found = attempt { cards.cardArt(video, show = show) }.getOrNull()
                if (found != null) { value = found; break }
                if (value == null) value = NO_ART
                // (not a failed lookup: none to be had, nothing to wait for)
                val wait = cards.artRetryIn(id) ?: return@produceKeyedState
                if (++n >= ART_TRIES) return@produceKeyedState
                delay(wait + 500)
            }
        }
        // no plain wide picture on TMDB: the other places are asked behind it, and this card changes when they have one
        // (or when the title's page finds it)
        if (value?.scene?.isNotEmpty() == true) return@produceKeyedState
        cards.finish(video, show)
        cards.improved.onSubscription { emit(id) }.collect { if (it == id) cards.cachedArt(video)?.let { a -> value = a } }
    }
    return art
}

/**
 * The name to show for a title on its card and at the top of a page: TMDB's own (in Arabic with Arabic
 * titles, when TMDB has one), else Cinemana's. (Read where the card's pictures are read too, so it
 * changes to TMDB's as soon as they're known.)
 */
fun cardName(video: Video, ar: Boolean): String = CinemaApp.instance.repo.backdrops.cards.cleanName(video, ar)

/**
 * The look of a title's card ([CardArt.decide]), checked by the text reader when it's on: the card
 * asks it to read the picture it would show (usually read ahead already) and waits a moment for the
 * answer; meanwhile [Decision.next] isn't null. Null while the card's pictures are being looked up.
 */
@Composable
private fun rememberDecision(video: Video, art: CardArt?, arabic: Boolean, plainOnly: Boolean): Decision? {
    // a look chosen by hand (Change picture) comes first, when the card can show it (never a picture with the
    // title written on it on a card whose bottom says where you are)
    val backdrops = CinemaApp.instance.repo.backdrops
    val looksChanged by backdrops.cards.looksChanged.collectAsState()
    val chosen = remember(video.showId, plainOnly, looksChanged) {
        backdrops.cards.chosenLook(video.showId)?.let { ArtPick.fromKey(it) }?.takeIf { !(plainOnly && it.kind == ArtKind.TITLED) }
    }
    val automatic = rememberAutomaticDecision(video, art, arabic, plainOnly)
    return chosen?.let { Decision(it, null) } ?: automatic
}

/** The look [video]'s card shows (null meanwhile): see [BannerArt]. */
@Composable
private fun rememberCardPick(video: Video, art: CardArt?, arabic: Boolean, plainOnly: Boolean): ArtPick? {
    val decision = rememberDecision(video, art, arabic, plainOnly)
    // a moment's patience for the reader's answer (no look that changes a moment later)
    var patient by remember(art) { mutableStateOf(true) }
    LaunchedEffect(art) { delay(READER_PATIENCE_MS); patient = false }
    // (better pictures found while it's on screen: what it shows stays until the new ones are read)
    val last = remember(video.showId, plainOnly) { arrayOfNulls<ArtPick>(1) }
    val pick = decision?.takeIf { it.next == null || !patient }?.pick ?: last[0]
    SideEffect { last[0] = pick }
    return pick
}

/**
 * Reports, as [cover]'s, the picture [video]'s own card shows elsewhere (Home's rows, search, the lists), for a card
 * that shows another one (Continue watching: the episode's picture, or the plain one): one title, one room colour,
 * wherever its card is highlighted (before 1.62 House was purple from its episode in Continue watching and blue
 * everywhere else). Worked out while the card is highlighted only: no reading for it while Home's cards load.
 */
@Composable
internal fun TitleCover(video: Video, ar: Boolean, cover: CardCover) {
    val art = rememberCardArt(video)
    val arabic = ar || CinemaApp.instance.repo.backdrops.languages.isArabicVersion(video)
    val picture = rememberCardPick(video, art, arabic, plainOnly = false)?.picture
    LaunchedEffect(picture) { if (!picture.isNullOrBlank()) cover.drawn(picture) }
}

@Composable
private fun rememberAutomaticDecision(video: Video, art: CardArt?, arabic: Boolean, plainOnly: Boolean): Decision? {
    val answers = TitleReader.answers()
    val reading = answers != null
    // a title made in Arabic: unreadable writing on its plain picture is its Arabic title (see CardArt.decide)
    val ownArabic = CinemaApp.instance.repo.backdrops.languages.isArabicOriginal(video)
    var decision by remember(art, arabic, reading, plainOnly, ownArabic) { mutableStateOf(art?.decide(arabic, answers, plainOnly, ownArabic, TitleReader::lowWriting)) }
    LaunchedEffect(art, arabic, reading, plainOnly, ownArabic) {
        if (art == null || answers == null) return@LaunchedEffect
        try {
            val names = TitleReader.namesOf(video, art)
            for (step in 0 until CardArt.READS) {
                val d = art.decide(arabic, answers, plainOnly, ownArabic, TitleReader::lowWriting)
                decision = d
                val next = d.next ?: break
                // couldn't be read (no picture, reader off): the look TMDB's marks give
                if (TitleReader.read(next, names, soon = true) == null) { decision = Decision(d.unread, null); break }
            }
        } catch (e: Exception) {
            stopIfCancelled()
            // something unexpected: the look TMDB's marks give (never a closed app)
            decision = art.decide(arabic, null, plainOnly, ownArabic)
        }
    }
    return decision
}

/**
 * The picture of a title's wide card, the same way for every title (Prime Video-like):
 *  1. TMDB's wide picture with the title written on it;
 *  2. else its plain wide picture with the title's logo at the bottom corner, over a soft shade;
 *  3. else the plain picture with the name written in the app's own style, in the same place;
 *  4. else another wide picture of the title with nothing written on it (its page's, TVmaze's, an early episode's
 *     still: [CardArt.spare]), with the logo or the name the same way;
 *  5. else a card built from the poster: the poster's colours
 *     softly blurred behind, the poster itself at the far side, the name on a dark side.
 * Never a poster stretched to fit. Arabic titles (or a title in Arabic): the Arabic picture and logo
 * come first. The text reader (Settings → Pictures) checks the pictures' marks (see [CardArt.decide]).
 * While the pictures are being looked up (or the reader is asked), the card shows the name on a plain
 * background. [titleTop]: the logo or the name goes small in the top corner, and never a picture with
 * the title written on it (Continue watching and History, whose bottom says where you are).
 */
@Composable
fun BannerArt(video: Video, ar: Boolean, name: String? = null, titleTop: Boolean = false) {
    val art = rememberCardArt(video)
    val arabic = ar || CinemaApp.instance.repo.backdrops.languages.isArabicVersion(video)
    val shown = name ?: cardName(video, ar)
    val pick = rememberCardPick(video, art, arabic, plainOnly = titleTop)
    val posters = remember(video.id) { listOf(video.imgMediumThumbObjUrl, video.imgObjUrl, video.imgThumbObjUrl) }
    val moreFor = video.showId.takeIf { it.isNotBlank() }
    // the card's badge (DUBBED…) keeps clear of writing on the picture
    LocalBadgePlace.current?.let { place -> PlaceBadge(place, pick, titleTop) { TitleReader.namesOf(video, art) } }
    // a look already known shows at once; one found while the card shows fades in (meanwhile: its name)
    Crossfade(pick, animationSpec = tween(260), label = "banner") { p ->
        when (p?.kind) {
            null -> PendingArt(shown, titleTop)
            ArtKind.TITLED, ArtKind.LOGO, ArtKind.SCENE -> WideArt(p, shown, titleTop) { PosterBanner(posters, shown, moreFor, titleTop) }
            ArtKind.POSTER -> PosterBanner(listOf(p.picture) + posters, shown, moreFor, titleTop)
        }
    }
}

/**
 * Sets where the card's badge goes ([BadgePlace]) for the look shown ([pick]): the picture's corners with writing
 * in them are known from the text reader (read again, behind the cards waiting for their looks, when the answer
 * kept doesn't say). The card's own logo or name has its corner too.
 */
@Composable
private fun PlaceBadge(place: BadgePlace, pick: ArtPick?, titleTop: Boolean, names: () -> List<String>) {
    val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
    val picture = pick?.takeIf { it.kind != ArtKind.POSTER }?.picture.orEmpty()
    val wanted = place.wanted && picture.isNotEmpty()
    val known = remember(picture) { if (picture.isEmpty()) null else CinemaApp.instance.repo.backdrops.writing.cornersOf(picture) }
    val read by produceState<Int?>(null, picture, wanted) {
        value = null
        if (known == null && wanted && TitleReader.on) value = TitleReader.corners(picture, names())
    }
    // (set while the card is being drawn up, before its badge is: the badge shows in its place at once)
    val at = badgeCorner(pick?.kind, known ?: read, rtl, titleTop, place.bottomFree)
    if (place.at != at) place.at = at
}

private fun badgeCorner(kind: ArtKind?, corners: Int?, rtl: Boolean, titleTop: Boolean, bottomFree: Boolean): BadgeAt {
    if (kind == null || kind == ArtKind.POSTER || corners == null) return BadgeAt.TOP_END
    val topEnd = if (rtl) Corners.TOP_LEFT else Corners.TOP_RIGHT
    val topStart = if (rtl) Corners.TOP_RIGHT else Corners.TOP_LEFT
    val bottomEnd = if (rtl) Corners.BOTTOM_LEFT else Corners.BOTTOM_RIGHT
    // the card's own logo or name, small in the top corner
    val busy = if (titleTop && kind != ArtKind.TITLED) corners or topStart else corners
    return when {
        (busy and topEnd) == 0 -> BadgeAt.TOP_END
        (busy and topStart) == 0 -> BadgeAt.TOP_START
        bottomFree && (busy and bottomEnd) == 0 -> BadgeAt.BOTTOM_END
        else -> BadgeAt.TOP_END
    }
}

/** A card whose pictures are still being looked up (or loading): its name on a plain background, never blank. */
@Composable
private fun PendingArt(name: String, titleTop: Boolean = false) {
    Box(Modifier.fillMaxSize().background(C.Surface)) {
        CardName(name.ifBlank { "CINEMANA" }, titleTop, color = C.TextDim)
    }
}

/**
 * A title's name written on its card (no logo): at the bottom corner, or small in the top corner ([titleTop],
 * in a box about three quarters of the card wide), fitted by [FitName]. It ends before the card's badge when the
 * badge is in the same band ([clearOfBadge]).
 */
@Composable
private fun BoxScope.CardName(name: String, titleTop: Boolean, color: Color = Color.Unspecified) {
    FitName(
        name, if (titleTop) Txt.bannerNameSmall else Txt.bannerName, color = color, bottom = !titleTop,
        modifier = Modifier.align(if (titleTop) Alignment.TopStart else Alignment.BottomStart)
            .clearOfBadge(LocalBadgePlace.current, titleTop, if (titleTop) 0.75f else 0.82f).fillMaxHeight(if (titleTop) 0.5f else 0.6f)
            .padding(start = 10.dp, top = 9.dp, bottom = 9.dp, end = 10.dp),
    )
}

/** Whether the card's badge ([place]) is in the band of a name at the top ([top]) or at the bottom: its end corner there. */
private fun badgeBeside(place: BadgePlace?, top: Boolean): Boolean =
    place != null && place.room > 0.dp && place.at == (if (top) BadgeAt.TOP_END else BadgeAt.BOTTOM_END)

/**
 * A name's box: [fraction] of the card wide, but ending where the card's badge begins when the badge is in the name's
 * band (1.62 and before: a long name in the top corner ran under UP NEXT, WATCHED…). The box's own end padding is the
 * gap. Read while laid out, so a badge that moves corners moves the name's end with it.
 */
private fun Modifier.clearOfBadge(place: BadgePlace?, top: Boolean, fraction: Float): Modifier = layout { m, c ->
    val full = if (c.hasBoundedWidth) (c.maxWidth * fraction).roundToInt() else c.minWidth
    val w = if (place != null && badgeBeside(place, top)) minOf(full, (c.maxWidth - place.room.roundToPx()).coerceAtLeast(0)) else full
    val p = m.measure(c.copy(minWidth = w, maxWidth = w))
    layout(p.width, p.height) { p.place(0, 0) }
}

/** Sizes [FitName] tries, from the full size down (the last one at or above its floor is the smallest). */
private val NAME_SCALES = floatArrayOf(1f, 0.88f, 0.78f, 0.7f, 0.62f)

/** The part after a name's last ":" or dash is its subtitle, on a smaller line ([FitName]). */
private val NAME_SPLIT = Regex("""(:)\s+|\s+[-–—]\s+""")

/**
 * A title's name written as text (no logo), the same way everywhere (cards, the top of a page): on one
 * line when it fits; else split at its last ":" or " - ", the rest on a smaller line under it ("Mobile Suit
 * Gundam:" / "The Origin"); up to [maxLines] lines; the text gets smaller step by step until the whole name
 * fits its room (down to [minScale] of its size), and only then "…". [bottom]: the lines sit at the
 * bottom of the room. A name that doesn't need it is never split ("Mission: Impossible" on one line).
 */
@Composable
fun FitName(
    name: String,
    style: TextStyle,
    modifier: Modifier = Modifier,
    maxLines: Int = 2,
    minScale: Float = 0.7f,
    bottom: Boolean = false,
    color: Color = Color.Unspecified,
) {
    val measurer = androidx.compose.ui.text.rememberTextMeasurer(cacheSize = 16)
    BoxWithConstraints(modifier, contentAlignment = if (bottom) Alignment.BottomStart else Alignment.TopStart) {
        val w = constraints.maxWidth
        val h = if (constraints.hasBoundedHeight) constraints.maxHeight else Int.MAX_VALUE
        val plan = remember(name, style, w, h, maxLines, minScale) { planName(measurer, name, style, w, h, maxLines, minScale) }
        Column {
            // (each in its own direction: "What If?" in an Arabic page keeps its "?" at its end)
            Text(com.cinematv.app.ui.Labels.own(plan.main), style = plan.mainStyle, color = color, maxLines = plan.mainLines, overflow = TextOverflow.Ellipsis)
            if (plan.sub != null) Text(com.cinematv.app.ui.Labels.own(plan.sub), style = plan.subStyle, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

private class NamePlan(val main: String, val mainStyle: TextStyle, val mainLines: Int, val sub: String?, val subStyle: TextStyle)

private fun TextStyle.scaled(f: Float): TextStyle {
    val size = if (fontSize.isSpecified) fontSize else 14.sp
    val line = if (lineHeight.isSpecified) lineHeight else size * 1.2f
    return copy(fontSize = size * f, lineHeight = line * f)
}

private fun planName(
    m: androidx.compose.ui.text.TextMeasurer, name: String, baseStyle: TextStyle, w: Int, h: Int, maxLines: Int, minScale: Float,
): NamePlan {
    // (an Arabic name's lines get the room Arabic letters need: see linesFor)
    val style = baseStyle.linesFor(name)
    if (w <= 0 || name.isBlank()) return NamePlan(name, style, maxLines, null, style)
    val box = androidx.compose.ui.unit.Constraints(maxWidth = w)
    fun measure(text: String, st: TextStyle, lines: Int) =
        m.measure(text, st, maxLines = lines, overflow = TextOverflow.Clip, constraints = box)
    // the split: at the last ":" (kept on the first line) or dash (dropped)
    val cut = NAME_SPLIT.findAll(name).lastOrNull()?.takeIf { it.range.first > 0 && it.range.last < name.length - 1 }
    val main = cut?.let { name.substring(0, it.range.first) + (if (it.groupValues[1] == ":") ":" else "") }
    val sub = cut?.let { name.substring(it.range.last + 1).trim() }
    val scales = NAME_SCALES.filter { it >= minScale - 0.001f }.ifEmpty { listOf(1f) }
    for (f in scales) {
        val st = style.scaled(f)
        val one = measure(name, st, 1)
        if (!one.hasVisualOverflow && one.size.height <= h) return NamePlan(name, st, 1, null, st)
        if (main != null && sub != null) {
            val subSt = style.scaled(f * 0.72f)
            val top = measure(main, st, maxLines)
            if (!top.hasVisualOverflow && top.size.height < h) {
                val under = measure(sub, subSt, 1)
                if (!under.hasVisualOverflow && top.size.height + under.size.height <= h) return NamePlan(main, st, maxLines, sub, subSt)
            }
        } else {
            val all = measure(name, st, maxLines)
            if (!all.hasVisualOverflow && all.size.height <= h) return NamePlan(name, st, maxLines, null, st)
        }
    }
    // doesn't fit even at the smallest size: "…" where it's cut
    val st = style.scaled(scales.last())
    return if (main != null && sub != null) {
        val subSt = style.scaled(scales.last() * 0.72f)
        // room for the subtitle's line first, the rest for the name
        val subH = measure(sub, subSt, 1).size.height
        val lines = (1..maxLines).lastOrNull { n -> measure(main, st, n).size.height + subH <= h } ?: 1
        NamePlan(main, st, lines, sub, subSt)
    } else {
        val lines = (1..maxLines).lastOrNull { n -> measure(name, st, n).size.height <= h } ?: 1
        NamePlan(name, st, lines, null, st)
    }
}

/**
 * An episode's card (Continue watching): the episode's own picture, with its show's logo (else its
 * name) small in the top corner. Without a picture of its own, or when it fails: the show's card
 * ([BannerArt]), laid out the same way.
 */
@Composable
fun EpisodeArt(still: String?, show: Video, ar: Boolean, known: Boolean = true) {
    val art = rememberCardArt(show)
    val name = cardName(show, ar)
    // still being looked up: the name on a plain background meanwhile (no swap from the show's card)
    if (still.isNullOrBlank() && !known) { PendingArt(name, titleTop = true); return }
    if (still.isNullOrBlank()) { BannerArt(show, ar, titleTop = true); return }
    val arabic = ar || CinemaApp.instance.repo.backdrops.languages.isArabicVersion(show)
    val logo = art?.let { if (arabic) it.logoAr.ifEmpty { it.logo } else it.logo }.orEmpty()
    // the name until the show's logo is known (then the logo, if it has one)
    val pick = ArtPick(if (logo.isNotEmpty()) ArtKind.LOGO else ArtKind.SCENE, still, logo)
    WideArt(pick, name, titleTop = true) { BannerArt(show, ar, titleTop = true) }
}

/**
 * Cases 1–3 of [BannerArt]: the wide picture, and the logo or the name on it (at the bottom corner, or
 * small in the top corner: [titleTop]). A picture that fails: [fallback]. Drawn as one layer, so the
 * card's rounded corners cut it cleanly (no lighter edge from the layers under the shade).
 */
@Composable
private fun WideArt(p: ArtPick, name: String, titleTop: Boolean = false, fallback: @Composable () -> Unit) {
    var failed by remember(p.picture) { mutableStateOf(p.picture in BrokenImages) }
    if (failed) { fallback(); return }
    // a picture that takes a while (not one already on the TV): the name on the plain background meanwhile
    var loaded by remember(p.picture) { mutableStateOf(false) }
    var slow by remember(p.picture) { mutableStateOf(false) }
    LaunchedEffect(p.picture) { delay(150); slow = true }
    val cover = LocalCardCover.current
    Box(Modifier.fillMaxSize().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }) {
        if (!loaded && slow) PendingArt(name, titleTop)
        AsyncImage(
            model = p.picture, contentDescription = name, contentScale = ContentScale.Crop,
            onSuccess = { loaded = true; cover?.drawn(p.picture) },
            onError = { r -> BrokenImages.note(p.picture, r.result.throwable); failed = true },
            modifier = Modifier.fillMaxSize(),
        )
        if (!loaded) return@Box
        // (Continue watching's bottom shade, behind its bar and time, is the card's own: see WideCard)
        if (p.kind == ArtKind.TITLED) return@Box
        // a soft shade in the corner where the logo or the name goes
        if (titleTop) {
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.5f), 0.45f to Color.Transparent)))
            Box(Modifier.fillMaxSize().background(startToEndGradient(listOf(Color.Black.copy(alpha = 0.3f), Color.Transparent, Color.Transparent))))
        } else {
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.3f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.7f))))
            Box(Modifier.fillMaxSize().background(startToEndGradient(listOf(Color.Black.copy(alpha = 0.45f), Color.Transparent, Color.Transparent))))
        }
        var logoFailed by remember(p.logo) { mutableStateOf(p.logo.isEmpty() || p.logo in BrokenImages) }
        var logoShown by remember(p.logo) { mutableStateOf(false) }
        // a logo on its way shows without the name flashing first; a slow one has the name meanwhile
        var waited by remember(p.logo) { mutableStateOf(false) }
        LaunchedEffect(p.logo) { delay(300); waited = true }
        val wantLogo = p.kind == ArtKind.LOGO && !logoFailed
        val corner = if (titleTop) Alignment.TopStart else Alignment.BottomStart
        if (wantLogo) {
            // always the same box, so every logo sits alike (small in the top corner: about a third of the card)
            Box(
                Modifier.align(corner).padding(start = 10.dp, top = 9.dp, bottom = 10.dp)
                    .fillMaxWidth(if (titleTop) 0.36f else 0.6f).fillMaxHeight(if (titleTop) 0.3f else 0.42f)
            ) {
                AsyncImage(
                    model = p.logo, contentDescription = name, contentScale = ContentScale.Fit,
                    alignment = if (titleTop) Alignment.TopStart else Alignment.BottomStart,
                    onSuccess = { logoShown = true },
                    onError = { r -> BrokenImages.note(p.logo, r.result.throwable); logoFailed = true },
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        if (!wantLogo || (!logoShown && waited)) CardName(name, titleTop)
    }
}

/** How far a card's poster ([PosterBanner]) is from the card's edges (it's as tall as that leaves, and 2:3). */
internal val POSTER_INSET = 7.dp

/** How much of a 16:9 card's end its poster takes ([PosterBanner]), in px, for a card [cardWidth] px wide. */
internal fun androidx.compose.ui.unit.Density.posterRoom(cardWidth: Int): Int {
    val inset = POSTER_INSET.toPx()
    val posterHeight = (cardWidth * 9f / 16f - inset * 2).coerceAtLeast(0f)
    return kotlin.math.ceil(posterHeight * 2f / 3f + inset).toInt()
}

/**
 * A wide card built from a poster (a title with no wide pictures, a collection): the poster's own
 * colours softly blurred behind ([softPoster]),
 * darkened on the name's side whatever the poster's colours, so white words always read (a light
 * poster too); the poster itself at the far side, in its real colours. Drawn as one layer on the
 * cards' own dark colour, so the card's rounded corners cut it cleanly (it used to leave a light,
 * jagged edge). [titleTop]: the name goes in the top corner (Continue watching).
 */
@Composable
fun PosterBanner(pictures: List<String?>, name: String, moreFor: String? = null, titleTop: Boolean = false) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val list = remember(pictures) { pictures.mapNotNull { it?.takeIf { u -> u.isNotBlank() } }.distinct() }
    // the card's bottom (its bar and time: CardProgress) keeps clear of the poster; said while the card is drawn up,
    // before its bottom is, so it's in place from the first frame
    val place = LocalBadgePlace.current
    if (place != null && list.isNotEmpty()) {
        place.poster = true
        DisposableEffect(place) { onDispose { place.poster = false } }
    }
    val first = list.firstOrNull { it !in BrokenImages }
    BoxWithConstraints(
        Modifier.fillMaxSize().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.background(C.Surface)
    ) {
        if (first != null) AsyncImage(
            model = remember(first) { softPoster(ctx, first) },
            contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
        )
        Box(
            Modifier.fillMaxSize().background(
                startToEndGradient(listOf(Color.Black.copy(alpha = 0.86f), Color.Black.copy(alpha = 0.72f), Color.Black.copy(alpha = 0.42f)))
            )
        )
        val inset = POSTER_INSET
        val posterH = (maxHeight - inset * 2).coerceAtLeast(0.dp)
        val posterW = posterH * (2f / 3f)
        if (list.isNotEmpty()) Box(
            Modifier.align(Alignment.CenterEnd).padding(end = inset).size(posterW, posterH)
                .graphicsLayer { shadowElevation = 10f; shape = RoundedCornerShape(5.dp); clip = true }
                .background(C.Surface)
        ) {
            val cover = LocalCardCover.current
            FallbackImage(list, name, Modifier.fillMaxSize(), moreFor = moreFor, onShown = { url -> cover?.drawn(url) }) {}
        }
        // the name beside the poster, and before the card's badge when it's in the same band (a long name never runs
        // under UP NEXT, WATCHED…)
        val beside = if (list.isNotEmpty()) posterW + inset + 10.dp else 10.dp
        val end = if (badgeBeside(place, titleTop)) maxOf(beside, place!!.room + 10.dp) else beside
        FitName(
            name.ifBlank { "CINEMANA" }, Txt.bannerNameSmall, maxLines = 3, bottom = !titleTop,
            modifier = Modifier.align(if (titleTop) Alignment.TopStart else Alignment.BottomStart).fillMaxSize()
                .padding(start = 10.dp, top = 9.dp, bottom = 9.dp, end = end),
        )
    }
}

/**
 * The title at the top of a page (Home, a title's page): its logo (TMDB, transparent; the Arabic one
 * first with Arabic titles), always in the same box ([maxWidth] wide at most), at its bottom corner. Its
 * name in plain words in the same place while the logo loads or when there's none ([text] instead of a
 * logo: a collection's name), fitted by [FitName], and free to use the whole width it's given. The box
 * never changes size, so nothing below it moves. [spot]: where the logo is, for the staged move ([PageMove]).
 */
@Composable
fun TitleLogo(
    video: Video?,
    ar: Boolean,
    modifier: Modifier = Modifier,
    text: String? = null,
    height: Dp = 96.dp,
    maxWidth: Dp = 400.dp,
    style: TextStyle = Txt.pageTitle,
    spot: LogoSpot? = null,
) {
    val art = rememberCardArt(video.takeIf { text == null })
    val arabic = ar || (video != null && CinemaApp.instance.repo.backdrops.languages.isArabicVersion(video))
    val url = if (text == null) art?.bigLogo(arabic).orEmpty() else ""
    val name = text ?: video?.let { cardName(it, ar) }.orEmpty()
    val titleKey = text ?: video?.showId
    val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
    if (spot != null) SideEffect { spot.follow(if (url in BrokenImages) "" else url, rtl) }
    var shown by remember(url) { mutableStateOf(false) }
    // A logo on its way shows without the name flashing first; a slow one has the name meanwhile. A
    // logo found while the name already shows takes its place once it's there.
    val nameWasOn = remember(titleKey) { BooleanArray(1) }
    var waited by remember(titleKey, url) { mutableStateOf(url.isEmpty() || nameWasOn[0]) }
    LaunchedEffect(titleKey, url) { if (!waited) { delay(500); waited = true } }
    if (!shown && waited) nameWasOn[0] = true
    // (the fades are read while drawing: a fade redraws, nothing else)
    val logoAlpha = animateFloatAsState(if (shown) 1f else 0f, tween(220), label = "logo")
    // (the staged move's carried logo gives way to this one once it's fully faded in)
    if (spot != null) LaunchedEffect(spot, url) { snapshotFlow { shown && logoAlpha.value >= 0.99f }.collect { spot.ready = it } }
    val nameAlpha = animateFloatAsState(if (!shown && waited) 1f else 0f, tween(180), label = "name")
    val nameOn by remember { derivedStateOf { nameAlpha.value > 0f } }
    Box(modifier.height(height).fillMaxWidth(), contentAlignment = Alignment.BottomStart) {
        if (nameOn) FitName(
            name, style, bottom = true, modifier = Modifier.fillMaxSize().graphicsLayer { alpha = nameAlpha.value },
        )
        if (url.isNotEmpty() && url !in BrokenImages) AsyncImage(
            model = url, contentDescription = name, contentScale = ContentScale.Fit, alignment = Alignment.BottomStart,
            onSuccess = { r ->
                shown = true
                r.painter.intrinsicSize.takeIf { it.isSpecified }?.let { spot?.drawn(it.width, it.height) }
            },
            onError = { r -> BrokenImages.note(url, r.result.throwable); shown = false; waited = true },
            modifier = Modifier.widthIn(max = maxWidth).fillMaxSize()
                .then(if (spot != null) Modifier.onPlaced { spot.placed(it) } else Modifier)
                .graphicsLayer { alpha = logoAlpha.value },
        )
    }
}

package com.cinematv.app.ui.components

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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.cinematv.app.CinemaApp
import com.cinematv.app.data.model.Video
import com.cinematv.app.data.repo.ArtKind
import com.cinematv.app.data.repo.ArtPick
import com.cinematv.app.data.repo.CardArt
import com.cinematv.app.data.repo.Decision
import com.cinematv.app.ui.theme.C
import com.cinematv.app.ui.theme.Txt
import kotlinx.coroutines.delay

/** No card pictures to be had (sharp card pictures off, TMDB not reachable): the card is built from Cinemana's poster. */
private val NO_ART = CardArt()

/** How long a card waits for the text reader's answer before showing the look TMDB's marks give (ms). */
private const val READER_PATIENCE_MS = 1_500L

/**
 * A title's card pictures (TMDB): known now, else looked up a moment after the card appears (usually
 * [PosterWarmer] has done it already). Null while they're being looked up; empty when there are none
 * to be had (Settings → Pictures' sharp card pictures off, or TMDB not reachable).
 */
@Composable
fun rememberCardArt(video: Video?): CardArt? {
    val on = PictureSettings.hdPosters
    val repo = CinemaApp.instance.repo
    val id = video?.showId.orEmpty()
    val known = remember(id, on) { if (!on || video == null || id.isBlank()) NO_ART else repo.backdrops.cachedArt(video) }
    val art by produceState(known, id, on) {
        if (value != null || video == null) return@produceState
        repo.backdrops.cachedArt(video)?.let { value = it; return@produceState }
        delay(200)
        value = runCatching { repo.backdrops.cardArt(video) { repo.cachedInfo(id) ?: repo.info(id) } }.getOrNull() ?: NO_ART
    }
    return art
}

/**
 * The name to show for a title on its card and at the top of a page: TMDB's own (in Arabic with Arabic
 * titles, when TMDB has one), else Cinemana's. (Read where the card's pictures are read too, so it
 * changes to TMDB's as soon as they're known.)
 */
fun cardName(video: Video, ar: Boolean): String = CinemaApp.instance.repo.backdrops.cleanName(video, ar)

/**
 * The look of a title's card ([CardArt.decide]), checked by the text reader when it's on: the card
 * asks it to read the picture it would show (usually read ahead already) and waits a moment for the
 * answer; meanwhile [Decision.next] isn't null. Null while the card's pictures are being looked up.
 */
@Composable
private fun rememberDecision(video: Video, art: CardArt?, arabic: Boolean): Decision? {
    val answers = TitleReader.answers()
    val reading = answers != null
    var decision by remember(art, arabic, reading) { mutableStateOf(art?.decide(arabic, answers)) }
    LaunchedEffect(art, arabic, reading) {
        if (art == null || answers == null) return@LaunchedEffect
        val names = TitleReader.namesOf(video, art)
        for (step in 0 until 3) {
            val d = art.decide(arabic, answers)
            decision = d
            val next = d.next ?: break
            // couldn't be read (no picture, reader off): the look TMDB's marks give
            if (TitleReader.read(next, names, soon = true) == null) { decision = Decision(d.pick, null); break }
        }
    }
    return decision
}

/**
 * The picture of a title's wide card, the same way for every title (Prime Video-like):
 *  1. TMDB's wide picture with the title written on it;
 *  2. else its plain wide picture with the title's logo at the bottom corner, over a soft shade;
 *  3. else the plain picture with the name written in the app's own style, in the same place;
 *  4. else (not on TMDB, or no wide pictures) a card built from the poster: the poster's colours
 *     softly blurred behind, the poster itself at the far side, the name on a dark side.
 * Never a poster stretched to fit. Arabic titles (or a title in Arabic): the Arabic picture and logo
 * come first. The text reader (Settings → Pictures) checks the pictures' marks (see [CardArt.decide]).
 * While the pictures are being looked up (or the reader is asked), the card shows the name on a plain
 * background. [titleTop]: the logo or the name goes small in the top corner (Continue watching, whose
 * bottom holds the bar and the time left).
 */
@Composable
fun BannerArt(video: Video, ar: Boolean, name: String? = null, titleTop: Boolean = false) {
    val art = rememberCardArt(video)
    val arabic = ar || CinemaApp.instance.repo.backdrops.isArabicVersion(video)
    val shown = name ?: cardName(video, ar)
    val decision = rememberDecision(video, art, arabic)
    // a moment's patience for the reader's answer (no look that changes a moment later)
    var patient by remember(art) { mutableStateOf(true) }
    LaunchedEffect(art) { delay(READER_PATIENCE_MS); patient = false }
    val pick = decision?.takeIf { it.next == null || !patient }?.pick
    val posters = remember(video.id) { listOf(video.imgMediumThumbObjUrl, video.imgObjUrl, video.imgThumbObjUrl) }
    val moreFor = video.showId.takeIf { it.isNotBlank() }
    // a look already known shows at once; one found while the card shows fades in (meanwhile: its name)
    Crossfade(pick, animationSpec = tween(260), label = "banner") { p ->
        when (p?.kind) {
            null -> PendingArt(shown, titleTop)
            ArtKind.TITLED, ArtKind.LOGO, ArtKind.SCENE -> WideArt(p, shown, titleTop) { PosterBanner(posters, shown, moreFor, titleTop) }
            ArtKind.POSTER -> PosterBanner(listOf(p.picture) + posters, shown, moreFor, titleTop)
        }
    }
}

/** A card whose pictures are still being looked up: its name on a plain background. */
@Composable
private fun PendingArt(name: String, titleTop: Boolean = false) {
    Box(Modifier.fillMaxSize().background(C.Surface)) {
        Text(
            name, style = Txt.bannerNameSmall, color = C.TextDim, maxLines = 2, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.align(if (titleTop) Alignment.TopStart else Alignment.BottomStart)
                .padding(start = 10.dp, top = 9.dp, bottom = 9.dp, end = 10.dp),
        )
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
    val arabic = ar || CinemaApp.instance.repo.backdrops.isArabicVersion(show)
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
    var failed by remember(p.picture) { mutableStateOf(p.picture in BrokenImages.urls) }
    if (failed) { fallback(); return }
    Box(Modifier.fillMaxSize().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }) {
        AsyncImage(
            model = p.picture, contentDescription = name, contentScale = ContentScale.Crop,
            onError = { BrokenImages.urls += p.picture; failed = true },
            modifier = Modifier.fillMaxSize(),
        )
        // Continue watching: a soft shade along the bottom, behind its bar and time left
        if (titleTop) Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.55f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.62f))))
        if (p.kind == ArtKind.TITLED) return@Box
        // a soft shade in the corner where the logo or the name goes
        if (titleTop) {
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.5f), 0.45f to Color.Transparent)))
            Box(Modifier.fillMaxSize().background(startToEndGradient(listOf(Color.Black.copy(alpha = 0.3f), Color.Transparent, Color.Transparent))))
        } else {
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.3f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.7f))))
            Box(Modifier.fillMaxSize().background(startToEndGradient(listOf(Color.Black.copy(alpha = 0.45f), Color.Transparent, Color.Transparent))))
        }
        var logoFailed by remember(p.logo) { mutableStateOf(p.logo.isEmpty() || p.logo in BrokenImages.urls) }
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
                    onError = { BrokenImages.urls += p.logo; logoFailed = true },
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        if (!wantLogo || (!logoShown && waited)) Text(
            name, style = if (titleTop) Txt.bannerNameSmall else Txt.bannerName, maxLines = 2, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.align(corner).fillMaxWidth(if (titleTop) 0.6f else 0.82f)
                .padding(start = 10.dp, top = 9.dp, bottom = 9.dp),
        )
    }
}

/**
 * A wide card built from a poster (a title with no wide pictures, a collection): the poster's own
 * colours softly blurred behind (the poster decoded tiny and stretched: a real blur needs Android 12),
 * darkened on the name's side whatever the poster's colours, so white words always read (a light
 * poster too); the poster itself at the far side, in its real colours. Drawn as one layer on the
 * cards' own dark colour, so the card's rounded corners cut it cleanly (it used to leave a light,
 * jagged edge). [titleTop]: the name goes in the top corner (Continue watching).
 */
@Composable
fun PosterBanner(pictures: List<String?>, name: String, moreFor: String? = null, titleTop: Boolean = false) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val list = remember(pictures) { pictures.mapNotNull { it?.takeIf { u -> u.isNotBlank() } }.distinct() }
    val first = list.firstOrNull { it !in BrokenImages.urls }
    BoxWithConstraints(
        Modifier.fillMaxSize().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.background(C.Surface)
    ) {
        if (first != null) AsyncImage(
            model = remember(first) {
                coil.request.ImageRequest.Builder(ctx).data(first).size(12, 18).precision(coil.size.Precision.EXACT).build()
            },
            contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
        )
        Box(
            Modifier.fillMaxSize().background(
                startToEndGradient(listOf(Color.Black.copy(alpha = 0.86f), Color.Black.copy(alpha = 0.72f), Color.Black.copy(alpha = 0.42f)))
            )
        )
        val inset = 7.dp
        val posterH = (maxHeight - inset * 2).coerceAtLeast(0.dp)
        val posterW = posterH * (2f / 3f)
        if (list.isNotEmpty()) Box(
            Modifier.align(Alignment.CenterEnd).padding(end = inset).size(posterW, posterH)
                .graphicsLayer { shadowElevation = 10f; shape = RoundedCornerShape(5.dp); clip = true }
                .background(C.Surface)
        ) {
            FallbackImage(list, name, Modifier.fillMaxSize(), moreFor = moreFor) {}
        }
        Text(
            name.ifBlank { "CINEMANA" }, style = Txt.bannerNameSmall, maxLines = 3, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.align(if (titleTop) Alignment.TopStart else Alignment.BottomStart)
                .padding(start = 10.dp, top = 9.dp, bottom = 9.dp, end = if (list.isNotEmpty()) posterW + inset + 10.dp else 10.dp),
        )
    }
}

/**
 * The title at the top of a page (Home, a title's page): its logo (TMDB, transparent; the Arabic one
 * first with Arabic titles), always in the same box, at its bottom corner. Its name in plain words in
 * the same place while the logo loads or when there's none ([text] instead of a logo: a collection's
 * name). The box never changes size, so nothing below it moves.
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
) {
    val art = rememberCardArt(video.takeIf { text == null })
    val arabic = ar || (video != null && CinemaApp.instance.repo.backdrops.isArabicVersion(video))
    val url = if (text == null) art?.bigLogo(arabic).orEmpty() else ""
    val name = text ?: video?.let { cardName(it, ar) }.orEmpty()
    val titleKey = text ?: video?.showId
    var shown by remember(url) { mutableStateOf(false) }
    // A logo on its way shows without the name flashing first; a slow one has the name meanwhile. A
    // logo found while the name already shows takes its place once it's there.
    val nameWasOn = remember(titleKey) { BooleanArray(1) }
    var waited by remember(titleKey, url) { mutableStateOf(url.isEmpty() || nameWasOn[0]) }
    LaunchedEffect(titleKey, url) { if (!waited) { delay(500); waited = true } }
    if (!shown && waited) nameWasOn[0] = true
    val logoAlpha by animateFloatAsState(if (shown) 1f else 0f, tween(220), label = "logo")
    val nameAlpha by animateFloatAsState(if (!shown && waited) 1f else 0f, tween(180), label = "name")
    Box(modifier.height(height).widthIn(max = maxWidth).fillMaxWidth(), contentAlignment = Alignment.BottomStart) {
        if (nameAlpha > 0f) Text(
            name, style = style, maxLines = 2, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.graphicsLayer { alpha = nameAlpha },
        )
        if (url.isNotEmpty() && url !in BrokenImages.urls) AsyncImage(
            model = url, contentDescription = name, contentScale = ContentScale.Fit, alignment = Alignment.BottomStart,
            onSuccess = { shown = true },
            onError = { BrokenImages.urls += url; shown = false; waited = true },
            modifier = Modifier.fillMaxSize().graphicsLayer { alpha = logoAlpha },
        )
    }
}

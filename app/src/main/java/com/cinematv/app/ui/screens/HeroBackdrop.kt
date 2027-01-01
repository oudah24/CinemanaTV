@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.cinematv.app.ui.screens

import com.cinematv.app.attempt
import com.cinematv.app.CinemaApp
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.filled.*
import androidx.compose.runtime.*
import kotlinx.coroutines.flow.first
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.cinematv.app.data.model.Video
import com.cinematv.app.ui.components.*
import com.cinematv.app.ui.theme.Ui
import com.cinematv.app.ui.t
import kotlinx.coroutines.delay

// The picture behind the pages (Home, a title's page): a title's backgrounds in turn, its own picture, the move between
// them. Until 1.65 in MainScreen.kt.

/** Reads the banner's title itself, so changing it redraws only the backdrop. */
@Composable
internal fun HeroBackdropOf(state: State<Video?>, modifier: Modifier) = HeroBackdrop(state.value, modifier)

@Composable
fun HeroBackdrop(video: Video?, modifier: Modifier = Modifier) {
    val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
    // an episode stands for its show: the show's pictures (looked up and kept once per show)
    val target = video?.let { Triple(it.poster, it.showId, it.isSeries || it.isEpisode) }
    // another title's picture fading in: it can't be carried to a title's page meanwhile ([PageMove])
    val before = remember { arrayOfNulls<Triple<String?, String, Boolean>>(1) }
    val latest by rememberUpdatedState(target)
    SideEffect {
        if (before[0] != null && before[0] != target) PageMove.homePicture.busy(HERO_FADE_MS)
        before[0] = target
    }
    val posterRoom = homeHeaderHeight() - POSTER_TOP - 22.dp
    // A title shown as its poster alone (no wide picture) stands in the lit room by itself: the shading made to
    // melt a wide picture into the page fades away (only the title on show's own report counts, not one fading out)
    var look by remember { mutableStateOf<Pair<String?, Boolean>>(null to false) }
    val bare = target != null && look.first == target.second && look.second
    val shading by animateFloatAsState(if (bare) 0f else 1f, tween(HERO_FADE_MS), label = "shading")
    Box(modifier.fillMaxSize()) {
        AnimatedContent(
            target,
            transitionSpec = {
                // (the picture leaving decides: the one coming in hasn't said yet what it is)
                val leavingBare = look.second && look.first == initialState?.second
                if (leavingBare) fadeIn(tween(POSTER_IN_MS, delayMillis = POSTER_OUT_MS, easing = LinearOutSlowInEasing))
                    .togetherWith(fadeOut(tween(POSTER_OUT_MS, easing = FastOutLinearInEasing)))
                else fadeIn(tween(HERO_FADE_MS)).togetherWith(fadeOut(tween(HERO_FADE_MS)))
            },
            label = "hero",
            modifier = Modifier.align(Alignment.TopEnd).fillMaxWidth(0.62f).fillMaxHeight(0.72f)
                // (where the picture is, for the one carried to a title's page and back; hidden while it's carried back)
                .onPlaced { PageMove.homePicture.placed(it) }
                .graphicsLayer { alpha = PageMove.pictureAlpha(PageMove.homePicture) }
                .clipToBounds(),
        ) { shown ->
            val url = shown?.first
            // a very slow zoom while you rest on a title (Prime-style); a new title starts it again, coming back from
            // the title's page carries it on from where it was
            val zoom = remember(url) { androidx.compose.animation.core.Animatable(HeroZoom.resume(url)) }
            LaunchedEffect(url) {
                val left = ((HeroZoom.MAX - zoom.value) / (HeroZoom.MAX - 1f) * HeroZoom.MS).toInt()
                if (left > 0) zoom.animateTo(HeroZoom.MAX, tween(left, easing = androidx.compose.animation.core.LinearEasing))
            }
            DisposableEffect(url) { onDispose { if (shown == latest) HeroZoom.keep(url, zoom.value) } }
            // shows: their sharp pictures, taking turns (Cinemana's small one only until they're known)
            ShowBackdrop(
                // (a poster alone in the room keeps still: the slow zoom is a wide picture's, it would walk a poster out of the
                // TV's safe area)
                url, shown?.second, shown?.third == true,
                Modifier.fillMaxSize().graphicsLayer { val z = if (bare) 1f else zoom.value; scaleX = z; scaleY = z },
                spot = if (shown == target) PageMove.homePicture else null, zoom = { zoom.value },
                // a poster (no wide picture) stands in the top's own space, clear of the first row
                posterRoom = posterRoom, onLook = { b -> look = shown?.second to b },
            )
        }
        // (the title page's picture on its way back here; it brings its own shading until it lands)
        PageMove.PictureSlot(PageMove.homePicture)
        Box(
            Modifier.align(Alignment.TopEnd).fillMaxWidth(0.62f).fillMaxHeight(0.72f)
                .graphicsLayer { alpha = PageMove.shadingAlpha(PageMove.homePicture) * shading }
                .roomFadeStartToEnd(rtl, 0.6f)
        )
        Box(
            Modifier.fillMaxWidth().fillMaxHeight(0.72f).graphicsLayer { alpha = PageMove.shadingAlpha(PageMove.homePicture) * shading }
                .roomFadeDown(0.45f, 1f)
        )
    }
}

/** A poster alone leaving (ms), and the next picture coming in after it (ms): a fade-through, no double exposure. */
private const val POSTER_OUT_MS = 160
private const val POSTER_IN_MS = 300

/** Home's picture: a new title's fades in over the last one's (ms). */
private const val HERO_FADE_MS = 450

/**
 * Home's slow zoom on the picture shown (a title's own), kept while one of the titles is open: back on Home,
 * the zoom carries on from there instead of starting again.
 */
internal object HeroZoom {
    const val MAX = 1.06f
    const val MS = 9_000
    private var title: String? = null
    private var value = 1f
    fun resume(t: String?): Float = if (t != null && t == title) value else 1f
    fun keep(t: String?, v: Float) { title = t; value = v }
    /** A window opening fresh starts from the beginning, as a cold start does ([com.cinematv.app.UiSession]). */
    internal fun reset() { title = null; value = 1f }
}

/**
 * A title's background: its sharp full-size pictures (TMDB for movies and shows, TVmaze for shows),
 * several of them taking turns with a slow fade. Cinemana's small picture is only used while a
 * title's sharp pictures aren't known yet (they fade in over it) or when there are none; once they
 * are known it is never shown again for that title. [spot]: what's shown, for the picture carried
 * between Home and a title's page ([PageMove]; Cinemana's own picture is never carried); [zoom]: how
 * much the picture is zoomed now.
 */
@Composable
fun ShowBackdrop(
    fallback: String?, titleId: String?, isShow: Boolean, modifier: Modifier,
    spot: PictureSpot? = null, zoom: () -> Float = { 1f },
    posterRoom: Dp? = null,     // a poster's height at most (it then stands at the top), else it's centred
    onLook: ((bare: Boolean) -> Unit)? = null,   // true: a poster alone in the room (see OwnPicture), false: a wide picture
) {
    val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
    // Settings → Pictures: sharp backgrounds off = Cinemana's picture only
    if (!PictureSettings.hdBackdrops) {
        if (spot != null) SideEffect { spot.follow(titleId, "", rtl, zoom) }
        Box(modifier) { if (fallback != null) OwnPicture(fallback, posterRoom, onLook) }
        return
    }
    val repo = CinemaApp.instance.repo
    val inMemory = remember(titleId) { titleId?.let { repo.backdrops.backgrounds.cached(it) }?.takeIf { it.isNotEmpty() } }
    // false while it's being checked whether this title's pictures were saved on the TV before
    var checked by remember(titleId) { mutableStateOf(inMemory != null || titleId == null) }
    var knownBefore by remember(titleId) { mutableStateOf(inMemory != null) }
    val pics by com.cinematv.app.ui.components.produceKeyedState(inMemory, titleId, isShow) {
        if (titleId == null || value != null) return@produceKeyedState
        val saved = attempt { repo.backdrops.backgrounds.saved(titleId) }.getOrNull()
        if (!saved.isNullOrEmpty()) { knownBefore = true; value = saved; checked = true; return@produceKeyedState }
        checked = true
        val video = attempt { repo.catalog.cachedInfo(titleId) ?: repo.catalog.info(titleId) }.getOrNull() ?: return@produceKeyedState
        value = attempt { repo.backdrops.backgrounds.forTitle(video, isShow) }.getOrNull()?.takeIf { it.isNotEmpty() }
    }
    Box(modifier) {
        val list = pics
        // Cinemana's own picture says what it is only while it's the one shown: under the sharp pictures (a title seen
        // for the first time keeps it there while they come in), a poster's late answer would take the shading off a
        // wide picture, leaving its edges hard (the owner's TV, 24 Dec: every title opened from a person's page)
        if (checked && (!knownBefore || list.isNullOrEmpty()) && fallback != null) OwnPicture(fallback, posterRoom, onLook.takeIf { list.isNullOrEmpty() })
        if (!list.isNullOrEmpty() && titleId != null) {
            if (onLook != null) SideEffect { onLook(false) }
            Slideshow(titleId, list, Modifier.fillMaxSize(), spot, zoom)
        }
        else if (spot != null) SideEffect { spot.follow(titleId, "", rtl, zoom) }
    }
}

/**
 * Cinemana's own picture of a title, as a background: a wide one fills the place; a poster (taller than wide)
 * isn't stretched to fill it (blurred, its middle blown up), it stands whole at the far side, over its own
 * colours softly blurred ([com.cinematv.app.ui.components.softPoster]: the same picture as its card's) and darkened.
 * Nothing shows until it's known which it is.
 */
@Composable
private fun OwnPicture(url: String, posterRoom: Dp? = null, onPoster: ((Boolean) -> Unit)? = null) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    // big pictures have their own downloads and space on the TV (the cards' posters never wait for them)
    val big = CinemaApp.instance.bigPictures
    var aspect by remember(url) { mutableFloatStateOf(0f) }
    val poster = aspect in 0.01f..1.2f
    // with its own space (Home's top), a poster stands alone in the room: the room is already lit with its colour,
    // so no blurred copy of it behind (and no shading over it, see HeroBackdrop)
    val bare = poster && posterRoom != null
    if (aspect > 0f && onPoster != null) SideEffect { onPoster(bare) }
    BoxWithConstraints(Modifier.fillMaxSize().clipToBounds()) {
        if (poster && !bare) {
            AsyncImage(
                model = remember(url) { com.cinematv.app.ui.components.softPoster(ctx, url) },
                contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
            )
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)))
        }
        val posterH = if (posterRoom != null) minOf(maxHeight * 0.78f, posterRoom) else maxHeight * 0.78f
        AsyncImage(
            model = url, contentDescription = null, imageLoader = big,
            contentScale = if (poster) ContentScale.Fit else ContentScale.Crop,
            onSuccess = { r -> r.painter.intrinsicSize.takeIf { it.height > 0f }?.let { aspect = it.width / it.height } },
            modifier = (if (poster) Modifier.align(if (posterRoom != null) Alignment.TopEnd else Alignment.CenterEnd)
                .padding(top = if (posterRoom != null) POSTER_TOP else 0.dp, end = 56.dp).size(posterH * 0.667f, posterH)
                .graphicsLayer { shadowElevation = 24f; shape = Ui.ShapeM; clip = true }
                else Modifier.fillMaxSize())
                .graphicsLayer { alpha = if (aspect > 0f) 1f else 0f },
        )
    }
}

/** Where a poster standing in the top's own space starts (see [OwnPicture]): the TV's safe area. */
private val POSTER_TOP = Ui.EdgeTop

/** The picture the latest title's background shows: a page showing that title next starts with it. */
internal object ShownPicture {
    private var titleId: String? = null
    private var url: String? = null
    fun note(id: String, picture: String) { titleId = id; url = picture }
    fun of(id: String): String? = url?.takeIf { titleId == id }
    /** A window opening fresh is a new visit: its first picture is the one planned for it ([TitleBackgrounds.startOrder]). */
    internal fun reset() { titleId = null; url = null }
}

/**
 * The title's pictures: in a new order every visit, starting with a picture picked at random (not
 * one that started a visit lately). The next visit's first picture is fetched quietly meanwhile, so
 * it appears at once. With Settings → Pictures they take turns every few seconds, the next one
 * loaded before it fades in. Pictures are fetched at screen size (the files can be 4K).
 */
@Composable
private fun Slideshow(titleId: String, list: List<String>, modifier: Modifier, spot: PictureSpot?, zoom: () -> Float) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
    val loader = CinemaApp.instance.bigPictures
    val plan by produceState<Pair<List<String>, String?>?>(null, titleId, list) {
        // (a page showing the title Home was showing, or back to it: the picture on screen goes on)
        val going = ShownPicture.of(titleId)
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            CinemaApp.instance.repo.backdrops.backgrounds.startOrder(titleId, list, going)
        }
    }
    val p = plan
    if (p == null) {
        if (spot != null) SideEffect { spot.follow(titleId, "", rtl, zoom) }
        return
    }
    val pics = p.first
    var index by remember(pics) { mutableIntStateOf(0) }
    LaunchedEffect(pics, index) { pics.getOrNull(index)?.let { ShownPicture.note(titleId, it) } }
    val current = pics[index.coerceIn(0, pics.lastIndex)]
    if (spot != null) {
        SideEffect { spot.follow(titleId, current, rtl, zoom) }
        DisposableEffect(spot) { onDispose { spot.gone() } }
    }
    // Settings → Pictures: one picture, or several taking turns every N seconds
    val turns = PictureSettings.backdropTurns
    val seconds = PictureSettings.backdropSeconds
    suspend fun fetch(url: String): Boolean = attempt {
        val screen = ctx.resources.displayMetrics
        loader.execute(
            coil.request.ImageRequest.Builder(ctx).data(url).size(screen.widthPixels, screen.heightPixels).build()
        ) is coil.request.SuccessResult
    }.getOrDefault(false)
    LaunchedEffect(p) {
        val upcoming = p.second ?: return@LaunchedEffect
        // for another visit: after this one's first picture and a while on it, when nothing on screen wants the internet,
        // and only kept on the TV (until 1.67 it was made at the screen's size too, and took the place of pictures in use)
        delay(5_000)
        while (com.cinematv.app.ui.components.Quiet.busy || com.cinematv.app.ui.components.PictureLoads.busy) delay(300)
        attempt { com.cinematv.app.ui.components.PictureLoads.keep(loader, ctx, upcoming) }
    }
    LaunchedEffect(pics, turns, seconds) {
        if (pics.size < 2 || !turns) return@LaunchedEffect
        while (true) {
            delay(seconds * 1_000L)
            val next = (index + 1) % pics.size
            if (fetch(pics[next])) {
                spot?.busy(TURN_FADE_MS)        // (fading from one picture to the next: not carried meanwhile)
                index = next
            }
        }
    }
    Crossfade(current, animationSpec = tween(TURN_FADE_MS), label = "backdrop", modifier = modifier) { url ->
        // (a picture carried here by a page move lands on this one: it shows at once, no fade of its own, hidden until
        // the carried one gives way to it exactly over it; a fade here would show the background through it)
        val landing = remember(url) { spot != null && PageMove.landsOn(spot, url) }
        AsyncImage(
            model = remember(url) { coil.request.ImageRequest.Builder(ctx).data(url).crossfade(if (landing) 0 else PICTURE_FADE_MS).build() },
            contentDescription = null, imageLoader = loader, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
            // drawn: the carried picture can give way to it (one from the TV's storage fades in first)
            onSuccess = { r ->
                val fades = !landing && r.result.dataSource != coil.decode.DataSource.MEMORY_CACHE
                if (fades) com.cinematv.app.ui.components.Quiet.fading(PICTURE_FADE_MS)
                spot?.drawnNow(url, if (fades) PICTURE_FADE_MS else 0)
            },
        )
    }
}

/** A title's pictures taking turns: one fades into the next (ms) … */
private const val TURN_FADE_MS = 1_200
/** … and one loaded from the TV's storage or the internet fades in (ms). */
private const val PICTURE_FADE_MS = 700

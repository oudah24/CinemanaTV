@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.cinematv.app.ui.screens

import com.cinematv.app.attempt
import com.cinematv.app.ui.theme.linesFor
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import kotlinx.coroutines.delay
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import kotlinx.coroutines.launch
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.cinematv.app.data.model.UserListKind
import com.cinematv.app.data.model.Video
import com.cinematv.app.data.repo.ProgressEntry
import com.cinematv.app.data.repo.Trailer
import com.cinematv.app.ui.components.*
import com.cinematv.app.ui.theme.C
import com.cinematv.app.ui.theme.Motion
import com.cinematv.app.ui.theme.Ui
import com.cinematv.app.player.Start
import com.cinematv.app.ui.t

private val APOSTROPHES = Regex("""['’`]""")
private val NON_WORD = Regex("""[^\p{L}\p{N}]+""")

@Composable
fun DetailsScreen(
    id: String,
    lastHint: String? = null,
    autoPlay: Boolean = false,
    play: (String, Long) -> Unit,
    openDetails: (String) -> Unit,
    openPerson: (String, String, List<String>) -> Unit,
    openTrailer: (Trailer, String, String?) -> Unit,
    back: () -> Unit,
) {
    val vm: DetailsViewModel = viewModel(key = "details_$id") { DetailsViewModel(id, lastHint) }
    val screen = "details/$id"
    val appState: AppStateViewModel = viewModel()
    val state by vm.state.collectAsStateWithLifecycle()
    val ownProgress by appState.progress.collectAsStateWithLifecycle()
    val settings by appState.settings.collectAsStateWithLifecycle()
    val pickedSeason by vm.selectedSeason.collectAsStateWithLifecycle()
    val similar by vm.similar.collectAsStateWithLifecycle()
    val trailer by vm.trailer.collectAsStateWithLifecycle()
    val castPhotos by vm.castPhotos.collectAsStateWithLifecycle()
    val castNames by vm.castNames.collectAsStateWithLifecycle()
    val ar = settings.preferArabicTitles
    // Back: the staged move the other way, when the page was opened with it (see PageMove)
    androidx.activity.compose.BackHandler(enabled = PageMove.on) { PageMove.back(id, back) }

    // the page showed its placeholders first: the real page fades in over them (never swapped in at once)
    val sawPlaceholders = remember { BooleanArray(1) }
    // (placed: the staged move knows the page is there)
    Box(Modifier.fillMaxSize().onPlaced { PageMove.placed(id) }) {
    when (val st = state) {
        is Load.Loading -> {
            SideEffect { sawPlaceholders[0] = true }
            // (a picture carried here from Home goes on gliding while the placeholders show: never gone for a moment)
            Box(Modifier.fillMaxSize().roomBackground()) {
                PageMove.PictureSlot(PageMove.pagePicture)
                Box(Modifier.fillMaxSize().arrive(PageMove.Stage.HEADER, rise = 0.dp)) { DetailsSkeleton() }
            }
        }
        is Load.Err -> ErrorState(st.message) { vm.load() }
        is Load.Ok -> {
            val d = st.data
            val v = d.video
            // the page has what it shows first: a move opening it can show it now
            SideEffect { PageMove.ready(id) }
            val fadeIn = remember { androidx.compose.animation.core.Animatable(if (sawPlaceholders[0]) 0f else 1f) }
            LaunchedEffect(Unit) { fadeIn.animateTo(1f, tween(Motion.IN_MS)) }
            // (an episode whose copy Cinemana replaced keeps its mark: WatchedRule.withSlots)
            val progress = remember(ownProgress, v.id, d.episodes) { com.cinematv.app.data.repo.WatchedRule.withSlots(ownProgress, v.id, d.episodes) }
            val playFocus = remember { FocusRequester() }
            // the title's card pictures and names (TMDB): the page shows its clean name
            val art = rememberCardArt(v)
            // a Trailer button known as the page shows is simply there; one found later slides in
            val shownAt = remember { System.currentTimeMillis() }
            // (whether the page's top and its buttons are still out of sight, coming in with a move: what arrives
            // meanwhile is simply there; read as a yes or no, so the move's frames don't rebuild the page)
            val headerHidden by remember { derivedStateOf { PageMove.progress(PageMove.Stage.HEADER) < 0.05f } }
            val buttonsHidden by remember { derivedStateOf { PageMove.progress(PageMove.Stage.BUTTONS) < 0.05f } }

            val hintId = d.lastHint
            val target: Video = remember(d, progress) {
                // (the last episode in the history counts as watched only if it wasn't just started elsewhere)
                val elsewhere = d.startedElsewhere(progress)
                nextUp(v, d.episodes, progress, { (it.id == hintId && it.id != elsewhere) || d.isWatched(it, progress) }, d.focusEpisodeId)
            }
            // "Play" only points at an episode once we know what was watched (never the wrong one).
            val ready = d.complete && (d.episodes.isEmpty() || d.watchedLoaded || d.focusEpisodeId != null ||
                hintId != null || d.episodes.any { progress[it.id]?.standsForShow() == true })
            val targetProgress = progress[target.id]
            val seasons = remember(d.episodes) { d.episodes.map { it.seasonNo }.distinct().sorted() }
            // until a season is picked, show the one holding the episode "Play" points at
            val season = if (pickedSeason >= 0) pickedSeason else target.seasonNo
            // open on the season of the episode we're pointing at
            LaunchedEffect(target.id, ready) { if (ready && (v.isSeries || d.episodes.isNotEmpty())) vm.selectedSeason.value = target.seasonNo }
            // what Play starts gets ready before it's pressed: its files, its subtitles, the connection to its server
            // (what's still being got ready stops when the page closes, or points at another episode)
            DisposableEffect(ready, target.id) {
                if (ready) com.cinematv.app.player.PlayWarmer.opened(target.id)
                onDispose { com.cinematv.app.player.PlayWarmer.left(target.id) }
            }
            // Opened from the banner's Play on a series: start the right episode as soon as it's known.
            var autoPlayed by rememberSaveable { mutableStateOf(false) }
            LaunchedEffect(ready, target.id) {
                if (autoPlay && ready && !autoPlayed) { autoPlayed = true; play(target.id, Start.RESUME) }
            }

            // Netflix-style: the description collapses while you browse seasons/episodes, so nothing
            // ever scrolls off the top and nothing jumps around.
            var lower by remember { mutableStateOf(false) }
            // Back from the player / another title puts the highlight where it was; otherwise on Play.
            LaunchedEffect(Unit) { if (!FocusRestore.pendingFor(screen)) { delay(80); runCatching { playFocus.requestFocus() } } }

            // the room keeps the title's colour from Home (the same title), or takes it (see RoomLight)
            // the colour of the card it was opened from (the same as on Home), kept while this page's cards are browsed
            // (read once, untracked: the page isn't redrawn when the highlight moves among its own cards)
            RoomLit(remember(v.showId) { androidx.compose.runtime.snapshots.Snapshot.withoutReadObservation { pagePicture(v) } })
            // A title shown as its poster alone (no wide picture) stands in the lit room above the episodes, unshaded,
            // and steps back while you browse below (the rows rise to where it stands): see HeroBackdrop
            var look by remember(v.id) { mutableStateOf<Pair<String?, Boolean>>(null to false) }
            val bare = look.first == v.id && look.second
            val shading by animateFloatAsState(if (bare) 0f else 1f, tween(450), label = "shading")
            val posterShown by animateFloatAsState(if (bare && lower) 0f else 1f, tween(Motion.IN_MS), label = "poster")
            // (the background and the pictures aren't part of the fade from the placeholders: a picture carried here
            // goes on as it is, and the page's own fades in by itself as it loads)
            Box(Modifier.fillMaxSize().roomBackground()) {
                // sharp pictures taking turns (Cinemana's small one only until they're known)
                // (opened from Home, Home's picture glides here and gives way to this one; else it comes in last)
                ShowBackdrop(
                    v.poster, v.id, v.isSeries || d.episodes.isNotEmpty(),
                    Modifier.align(Alignment.TopEnd).fillMaxWidth(PageMove.PAGE_PICTURE_WIDTH).fillMaxHeight(PageMove.PAGE_PICTURE_HEIGHT)
                        .onPlaced { PageMove.pagePicture.placed(it) }
                        .graphicsLayer { alpha = PageMove.pictureAlpha(PageMove.pagePicture) * posterShown },
                    spot = PageMove.pagePicture,
                    posterRoom = DETAILS_POSTER_ROOM, onLook = { b -> look = v.id to b },
                )
                // (Home's picture on its way here, under the page's words; it brings its own shading until it lands)
                PageMove.PictureSlot(PageMove.pagePicture)
                Box(Modifier.fillMaxSize().graphicsLayer { alpha = fadeIn.value }) {
                Box(Modifier.align(Alignment.TopEnd).fillMaxWidth(PageMove.PAGE_PICTURE_WIDTH).fillMaxHeight(PageMove.PAGE_PICTURE_HEIGHT)
                    .graphicsLayer { alpha = PageMove.shadingAlpha(PageMove.pagePicture) * shading }
                    .roomFadeStartToEnd(LocalLayoutDirection.current == LayoutDirection.Rtl, 0.5f))
                Box(Modifier.fillMaxSize().graphicsLayer { alpha = PageMove.shadingAlpha(PageMove.pagePicture) * shading }
                    .roomFadeDown(0.40f, 0.80f))

                // (the page's content starts where every page's does, past where the side menu's strip would be;
                // its spacing is kept tight so the episodes, their names and the season buttons all show whole
                // below the buttons)
                // (no margin at the bottom: the lower list runs to the screen's edge, as on every page)
                Column(Modifier.fillMaxSize().padding(start = RAIL_COLLAPSED, top = 24.dp)) {
                    // ---------- the title (animates between full and compact) ----------
                    // Its logo (its name while it loads, or when it has none), its details on one line, two
                    // lines of its story and who's in it; only the logo and the details while you browse below.
                    // a series: how many seasons on the details line; how many of its episodes were watched on a
                    // line of its own under it ("25 of 176 episodes watched"), once at least one was
                    val episodeCount = remember(d.episodes) { d.episodes.distinctBy { it.id }.size }
                    val watchedCount = remember(d, progress, ready) { if (ready) d.episodes.distinctBy { it.id }.count { d.isWatched(it, progress) } else 0 }
                    val seasonsLine = if (d.episodes.isEmpty()) null else
                        "\u2066${seasons.size}\u2069 " + t(if (seasons.size == 1) "season" else "seasons")
                    // One header that changes smoothly between full and compact: the logo (or the name) keeps
                    // its full-size layout and is scaled in place (from its top corner), in a box whose height
                    // follows, so the details line glides with it; the other lines fold away and unfold at the
                    // same pace, and everything below moves along (nothing jumps).
                    val pace = tween<Float>(Motion.IN_MS)
                    // (read while laying out and drawing: the header doesn't rebuild on every frame of the change)
                    val shrink = animateFloatAsState(if (lower) 1f else 0f, pace, label = "header")
                    val unfolding = fadeIn(pace) + expandVertically(tween(Motion.IN_MS), expandFrom = Alignment.Top)
                    val folding = fadeOut(pace) + shrinkVertically(tween(Motion.IN_MS), shrinkTowards = Alignment.Top)
                    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
                    Column(Modifier.padding(horizontal = Ui.Edge).fillMaxWidth(0.6f)) {
                        val k = { 1f - (1f - LOGO_SMALL / LOGO_FULL) * shrink.value }
                        Box(Modifier.fillMaxWidth().fixedHeight { LOGO_FULL * k() }) {
                            // (after the staged move from Home, Home's logo glides onto this one: it shows once there)
                            TitleLogo(
                                v, ar,
                                Modifier.wrapContentHeight(Alignment.Top, unbounded = true).graphicsLayer {
                                    scaleX = k(); scaleY = k()
                                    transformOrigin = TransformOrigin(if (rtl) 1f else 0f, 0f)
                                    alpha = PageMove.pageLogoAlpha()
                                },
                                height = LOGO_FULL, maxWidth = 380.dp, style = com.cinematv.app.ui.theme.Txt.pageTitle,
                                spot = PageMove.pageLogo,
                            )
                        }
                        // the rest of the top comes in just after the logo (opened from Home: rising from where Home's
                        // words were)
                        Column(Modifier.arrive(PageMove.Stage.HEADER, words = PageMove.pageText)) {
                        // Cinemana's own name, when the page shows TMDB's and it says more than it
                        // ("House M.D." under the HOUSE logo adds nothing: hidden)
                        val own = v.title(ar)
                        val shownName = if (art != null) cardName(v, ar) else own
                        AnimatedVisibility(!lower && ownNameAdds(own, shownName), enter = unfolding, exit = folding) {
                            Text(
                                own, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                        Spacer(Modifier.fixedHeight { 8.dp - 2.dp * shrink.value })
                        MetaLine(v, more = seasonsLine)
                        AnimatedVisibility(!lower, enter = unfolding, exit = folding) {
                            Column {
                                // (known only after the page shows: they unfold, pushing what's below down smoothly)
                                val lateIn = if (headerHidden) EnterTransition.None else unfolding
                                AnimatedVisibility(watchedCount > 0 && episodeCount > 0, enter = lateIn, exit = folding) {
                                    WatchedLine(watchedCount, episodeCount)
                                }
                                // a show still on air: its next episode's date on TV (Cinemana adds it when it can)
                                val airing = d.extras.airing
                                AnimatedVisibility(airing != null, enter = lateIn, exit = folding) {
                                    airing?.let { a -> AiringLine(a) }
                                }
                                Spacer(Modifier.height(6.dp))
                                // two lines of its story; a longer one can be highlighted (▲ from the buttons),
                                // and OK shows all of it with the title's details (the About panel)
                                StoryLines(storyOf(v, v.isSeries || d.episodes.isNotEmpty(), ar)) { AboutPanel.show(v, ar) }
                                // (one person Cinemana lists as two is one here: joinSplitNames)
                                val starring = remember(v, castNames) {
                                    com.cinematv.app.data.repo.joinSplitNames(v.cast, castNames)
                                        .let { all -> all.filter { it.role == "Actor" }.ifEmpty { all } }.map { it.name }
                                }
                                if (starring.isNotEmpty()) {
                                    Spacer(Modifier.height(4.dp))
                                    Text(t("Starring") + ": " + starring.take(5).joinToString(", "), style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                        }
                    }
                    Spacer(Modifier.height(12.dp))

                    val lowerState = rememberLazyListState()
                    val scope = rememberCoroutineScope()
                    // ---------- buttons (always present, never wrap) ----------
                    val isEp = d.episodes.isNotEmpty() && target.id != v.id
                    val epLabel = com.cinematv.app.ui.Labels.episode(target.seasonNo, target.episodeNo)
                    val playLabel = when {
                        !ready -> t("Loading…")
                        targetProgress?.isInProgress == true && isEp -> t("Resume") + " $epLabel"
                        targetProgress?.isInProgress == true -> t("Resume")
                        isEp -> t("Play") + " $epLabel"
                        else -> t("Play")
                    }
                    // However many buttons there are, all stay reachable: the row slides along when one
                    // would come too close to the screen's edge.
                    val edgePx = with(LocalDensity.current) { Ui.Edge.toPx() }
                    val keepClear = remember(edgePx) { KeepClear(edgePx) }
                    CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides keepClear) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        // ▶ on the last button stays (never drops into a row below)
                        modifier = Modifier.arrive(PageMove.Stage.BUTTONS).fillMaxWidth().horizontalScroll(rememberScrollState())
                            .padding(horizontal = Ui.Edge).endStop().onFocusChanged {
                                // (the rows below glide back to the first one while the description opens)
                                if (it.hasFocus) { lower = false; scope.launch { lowerState.glideToTop() } }
                            },
                    ) {
                        // how far a film was watched: a thin line along its Resume button (a series' episode
                        // shows it on its own card below, once)
                        TvButton(
                            playLabel, Icons.Default.PlayArrow, Modifier.focusRequester(playFocus), primary = true,
                            progress = targetProgress?.takeIf { ready && it.isInProgress && d.episodes.isEmpty() }?.fraction,
                        ) {
                            if (ready) play(target.id, Start.RESUME)   // the page itself offers Resume / Start over
                        }
                        // the smaller buttons: just their icon, their words while highlighted (so every one fits)
                        if (ready && targetProgress?.isInProgress == true)
                            TvButton(t("Start over"), Icons.Default.Replay, compact = true) { play(target.id, 0) }
                        // the title's trailer, played here (Cinemana's own copy, else YouTube's); Back returns to it
                        AnimatedVisibility(
                            trailer != null,
                            // (known before the buttons show: simply there; later: it slides in, the next buttons
                            // moving along smoothly)
                            enter = if (buttonsHidden || System.currentTimeMillis() - shownAt < 150) EnterTransition.None
                                else fadeIn(tween(Motion.IN_MS)) + expandHorizontally(tween(Motion.IN_MS), expandFrom = Alignment.Start),
                            exit = fadeOut(tween(Motion.OUT_MS)) + shrinkHorizontally(tween(Motion.OUT_MS), shrinkTowards = Alignment.Start),
                        ) {
                            TvButton(t("Trailer"), Icons.Default.Theaters, Modifier.restoreFocus("$screen|trailer"), compact = true) {
                                // the title's sharp picture (shown while a YouTube trailer is paused)
                                val picture = if (PictureSettings.hdBackdrops)
                                    com.cinematv.app.CinemaApp.instance.repo.backdrops.backgrounds.cached(v.id)?.firstOrNull() else null
                                trailer?.let { FocusRestore.save("$screen|trailer"); openTrailer(it, v.title(ar), picture) }
                            }
                        }
                        // the same signs as the side menu and the quick options: a bookmark for My List, a heart for Favourites
                        // (these smaller ones show their words while highlighted, so every button fits on the screen)
                        TvButton(if (d.inMyList) t("In My List") else t("My List"), if (d.inMyList) Icons.Default.BookmarkAdded else Icons.Default.BookmarkAdd, compact = true) {
                            vm.toggle(UserListKind.WATCH_LATER)
                        }
                        TvButton(if (d.favorite) t("In Favourites") else t("Favourite"), if (d.favorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder, compact = true) {
                            vm.toggle(UserListKind.FAVORITES)
                        }
                        // a series (signed in): subscribe to its new episodes, as in the official app
                        d.subscribed?.let { on ->
                            TvButton(
                                if (on) t("Subscribed") else t("Subscribe"),
                                if (on) Icons.Default.NotificationsActive else Icons.Default.NotificationsNone, compact = true,
                            ) { vm.toggleSubscription() }
                        }
                    }
                    }

                    // ---------- lower area: episodes, cast, more like this ----------
                    val cast = remember(v, castNames) {
                        com.cinematv.app.data.repo.joinSplitNames(v.cast.filter { !it.id.isNullOrBlank() }.distinctBy { castKey(it) }, castNames).take(15)
                    }
                    val defaultSpec = androidx.compose.foundation.gestures.LocalBringIntoViewSpec.current
                    Spacer(Modifier.height(8.dp))
                    CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides NoNudge) {
                    Box(Modifier.weight(1f).fillMaxWidth().arrive(PageMove.Stage.ROWS)) {
                    // Each section is as tall as its content, with the same gap as rows on Home. The highlighted
                    // one slides to the top of this area while there's more below it; the list stops with its
                    // last section at the screen's bottom (no empty room after it), and when everything fits,
                    // nothing moves at all.
                    val sectionModifier: (Int) -> Modifier = { index ->
                        Modifier.padding(bottom = Ui.RowSpace).onFocusChanged { f ->
                            if (f.hasFocus) scope.launch { attempt { lowerState.followFocus(index) } }
                        }
                    }
                    // a section that arrives after the page shows (the episodes after their placeholders, the cast)
                    // fades in, and the ones below it slide down to make room (nothing jumps)
                    val settle: androidx.compose.foundation.lazy.LazyItemScope.() -> Modifier = {
                        Modifier.animateItem(
                            fadeInSpec = tween(Motion.IN_MS), fadeOutSpec = tween(Motion.OUT_MS),
                            placementSpec = androidx.compose.animation.core.spring(stiffness = androidx.compose.animation.core.Spring.StiffnessMediumLow),
                        )
                    }
                    LazyColumn(
                        state = lowerState,
                        modifier = Modifier.fillMaxSize().clipToBounds().onFocusChanged { if (it.hasFocus) lower = true }.steadyHold(),
                        contentPadding = PaddingValues(bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(0.dp),
                    ) {
                        var section = if (d.complete) 0 else 1
                        if (!d.complete) item(key = "skeleton") {
                            Row(settle().padding(start = Ui.Edge, top = 12.dp), horizontalArrangement = Arrangement.spacedBy(Ui.Gap)) {
                                repeat(5) { Skeleton(Modifier.width(Ui.Wide).aspectRatio(16f / 9f)) }
                            }
                        }
                        if (d.episodes.isNotEmpty()) { val idx = section++; item(key = "episodes") {
                            CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides defaultSpec) {
                            Column(settle().then(sectionModifier(idx))) {
                                // which season the highlighted episode is in (the season tabs are under the episodes)
                                SectionLabel(if (seasons.size > 1) com.cinematv.app.ui.Labels.season(season) else t("Episodes"))
                                // Every season in one row: ▶ past a season's last episode simply continues with the
                                // next season (nothing is swapped under the highlight, so nothing jumps); the season
                                // shown follows the highlighted episode.
                                val eps = remember(d.episodes) { d.episodes.distinctBy { it.id } }
                                // Pictures: the episode's still (TVmaze, else TMDB), else its own Cinemana picture, else a numbered
                                // tile (Cinemana often gives every episode the show's picture).
                                val shared = remember(d.episodes, v) { com.cinematv.app.data.repo.sharedPictures(v, d.episodes) }
                                val startIndex = eps.indexOfFirst { it.id == target.id }.coerceAtLeast(0)
                                val rowState = rememberLazyListState(initialFirstVisibleItemIndex = startIndex)
                                val epMem = rememberFocusMemory("$screen|eps")
                                // once we know which episode is next, bring it into view
                                LaunchedEffect(ready, target.id) {
                                    if (ready && !FocusRestore.pendingFor(screen)) {
                                        val i = eps.indexOfFirst { it.id == target.id }
                                        if (i >= 0) attempt { rowState.scrollToItem(i) }
                                    }
                                }
                                // Entering the row lands on the card you left, else on the episode "Play" points at.
                                // The episodes slide into a fixed highlight like Home's rows; the row doesn't go
                                // round, and at its end the highlight moves on over the last episodes.
                                TvRow(eps, key = { it.id }, frame = CardFrames.Wide, memory = epMem, state = rowState, entry = { target.id }) { ep, i, _ ->
                                    val p = progress[ep.id]?.takeIf { !it.upNext }
                                    // same rule everywhere: in progress → not watched; finished → watched; else history
                                    val watched = d.isWatched(ep, progress)
                                    val epTitle = com.cinematv.app.data.repo.episodeName(
                                        ep.title(ar).takeIf { t -> t != v.title(ar) }, d.extras.names[ep.id], ar,
                                    ).orEmpty()
                                    val inProgress = p?.isInProgress == true
                                    val picture = com.cinematv.app.data.repo.episodePicture(ep, d.extras.images[ep.id], shared)
                                    // with several seasons in one row, the season is part of the number ("S3 · E1")
                                    val epLine = com.cinematv.app.ui.Labels.episode(ep.seasonNo, ep.episodeNo, withSeason = seasons.size > 1) +
                                        (epTitle.takeIf { it.isNotBlank() }?.let { com.cinematv.app.ui.Labels.SEP + it } ?: "")
                                    WideCard(
                                        art = if (picture != null) null else ({ EpisodeTile(ep.episodeNo, dimmed = watched, big = true) }),
                                        tile = { EpisodeTile(ep.episodeNo, dimmed = watched, big = true) },
                                        // one line under the picture: the episode's number and name (as Continue watching)
                                        title = epLine, subtitle = epLine, lines = 1, scrollSubtitle = true,
                                        // at the bottom, as on Continue watching: a started one has its short bar and the
                                        // time left beside it; the others their length (seen before choosing one)
                                        time = if (inProgress) com.cinematv.app.ui.Labels.minutesLeft(p)
                                            else d.lengthOf(ep, progress).takeIf { it > 0 }?.let { com.cinematv.app.ui.Labels.length(it) },
                                        image = picture,
                                        modifier = Modifier.onFocusChanged {
                                            if (it.hasFocus && vm.selectedSeason.value != ep.seasonNo) vm.selectedSeason.value = ep.seasonNo
                                        },
                                        progress = if (inProgress) p.fraction else 0f,
                                        focusKey = "$screen|ep/${ep.id}",
                                        // the same signs as Continue watching: the one "Play" starts next is UP NEXT, a
                                        // finished one WATCHED (with the player's "watched" check)
                                        badge = when {
                                            watched -> t("WATCHED")
                                            ready && ep.id == target.id && !inProgress -> t("UP NEXT")
                                            else -> null
                                        },
                                        badgeIcon = if (watched) Icons.Default.CheckCircle else null,
                                        // ☰ / hold OK: mark as watched or not watched
                                        onMenu = { QuickOptions.forEpisode(ep, eps.getOrNull(i + 1), v, watched, inProgress, ar, eps) { e -> d.isWatched(e, progress) } },
                                        // started episodes ask "Resume or start over?"
                                        onClick = { play(ep.id, Start.ASK) },
                                    )
                                }
                                // Season buttons, one step down from the episodes. Like every row: the highlight stays at
                                // the start and the buttons slide into it (the ones it passed are hidden). The row
                                // always starts at the season shown: on opening, coming back from the player, and
                                // while you move along the episodes; leaving the buttons, it goes back to it.
                                if (seasons.size > 1) {
                                    val seasonMem = rememberFocusMemory("$screen|seasons")
                                    val chipState = rememberLazyListState(seasons.indexOf(season).coerceAtLeast(0))
                                    var chipsFocused by remember { mutableStateOf(false) }
                                    val openedAt = remember { android.os.SystemClock.uptimeMillis() }
                                    LaunchedEffect(season, chipsFocused) {
                                        if (chipsFocused) return@LaunchedEffect
                                        seasonMem.last = season          // entering the buttons lands on the season shown
                                        val i = seasons.indexOf(season)
                                        if (i < 0) return@LaunchedEffect
                                        // just opened (or back from the player): it's simply there; later it glides
                                        val fresh = android.os.SystemClock.uptimeMillis() - openedAt < 1_500
                                        attempt { if (fresh) chipState.scrollToItem(i) else chipState.animateScrollToItem(i) }
                                    }
                                    val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
                                    val chipStart = with(LocalDensity.current) { Ui.Edge.toPx() }
                                    val pin = remember(chipStart, rtl) { ItemPinToStart(chipStart, rtl) }
                                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                                    // room after the last button, so every button (the last one too) can come to the
                                    // start: the row never stops short with a button cut in half at its start
                                    val endRoom = (maxWidth - Ui.Edge - CHIP_MIN).coerceAtLeast(Ui.Edge)
                                    // (one white pill slides from season to season, drawn again as the buttons move under it)
                                    val chipGlide = rememberGlideHighlight(18.dp)
                                    SideEffect { chipGlide.follow = { chipState.firstVisibleItemIndex; chipState.firstVisibleItemScrollOffset } }
                                    CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides pin, LocalGlide provides chipGlide) {
                                    LazyRow(
                                        state = chipState,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            // the buttons that slid past the start are hidden, as a row's cards are
                                            .drawWithContent {
                                                val hideAt = chipStart - 4.dp.toPx()
                                                val far = 100_000f
                                                if (rtl) clipRect(-far, -far, size.width - hideAt, size.height + far) { this@drawWithContent.drawContent() }
                                                else clipRect(hideAt, -far, size.width + far, size.height + far) { this@drawWithContent.drawContent() }
                                            }
                                            .glideGroup(chipGlide)
                                            .onFocusChanged { chipsFocused = it.hasFocus }
                                            .steadyHold(HORIZONTAL_ARROWS)
                                            .enterRemembered(seasonMem) { season },
                                        contentPadding = PaddingValues(start = Ui.Edge, end = endRoom, top = 2.dp, bottom = 2.dp),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        items(seasons, key = { it }) { s ->
                                            Chip(
                                                com.cinematv.app.ui.Labels.season(s), s == season,
                                                Modifier.memorized(seasonMem, s),
                                            ) {
                                                // the row moves to that season's first episode (▲ lands on it)
                                                vm.selectedSeason.value = s
                                                val i = eps.indexOfFirst { it.seasonNo == s }
                                                if (i >= 0) {
                                                    epMem.last = eps[i].id
                                                    scope.launch { attempt { rowState.animateScrollToItem(i) } }
                                                }
                                            }
                                        }
                                    }
                                    }
                                    }
                                }
                            }
                            }
                        } }
                        if (cast.isNotEmpty()) { val idx = section++; item(key = "cast") {
                            CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides defaultSpec) {
                            Column(settle().then(sectionModifier(idx))) {
                                SectionLabel(t("Cast & crew"))
                                val castMem = rememberFocusMemory("$screen|cast")
                                TvRow(cast, key = { castKey(it) }, frame = CardFrames.Person, memory = castMem) { person, _, slot ->
                                    val photo = castPhotos[com.cinematv.app.data.repo.personKey(person.name)]
                                    PersonCard(person, focusKey = "$screen|cast/$slot", photo = photo) {
                                        // the person's page tries the photos this card had too (TMDB's, when Cinemana has none)
                                        openPerson(person.id!!, person.name, listOfNotNull(person.image, photo))
                                    }
                                }
                            }
                            }
                        } }
                        if (similar.isNotEmpty()) { val idx = section++; item(key = "similar") {
                            CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides defaultSpec) {
                            Box(settle().then(sectionModifier(idx))) {
                                // no first or last title here: it goes round both ways (◀ on the title it starts
                                // with goes on to the last one), and Back is the page's own
                                MediaRow(
                                    t("More like this"), similar, ar,
                                    onFocus = {}, onClick = { openDetails(it.id) }, focusKeyPrefix = "$screen|similar",
                                    bothWays = true, complete = true,
                                )
                            }
                            }
                        } }
                    }
                    }
                    }
                }
                }  // (the fade from the placeholders)
            }
        }
    }
    }
}

/**
 * How much of a series was watched: a short bar (red for what was watched, as on the cards) and
 * "25 of 176 episodes watched", or "All 176 episodes watched".
 */
@Composable
private fun WatchedLine(watched: Int, total: Int) {
    val all = watched >= total
    Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(96.dp).height(5.dp).clip(Ui.Pill).background(Color.White.copy(alpha = 0.28f))) {
            Box(Modifier.fillMaxHeight().fillMaxWidth((watched.toFloat() / total).coerceIn(0.08f, 1f)).clip(Ui.Pill).background(C.Accent))
        }
        Spacer(Modifier.width(10.dp))
        Text(
            if (all) t("All %d episodes watched").replace("%d", "\u2066$total\u2069")
            else "\u2066$watched\u2069 " + t("of") + " \u2066$total\u2069 " + t("episodes watched"),
            style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * "S2 · E6 aired on TV Thursday  ·  not on Cinemana yet", or "Next episode S2 · E7 airs on TV Thursday":
 * the TV's own date, said as such (Cinemana often adds an episode later than it airs).
 */
@Composable
private fun AiringLine(a: com.cinematv.app.data.repo.Airing) {
    val L = com.cinematv.app.ui.Labels
    val ep = L.episode(a.season, a.episode)
    val text = if (a.aired) {
        val more = if (a.count > 1) " " + t("and") + " \u2066${a.count - 1}\u2069 " + t("more") else ""
        ep + more + " " + t("aired on TV") + " " + L.airDate(a.at) + L.SEP + t("not on Cinemana yet")
    } else {
        t("Next episode") + " " + ep + " " + t("airs on TV") + " " + L.airDate(a.at)
    }
    Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Default.Event, null, tint = C.TextDim, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium.copy(color = C.TextDim), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** A name reduced to plain words for comparing ("Sousou no Frieren!" → "sousou no frieren"). */
private fun plainWords(t: String) = t.lowercase().replace(APOSTROPHES, "").replace(NON_WORD, " ").trim()

/** Cinemana's own name says more than the name shown: neither holds the other ("House M.D." and "House" don't). */
private fun ownNameAdds(own: String, shown: String): Boolean {
    val a = plainWords(own)
    val b = plainWords(shown)
    if (a.isEmpty() || b.isEmpty() || a == b) return false
    return !(" $a ".contains(" $b ") || " $b ".contains(" $a "))
}

/** The title's logo (or name) at its full size, and at its compact size (scaled: see the header). */
private val LOGO_FULL = 76.dp
private val LOGO_SMALL = 44.dp

/**
 * A title's story in two lines. When it's cut, it can be highlighted (a soft pill around it, the words
 * staying where they are) and its end says "OK: more" after the "…"; OK calls [onMore].
 */
@Composable
private fun StoryLines(story: String, onMore: () -> Unit) {
    val style = MaterialTheme.typography.bodyLarge.copy(fontSize = 16.sp, lineHeight = 22.sp).linesFor(story)
    var cut by remember(story) { mutableStateOf(false) }
    var focused by remember { mutableStateOf(false) }
    val self = remember { FocusRequester() }
    val source = remember { MutableInteractionSource() }
    val measurer = rememberTextMeasurer()
    val hint = t("OK: more")
    val pill = Color.White.copy(alpha = 0.14f)
    BoxWithConstraints(
        Modifier.fillMaxWidth()
            .then(
                if (!cut) Modifier
                else Modifier.focusRequester(self).onFocusChanged { focused = it.isFocused }
                    .clickable(interactionSource = source, indication = null) { PanelFocus.set(self) { focused }; onMore() }
            )
            .drawBehind {
                if (focused) {
                    val pad = 8.dp.toPx()
                    drawRoundRect(
                        pill, topLeft = Offset(-pad, -pad / 2), size = Size(size.width + pad * 2, size.height + pad),
                        cornerRadius = CornerRadius(pad * 1.5f, pad * 1.5f),
                    )
                }
            },
    ) {
        val w = constraints.maxWidth
        val text = if (focused && cut) remember(story, hint, w) { storyWithHint(measurer, story, hint, style, w) } else AnnotatedString(story)
        Text(
            text, style = style, maxLines = 2, overflow = TextOverflow.Ellipsis,
            onTextLayout = { if (!focused) cut = it.hasVisualOverflow },
        )
    }
}

/** As much of [story] as fits two lines with "… OK: more" after it. */
private fun storyWithHint(m: TextMeasurer, story: String, hint: String, style: TextStyle, width: Int): AnnotatedString {
    val words = story.split(' ')
    fun build(n: Int) = buildAnnotatedString {
        append(words.take(n).joinToString(" ").trimEnd(',', '.', ';', ':', '،'))
        append("…  ")
        withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(hint) }
    }
    fun fits(n: Int) = !m.measure(build(n), style, maxLines = 2, constraints = Constraints(maxWidth = width)).hasVisualOverflow
    var lo = 0
    var hi = words.size
    while (lo < hi) {
        val mid = (lo + hi + 1) / 2
        if (fits(mid)) lo = mid else hi = mid - 1
    }
    return build(lo)
}

/** The narrowest season button ("Season 1"): the row keeps this much room after its last one. */
private val CHIP_MIN = 96.dp

/** A cast & crew card's key (one person can be listed twice: as actor and as director). */
private fun castKey(p: com.cinematv.app.data.model.Person) = (p.id ?: "") + "|" + p.name + "|" + p.role

private object NoNudge : androidx.compose.foundation.gestures.BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = 0f
}

/**
 * The buttons' row slides only when the highlighted button would come closer than [margin] (the page's
 * edge) to either side of the screen, and then just enough (the same in Arabic: sides, not directions).
 */
private class KeepClear(private val margin: Float) : com.cinematv.app.ui.components.GlidingSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        val before = offset - margin                          // < 0: too close to the left side
        val after = offset + size + margin - containerSize    // > 0: too close to the right side
        return when {
            before < 0f -> before
            after > 0f -> minOf(after, before)
            else -> 0f
        }
    }
}

/** Placeholder while a show page loads for the first time. */
@Composable
private fun DetailsSkeleton() = SkeletonGroup {
    // (no background of its own: the page's is under it, and a picture carried here glides between the two)
    Column(Modifier.fillMaxSize().padding(start = Ui.PageStart, top = Ui.EdgeTop)) {
        Skeleton(Modifier.width(360.dp).height(64.dp), 8.dp)
        Spacer(Modifier.height(16.dp))
        Skeleton(Modifier.width(300.dp).height(18.dp), 6.dp)
        Spacer(Modifier.height(18.dp))
        Skeleton(Modifier.width(520.dp).height(16.dp), 6.dp)
        Spacer(Modifier.height(8.dp))
        Skeleton(Modifier.width(480.dp).height(16.dp), 6.dp)
        Spacer(Modifier.height(26.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            repeat(3) { Skeleton(Modifier.width(150.dp).height(44.dp), 22.dp) }
        }
        Spacer(Modifier.height(40.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(Ui.Gap)) {
            repeat(5) { Skeleton(Modifier.width(Ui.Wide).aspectRatio(16f / 9f)) }
        }
    }
}

@Composable
private fun SectionLabel(text: String) = RowTitle(text)

/**
 * Picks the episode "Play" should start (Netflix-style next-up logic):
 * a specifically opened episode → the one Continue watching shows (the latest under way or "up next"
 * on this TV) → the one after the furthest watched (TV or server history) → episode 1.
 */
fun nextUp(
    show: Video,
    episodes: List<Video>,
    progress: Map<String, ProgressEntry>,
    isWatched: (Video) -> Boolean = { false },
    focusEpisodeId: String? = null,
): Video {
    if (episodes.isEmpty()) return show
    focusEpisodeId?.let { f -> episodes.firstOrNull { it.id == f }?.let { return it } }
    val local = episodes.mapNotNull { e -> progress[e.id]?.let { e to it } }
    // the episode Continue watching shows for this show: the latest one under way or "up next" here
    local.filter { (e, p) -> p.standsForShow { isWatched(e) } }.maxByOrNull { it.second.updatedAt }?.let { return it.first }
    val lastWatchedIndex = episodes.indexOfLast { e -> isWatched(e) }
    if (lastWatchedIndex >= 0) return episodes.getOrNull(lastWatchedIndex + 1) ?: episodes[lastWatchedIndex]
    return episodes.first()
}

/** A poster standing alone on a title's page: its height at most, from the safe area's top to above the episodes. */
private val DETAILS_POSTER_ROOM = 214.dp

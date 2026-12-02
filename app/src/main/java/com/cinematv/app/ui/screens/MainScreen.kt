@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.cinematv.app.ui.screens

import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.cinematv.app.data.model.UserListKind
import com.cinematv.app.data.model.Video
import com.cinematv.app.data.repo.ProgressEntry
import com.cinematv.app.ui.components.*
import com.cinematv.app.ui.theme.C
import com.cinematv.app.player.Start
import com.cinematv.app.ui.t
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val railItems = listOf(
    RailItem("search", "Search", Icons.Default.Search),
    RailItem("home", "Home", Icons.Default.Home),
    RailItem("movies", "Movies", Icons.Default.Movie),
    RailItem("series", "Series", Icons.Default.Tv),
    RailItem("mylist", "My List", Icons.Default.Bookmark),
    RailItem("favorites", "Favourites", Icons.Default.Favorite),
    RailItem("history", "History", Icons.Default.History),
    RailItem("settings", "Settings", Icons.Default.ManageAccounts),
)

@Composable
fun MainScreen(
    openDetails: (String) -> Unit,
    play: (String, Long) -> Unit,
    playViaDetails: (String, String) -> Unit,
    openGroup: (String, String) -> Unit,
    signIn: () -> Unit,
    signedOut: () -> Unit,
) {
    var section by rememberSaveable { mutableStateOf("home") }
    var askExit by remember { mutableStateOf(false) }
    // Back: other sections → Home; Home → "Exit Cinemana?"
    androidx.activity.compose.BackHandler {
        when {
            askExit -> askExit = false
            section != "home" -> section = "home"
            else -> askExit = true
        }
    }
    val appState: AppStateViewModel = viewModel()
    val session by appState.session.collectAsStateWithLifecycle()

    Box(Modifier.fillMaxSize().background(C.Bg)) {
        // Content keeps its last-focused item, so leaving the menu returns exactly where you were.
        Box(Modifier.fillMaxSize().padding(start = RAIL_COLLAPSED)) {
            Crossfade(section, animationSpec = tween(220), label = "section") { s ->
                when (s) {
                    "home" -> HomeSection(appState, openDetails, play, playViaDetails, openGroup)
                    "search" -> SearchSection(appState, openDetails)
                    "movies" -> BrowseSection("1", t("Movies"), appState, openDetails)
                    "series" -> BrowseSection("2", t("Series"), appState, openDetails)
                    "mylist" -> UserListSection(UserListKind.WATCH_LATER, t("My List"), appState, openDetails, signIn)
                    "favorites" -> UserListSection(UserListKind.FAVORITES, t("Favourites"), appState, openDetails, signIn)
                    "history" -> HistorySection(appState, openDetails)
                    "settings" -> SettingsSection(appState, signIn, signedOut)
                }
            }
        }
        SideRail(railItems, section, onSelect = { section = it }) { expanded ->
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 10.dp)) {
                Box(
                    Modifier.size(34.dp).background(C.Accent, RoundedCornerShape(9.dp)),
                    contentAlignment = Alignment.Center,
                ) { Text("C", color = Color.White, fontWeight = FontWeight.Black, fontSize = 20.sp) }
                if (expanded) {
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text("CINEMANA", color = C.Text, fontWeight = FontWeight.Black, fontSize = 16.sp, maxLines = 1)
                        Text(session?.displayName ?: t("Guest"), style = MaterialTheme.typography.labelMedium, maxLines = 1)
                    }
                }
            }
        }
        if (askExit) ExitDialog(onStay = { askExit = false })
    }
}

@Composable
private fun ExitDialog(onStay: () -> Unit) {
    val activity = androidx.compose.ui.platform.LocalContext.current as? android.app.Activity
    val stay = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(50); runCatching { stay.requestFocus() } }
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.72f)),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.width(420.dp).background(C.Surface, RoundedCornerShape(18.dp)).padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(t("Exit Cinemana?"), style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(22.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                TvButton(
                    t("Stay"), modifier = Modifier.focusRequester(stay).focusProperties {
                        left = FocusRequester.Cancel; up = FocusRequester.Cancel; down = FocusRequester.Cancel
                    }, primary = true, onClick = onStay,
                )
                TvButton(
                    t("Exit"), modifier = Modifier.focusProperties {
                        right = FocusRequester.Cancel; up = FocusRequester.Cancel; down = FocusRequester.Cancel
                    },
                ) { activity?.finish() }
            }
        }
    }
}

// ------------------------------------------------------------------ HOME

@Composable
fun HomeSection(
    appState: AppStateViewModel,
    openDetails: (String) -> Unit,
    play: (String, Long) -> Unit,
    playViaDetails: (String, String) -> Unit,
    openGroup: (String, String) -> Unit,
) {
    val vm: HomeViewModel = viewModel()
    val rows by vm.rows.collectAsStateWithLifecycle()
    val history by vm.history.collectAsStateWithLifecycle()
    val because by vm.because.collectAsStateWithLifecycle()
    val progress by appState.progress.collectAsStateWithLifecycle()
    val settings by appState.settings.collectAsStateWithLifecycle()
    val ar = settings.preferArabicTitles
    LaunchedEffect(settings.parentalLevel, settings.contentLang) { vm.onSettings(settings.parentalLevel + "|" + settings.contentLang) }

    when (val r = rows) {
        is Load.Loading -> SkeletonRows(3, Modifier.padding(top = 220.dp), wideFirst = true)
        is Load.Err -> ErrorState(r.message) { vm.load(reset = true) }
        is Load.Ok -> {
            LaunchedEffect(Unit) { vm.refreshHistory() }
            val featured = remember(r.data) { r.data.firstOrNull { it.wide }?.items.orEmpty().distinctBy { it.id } }
            var featuredIndex by rememberSaveable { mutableIntStateOf(0) }
            var hero by remember { mutableStateOf(featured.getOrNull(0) ?: r.data.firstOrNull()?.items?.firstOrNull()) }
            var collapsed by rememberSaveable { mutableStateOf(false) }
            var focusedRow by remember { mutableIntStateOf(-1) }
            val playFocus = remember { FocusRequester() }
            val listState = rememberLazyListState()
            val scope = rememberCoroutineScope()

            val seriesWatch by appState.seriesWatch.collectAsStateWithLifecycle()
            // New season / new episode of a finished show comes first, then one card per show, newest first.
            val alerts = remember(seriesWatch) {
                seriesWatch.values.filter { it.newEpisodeId != null }.map { w ->
                    ProgressEntry(
                        videoId = w.newEpisodeId!!, updatedAt = Long.MAX_VALUE, title = w.title, image = w.image,
                        seriesId = w.seriesId, season = w.newSeasonNo, episode = w.newEpisodeNo, upNext = true,
                    ) to (if (w.newSeason) t("NEW SEASON") else t("NEW EPISODE"))
                }
            }
            val continueWatching = remember(progress, alerts) {
                (alerts.map { it.first } + progress.values.filter { it.isInProgress || it.upNext }.sortedByDescending { it.updatedAt })
                    .distinctBy { it.seriesId ?: it.videoId }.take(20)
            }
            val badges = remember(alerts) { alerts.associate { it.first.videoId to it.second } }
            val screenH = LocalConfiguration.current.screenHeightDp.dp
            val heroH = (screenH * 0.52f).coerceIn(240.dp, 420.dp)
            val compactH = 112.dp
            val panelH by animateDpAsState(if (collapsed) compactH else heroH, tween(320), label = "heroH")
            val backdropAlpha by animateFloatAsState(if (collapsed) 0.3f else 1f, tween(320), label = "backdrop")

            fun showFeatured(i: Int) {
                if (featured.isEmpty()) return
                featuredIndex = ((i % featured.size) + featured.size) % featured.size
                hero = featured[featuredIndex]
            }

            // initial focus
            // (unless Back is returning to a card: then that card gets the highlight)
            LaunchedEffect(Unit) { if (!FocusRestore.pendingFor("home")) { delay(80); runCatching { playFocus.requestFocus() } } }

            // carousel: auto-advance every 8s while the big hero is showing; any manual move restarts the timer
            LaunchedEffect(collapsed, featuredIndex, featured) {
                if (collapsed || featured.size < 2) return@LaunchedEffect
                delay(8_000)
                showFeatured(featuredIndex + 1)
            }

            fun expandHero() {
                collapsed = false
                focusedRow = -1
                showFeatured(featuredIndex)
                scope.launch {
                    runCatching { listState.scrollToItem(0) }
                    delay(60)
                    runCatching { playFocus.requestFocus() }
                }
            }

            // (key, row) in the default order; the user's order and hidden rows (Settings → Home rows) apply on top.
            val allRows = buildList<Pair<String, @Composable () -> Unit>> {
                if (continueWatching.isNotEmpty()) add(homeRow(HOME_CONTINUE) {
                    ContinueRow(continueWatching, badges, onFocus = { e -> hero = videoFromProgress(e) }) {
                        playViaDetails(showWithHint(it.seriesId ?: it.videoId, it.videoId.takeIf { _ -> it.seriesId != null }), it.videoId)
                    }
                })
                if (history.isNotEmpty()) add(homeRow(HOME_RECENT) {
                    MediaRow(
                        t("Recently watched"), history.map { it.video }, ar, { progress[it]?.fraction },
                        onFocus = { hero = it },
                        // a show opens its page already knowing the last episode watched
                        onClick = { openDetails(showWithHint(it.showId, it.id)) }, showEpisode = true,
                        focusKeyPrefix = "home|recent",
                    )
                })
                because.forEachIndexed { i, (show, recs) ->
                    add(homeRow(if (i == 0) HOME_BYW1 else HOME_BYW2) {
                        MediaRow(
                            t("Because you watched") + " " + show.title(ar), recs, ar, { progress[it]?.fraction },
                            onFocus = { hero = it }, onClick = { openDetails(it.id) }, focusKeyPrefix = "home|byw$i",
                        )
                    })
                }
                r.data.forEach { row ->
                    add(homeRow(row.title) {
                        val seeAll: (@Composable () -> Unit)? =
                            if (row.pageable && row.id.isNotBlank()) ({ SeeAllCard("home|seeall:${row.title}") { openGroup(row.id, row.title) } }) else null
                        MediaRow(
                            if (row.wide) t("Featured") else row.title, row.items, ar, { progress[it]?.fraction },
                            onFocus = { hero = it }, onClick = { openDetails(it.id) },
                            trailing = seeAll, wide = row.wide, focusKeyPrefix = "home|row:${row.title}",
                        )
                    })
                }
            }
            val rowEntries = run {
                val visible = allRows.filter { it.first !in settings.homeHidden }
                val ordered = settings.homeOrder.mapNotNull { k -> visible.firstOrNull { it.first == k } }
                (ordered + visible.filter { it.first !in settings.homeOrder }).map { it.second }
            }

            Box(Modifier.fillMaxSize()) {
                HeroBackdrop(hero, Modifier.graphicsLayer { alpha = backdropAlpha })
                Column(Modifier.fillMaxSize()) {
                    Box(Modifier.fillMaxWidth().height(panelH).clipToBounds()) {
                        AnimatedContent(
                            targetState = collapsed,
                            transitionSpec = { fadeIn(tween(260)) togetherWith fadeOut(tween(180)) },
                            label = "hero",
                        ) { isCollapsed ->
                            if (isCollapsed) CompactHeader(hero, ar, Modifier.height(compactH))
                            else HeroPanel(
                                video = hero, ar = ar, progress = progress[hero?.id],
                                modifier = Modifier.height(heroH).onFocusChanged { if (it.hasFocus) { collapsed = false; focusedRow = -1 } },
                                playFocus = playFocus,
                                onPlay = { v -> if (v.isSeries) openDetails(v.id) else play(v.id, Start.ASK) },
                                onInfo = { v -> openDetails(v.id) },
                                carousel = if (featured.size > 1) featured.size to featuredIndex else null,
                                onPrev = { showFeatured(featuredIndex - 1) },
                                onNext = { showFeatured(featuredIndex + 1) },
                            )
                        }
                    }
                    // The rows' vertical position is managed explicitly (focused row snaps to the top),
                    // so disable the list's own "nudge into view" that made the screen bob up and down.
                    val defaultSpec = androidx.compose.foundation.gestures.LocalBringIntoViewSpec.current
                    CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides NoVerticalNudge) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .weight(1f)
                            .onPreviewKeyEvent { e ->
                                // Up from the first row always brings the full hero back
                                if (e.type == KeyEventType.KeyDown &&
                                    e.nativeKeyEvent.keyCode == AndroidKeyEvent.KEYCODE_DPAD_UP && focusedRow == 0
                                ) { expandHero(); true } else false
                            },
                        contentPadding = PaddingValues(top = 6.dp, bottom = 300.dp),
                    ) {
                        itemsIndexed(rowEntries) { i, content ->
                            Box(Modifier.onFocusChanged {
                                if (it.hasFocus) {
                                    focusedRow = i
                                    collapsed = true
                                    scope.launch { runCatching { listState.animateScrollToItem(i) } }
                                }
                            }) {
                                // rows still follow focus horizontally
                                CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides defaultSpec) { content() }
                            }
                        }
                    }
                    }
                }
            }
        }
    }
}

private object NoVerticalNudge : androidx.compose.foundation.gestures.BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = 0f
}

/** Pairs a home row's key with its content (explicit type keeps the lambda @Composable). */
private fun homeRow(key: String, content: @Composable () -> Unit): Pair<String, @Composable () -> Unit> = key to content

const val HOME_CONTINUE = "Continue watching"
const val HOME_RECENT = "Recently watched"
const val HOME_BYW1 = "Because you watched (1)"
const val HOME_BYW2 = "Because you watched (2)"

private fun videoFromProgress(e: ProgressEntry) = Video(nb = e.videoId, enTitle = e.title, imgObjUrl = e.image)

/** Slim header shown above the rows while browsing them. Fixed height: nothing below it moves. */
@Composable
fun CompactHeader(video: Video?, ar: Boolean, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(start = 48.dp, end = 48.dp, top = 18.dp), verticalArrangement = Arrangement.Top) {
        if (video == null) return@Column
        Text(video.title(ar), style = MaterialTheme.typography.headlineSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(4.dp))
        MetaLine(video)
        Spacer(Modifier.height(4.dp))
        Text(
            video.description(ar), style = MaterialTheme.typography.bodyMedium,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth(0.6f)
        )
    }
}

@Composable
fun HeroBackdrop(video: Video?, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize()) {
        Crossfade(video?.poster, animationSpec = tween(450), label = "hero",
            modifier = Modifier.align(Alignment.TopEnd).fillMaxWidth(0.62f).fillMaxHeight(0.72f)) { url ->
            AsyncImage(model = url, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
        Box(
            Modifier.align(Alignment.TopEnd).fillMaxWidth(0.62f).fillMaxHeight(0.72f).background(
                Brush.horizontalGradient(listOf(C.Bg, C.Bg.copy(alpha = 0.6f), Color.Transparent))
            )
        )
        Box(Modifier.fillMaxWidth().fillMaxHeight(0.72f).background(Brush.verticalGradient(0.45f to Color.Transparent, 1f to C.Bg)))
    }
}

/** The big featured area. Content is bottom-anchored so the buttons never move between titles. */
@Composable
fun HeroPanel(
    video: Video?,
    ar: Boolean,
    progress: ProgressEntry?,
    modifier: Modifier,
    playFocus: FocusRequester,
    onPlay: (Video) -> Unit,
    onInfo: (Video) -> Unit,
    carousel: Pair<Int, Int>?,
    onPrev: () -> Unit,
    onNext: () -> Unit,
) {
    Column(
        modifier.fillMaxWidth().padding(start = 48.dp, end = 48.dp, bottom = 14.dp),
        verticalArrangement = Arrangement.Bottom,
    ) {
        if (video == null) return@Column
        Crossfade(video, animationSpec = tween(300), label = "heroText") { v ->
            Column {
                Text(
                    v.title(ar), style = MaterialTheme.typography.displaySmall,
                    maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth(0.55f)
                )
                Spacer(Modifier.height(8.dp))
                MetaLine(v)
                Spacer(Modifier.height(8.dp))
                Text(
                    v.description(ar), style = MaterialTheme.typography.bodyLarge,
                    minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth(0.5f)
                )
            }
        }
        Spacer(Modifier.height(16.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            TvButton(
                if (progress?.isInProgress == true) t("Resume") else t("Play"), Icons.Default.PlayArrow,
                Modifier.focusRequester(playFocus), primary = true,
            ) { onPlay(video) }
            TvButton(t("More info"), Icons.Outlined.Info) { onInfo(video) }
            if (carousel != null) {
                Spacer(Modifier.width(10.dp))
                RoundIconButton(Icons.AutoMirrored.Filled.KeyboardArrowLeft, t("Previous"), onClick = onPrev)
                RoundIconButton(Icons.AutoMirrored.Filled.KeyboardArrowRight, t("Next"), onClick = onNext)
                Text(
                    "${carousel.second + 1} / ${carousel.first}",
                    color = C.TextDim, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@Composable
fun MetaLine(video: Video) {
    val parts = buildList {
        video.year?.takeIf { it.isNotBlank() && it != "0" }?.let { add(it) }
        if (video.isSeries) add(t("Series")) else add(t("Movie"))
        video.durationSeconds.takeIf { it > 0 }?.let { s -> add(if (s >= 3600) "${s / 3600}h ${(s % 3600) / 60}m" else "${s / 60}m") }
        video.rating?.takeIf { r -> r.any { it.isLetter() } }?.let { add(it) }
        addAll(video.genres.take(3))
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        video.stars?.toDoubleOrNull()?.takeIf { it > 0 }?.let {
            Text("★ ${"%.1f".format(it)}", color = C.Gold, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            Spacer(Modifier.width(14.dp))
        }
        Text(parts.joinToString("  •  "), style = MaterialTheme.typography.bodyMedium.copy(color = C.Text), maxLines = 1)
    }
}

@Composable
fun ContinueRow(
    items: List<ProgressEntry>,
    badges: Map<String, String> = emptyMap(),
    onFocus: (ProgressEntry) -> Unit = {},
    onClick: (ProgressEntry) -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(bottom = 18.dp)) {
        Text(t("Continue watching"), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(start = 48.dp, bottom = 10.dp))
        LazyRow(
            contentPadding = PaddingValues(horizontal = 48.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            items(items, key = { it.videoId }) { e ->
                val badge = badges[e.videoId]
                val sub = when {
                    badge != null -> "S${e.season} · E${e.episode}"
                    e.upNext -> t("Next episode") + " · S${e.season} · E${e.episode}"
                    e.seriesId != null && e.season > 0 -> "S${e.season} · E${e.episode}  ·  ${remaining(e)}"
                    else -> remaining(e)
                }
                WideCard(
                    e.title, sub, e.image, if (e.upNext) 0f else e.fraction,
                    badge = badge ?: if (e.upNext) t("NEXT") else null,
                    focusKey = "home|continue/${e.videoId}",
                    onFocus = { Prefetch.onFocus(e.seriesId ?: e.videoId, e.seriesId != null); onFocus(e) }, onClick = { onClick(e) },
                )
            }
        }
    }
}

private fun remaining(e: ProgressEntry): String {
    val mins = ((e.durationMs - e.positionMs) / 60_000).coerceAtLeast(1)
    return "$mins" + t("m left")
}

@Composable
fun SeeAllCard(focusKey: String? = null, onClick: () -> Unit) {
    Box(
        Modifier.width(150.dp).aspectRatio(2f / 3f).restoreFocus(focusKey)
            .tvFocusable(onClick = { focusKey?.let { FocusRestore.save(it) }; onClick() }).background(C.SurfaceHi),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.AutoMirrored.Filled.ArrowForward, null, tint = Color.White, modifier = Modifier.size(36.dp))
            Spacer(Modifier.height(8.dp))
            Text(t("See all"), style = MaterialTheme.typography.titleMedium)
        }
    }
}

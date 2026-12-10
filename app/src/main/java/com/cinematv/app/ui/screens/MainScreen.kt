@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.cinematv.app.ui.screens

import com.cinematv.app.CinemaApp
import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import kotlinx.coroutines.flow.collectLatest
import androidx.compose.ui.layout.layout
import androidx.compose.ui.focus.focusRequester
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
import com.cinematv.app.ui.theme.Motion
import com.cinematv.app.ui.theme.Ui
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
    // goes up each time Home is chosen again in the side menu while on Home (Home then starts over);
    // kept like the page's own place, so coming back from a title never counts as starting over
    var homeRestart by rememberSaveable { mutableIntStateOf(0) }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val rail = remember { RailController() }
    // Back (pages handle their own first: close a panel, back to the top, back to the keyboard…):
    // an open side menu closes; another section goes to Home; Home asks "Exit Cinemana?"; Back again
    // closes the app. Back never opens the side menu.
    androidx.activity.compose.BackHandler {
        when {
            askExit -> exitApp(ctx)
            rail.isOpen -> rail.close()
            section != "home" -> section = "home"
            else -> askExit = true
        }
    }
    val appState: AppStateViewModel = viewModel()
    val session by appState.session.collectAsStateWithLifecycle()

    Box(Modifier.fillMaxSize().background(C.Bg)) {
        // [rail.page] highlights the page's top when a page has nothing of its own to highlight.
        // (Leaving the menu with ▶ or Back returns to the last item through FocusMemories.page.)
        // ▲ / ▼ never leave the page (the side menu opens only with ◀, ▶ in Arabic).
        Box(
            Modifier.fillMaxSize().padding(start = RAIL_COLLAPSED)
                .focusRequester(rail.page).verticalStop()
        ) {
            Crossfade(section, animationSpec = tween(Motion.IN_MS), label = "section") { s ->
                CompositionLocalProvider(LocalSection provides s) {
                when (s) {
                    "home" -> HomeSection(appState, openDetails, play, playViaDetails, openGroup, restart = homeRestart)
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
        }
        SideRail(
            railItems, section, onSelect = { section = it }, controller = rail,
            onReselect = { key -> if (key == "home") { homeRestart++; true } else false },
        ) { expanded ->
            // No logo: the app's name and the account show with the menu open. The header keeps its
            // height closed too, so the icons never move.
            Box(Modifier.height(40.dp).padding(start = 10.dp), contentAlignment = Alignment.CenterStart) {
                if (expanded) Column {
                    Text("CINEMANA", color = C.Text, fontWeight = FontWeight.Black, fontSize = 16.sp, maxLines = 1)
                    Text(session?.displayName ?: t("Guest"), style = MaterialTheme.typography.labelMedium, maxLines = 1)
                }
            }
        }
        if (askExit) ExitDialog(onStay = { askExit = false })
    }
}

@Composable
private fun ExitDialog(onStay: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    AppDialog(
        t("Exit Cinemana?"),
        actions = listOf(
            DialogAction(t("Stay"), Icons.Default.PlayArrow, onStay),
            DialogAction(t("Exit"), Icons.Default.Close) { exitApp(context) },
        ),
    )
}

/** Closes the whole app at once (not just the page underneath). */
fun exitApp(context: android.content.Context) {
    var c: android.content.Context? = context
    while (c is android.content.ContextWrapper && c !is android.app.Activity) c = c.baseContext
    (c as? android.app.Activity)?.finishAndRemoveTask()
}

// ------------------------------------------------------------------ HOME

@Composable
fun HomeSection(
    appState: AppStateViewModel,
    openDetails: (String) -> Unit,
    play: (String, Long) -> Unit,
    playViaDetails: (String, String) -> Unit,
    openGroup: (String, String) -> Unit,
    restart: Int = 0,                       // goes up when Home is chosen again in the side menu: Home starts over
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
            // Performance: the banner's title and the collapse animation are read only by the parts that
            // show them, so the rows below never redraw while you move around or the banner changes.
            val heroState = remember { mutableStateOf(featured.getOrNull(0) ?: r.data.firstOrNull()?.items?.firstOrNull()) }
            var hero by heroState
            // The banner follows the highlighted card only once you rest on it for a moment: moving fast
            // along a row no longer loads and cross-fades a big picture for every card you pass.
            var heroWanted by remember { mutableStateOf<Video?>(null) }
            LaunchedEffect(Unit) {
                snapshotFlow { heroWanted }.collectLatest { w -> if (w != null) { delay(260); hero = w } }
            }
            var collapsed by rememberSaveable { mutableStateOf(false) }
            var focusedRow by remember { mutableIntStateOf(-1) }
            val playFocus = remember { FocusRequester() }
            val listState = rememberLazyListState()
            val scope = rememberCoroutineScope()
            val lastRowStep = remember { LongArray(1) }   // when a held ▲/▼ last moved to another row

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
            val panelH = animateDpAsState(if (collapsed) compactH else heroH, tween(320), label = "heroH")
            val backdropAlpha = animateFloatAsState(if (collapsed) 0.3f else 1f, tween(320), label = "backdrop")

            fun showFeatured(i: Int) {
                if (featured.isEmpty()) return
                featuredIndex = ((i % featured.size) + featured.size) % featured.size
                heroWanted = null
                hero = featured[featuredIndex]
            }

            // initial focus
            // (unless Back is returning to a card: then that card gets the highlight)
            LaunchedEffect(Unit) {
                if (!FocusRestore.pendingFor("home")) { delay(80); runCatching { playFocus.requestFocus() } }
            }

            // carousel: auto-advance every 8s while the big hero is showing; any manual move restarts the timer
            LaunchedEffect(collapsed, featuredIndex, featured) {
                if (collapsed || featured.size < 2) return@LaunchedEffect
                delay(8_000)
                showFeatured(featuredIndex + 1)
            }

            // (while the rows glide back up, the arrows and OK wait: the highlight is about to land on Play)
            var gliding by remember { mutableStateOf(false) }
            fun expandHero() {
                collapsed = false
                focusedRow = -1
                showFeatured(featuredIndex)
                if (gliding) return
                gliding = true
                scope.launch {
                    try {
                        // the rows glide back up under the opening banner, as a row glides back to its first card
                        listState.glideToTop()
                        repeat(10) {
                            if (runCatching { playFocus.requestFocus() }.isSuccess) return@launch
                            androidx.compose.runtime.withFrameNanos { }
                        }
                    } finally {
                        gliding = false
                    }
                }
            }
            // Back while browsing the rows: back to the top (banner) first; the next Back asks to exit.
            androidx.activity.compose.BackHandler(enabled = collapsed) { expandHero() }

            // Home chosen again in the side menu: Home starts over. Everything loads fresh, every row goes
            // back to its first card ([LocalRowsRestart]), and the page glides back up to the banner, open
            // on its first title, with the highlight on Play.
            var restartsDone by rememberSaveable { mutableIntStateOf(restart) }
            val rowsRestart = rememberSaveable { mutableIntStateOf(0) }     // (kept with the rows' own places)
            LaunchedEffect(restart) {
                if (restart == restartsDone) return@LaunchedEffect
                restartsDone = restart
                vm.refresh()
                rowsRestart.intValue++
                collapsed = false
                focusedRow = -1
                showFeatured(0)
                launch { listState.glideToTop() }
                // the highlight goes to the banner's Play as soon as the banner has opened
                repeat(20) {
                    delay(if (it == 0) 30 else 50)
                    KeyLog.moving()
                    if (runCatching { playFocus.requestFocus() }.isSuccess) return@LaunchedEffect
                }
            }

            // (key, row) in the default order; the user's order and hidden rows (Settings → Home rows) apply on top.
            val allRows = remember(continueWatching, badges, history, because, r.data, progress, ar) { buildList<Pair<String, @Composable () -> Unit>> {
                if (continueWatching.isNotEmpty()) add(homeRow(HOME_CONTINUE) {
                    ContinueRow(continueWatching, badges, ar = ar, onFocus = { e ->
                        // The banner shows the show's real details (series, rating, genres), not a bare title.
                        val sid = e.seriesId ?: e.videoId
                        heroWanted = CinemaApp.instance.repo.cachedInfo(sid) ?: videoFromProgress(e)
                        scope.launch {
                            runCatching { CinemaApp.instance.repo.info(sid) }.getOrNull()?.let { full -> if (heroWanted?.id == sid) heroWanted = full }
                        }
                    }) {
                        // The show page underneath works out itself which episode is next (the card's episode is
                        // in progress or "up next" — not "the last one watched").
                        playViaDetails(it.seriesId ?: it.videoId, it.videoId)
                    }
                })
                if (history.isNotEmpty()) add(homeRow(HOME_RECENT) {
                    // a show whose next episode is waiting shows that episode (its season's poster): opening it
                    // goes on with that episode
                    val cards = remember(history, progress, alerts) { history.map { upNextCard(it, progress, alerts) } }
                    val upNext = remember(cards) { cards.filter { it.second }.mapTo(HashSet()) { it.first.id } }
                    MediaRow(
                        t("Recently watched"), cards.map { it.first }, ar, { progress[it]?.takeIf { p -> p.isInProgress }?.fraction },
                        onFocus = { heroWanted = it },
                        // a show opens its page already knowing the last episode watched
                        onClick = { openDetails(showWithHint(it.showId, it.id)) }, showEpisode = true,
                        episodePrefixOf = { v -> if (v.id in upNext) t("Up next") + ": " else "" },
                        focusKeyPrefix = "home|recent", home = true,
                        // ☰ / hold OK: take it off this row only (it isn't marked as not watched)
                        menuExtra = { v -> listOf(QuickOptions.hideFromRecent(v)) },
                    )
                })
                because.forEachIndexed { i, (show, recs) ->
                    add(homeRow(if (i == 0) HOME_BYW1 else HOME_BYW2) {
                        MediaRow(
                            t("Because you watched") + " " + show.title(ar), recs, ar, { progress[it]?.takeIf { p -> p.isInProgress }?.fraction },
                            onFocus = { heroWanted = it }, onClick = { openDetails(it.id) }, focusKeyPrefix = "home|byw$i", home = true,
                        )
                    })
                }
                r.data.forEach { row ->
                    add(homeRow(row.title) {
                        val collections = row.collections
                        if (collections != null) CollectionsRow(
                            t(row.title), collections, focusKeyPrefix = "home|row:${row.title}",
                            // the banner shows the collection's first title (its picture and story)
                            onFocus = { c -> c.content?.firstOrNull()?.let { heroWanted = it } },
                        ) { c -> openGroup(com.cinematv.app.data.repo.COLLECTION_PREFIX + c.id, c.name) }
                        else HomeGroupRow(
                            vm, row, ar, { progress[it]?.takeIf { p -> p.isInProgress }?.fraction },
                            onFocus = { heroWanted = it }, onClick = { openDetails(it.id) },
                        )
                    })
                }
            } }
            val rowEntries = remember(allRows, settings.homeHidden, settings.homeOrder) {
                val visible = allRows.filter { it.first !in settings.homeHidden }
                val ordered = settings.homeOrder.mapNotNull { k -> visible.firstOrNull { it.first == k } }
                // unique keys even if two rows share a title, so each row keeps its own place
                val seen = HashMap<String, Int>()
                (ordered + visible.filter { it.first !in settings.homeOrder }).map { (k, c) ->
                    val n = (seen[k] ?: 0) + 1; seen[k] = n
                    (if (n == 1) k else "$k#$n") to c
                }
            }

            Box(Modifier.fillMaxSize()) {
                HeroBackdropOf(heroState, Modifier.graphicsLayer { alpha = backdropAlpha.value })
                Column(Modifier.fillMaxSize()) {
                    Box(
                        Modifier.fillMaxWidth()
                            // the height animates in the layout step only (no redraw of the page each frame)
                            .layout { m, c ->
                                val h = panelH.value.roundToPx()
                                val p = m.measure(c.copy(minHeight = h, maxHeight = h))
                                layout(p.width, h) { p.place(0, 0) }
                            }
                            .clipToBounds()
                    ) {
                        AnimatedContent(
                            targetState = collapsed,
                            transitionSpec = { headerSwap() },
                            label = "hero",
                        ) { isCollapsed ->
                            // What the banner's Play button does for the title shown: Resume / Play S1:E2 for a series.
                            val heroPlay: Pair<String, ProgressEntry?>? = remember(hero, progress) {
                                val h = hero ?: return@remember null
                                if (h.isSeries) {
                                    val e = progress.values.filter { it.seriesId == h.id && (it.isInProgress || it.upNext) }.maxByOrNull { it.updatedAt }
                                    when {
                                        e == null -> t("Play") to null
                                        e.upNext -> t("Play") + " " + com.cinematv.app.ui.Labels.episode(e.season, e.episode) to e
                                        else -> t("Resume") + " " + com.cinematv.app.ui.Labels.episode(e.season, e.episode) to e
                                    }
                                } else (if (progress[h.id]?.isInProgress == true) t("Resume") else t("Play")) to null
                            }
                            // the header's text follows the highlighted card at once (only the big picture waits)
                            if (isCollapsed) CompactHeader(heroWanted ?: hero, ar, Modifier.height(compactH))
                            else HeroPanel(
                                video = hero, ar = ar,
                                playLabel = heroPlay?.first ?: t("Play"),
                                modifier = Modifier.height(heroH).onFocusChanged { if (it.hasFocus) { collapsed = false; focusedRow = -1 } },
                                playFocus = playFocus,
                                onPlay = { v ->
                                    val entry = heroPlay?.second
                                    when {
                                        // a series plays straight away: the episode you're on, else the show page picks the next one and plays it
                                        v.isSeries && entry != null -> playViaDetails(v.id, entry.videoId)
                                        v.isSeries -> openDetails(autoPlayRoute(v.id))
                                        else -> play(v.id, Start.ASK)
                                    }
                                },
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
                                val code = e.nativeKeyEvent.keyCode
                                if (gliding) return@onPreviewKeyEvent code in GLIDE_WAIT_KEYS
                                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                when {
                                    // Up from the first row always brings the full hero back
                                    code == AndroidKeyEvent.KEYCODE_DPAD_UP && focusedRow == 0 -> { expandHero(); true }
                                    code != AndroidKeyEvent.KEYCODE_DPAD_UP && code != AndroidKeyEvent.KEYCODE_DPAD_DOWN -> false
                                    // Holding ▲/▼: one row at a steady pace the list keeps up with (no pile of
                                    // queued moves that carries on after you let go)
                                    e.nativeKeyEvent.repeatCount > 0 &&
                                        android.os.SystemClock.uptimeMillis() - lastRowStep[0] < Motion.HELD_STEP_MS -> true
                                    else -> { lastRowStep[0] = android.os.SystemClock.uptimeMillis(); false }
                                }
                            },
                        contentPadding = PaddingValues(top = 6.dp, bottom = 300.dp),
                    ) {
                        itemsIndexed(rowEntries, key = { _, row -> row.first }) { i, (_, content) ->
                            Box(Modifier.onFocusChanged {
                                if (it.hasFocus) {
                                    focusedRow = i
                                    collapsed = true
                                    // glides for a press; while ▲/▼ is held the list goes straight to the row
                                    scope.launch { runCatching { listState.followFocus(i) } }
                                }
                            }) {
                                // rows still follow focus horizontally; they go back to their first card when Home starts over
                                CompositionLocalProvider(
                                    androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides defaultSpec,
                                    LocalRowsRestart provides rowsRestart.intValue,
                                ) { content() }
                            }
                        }
                    }
                    }
                }
            }
        }
    }
}

/** Keys that wait while Home's rows glide back up to the banner. */
private val GLIDE_WAIT_KEYS = setOf(
    AndroidKeyEvent.KEYCODE_DPAD_UP, AndroidKeyEvent.KEYCODE_DPAD_DOWN, AndroidKeyEvent.KEYCODE_DPAD_LEFT,
    AndroidKeyEvent.KEYCODE_DPAD_RIGHT, AndroidKeyEvent.KEYCODE_DPAD_CENTER, AndroidKeyEvent.KEYCODE_ENTER,
    AndroidKeyEvent.KEYCODE_NUMPAD_ENTER,
)

private object NoVerticalNudge : androidx.compose.foundation.gestures.BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = 0f
}

/**
 * One of Cinemana's Home rows. It holds its whole category: the next titles load as the highlight
 * nears the end, and the row goes round only once there are no more.
 */
@Composable
private fun HomeGroupRow(
    vm: HomeViewModel,
    row: com.cinematv.app.data.repo.Row,
    ar: Boolean,
    progressOf: (String) -> Float?,
    onFocus: (Video) -> Unit,
    onClick: (Video) -> Unit,
) {
    val more by vm.more.collectAsStateWithLifecycle()
    val extra = more[vm.moreKey(row)]
    val items = remember(row.items, extra?.items) { if (extra == null) row.items else row.items + extra.items }
    MediaRow(
        if (row.wide) t("Featured") else if (row.builtin) t(row.title) else row.title,
        items, ar, progressOf, onFocus = onFocus, onClick = onClick, wide = row.wide,
        focusKeyPrefix = "home|row:${row.title}", home = true,
        complete = !vm.pages(row) || extra?.complete == true,
        onNearEnd = { vm.loadMore(row) },
    )
}

/**
 * A Recently watched card: when Continue watching has this show's next episode waiting (UP NEXT, or a
 * NEW EPISODE / NEW SEASON in [alerts]), the card shows that episode — its season's poster and "Up next:
 * S2 · E1" — since opening the show goes on with it. (Second: whether it does.) The same episode as
 * Continue watching's card: a new episode first, else the show's latest one under way or up next.
 * The card keeps the watched episode's id, so the show page still knows what was watched last.
 */
private fun upNextCard(
    w: com.cinematv.app.data.repo.WatchedItem,
    progress: Map<String, ProgressEntry>,
    alerts: List<Pair<ProgressEntry, String>>,
): Pair<Video, Boolean> {
    val v = w.video
    if (!v.isEpisode) return v to false
    val next = (alerts.map { it.first }.filter { it.seriesId == w.showId } +
        progress.values.filter { it.seriesId == w.showId && (it.isInProgress || it.upNext) }.sortedByDescending { it.updatedAt })
        .firstOrNull()
        ?.takeIf { e ->
            e.upNext && e.videoId != v.id && (e.season > 0 || e.episode > 0) &&
                // it comes after the episode watched last (not an old one from before later episodes were watched)
                (e.season > v.seasonNo || (e.season == v.seasonNo && e.episode > v.episodeNo))
        } ?: return v to false
    return v.copy(season = next.season.toString(), episodeNummer = next.episode.toString()) to true
}

/** Pairs a home row's key with its content (explicit type keeps the lambda @Composable). */
private fun homeRow(key: String, content: @Composable () -> Unit): Pair<String, @Composable () -> Unit> = key to content

const val HOME_CONTINUE = "Continue watching"
const val HOME_RECENT = "Recently watched"
const val HOME_BYW1 = "Because you watched (1)"
const val HOME_BYW2 = "Because you watched (2)"

private fun videoFromProgress(e: ProgressEntry) =
    Video(nb = e.seriesId ?: e.videoId, enTitle = e.title, imgObjUrl = e.image, kind = if (e.seriesId != null) "2" else "1")

/** Slim header shown above the rows while browsing them. Fixed height: nothing below it moves. */
@Composable
fun CompactHeader(video: Video?, ar: Boolean, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(start = Ui.Edge, end = Ui.Edge, top = 18.dp), verticalArrangement = Arrangement.Top) {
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

/** Reads the banner's title itself, so changing it redraws only the backdrop. */
@Composable
private fun HeroBackdropOf(state: State<Video?>, modifier: Modifier) = HeroBackdrop(state.value, modifier)

@Composable
fun HeroBackdrop(video: Video?, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize()) {
        // an episode stands for its show: the show's pictures (looked up and kept once per show)
        Crossfade(video?.let { Triple(it.poster, it.showId, it.isSeries || it.isEpisode) }, animationSpec = tween(450), label = "hero",
            modifier = Modifier.align(Alignment.TopEnd).fillMaxWidth(0.62f).fillMaxHeight(0.72f).clipToBounds()) { shown ->
            val url = shown?.first
            // a very slow zoom while you rest on a title (Prime-style); restarts for each title
            val zoom = remember(url) { androidx.compose.animation.core.Animatable(1f) }
            LaunchedEffect(url) { zoom.animateTo(1.06f, tween(9_000, easing = androidx.compose.animation.core.LinearEasing)) }
            // shows: their sharp pictures, taking turns (Cinemana's small one only until they're known)
            ShowBackdrop(url, shown?.second, shown?.third == true, Modifier.fillMaxSize().graphicsLayer { scaleX = zoom.value; scaleY = zoom.value })
        }
        Box(
            Modifier.align(Alignment.TopEnd).fillMaxWidth(0.62f).fillMaxHeight(0.72f).background(
                startToEndGradient(listOf(C.Bg, C.Bg.copy(alpha = 0.6f), Color.Transparent))
            )
        )
        Box(Modifier.fillMaxWidth().fillMaxHeight(0.72f).background(Brush.verticalGradient(0.45f to Color.Transparent, 1f to C.Bg)))
    }
}

/**
 * A title's background: its sharp full-size pictures (TMDB for movies and shows, TVmaze for shows),
 * several of them taking turns with a slow fade. Cinemana's small picture is only used while a
 * title's sharp pictures aren't known yet (they fade in over it) or when there are none; once they
 * are known it is never shown again for that title.
 */
@Composable
fun ShowBackdrop(fallback: String?, titleId: String?, isShow: Boolean, modifier: Modifier) {
    // big pictures have their own downloads and space on the TV (the cards' posters never wait for them)
    val big = CinemaApp.instance.bigPictures
    // Settings → Pictures: sharp backgrounds off = Cinemana's picture only
    if (!PictureSettings.hdBackdrops) {
        Box(modifier) { if (fallback != null) AsyncImage(model = fallback, contentDescription = null, imageLoader = big, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
        return
    }
    val repo = CinemaApp.instance.repo
    val inMemory = remember(titleId) { titleId?.let { repo.backdrops.cached(it) }?.takeIf { it.isNotEmpty() } }
    // false while it's being checked whether this title's pictures were saved on the TV before
    var checked by remember(titleId) { mutableStateOf(inMemory != null || titleId == null) }
    var knownBefore by remember(titleId) { mutableStateOf(inMemory != null) }
    val pics by produceState(inMemory, titleId, isShow) {
        if (titleId == null || value != null) return@produceState
        val saved = runCatching { repo.backdrops.saved(titleId) }.getOrNull()
        if (!saved.isNullOrEmpty()) { knownBefore = true; value = saved; checked = true; return@produceState }
        checked = true
        val video = runCatching { repo.cachedInfo(titleId) ?: repo.info(titleId) }.getOrNull() ?: return@produceState
        value = runCatching { repo.backdrops.forTitle(video, isShow) }.getOrNull()?.takeIf { it.isNotEmpty() }
    }
    Box(modifier) {
        val list = pics
        if (checked && (!knownBefore || list.isNullOrEmpty()) && fallback != null)
            AsyncImage(model = fallback, contentDescription = null, imageLoader = big, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        if (!list.isNullOrEmpty() && titleId != null) Slideshow(titleId, list, Modifier.fillMaxSize())
    }
}

/**
 * The title's pictures: in a new order every visit, starting with a picture picked at random (not
 * one that started a visit lately). The next visit's first picture is fetched quietly meanwhile, so
 * it appears at once. With Settings → Pictures they take turns every few seconds, the next one
 * loaded before it fades in. Pictures are fetched at screen size (the files can be 4K).
 */
@Composable
private fun Slideshow(titleId: String, list: List<String>, modifier: Modifier) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val loader = CinemaApp.instance.bigPictures
    val plan by produceState<Pair<List<String>, String?>?>(null, titleId, list) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            CinemaApp.instance.repo.backdrops.startOrder(titleId, list)
        }
    }
    val p = plan ?: return
    val pics = p.first
    var index by remember(pics) { mutableIntStateOf(0) }
    // Settings → Pictures: one picture, or several taking turns every N seconds
    val turns = PictureSettings.backdropTurns
    val seconds = PictureSettings.backdropSeconds
    suspend fun fetch(url: String): Boolean = runCatching {
        val screen = ctx.resources.displayMetrics
        loader.execute(
            coil.request.ImageRequest.Builder(ctx).data(url).size(screen.widthPixels, screen.heightPixels).build()
        ) is coil.request.SuccessResult
    }.getOrDefault(false)
    LaunchedEffect(p) {
        val upcoming = p.second ?: return@LaunchedEffect
        delay(2_500)                      // after this visit's first picture
        fetch(upcoming)
    }
    LaunchedEffect(pics, turns, seconds) {
        if (pics.size < 2 || !turns) return@LaunchedEffect
        while (true) {
            delay(seconds * 1_000L)
            val next = (index + 1) % pics.size
            if (fetch(pics[next])) index = next
        }
    }
    Crossfade(pics[index.coerceIn(0, pics.lastIndex)], animationSpec = tween(1_200), label = "backdrop", modifier = modifier) { url ->
        AsyncImage(
            model = remember(url) { coil.request.ImageRequest.Builder(ctx).data(url).crossfade(700).build() },
            contentDescription = null, imageLoader = loader, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
        )
    }
}

/** The big featured area. Content is bottom-anchored so the buttons never move between titles. */
@Composable
fun HeroPanel(
    video: Video?,
    ar: Boolean,
    playLabel: String,
    modifier: Modifier,
    playFocus: FocusRequester,
    onPlay: (Video) -> Unit,
    onInfo: (Video) -> Unit,
    carousel: Pair<Int, Int>?,
    onPrev: () -> Unit,
    onNext: () -> Unit,
) {
    Column(
        modifier.fillMaxWidth().padding(start = Ui.Edge, end = Ui.Edge, bottom = 14.dp),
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
        Spacer(Modifier.height(18.dp))     // as on a show's page
        Row(Modifier.fillMaxWidth().endStop(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            TvButton(playLabel, Icons.Default.PlayArrow, Modifier.focusRequester(playFocus), primary = true) { onPlay(video) }
            TvButton(t("More info"), Icons.Default.Info) { onInfo(video) }
            Spacer(Modifier.weight(1f))
            // carousel controls stay inside the safe area on the right
            if (carousel != null) {
                CarouselDots(carousel.first, carousel.second)
                Spacer(Modifier.width(6.dp))
                RoundIconButton(Icons.AutoMirrored.Filled.KeyboardArrowLeft, t("Previous"), onClick = onPrev)
                RoundIconButton(Icons.AutoMirrored.Filled.KeyboardArrowRight, t("Next"), onClick = onNext)
            }
        }
    }
}

/** Which featured title is showing: a row of dots (the current one is a red pill). */
@Composable
private fun CarouselDots(count: Int, current: Int) {
    if (count > 12) {
        Text("${current + 1} / $count", color = C.TextDim, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        return
    }
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        repeat(count) { i ->
            val w by animateDpAsState(if (i == current) 20.dp else 7.dp, tween(260), label = "dot")
            Box(Modifier.width(w).height(7.dp).background(if (i == current) C.Accent else Color.White.copy(alpha = 0.35f), Ui.Pill))
        }
    }
}

@Composable
fun MetaLine(video: Video) {
    val parts = buildList {
        video.year?.takeIf { it.isNotBlank() && it != "0" }?.let { add(it) }
        if (video.isSeries) add(t("Series")) else add(t("Movie"))
        video.durationSeconds.takeIf { it > 0 }?.let { add(com.cinematv.app.ui.Labels.length(it)) }
        video.rating?.takeIf { r -> r.any { it.isLetter() } }?.let { add(it) }
        addAll(video.displayGenres.take(3))
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        video.stars?.toDoubleOrNull()?.takeIf { it > 0 }?.let {
            Text(com.cinematv.app.ui.Labels.stars(it), color = C.Gold, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            Spacer(Modifier.width(14.dp))
        }
        Text(parts.joinToString(com.cinematv.app.ui.Labels.SEP), style = MaterialTheme.typography.bodyMedium.copy(color = C.Text), maxLines = 1)
    }
}

@Composable
fun ContinueRow(
    items: List<ProgressEntry>,
    badges: Map<String, String> = emptyMap(),
    ar: Boolean = false,
    onFocus: (ProgressEntry) -> Unit = {},
    onClick: (ProgressEntry) -> Unit,
) {
    val mem = rememberFocusMemory("row:home|continue")
    val unique = remember(items) { items.distinctBy { it.videoId } }
    Column(Modifier.fillMaxWidth().padding(bottom = Ui.RowSpace)) {
        RowTitle(t("Continue watching"))
        // a Home row: goes round, Back returns to the first card
        TvRow(unique, key = { it.videoId }, frame = CardFrames.Wide, memory = mem, home = true) { e, _, slot ->
            val badge = badges[e.videoId]
            // the episode's own still (TVmaze) and name when known, else the show's picture and the number
            val app = CinemaApp.instance
            val look by produceState(app.repo.cachedEpisodeLook(e.videoId, ar), e.videoId, ar) {
                if (e.seriesId != null && (value.still == null || value.name == null || value.seconds == null)) {
                    runCatching { app.repo.episodeLook(e.seriesId, e.videoId, ar) }.getOrNull()?.let { value = it }
                }
            }
            val still = look.still
            val name = look.name
            // An episode: its number and name under the picture, and how much is left on the picture. A
            // film: how much is left.
            val episodic = badge != null || e.upNext || (e.seriesId != null && e.season > 0)
            val sub = if (episodic) com.cinematv.app.ui.Labels.episode(e.season, e.episode) + (name?.let { com.cinematv.app.ui.Labels.SEP + it } ?: "")
                else com.cinematv.app.ui.Labels.minutesLeft(e)
            WideCard(
                e.title, sub, still ?: e.image, if (e.upNext) 0f else e.fraction,
                fallbackImages = listOf(e.image),
                badge = badge ?: if (e.upNext) t("UP NEXT") else null,
                // started: how much is left; not started yet (up next, a new episode): its length
                note = when {
                    episodic && badge == null && !e.upNext && e.isInProgress -> com.cinematv.app.ui.Labels.minutesLeft(e)
                    episodic && (badge != null || e.upNext) -> look.seconds?.let { com.cinematv.app.ui.Labels.length(it) }
                    else -> null
                },
                scrollSubtitle = true,
                playable = true,
                focusKey = "home|continue/$slot",
                onFocus = { Prefetch.onFocus(e.seriesId ?: e.videoId, e.seriesId != null); onFocus(e) },
                onMenu = { QuickOptions.forContinue(e) },
                onClick = { onClick(e) },
            )
        }
    }
}

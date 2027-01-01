@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.cinematv.app.ui.screens

import com.cinematv.app.attempt
import com.cinematv.app.ui.theme.linesFor
import com.cinematv.app.CinemaApp
import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.takeWhile
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import kotlinx.coroutines.flow.collectLatest
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.cinematv.app.data.model.Video
import com.cinematv.app.data.repo.ProgressEntry
import com.cinematv.app.ui.components.*
import com.cinematv.app.ui.theme.C
import com.cinematv.app.ui.theme.Motion
import com.cinematv.app.ui.theme.Ui
import com.cinematv.app.ui.t
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// Home: its header (the highlighted title's name, signs and story), its rows and Continue watching. Until 1.65 in
// MainScreen.kt.

/**
 * What the top of Home says about the highlighted card (see [HomeHeader]): its title's logo, a line
 * about the card (UP NEXT · S2 · E3 · the episode's name), the title's details and its story. The
 * details are filled in as you rest on the card ([resolved]).
 */
data class HeaderInfo(
    val key: String,                  // which card (looked up once per card)
    val video: Video?,                // the title's details (a show's own, for an episode)
    val showId: String,
    val isShow: Boolean,
    val episodeId: String? = null,    // the episode the card is about: its year is the one shown
    val badge: String? = null,        // UP NEXT, NEW EPISODE, NEW SEASON
    val line: String? = null,         // "S2 · E3  ·  Humpty Dumpty", "1h 2m left"
    val year: String? = null,         // the episode's (or season's) year when the card is about one
    val titleText: String? = null,    // a collection: its name instead of a title's logo
    val resolved: Boolean = false,
)

@Composable
fun HomeSection(
    appState: AppStateViewModel,
    openDetails: (String) -> Unit,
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
    // the top of Home: always this tall, so the rows never move up or down
    val headerH = homeHeaderHeight()

    when (val r = rows) {
        is Load.Loading -> SkeletonRows(2, Modifier.padding(top = headerH))
        is Load.Err -> ErrorState(r.message) { vm.load(reset = true) }
        is Load.Ok -> {
            LaunchedEffect(Unit) { if (com.cinematv.app.perf.Perf.on) com.cinematv.app.perf.Perf.homeRows(); vm.refreshHistory() }
            val repo = CinemaApp.instance.repo
            // What the top says: it follows the highlighted card at once (only the big picture waits).
            // (Both are kept while a title's page is open: Back finds Home's top as it was, at once.)
            var header by vm.header
            // The big picture follows the highlighted card only once you rest on it for a moment: moving
            // fast along a row doesn't load and cross-fade a big picture for every card you pass.
            // (Read only by the picture itself, so the rows below never redraw when it changes.)
            val backdrop = vm.backdrop
            // the room takes the colour of the title on show, with the picture (see RoomLight)
            RoomFollows(backdrop)
            LaunchedEffect(Unit) {
                snapshotFlow { header?.video }.collectLatest { v ->
                    // (the same title's fuller details arriving don't change its picture)
                    if (v == null || v.showId == backdrop.value?.showId) return@collectLatest
                    delay(260)
                    backdrop.value = v
                }
            }
            // (a title opened before you'd rested on it: its picture is Home's by the time you're back, for the move back)
            DisposableEffect(Unit) { onDispose { header?.video?.let { v -> if (v.showId != backdrop.value?.showId) backdrop.value = v } } }
            /** The top follows a card: a card met again keeps the details already looked up for it. */
            fun showHeader(h: HeaderInfo) {
                val cur = header
                header = if (cur != null && cur.key == h.key && cur.resolved) cur.copy(badge = h.badge, line = h.line, titleText = h.titleText) else h
            }
            // As you rest on a card: its title's full details, and the year of the episode it's about.
            // (followed here, not read by the page: until 1.67 every card passed had all of Home gone through again)
            LaunchedEffect(ar) { snapshotFlow { header?.key }.collectLatest {
                val h = header ?: return@collectLatest
                if (h.resolved) return@collectLatest
                delay(180)
                var show = h.video
                // a saved card often lacks some of the title's details (its genres, its story): the full ones are asked for
                if (h.showId.isNotBlank() && (show == null || show.id != h.showId || show.categories == null || show.description(ar).isBlank()))
                    attempt { repo.catalog.info(h.showId) }.getOrNull()?.let { show = it }
                var year = h.year
                if (h.episodeId != null && year.isNullOrBlank())
                    attempt { repo.catalog.info(h.episodeId) }.getOrNull()?.year?.takeIf { it.isNotBlank() && it != "0" }?.let { year = it }
                if (header?.key == h.key) header = h.copy(video = show ?: h.video, year = year, resolved = true)
            } }

            val scope = rememberCoroutineScope()
            val lastRowStep = remember { LongArray(1) }   // when a held ▲/▼ last moved to another row
            // each row's handle: Home's top row gets the highlight from here
            val handles = remember { HashMap<String, TvRowHandle>() }
            fun handleFor(key: String) = handles.getOrPut(key) { TvRowHandle() }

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
            // a show you're in the middle of keeps its own card (your place in it), with the label
            val own = remember(progress) { progress.values.filter { it.onRow }.sortedByDescending { it.updatedAt } }
            val alertCards = remember(own, alerts) {
                val bySeries = own.filter { it.seriesId != null }.distinctBy { it.seriesId }.associateBy { it.seriesId }
                alerts.map { (e, label) -> (bySeries[e.seriesId] ?: e) to label }
            }
            val continueWatching = remember(own, alertCards) {
                (alertCards.map { it.first } + own).distinctBy { it.seriesId ?: it.videoId }.take(20)
            }
            val badges = remember(alertCards) { alertCards.associate { it.first.videoId to it.second } }

            /** The top's words for a title's card in a row (an episode stands for its show, with its own year). */
            fun titleHeader(v: Video, prefix: String, badge: String? = null, line: String? = null) = HeaderInfo(
                key = prefix + v.id + ":" + v.seasonNo + ":" + v.episodeNo,
                video = if (v.isEpisode) repo.catalog.cachedInfo(v.showId) ?: v else v,
                showId = v.showId, isShow = v.isSeries || v.isEpisode,
                episodeId = v.id.takeIf { v.isEpisode },
                badge = badge,
                line = line ?: if (v.isEpisode && v.episodeNo > 0) com.cinematv.app.ui.Labels.episode(v.seasonNo, v.episodeNo) else null,
                year = v.year?.takeIf { v.isEpisode && it.isNotBlank() && it != "0" },
            )

            // (key, row) in the default order; the user's order and hidden rows (Settings → Home rows) apply on top.
            val allRows = remember(continueWatching, badges, history, because, r.data, progress, ar) { buildList<Pair<String, @Composable () -> Unit>> {
                if (continueWatching.isNotEmpty()) add(homeRow(HOME_CONTINUE) {
                    ContinueRow(continueWatching, badges, ar = ar, handle = handleFor(HOME_CONTINUE), onFocus = { e, badge, line ->
                        val sid = e.seriesId ?: e.videoId
                        showHeader(HeaderInfo(
                            key = "c:" + e.videoId, video = repo.catalog.cachedInfo(sid) ?: videoFromProgress(e), showId = sid,
                            isShow = e.seriesId != null, episodeId = e.videoId.takeIf { e.seriesId != null },
                            badge = badge, line = line,
                            year = if (e.seriesId != null) repo.catalog.cachedInfo(e.videoId)?.year?.takeIf { it.isNotBlank() && it != "0" } else null,
                        ))
                    }) {
                        // The show page underneath works out itself which episode is next (the card's episode is
                        // in progress or "up next" — not "the last one watched").
                        playViaDetails(it.seriesId ?: it.videoId, it.videoId)
                    }
                })
                if (history.isNotEmpty()) add(homeRow(HOME_RECENT) {
                    // a show whose next episode is waiting stands for that episode: opening it goes on with it
                    val cards = remember(history, progress, alerts) { history.map { upNextCard(it, progress, alerts) } }
                    val upNext = remember(cards) { cards.filter { it.second }.mapTo(HashSet()) { it.first.id } }
                    MediaRow(
                        t("Recently watched"), cards.map { it.first }, ar,
                        onFocus = { v ->
                            val up = v.id in upNext
                            val name = if (up) null else repo.episodeLooks.cachedEpisodeName(v.id, ar)
                            showHeader(titleHeader(
                                v, "r:", badge = if (up) t("UP NEXT") else null,
                                line = if (v.isEpisode && v.episodeNo > 0)
                                    com.cinematv.app.ui.Labels.episode(v.seasonNo, v.episodeNo) + (name?.let { com.cinematv.app.ui.Labels.SEP + it } ?: "")
                                else null,
                            ))
                        },
                        // a show opens its page already knowing the last episode watched
                        onClick = { openDetails(showWithHint(it.showId, it.id)) },
                        focusKeyPrefix = "home|recent", home = true, handle = handleFor(HOME_RECENT),
                        // ☰ / hold OK: take it off this row only (it isn't marked as not watched)
                        menuExtra = { v -> listOf(QuickOptions.hideFromRecent(v)) },
                    )
                })
                because.forEachIndexed { i, (show, recs) ->
                    val key = if (i == 0) HOME_BYW1 else HOME_BYW2
                    add(homeRow(key) {
                        MediaRow(
                            t("Because you watched") + " " + cardName(show, ar), recs, ar,
                            onFocus = { showHeader(titleHeader(it, "b$i:")) }, onClick = { openDetails(it.id) },
                            focusKeyPrefix = "home|byw$i", home = true, handle = handleFor(key),
                        )
                    })
                }
                r.data.forEach { row ->
                    add(homeRow(row.title) {
                        val collections = row.collections
                        if (collections != null) CollectionsRow(
                            t(row.title), collections, focusKeyPrefix = "home|row:${row.title}", handle = handleFor(row.title),
                            // the top shows the collection's name and its first title's picture and story
                            onFocus = { c ->
                                val first = c.content?.firstOrNull()
                                val count = c.content?.size ?: 0
                                showHeader(HeaderInfo(
                                    key = "k:" + c.id, video = first, showId = first?.showId.orEmpty(),
                                    isShow = first?.let { it.isSeries || it.isEpisode } == true, titleText = c.name,
                                    line = if (count > 0) "\u2066$count\u2069 " + t("titles") else null,
                                ))
                            },
                        ) { c -> openGroup(com.cinematv.app.data.repo.COLLECTION_PREFIX + c.id, c.name) }
                        else HomeGroupRow(
                            vm, row, ar, handleFor(row.title),
                            onFocus = { showHeader(titleHeader(it, "g:")) }, onClick = { openDetails(it.id) },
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
            // Back from a page opened from Home: the highlight goes back to the card that was opened ([FocusRestore]),
            // and its row is at the top of the rows from the very first frame, as when you left (#259). (The rows
            // used to come back from their top, the card's row at the bottom of the screen, and then glide up to it.)
            // Home keeps that row itself ([HomeViewModel.homeRow]) instead of relying on the page's saved place.
            // (Home shown again by Back, its highlight going back to the card that was opened: never moved to the top)
            val returning = remember { FocusRestore.pendingFor("home") }
            var moved by remember { mutableStateOf(false) }          // a key pressed in the rows since Home showed
            val backRow = remember { if (returning) vm.homeRow?.takeIf { k -> rowEntries.any { it.first == k } } else null }
            // the row with the highlight, by its key (rows arriving above it never confuse it)
            var focusedKey by remember { mutableStateOf(backRow) }
            // the rows a screen further down are made ahead, between presses (only ahead: a row passed is let go,
            // as before, so Home's own way of keeping each row's place is unchanged) (#263)
            @OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
            val listState = remember {
                LazyListState(com.cinematv.app.ui.components.aheadWindow(keepPassed = false), rowEntries.indexOfFirst { it.first == backRow }.coerceAtLeast(0), 0)
            }
            SideEffect { focusedKey?.let { vm.homeRow = it } }
            // … and stays there until the highlight is back on its card (or you move): whatever the rows do meanwhile
            // (a row coming in above it…), it's put back at once, never glided, while they're still fading in.
            val entriesNow = rememberUpdatedState(rowEntries)
            if (backRow != null) LaunchedEffect(Unit) {
                snapshotFlow { Triple(listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset, entriesNow.value) }
                    .takeWhile { FocusRestore.pendingFor("home") && !moved }
                    .collect { (i, o, entries) ->
                        val at = entries.indexOfFirst { it.first == backRow }
                        if (at >= 0 && (i != at || o != 0)) listState.requestScrollToItem(at)
                    }
            }
            val topKey = rowEntries.firstOrNull()?.first
            val topNow by rememberUpdatedState(topKey)
            val focusedRow = rowEntries.indexOfFirst { it.first == focusedKey }

            /** The highlight goes to Home's top row, on its card (the row may need a moment to be on screen). */
            suspend fun focusTop(): Boolean {
                repeat(24) { i ->
                    if (i > 0) delay(50)
                    val k = topNow ?: return@repeat
                    KeyLog.moving()
                    if (handles[k]?.focus() == true) return true
                }
                return false
            }
            // Home opening: the highlight starts on the top row (unless Back is returning to a card). A row
            // that comes in above it before you've moved (Continue watching known a moment after the rows)
            // becomes the top row, and the highlight goes there.
            var rowsFocused by remember { mutableStateOf(false) }
            if (com.cinematv.app.perf.Perf.on) LaunchedEffect(rowsFocused) { if (rowsFocused) com.cinematv.app.perf.Perf.homeReady() }
            LaunchedEffect(topKey) {
                if (returning || FocusRestore.pendingFor("home")) return@LaunchedEffect
                if (focusedRow < 0) { androidx.compose.runtime.withFrameNanos { }; focusTop() }     // (once it's laid out)
                else if (!moved && rowsFocused) { attempt { listState.scrollToItem(0) }; focusTop() }
            }
            // Back while browsing the rows below: back up to the top row (its own Back first takes a row
            // to its first card); the next Back asks to exit.
            var gliding by remember { mutableStateOf(false) }
            // If the top row won't take the highlight, the page goes back to where the highlight is (not left above
            // it, the highlight cut off at the bottom), and Back asks to exit instead of sliding up again, until the
            // highlight is on another row. (Every Back slid up again, and nothing asked to exit: the owner's TV, 25 Dec.)
            var topRefused by remember { mutableStateOf<String?>(null) }
            val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
            val rowNow by rememberUpdatedState(focusedRow)
            // While Back walks the highlight up, the rows don't each bring themselves to the top: the page glides once.
            var walking by remember { mutableStateOf(false) }
            androidx.activity.compose.BackHandler(enabled = (focusedRow > 0 && topRefused != focusedKey) || gliding) {
                if (gliding) return@BackHandler
                gliding = true
                walking = true
                val fromRow = focusedRow
                scope.launch {
                    try {
                        // The page glides to its top while the highlight goes up a row every other frame, as ▲ takes it
                        // (asking the top row for it never worked on the owner's TV, and waiting for that left the
                        // highlight out of sight for seconds; ▲ works there; 25 Dec, why the row won't take it isn't
                        // known). The highlight is on the top row by the time it slides in.
                        val glide = launch { attempt { listState.glideToTop() } }
                        var steps = 0
                        var stuck = 0
                        while (rowNow > 0 && stuck < 3 && steps++ < fromRow + 3) {
                            val before = rowNow
                            KeyLog.moving()
                            focusManager.moveFocus(androidx.compose.ui.focus.FocusDirection.Up)
                            // (two frames: the row that took it is known by then)
                            androidx.compose.runtime.withFrameNanos { }
                            androidx.compose.runtime.withFrameNanos { }
                            if (rowNow < before) stuck = 0 else stuck++
                        }
                        glide.join()
                        walking = false
                        // still below (no row above took it): asked once more; else the page goes back to the highlight
                        // and the next Back asks to exit
                        if (rowNow > 0 && !focusTop()) {
                            topRefused = focusedKey
                            attempt { listState.followFocus(rowNow) }
                        }
                    } finally { walking = false; gliding = false }
                }
            }
            // The highlighted row stays at the top of the rows: once nothing moves (a page move over, a glide done),
            // a row left elsewhere (its glide cut short while Home came back from a title) goes back there.
            val pageMoving = PageMove.running
            LaunchedEffect(focusedRow, pageMoving) {
                if (pageMoving || focusedRow < 0) return@LaunchedEffect
                delay(150)
                snapshotFlow { listState.isScrollInProgress }.first { !it }
                if (!rowsFocused || gliding) return@LaunchedEffect
                if (listState.firstVisibleItemIndex != focusedRow || listState.firstVisibleItemScrollOffset != 0)
                    attempt { listState.followFocus(focusedRow) }
            }

            // Home chosen again in the side menu: Home starts over. Everything loads fresh, every row goes
            // back to its first card ([LocalRowsRestart]), and the page glides back up to its top row.
            var restartsDone by rememberSaveable { mutableIntStateOf(restart) }
            val rowsRestart = rememberSaveable { mutableIntStateOf(0) }     // (kept with the rows' own places)
            LaunchedEffect(restart) {
                if (restart == restartsDone) return@LaunchedEffect
                restartsDone = restart
                vm.refresh()
                rowsRestart.intValue++
                launch { listState.glideToTop() }
                delay(120)
                focusTop()
            }

            // Home opening: on screen a card at a time, the top row's first (not when Back returns to a card further on)
            val making = remember { if (returning) null else CardsMade() }
            LaunchedEffect(Unit) {
                while (making?.done == false) { androidx.compose.runtime.withFrameNanos { }; making.next() }
                snapshotFlow { rowsFocused }.first { it }
                androidx.compose.runtime.withFrameNanos { }
                com.cinematv.app.HomeReady.reached()
            }

            Box(Modifier.fillMaxSize()) {
                HeroBackdropOf(backdrop, Modifier)
                Column(Modifier.fillMaxSize()) {
                    HomeHeaderOf(vm.header, ar, Modifier.fillMaxWidth().height(headerH))
                    // The rows' vertical position is managed explicitly (the highlighted row comes to the top
                    // of this area), so the list's own "nudge into view" that made the screen bob is off.
                    val defaultSpec = androidx.compose.foundation.gestures.LocalBringIntoViewSpec.current
                    CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides NoVerticalNudge) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .weight(1f)
                            // (the rows fade away sinking a little as Home leaves for a title's page, and rise back in)
                            .arrive(PageMove.Stage.ROWS, rise = 24.dp)
                            .onFocusChanged { rowsFocused = it.hasFocus }
                            .onPreviewKeyEvent { e ->
                                val code = e.nativeKeyEvent.keyCode
                                if (gliding) return@onPreviewKeyEvent code in GLIDE_WAIT_KEYS
                                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                moved = true
                                // ▼ in the first moment, the row below not made yet: made now, and then gone to
                                if (making?.done == false) {
                                    making.all()
                                    if (code == AndroidKeyEvent.KEYCODE_DPAD_DOWN) {
                                        scope.launch {
                                            repeat(2) { androidx.compose.runtime.withFrameNanos { } }
                                            KeyLog.moving()
                                            focusManager.moveFocus(androidx.compose.ui.focus.FocusDirection.Down)
                                        }
                                        return@onPreviewKeyEvent true
                                    }
                                }
                                when {
                                    code != AndroidKeyEvent.KEYCODE_DPAD_UP && code != AndroidKeyEvent.KEYCODE_DPAD_DOWN -> false
                                    // Holding ▲/▼: one row at a steady pace the list keeps up with (no pile of
                                    // queued moves that carries on after you let go)
                                    e.nativeKeyEvent.repeatCount > 0 &&
                                        android.os.SystemClock.uptimeMillis() - lastRowStep[0] < Motion.HELD_STEP_MS -> true
                                    else -> { lastRowStep[0] = android.os.SystemClock.uptimeMillis(); false }
                                }
                            },
                        contentPadding = PaddingValues(top = 2.dp, bottom = 300.dp),
                    ) {
                        // (rows of one kind reuse each other's parts as they scroll in and out)
                        itemsIndexed(
                            if (making == null || making.done) rowEntries else rowEntries.take(making.rowsNow), key = { _, row -> row.first },
                            contentType = { _, row -> when (row.first) { HOME_CONTINUE -> 1; HOME_RECENT -> 2; else -> 0 } },
                        ) { i, (rowKey, content) ->
                            Box(Modifier.onFocusChanged {
                                if (it.hasFocus) {
                                    focusedKey = rowKey
                                    // glides for a press; while ▲/▼ is held the list goes straight to the row
                                    if (!walking) scope.launch { attempt { listState.followFocus(i) } }
                                }
                            }) {
                                // rows still follow focus horizontally; they go back to their first card when Home starts over
                                CompositionLocalProvider(
                                    androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides defaultSpec,
                                    LocalRowsRestart provides rowsRestart.intValue,
                                    com.cinematv.app.ui.components.LocalCardsMade provides remember(making, i) { making?.let { m -> { m.cardsOf(i) } } },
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

/** Keys that wait while Home's rows glide back up to the top row. */
private val GLIDE_WAIT_KEYS = setOf(
    AndroidKeyEvent.KEYCODE_DPAD_UP, AndroidKeyEvent.KEYCODE_DPAD_DOWN, AndroidKeyEvent.KEYCODE_DPAD_LEFT,
    AndroidKeyEvent.KEYCODE_DPAD_RIGHT, AndroidKeyEvent.KEYCODE_DPAD_CENTER, AndroidKeyEvent.KEYCODE_ENTER,
    AndroidKeyEvent.KEYCODE_NUMPAD_ENTER,
)

private object NoVerticalNudge : androidx.compose.foundation.gestures.BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = 0f
}

/** [HomeHeader] reading the card itself: a new one under the highlight redraws the top, and nothing else of Home. */
@Composable
private fun HomeHeaderOf(info: State<HeaderInfo?>, ar: Boolean, modifier: Modifier) = HomeHeader(info.value, ar, modifier)

/**
 * The top of Home: about the highlighted card, over its title's big picture (on the right, fading into
 * the page). The title's logo (its name while it loads, or when it has none), a line about the card
 * (UP NEXT · S2 · E3 · the episode's name), the title's details (with the year of the episode or season
 * the card is about) and two lines of its story. Always the same height: the rows never move.
 */
@Composable
internal fun HomeHeader(info: HeaderInfo?, ar: Boolean, modifier: Modifier) {
    // each card's latest words (they're filled in as you rest on it), for the short fade between cards
    val byKey = remember { HashMap<String, HeaderInfo>() }
    if (info != null) byKey[info.key] = info
    if (byKey.size > 60) byKey.keys.toList().take(30).forEach { if (it != info?.key) byKey.remove(it) }
    // Motion that follows the pace: a card reached after a pause gets a clean fade-through (the old words leave
    // first, the new ones settle in from a few dp below: never two titles over each other); while the highlight
    // runs along a row (a new card within HEADER_QUICK_MS of the last), the words swap at once, crisp under it.
    // (decided once per card, here: the animation may ask for its transition more than once; plain flags, nothing is
    // redrawn when they flip)
    val recent = remember { BooleanArray(1) }      // a card came within the last HEADER_QUICK_MS
    val fast = remember { BooleanArray(1) }
    val shownKey = remember { arrayOfNulls<String>(1) }
    if (info?.key != shownKey[0]) { fast[0] = recent[0]; shownKey[0] = info?.key }
    LaunchedEffect(info?.key) { recent[0] = true; delay(HEADER_QUICK_MS); recent[0] = false }
    Box(modifier.padding(start = Ui.Edge, end = Ui.Edge, top = 24.dp, bottom = 22.dp)) {
        if (info == null) return@Box
        AnimatedContent(
            info.key,
            transitionSpec = {
                if (fast[0]) EnterTransition.None togetherWith ExitTransition.None
                else (fadeIn(tween(220, delayMillis = 90, easing = LinearOutSlowInEasing)) +
                    slideInVertically(tween(320, delayMillis = 90, easing = FastOutSlowInEasing)) { it / 30 })
                    .togetherWith(fadeOut(tween(90, easing = FastOutLinearInEasing)))
                    .using(SizeTransform(clip = false))
            },
            label = "homeHeader",
        ) { k ->
            val h = byKey[k] ?: info
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Bottom) {
                // (the name stays clear of the picture on the right: the logo's width at most)
                // (the current card's logo is the one that glides to the title page's top when it opens, and
                // back: hidden while it lands here again)
                val current = k == info.key
                TitleLogo(
                    h.video, ar,
                    Modifier.widthIn(max = 400.dp).graphicsLayer { alpha = if (current) PageMove.homeLogoAlpha() else 1f },
                    text = h.titleText, height = 88.dp, maxWidth = 400.dp, spot = if (current) PageMove.homeLogo else null,
                )
                Spacer(Modifier.height(12.dp))
                // the words under the logo (back from the title's page, they come down from where its words were)
                Column(Modifier.fillMaxWidth().arrive(PageMove.Stage.HEADER, words = if (current) PageMove.homeText else null)) {
                    if (h.badge != null || h.line != null) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            h.badge?.let {
                                Text(
                                    it, color = Color.Black, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                                    modifier = Modifier.background(Color.White, Ui.ShapeS).padding(horizontal = 8.dp, vertical = 3.dp),
                                )
                                Spacer(Modifier.width(10.dp))
                            }
                            h.line?.let {
                                Text(it, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                    h.video?.let { MetaLine(it, year = h.year, kind = true) }
                    Spacer(Modifier.height(8.dp))
                    val story = storyOf(h.video, h.isShow, ar, ready = h.resolved)
                    Text(
                        story, style = MaterialTheme.typography.bodyLarge.copy(fontSize = 16.sp, lineHeight = 22.sp).linesFor(story),
                        minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth(0.52f),
                    )
                }
            }
        }
    }
}

/**
 * A title's story: Cinemana's, else (once its full details are known: [ready]) TMDB's, in Arabic with
 * Arabic titles when TMDB has it. Empty while there's none.
 */
@Composable
fun storyOf(video: Video?, isShow: Boolean, ar: Boolean, ready: Boolean = true): String {
    val own = video?.description(ar).orEmpty()
    val backdrops = CinemaApp.instance.repo.backdrops
    val story by com.cinematv.app.ui.components.produceKeyedState(own.ifBlank { video?.let { backdrops.extras.cachedStory(it, ar) }.orEmpty() }, video?.id, own, ready, ar) {
        if (value.isBlank() && ready && video != null) value = backdrops.extras.story(video, isShow, ar).orEmpty()
    }
    return com.cinematv.app.ui.Labels.own(own.ifBlank { story })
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
    handle: TvRowHandle,
    onFocus: (Video) -> Unit,
    onClick: (Video) -> Unit,
) {
    val more by vm.more.collectAsStateWithLifecycle()
    val extra = more[vm.moreKey(row)]
    val items = remember(row.items, extra?.items) { if (extra == null) row.items else row.items + extra.items }
    MediaRow(
        if (row.wide) t("Featured") else if (row.builtin) t(row.title) else row.title,
        items, ar, onFocus = onFocus, onClick = onClick,
        focusKeyPrefix = "home|row:${row.title}", home = true, handle = handle,
        complete = !vm.pages(row) || extra?.complete == true,
        onNearEnd = { vm.loadMore(row) },
    )
}

/**
 * A Recently watched card: when Continue watching has this show's next episode waiting (UP NEXT, or a
 * NEW EPISODE / NEW SEASON in [alerts]), the card stands for that episode ("UP NEXT · S2 · E1" at the
 * top), since opening the show goes on with it. (Second: whether it does.) The same episode as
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
        progress.values.filter { it.seriesId == w.showId && it.standsForShow() }.sortedByDescending { it.updatedAt })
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

/** The top of Home's height: about half the screen. */
@Composable
internal fun homeHeaderHeight(): Dp = (LocalConfiguration.current.screenHeightDp.dp * 0.51f).coerceIn(220.dp, 340.dp)

/** A card reached within this long of the last one (ms) is part of a run along the row: Home's top swaps at once. */
private const val HEADER_QUICK_MS = 220L

/**
 * A title's details on one line: ★ rating, year, (Movie / Series), length (a movie), age rating, genres.
 * [year]: the year to show instead of the title's own (the episode's or season's, when a card is about one).
 * [more]: one more detail at the end (a show's seasons and episodes). [kind]: says Movie or Series —
 * only at the top of Home, where the rows mix both (a title's own page makes it plain).
 */
@Composable
fun MetaLine(video: Video, year: String? = null, more: String? = null, kind: Boolean = false) {
    val parts = buildList {
        (year?.takeIf { it.isNotBlank() && it != "0" } ?: video.year?.takeIf { it.isNotBlank() && it != "0" })?.let { add(it) }
        // (then two genres when there's one more detail, so the line fits)
        if (kind) add(if (video.isSeries || video.isEpisode) t("Series") else t("Movie"))
        if (!video.isSeries && !video.isEpisode) video.durationSeconds.takeIf { it > 0 }?.let { add(com.cinematv.app.ui.Labels.length(it)) }
        video.ageRating?.let { add(it) }
        addAll(video.displayGenres.take(if (more == null) 3 else 2))
        more?.let { add(it) }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        video.stars?.toDoubleOrNull()?.takeIf { it > 0 }?.let {
            Text(com.cinematv.app.ui.Labels.stars(it), color = C.Gold, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            Spacer(Modifier.width(14.dp))
        }
        Text(
            parts.joinToString(com.cinematv.app.ui.Labels.SEP), style = MaterialTheme.typography.bodyMedium.copy(color = C.Text),
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Continue watching: cards the same size as every card, each with one line under it (the episode's
 * number and name; a film: its name). An episode shows its own picture, a film (or an episode without
 * a picture of its own) its title's wide card; either way the title's logo (else its name) sits small
 * in the top corner, what the card is (UP NEXT, NEW EPISODE…) in the other one, and at the bottom a
 * short bar with the time left beside it (one not started yet: its length).
 */
@Composable
fun ContinueRow(
    items: List<ProgressEntry>,
    badges: Map<String, String> = emptyMap(),
    ar: Boolean = false,
    handle: TvRowHandle? = null,
    onFocus: (ProgressEntry, String?, String?) -> Unit = { _, _, _ -> },     // the card, its badge, its line for the top
    onClick: (ProgressEntry) -> Unit,
) {
    val mem = rememberFocusMemory("row:home|continue")
    val unique = remember(items) { items.distinctBy { it.videoId } }
    val app = CinemaApp.instance
    // resting on a card gets what it plays ready (its files, subtitles, the connection): OK starts at once
    val scope = rememberCoroutineScope()
    var warming by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    // the titles' pictures and logos get ready (the episodes' cards show their show's logo)
    LaunchedEffect(unique) {
        PosterWarmer.warm(unique.map { app.repo.catalog.cachedInfo(it.seriesId ?: it.videoId) ?: videoFromProgress(it) }, cardLogos = true)
    }
    Column(Modifier.fillMaxWidth().padding(bottom = Ui.RowSpace)) {
        RowTitle(t("Continue watching"))
        // a Home row: goes round, Back returns to the first card
        TvRow(unique, key = { it.videoId }, frame = CardFrames.Wide, memory = mem, home = true, handle = handle) { e, _, slot ->
            val badge = badges[e.videoId] ?: if (e.upNext) t("UP NEXT") else null
            // the episode's picture, name and length when known (TVmaze / TMDB)
            // (lookedUp: whether its picture is known by now; until then the card waits for it rather than
            // showing the show's card and swapping it)
            var lookedUp by remember(e.videoId) { mutableStateOf(e.seriesId == null || app.repo.episodeLooks.stillKnown(e.videoId)) }
            val look by com.cinematv.app.ui.components.produceKeyedState(app.repo.episodeLooks.cachedEpisodeLook(e.videoId, ar), e.videoId, ar) {
                if (e.seriesId != null && !app.repo.episodeLooks.episodeLookChecked(e.videoId, ar)) {
                    // a look kept from the last start shows at once, and is checked again a moment later, once
                    // Home's own pictures have had their turn
                    if (value.name != null && app.repo.episodeLooks.stillKnown(e.videoId)) delay(4_000)
                    attempt { app.repo.episodeLooks.episodeLook(e.seriesId, e.videoId, ar) }.getOrNull()?.let { value = it }
                }
                lookedUp = true
            }
            val name = look.name
            val L = com.cinematv.app.ui.Labels
            val episodic = badges[e.videoId] != null || e.upNext || (e.seriesId != null && e.season > 0)
            val sid = e.seriesId ?: e.videoId
            val show = remember(sid) { app.repo.catalog.cachedInfo(sid) ?: videoFromProgress(e) }
            // The one line under the card: the episode's number and name (a film: its name).
            val line = if (episodic) L.episode(e.season, e.episode) + (name?.let { L.SEP + it } ?: "") else cardName(show, ar)
            // At the bottom: a started one has its short bar and the time left beside it; one not started
            // (up next, a new episode, or rewound to its start) just its length.
            val started = e.isInProgress && !e.upNext && badges[e.videoId] == null
            val length = (if (episodic) look.seconds else null) ?: e.durationMs.takeIf { it > 0 }?.div(1000)
            val time = if (started) L.minutesLeft(e) else length?.let { L.length(it) }
            BannerCard(
                show, ar, progress = if (started) e.fraction else 0f,
                // an episode: its own picture, with its show's logo small in the top corner
                art = if (e.seriesId != null) ({ EpisodeArt(look.still, show, ar, known = lookedUp) }) else null,
                badge = badge,
                time = time,
                line = line,
                titleTop = true,
                focusKey = "home|continue/$slot",
                // the top of Home: the episode and how much is left
                onFocus = {
                    onFocus(e, badge, if (episodic) (if (started) line + L.SEP + L.minutesLeft(e) else line) else (if (started) L.minutesLeft(e) else null))
                    warming?.cancel()
                    warming = scope.launch { delay(600); com.cinematv.app.player.PlayWarmer.warm(e.videoId) }
                },
                onMenu = { QuickOptions.forContinue(e) },
                onClick = { onClick(e) },
            )
        }
    }
}

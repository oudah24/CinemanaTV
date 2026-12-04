@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.cinematv.app.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.togetherWith
import kotlinx.coroutines.delay
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.draw.clipToBounds
import kotlinx.coroutines.launch
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.cinematv.app.data.model.UserListKind
import com.cinematv.app.data.model.Video
import com.cinematv.app.data.repo.ProgressEntry
import com.cinematv.app.ui.components.*
import com.cinematv.app.ui.theme.C
import com.cinematv.app.ui.theme.Ui
import androidx.compose.ui.focus.focusRestorer
import com.cinematv.app.player.Start
import com.cinematv.app.ui.t

@Composable
fun DetailsScreen(
    id: String,
    lastHint: String? = null,
    autoPlay: Boolean = false,
    play: (String, Long) -> Unit,
    openDetails: (String) -> Unit,
    openPerson: (String, String) -> Unit,
    back: () -> Unit,
) {
    val vm: DetailsViewModel = viewModel(key = "details_$id") { DetailsViewModel(id, lastHint) }
    val screen = "details/$id"
    val appState: AppStateViewModel = viewModel()
    val state by vm.state.collectAsStateWithLifecycle()
    val progress by appState.progress.collectAsStateWithLifecycle()
    val settings by appState.settings.collectAsStateWithLifecycle()
    val pickedSeason by vm.selectedSeason.collectAsStateWithLifecycle()
    val similar by vm.similar.collectAsStateWithLifecycle()
    val ar = settings.preferArabicTitles

    when (val st = state) {
        is Load.Loading -> DetailsSkeleton()
        is Load.Err -> ErrorState(st.message) { vm.load() }
        is Load.Ok -> {
            val d = st.data
            val v = d.video
            val playFocus = remember { FocusRequester() }

            val hintId = d.lastHint
            val target: Video = remember(d, progress) {
                nextUp(v, d.episodes, progress, { it.id == hintId || d.isWatched(it, progress) }, d.focusEpisodeId)
            }
            // "Play" only points at an episode once we know what was watched (never the wrong one).
            val ready = d.complete && (d.episodes.isEmpty() || d.watchedLoaded || d.focusEpisodeId != null ||
                hintId != null || d.episodes.any { progress[it.id]?.isInProgress == true })
            val targetProgress = progress[target.id]
            val seasons = remember(d.episodes) { d.episodes.map { it.seasonNo }.distinct().sorted() }
            // until a season is picked, show the one holding the episode "Play" points at
            val season = if (pickedSeason >= 0) pickedSeason else target.seasonNo
            // open on the season of the episode we're pointing at
            LaunchedEffect(target.id, ready) { if (ready && (v.isSeries || d.episodes.isNotEmpty())) vm.selectedSeason.value = target.seasonNo }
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

            Box(Modifier.fillMaxSize().background(C.Bg)) {
                AsyncImage(
                    model = v.poster, contentDescription = null, contentScale = ContentScale.Crop,
                    modifier = Modifier.align(Alignment.TopEnd).fillMaxWidth(0.68f).fillMaxHeight(0.88f),
                )
                Box(Modifier.align(Alignment.TopEnd).fillMaxWidth(0.68f).fillMaxHeight(0.88f)
                    .background(startToEndGradient(listOf(C.Bg, C.Bg.copy(alpha = 0.5f), Color.Transparent))))
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.40f to Color.Transparent, 0.80f to C.Bg)))

                Column(Modifier.fillMaxSize().padding(top = Ui.EdgeTop, bottom = 16.dp)) {
                    // ---------- text (animates between full and compact) ----------
                    AnimatedContent(
                        targetState = lower,
                        transitionSpec = { fadeIn(tween(240)) togetherWith fadeOut(tween(160)) },
                        modifier = Modifier.padding(horizontal = Ui.Edge),
                        label = "detailsHeader",
                    ) { compact ->
                        Column(Modifier.fillMaxWidth(0.58f)) {
                            Text(
                                v.title(ar),
                                style = if (compact) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.displaySmall,
                                maxLines = if (compact) 1 else 2, overflow = TextOverflow.Ellipsis,
                            )
                            if (!compact) {
                                val other = v.title(!ar)
                                if (other.isNotBlank() && other != v.title(ar))
                                    Text(other, style = MaterialTheme.typography.titleMedium.copy(color = C.TextDim), maxLines = 1)
                            }
                            Spacer(Modifier.height(8.dp))
                            MetaLine(v)
                            if (!compact) {
                                if (d.episodes.isNotEmpty())
                                    Text("${seasons.size} " + t(if (seasons.size == 1) "season" else "seasons") + " · ${d.episodes.size} " + t("episodes"),
                                        style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 6.dp))
                                Spacer(Modifier.height(12.dp))
                                Text(v.description(ar), style = MaterialTheme.typography.bodyLarge, maxLines = 4, overflow = TextOverflow.Ellipsis)
                                if (v.actors.isNotEmpty()) {
                                    Spacer(Modifier.height(8.dp))
                                    Text(t("Starring") + ": " + v.actors.take(5).joinToString(", "), style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(18.dp))

                    val lowerState = rememberLazyListState()
                    val scope = rememberCoroutineScope()
                    // ---------- buttons (always present, never wrap) ----------
                    val isEp = d.episodes.isNotEmpty() && target.id != v.id
                    val epLabel = "\u2066S${target.seasonNo}:E${target.episodeNo}\u2069"
                    val playLabel = when {
                        !ready -> t("Loading…")
                        targetProgress?.isInProgress == true && isEp -> t("Resume") + " $epLabel"
                        targetProgress?.isInProgress == true -> t("Resume")
                        isEp -> t("Play") + " $epLabel"
                        else -> t("Play")
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = Ui.Edge).onFocusChanged {
                            if (it.hasFocus) { lower = false; scope.launch { runCatching { lowerState.scrollToItem(0) } } }
                        },
                    ) {
                        TvButton(playLabel, Icons.Default.PlayArrow, Modifier.focusRequester(playFocus), primary = true) {
                            if (ready) play(target.id, Start.RESUME)   // the page itself offers Resume / Start over
                        }
                        if (ready && targetProgress?.isInProgress == true)
                            TvButton(t("Start over"), Icons.Default.Replay) { play(target.id, 0) }
                        TvButton(if (d.inMyList) t("In My List") else t("My List"), if (d.inMyList) Icons.Default.Check else Icons.Default.Add) {
                            vm.toggle(UserListKind.WATCH_LATER)
                        }
                        TvButton(t("Favourite"), if (d.favorite) Icons.Default.Favorite else Icons.Outlined.FavoriteBorder) {
                            vm.toggle(UserListKind.FAVORITES)
                        }
                        if (ready && targetProgress?.isInProgress == true) {
                            Box(Modifier.width(160.dp)) { ProgressStrip(targetProgress.fraction) }
                        }
                    }

                    // ---------- lower area: episodes, cast, more like this ----------
                    val cast = remember(v) { v.cast.filter { !it.id.isNullOrBlank() }.take(15) }
                    val defaultSpec = androidx.compose.foundation.gestures.LocalBringIntoViewSpec.current
                    Spacer(Modifier.height(16.dp))
                    CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides NoNudge) {
                    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                    // Each section is as tall as its content, with the same gap as rows on Home; the
                    // highlighted one slides to the top of this area (room at the end lets the last one too).
                    val pageH = (maxHeight - 46.dp).coerceAtLeast(0.dp)
                    val sectionModifier: (Int) -> Modifier = { index ->
                        Modifier.padding(bottom = Ui.RowSpace).onFocusChanged { f ->
                            if (f.hasFocus) scope.launch { runCatching { lowerState.animateScrollToItem(index) } }
                        }
                    }
                    LazyColumn(
                        state = lowerState,
                        modifier = Modifier.fillMaxSize().clipToBounds().onFocusChanged { if (it.hasFocus) lower = true },
                        contentPadding = PaddingValues(bottom = pageH * 0.6f),
                        verticalArrangement = Arrangement.spacedBy(0.dp),
                    ) {
                        var section = if (d.complete) 0 else 1
                        if (!d.complete) item(key = "skeleton") {
                            Row(Modifier.padding(start = Ui.Edge, top = 14.dp), horizontalArrangement = Arrangement.spacedBy(Ui.Gap)) {
                                repeat(5) { Skeleton(Modifier.width(Ui.Wide).aspectRatio(16f / 9f)) }
                            }
                        }
                        if (d.episodes.isNotEmpty()) { val idx = section++; item(key = "episodes") {
                            CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides defaultSpec) {
                            Column(sectionModifier(idx)) {
                                // which season this row shows (the season tabs are under the episodes)
                                SectionLabel(if (seasons.size > 1) (if (season == 0) t("Specials") else t("Season") + " \u2066$season\u2069") else t("Episodes"))
                                val eps = remember(d.episodes, season) { d.episodes.filter { it.seasonNo == season }.distinctBy { it.id } }
                                // Pictures: the episode's TVmaze still, else its own Cinemana picture, else a numbered
                                // tile (Cinemana often gives every episode the show's picture).
                                val shared = remember(d.episodes, v) { com.cinematv.app.data.repo.sharedPictures(v, d.episodes) }
                                val startIndex = eps.indexOfFirst { it.id == target.id }.coerceAtLeast(0)
                                val rowState = rememberLazyListState(initialFirstVisibleItemIndex = startIndex)
                                // ▶ on a season's last episode moves on to the next season's first one (◀ on the first
                                // goes back to the previous season's last); the highlight follows.
                                val epMem = rememberFocusMemory("$screen|eps")
                                var crossTo by remember { mutableStateOf<String?>(null) }
                                fun cross(dir: Int): Boolean {
                                    val i = seasons.indexOf(season) + dir
                                    if (i !in seasons.indices) return false
                                    val next = seasons[i]
                                    val list = d.episodes.filter { it.seasonNo == next }.distinctBy { it.id }
                                    val to = (if (dir > 0) list.firstOrNull() else list.lastOrNull()) ?: return false
                                    crossTo = to.id
                                    vm.selectedSeason.value = next
                                    return true
                                }
                                LaunchedEffect(crossTo, eps) {
                                    val id = crossTo ?: return@LaunchedEffect
                                    val idx = eps.indexOfFirst { it.id == id }
                                    if (idx < 0) return@LaunchedEffect           // the new season isn't shown yet
                                    runCatching { rowState.scrollToItem(idx) }
                                    epMem.last = id
                                    repeat(12) { delay(40); if (epMem.requestLast()) { crossTo = null; return@LaunchedEffect } }
                                    crossTo = null
                                }
                                val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
                                val forwardKey = if (rtl) android.view.KeyEvent.KEYCODE_DPAD_LEFT else android.view.KeyEvent.KEYCODE_DPAD_RIGHT
                                val backKey = if (rtl) android.view.KeyEvent.KEYCODE_DPAD_RIGHT else android.view.KeyEvent.KEYCODE_DPAD_LEFT
                                // once we know which episode is next, bring it into view
                                LaunchedEffect(ready, target.id, season) {
                                    if (crossTo == null && ready && !FocusRestore.pendingFor(screen)) {
                                        val i = eps.indexOfFirst { it.id == target.id }
                                        if (i >= 0) runCatching { rowState.scrollToItem(i) }
                                    }
                                }
                                // Entering the row lands on the card you left, else on the episode "Play" points at.
                                LazyRow(
                                    state = rowState,
                                    modifier = Modifier.enterRemembered(epMem) { target.id },
                                    contentPadding = PaddingValues(horizontal = Ui.Edge, vertical = 14.dp),
                                    horizontalArrangement = Arrangement.spacedBy(Ui.Gap),
                                ) {
                                    itemsIndexed(eps, key = { _, e -> e.id }) { epIndex, ep ->
                                        val p = progress[ep.id]?.takeIf { !it.upNext }
                                        // same rule everywhere: in progress → not watched; finished → watched; else history
                                        val watched = d.isWatched(ep, progress)
                                        val epTitle = com.cinematv.app.data.repo.episodeName(
                                            ep.title(ar).takeIf { t -> t != v.title(ar) }, d.extras.names[ep.id], ar,
                                        ).orEmpty()
                                        val inProgress = p?.isInProgress == true
                                        val picture = com.cinematv.app.data.repo.episodePicture(ep, d.extras.images[ep.id], shared)
                                        WideCard(
                                            art = if (picture != null) null else ({ EpisodeTile(ep.episodeNo, dimmed = watched, big = true) }),
                                            tile = { EpisodeTile(ep.episodeNo, dimmed = watched, big = true) },
                                            scrollTitle = true,
                                            title = ("\u2066E${ep.episodeNo}\u2069  $epTitle").trim(),
                                            // watched shows once: the ✓ badge and a full bar (no third "Watched" line)
                                            subtitle = when {
                                                inProgress -> "${((p!!.durationMs - p.positionMs) / 60_000).coerceAtLeast(1)}" + t("m left")
                                                else -> ep.durationSeconds.takeIf { it > 0 }?.let { "${it / 60} " + t("min") } ?: " "
                                            },
                                            image = picture,
                                            modifier = Modifier.memorized(epMem, ep.id).onPreviewKeyEvent { e ->
                                                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                                when {
                                                    e.nativeKeyEvent.keyCode == forwardKey && epIndex == eps.lastIndex -> { cross(1); true }
                                                    e.nativeKeyEvent.keyCode == backKey && epIndex == 0 -> { cross(-1); true }
                                                    else -> false
                                                }
                                            },
                                            progress = when {
                                                inProgress -> p!!.fraction
                                                watched -> 1f
                                                else -> 0f
                                            },
                                            focusKey = "$screen|ep/${ep.id}",
                                            badge = when {
                                                ready && ep.id == target.id && inProgress -> t("CONTINUE WATCHING")
                                                ready && ep.id == target.id && !watched -> t("UP NEXT")
                                                watched -> "✓ " + t("WATCHED")
                                                else -> null
                                            },
                                            // started episodes ask "Resume or start over?"
                                            onClick = { play(ep.id, Start.ASK) },
                                        )
                                    }
                                }
                                // season tabs, one step down from the episodes
                                if (seasons.size > 1) {
                                    val seasonMem = rememberFocusMemory("$screen|seasons")
                                    LaunchedEffect(season) { seasonMem.last = season }   // entering lands on the season shown
                                    LazyRow(
                                        modifier = Modifier.enterRemembered(seasonMem) { season },
                                        contentPadding = PaddingValues(horizontal = Ui.Edge, vertical = 4.dp),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        items(seasons) { s ->
                                            Chip(
                                                if (s == 0) t("Specials") else t("Season") + " \u2066$s\u2069", s == season,
                                                Modifier.memorized(seasonMem, s),
                                            ) { vm.selectedSeason.value = s }
                                        }
                                    }
                                }
                            }
                            }
                        } }
                        if (cast.isNotEmpty()) { val idx = section++; item(key = "cast") {
                            CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides defaultSpec) {
                            Column(sectionModifier(idx)) {
                                SectionLabel(t("Cast & crew"))
                                val castMem = rememberFocusMemory("$screen|cast")
                                LazyRow(
                                    modifier = Modifier.enterRemembered(castMem) { cast.firstOrNull()?.let { (it.id ?: "") + it.name + it.role } },
                                    contentPadding = PaddingValues(horizontal = Ui.Edge, vertical = 12.dp),
                                    horizontalArrangement = Arrangement.spacedBy(Ui.Gap),
                                ) {
                                    itemsIndexed(cast, key = { _, it -> (it.id ?: "") + it.name + it.role }) { i, person ->
                                        PersonCard(
                                            person, focusKey = "$screen|cast/${person.id}",
                                            modifier = Modifier.memorized(castMem, (person.id ?: "") + person.name + person.role),
                                        ) { openPerson(person.id!!, person.name) }
                                    }
                                }
                            }
                            }
                        } }
                        if (similar.isNotEmpty()) { val idx = section++; item(key = "similar") {
                            CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides defaultSpec) {
                            Box(sectionModifier(idx)) {
                                MediaRow(
                                    t("More like this"), similar, ar, { progress[it]?.takeIf { p -> p.isInProgress }?.fraction },
                                    onFocus = {}, onClick = { openDetails(it.id) }, focusKeyPrefix = "$screen|similar",
                                )
                            }
                            }
                        } }
                    }
                    }
                    }
                }
            }
        }
    }
}

private object NoNudge : androidx.compose.foundation.gestures.BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = 0f
}

/** Placeholder while a show page loads for the first time. */
@Composable
private fun DetailsSkeleton() {
    Column(Modifier.fillMaxSize().background(C.Bg).padding(start = Ui.Edge, top = 48.dp)) {
        Skeleton(Modifier.width(420.dp).height(44.dp), 8.dp)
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
        Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            repeat(5) { Skeleton(Modifier.width(Ui.Wide).aspectRatio(16f / 9f)) }
        }
    }
}

@Composable
private fun SectionLabel(text: String) = RowTitle(text)

/**
 * Picks the episode "Play" should start (Netflix-style next-up logic):
 * a specifically opened episode → the most recent unfinished one on this TV →
 * the one after the furthest watched (TV or server history) → episode 1.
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
    local.filter { it.second.isInProgress }.maxByOrNull { it.second.updatedAt }?.let { return it.first }
    val lastWatchedIndex = episodes.indexOfLast { e -> isWatched(e) }
    if (lastWatchedIndex >= 0) return episodes.getOrNull(lastWatchedIndex + 1) ?: episodes[lastWatchedIndex]
    return episodes.first()
}

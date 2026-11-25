package com.cinematv.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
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

@Composable
fun DetailsScreen(
    id: String,
    play: (String, Long) -> Unit,
    openDetails: (String) -> Unit,
    back: () -> Unit,
) {
    val vm: DetailsViewModel = viewModel(key = "details_$id") { DetailsViewModel(id) }
    val appState: AppStateViewModel = viewModel()
    val state by vm.state.collectAsStateWithLifecycle()
    val progress by appState.progress.collectAsStateWithLifecycle()
    val settings by appState.settings.collectAsStateWithLifecycle()
    val season by vm.selectedSeason.collectAsStateWithLifecycle()
    val ar = settings.preferArabicTitles

    when (val st = state) {
        is Load.Loading -> Loading()
        is Load.Err -> ErrorState(st.message) { vm.load() }
        is Load.Ok -> {
            val d = st.data
            val v = d.video
            val playFocus = remember { FocusRequester() }
            val scroll = rememberScrollState()
            val scope = rememberCoroutineScope()
            // Focus Play, then force the page back to the very top (focusing can nudge it down).
            LaunchedEffect(Unit) {
                kotlinx.coroutines.delay(80); runCatching { playFocus.requestFocus() }
                kotlinx.coroutines.delay(250); scroll.scrollTo(0)
            }

            val target: Video = remember(d, progress) { nextUp(v, d.episodes, progress, { d.isWatchedOnServer(it) }, d.focusEpisodeId) }
            val targetProgress = progress[target.id]
            val seasons = remember(d.episodes) { d.episodes.map { it.seasonNo }.distinct().sorted() }
            // open on the season of the episode we're pointing at
            LaunchedEffect(target.id) { if (v.isSeries || d.episodes.isNotEmpty()) vm.selectedSeason.value = target.seasonNo }

            var shown by remember { mutableStateOf(false) }
            LaunchedEffect(Unit) { shown = true }

            Box(Modifier.fillMaxSize().background(C.Bg)) {
                AsyncImage(
                    model = v.poster, contentDescription = null, contentScale = ContentScale.Crop,
                    modifier = Modifier.align(Alignment.TopEnd).fillMaxWidth(0.6f).fillMaxHeight(0.85f),
                )
                Box(Modifier.align(Alignment.TopEnd).fillMaxWidth(0.6f).fillMaxHeight(0.85f)
                    .background(Brush.horizontalGradient(listOf(C.Bg, C.Bg.copy(alpha = 0.55f), Color.Transparent))))
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.45f to Color.Transparent, 0.85f to C.Bg)))

                AnimatedVisibility(
                    shown,
                    enter = fadeIn(tween(350)) + slideInVertically(tween(350)) { it / 14 },
                ) {
                    Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(top = 56.dp, bottom = 48.dp)) {
                        Column(Modifier.padding(horizontal = 64.dp).fillMaxWidth(0.55f)) {
                            Text(v.title(ar), style = MaterialTheme.typography.displaySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            val other = v.title(!ar)
                            if (other.isNotBlank() && other != v.title(ar)) Text(other, style = MaterialTheme.typography.titleMedium.copy(color = C.TextDim))
                            Spacer(Modifier.height(12.dp))
                            MetaLine(v)
                            if (d.episodes.isNotEmpty())
                                Text("${seasons.size} season${if (seasons.size == 1) "" else "s"} · ${d.episodes.size} episodes",
                                    style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 6.dp))
                            Spacer(Modifier.height(14.dp))
                            Text(v.description(ar), style = MaterialTheme.typography.bodyLarge, maxLines = 5, overflow = TextOverflow.Ellipsis)
                            if (v.actors.isNotEmpty()) {
                                Spacer(Modifier.height(10.dp))
                                Text("Starring: " + v.actors.take(5).joinToString(", "), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Spacer(Modifier.height(24.dp))

                            val isEp = d.episodes.isNotEmpty() && target.id != v.id
                            val epLabel = "S${target.seasonNo}:E${target.episodeNo}"
                            val playLabel = when {
                                targetProgress?.isInProgress == true && isEp -> "Resume $epLabel"
                                targetProgress?.isInProgress == true -> "Resume"
                                isEp -> "Play $epLabel"
                                else -> "Play"
                            }
                            // Whenever the buttons get focus, show the whole top of the page (title, info).
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                                modifier = Modifier.onFocusChanged { if (it.hasFocus) scope.launch { scroll.animateScrollTo(0) } },
                            ) {
                                TvButton(playLabel, Icons.Default.PlayArrow, Modifier.focusRequester(playFocus), primary = true) {
                                    play(target.id, -1)
                                }
                                if (targetProgress?.isInProgress == true)
                                    TvButton("Start over", Icons.Default.Replay) { play(target.id, 0) }
                                TvButton(if (d.inMyList) "In My List" else "My List", if (d.inMyList) Icons.Default.Check else Icons.Default.Add) {
                                    vm.toggle(UserListKind.WATCH_LATER)
                                }
                                TvButton("Favourite", if (d.favorite) Icons.Default.Favorite else Icons.Outlined.FavoriteBorder) {
                                    vm.toggle(UserListKind.FAVORITES)
                                }
                            }
                            if (targetProgress?.isInProgress == true) {
                                Spacer(Modifier.height(14.dp))
                                Box(Modifier.width(320.dp)) { ProgressStrip(targetProgress.fraction) }
                            }
                        }

                        if (d.episodes.isNotEmpty()) {
                            Spacer(Modifier.height(36.dp))
                            if (seasons.size > 1) {
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = 64.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    items(seasons) { s ->
                                        Chip(if (s == 0) "Specials" else "Season $s", s == season) { vm.selectedSeason.value = s }
                                    }
                                }
                                Spacer(Modifier.height(14.dp))
                            } else {
                                Text("Episodes", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(start = 64.dp, bottom = 6.dp))
                            }
                            val eps = remember(d.episodes, season) { d.episodes.filter { it.seasonNo == season }.distinctBy { it.id } }
                            val startIndex = eps.indexOfFirst { it.id == target.id }.coerceAtLeast(0)
                            val rowState = rememberLazyListState(initialFirstVisibleItemIndex = startIndex)
                            LazyRow(
                                state = rowState,
                                contentPadding = PaddingValues(horizontal = 64.dp, vertical = 12.dp),
                                horizontalArrangement = Arrangement.spacedBy(18.dp),
                            ) {
                                items(eps, key = { it.id }) { ep ->
                                    val p = progress[ep.id]
                                    val watched = (p != null && p.fraction >= 0.93f) || (d.isWatchedOnServer(ep) && (p == null || !p.isInProgress))
                                    val epTitle = ep.title(ar).takeIf { t -> t != v.title(ar) }.orEmpty()
                                    WideCard(
                                        title = "E${ep.episodeNo}  $epTitle".trim(),
                                        subtitle = when {
                                            p?.isInProgress == true -> "${((p.durationMs - p.positionMs) / 60_000).coerceAtLeast(1)}m left"
                                            watched -> "Watched"
                                            else -> ep.durationSeconds.takeIf { it > 0 }?.let { "${it / 60} min" }
                                        },
                                        image = ep.thumb ?: v.thumb,
                                        progress = when {
                                            p?.isInProgress == true -> p.fraction
                                            watched -> 1f
                                            else -> 0f
                                        },
                                        badge = when {
                                            ep.id == target.id && !watched -> "UP NEXT"
                                            watched -> "✓ WATCHED"
                                            else -> null
                                        },
                                        onClick = { play(ep.id, -1) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Picks the episode "Play" should start (Netflix-style next-up logic):
 * a specifically opened episode → the most recent unfinished one on this TV →
 * the one after the furthest watched (TV or server history) → episode 1.
 */
fun nextUp(
    show: Video,
    episodes: List<Video>,
    progress: Map<String, ProgressEntry>,
    watchedOnServer: (Video) -> Boolean = { false },
    focusEpisodeId: String? = null,
): Video {
    if (episodes.isEmpty()) return show
    focusEpisodeId?.let { f -> episodes.firstOrNull { it.id == f }?.let { return it } }
    val local = episodes.mapNotNull { e -> progress[e.id]?.let { e to it } }
    local.filter { it.second.isInProgress }.maxByOrNull { it.second.updatedAt }?.let { return it.first }
    val lastWatchedIndex = episodes.indexOfLast { e ->
        watchedOnServer(e) || (progress[e.id]?.fraction ?: 0f) >= 0.93f
    }
    if (lastWatchedIndex >= 0) return episodes.getOrNull(lastWatchedIndex + 1) ?: episodes[lastWatchedIndex]
    return episodes.first()
}

package com.cinematv.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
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
            LaunchedEffect(Unit) { runCatching { playFocus.requestFocus() } }

            // What "Play" should start: for series, the most recently watched episode
            // that isn't finished, otherwise the next one after the last finished, otherwise E1.
            val target: Video = remember(d, progress) { nextUp(v, d.episodes, progress) }
            val targetProgress = progress[target.id]
            val seasons = remember(d.episodes) { d.episodes.map { it.seasonNo }.distinct().sorted() }

            Box(Modifier.fillMaxSize().background(C.Bg)) {
                AsyncImage(
                    model = v.poster, contentDescription = null, contentScale = ContentScale.Crop,
                    modifier = Modifier.align(Alignment.TopEnd).fillMaxWidth(0.6f).fillMaxHeight(0.85f),
                )
                Box(Modifier.align(Alignment.TopEnd).fillMaxWidth(0.6f).fillMaxHeight(0.85f)
                    .background(Brush.horizontalGradient(listOf(C.Bg, C.Bg.copy(alpha = 0.55f), Color.Transparent))))
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.45f to Color.Transparent, 0.85f to C.Bg)))

                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 56.dp, bottom = 48.dp)) {
                    Column(Modifier.padding(horizontal = 64.dp).fillMaxWidth(0.55f)) {
                        Text(v.title(ar), style = MaterialTheme.typography.displaySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        val other = v.title(!ar)
                        if (other.isNotBlank() && other != v.title(ar)) Text(other, style = MaterialTheme.typography.titleMedium.copy(color = C.TextDim))
                        Spacer(Modifier.height(12.dp))
                        MetaLine(v)
                        if (v.isSeries && d.episodes.isNotEmpty())
                            Text("${seasons.size} season${if (seasons.size == 1) "" else "s"} · ${d.episodes.size} episodes",
                                style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 6.dp))
                        Spacer(Modifier.height(14.dp))
                        Text(v.description(ar), style = MaterialTheme.typography.bodyLarge, maxLines = 5, overflow = TextOverflow.Ellipsis)
                        if (v.actors.isNotEmpty()) {
                            Spacer(Modifier.height(10.dp))
                            Text("Starring: " + v.actors.take(5).joinToString(", "), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Spacer(Modifier.height(24.dp))

                        val playLabel = when {
                            targetProgress?.isInProgress == true && v.isSeries -> "Resume S${target.seasonNo}:E${target.episodeNo}"
                            targetProgress?.isInProgress == true -> "Resume"
                            v.isSeries && target.id != v.id -> "Play S${target.seasonNo}:E${target.episodeNo}"
                            else -> "Play"
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            TvButton(playLabel, Icons.Default.PlayArrow, Modifier.focusRequester(playFocus), primary = true) {
                                play(target.id, -1)
                            }
                            if (targetProgress?.isInProgress == true)
                                TvButton("Start over", Icons.Default.Replay) { play(target.id, 0) }
                            TvButton(if (d.inMyList) "In My List" else "My List", if (d.inMyList) Icons.Default.Check else Icons.Default.Add) {
                                vm.toggle(UserListKind.WATCH_LATER)
                            }
                            TvButton(if (d.favorite) "Favourite" else "Favourite", if (d.favorite) Icons.Default.Favorite else Icons.Outlined.FavoriteBorder) {
                                vm.toggle(UserListKind.FAVORITES)
                            }
                        }
                        if (progress[target.id]?.isInProgress == true) {
                            Spacer(Modifier.height(14.dp))
                            Box(Modifier.width(320.dp)) { ProgressStrip(progress[target.id]!!.fraction) }
                        }
                    }

                    if (v.isSeries && d.episodes.isNotEmpty()) {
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
                        val eps = d.episodes.filter { it.seasonNo == season }.distinctBy { it.id }
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 64.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(18.dp),
                        ) {
                            items(eps, key = { it.id }) { ep ->
                                val p = progress[ep.id]
                                WideCard(
                                    title = "E${ep.episodeNo}  ${ep.title(ar).takeIf { t -> t != v.title(ar) }.orEmpty()}".trim(),
                                    subtitle = when {
                                        p == null -> ep.durationSeconds.takeIf { it > 0 }?.let { "${it / 60} min" }
                                        p.isInProgress -> "${((p.durationMs - p.positionMs) / 60_000).coerceAtLeast(1)}m left"
                                        p.fraction >= 0.93f -> "Watched"
                                        else -> null
                                    },
                                    image = ep.thumb ?: v.thumb,
                                    progress = p?.fraction ?: 0f,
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

/** Picks the episode "Play" should start (Netflix-style next-up logic). */
fun nextUp(show: Video, episodes: List<Video>, progress: Map<String, ProgressEntry>): Video {
    if (!show.isSeries || episodes.isEmpty()) return show
    val watched = episodes.mapNotNull { e -> progress[e.id]?.let { e to it } }
    val latest = watched.maxByOrNull { it.second.updatedAt } ?: return episodes.first()
    if (latest.second.isInProgress) return latest.first
    val idx = episodes.indexOfFirst { it.id == latest.first.id }
    return episodes.getOrNull(idx + 1) ?: latest.first
}

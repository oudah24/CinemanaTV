package com.cinematv.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.cinematv.app.data.model.Video
import com.cinematv.app.data.repo.ProgressEntry
import com.cinematv.app.ui.components.*
import com.cinematv.app.ui.theme.C

private val railItems = listOf(
    RailItem("search", "Search", Icons.Default.Search),
    RailItem("home", "Home", Icons.Default.Home),
    RailItem("movies", "Movies", Icons.Default.Movie),
    RailItem("series", "Series", Icons.Default.Tv),
    RailItem("mylist", "My List", Icons.Default.Bookmark),
    RailItem("favorites", "Favourites", Icons.Default.Favorite),
    RailItem("history", "History", Icons.Default.History),
    RailItem("settings", "Account & Settings", Icons.Default.ManageAccounts),
)

@Composable
fun MainScreen(
    openDetails: (String) -> Unit,
    play: (String, Long) -> Unit,
    openGroup: (String, String) -> Unit,
    signIn: () -> Unit,
    signedOut: () -> Unit,
) {
    var section by rememberSaveable { mutableStateOf("home") }
    val appState: AppStateViewModel = viewModel()
    val session by appState.session.collectAsStateWithLifecycle()

    Box(Modifier.fillMaxSize().background(C.Bg)) {
        Box(Modifier.fillMaxSize().padding(start = 84.dp)) {
            Crossfade(section, label = "section") { s ->
                when (s) {
                    "home" -> HomeSection(appState, openDetails, play, openGroup)
                    "search" -> SearchSection(appState, openDetails)
                    "movies" -> BrowseSection("1", "Movies", appState, openDetails)
                    "series" -> BrowseSection("2", "Series", appState, openDetails)
                    "mylist" -> UserListSection(com.cinematv.app.data.model.UserListKind.WATCH_LATER, "My List", appState, openDetails, signIn)
                    "favorites" -> UserListSection(com.cinematv.app.data.model.UserListKind.FAVORITES, "Favourites", appState, openDetails, signIn)
                    "history" -> HistorySection(appState, openDetails, play, signIn)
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
                        Text("CINEMANA", color = C.Text, fontWeight = FontWeight.Black, fontSize = 16.sp)
                        Text(session?.displayName ?: "Guest", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                    }
                }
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
    openGroup: (String, String) -> Unit,
) {
    val vm: HomeViewModel = viewModel()
    val rows by vm.rows.collectAsStateWithLifecycle()
    val history by vm.history.collectAsStateWithLifecycle()
    val progress by appState.progress.collectAsStateWithLifecycle()
    val settings by appState.settings.collectAsStateWithLifecycle()
    val ar = settings.preferArabicTitles
    LaunchedEffect(settings.parentalLevel, settings.contentLang) { vm.onSettings(settings.parentalLevel + "|" + settings.contentLang) }

    when (val r = rows) {
        is Load.Loading -> Loading()
        is Load.Err -> ErrorState(r.message) { vm.load() }
        is Load.Ok -> {
            var hero by remember { mutableStateOf(r.data.firstOrNull()?.items?.firstOrNull()) }
            val playFocus = remember { FocusRequester() }
            LaunchedEffect(Unit) { vm.refreshHistory() }

            val continueWatching = remember(progress) {
                progress.values.filter { it.isInProgress }.sortedByDescending { it.updatedAt }.take(20)
            }
            val listState = rememberLazyListState()
            val scope = rememberCoroutineScope()
            // Netflix-style: once you move into the rows the big hero scrolls away and a slim header remains.
            val collapsed by remember { derivedStateOf { listState.firstVisibleItemIndex > 0 } }
            val backdropAlpha by animateFloatAsState(if (collapsed) 0.35f else 1f, label = "backdrop")
            val heroMin = LocalConfiguration.current.screenHeightDp.dp * 0.58f
            fun snapTo(index: Int) { scope.launch { runCatching { listState.animateScrollToItem(index) } } }

            // Start fully at the top (focusing Play used to nudge the list down a little).
            LaunchedEffect(Unit) {
                delay(60); runCatching { playFocus.requestFocus() }
                delay(250); runCatching { listState.scrollToItem(0) }
            }

            // Featured carousel: rotates through the banner titles while the hero has focus.
            val featured = remember(r.data) { r.data.firstOrNull { it.wide }?.items.orEmpty().distinctBy { it.id } }
            var heroFocused by remember { mutableStateOf(true) }
            var featuredIndex by remember { mutableIntStateOf(0) }
            LaunchedEffect(heroFocused, featured) {
                if (!heroFocused || featured.size < 2) return@LaunchedEffect
                if (hero?.id !in featured.map { it.id }) hero = featured[featuredIndex]
                while (true) {
                    delay(7_000)
                    featuredIndex = (featuredIndex + 1) % featured.size
                    hero = featured[featuredIndex]
                }
            }

            val cwIndex = 1
            val recentIndex = if (continueWatching.isNotEmpty()) 2 else 1
            val rowsBase = 1 + (if (continueWatching.isNotEmpty()) 1 else 0) + (if (history.isNotEmpty()) 1 else 0)

            Box(Modifier.fillMaxSize()) {
                HeroBackdrop(hero, Modifier.graphicsLayer { alpha = backdropAlpha })
                Column(Modifier.fillMaxSize()) {
                    AnimatedVisibility(collapsed, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
                        CompactHeader(hero, ar)
                    }
                    LazyColumn(Modifier.weight(1f), state = listState, contentPadding = PaddingValues(bottom = 40.dp)) {
                        item(key = "hero") {
                            HeroInfo(
                                hero, ar, progress[hero?.id],
                                Modifier.heightIn(min = heroMin).onFocusChanged {
                                    heroFocused = it.hasFocus
                                    if (it.hasFocus) snapTo(0)
                                },
                                playFocus,
                                onPlay = { v -> if (v.isSeries) openDetails(v.id) else play(v.id, -1) },
                                onInfo = { v -> openDetails(v.id) },
                                dots = if (featured.size > 1 && hero?.id in featured.map { it.id }) featured.size to featured.indexOfFirst { it.id == hero?.id } else null,
                            )
                        }
                        if (continueWatching.isNotEmpty()) item(key = "cw") {
                            Box(Modifier.onFocusChanged { if (it.hasFocus) snapTo(cwIndex) }) {
                                ContinueRow(continueWatching, onClick = { play(it.videoId, -1) })
                            }
                        }
                        if (history.isNotEmpty()) item(key = "recent") {
                            Box(Modifier.onFocusChanged { if (it.hasFocus) snapTo(recentIndex) }) {
                                MediaRow("Recently watched", history, ar, { progress[it]?.fraction },
                                    onFocus = { hero = it }, onClick = { openDetails(it.id) })
                            }
                        }
                        itemsIndexed(r.data, key = { i, _ -> "row_$i" }) { i, row ->
                            val seeAll: (@Composable () -> Unit)? =
                                if (row.pageable && row.id.isNotBlank()) ({ SeeAllCard { openGroup(row.id, row.title) } }) else null
                            Box(Modifier.onFocusChanged { if (it.hasFocus) snapTo(rowsBase + i) }) {
                                MediaRow(
                                    row.title, row.items, ar, { progress[it]?.fraction },
                                    onFocus = { hero = it }, onClick = { openDetails(it.id) },
                                    trailing = seeAll,
                                    wide = row.wide,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Slim header shown above the rows once the big hero has scrolled away. */
@Composable
fun CompactHeader(video: Video?, ar: Boolean) {
    Column(Modifier.fillMaxWidth().padding(start = 48.dp, end = 48.dp, top = 20.dp, bottom = 8.dp)) {
        if (video == null) return@Column
        Text(video.title(ar), style = MaterialTheme.typography.headlineSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(4.dp))
        MetaLine(video)
        Spacer(Modifier.height(4.dp))
        Text(
            video.description(ar), style = MaterialTheme.typography.bodyMedium,
            maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth(0.6f)
        )
    }
}

@Composable
fun HeroBackdrop(video: Video?, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize()) {
        Crossfade(video?.poster, label = "hero", modifier = Modifier.align(Alignment.TopEnd).fillMaxWidth(0.62f).fillMaxHeight(0.72f)) { url ->
            AsyncImage(model = url, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
        Box(
            Modifier.align(Alignment.TopEnd).fillMaxWidth(0.62f).fillMaxHeight(0.72f).background(
                Brush.horizontalGradient(listOf(C.Bg, C.Bg.copy(alpha = 0.6f), Color.Transparent))
            )
        )
        Box(
            Modifier.fillMaxWidth().fillMaxHeight(0.72f).background(
                Brush.verticalGradient(0.5f to Color.Transparent, 1f to C.Bg)
            )
        )
    }
}

@Composable
fun HeroInfo(
    video: Video?,
    ar: Boolean,
    progress: ProgressEntry?,
    modifier: Modifier,
    playFocus: FocusRequester,
    onPlay: (Video) -> Unit,
    onInfo: (Video) -> Unit,
    dots: Pair<Int, Int>? = null,
) {
    Column(modifier.fillMaxWidth().padding(start = 48.dp, top = 36.dp, end = 48.dp), verticalArrangement = Arrangement.Top) {
        if (video == null) return@Column
        Text(
            video.title(ar), style = MaterialTheme.typography.displaySmall,
            maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth(0.55f)
        )
        Spacer(Modifier.height(10.dp))
        MetaLine(video)
        Spacer(Modifier.height(10.dp))
        Text(
            video.description(ar), style = MaterialTheme.typography.bodyLarge,
            maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth(0.5f)
        )
        Spacer(Modifier.height(18.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            TvButton(
                if (progress?.isInProgress == true) "Resume" else "Play", Icons.Default.PlayArrow,
                Modifier.focusRequester(playFocus), primary = true,
            ) { onPlay(video) }
            TvButton("More info", Icons.Outlined.Info) { onInfo(video) }
        }
        if (dots != null) {
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                repeat(dots.first) { i ->
                    Box(
                        Modifier.height(4.dp).width(if (i == dots.second) 22.dp else 8.dp)
                            .background(if (i == dots.second) Color.White else Color.White.copy(alpha = 0.35f), RoundedCornerShape(2.dp))
                    )
                }
            }
        }
    }
}

@Composable
fun MetaLine(video: Video) {
    val parts = buildList {
        video.year?.takeIf { it.isNotBlank() && it != "0" }?.let { add(it) }
        if (video.isSeries) add("Series") else add("Movie")
        video.durationSeconds.takeIf { it > 0 }?.let { s -> add(if (s >= 3600) "${s / 3600}h ${(s % 3600) / 60}m" else "${s / 60}m") }
        video.rating?.takeIf { r -> r.any { it.isLetter() } }?.let { add(it) }
        addAll(video.genres.take(3))
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        video.stars?.toDoubleOrNull()?.takeIf { it > 0 }?.let {
            Text("★ ${"%.1f".format(it)}", color = C.Gold, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            Spacer(Modifier.width(14.dp))
        }
        Text(parts.joinToString("  •  "), style = MaterialTheme.typography.bodyMedium.copy(color = C.Text))
    }
}

@Composable
fun ContinueRow(items: List<ProgressEntry>, onClick: (ProgressEntry) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(bottom = 18.dp)) {
        Text("Continue watching", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(start = 48.dp, bottom = 10.dp))
        LazyRow(
            contentPadding = PaddingValues(horizontal = 48.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            items(items, key = { it.videoId }) { e ->
                val sub = when {
                    e.seriesId != null && e.season > 0 -> "S${e.season} · E${e.episode}  ·  ${remaining(e)}"
                    else -> remaining(e)
                }
                WideCard(e.title, sub, e.image, e.fraction, onClick = { onClick(e) })
            }
        }
    }
}

private fun remaining(e: ProgressEntry): String {
    val mins = ((e.durationMs - e.positionMs) / 60_000).coerceAtLeast(1)
    return "${mins}m left"
}

@Composable
fun SeeAllCard(onClick: () -> Unit) {
    Box(
        Modifier.width(150.dp).aspectRatio(2f / 3f).tvFocusable(onClick = onClick).background(C.SurfaceHi),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            androidx.compose.material3.Icon(Icons.AutoMirrored.Filled.ArrowForward, null, tint = Color.White, modifier = Modifier.size(36.dp))
            Spacer(Modifier.height(8.dp))
            Text("See all", style = MaterialTheme.typography.titleMedium)
        }
    }
}

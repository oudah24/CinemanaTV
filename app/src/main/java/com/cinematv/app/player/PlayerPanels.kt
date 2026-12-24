@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@file:kotlin.OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class, androidx.compose.animation.ExperimentalAnimationApi::class)

package com.cinematv.app.player

import com.cinematv.app.ui.t
import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cinematv.app.CinemaApp
import com.cinematv.app.data.repo.AppSettings
import com.cinematv.app.ui.components.*
import com.cinematv.app.ui.theme.Ui
import com.cinematv.app.ui.theme.C as Palette
import kotlinx.coroutines.delay
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import com.cinematv.app.ui.theme.Plex

@Composable
internal fun SubtitleOverlay(text: String, s: AppSettings, controls: Boolean, startPad: androidx.compose.ui.unit.Dp, endPad: androidx.compose.ui.unit.Dp, modifier: Modifier) {
    if (text.isBlank()) return
    val screenH = LocalConfiguration.current.screenHeightDp.dp
    val bottom = ((if (controls) CONTROLS_CLEAR else 40.dp) + screenH * s.subLift).coerceAtLeast(6.dp)
    val size = (24f * s.subtitleScale).sp
    Box(
        modifier.fillMaxWidth().padding(start = startPad, end = endPad, bottom = bottom),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Text(
            text,
            color = when (s.subColor) { "yellow" -> Color(0xFFFFE14D); "cyan" -> Color(0xFF7FE7FF); else -> Color.White },
            fontSize = size,
            lineHeight = size * s.subLineSpacing,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            // Plex, as everywhere; each line takes its own direction from its first letter: an Arabic line's full
            // stop or comma at its end (on the left), in an English page too, and an English line's "?" at its end
            // in an Arabic one (with the page's direction, they came out at the line's start)
            style = TextStyle(
                fontFamily = com.cinematv.app.ui.components.SubtitleChoices.fontFamily(s.subFont), textDirection = TextDirection.Content,
                shadow = Shadow(Color.Black, Offset(0f, 2f), if (s.subBgOpacity < 0.3f) 10f else 2f),
            ),
            modifier = Modifier
                .background(Color.Black.copy(alpha = s.subBgOpacity), RoundedCornerShape(6.dp))
                .padding(horizontal = 14.dp, vertical = 6.dp),
        )
    }
}

private fun step(v: Float, delta: Float, min: Float, max: Float): Float =
    (Math.round((v + delta) * 100f) / 100f).coerceIn(min, max)

/**
 * Subtitle style while watching: one row per setting, ◀ ▶ change the value, and the subtitles on
 * screen update live (a sample line shows if nothing is being said).
 */
@Composable
internal fun SubtitleStylePanel(s: AppSettings, delayMs: Long?, onTiming: (Int) -> Unit, update: ((AppSettings) -> AppSettings) -> Unit) {
    val first = remember { FocusRequester() }
    val ch = SubtitleChoices
    fun trap(firstRow: Boolean = false, lastRow: Boolean = false) = Modifier.focusProperties {
        if (firstRow) up = FocusRequester.Cancel
        if (lastRow) down = FocusRequester.Cancel
    }
    SidePanel(t("Subtitle style"), subtitle = t("◀ ▶ to change"), first = first) {
        // for this title only: subtitles that come too early or too late, half a second at a time
        if (delayMs != null) OptionRow(
            t("Timing"), Modifier.focusRequester(first).then(trap(firstRow = true)), icon = Icons.Default.Schedule,
            value = ch.timing(delayMs), values = ch.timings(), onAdjust = { d -> onTiming(d) },
        )
        OptionRow(
            t("Text size"), (if (delayMs == null) Modifier.focusRequester(first) else Modifier).then(trap(firstRow = delayMs == null)),
            icon = Icons.Default.FormatSize, value = ch.size(s.subtitleScale), values = ch.sizes(),
            onAdjust = { d -> update { it.copy(subtitleScale = step(it.subtitleScale, 0.05f * d, 0.5f, 1.4f)) } },
        )
        OptionRow(
            t("Background"), trap(), icon = Icons.Default.CropSquare, value = ch.background(s.subBgOpacity), values = ch.backgrounds(),
            onAdjust = { d -> update { it.copy(subBgOpacity = step(it.subBgOpacity, 0.1f * d, 0f, 1f)) } },
        )
        OptionRow(
            t("Line spacing"), trap(), icon = Icons.Default.FormatLineSpacing, value = ch.spacing(s.subLineSpacing), values = ch.spacings(),
            onAdjust = { d -> update { it.copy(subLineSpacing = step(it.subLineSpacing, 0.05f * d, 0.9f, 2.0f)) } },
        )
        OptionRow(
            t("Position"), trap(), icon = Icons.Default.VerticalAlignBottom, value = ch.position(s.subLift), values = ch.positions(),
            onAdjust = { d -> update { it.copy(subLift = step(it.subLift, 0.01f * d, -0.06f, 0.5f)) } },
        )
        OptionRow(
            t("Colour"), trap(), icon = Icons.Default.Palette, value = ch.colour(s.subColor), values = ch.colours(),
            onAdjust = { d ->
                val keys = ch.colourKeys
                val i = (keys.indexOf(s.subColor).coerceAtLeast(0) + d + keys.size) % keys.size
                update { it.copy(subColor = keys[i]) }
            },
        )
        OptionRow(
            t("Font"), trap(lastRow = true), icon = Icons.Default.TextFields, value = ch.font(s.subFont), values = ch.fonts(), divider = false,
            onAdjust = { d -> update { it.copy(subFont = ch.nextFont(s.subFont, d)) } },
        )
    }
}

/** Seasons on top, then every episode of that season; the highlight starts on the one playing. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun EpisodesPanel(
    episodes: List<com.cinematv.app.data.model.Video>,
    currentId: String,
    progress: Map<String, com.cinematv.app.data.repo.ProgressEntry>,
    ar: Boolean,
    showName: String,
    showId: String,
    extras: com.cinematv.app.data.repo.EpisodeExtras,
    onPick: (String) -> Unit,
) {
    val app = CinemaApp.instance
    val current = episodes.firstOrNull { it.id == currentId }
    val seasons = remember(episodes) { episodes.map { it.seasonNo }.distinct().sorted() }
    var season by remember { mutableIntStateOf(current?.seasonNo ?: seasons.firstOrNull() ?: 1) }
    val list = remember(episodes, season) { episodes.filter { it.seasonNo == season } }
    // Same "watched" rule and the same history as the show page, so both always agree. The history is
    // loaded here if it isn't yet (e.g. after opening the app straight into an episode).
    val server by app.repo.watchedList.collectAsStateWithLifecycle()
    // and exactly which of this show's episodes Cinemana counts as watched
    val inShow by com.cinematv.app.ui.components.produceKeyedState(app.repo.cachedWatchedInShow(showId), showId) { value = app.repo.watchedInShow(showId) }
    LaunchedEffect(Unit) { runCatching { app.repo.watchedServer() } }
    val watched = remember(episodes, progress, server, inShow) {
        val showTitle = current?.title(false).orEmpty()
        runCatching { app.repo.watchedEpisodeIds(showId, showTitle, episodes, progress, server) }.getOrDefault(emptySet())
    }
    // Cinemana often gives every episode the show's picture: then a clean numbered tile reads better.
    // Pictures: TVmaze still, else the episode's own (not one shared with other episodes), else a numbered tile.
    val showVideo = remember(showId) { app.repo.cachedInfo(showId) }
    val shared = remember(episodes, showVideo) { com.cinematv.app.data.repo.sharedPictures(showVideo, episodes) }
    // Most episodes just carry the show's name; that name is never repeated on each row.
    val commonTitle = remember(episodes, ar) { episodes.groupingBy { it.title(ar) }.eachCount().maxByOrNull { it.value }?.key }
    val start = list.indexOfFirst { it.id == currentId }.let { if (it >= 0) it else list.indexOfFirst { e -> e.id !in watched }.coerceAtLeast(0) }
    val listState = remember(season) { androidx.compose.foundation.lazy.LazyListState(firstVisibleItemIndex = (start - 2).coerceAtLeast(0)) }
    val first = remember(season) { FocusRequester() }
    // The highlight goes to the episode playing (or the first one not watched), asked again until a line of this season
    // has it (see giveHighlight); a season switched with ◀ ▶ puts it on the new list.
    var focusedIn by remember { mutableIntStateOf(-1) }      // the season of the line with the highlight
    LaunchedEffect(season) { giveHighlight(first) { focusedIn == season } }
    fun switchSeason(d: Int) {
        val i = seasons.indexOf(season) + d
        if (i in seasons.indices) season = seasons[i]
    }
    fun seasonName(n: Int) = com.cinematv.app.ui.Labels.season(n)
    SidePanel(t("Episodes"), subtitle = showName.takeIf { it.isNotBlank() }) {
        if (seasons.size > 1) {
            // ‹ Season N ›  – Left / Right on any episode switches season
            CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr) {
                Row(Modifier.padding(start = 2.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    val canPrev = seasons.indexOf(season) > 0
                    val canNext = seasons.indexOf(season) < seasons.lastIndex
                    Icon(Icons.Default.ChevronLeft, null, tint = if (canPrev) Color.White else Color.White.copy(alpha = 0.25f), modifier = Modifier.size(22.dp))
                    androidx.compose.animation.AnimatedContent(season, label = "season") { n ->
                        Text(seasonName(n), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 6.dp))
                    }
                    Icon(Icons.Default.ChevronRight, null, tint = if (canNext) Color.White else Color.White.copy(alpha = 0.25f), modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("${seasons.indexOf(season) + 1}/${seasons.size}", color = Palette.TextDim, fontSize = 13.sp)
                }
            }
        }
        CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides CenterPivot) {
          // (pictures and names: the panel's usual width)
          com.cinematv.app.ui.components.WantsWidth(Ui.Panel - 32.dp) {
            LazyColumn(
                state = listState, verticalArrangement = Arrangement.spacedBy(4.dp),
                contentPadding = PaddingValues(vertical = 14.dp), modifier = Modifier.fadeEdges(),
            ) {
                itemsIndexed(list, key = { _, e -> e.id }) { i, ep ->
                    val p = progress[ep.id]
                    val source = remember { MutableInteractionSource() }
                    val focused by source.collectIsFocusedAsState()
                    val playing = ep.id == currentId
                    val done = ep.id in watched
                    Row(
                        Modifier.fillMaxWidth()
                            .then(if (i == start) Modifier.focusRequester(first) else Modifier)
                            .focusProperties {
                                left = FocusRequester.Cancel; right = FocusRequester.Cancel
                                if (i == list.lastIndex) down = FocusRequester.Cancel
                                if (i == 0) up = FocusRequester.Cancel
                            }
                            .onKeyEvent { e ->
                                if (e.type != KeyEventType.KeyDown) return@onKeyEvent false
                                when (e.nativeKeyEvent.keyCode) {
                                    AndroidKeyEvent.KEYCODE_DPAD_LEFT -> { switchSeason(-1); true }
                                    AndroidKeyEvent.KEYCODE_DPAD_RIGHT -> { switchSeason(1); true }
                                    else -> false
                                }
                            }
                            .clip(Ui.ShapeM).background(if (focused) Color.White else if (playing) Palette.SurfaceHi else Color.Transparent)
                            .onFocusChanged { if (it.isFocused) focusedIn = ep.seasonNo }
                            .clickable(interactionSource = source, indication = null) { onPick(ep.id) }
                            .padding(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.width(112.dp).aspectRatio(16f / 9f).clip(Ui.ShapeS).background(Palette.Surface), contentAlignment = Alignment.Center) {
                            // a picture that fails falls back to the numbered tile instead of an empty box
                            val picture = com.cinematv.app.data.repo.episodePicture(ep, extras.images[ep.id], shared)
                            if (picture != null) com.cinematv.app.ui.components.FallbackImage(listOf(picture), null, Modifier.fillMaxSize()) {
                                EpisodeTile(ep.episodeNo, dimmed = done)
                            }
                            else EpisodeTile(ep.episodeNo, dimmed = done)
                            if (playing) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)), contentAlignment = Alignment.Center) {
                                Icon(Icons.Default.GraphicEq, null, tint = Color.White, modifier = Modifier.size(24.dp))
                            }
                            if (p != null && p.isInProgress) ProgressStrip(p.fraction, Modifier.align(Alignment.BottomStart))
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            val fg = if (focused) Color.Black else Color.White
                            val dim = if (focused) Color.Black.copy(alpha = 0.6f) else Palette.TextDim
                            // Only the episode's own name – never the show's name again.
                            val own = com.cinematv.app.data.repo.episodeName(
                                ep.title(ar).takeIf { it.isNotBlank() && !it.equals(showName, true) && it != commonTitle }, extras.names[ep.id], ar,
                            )
                            val status = when {
                                playing -> t("Playing now")
                                p != null && p.isInProgress -> com.cinematv.app.ui.Labels.minutesLeft(p)
                                ep.durationSeconds > 0 -> com.cinematv.app.ui.Labels.length(ep.durationSeconds)
                                else -> null
                            }
                            // The name gets the whole width and up to two lines (all of it on the highlighted
                            // row); the number and length go on the small line under it.
                            if (own != null) {
                                Text(
                                    own, color = fg, style = MaterialTheme.typography.titleMedium,
                                    maxLines = if (focused) 4 else 2, overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    listOfNotNull(com.cinematv.app.ui.Labels.episode(ep.seasonNo, ep.episodeNo, withSeason = false), status).joinToString(com.cinematv.app.ui.Labels.SEP),
                                    color = dim, fontSize = 13.sp, maxLines = 1,
                                )
                            } else {
                                Text(com.cinematv.app.ui.Labels.episode(ep.seasonNo, ep.episodeNo, withSeason = false), color = fg, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                                status?.let { Text(it, color = dim, fontSize = 13.sp, maxLines = 1) }
                            }
                        }
                        if (done && !playing)
                            Icon(Icons.Default.CheckCircle, t("Watched"), tint = if (focused) Color.Black else Color.White, modifier = Modifier.padding(start = 6.dp).size(20.dp))
                    }
                }
            }
          }
        }
    }
}

/**
 * The details panel (Playback → Playback details): the player's own numbers for the title playing, once a second,
 * and the mode the screen is in (it shows whether the TV switched to the video's frame rate).
 */
@Composable
internal fun PlaybackDetails(vm: PlayerViewModel, modifier: Modifier) {
    val view = androidx.compose.ui.platform.LocalView.current
    val stats by produceState<PlaybackStats?>(null) {
        while (true) { value = vm.stats(); delay(1_000) }
    }
    val s = stats ?: return
    val mode = view.display?.mode
    val screen = mode?.let { "${it.physicalWidth}×${it.physicalHeight} · ${fpsText(it.refreshRate)} Hz" } ?: "—"
    val lines = listOf(
        t("Video") to s.video, t("Screen") to screen, t("Dropped frames") to s.dropped,
        t("Loaded ahead") to s.loaded, t("On the TV") to s.onTv, t("Download speed") to s.speed,
        t("Picture in") to s.pictureIn, t("Stops to load") to s.stops,
        t("This TV") to "Android ${android.os.Build.VERSION.RELEASE} (API ${android.os.Build.VERSION.SDK_INT}) · ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}",
    )
    Column(
        modifier.background(Color.Black.copy(alpha = 0.72f), RoundedCornerShape(8.dp)).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        for ((label, value) in lines) Row {
            Text(label, color = Color.White.copy(alpha = 0.65f), fontSize = 13.sp, lineHeight = 17.sp, modifier = Modifier.width(140.dp))
            // kept left to right in Arabic too (numbers and units: "12 / 35212 (0.03 %)" would come out backwards)
            Text("\u2066$value\u2069", color = Color.White, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 1)
        }
    }
}

package com.cinematv.app.ui.components

import com.cinematv.app.attempt

import com.cinematv.app.ui.theme.linesFor
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cinematv.app.CinemaApp
import com.cinematv.app.data.model.Video
import com.cinematv.app.ui.Labels
import com.cinematv.app.ui.screens.storyOf
import com.cinematv.app.ui.t
import com.cinematv.app.ui.theme.C
import com.cinematv.app.ui.theme.Txt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * A title's "About" side panel: its whole story, then its details (year, length or seasons, genres,
 * rating, audio) and its full cast and crew. Opened from a title's page (its story, when it's cut) and
 * from any card's ☰ quick options; drawn by [OverlayHost], the same solid panel as the others.
 */
object AboutPanel {
    var video by mutableStateOf<Video?>(null)
        private set
    var arabic = false
        private set

    fun show(v: Video, ar: Boolean) { arabic = ar; video = v }
    /** A new window: closed ([UiSession]). */
    internal fun reset() { video = null }
    fun close() { video = null }
}

/** The About panel's content for [start] (its full details are asked for when a card had only some). ▲ ▼ read on. */
@Composable
internal fun AboutContent(start: Video, ar: Boolean, onClose: () -> Unit) {
    val repo = CinemaApp.instance.repo
    val id = start.showId.ifBlank { start.id }
    val v by produceKeyedState(repo.catalog.cachedInfo(id) ?: start, id) { attempt { repo.catalog.info(id) }.getOrNull()?.let { value = it } }
    val isShow = v.isSeries || v.isEpisode
    val episodes by produceKeyedState(if (isShow) repo.catalog.cachedEpisodes(id) else null, id) {
        if (isShow && value == null) value = attempt { repo.catalog.episodes(id) }.getOrNull()
    }
    val story = storyOf(v, isShow, ar)
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(60); runCatching { focus.requestFocus() } }
    val step = with(LocalDensity.current) { 120.dp.toPx() }
    val details = buildList {
        v.year?.takeIf { it.isNotBlank() && it != "0" }?.let { add(t("Year") to "\u2066$it\u2069") }
        if (isShow) {
            val eps = episodes.orEmpty().filter { it.episodeNo > 0 }.distinctBy { it.id }
            val seasons = eps.map { it.seasonNo }.distinct().size
            if (eps.isNotEmpty()) add(
                t(if (seasons == 1) "season" else "seasons").replaceFirstChar { it.uppercase() } to
                    "\u2066$seasons\u2069" + Labels.SEP + "\u2066${eps.size}\u2069 " + t("episodes"),
            )
        } else v.durationSeconds.takeIf { it > 0 }?.let { add(t("Length") to Labels.length(it)) }
        v.displayGenres.takeIf { it.isNotEmpty() }?.let { add(t("Genres") to it.joinToString(", ")) }
        val stars = v.stars?.toDoubleOrNull()?.takeIf { it > 0 }?.let { Labels.stars(it) }
        listOfNotNull(stars, v.ageRating).takeIf { it.isNotEmpty() }?.let { add(t("Rating") to it.joinToString(Labels.SEP)) }
        when (v.languageNb?.trim()) {
            "9" -> add(t("Audio") to if (repo.backdrops.languages.isDubbed(v)) t("Dubbed into Arabic") else t("Arabic"))
            "7" -> add(t("Audio") to t("English"))
        }
        // where the card's pictures came from (a card that looks wrong can be read off the TV): TMDB's entry, or that
        // it isn't there or didn't answer, and how many wide pictures the card has
        repo.backdrops.cards.artNote(v.showId)?.let { n ->
            val from = when {
                n.failed != null -> t("TMDB didn't answer") + " (\u2066" + n.failed.take(40) + "\u2069)"
                n.on == "" -> t("Not found on TMDB")
                n.on == com.cinematv.app.data.repo.FROM_PAGE -> t("The title page's pictures")
                n.on == com.cinematv.app.data.repo.FROM_TVMAZE -> "\u2066TVmaze\u2069"
                n.on != null -> "\u2066TMDB " + n.on + "\u2069"
                else -> t("Saved on the TV")
            }
            add(t("Pictures") to from + Labels.SEP + "\u2066${n.wide}\u2069 " + t("wide"))
        }
    }
    val people = remember(v) {
        com.cinematv.app.data.repo.joinSplitNames(v.cast.distinctBy { (it.id ?: "") + it.name + it.role }, repo.backdrops.extras.castNames(v.showId))
    }
    SidePanel(cardName(v, ar), subtitle = if (isShow) t("Series") else t("Movie"), onDismiss = onClose) {
        Column(
            Modifier.weight(1f).fillMaxWidth()
                .onPreviewKeyEvent { e ->
                    if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (e.nativeKeyEvent.keyCode) {
                        android.view.KeyEvent.KEYCODE_DPAD_DOWN -> { scope.launch { scroll.animateScrollBy(step) }; true }
                        android.view.KeyEvent.KEYCODE_DPAD_UP -> { scope.launch { scroll.animateScrollBy(-step) }; true }
                        // (the arrow pointing away closes the panel: SidePanel)
                        android.view.KeyEvent.KEYCODE_DPAD_LEFT, android.view.KeyEvent.KEYCODE_DPAD_RIGHT -> true
                        else -> false
                    }
                }
                .focusRequester(focus).focusable()
                .fadeEdges(scroll)
                .verticalScroll(scroll)
                .padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            if (story.isNotBlank()) {
                Text(story, style = MaterialTheme.typography.bodyLarge.copy(fontSize = 16.sp, lineHeight = 24.sp, color = C.Text).linesFor(story))
                Spacer(Modifier.height(20.dp))
            }
            details.forEach { (label, value) ->
                Text(label, style = Txt.listNote)
                Text(value, style = Txt.listLine.linesFor(value), modifier = Modifier.padding(bottom = 12.dp))
            }
            if (people.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Text(t("Cast & crew"), style = Txt.listLine.copy(fontWeight = FontWeight.SemiBold), modifier = Modifier.padding(bottom = 8.dp))
                people.forEach { p ->
                    Row(Modifier.padding(bottom = 6.dp)) {
                        Text(p.name, style = Txt.listValue.copy(color = C.Text), modifier = Modifier.weight(1f, fill = false))
                        if (p.role.isNotBlank()) Text(Labels.SEP + t(p.role), style = Txt.listValue)
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

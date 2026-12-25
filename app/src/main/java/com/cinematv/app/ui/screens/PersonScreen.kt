package com.cinematv.app.ui.screens

import com.cinematv.app.attempt
import com.cinematv.app.stopIfCancelled

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.cinematv.app.CinemaApp
import com.cinematv.app.data.model.StaffPage
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Movie
import com.cinematv.app.ui.components.EmptyState
import com.cinematv.app.ui.components.ErrorState
import com.cinematv.app.ui.components.SkeletonGrid
import com.cinematv.app.ui.t
import com.cinematv.app.ui.theme.C
import com.cinematv.app.ui.theme.Ui
import com.cinematv.app.ui.theme.hasArabic
import com.cinematv.app.ui.theme.linesFor
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

class PersonViewModel(private val id: String) : ViewModel() {
    val state = MutableStateFlow<Load<StaffPage>>(Load.Loading)
    /** The page couldn't load (a bad connection): loaded again by itself (the message stays meanwhile). */
    private val retry: Retry = Retry(viewModelScope) { load(quietly = true) }
    private var filling: kotlinx.coroutines.Job? = null
    init { load() }
    fun load(quietly: Boolean = false) = viewModelScope.launch {
        if (!quietly) state.value = Load.Loading
        state.value = try {
            Load.Ok(CinemaApp.instance.repo.people.person(id)).also { retry.worked(); fill(it.data) }
        } catch (e: Exception) {
            stopIfCancelled()
            retry.failed()
            Load.Err(e.friendly())
        }
    }

    /**
     * Cinemana's list for a person doesn't say a title's language: on Kristen Schaal's page Gravity Falls' dubbed copy
     * had neither DUBBED nor its Arabic logo, which every other page gives it (the owner's TV, 25 Dec). The titles it
     * doesn't say it of are given their full details (which do: Cinemana's "Arabic dubbed"), newest first as shown, a
     * few at a time, at most 80: the requests opening them would make, kept as those are.
     */
    private fun fill(page: StaffPage) {
        filling?.cancel()
        filling = viewModelScope.launch {
            val repo = CinemaApp.instance.repo
            val unsaid = page.items.orEmpty()
                .filter { !it.nb.isNullOrBlank() && it.languageNb == null && it.categories == null }
                .distinctBy { it.id }.sortedByDescending { it.year?.toIntOrNull() ?: 0 }.take(80)
            for (some in unsaid.chunked(8)) {
                val got = some.map { v -> async { attempt { repo.catalog.info(v.id) }.getOrNull() } }.awaitAll()
                    .filterNotNull().associateBy { it.id }
                if (got.isEmpty()) continue
                val now = (state.value as? Load.Ok<*>)?.data as? StaffPage ?: return@launch
                state.value = Load.Ok(now.copy(items = now.items?.map { got[it.id] ?: it }))
            }
        }
    }
}

/** Everything an actor / director appears in (by id from the official staff endpoint, so it is exact). */
@Composable
fun PersonScreen(personId: String, name: String, openDetails: (String) -> Unit, photos: List<String> = emptyList()) {
    val vm: PersonViewModel = viewModel(key = "person_$personId") { PersonViewModel(personId) }
    val appState: AppStateViewModel = viewModel()
    val st by vm.state.collectAsStateWithLifecycle()
    val settings by appState.settings.collectAsStateWithLifecycle()

    // (placed: the staged move back from a title's page opened here knows the page is there)
    Box(Modifier.fillMaxSize().background(C.Bg).onPlaced { com.cinematv.app.ui.components.PageMove.placed("person/$personId") }) {
        when (val s = st) {
            is Load.Err -> ErrorState(s.message) { vm.load() }
            // The page is laid out as on the grid pages: while it loads, the name (already known) heads
            // the page and placeholders stand where the titles will be.
            else -> {
                val p = if (s is Load.Ok) s.data else null
                val items = remember(p) {
                    p?.items.orEmpty().filter { !it.nb.isNullOrBlank() }.distinctBy { it.id }.sortedByDescending { it.year?.toIntOrNull() ?: 0 }
                }
                VideoGrid(
                    items, settings.preferArabicTitles, { openDetails(it.id) },
                    header = { PersonHeader(p, name, items.size, photos) },
                    footer = when {
                        p == null -> ({ SkeletonGrid() })
                        items.isEmpty() -> ({ EmptyState(Icons.Default.Movie, t("Nothing here yet")) })
                        else -> null
                    },
                    focusKeyPrefix = "person/$personId|grid",
                    // a page of its own (no side menu): its content still starts where every page's does
                    edgeStart = Ui.PageStart,
                )
            }
        }
    }
}

/**
 * The person's photos, the first that loads shown: Cinemana's for the person, then the ones the card that opened the
 * page had ([fromCard]: the title's cast list's, TMDB's). Until 1.65 only Cinemana's person page was asked, so a
 * photo on a title's cast row (TMDB's) could be missing on the person's own page (the owner's TV, 25 Dec: Ahmed Zaki).
 */
internal fun personPhotos(p: StaffPage?, fromCard: List<String>): List<String> =
    (listOfNotNull(p?.imgMediumThumbObjUrl, p?.imgObjUrl) + fromCard).filter { it.isNotBlank() }.distinct()

/** The person's photo (or initial), name, and what they are with how many titles. */
@Composable
internal fun PersonHeader(p: StaffPage?, name: String, count: Int, photos: List<String> = emptyList()) {
    // the same room as the grid pages' title (and nothing moves when the photo and the count arrive)
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 20.dp, bottom = 6.dp)) {
        val tries = remember(p, photos) { personPhotos(p, photos) }
        var failed by remember(tries) { mutableIntStateOf(0) }
        val img = tries.getOrNull(failed)
        val shownName = p?.title?.takeIf { it.isNotBlank() } ?: name
        // The initial shows when there's no photo (or while it loads / if they all fail).
        Box(Modifier.size(88.dp).clip(Ui.Pill).background(C.SurfaceHi), contentAlignment = Alignment.Center) {
            Text(
                shownName.take(1).uppercase(), color = C.TextDim, fontSize = 34.sp,
                fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
            )
            if (img != null) AsyncImage(
                img, null, contentScale = ContentScale.Crop, onError = { failed++ },
                modifier = Modifier.fillMaxSize().clip(Ui.Pill),
            )
        }
        Spacer(Modifier.width(20.dp))
        Column {
            // An Arabic name reaches below the font's own line (the tail of "ى" in bold: 0.32 of the size, the line
            // ends at 0.29), so it keeps Arabic's room under its last line too (Compose trims it by default, and a
            // single line got none): clear of the line below (the owner's TV, 25 Dec: "زكى" touching "Actor").
            val nameStyle = com.cinematv.app.ui.theme.Txt.pageHeading.linesFor(shownName).let {
                if (!hasArabic(shownName)) it
                else it.copy(lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.FirstLineTop))
            }
            Text(shownName, style = nameStyle)
            val line = if (p == null) " "
                else listOfNotNull(
                    com.cinematv.app.data.model.roleLabel(p.role)?.let { t(it) },
                    "\u2066$count\u2069 " + t("titles"),
                ).joinToString(com.cinematv.app.ui.Labels.SEP)
            Text(line, style = MaterialTheme.typography.bodyMedium.linesFor(line))
        }
    }
}

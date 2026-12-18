package com.cinematv.app.ui.screens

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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

class PersonViewModel(private val id: String) : ViewModel() {
    val state = MutableStateFlow<Load<StaffPage>>(Load.Loading)
    /** The page couldn't load (a bad connection): loaded again by itself (the message stays meanwhile). */
    private val retry: Retry = Retry(viewModelScope) { load(quietly = true) }
    init { load() }
    fun load(quietly: Boolean = false) = viewModelScope.launch {
        if (!quietly) state.value = Load.Loading
        state.value = try {
            Load.Ok(CinemaApp.instance.repo.person(id)).also { retry.worked() }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            retry.failed()
            Load.Err(e.message ?: t("Couldn't load this page"))
        }
    }
}

/** Everything an actor / director appears in (by id from the official staff endpoint, so it is exact). */
@Composable
fun PersonScreen(personId: String, name: String, openDetails: (String) -> Unit) {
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
                    header = { PersonHeader(p, name, items.size) },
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

/** The person's photo (or initial), name, and what they are with how many titles. */
@Composable
private fun PersonHeader(p: StaffPage?, name: String, count: Int) {
    // the same room as the grid pages' title (and nothing moves when the photo and the count arrive)
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 20.dp, bottom = 6.dp)) {
        val img = p?.imgMediumThumbObjUrl?.takeIf { it.isNotBlank() } ?: p?.imgObjUrl?.takeIf { it.isNotBlank() }
        val shownName = p?.title?.takeIf { it.isNotBlank() } ?: name
        // The initial shows when there's no photo (or while it loads / if it fails).
        Box(Modifier.size(88.dp).clip(Ui.Pill).background(C.SurfaceHi), contentAlignment = Alignment.Center) {
            Text(
                shownName.take(1).uppercase(), color = C.TextDim, fontSize = 34.sp,
                fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
            )
            var failed by remember(img) { mutableStateOf(false) }
            if (img != null && !failed) AsyncImage(
                img, null, contentScale = ContentScale.Crop, onError = { failed = true },
                modifier = Modifier.fillMaxSize().clip(Ui.Pill),
            )
        }
        Spacer(Modifier.width(20.dp))
        Column {
            Text(shownName, style = com.cinematv.app.ui.theme.Txt.pageHeading)
            Text(
                if (p == null) " "
                else listOfNotNull(
                    com.cinematv.app.data.model.roleLabel(p.role)?.let { t(it) },
                    "\u2066$count\u2069 " + t("titles"),
                ).joinToString(com.cinematv.app.ui.Labels.SEP),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

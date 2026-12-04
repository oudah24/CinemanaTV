package com.cinematv.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.cinematv.app.CinemaApp
import com.cinematv.app.data.model.StaffPage
import com.cinematv.app.ui.components.ErrorState
import com.cinematv.app.ui.components.Loading
import com.cinematv.app.ui.t
import com.cinematv.app.ui.theme.C
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

class PersonViewModel(private val id: String) : ViewModel() {
    val state = MutableStateFlow<Load<StaffPage>>(Load.Loading)
    init { load() }
    fun load() = viewModelScope.launch {
        state.value = Load.Loading
        state.value = try {
            Load.Ok(CinemaApp.instance.repo.person(id))
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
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
    val progress by appState.progress.collectAsStateWithLifecycle()
    val settings by appState.settings.collectAsStateWithLifecycle()

    Box(Modifier.fillMaxSize().background(C.Bg)) {
        when (val s = st) {
            is Load.Loading -> Box(Modifier.padding(start = com.cinematv.app.ui.theme.Ui.Edge, end = com.cinematv.app.ui.theme.Ui.Edge, top = 120.dp)) { com.cinematv.app.ui.components.SkeletonGrid() }
            is Load.Err -> ErrorState(s.message) { vm.load() }
            is Load.Ok -> {
                val p = s.data
                val emptyFooter: @Composable () -> Unit = {
                    Box(Modifier.fillMaxWidth().height(200.dp), contentAlignment = Alignment.Center) {
                        Text(t("Nothing here yet"), style = MaterialTheme.typography.bodyLarge)
                    }
                }
                val items = remember(p) { p.items.orEmpty().filter { !it.nb.isNullOrBlank() }.distinctBy { it.id }.sortedByDescending { it.year?.toIntOrNull() ?: 0 } }
                VideoGrid(
                    items, settings.preferArabicTitles, { progress[it]?.takeIf { p -> p.isInProgress }?.fraction }, { openDetails(it.id) },
                    header = {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 20.dp, bottom = 12.dp)) {
                            val img = p.imgMediumThumbObjUrl?.takeIf { it.isNotBlank() } ?: p.imgObjUrl?.takeIf { it.isNotBlank() }
                            val shownName = p.title?.takeIf { it.isNotBlank() } ?: name
                            // The initial shows when there's no photo (or while it loads / if it fails).
                            Box(
                                Modifier.size(88.dp).clip(RoundedCornerShape(50)).background(C.SurfaceHi),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    shownName.take(1).uppercase(), color = C.TextDim, fontSize = 34.sp,
                                    fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                                )
                                var failed by remember(img) { mutableStateOf(false) }
                                if (img != null && !failed) AsyncImage(
                                    img, null, contentScale = ContentScale.Crop, onError = { failed = true },
                                    modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(50)),
                                )
                            }
                            Spacer(Modifier.width(20.dp))
                            Column {
                                Text(p.title?.takeIf { it.isNotBlank() } ?: name, style = MaterialTheme.typography.headlineSmall)
                                Text(
                                    listOfNotNull(com.cinematv.app.data.model.roleLabel(p.role)?.let { t(it) }, "${items.size} " + t("titles")).joinToString("  ·  "),
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            }
                        }
                    },
                    footer = if (items.isEmpty()) emptyFooter else null,
                    focusKeyPrefix = "person/$personId|grid",
                )
            }
        }
    }
}

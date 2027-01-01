@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.cinematv.app.ui.screens

import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.cinematv.app.data.model.UserListKind
import com.cinematv.app.ui.components.*
import com.cinematv.app.ui.theme.Motion
import com.cinematv.app.ui.t

// Closed, the menu is a slim strip of Search, Home, Movies and Series (and the page you're on); open, all of
// them. Search keeps its own place at the top, open or closed.
internal val railItems = listOf(
    // filled icons, as on the title pages and in Settings
    RailItem("search", "Search", Icons.Default.Search, strip = true),
    RailItem("home", "Home", Icons.Default.Home, strip = true),
    RailItem("movies", "Movies", Icons.Default.Movie, strip = true),
    RailItem("series", "Series", Icons.Default.Tv, strip = true),
    RailItem("mylist", "My List", Icons.Default.Bookmark),
    RailItem("favorites", "Favourites", Icons.Default.Favorite),
    RailItem("history", "History", Icons.Default.History),
    RailItem("settings", "Settings", Icons.Default.ManageAccounts, bottom = true),
)

@Composable
fun MainScreen(
    openDetails: (String) -> Unit,
    playViaDetails: (String, String) -> Unit,
    openGroup: (String, String) -> Unit,
    signIn: () -> Unit,
    signedOut: () -> Unit,
) {
    var section by rememberSaveable { mutableStateOf("home") }
    var askExit by remember { mutableStateOf(false) }
    // goes up each time Home is chosen again in the side menu while on Home (Home then starts over);
    // kept like the page's own place, so coming back from a title never counts as starting over
    var homeRestart by rememberSaveable { mutableIntStateOf(0) }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val rail = remember { RailController() }
    // Back (pages handle their own first: close a panel, back to the top, back to the keyboard…):
    // an open side menu closes; another section goes to Home; Home asks "Exit Cinemana?"; Back again
    // closes the app. Back never opens the side menu.
    androidx.activity.compose.BackHandler {
        when {
            askExit -> exitApp(ctx)
            rail.isOpen -> rail.close()
            section != "home" -> section = "home"
            else -> askExit = true
        }
    }
    val appState: AppStateViewModel = viewModel()
    // (measured as it's made: MainActivity says the rest)
    if (com.cinematv.app.perf.Perf.on) remember(section) { com.cinematv.app.perf.Perf.section(section) }

    // (placed: the staged move back from a title's page knows Home is there)
    // (the room's light: Home's top lights it with the title on show; the other pages put it back to the plain dark)
    LaunchedEffect(section) { if (section != "home") RoomLight.light(null) }
    // a page's own side panel open: the side menu's strip dims with the page (LocalPageShade)
    val pageShade = remember { mutableIntStateOf(0) }
    val rowWidth = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp.dp - RAIL_COLLAPSED
    CompositionLocalProvider(com.cinematv.app.ui.components.LocalPageShade provides pageShade) {
    Box(Modifier.fillMaxSize().roomBackground().onPlaced { PageMove.placed(PageMove.HOME) }) {
        // [rail.page] highlights the page's top when a page has nothing of its own to highlight.
        // (Leaving the menu with ▶ or Back returns to the last item through FocusMemories.page.)
        // ▲ / ▼ never leave the page (the side menu opens only with ◀, ▶ in Arabic).
        Box(
            Modifier.fillMaxSize().padding(start = RAIL_COLLAPSED)
                .focusRequester(rail.page).verticalStop()
        ) {
            // A page chosen in the side menu: the page you leave fades quickly, then the new one fades in rising a
            // little (one after the other: two busy pages are never mixed), as on Prime Video.
            val rise = with(androidx.compose.ui.platform.LocalDensity.current) { 18.dp.roundToPx() }
            androidx.compose.animation.AnimatedContent(
                section,
                transitionSpec = {
                    (androidx.compose.animation.fadeIn(tween(Motion.IN_MS, delayMillis = Motion.OUT_MS / 2)) +
                        androidx.compose.animation.slideInVertically(
                            tween(Motion.IN_MS + 60, delayMillis = Motion.OUT_MS / 2, easing = androidx.compose.animation.core.LinearOutSlowInEasing),
                        ) { rise })
                        .togetherWith(androidx.compose.animation.fadeOut(tween(Motion.OUT_MS / 2 + 40)))
                        .using(null)
                },
                label = "section",
            ) { s ->
                CompositionLocalProvider(LocalSection provides s, com.cinematv.app.ui.components.LocalRowWidth provides rowWidth) {
                when (s) {
                    "home" -> HomeSection(appState, openDetails, playViaDetails, openGroup, restart = homeRestart)
                    "search" -> SearchSection(appState, openDetails)
                    "movies" -> BrowseSection("1", t("Movies"), appState, openDetails)
                    "series" -> BrowseSection("2", t("Series"), appState, openDetails)
                    "mylist" -> UserListSection(UserListKind.WATCH_LATER, t("My List"), appState, openDetails, signIn)
                    "favorites" -> UserListSection(UserListKind.FAVORITES, t("Favourites"), appState, openDetails, signIn)
                    "history" -> HistorySection(appState, openDetails)
                    "settings" -> SettingsSection(appState, signIn, signedOut)
                }
                }
            }
        }
        // (your account is in Settings → Account)
        // (the strip fades with Home's rows when Home is left for a title's page, and comes back with them)
        Box(Modifier.fillMaxHeight().graphicsLayer { alpha = PageMove.shown(PageMove.Stage.ROWS) }) {
            SideRail(
                railItems, section, onSelect = { section = it }, controller = rail,
                onReselect = { key -> if (key == "home") { homeRestart++; true } else false },
            )
        }
        if (askExit) ExitDialog(onStay = { askExit = false })
    }
    }
}

@Composable
private fun ExitDialog(onStay: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    AppDialog(
        t("Exit Cinemana?"),
        actions = listOf(
            DialogAction(t("Stay"), Icons.Default.PlayArrow, onClick = onStay),
            DialogAction(t("Exit"), Icons.Default.Close) { exitApp(context) },
        ),
    )
}

/** Closes the whole app at once (not just the page underneath). */
fun exitApp(context: android.content.Context) {
    var c: android.content.Context? = context
    while (c is android.content.ContextWrapper && c !is android.app.Activity) c = c.baseContext
    (c as? android.app.Activity)?.finishAndRemoveTask()
}

// ------------------------------------------------------------------ HOME

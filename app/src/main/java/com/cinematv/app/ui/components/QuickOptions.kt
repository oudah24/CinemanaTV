@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.cinematv.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import com.cinematv.app.CinemaApp
import com.cinematv.app.data.model.UserListKind
import com.cinematv.app.data.model.Video
import com.cinematv.app.data.repo.ProgressEntry
import com.cinematv.app.ui.t
import com.cinematv.app.ui.theme.C
import com.cinematv.app.ui.theme.Ui
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Navigation the quick-options panel needs (set once by MainActivity). */
object AppNav {
    var openDetails: (String) -> Unit = {}
}

/** Short confirmation at the bottom of the screen ("Added to My List"). */
object Toaster {
    var message by mutableStateOf<String?>(null)
        private set
    var stamp by mutableLongStateOf(0L)
        private set
    fun show(text: String) { message = text; stamp = System.currentTimeMillis() }
    fun hide() { message = null }
}

class QuickRequest(val title: String, val subtitle: String?, val actions: List<DialogAction>)

/**
 * Quick options for a card, opened with the ☰ (Menu) button or by holding OK:
 * My List / Favourite / Go to show, and for Continue watching also "Remove from Continue watching".
 */
object QuickOptions {
    var request by mutableStateOf<QuickRequest?>(null)
    /** Opened by holding OK: the rest of that press must not "click" the first option. */
    var holdingOk = false

    private val app get() = CinemaApp.instance
    private fun loggedIn() = app.stores.cachedSession != null

    fun forVideo(v: Video, ar: Boolean) {
        val showId = v.showId
        val actions = mutableListOf<DialogAction>()
        val isShowPart = v.isEpisode && showId != v.id
        actions += DialogAction(if (isShowPart) t("Go to show") else t("More info"), Icons.Default.Info) { request = null; AppNav.openDetails(showId) }
        if (loggedIn()) {
            actions += listToggle(UserListKind.WATCH_LATER, showId, t("Add to My List"), t("Remove from My List"), t("Added to My List"), t("Removed from My List"), Icons.Default.BookmarkAdd, Icons.Default.BookmarkRemove)
            actions += listToggle(UserListKind.FAVORITES, showId, t("Add to Favourites"), t("Remove from Favourites"), t("Added to Favourites"), t("Removed from Favourites"), Icons.Default.FavoriteBorder, Icons.Default.HeartBroken)
        }
        request = QuickRequest(v.title(ar), v.year, actions)
    }

    fun forContinue(e: ProgressEntry) {
        val showId = e.seriesId ?: e.videoId
        val actions = mutableListOf(
            DialogAction(if (e.seriesId != null) t("Go to show") else t("More info"), Icons.Default.Info) { request = null; AppNav.openDetails(showId) },
            DialogAction(t("Remove from Continue watching"), Icons.Default.RemoveCircleOutline) {
                request = null
                app.appScope.launch {
                    app.stores.clearProgressWhere { p ->
                        p.videoId == e.videoId || (e.seriesId != null && p.seriesId == e.seriesId && (p.isInProgress || p.upNext))
                    }
                    runCatching { app.repo.clearNewEpisode(e.videoId) }
                }
                Toaster.show(t("Removed from Continue watching"))
            },
        )
        if (loggedIn()) {
            actions += listToggle(UserListKind.WATCH_LATER, showId, t("Add to My List"), t("Remove from My List"), t("Added to My List"), t("Removed from My List"), Icons.Default.BookmarkAdd, Icons.Default.BookmarkRemove)
        }
        request = QuickRequest(e.title, if (e.season > 0) "\u2066S${e.season} · E${e.episode}\u2069" else null, actions)
    }

    private fun listToggle(
        kind: UserListKind, id: String, add: String, remove: String, added: String, removed: String,
        addIcon: androidx.compose.ui.graphics.vector.ImageVector, removeIcon: androidx.compose.ui.graphics.vector.ImageVector,
    ): DialogAction {
        val inList = app.repo.cachedList(kind)?.any { it.id == id } == true
        return DialogAction(if (inList) remove else add, if (inList) removeIcon else addIcon) {
            request = null
            app.appScope.launch {
                val ok = if (inList) app.repo.removeFrom(kind, id) else app.repo.addTo(kind, id)
                if (ok) runCatching { app.repo.userListCached(kind, 3) }   // refresh the copy used next time
                Toaster.show(if (!ok) t("Couldn't update, try again") else if (inList) removed else added)
            }
        }
    }
}

/** Draws the quick-options panel and the toast above everything. Place last in the root Box. */
@Composable
fun BoxScope.OverlayHost() {
    val req = QuickOptions.request
    if (req != null) androidx.activity.compose.BackHandler { QuickOptions.request = null }
    var wasOpen by remember { mutableStateOf(false) }
    LaunchedEffect(req) {
        if (req != null) wasOpen = true
        else if (wasOpen) { wasOpen = false; QuickOptions.holdingOk = false; delay(60); runCatching { PanelFocus.opener?.requestFocus() } }
    }
    AnimatedVisibility(req != null, enter = fadeIn(tween(160)), exit = fadeOut(tween(140))) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)))
    }
    AnimatedVisibility(
        visible = req != null,
        enter = slideInHorizontally(tween(220)) { it / 2 } + fadeIn(tween(220)),
        exit = slideOutHorizontally(tween(160)) { it / 2 } + fadeOut(tween(160)),
        modifier = Modifier.align(Alignment.CenterEnd),
    ) {
        var last by remember { mutableStateOf<QuickRequest?>(null) }
        if (req != null && req !== last) last = req
        last?.let { r ->
            val first = remember(r) { FocusRequester() }
            LaunchedEffect(r) { delay(60); runCatching { first.requestFocus() } }
            SidePanel(
                r.title, subtitle = r.subtitle,
                modifier = Modifier.onPreviewKeyEvent { e ->
                    val code = e.nativeKeyEvent.keyCode
                    val ok = code == android.view.KeyEvent.KEYCODE_DPAD_CENTER || code == android.view.KeyEvent.KEYCODE_ENTER
                    if (QuickOptions.holdingOk && ok) {
                        if (e.type == KeyEventType.KeyUp) QuickOptions.holdingOk = false
                        true
                    } else false
                },
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    r.actions.forEachIndexed { i, a ->
                        OptionRow(
                            a.text,
                            (if (i == 0) Modifier.focusRequester(first) else Modifier).focusProperties {
                                left = FocusRequester.Cancel; right = FocusRequester.Cancel
                                if (i == 0) up = FocusRequester.Cancel
                                if (i == r.actions.lastIndex) down = FocusRequester.Cancel
                            },
                            icon = a.icon, background = Color.Transparent, onClick = a.onClick,
                        )
                    }
                }
            }
        }
    }
    // toast
    val msg = Toaster.message
    LaunchedEffect(Toaster.stamp) { if (msg != null) { delay(2_200); Toaster.hide() } }
    AnimatedVisibility(
        visible = msg != null,
        enter = slideInVertically(tween(220)) { it } + fadeIn(tween(220)),
        exit = slideOutVertically(tween(180)) { it } + fadeOut(tween(180)),
        modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 40.dp),
    ) {
        var lastMsg by remember { mutableStateOf("") }
        if (msg != null) lastMsg = msg
        Row(
            Modifier.background(C.SurfaceHi, Ui.Pill).padding(horizontal = 22.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Default.CheckCircle, null, tint = C.Accent, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(10.dp))
            Text(lastMsg, style = MaterialTheme.typography.titleMedium)
        }
    }
}

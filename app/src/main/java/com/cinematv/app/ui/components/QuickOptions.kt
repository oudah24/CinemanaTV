@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.cinematv.app.ui.components

import com.cinematv.app.attempt
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAddCheck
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
import com.cinematv.app.ui.theme.Motion
import com.cinematv.app.ui.theme.Ui
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Navigation the quick-options panel needs: the window in front's. A window takes it when it draws and when it comes to
 * the front again, and gives it back when it closes (MainActivity). Until 1.65 the last window to draw kept it: after a
 * second window of the app closed, "More info" in the first went to the closed one's pages.
 */
object AppNav {
    private var owner: Any? = null
    var openDetails: (String) -> Unit = {}
        private set

    /** Opens one of the app's other pages, by its address. */
    var openPage: (String) -> Unit = {}
        private set

    fun use(window: Any, page: (String) -> Unit = {}, open: (String) -> Unit) {
        owner = window
        openDetails = open
        openPage = page
    }

    /** [window] closes: its navigation goes with it (another's, taken since, stays). */
    fun release(window: Any) {
        if (owner === window) { owner = null; openDetails = {}; openPage = {} }
    }
}

/** Short confirmation at the bottom of the screen ("Added to My List"). */
object Toaster {
    var message by mutableStateOf<String?>(null)
        private set
    var stamp by mutableLongStateOf(0L)
        private set
    var isError by mutableStateOf(false)
        private set
    var durationMs = 2_200L
        private set
    fun show(text: String, durationMs: Long = 2_200L) { message = text; isError = false; this.durationMs = durationMs; stamp = System.currentTimeMillis() }
    /** A new window: no message left over ([UiSession]). */
    internal fun reset() { message = null; isError = false }
    fun error(text: String, durationMs: Long = 3_000L) { message = text; isError = true; this.durationMs = durationMs; stamp = System.currentTimeMillis() }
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

    /** The list page that is open (My List / Favourites): its titles are obviously in it. */
    var onListPage: UserListKind? = null
    /** A new window: no card's options open, no OK held ([UiSession]). */
    internal fun reset() { request = null; holdingOk = false; onListPage = null }

    /** Taken off Home's Recently watched only (nothing else changes; it comes back once watched again). */
    fun hideFromRecent(v: Video) = DialogAction(t("Remove from Recently watched"), Icons.Default.VisibilityOff) {
        request = null
        val id = v.showId
        app.appScope.launch { app.stores.hideFromRecent(id) }
        Toaster.show(t("Removed from Recently watched"))
    }

    fun forVideo(v: Video, ar: Boolean, extra: List<DialogAction> = emptyList()) {
        val showId = v.showId
        val actions = mutableListOf<DialogAction>()
        val isShowPart = v.isEpisode && showId != v.id
        actions += DialogAction(if (isShowPart) t("Go to show") else t("More info"), Icons.Default.Info) { request = null; AppNav.openDetails(showId) }
        // the whole story, the details and the cast, in the panel itself
        actions += DialogAction(t("About"), Icons.Default.Description) { request = null; AboutPanel.show(v, ar) }
        changePicture(v, ar || app.repo.backdrops.languages.isArabicVersion(v), plainOnly = false)?.let { actions += it }
        if (loggedIn()) {
            actions += listToggle(UserListKind.WATCH_LATER, v, t("Add to My List"), t("Remove from My List"), t("Added to My List"), t("Removed from My List"), Icons.Default.BookmarkAdd, Icons.Default.BookmarkRemove)
            actions += listToggle(UserListKind.FAVORITES, v, t("Add to Favourites"), t("Remove from Favourites"), t("Added to Favourites"), t("Removed from Favourites"), Icons.Default.FavoriteBorder, Icons.Default.HeartBroken)
        }
        // a series: all of it, watched elsewhere
        if (v.isSeries && !v.isEpisode) actions += DialogAction(t("Mark") + " " + t("the whole series") + " " + t("as watched"), Icons.AutoMirrored.Filled.PlaylistAddCheck) {
            markSeriesWatched(v, ar)
        }
        // a film: watched elsewhere, marked by mistake, or to watch it again (the same rule as episodes)
        if (!v.isSeries && !v.isEpisode && v.id.isNotBlank()) {
            val own = app.stores.progressNow()[v.id]
            val watched = com.cinematv.app.data.repo.WatchedRule.isWatched(own, app.repo.library.watchedList.value?.any { it.id == v.id } == true)
            val started = own?.isInProgress == true
            if (!watched) actions += DialogAction(t("Mark as watched"), Icons.Default.Check) { markFilm(v, ar, watched = true) }
            if (watched || started) actions += DialogAction(t("Mark as not watched"), Icons.Default.RemoveDone) { markFilm(v, ar, watched = false) }
        }
        actions += extra
        request = QuickRequest(cardName(v, ar), v.year?.takeIf { it.isNotBlank() && it != "0" }, actions)
    }

    /**
     * Picture ‹ Automatic › / ‹ 3 / 14 ›: ◀ ▶ step through the card's looks (OK steps on), the menu staying open and
     * the card changing behind it; one per picture: its own, then the title's other pictures (its backgrounds,
     * looked up as the menu opens) with its logo, then the poster, round to the automatic one; kept on the TV for
     * the title, wherever its card shows. [arabic]: the card's logo is the Arabic one. Null: one look only.
     */
    private fun changePicture(v: Video, arabic: Boolean, plainOnly: Boolean): DialogAction? {
        val backdrops = app.repo.backdrops
        val showId = v.showId
        val art = backdrops.cards.cachedArtOf(showId) ?: return null
        if (art.looks(arabic, plainOnly).size < 2) return null
        // the automatic look, then each picture (more can arrive while the menu is open)
        fun stops(): List<String?> =
            listOf<String?>(null) + art.looks(arabic, plainOnly, if (art.hasWide) backdrops.cards.cachedCardPictures(showId).orEmpty() else emptyList()).map { it.key }
        fun label(): String {
            val s = stops()
            val i = s.indexOf(backdrops.cards.chosenLook(showId))
            return if (i <= 0) t("Automatic") else "\u2066$i / ${s.size - 1}\u2069"
        }
        val shown = mutableStateOf(label())
        // the title's other pictures, looked up as the menu opens: the line then counts them too
        if (art.hasWide && backdrops.cards.cachedCardPictures(showId) == null) app.appScope.launch {
            attempt { backdrops.cards.cardPictures(v) }
            shown.value = label()
        }
        val step: (Int) -> Unit = { d ->
            val s = stops()
            backdrops.cards.chooseLook(showId, s[stepRound(s.indexOf(backdrops.cards.chosenLook(showId)).coerceAtLeast(0), d, s.size)])
            shown.value = label()
        }
        return DialogAction(
            t("Picture"), Icons.Default.Image, keepsOpen = true,
            value = shown, values = listOf(t("Automatic"), "\u206688 / 88\u2069"), onAdjust = step,
        ) { step(1) }
    }

    /** A film marked as watched (also into the Cinemana history) or not watched: this TV's record decides. */
    private fun markFilm(v: Video, ar: Boolean, watched: Boolean) {
        request = null
        val entry = ProgressEntry(
            videoId = v.id, positionMs = 0, durationMs = (v.durationSeconds * 1000L).takeIf { it > 0 } ?: 1L,
            updatedAt = System.currentTimeMillis(), title = v.title(ar), image = v.thumb,
        )
        app.appScope.launch {
            app.stores.markEpisode(entry, watched, next = null)
            if (watched) attempt { app.repo.library.logWatched(v.id) }
        }
        Toaster.show(t(if (watched) "Marked as watched" else "Marked as not watched"))
    }

    fun forContinue(e: ProgressEntry) {
        val showId = e.seriesId ?: e.videoId
        val actions = mutableListOf(
            DialogAction(if (e.seriesId != null) t("Go to show") else t("More info"), Icons.Default.Info) { request = null; AppNav.openDetails(showId) },
            DialogAction(t("Remove from Continue watching"), Icons.Default.RemoveCircle) {
                request = null
                app.appScope.launch {
                    app.stores.clearProgressWhere { p ->
                        p.videoId == e.videoId || (e.seriesId != null && p.seriesId == e.seriesId && p.standsForShow())
                    }
                    attempt { app.repo.subscriptions.clearNewEpisode(e.videoId, showId = e.seriesId, season = e.season, episode = e.episode) }
                }
                Toaster.show(t("Removed from Continue watching"))
            },
        )
        val show = app.repo.catalog.cachedInfo(showId) ?: com.cinematv.app.data.model.Video(
            nb = showId, enTitle = e.title, imgObjUrl = e.image, kind = if (e.seriesId != null) "2" else "1",
        )
        actions.add(1, DialogAction(t("About"), Icons.Default.Description) { request = null; AboutPanel.show(show, PictureSettings.arabicTitles) })
        // (an episode's card showing the episode's own picture doesn't show the show's: nothing to change there)
        val ownPicture = e.seriesId != null && app.repo.episodeLooks.cachedEpisodeLook(e.videoId, PictureSettings.arabicTitles).still != null
        if (!ownPicture) changePicture(show, PictureSettings.arabicTitles || app.repo.backdrops.languages.isArabicVersion(show), plainOnly = true)?.let { actions.add(2, it) }
        if (loggedIn()) {
            actions += listToggle(UserListKind.WATCH_LATER, show, t("Add to My List"), t("Remove from My List"), t("Added to My List"), t("Removed from My List"), Icons.Default.BookmarkAdd, Icons.Default.BookmarkRemove)
        }
        request = QuickRequest(
            cardName(show, PictureSettings.arabicTitles).ifBlank { e.title },
            if (e.season > 0) com.cinematv.app.ui.Labels.episode(e.season, e.episode) else null, actions,
        )
    }

    /** An episode's own record (watched or not) for "Mark as…". */
    private fun entryFor(ep: Video, show: Video, ar: Boolean, at: Long) = ProgressEntry(
        videoId = ep.id, positionMs = 0, durationMs = (ep.durationSeconds * 1000L).takeIf { it > 0 } ?: 1L,
        updatedAt = at, title = show.title(ar).ifBlank { ep.title(ar) }, image = show.thumb ?: ep.thumb,
        seriesId = show.id, season = ep.seasonNo, episode = ep.episodeNo,
    )

    private fun upNextFor(ep: Video, show: Video, ar: Boolean, at: Long) = ProgressEntry(
        videoId = ep.id, updatedAt = at, title = show.title(ar).ifBlank { ep.title(ar) }, image = show.thumb ?: ep.thumb,
        seriesId = show.id, season = ep.seasonNo, episode = ep.episodeNo, upNext = true,
    )

    /**
     * An episode on the show page: mark it as watched or not watched (fixes an episode marked by
     * mistake; watched on another device without the app knowing; or to watch one again), and the same
     * for its whole season or the whole show (every episode Cinemana has).
     */
    fun forEpisode(
        ep: Video, next: Video?, show: Video, watched: Boolean, started: Boolean, ar: Boolean,
        all: List<Video> = emptyList(), isWatched: (Video) -> Boolean = { false },
    ) {
        val now = System.currentTimeMillis()
        val entry = entryFor(ep, show, ar, now)
        val nextEntry = next?.let { upNextFor(it, show, ar, now + 1) }
        val actions = mutableListOf<DialogAction>()
        if (!watched) actions += DialogAction(t("Mark as watched"), Icons.Default.Check) {
            request = null
            app.appScope.launch {
                app.stores.markEpisode(entry, watched = true, next = nextEntry)
                attempt { app.repo.subscriptions.clearNewEpisode(ep.id, showId = show.id, season = ep.seasonNo, episode = ep.episodeNo) }
                attempt { app.repo.library.logWatched(ep.id) }
            }
            Toaster.show(t("Marked as watched"))
        }
        if (watched || started) actions += DialogAction(t("Mark as not watched"), Icons.Default.RemoveDone) {
            request = null
            app.appScope.launch { app.stores.markEpisode(entry, watched = false, next = null) }
            Toaster.show(t("Marked as not watched"))
        }
        // its season, and the whole show
        val eps = all.filter { it.episodeNo > 0 }.distinctBy { it.id }.sortedWith(compareBy({ it.seasonNo }, { it.episodeNo }))
        val seasons = eps.map { it.seasonNo }.distinct()
        val season = eps.filter { it.seasonNo == ep.seasonNo }
        if (seasons.size > 1 && season.size > 1) {
            val label = com.cinematv.app.ui.Labels.season(ep.seasonNo)
            val after = eps.firstOrNull { it.seasonNo > ep.seasonNo }
            if (season.any { !isWatched(it) }) actions += DialogAction(t("Mark") + " " + label + " " + t("as watched"), Icons.Default.DoneAll) {
                markAll(show, season, watched = true, next = after, ar = ar)
            }
            if (season.any { isWatched(it) }) actions += DialogAction(t("Mark") + " " + label + " " + t("as not watched"), Icons.Default.RemoveDone) {
                markAll(show, season, watched = false, next = null, ar = ar)
            }
        }
        if (eps.size > 1) {
            val label = if (seasons.size > 1) t("the whole series") else t("all episodes")
            if (eps.any { !isWatched(it) }) actions += DialogAction(t("Mark") + " " + label + " " + t("as watched"), Icons.AutoMirrored.Filled.PlaylistAddCheck) {
                markAll(show, eps, watched = true, next = null, ar = ar)
            }
            if (eps.any { isWatched(it) }) actions += DialogAction(t("Mark") + " " + label + " " + t("as not watched"), Icons.Default.RemoveDone) {
                markAll(show, eps, watched = false, next = null, ar = ar)
            }
        }
        // how the episode names are lined up: ◀ ▶ step through the ways (OK steps on); the page shows it behind the menu
        val b = app.repo.backdrops.episodes
        val modes = com.cinematv.app.data.repo.EpisodeNames.entries
        fun modeName(m: com.cinematv.app.data.repo.EpisodeNames) = t(when (m) {
            com.cinematv.app.data.repo.EpisodeNames.AUTOMATIC -> "Automatic"
            com.cinematv.app.data.repo.EpisodeNames.IN_ORDER -> "In order"
            com.cinematv.app.data.repo.EpisodeNames.AS_NUMBERED -> "As numbered"
            com.cinematv.app.data.repo.EpisodeNames.OFF -> "Off"
        })
        val mode = mutableStateOf(modeName(b.episodeNames(show.id)))
        val stepMode: (Int) -> Unit = { d ->
            val next = modes[stepRound(modes.indexOf(b.episodeNames(show.id)).coerceAtLeast(0), d, modes.size)]
            b.setEpisodeNames(show.id, next)
            mode.value = modeName(next)
        }
        actions += DialogAction(
            t("Episode names"), Icons.Default.FormatListNumbered, keepsOpen = true,
            value = mode, values = modes.map { modeName(it) }, onAdjust = stepMode,
        ) { stepMode(1) }
        val name = com.cinematv.app.ui.Labels.episode(ep.seasonNo, ep.episodeNo)
        request = QuickRequest(cardName(show, ar), name, actions)
    }

    /**
     * Marks [eps] of [show] as watched (each into the Cinemana history too) or not watched, in one go;
     * [next]: the episode after them, which then comes up next.
     */
    private fun markAll(show: Video, eps: List<Video>, watched: Boolean, next: Video?, ar: Boolean) {
        request = null
        val now = System.currentTimeMillis()
        val entries = eps.mapIndexed { i, e -> entryFor(e, show, ar, now + i) }
        val nextEntry = next?.let { upNextFor(it, show, ar, now + eps.size + 1) }
        app.appScope.launch {
            app.stores.markEpisodes(entries, watched, nextEntry)
            if (watched) {
                eps.forEach { attempt { app.repo.subscriptions.clearNewEpisode(it.id, showId = show.id, season = it.seasonNo, episode = it.episodeNo) } }
                attempt { app.repo.library.logWatchedAll(eps.map { it.id }) }
            }
        }
        Toaster.show("\u2066${eps.size}\u2069 " + t(if (watched) "episodes marked as watched" else "episodes marked as not watched"))
    }

    /** A series' card anywhere: every episode Cinemana has, marked as watched (looked up first). */
    private fun markSeriesWatched(show: Video, ar: Boolean) {
        request = null
        app.appScope.launch {
            val eps = attempt { app.repo.catalog.episodes(show.id) }.getOrDefault(emptyList())
                .filter { it.episodeNo > 0 }.distinctBy { it.id }.sortedWith(compareBy({ it.seasonNo }, { it.episodeNo }))
            if (eps.isEmpty()) { Toaster.error(t("Couldn't update, try again")); return@launch }
            markAll(app.repo.catalog.cachedInfo(show.id) ?: show, eps, watched = true, next = null, ar = ar)
        }
    }

    private fun listToggle(
        kind: UserListKind, v: Video, add: String, remove: String, added: String, removed: String,
        addIcon: androidx.compose.ui.graphics.vector.ImageVector, removeIcon: androidx.compose.ui.graphics.vector.ImageVector,
    ): DialogAction {
        val id = v.showId
        // The live copy of the list decides; on the list's own page the title is obviously in it.
        val inList = onListPage == kind || app.repo.library.isInListNow(kind, id) == true
        return DialogAction(if (inList) remove else add, if (inList) removeIcon else addIcon) {
            request = null
            val item = if (v.id == id) v else (app.repo.catalog.cachedInfo(id) ?: v)
            app.appScope.launch {
                val ok = app.repo.library.setInList(kind, item, add = !inList)
                if (ok) Toaster.show(if (inList) removed else added) else Toaster.error(t("Couldn't update, try again"))
            }
        }
    }
}

/** Draws the quick-options panel, the About panel and the toast above everything. Place last in the root Box. */
@Composable
fun BoxScope.OverlayHost() {
    val req = QuickOptions.request
    val about = AboutPanel.video
    if (req != null) androidx.activity.compose.BackHandler { QuickOptions.request = null }
    if (about != null) androidx.activity.compose.BackHandler { AboutPanel.close() }
    var wasOpen by remember { mutableStateOf(false) }
    LaunchedEffect(req, about) {
        if (req != null || about != null) wasOpen = true
        else if (wasOpen) { wasOpen = false; QuickOptions.holdingOk = false; PanelFocus.restore() }
    }
    // A card's quick options open on the half of the screen the card isn't on, so the card stays in view (Change
    // picture changes it behind the panel); About, opened from them, takes their place. (In screen terms: the
    // panels' own side is the right, the left in Arabic.)
    val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
    var atStart by remember { mutableStateOf(false) }
    if (!wasOpen && (req != null || about != null)) atStart = req != null && PanelFocus.openerOnRight != rtl
    PanelLayer(req != null || about != null, atStart) {
        var last by remember { mutableStateOf<QuickRequest?>(null) }
        var lastAbout by remember { mutableStateOf<Video?>(null) }
        // the panel shown stays while it closes (the quick options give way to About in place)
        if (about != null) { lastAbout = about; last = null } else if (req != null && req !== last) { last = req; lastAbout = null }
        lastAbout?.let { v -> AboutContent(v, AboutPanel.arabic) { AboutPanel.close() } }
        last?.let { r ->
            val first = remember(r) { FocusRequester() }
            SidePanel(
                r.title, subtitle = r.subtitle, first = first,
                onDismiss = { QuickOptions.request = null },
                modifier = Modifier.onPreviewKeyEvent { e ->
                    val code = e.nativeKeyEvent.keyCode
                    val ok = code == android.view.KeyEvent.KEYCODE_DPAD_CENTER || code == android.view.KeyEvent.KEYCODE_ENTER
                    if (QuickOptions.holdingOk && ok) {
                        if (e.type == KeyEventType.KeyUp) QuickOptions.holdingOk = false
                        true
                    } else false
                },
            ) {
                // the same lines as every list
                Column {
                    r.actions.forEachIndexed { i, a ->
                        OptionRow(
                            a.text,
                            (if (i == 0) Modifier.focusRequester(first) else Modifier).focusProperties {
                                left = FocusRequester.Cancel; right = FocusRequester.Cancel
                                if (i == 0) up = FocusRequester.Cancel
                                if (i == r.actions.lastIndex) down = FocusRequester.Cancel
                            },
                            icon = a.icon, opensPanel = false, divider = i < r.actions.lastIndex,
                            value = a.value?.value, values = a.values, onAdjust = a.onAdjust,
                            // the highlight goes back to the card first: it's never left without a place
                            // while the panel closes (it used to land on a card of the row above)
                            onClick = { if (!a.keepsOpen) PanelFocus.giveBack(); a.onClick() },
                        )
                    }
                }
            }
        }
    }
    // the connection's trouble, in the top corner
    ReconnectingPill()
    // toast
    val msg = Toaster.message
    LaunchedEffect(Toaster.stamp) { if (msg != null) { delay(Toaster.durationMs); Toaster.hide() } }
    AnimatedVisibility(
        visible = msg != null,
        enter = slideInVertically(tween(Motion.IN_MS)) { it } + fadeIn(tween(Motion.IN_MS)),
        exit = slideOutVertically(tween(Motion.OUT_MS)) { it } + fadeOut(tween(Motion.OUT_MS)),
        modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 40.dp),
    ) {
        var lastMsg by remember { mutableStateOf("") }
        if (msg != null) lastMsg = msg
        Row(
            Modifier.background(C.SurfaceHi, Ui.Pill).padding(horizontal = 22.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(if (Toaster.isError) Icons.Default.Error else Icons.Default.CheckCircle, null, tint = if (Toaster.isError) C.Error else Color.White, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(10.dp))
            Text(lastMsg, style = MaterialTheme.typography.titleMedium)
        }
    }
}

/** One step ([d]: -1 back, +1 on) from [index] among [size] choices, round from the last to the first and back. */
internal fun stepRound(index: Int, d: Int, size: Int): Int = if (size <= 0) 0 else ((index + d) % size + size) % size

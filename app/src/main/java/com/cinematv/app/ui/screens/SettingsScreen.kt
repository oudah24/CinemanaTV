@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.cinematv.app.ui.screens

import com.cinematv.app.attempt
import com.cinematv.app.ui.theme.linesFor
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Login
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.cinematv.app.data.repo.AppSettings
import com.cinematv.app.ui.t
import com.cinematv.app.ui.components.*
import com.cinematv.app.ui.theme.C
import com.cinematv.app.ui.theme.Motion
import com.cinematv.app.ui.theme.Txt
import com.cinematv.app.ui.theme.Ui
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** A Settings page: its name in the list on the left, and the grey line under its title on the right. */
private data class SettingsCategory(val key: String, val label: String, val about: String)

private val categories = listOf(
    SettingsCategory("account", "Account", "Your Shabakaty account"),
    SettingsCategory("subscriptions", "Subscriptions", "The official Cinemana app announces new episodes of these series"),
    SettingsCategory("playback", "Playback", "How videos play"),
    SettingsCategory("subtitles", "Subtitles", "How subtitles look: the preview shows them as the player does"),
    SettingsCategory("pictures", "Pictures", "Where the cards' and pages' pictures come from"),
    SettingsCategory("home", "Home rows", "Which rows Home shows, and in what order"),
    SettingsCategory("language", "Language & content", "The app's language, the titles' names, and what is shown"),
    SettingsCategory("about", "About & updates", "This version, updates and credits"),
)

/**
 * Two sides, as on Prime Video: the pages on the left as plain words (the highlighted one on a white
 * pill, the open one in white, the others grey), the open page on the right: its title, a grey line
 * saying what it's for, and its options as a list (thin lines between them, a small icon at the start
 * of each, the value or switch at the far end). Choices open in a side panel.
 */
@Composable
fun SettingsSection(appState: AppStateViewModel, signIn: () -> Unit, signedOut: () -> Unit) {
    val s by appState.settings.collectAsStateWithLifecycle()
    val session by appState.session.collectAsStateWithLifecycle()
    var cat by rememberSaveable { mutableStateOf("account") }
    var picker by remember { mutableStateOf<Picker?>(null) }
    val requesters = remember { categories.associate { it.key to FocusRequester() } }
    // the first option of the shown page (a move to it is only made when it exists)
    val panelFirst = remember { SafeRequester() }

    // Always opens with the highlight on the first page's name.
    LaunchedEffect(Unit) { delay(60); runCatching { requesters.getValue(cat).requestFocus() } }
    // Back on the right side returns to the list of pages; the next Back goes to the side menu
    // (handled by the main screen). ▲ on the top option and ▼ on the last one stay where they are.
    var paneFocused by remember { mutableStateOf(false) }
    androidx.activity.compose.BackHandler(enabled = paneFocused) { runCatching { requesters.getValue(cat).requestFocus() } }
    val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
    Box(Modifier.fillMaxSize()) {
        // (the page starts where every page does: its words line up with the other pages' titles)
        Row(Modifier.fillMaxSize().padding(top = Ui.EdgeTop)) {
            // ---------- the pages ----------
            // (one white highlight slides from page to page: GlideHighlight)
            val glide = rememberGlideHighlight(Ui.RadiusM)
            Column(Modifier.width(300.dp).fillMaxHeight().padding(start = Ui.Edge - 16.dp, end = 8.dp).glideGroup(glide)) {
                Text(t("Settings"), style = Txt.pageHeading, modifier = Modifier.padding(start = 16.dp, bottom = 18.dp))
                categories.forEachIndexed { i, c ->
                    CategoryItem(
                        c, selected = c.key == cat, glide = glide,
                        modifier = Modifier.focusRequester(requesters.getValue(c.key)).focusProperties {
                            if (i == 0) up = FocusRequester.Cancel
                            if (i == categories.lastIndex) down = FocusRequester.Cancel
                            towardEnd(rtl, panelFirst.orDefault())   // (the page: ◀ in Arabic; ▶ there goes on to the side menu)
                        },
                        onFocus = { cat = c.key },
                    ) { runCatching { panelFirst.requester.requestFocus() } }
                }
            }
            // ---------- the open page ----------
            val back = requesters.getValue(cat)
            val shown = categories.first { it.key == cat }
            // moving to another page of the list: its side fades in, rising a little (never swapped in at once)
            val seen = remember { arrayOf(cat) }
            val paneIn = remember(cat) { androidx.compose.animation.core.Animatable(if (seen[0] == cat) 1f else 0f) }
            SideEffect { seen[0] = cat }
            LaunchedEffect(cat) { paneIn.animateTo(1f, tween(Motion.IN_MS)) }
            Column(
                Modifier.weight(1f).fillMaxHeight().padding(start = 24.dp, end = Ui.Edge)
                    .graphicsLayer { alpha = paneIn.value; translationY = (1f - paneIn.value) * 10.dp.toPx() }
                    .onFocusChanged { paneFocused = it.hasFocus }
                    .verticalStop(start = { back }, rtl = rtl),
            ) {
                // its title and what it's for, in line with the list's words
                Text(t(shown.label), style = Txt.panelTitle, modifier = Modifier.padding(start = 16.dp, top = 4.dp))
                val about = t(shown.about) + when (cat) {
                    "subscriptions" -> com.cinematv.app.ui.Labels.SEP + t("OK: on / off")
                    // ▶ (◀ in Arabic) picks a line up to move it
                    "home" -> com.cinematv.app.ui.Labels.SEP + t("OK: show / hide") + com.cinematv.app.ui.Labels.SEP +
                        (if (rtl) "◀: " else "▶: ") + t("move")
                    else -> ""
                }
                Text(
                    about,
                    style = Txt.listNote.linesFor(about), color = C.TextDim, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 16.dp, top = 2.dp, bottom = 14.dp),
                )
                // the subtitle preview stays in view while the options below it scroll
                if (cat == "subtitles") { Box(Modifier.padding(horizontal = 16.dp)) { SubtitlePreview(s) }; Spacer(Modifier.height(10.dp)) }
                val rowMod = Modifier.focusProperties { towardStart(rtl, back) }
                val open: (Picker) -> Unit = { picker = it }
                // (each page lines up its own ‹ value › lines)
                key(cat) { PickerColumn {
                    // (one white highlight slides from line to line, moving with the lines as they scroll; the Home
                    // rows' lines keep their own: picked up, they show it in their own way)
                    val glide = rememberGlideHighlight(Ui.RadiusM)
                    CompositionLocalProvider(LocalGlide provides glide.takeIf { cat != "home" }) {
                    Column(Modifier.fillMaxWidth().weight(1f).then(if (cat == "home") Modifier.steadyHold() else Modifier).verticalScroll(rememberScrollState()).glideGroup(glide).padding(bottom = Ui.Edge)) {
                        when (cat) {
                            "account" -> AccountPane(session?.displayName, session != null, panelFirst, rowMod, signIn) { appState.logout(signedOut) }
                            "subscriptions" -> SubscriptionsPane(session != null, s.preferArabicTitles, panelFirst, rowMod, appState, signIn)
                            "playback" -> PlaybackPane(s, panelFirst, rowMod, appState)
                            "subtitles" -> SubtitlesPane(s, panelFirst, rowMod, appState)
                            "pictures" -> PicturesPane(s, panelFirst, rowMod, appState)
                            "home" -> HomeRowsPane(s, panelFirst, rowMod, appState)
                            "language" -> LanguagePane(s, panelFirst, rowMod, appState, open)
                            "about" -> AboutPane(s, panelFirst, rowMod, appState)
                        }
                    }
                    }
                } }
            }
        }
        // ---------- choice panel (shared side panel) ----------
        PickerOverlay(picker) { picker = null }
    }
}

/**
 * A page's name in the list: plain words, the open one in white, the others grey; the list's one highlight
 * ([glide]) slides onto the highlighted one, its words dark on it.
 */
@Composable
private fun CategoryItem(c: SettingsCategory, selected: Boolean, glide: GlideHighlight, modifier: Modifier, onFocus: () -> Unit, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    LaunchedEffect(focused) {
        if (!focused) return@LaunchedEffect
        // (▲ / ▼ held: the page beside it opens where the highlight rests, not every one passed on the way)
        if (KeyLog.holding()) delay(Motion.HELD_STEP_MS + 40)
        onFocus()
    }
    Text(
        t(c.label), color = if (selected) Color.White else C.TextDim, maxLines = 1, overflow = TextOverflow.Ellipsis,
        style = Txt.listLine.copy(fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium),
        modifier = modifier.fillMaxWidth().padding(vertical = 1.dp).glideItem(glide, c.key)
            .pageSpot().clickable(interactionSource = source, indication = null, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 11.dp),
    )
}

/** A small heading inside a page's list (a group of lines that belong together). */
@Composable
private fun ListHeading(text: String) {
    Text(text, style = Txt.listNote.copy(fontWeight = FontWeight.SemiBold), color = C.TextDim, modifier = Modifier.padding(start = 16.dp, top = 20.dp, bottom = 4.dp))
}

/** A grey line inside a page's list (nothing to choose: what the page shows, or why it's empty). */
@Composable
private fun ListNote(text: String) {
    Text(text, style = Txt.listNote, color = C.TextDim, modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp))
}

// ------------------------------------------------------------------ panes

@Composable
private fun AccountPane(name: String?, signedIn: Boolean, first: SafeRequester, rowMod: Modifier, signIn: () -> Unit, signOut: () -> Unit) {
    // a session saved without a name asks Shabakaty for it again (then it shows here)
    LaunchedEffect(signedIn) { if (signedIn) attempt { com.cinematv.app.CinemaApp.instance.auth.ensureName() } }
    if (signedIn) {
        OptionRow(t("Signed in as"), icon = Icons.Default.Person, value = name?.takeIf { it.isNotBlank() } ?: "…")
        OptionRow(t("Sign out"), rowMod.safeRequester(first), icon = Icons.AutoMirrored.Filled.Logout, chevron = true, onClick = signOut)
        // What this TV kept before each account had its own, when it can't be told whose it was (several accounts had
        // used the TV): it shows while signed out, as before; added to this account only when asked here.
        val stores = com.cinematv.app.CinemaApp.instance.stores
        val earlier by stores.unclaimedTitles.collectAsStateWithLifecycle(0)
        val scope = rememberCoroutineScope()
        if (earlier > 0) OptionRow(
            t("Earlier viewing on this TV"), rowMod, icon = Icons.Default.History, chevron = true,
            sub = "\u2066$earlier\u2069 " + t("titles watched here before each account kept its own") + com.cinematv.app.ui.Labels.SEP +
                t("OK: add them to this account"),
        ) {
            scope.launch {
                // (all three steps written: else it's finished by itself later, and OK can be pressed again)
                if (stores.claimUnclaimed()) com.cinematv.app.ui.components.Toaster.show(t("Added to this account"))
                else com.cinematv.app.ui.components.Toaster.error(t("Couldn't update, try again"))
            }
        }
    } else {
        OptionRow(t("Not signed in"), icon = Icons.Default.Person, sub = t("Sign in to sync My List, Favourites and History with the website and phone app."))
        OptionRow(t("Sign in"), rowMod.safeRequester(first), icon = Icons.AutoMirrored.Filled.Login, chevron = true, onClick = signIn)
    }
}

/**
 * The series this account subscribed to (Subscribe is on a series' page; the official Cinemana app
 * announces their new episodes). OK switches one off, or on again. The last list Cinemana gave shows
 * at once while a fresh one is asked for; a series switched off stays listed (switched off) until you
 * leave, so the highlight never jumps and a slip is undone with one more press.
 */
@Composable
private fun SubscriptionsPane(
    signedIn: Boolean, ar: Boolean, first: SafeRequester, rowMod: Modifier, app: AppStateViewModel, signIn: () -> Unit,
) {
    if (!signedIn) {
        OptionRow(t("Not signed in"), icon = Icons.Default.Person, sub = t("Sign in to subscribe to series and manage them here."))
        OptionRow(t("Sign in"), rowMod.safeRequester(first), icon = Icons.AutoMirrored.Filled.Login, chevron = true, onClick = signIn)
        return
    }
    val repo = com.cinematv.app.CinemaApp.instance.repo
    var listed by remember { mutableStateOf(repo.subscriptions.cachedSubscriptions().orEmpty()) }
    var state by remember { mutableStateOf<Load<Unit>>(if (listed.isEmpty()) Load.Loading else Load.Ok(Unit)) }
    var nonce by remember { mutableIntStateOf(0) }
    LaunchedEffect(nonce) {
        if (listed.isEmpty()) state = Load.Loading
        when (val r = app.subscriptionList()) {
            is Load.Ok -> { listed = (listed + r.data).distinctBy { it.showId }; state = Load.Ok(Unit) }
            is Load.Err -> if (listed.isEmpty()) state = r      // a list already showing stays
            Load.Loading -> Unit
        }
    }
    val on by repo.subscriptions.subscribedShows.collectAsStateWithLifecycle()
    when (val st = state) {
        Load.Loading -> ListNote(t("Loading…"))
        is Load.Err -> OptionRow(
            t("Couldn't load your subscriptions"), rowMod.safeRequester(first), icon = Icons.Default.CloudOff,
            sub = st.message.substringBefore('\n') + com.cinematv.app.ui.Labels.SEP + t("OK: try again"),
        ) { nonce++ }
        is Load.Ok -> {
            if (listed.isEmpty()) ListNote(t("None yet. To subscribe to a series, open it and choose Subscribe."))
            listed.forEachIndexed { i, v ->
                val id = v.showId
                val subscribed = on?.contains(id) == true
                OptionRow(
                    cardName(v, ar).ifBlank { t("Untitled show") }, if (i == 0) rowMod.safeRequester(first) else rowMod,
                    icon = Icons.Default.Tv, value = v.year?.takeIf { it.isNotBlank() && it != "0" }, switch = subscribed,
                ) { app.setSubscribed(id, !subscribed) }
            }
        }
    }
}

@Composable
private fun PlaybackPane(s: AppSettings, first: SafeRequester, rowMod: Modifier, app: AppStateViewModel) {
    OptionRow(
        t("Autoplay next episode"), rowMod.safeRequester(first), icon = Icons.Default.SkipNext, switch = s.autoplayNext,
        sub = t("Starts the next episode when one ends"),
    ) { app.update { it.copy(autoplayNext = !it.autoplayNext) } }
    // Cinemana's own family filter (off by default, as in the official app): the scenes it marks are
    // skipped while watching. Intros are something else (below).
    OptionRow(
        t("Skip inappropriate scenes"), rowMod, icon = Icons.Default.FamilyRestroom, switch = s.skipMarkedScenes,
        sub = t("Scenes Cinemana marks as unsuitable for families are skipped, on titles that have them"),
    ) { app.update { it.copy(skipMarkedScenes = !it.skipMarkedScenes) } }
    // The TV's refresh rate matched to the video (#257): films (24 frames a second) and series made at 25 play
    // without the slight judder of a 60 Hz screen. "As the TV is set" asks Android, and the TV's own Match content
    // frame rate setting decides; "Always" switches the TV's screen mode itself (a moment of black as it switches).
    val frameModes = listOf("tv", "always", "off")
    fun frameLabel(m: String) = when (m) { "always" -> t("Always"); "off" -> t("Off"); else -> t("As the TV is set") }
    fun stepFrame(d: Int) = app.update { st ->
        val i = frameModes.indexOf(st.matchFrameRate).coerceAtLeast(0)
        st.copy(matchFrameRate = frameModes[(i + d).mod(frameModes.size)])
    }
    OptionRow(
        t("Match the video's frame rate"), rowMod, icon = Icons.Default.DisplaySettings,
        value = frameLabel(s.matchFrameRate), values = frameModes.map { frameLabel(it) },
        sub = when (s.matchFrameRate) {
            "always" -> t("The screen switches to each video's rate (it may go black for a moment)")
            "off" -> t("The screen stays as it is")
            // (a Fire TV's own name for it; off as it comes)
            else -> if (android.os.Build.MANUFACTURER.equals("Amazon", ignoreCase = true)) t("Smoother films: turn on Match Original Frame Rate in the Fire TV's Display settings")
                else t("Smoother films: your TV's Match content frame rate setting decides")
        },
        onAdjust = { d -> stepFrame(d) },
    ) { stepFrame(1) }
    // Intros are skipped automatically only for shows you chose (in the player: More → "Skip this
    // show's intros"), so it never quietly applies to everything.
    val stores = com.cinematv.app.CinemaApp.instance.stores
    val prefs by stores.allShowPrefs.collectAsStateWithLifecycle(emptyMap())
    // a show switched off here stays listed (switched off) until you leave, so the highlight never jumps
    var listed by remember { mutableStateOf(emptyList<String>()) }
    LaunchedEffect(prefs) { listed = listed + prefs.filterValues { it.autoSkipIntro }.keys.filter { it !in listed } }
    val scope = rememberCoroutineScope()
    ListHeading(t("Shows that skip intros"))
    if (listed.isEmpty()) ListNote(t("None. While watching a show, turn it on in More → “Skip this show's intros”."))
    listed.forEach { id ->
        val p = prefs[id]
        OptionRow(p?.title?.takeIf { it.isNotBlank() } ?: t("Untitled show"), rowMod, icon = Icons.Default.FastForward, switch = p?.autoSkipIntro == true) {
            val on = p?.autoSkipIntro != true
            scope.launch { stores.saveShowPrefs(id) { it.copy(autoSkipIntro = on) } }
        }
    }
}

/** Sharp backgrounds and card pictures (TMDB / TVmaze), how backgrounds change, and the text reader. */
@Composable
private fun PicturesPane(s: AppSettings, first: SafeRequester, rowMod: Modifier, app: AppStateViewModel) {
    OptionRow(
        t("Sharp backgrounds"), rowMod.safeRequester(first), icon = Icons.Default.Wallpaper, switch = s.hdBackdrops,
        sub = t("Clear full-size background pictures for movies and shows. Off: Cinemana's own picture."),
    ) { app.update { it.copy(hdBackdrops = !it.hdBackdrops) } }
    OptionRow(
        t("Change background pictures"), rowMod, icon = Icons.Default.Slideshow, switch = s.backdropTurns && s.hdBackdrops,
        sub = if (!s.hdBackdrops) t("Needs sharp backgrounds") else if (s.backdropTurns) t("Several pictures take turns") else t("One picture, a different one each time"),
    ) { if (s.hdBackdrops) app.update { it.copy(backdropTurns = !it.backdropTurns) } }
    OptionRow(
        t("Change every"), rowMod, icon = Icons.Default.Timer, value = secondsLabel(s.backdropSeconds), values = SECONDS.map { secondsLabel(it) },
        sub = if (s.hdBackdrops && s.backdropTurns) t("◀ ▶ to change") else t("Needs pictures that take turns"),
        onAdjust = { d -> if (s.hdBackdrops && s.backdropTurns) app.update { it.copy(backdropSeconds = stepSeconds(it.backdropSeconds, d)) } },
    )
    OptionRow(
        t("Sharp card pictures"), rowMod, icon = Icons.Default.Image, switch = s.hdPosters,
        sub = t("Wide pictures with the title on them, and logos (TMDB). Off: cards made from Cinemana's own posters."),
    ) { app.update { it.copy(hdPosters = !it.hdPosters) } }
    // the text reader (on the TV itself): a title written on a card's picture is neither missed nor doubled
    OptionRow(
        t("Check titles on pictures"), rowMod, icon = Icons.Default.TextFields, switch = s.readTitles && s.hdPosters,
        sub = if (!s.hdPosters) t("Needs sharp card pictures") else t("Avoids missing or doubled titles on cards."),
    ) { if (s.hdPosters) app.update { it.copy(readTitles = !it.readTitles) } }
    // is TMDB working on this TV? Checked when this page opens; OK checks again.
    val repo = com.cinematv.app.CinemaApp.instance.repo
    var nonce by remember { mutableIntStateOf(0) }
    val status by produceState<String?>(null, nonce) {
        value = null
        value = attempt { repo.backdrops.check() }.getOrElse { "net:" + it.javaClass.simpleName }
    }
    val st = status
    OptionRow(
        t("TMDB pictures"), rowMod, icon = Icons.Default.Cloud,
        value = when (st) {
            null -> t("Checking…"); "ok" -> t("Working"); "nokey" -> t("No key in this version")
            "badkey" -> t("Key not accepted"); "images" -> t("Pictures blocked"); else -> t("Can't reach TMDB")
        },
        sub = when (st) {
            null -> null
            "ok" -> t("Card pictures, logos and backgrounds come from here")
            "nokey" -> t("The TMDB_API_KEY secret didn't reach the build (check build.yml on GitHub)")
            "badkey" -> t("Check the TMDB_API_KEY secret on GitHub")
            "images" -> t("TMDB answers, but its pictures can't be downloaded on this network")
            else -> st.removePrefix("net:") + com.cinematv.app.ui.Labels.SEP + t("OK: check again")
        },
    ) { nonce++ }
}

private val SECONDS = listOf(5, 7, 9, 12, 15, 20, 30, 45, 60)
private fun secondsLabel(n: Int) = "\u2066$n\u2069 " + t("seconds")
private fun stepSeconds(cur: Int, d: Int): Int {
    val i = SECONDS.indexOfFirst { it >= cur }.let { if (it < 0) SECONDS.lastIndex else it }
    return SECONDS[(i + d).coerceIn(0, SECONDS.lastIndex)]
}

private fun stepF(v: Float, delta: Float, min: Float, max: Float): Float =
    (Math.round((v + delta) * 100f) / 100f).coerceIn(min, max)

@Composable
private fun SubtitlesPane(s: AppSettings, first: SafeRequester, rowMod: Modifier, app: AppStateViewModel) {
    // Every value changes right here with ◀ ▶; the preview above shows the result at once.
    val ch = SubtitleChoices
    OptionRow(t("Subtitles"), rowMod.safeRequester(first), icon = Icons.Default.Subtitles, switch = s.subtitlesEnabled, sub = t("On by default")) {
        app.update { it.copy(subtitlesEnabled = !it.subtitlesEnabled) }
    }
    OptionRow(t("Text size"), rowMod, icon = Icons.Default.FormatSize, value = ch.size(s.subtitleScale), values = ch.sizes(),
        onAdjust = { d -> app.update { it.copy(subtitleScale = stepF(it.subtitleScale, 0.05f * d, 0.5f, 1.4f)) } })
    OptionRow(t("Background"), rowMod, icon = Icons.Default.CropSquare, value = ch.background(s.subBgOpacity), values = ch.backgrounds(),
        onAdjust = { d -> app.update { it.copy(subBgOpacity = stepF(it.subBgOpacity, 0.1f * d, 0f, 1f)) } })
    OptionRow(t("Edge"), rowMod, icon = Icons.Default.BorderStyle, value = ch.edge(s.subEdge), values = ch.edges(),
        onAdjust = { d -> app.update { it.copy(subEdge = ch.nextEdge(it.subEdge, d)) } })
    OptionRow(t("Colour"), rowMod, icon = Icons.Default.Palette, value = ch.colour(s.subColor), values = ch.colours(),
        onAdjust = { d ->
            app.update {
                val keys = ch.colourKeys
                val i = (keys.indexOf(it.subColor).coerceAtLeast(0) + d + keys.size) % keys.size
                it.copy(subColor = keys[i])
            }
        })
    OptionRow(t("Font"), rowMod, icon = Icons.Default.TextFields, value = ch.font(s.subFont), values = ch.fonts(),
        onAdjust = { d -> app.update { it.copy(subFont = ch.nextFont(it.subFont, d)) } })
    OptionRow(t("Line spacing"), rowMod, icon = Icons.Default.FormatLineSpacing, value = ch.spacing(s.subLineSpacing), values = ch.spacings(),
        onAdjust = { d -> app.update { it.copy(subLineSpacing = stepF(it.subLineSpacing, 0.05f * d, com.cinematv.app.data.repo.LINE_SPACING_MIN, com.cinematv.app.data.repo.LINE_SPACING_MAX)) } })
    OptionRow(t("Position"), rowMod, icon = Icons.Default.VerticalAlignBottom, value = ch.position(s.subLift), values = ch.positions(),
        onAdjust = { d -> app.update { it.copy(subLift = stepF(it.subLift, 0.01f * d, -0.06f, 0.5f)) } })
    OptionRow(t("Reset to default"), rowMod, icon = Icons.Default.RestartAlt) {
        app.update { it.copy(subtitleScale = 1f, subBgOpacity = 0f, subLineSpacing = 1.25f, subColor = "white", subLift = 0f, subFont = "default", subEdge = "soft") }
    }
}

/**
 * Live preview: the lower part of a 16:9 "TV screen" (where subtitles appear), on a plain neutral
 * scene, with the subtitles drawn exactly as the player draws them at this frame's scale.
 */
@Composable
private fun SubtitlePreview(s: AppSettings) {
    val screen = androidx.compose.ui.platform.LocalConfiguration.current
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val k = maxWidth.value / screen.screenWidthDp.coerceAtLeast(1)   // preview / real screen
        // the lower part of the screen only, so the options below stay in view
        val h = 150.dp
        Box(
            Modifier.fillMaxWidth().height(h).clip(Ui.ShapeM)
                // dark at the top, lighter where the subtitles sit (shows why the background box helps)
                .background(Brush.verticalGradient(listOf(Color(0xFF1B2230), Color(0xFF3B4658), Color(0xFF8C8478)))),
        ) {
            val textH = 24f * s.subtitleScale * SubtitleChoices.sizeFactor(s.subFont) * k * SubtitleChoices.lineSpacing(s.subFont, "أين كنت؟", s.subLineSpacing) * 2f + 12f * k
            // a very high position is shown at the top of this strip
            val bottom = ((40f + screen.screenHeightDp * s.subLift) * k).coerceAtMost(h.value - textH - 6f).coerceAtLeast(2f).dp
            Box(Modifier.fillMaxSize().padding(bottom = bottom, start = 12.dp, end = 12.dp), contentAlignment = Alignment.BottomCenter) {
                // drawn as the player draws them, at this strip's scale
                if (s.subtitlesEnabled) com.cinematv.app.ui.components.SubtitleText("Where were you last night?\nأين كنت الليلة الماضية؟", s, scale = k)
                else Text(t("Subtitles are off"), color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp)
            }
            Text(
                t("Preview at TV proportions"), color = Color.White.copy(alpha = 0.55f), fontSize = 12.sp,
                modifier = Modifier.align(Alignment.TopStart).padding(10.dp),
            )
        }
    }
}

@Composable
private fun LanguagePane(s: AppSettings, first: SafeRequester, rowMod: Modifier, app: AppStateViewModel, open: (Picker) -> Unit) {
    val langs = listOf("en" to "English", "ar" to "العربية")
    OptionRow(t("App language"), rowMod.safeRequester(first), icon = Icons.Default.Language, value = if (s.arabicUi) "العربية" else "English", chevron = true) {
        open(Picker(t("App language"), langs, if (s.arabicUi) "ar" else "en") { v -> app.update { it.copy(arabicUi = v == "ar") } })
    }
    val titles = listOf("en" to t("English titles"), "ar" to t("Arabic titles"))
    OptionRow(t("Titles"), rowMod, icon = Icons.Default.Title, value = if (s.preferArabicTitles) t("Arabic titles") else t("English titles"), chevron = true) {
        open(Picker(t("Titles"), titles, if (s.preferArabicTitles) "ar" else "en") { v -> app.update { it.copy(preferArabicTitles = v == "ar") } })
    }
    OptionRow(t("Home rows language"), rowMod, icon = Icons.Default.Translate, value = (langs.firstOrNull { it.first == s.contentLang } ?: langs[0]).second, chevron = true) {
        open(Picker(t("Home rows language"), langs, s.contentLang) { v -> app.update { it.copy(contentLang = v) } })
    }
    val filters = listOf("0" to t("Default"), "1" to t("All"), "2" to t("Family"), "3" to t("Kids"))
    OptionRow(t("Content filter"), rowMod, icon = Icons.Default.Shield, value = filters.firstOrNull { it.first == s.parentalLevel }?.second ?: t("Default"), chevron = true) {
        open(Picker(t("Content filter"), filters, s.parentalLevel) { v -> app.update { it.copy(parentalLevel = v) } })
    }
}

@Composable
private fun AboutPane(s: AppSettings, first: SafeRequester, rowMod: Modifier, app: AppStateViewModel) {
    val scope = rememberCoroutineScope()
    OptionRow(t("Version"), icon = Icons.Default.Info, value = com.cinematv.app.BuildConfig.VERSION_NAME)
    OptionRow(
        if (UpdateUi.checking) t("Checking…") else t("Check for updates"), rowMod.safeRequester(first), icon = Icons.Default.SystemUpdate,
        sub = UpdateUi.lastResult, chevron = true,
    ) { if (!UpdateUi.checking) scope.launch { UpdateUi.check(manual = true) } }
    // development builds, for trying changes on this TV before they're released (Updates offer them too)
    OptionRow(
        t("Test builds"), rowMod, icon = Icons.Default.Science, switch = s.testBuilds,
        sub = t("Updates also offer versions still being tested"),
    ) { app.update { it.copy(testBuilds = !it.testBuilds) } }
    // how the app performs on this TV (test builds only)
    if (com.cinematv.app.perf.Perf.on) OptionRow(
        t("Performance"), rowMod, icon = Icons.Default.Speed, sub = t("Speed, memory, pictures and internet, measured on this TV"), chevron = true,
    ) { com.cinematv.app.ui.components.AppNav.openPage(com.cinematv.app.Routes.PERFORMANCE) }
    // Credits for the picture and episode data (required by both services)
    ListHeading(t("Credits"))
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
        // TMDB's wordmark in its own colours (kept smaller than the app's logo, as TMDB asks)
        Text(
            "TMDB", color = Color(0xFF0D253F), fontWeight = FontWeight.Black, fontSize = 14.sp,
            modifier = Modifier
                .background(androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(Color(0xFF90CEA1), Color(0xFF01B4E4))), RoundedCornerShape(6.dp))
                .padding(horizontal = 10.dp, vertical = 3.dp),
        )
        Spacer(Modifier.width(12.dp))
        Text("This product uses the TMDB API but is not endorsed or certified by TMDB.", style = Txt.listNote, color = C.TextDim)
    }
    Text(
        t("Episode names and show pictures: TVmaze (tvmaze.com), CC BY-SA."),
        style = Txt.listNote, color = C.TextDim, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
    )
}

// ------------------------------------------------------------------ Home rows editor

/** Show / hide each Home row and move it up or down: OK shows / hides a line; ▶ picks it up, ▲ ▼ move it. */
@Composable
private fun HomeRowsPane(s: AppSettings, first: SafeRequester, rowMod: Modifier, app: AppStateViewModel) {
    val home: HomeViewModel = viewModel()
    val rows by home.rows.collectAsStateWithLifecycle()
    val keys = buildList {
        add(HOME_CONTINUE); add(HOME_RECENT); add(HOME_BYW1); add(HOME_BYW2)
        (rows as? Load.Ok<List<com.cinematv.app.data.repo.Row>>)?.data?.forEach { add(it.title) }
    }.distinct()
    val ordered = s.homeOrder.filter { it in keys } + keys.filter { it !in s.homeOrder }
    // "New" tags: rows Cinemana added since you last opened this page (none the very first time).
    val seenAtOpen = remember { s.homeSeen }
    LaunchedEffect(keys) {
        if (keys.size > 4) app.update { it.copy(homeSeen = it.homeSeen + keys) }
    }
    fun save(list: List<String>) = app.update { it.copy(homeOrder = list) }
    // "Because you watched …": the title it's about when Home knows it, else which of the two it is
    val because by home.because.collectAsStateWithLifecycle()
    fun becauseLabel(i: Int) = t("Because you watched") + (because.getOrNull(i)?.first?.let { " " + cardName(it, s.preferArabicTitles) }
        ?: (com.cinematv.app.ui.Labels.SEP + "\u2066${i + 1}\u2069"))
    fun label(key: String) = when (key) {
        HOME_CONTINUE, HOME_RECENT, "Featured", com.cinematv.app.data.repo.HOME_NEW, com.cinematv.app.data.repo.HOME_COLLECTIONS -> t(key)
        HOME_BYW1 -> becauseLabel(0)
        HOME_BYW2 -> becauseLabel(1)
        else -> key
    }

    ordered.forEachIndexed { i, key ->
        val hidden = key in s.homeHidden
        val isNew = seenAtOpen.isNotEmpty() && key !in seenAtOpen
        // (each line keeps its own place in the page as it moves, so the highlight moves with it)
        key(key) {
            HomeRowItem(
                label(key), hidden, isNew,
                modifier = if (i == 0) rowMod.safeRequester(first) else rowMod,
                onToggle = { app.update { it.copy(homeHidden = if (hidden) it.homeHidden - key else it.homeHidden + key) } },
                onUp = { if (i > 0) save(ordered.toMutableList().also { l -> l[i] = l[i - 1]; l[i - 1] = key }) },
                onDown = { if (i < ordered.lastIndex) save(ordered.toMutableList().also { l -> l[i] = l[i + 1]; l[i + 1] = key }) },
            )
        }
    }
    OptionRow(t("Reset"), rowMod, icon = Icons.Default.RestartAlt, sub = t("Show every row in Cinemana's order")) {
        app.update { it.copy(homeOrder = emptyList(), homeHidden = emptySet()) }
    }
}

/**
 * One of Home's rows, as a line of the list running to the far edge like every list's: its name (struck
 * through while hidden), NEW for a row Cinemana added lately, and its switch at the far end. At its start
 * the ⠿ dots; on the highlighted line ▲ ▼ instead. ▶ (◀ in Arabic) picks the line up: its ▲ ▼ light up,
 * it's marked as moving, and ▲ / ▼ move it; OK, ◀ (▶) or Back put it down. OK on a line not picked up
 * shows / hides it, and ◀ (▶) goes back to the Settings list.
 */
@Composable
private fun HomeRowItem(
    label: String, hidden: Boolean, isNew: Boolean, modifier: Modifier,
    onToggle: () -> Unit, onUp: () -> Unit, onDown: () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    var moving by remember { mutableStateOf(false) }
    LaunchedEffect(focused) { if (!focused) moving = false }
    // (Back puts a picked-up line down, also where Back doesn't come as a key press)
    androidx.activity.compose.BackHandler(enabled = moving) { moving = false }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val pickUp = if (rtl) android.view.KeyEvent.KEYCODE_DPAD_LEFT else android.view.KeyEvent.KEYCODE_DPAD_RIGHT
    val putDown = if (rtl) android.view.KeyEvent.KEYCODE_DPAD_RIGHT else android.view.KeyEvent.KEYCODE_DPAD_LEFT
    val bg by animateColorAsState(if (focused) Color.White else Color.Transparent, tween(Motion.HIGHLIGHT_MS), label = "hrBg")
    val fg = when { focused -> Color.Black; hidden -> C.TextFaint; else -> C.Text }
    Row(
        modifier.fillMaxWidth()
            .onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val code = e.nativeKeyEvent.keyCode
                val ok = code == android.view.KeyEvent.KEYCODE_DPAD_CENTER || code == android.view.KeyEvent.KEYCODE_ENTER
                when {
                    !moving -> if (code == pickUp) { moving = true; true } else false
                    code == android.view.KeyEvent.KEYCODE_DPAD_UP -> { onUp(); true }
                    code == android.view.KeyEvent.KEYCODE_DPAD_DOWN -> { onDown(); true }
                    ok || code == putDown || code == android.view.KeyEvent.KEYCODE_BACK -> { moving = false; true }
                    else -> true
                }
            }
            // the thin line under it, as every list's line (the highlight's pill covers it)
            .drawBehind {
                if (!focused) {
                    val inset = 16.dp.toPx()
                    drawRect(Ui.Divider, topLeft = androidx.compose.ui.geometry.Offset(inset, size.height - 1.dp.toPx()),
                        size = androidx.compose.ui.geometry.Size(size.width - 2 * inset, 1.dp.toPx()))
                }
            }
            .clip(Ui.ShapeM).drawBehind { drawRect(bg) }
            .pageSpot().clickable(interactionSource = source, indication = null, onClick = onToggle)
            .padding(horizontal = 16.dp, vertical = 12.dp),      // as tall as the other lines
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // the ⠿ dots; ▲ ▼ on the highlighted line (dim until it's picked up)
        Box(Modifier.size(20.dp), contentAlignment = Alignment.Center) {
            if (!focused) Icon(Icons.Default.DragIndicator, null, tint = C.TextDim, modifier = Modifier.size(20.dp))
            else {
                val tint = if (moving) Color.Black else Color.Black.copy(alpha = 0.35f)
                Icon(Icons.Default.ArrowDropUp, t("Move up"), tint = tint, modifier = Modifier.size(22.dp).offset(y = (-5).dp))
                Icon(Icons.Default.ArrowDropDown, t("Move down"), tint = tint, modifier = Modifier.size(22.dp).offset(y = 5.dp))
            }
        }
        Spacer(Modifier.width(14.dp))
        // the name (and NEW, or "moving", right after it) take the line's room, so every switch sits at the far end
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            Text(
                label, color = fg, style = Txt.listLine, maxLines = 1, overflow = TextOverflow.Ellipsis,
                textDecoration = if (hidden) TextDecoration.LineThrough else null, modifier = Modifier.weight(1f, fill = false),
            )
            val tag = if (moving) t("MOVING") else if (isNew) t("NEW") else null
            if (tag != null) {
                Spacer(Modifier.width(10.dp))
                // a badge like the cards' (dark on the highlighted line, so it still shows)
                Text(
                    tag, style = Txt.badge, color = if (focused) Color.White else Color.Black, maxLines = 1,
                    modifier = Modifier.background(if (focused) Color.Black else Color.White.copy(alpha = 0.93f), Ui.ShapeS)
                        .padding(horizontal = 7.dp, vertical = 2.dp),
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        ToggleSwitch(!hidden, focused)
    }
}


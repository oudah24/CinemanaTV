@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.cinematv.app.ui.screens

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
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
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

/** A list of choices shown in the side panel. */
private data class SettingsCategory(val key: String, val label: String, val icon: ImageVector)

private val categories = listOf(
    SettingsCategory("account", "Account", Icons.Default.Person),
    SettingsCategory("subscriptions", "Subscriptions", Icons.Default.NotificationsActive),
    SettingsCategory("playback", "Playback", Icons.Default.PlayCircle),
    SettingsCategory("subtitles", "Subtitles", Icons.Default.Subtitles),
    SettingsCategory("pictures", "Pictures", Icons.Default.Image),
    SettingsCategory("home", "Home rows", Icons.AutoMirrored.Filled.ViewList),
    SettingsCategory("language", "Language & content", Icons.Default.Language),
    SettingsCategory("about", "About & updates", Icons.Default.Info),
)

/**
 * Two panes, like the system settings on Fire TV: categories on the left, that category's options
 * on the right (one slim row each, current value on the right). Choices open in a side panel.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun SettingsSection(appState: AppStateViewModel, signIn: () -> Unit, signedOut: () -> Unit) {
    val s by appState.settings.collectAsStateWithLifecycle()
    val session by appState.session.collectAsStateWithLifecycle()
    var cat by rememberSaveable { mutableStateOf("account") }
    var picker by remember { mutableStateOf<Picker?>(null) }
    val requesters = remember { categories.associate { it.key to FocusRequester() } }
    // the first option of the shown category (a move to it is only made when it exists)
    val panelFirst = remember { SafeRequester() }

    // Always opens with the highlight on the first category.
    LaunchedEffect(Unit) { delay(60); runCatching { requesters.getValue(cat).requestFocus() } }
    // Back on the right side returns to the category list; the next Back goes to the side menu
    // (handled by the main screen). ▲ on the top option and ▼ on the last one stay where they are.
    var paneFocused by remember { mutableStateOf(false) }
    androidx.activity.compose.BackHandler(enabled = paneFocused) { runCatching { requesters.getValue(cat).requestFocus() } }
    val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
    Box(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxSize().padding(top = Ui.EdgeTop)) {
            // ---------- categories ----------
            Column(Modifier.width(320.dp).fillMaxHeight().padding(start = Ui.Edge - 14.dp, end = 16.dp)) {
                Text(t("Settings"), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(start = 14.dp, bottom = 18.dp))
                categories.forEachIndexed { i, c ->
                    CategoryItem(
                        c, selected = c.key == cat,
                        modifier = Modifier.focusRequester(requesters.getValue(c.key)).focusProperties {
                            if (i == 0) up = FocusRequester.Cancel
                            if (i == categories.lastIndex) down = FocusRequester.Cancel
                            end = panelFirst.orDefault()   // start/end, so it also works right-to-left in Arabic
                        },
                        onFocus = { cat = c.key },
                    ) { runCatching { panelFirst.requester.requestFocus() } }
                }
            }
            Box(Modifier.width(1.dp).fillMaxHeight().padding(vertical = 8.dp).background(C.SurfaceHi))
            // ---------- options of the selected category ----------
            val back = requesters.getValue(cat)
            Column(
                Modifier.weight(1f).fillMaxHeight().padding(start = 32.dp, end = Ui.Edge)
                    .onFocusChanged { paneFocused = it.hasFocus }
                    .verticalStop(start = { back }, rtl = rtl),
            ) {
                Text(
                    t(categories.first { it.key == cat }.label), style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(start = 4.dp, top = 4.dp, bottom = 14.dp),
                )
                // the subtitle preview stays in view while the options below it scroll
                if (cat == "subtitles") { SubtitlePreview(s); Spacer(Modifier.height(12.dp)) }
                val rowMod = Modifier.focusProperties { start = back }
                val open: (Picker) -> Unit = { picker = it }
                // a long list keeps the highlighted option in the middle and slides under it (as the side
                // panels do), instead of the highlight running to the bottom and the list jumping
                CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides CenterPivot) {
                Column(
                    Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(bottom = Ui.Edge),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    when (cat) {
                        "account" -> AccountPane(session?.displayName, panelFirst, rowMod, signIn) { appState.logout(signedOut) }
                        "subscriptions" -> SubscriptionsPane(session != null, s.preferArabicTitles, panelFirst, rowMod, appState, signIn)
                        "playback" -> PlaybackPane(s, panelFirst, rowMod, appState)
                        "subtitles" -> SubtitlesPane(s, panelFirst, rowMod, appState)
                        "pictures" -> PicturesPane(s, panelFirst, rowMod, appState)
                        "home" -> HomeRowsPane(s, panelFirst, rowMod, appState)
                        "language" -> LanguagePane(s, panelFirst, rowMod, appState, open)
                        "about" -> AboutPane(panelFirst, rowMod)
                    }
                }
                }
            }
        }
        // ---------- choice panel (shared side panel) ----------
        PickerOverlay(picker) { picker = null }
    }
}

@Composable
private fun CategoryItem(c: SettingsCategory, selected: Boolean, modifier: Modifier, onFocus: () -> Unit, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    LaunchedEffect(focused) { if (focused) onFocus() }
    val bg by animateColorAsState(
        when { focused -> Color.White; selected -> C.SurfaceHi; else -> Color.Transparent }, tween(Motion.HIGHLIGHT_MS), label = "catBg",
    )
    val fg = if (focused) Color.Black else if (selected) Color.White else C.TextDim
    Row(
        modifier.fillMaxWidth().padding(vertical = 2.dp).clip(Ui.ShapeM).background(bg)
            .pageSpot().clickable(interactionSource = source, indication = null, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(c.icon, null, tint = fg, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(14.dp))
        Text(t(c.label), color = fg, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

// ------------------------------------------------------------------ panes

@Composable
private fun AccountPane(name: String?, first: SafeRequester, rowMod: Modifier, signIn: () -> Unit, signOut: () -> Unit) {
    if (name != null) {
        OptionRow(t("Signed in as"), value = name)
        OptionRow(t("Sign out"), rowMod.safeRequester(first), chevron = true, onClick = signOut)
    } else {
        OptionRow(t("Not signed in"), sub = t("Sign in to sync My List, Favourites and History with the website and phone app."))
        OptionRow(t("Sign in"), rowMod.safeRequester(first), chevron = true, onClick = signIn)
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
        OptionRow(t("Not signed in"), sub = t("Sign in to subscribe to series and manage them here."))
        OptionRow(t("Sign in"), rowMod.safeRequester(first), chevron = true, onClick = signIn)
        return
    }
    val repo = com.cinematv.app.CinemaApp.instance.repo
    var listed by remember { mutableStateOf(repo.cachedSubscriptions().orEmpty()) }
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
    val on by repo.subscribedShows.collectAsStateWithLifecycle()
    Text(
        t("The official Cinemana app announces new episodes of these series.") + com.cinematv.app.ui.Labels.SEP + t("OK: on / off"),
        style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 4.dp, bottom = 8.dp),
    )
    when (val st = state) {
        Load.Loading -> Text(t("Loading…"), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 4.dp))
        is Load.Err -> OptionRow(
            t("Couldn't load your subscriptions"), rowMod.safeRequester(first), sub = st.message + com.cinematv.app.ui.Labels.SEP + t("OK: try again"),
        ) { nonce++ }
        is Load.Ok -> {
            if (listed.isEmpty()) Text(
                t("None yet. To subscribe to a series, open it and choose Subscribe."),
                style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 4.dp),
            )
            listed.forEachIndexed { i, v ->
                val id = v.showId
                val subscribed = on?.contains(id) == true
                OptionRow(
                    v.title(ar).ifBlank { t("Untitled show") }, if (i == 0) rowMod.safeRequester(first) else rowMod,
                    value = v.year?.takeIf { it.isNotBlank() && it != "0" }, switch = subscribed,
                ) { app.setSubscribed(id, !subscribed) }
            }
        }
    }
}

@Composable
private fun PlaybackPane(s: AppSettings, first: SafeRequester, rowMod: Modifier, app: AppStateViewModel) {
    OptionRow(
        t("Autoplay next episode"), rowMod.safeRequester(first), switch = s.autoplayNext,
        sub = t("Starts the next episode when one ends"),
    ) { app.update { it.copy(autoplayNext = !it.autoplayNext) } }
    // Cinemana's own family filter (off by default, as in the official app): the scenes it marks are
    // skipped while watching. Intros are something else (below).
    OptionRow(
        t("Skip inappropriate scenes"), rowMod, switch = s.skipMarkedScenes,
        sub = t("Scenes Cinemana marks as unsuitable for families are skipped, on titles that have them"),
    ) { app.update { it.copy(skipMarkedScenes = !it.skipMarkedScenes) } }
    // Intros are skipped automatically only for shows you chose (in the player: More → "Skip this
    // show's intros"), so it never quietly applies to everything.
    val stores = com.cinematv.app.CinemaApp.instance.stores
    val prefs by stores.allShowPrefs.collectAsStateWithLifecycle(emptyMap())
    // a show switched off here stays listed (switched off) until you leave, so the highlight never jumps
    var listed by remember { mutableStateOf(emptyList<String>()) }
    LaunchedEffect(prefs) { listed = listed + prefs.filterValues { it.autoSkipIntro }.keys.filter { it !in listed } }
    val scope = rememberCoroutineScope()
    Text(
        t("Shows that skip intros"), style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.padding(start = 4.dp, top = 14.dp, bottom = 2.dp),
    )
    if (listed.isEmpty()) Text(
        t("None. While watching a show, turn it on in More → “Skip this show's intros”."),
        style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 4.dp, bottom = 6.dp),
    )
    listed.forEach { id ->
        val p = prefs[id]
        OptionRow(p?.title?.takeIf { it.isNotBlank() } ?: t("Untitled show"), rowMod, switch = p?.autoSkipIntro == true) {
            val on = p?.autoSkipIntro != true
            scope.launch { stores.saveShowPrefs(id) { it.copy(autoSkipIntro = on) } }
        }
    }
}

/** Sharp backgrounds and posters (TMDB / TVmaze), and how backgrounds change. */
@Composable
private fun PicturesPane(s: AppSettings, first: SafeRequester, rowMod: Modifier, app: AppStateViewModel) {
    OptionRow(
        t("Sharp backgrounds"), rowMod.safeRequester(first), switch = s.hdBackdrops,
        sub = t("Clear full-size background pictures for movies and shows. Off: Cinemana's own picture."),
    ) { app.update { it.copy(hdBackdrops = !it.hdBackdrops) } }
    OptionRow(
        t("Change background pictures"), rowMod, switch = s.backdropTurns && s.hdBackdrops,
        sub = if (!s.hdBackdrops) t("Needs sharp backgrounds") else if (s.backdropTurns) t("Several pictures take turns") else t("One picture, a different one each time"),
    ) { if (s.hdBackdrops) app.update { it.copy(backdropTurns = !it.backdropTurns) } }
    OptionRow(
        t("Change every"), rowMod, value = "\u2066${s.backdropSeconds}\u2069 " + t("seconds"),
        sub = if (s.hdBackdrops && s.backdropTurns) t("◀ ▶ to change") else t("Needs pictures that take turns"),
        onAdjust = { d -> if (s.hdBackdrops && s.backdropTurns) app.update { it.copy(backdropSeconds = stepSeconds(it.backdropSeconds, d)) } },
    )
    OptionRow(
        t("Sharp posters"), rowMod, switch = s.hdPosters,
        sub = t("Clear posters on the cards (TMDB). Off: Cinemana's own posters."),
    ) { app.update { it.copy(hdPosters = !it.hdPosters) } }
    OptionRow(
        t("Season posters"), rowMod, switch = s.seasonPosters && s.hdPosters,
        sub = if (!s.hdPosters) t("Needs sharp posters")
            else if (s.seasonPosters) t("A series card shows its season's poster (the show's when the season has none)")
            else t("A series card always shows the show's main poster"),
    ) { if (s.hdPosters) app.update { it.copy(seasonPosters = !it.seasonPosters) } }
    // is TMDB working on this TV? Checked when this page opens; OK checks again.
    val repo = com.cinematv.app.CinemaApp.instance.repo
    var nonce by remember { mutableIntStateOf(0) }
    val status by produceState<String?>(null, nonce) {
        value = null
        value = runCatching { repo.backdrops.check() }.getOrElse { "net:" + it.javaClass.simpleName }
    }
    val st = status
    OptionRow(
        t("TMDB pictures"), rowMod,
        value = when (st) {
            null -> t("Checking…"); "ok" -> t("Working"); "nokey" -> t("No key in this version")
            "badkey" -> t("Key not accepted"); "images" -> t("Pictures blocked"); else -> t("Can't reach TMDB")
        },
        sub = when (st) {
            null -> null
            "ok" -> t("Sharp posters and movie backgrounds come from here")
            "nokey" -> t("The TMDB_API_KEY secret didn't reach the build (check build.yml on GitHub)")
            "badkey" -> t("Check the TMDB_API_KEY secret on GitHub")
            "images" -> t("TMDB answers, but its pictures can't be downloaded on this network")
            else -> st.removePrefix("net:") + com.cinematv.app.ui.Labels.SEP + t("OK: check again")
        },
    ) { nonce++ }
}

private val SECONDS = listOf(5, 7, 9, 12, 15, 20, 30, 45, 60)
private fun stepSeconds(cur: Int, d: Int): Int {
    val i = SECONDS.indexOfFirst { it >= cur }.let { if (it < 0) SECONDS.lastIndex else it }
    return SECONDS[(i + d).coerceIn(0, SECONDS.lastIndex)]
}

private fun stepF(v: Float, delta: Float, min: Float, max: Float): Float =
    (Math.round((v + delta) * 100f) / 100f).coerceIn(min, max)

@Composable
private fun SubtitlesPane(s: AppSettings, first: SafeRequester, rowMod: Modifier, app: AppStateViewModel) {
    // Every value changes right here with ◀ ▶; the preview above shows the result at once.
    OptionRow(t("Subtitles"), rowMod.safeRequester(first), switch = s.subtitlesEnabled, sub = t("On by default")) {
        app.update { it.copy(subtitlesEnabled = !it.subtitlesEnabled) }
    }
    OptionRow(t("Text size"), rowMod, value = "\u2066${Math.round(s.subtitleScale * 100)}%\u2069",
        onAdjust = { d -> app.update { it.copy(subtitleScale = stepF(it.subtitleScale, 0.05f * d, 0.5f, 1.4f)) } })
    OptionRow(t("Background"), rowMod, value = if (s.subBgOpacity <= 0f) t("Off") else "\u2066${Math.round(s.subBgOpacity * 100)}%\u2069",
        onAdjust = { d -> app.update { it.copy(subBgOpacity = stepF(it.subBgOpacity, 0.1f * d, 0f, 1f)) } })
    val colors = listOf("white", "yellow", "cyan")
    val colorLabel = mapOf("white" to t("White"), "yellow" to t("Yellow"), "cyan" to t("Cyan"))
    OptionRow(t("Colour"), rowMod, value = colorLabel[s.subColor] ?: t("White"),
        onAdjust = { d ->
            app.update {
                val i = (colors.indexOf(it.subColor).coerceAtLeast(0) + d + colors.size) % colors.size
                it.copy(subColor = colors[i])
            }
        })
    OptionRow(t("Line spacing"), rowMod, value = "\u2066×%.2f\u2069".format(s.subLineSpacing),
        onAdjust = { d -> app.update { it.copy(subLineSpacing = stepF(it.subLineSpacing, 0.05f * d, 0.9f, 2.0f)) } })
    val liftPct = Math.round(s.subLift * 100)
    OptionRow(t("Position"), rowMod, value = when { liftPct == 0 -> t("Default"); liftPct > 0 -> "\u2066↑ $liftPct%\u2069"; else -> "\u2066↓ ${-liftPct}%\u2069" },
        onAdjust = { d -> app.update { it.copy(subLift = stepF(it.subLift, 0.01f * d, -0.06f, 0.5f)) } })
    OptionRow(t("Reset to default"), rowMod, icon = Icons.Default.RestartAlt) {
        app.update { it.copy(subtitleScale = 1f, subBgOpacity = 0f, subLineSpacing = 1.25f, subColor = "white", subLift = 0f) }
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
            val size = (24f * s.subtitleScale * k).sp
            val textH = 24f * s.subtitleScale * k * s.subLineSpacing * 2f + 12f * k
            // a very high position is shown at the top of this strip
            val bottom = ((40f + screen.screenHeightDp * s.subLift) * k).coerceAtMost(h.value - textH - 6f).coerceAtLeast(2f).dp
            Box(Modifier.fillMaxSize().padding(bottom = bottom, start = 12.dp, end = 12.dp), contentAlignment = Alignment.BottomCenter) {
                if (s.subtitlesEnabled) Text(
                    "Where were you last night?\nأين كنت الليلة الماضية؟",
                    color = when (s.subColor) { "yellow" -> Color(0xFFFFE14D); "cyan" -> Color(0xFF7FE7FF); else -> Color.White },
                    fontSize = size, lineHeight = size * s.subLineSpacing, textAlign = TextAlign.Center, fontWeight = FontWeight.SemiBold,
                    style = androidx.compose.ui.text.TextStyle(
                        shadow = androidx.compose.ui.graphics.Shadow(Color.Black, androidx.compose.ui.geometry.Offset(0f, 1f), if (s.subBgOpacity < 0.3f) 6f else 1f),
                    ),
                    modifier = Modifier
                        .background(Color.Black.copy(alpha = s.subBgOpacity), RoundedCornerShape((6 * k).coerceAtLeast(2f).dp))
                        .padding(horizontal = (14 * k).dp, vertical = (6 * k).dp),
                )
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
    OptionRow(t("App language"), rowMod.safeRequester(first), value = if (s.arabicUi) "العربية" else "English", chevron = true) {
        open(Picker(t("App language"), langs, if (s.arabicUi) "ar" else "en") { v -> app.update { it.copy(arabicUi = v == "ar") } })
    }
    val titles = listOf("en" to t("English titles"), "ar" to t("Arabic titles"))
    OptionRow(t("Titles"), rowMod, value = if (s.preferArabicTitles) t("Arabic titles") else t("English titles"), chevron = true) {
        open(Picker(t("Titles"), titles, if (s.preferArabicTitles) "ar" else "en") { v -> app.update { it.copy(preferArabicTitles = v == "ar") } })
    }
    OptionRow(t("Home rows language"), rowMod, value = (langs.firstOrNull { it.first == s.contentLang } ?: langs[0]).second, chevron = true) {
        open(Picker(t("Home rows language"), langs, s.contentLang) { v -> app.update { it.copy(contentLang = v) } })
    }
    val filters = listOf("0" to t("Default"), "1" to t("All"), "2" to t("Family"), "3" to t("Kids"))
    OptionRow(t("Content filter"), rowMod, value = filters.firstOrNull { it.first == s.parentalLevel }?.second ?: t("Default"), chevron = true) {
        open(Picker(t("Content filter"), filters, s.parentalLevel) { v -> app.update { it.copy(parentalLevel = v) } })
    }
}

@Composable
private fun AboutPane(first: SafeRequester, rowMod: Modifier) {
    val scope = rememberCoroutineScope()
    OptionRow(t("Version"), value = com.cinematv.app.BuildConfig.VERSION_NAME)
    OptionRow(
        if (UpdateUi.checking) t("Checking…") else t("Check for updates"), rowMod.safeRequester(first),
        sub = UpdateUi.lastResult, chevron = true,
    ) { if (!UpdateUi.checking) scope.launch { UpdateUi.check(manual = true) } }
    // Credits for the picture and episode data (required by both services)
    Spacer(Modifier.height(18.dp))
    Text(t("Credits"), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 4.dp, bottom = 8.dp))
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 4.dp)) {
        // TMDB's wordmark in its own colours (kept smaller than the app's logo, as TMDB asks)
        Text(
            "TMDB", color = Color(0xFF0D253F), fontWeight = FontWeight.Black, fontSize = 14.sp,
            modifier = Modifier
                .background(androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(Color(0xFF90CEA1), Color(0xFF01B4E4))), RoundedCornerShape(6.dp))
                .padding(horizontal = 10.dp, vertical = 3.dp),
        )
        Spacer(Modifier.width(12.dp))
        Text(
            "This product uses the TMDB API but is not endorsed or certified by TMDB.",
            style = MaterialTheme.typography.bodyMedium, color = C.TextDim,
        )
    }
    Spacer(Modifier.height(8.dp))
    Text(
        t("Episode names and show pictures: TVmaze (tvmaze.com), CC BY-SA."),
        style = MaterialTheme.typography.bodyMedium, color = C.TextDim, modifier = Modifier.padding(start = 4.dp),
    )
}

// ------------------------------------------------------------------ Home rows editor

/** Show / hide each Home row and move it up or down. OK = show/hide, ▲▼ = move. */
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
    fun label(key: String) = when (key) {
        HOME_CONTINUE, HOME_RECENT, "Featured", com.cinematv.app.data.repo.HOME_NEW, com.cinematv.app.data.repo.HOME_COLLECTIONS -> t(key)
        HOME_BYW1 -> t("Because you watched") + " … (1)"
        HOME_BYW2 -> t("Because you watched") + " … (2)"
        else -> key
    }

    Text(
        t("OK: show / hide") + com.cinematv.app.ui.Labels.SEP + t("▲ ▼: move"),
        style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 4.dp, bottom = 8.dp),
    )
    ordered.forEachIndexed { i, key ->
        val hidden = key in s.homeHidden
        val isNew = seenAtOpen.isNotEmpty() && key !in seenAtOpen
        HomeRowItem(
            label(key), hidden, isNew,
            modifier = if (i == 0) rowMod.safeRequester(first) else rowMod,
            onToggle = { app.update { it.copy(homeHidden = if (hidden) it.homeHidden - key else it.homeHidden + key) } },
            onUp = { if (i > 0) save(ordered.toMutableList().also { l -> l[i] = l[i - 1]; l[i - 1] = key }) },
            onDown = { if (i < ordered.lastIndex) save(ordered.toMutableList().also { l -> l[i] = l[i + 1]; l[i + 1] = key }) },
        )
    }
    Spacer(Modifier.height(10.dp))
    OptionRow(t("Reset"), rowMod, sub = t("Show every row in Cinemana's order")) {
        app.update { it.copy(homeOrder = emptyList(), homeHidden = emptySet()) }
    }
}

@Composable
private fun HomeRowItem(
    label: String, hidden: Boolean, isNew: Boolean, modifier: Modifier,
    onToggle: () -> Unit, onUp: () -> Unit, onDown: () -> Unit,
) {
    var rowFocus by remember { mutableStateOf(false) }
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val bg by animateColorAsState(if (focused) Color.White else C.Surface, tween(Motion.HIGHLIGHT_MS), label = "hrBg")
    val fg = when { focused -> Color.Black; hidden -> C.TextFaint; else -> C.Text }
    Row(
        Modifier.fillMaxWidth().onFocusChanged { rowFocus = it.hasFocus },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier.weight(1f).clip(Ui.ShapeM).background(bg)
                .pageSpot().clickable(interactionSource = source, indication = null, onClick = onToggle)
                .padding(horizontal = 18.dp, vertical = 13.dp),      // as tall as the other option rows
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ToggleSwitch(!hidden, focused)
            Spacer(Modifier.width(16.dp))
            Text(
                label, color = fg, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                textDecoration = if (hidden) TextDecoration.LineThrough else null, modifier = Modifier.weight(1f, fill = false),
            )
            if (isNew) {
                Spacer(Modifier.width(10.dp))
                // a badge like the cards' (UP NEXT, NEW EPISODE), in red
                Text(
                    t("NEW"), style = Txt.badge, color = Color.White, maxLines = 1,
                    modifier = Modifier.background(C.Accent, Ui.ShapeS).padding(horizontal = 7.dp, vertical = 2.dp),
                )
            }
        }
        Spacer(Modifier.width(10.dp))
        // ▲▼ sit next to the row and only light up while that row is highlighted
        Row(Modifier.graphicsLayer { alpha = if (rowFocus) 1f else 0.28f }, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SmallArrow(Icons.Default.KeyboardArrowUp, t("Move up"), onUp)
            SmallArrow(Icons.Default.KeyboardArrowDown, t("Move down"), onDown)
        }
    }
}

@Composable
private fun SmallArrow(icon: ImageVector, description: String, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    // like the other round buttons: it lights up and grows the same way
    val bg by animateColorAsState(if (focused) Color.White else C.SurfaceHi, tween(Motion.HIGHLIGHT_MS), label = "arrowBg")
    val scale by androidx.compose.animation.core.animateFloatAsState(if (focused) Motion.GROW_ROUND else 1f, Motion.Grow, label = "arrow")
    Box(
        Modifier.size(34.dp).graphicsLayer { scaleX = scale; scaleY = scale }.clip(Ui.Pill).background(bg)
            .pageSpot().clickable(interactionSource = source, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, description, tint = if (focused) Color.Black else Color.White, modifier = Modifier.size(22.dp))
    }
}

@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.cinematv.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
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
import com.cinematv.app.ui.theme.C
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** A list of choices shown in the side panel. */
private class Picker(
    val title: String,
    val options: List<Pair<String, String>>,   // value -> label
    val selected: String,
    val onPick: (String) -> Unit,
)

private data class SettingsCategory(val key: String, val label: String, val icon: ImageVector)

private val categories = listOf(
    SettingsCategory("account", "Account", Icons.Default.Person),
    SettingsCategory("playback", "Playback", Icons.Default.PlayCircle),
    SettingsCategory("subtitles", "Subtitles", Icons.Default.Subtitles),
    SettingsCategory("home", "Home rows", Icons.Default.ViewList),
    SettingsCategory("language", "Language & content", Icons.Default.Language),
    SettingsCategory("about", "About & updates", Icons.Default.Info),
)

/**
 * Two panes, like the system settings on Fire TV: categories on the left, that category's options
 * on the right (one slim row each, current value on the right). Choices open in a side panel.
 */
@Composable
fun SettingsSection(appState: AppStateViewModel, signIn: () -> Unit, signedOut: () -> Unit) {
    val s by appState.settings.collectAsStateWithLifecycle()
    val session by appState.session.collectAsStateWithLifecycle()
    var cat by rememberSaveable { mutableStateOf("account") }
    var picker by remember { mutableStateOf<Picker?>(null) }
    val requesters = remember { categories.associate { it.key to FocusRequester() } }
    val panelFirst = remember { FocusRequester() }

    // Always opens with the highlight on the first category.
    LaunchedEffect(Unit) { delay(60); runCatching { requesters.getValue(cat).requestFocus() } }
    androidx.activity.compose.BackHandler(enabled = picker != null) { picker = null }
    // When the choice panel closes, the highlight goes back to the row that opened it.
    var wasOpen by remember { mutableStateOf(false) }
    LaunchedEffect(picker) {
        if (picker != null) wasOpen = true
        else if (wasOpen) { wasOpen = false; delay(60); runCatching { SettingsFocus.last?.requestFocus() } }
    }

    Box(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxSize().padding(top = 32.dp)) {
            // ---------- categories ----------
            Column(Modifier.width(320.dp).fillMaxHeight().padding(start = 40.dp, end = 16.dp)) {
                Text(t("Settings"), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(start = 12.dp, bottom = 18.dp))
                categories.forEachIndexed { i, c ->
                    CategoryItem(
                        c, selected = c.key == cat,
                        modifier = Modifier.focusRequester(requesters.getValue(c.key)).focusProperties {
                            if (i == 0) up = FocusRequester.Cancel
                            if (i == categories.lastIndex) down = FocusRequester.Cancel
                            right = panelFirst
                        },
                        onFocus = { cat = c.key },
                    ) { runCatching { panelFirst.requestFocus() } }
                }
            }
            Box(Modifier.width(1.dp).fillMaxHeight().padding(vertical = 8.dp).background(C.SurfaceHi))
            // ---------- options of the selected category ----------
            Box(Modifier.weight(1f).fillMaxHeight()) {
                val back = requesters.getValue(cat)
                val rowMod = Modifier.focusProperties { left = back }
                val open: (Picker) -> Unit = { picker = it }
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 32.dp, end = 56.dp, bottom = 48.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        t(categories.first { it.key == cat }.label), style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.padding(start = 4.dp, top = 4.dp, bottom = 14.dp),
                    )
                    when (cat) {
                        "account" -> AccountPane(session?.displayName, panelFirst, rowMod, signIn) { appState.logout(signedOut) }
                        "playback" -> PlaybackPane(s, panelFirst, rowMod, appState)
                        "subtitles" -> SubtitlesPane(s, panelFirst, rowMod, appState, open)
                        "home" -> HomeRowsPane(s, panelFirst, rowMod, appState)
                        "language" -> LanguagePane(s, panelFirst, rowMod, appState, open)
                        "about" -> AboutPane(panelFirst, rowMod)
                    }
                }
            }
        }
        // ---------- choice panel ----------
        AnimatedVisibility(
            visible = picker != null,
            enter = fadeIn(tween(160)),
            exit = fadeOut(tween(140)),
        ) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)))
        }
        AnimatedVisibility(
            visible = picker != null,
            enter = slideInHorizontally(tween(220)) { it / 2 } + fadeIn(tween(220)),
            exit = slideOutHorizontally(tween(160)) { it / 2 } + fadeOut(tween(160)),
            modifier = Modifier.align(Alignment.CenterEnd),
        ) {
            var last by remember { mutableStateOf<Picker?>(null) }
            picker?.let { last = it }
            last?.let { p -> ChoicePanel(p) { v -> p.onPick(v); picker = null } }
        }
    }
}

@Composable
private fun CategoryItem(c: SettingsCategory, selected: Boolean, modifier: Modifier, onFocus: () -> Unit, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    LaunchedEffect(focused) { if (focused) onFocus() }
    val bg by animateColorAsState(
        when { focused -> Color.White; selected -> C.SurfaceHi; else -> Color.Transparent }, tween(150), label = "catBg",
    )
    val fg = if (focused) Color.Black else if (selected) Color.White else C.TextDim
    Row(
        modifier.fillMaxWidth().padding(vertical = 2.dp).clip(RoundedCornerShape(10.dp)).background(bg)
            .clickable(interactionSource = source, indication = null, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(c.icon, null, tint = fg, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(14.dp))
        Text(t(c.label), color = fg, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

private object SettingsFocus { var last: FocusRequester? = null }

/** One slim option row: name on the left, value (or a switch) on the right. */
@Composable
private fun SettingRow(
    label: String,
    modifier: Modifier = Modifier,
    value: String? = null,
    sub: String? = null,
    switch: Boolean? = null,
    chevron: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val self = remember { FocusRequester() }
    val bg by animateColorAsState(if (focused) Color.White else C.Surface, tween(140), label = "rowBg")
    val fg = if (focused) Color.Black else C.Text
    val dim = if (focused) Color.Black.copy(alpha = 0.65f) else C.TextDim
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(bg)
            .then(
                if (onClick != null) Modifier.focusRequester(self)
                    .clickable(interactionSource = source, indication = null) { SettingsFocus.last = self; onClick() }
                else Modifier
            )
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, color = fg, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            sub?.let { Text(it, color = dim, style = MaterialTheme.typography.bodyMedium, maxLines = 2) }
        }
        if (value != null) Text(value, color = dim, style = MaterialTheme.typography.bodyLarge, maxLines = 1)
        if (switch != null) Switch(switch, focused)
        if (chevron) Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = dim, modifier = Modifier.padding(start = 6.dp).size(22.dp))
    }
}

@Composable
private fun Switch(on: Boolean, focused: Boolean) {
    val track by animateColorAsState(if (on) C.Accent else if (focused) Color(0xFFBDBDC4) else C.SurfaceHi, tween(160), label = "track")
    val offset by androidx.compose.animation.core.animateDpAsState(if (on) 20.dp else 0.dp, tween(160), label = "knob")
    Box(Modifier.width(46.dp).height(26.dp).clip(RoundedCornerShape(50)).background(track).padding(3.dp)) {
        Box(Modifier.offset(x = offset).size(20.dp).clip(RoundedCornerShape(50)).background(Color.White))
    }
}

@Composable
private fun ChoicePanel(p: Picker, onPick: (String) -> Unit) {
    val first = remember { FocusRequester() }
    LaunchedEffect(p) { delay(40); runCatching { first.requestFocus() } }
    Column(
        Modifier.width(400.dp).fillMaxHeight().background(C.Surface).padding(horizontal = 24.dp, vertical = 40.dp),
    ) {
        Text(p.title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(start = 6.dp, bottom = 18.dp))
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val start = p.options.indexOfFirst { it.first == p.selected }.coerceAtLeast(0)
            p.options.forEachIndexed { i, (value, label) ->
                val source = remember { MutableInteractionSource() }
                val focused by source.collectIsFocusedAsState()
                val fg = if (focused) Color.Black else C.Text
                Row(
                    Modifier.fillMaxWidth()
                        .then(if (i == start) Modifier.focusRequester(first) else Modifier)
                        .focusProperties {
                            left = FocusRequester.Cancel; right = FocusRequester.Cancel
                            if (i == 0) up = FocusRequester.Cancel
                            if (i == p.options.lastIndex) down = FocusRequester.Cancel
                        }
                        .clip(RoundedCornerShape(10.dp)).background(if (focused) Color.White else Color.Transparent)
                        .clickable(interactionSource = source, indication = null) { onPick(value) }
                        .padding(horizontal = 16.dp, vertical = 13.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(label, color = fg, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    if (value == p.selected) Icon(Icons.Default.Check, null, tint = if (focused) Color.Black else C.Accent, modifier = Modifier.size(22.dp))
                }
            }
        }
    }
}

// ------------------------------------------------------------------ panes

@Composable
private fun AccountPane(name: String?, first: FocusRequester, rowMod: Modifier, signIn: () -> Unit, signOut: () -> Unit) {
    if (name != null) {
        SettingRow(t("Signed in as"), value = name)
        SettingRow(t("Sign out"), rowMod.focusRequester(first), chevron = true, onClick = signOut)
    } else {
        SettingRow(t("Not signed in"), sub = t("Sign in to sync My List, Favourites and History with the website and phone app."))
        SettingRow(t("Sign in"), rowMod.focusRequester(first), chevron = true, onClick = signIn)
    }
}

@Composable
private fun PlaybackPane(s: AppSettings, first: FocusRequester, rowMod: Modifier, app: AppStateViewModel) {
    SettingRow(
        t("Autoplay next episode"), rowMod.focusRequester(first), switch = s.autoplayNext,
        sub = t("Starts the next episode when one ends"),
    ) { app.update { it.copy(autoplayNext = !it.autoplayNext) } }
    SettingRow(
        t("Skip intros automatically"), rowMod, switch = s.autoSkipIntro,
        sub = t("When off, a Skip intro button appears instead"),
    ) { app.update { it.copy(autoSkipIntro = !it.autoSkipIntro) } }
}

@Composable
private fun SubtitlesPane(s: AppSettings, first: FocusRequester, rowMod: Modifier, app: AppStateViewModel, open: (Picker) -> Unit) {
    SubtitlePreview(s)
    Spacer(Modifier.height(8.dp))
    SettingRow(t("Subtitles"), rowMod.focusRequester(first), switch = s.subtitlesEnabled, sub = t("On by default")) {
        app.update { it.copy(subtitlesEnabled = !it.subtitlesEnabled) }
    }
    val sizes = listOf(50, 60, 70, 80, 90, 100, 110, 120, 130, 140)
    val curSize = Math.round(s.subtitleScale * 100)
    SettingRow(t("Text size"), rowMod, value = "$curSize%", chevron = true) {
        open(Picker(t("Text size"), sizes.map { "$it" to "$it%" }, sizes.minBy { kotlin.math.abs(it - curSize) }.toString()) { v ->
            app.update { it.copy(subtitleScale = v.toInt() / 100f) }
        })
    }
    val bgs = listOf(0, 25, 50, 75, 100)
    val curBg = Math.round(s.subBgOpacity * 100)
    SettingRow(t("Background"), rowMod, value = if (curBg <= 0) t("Off") else "$curBg%", chevron = true) {
        open(Picker(t("Background"), bgs.map { "$it" to if (it == 0) t("Off") else "$it%" }, bgs.minBy { kotlin.math.abs(it - curBg) }.toString()) { v ->
            app.update { it.copy(subBgOpacity = v.toInt() / 100f) }
        })
    }
    val colours = listOf("white" to t("White"), "yellow" to t("Yellow"), "cyan" to t("Cyan"))
    SettingRow(t("Colour"), rowMod, value = colours.firstOrNull { it.first == s.subColor }?.second ?: t("White"), chevron = true) {
        open(Picker(t("Colour"), colours, s.subColor) { v -> app.update { it.copy(subColor = v) } })
    }
    Text(
        t("Line spacing and position can be changed while watching (More → Subtitle style)."),
        style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 4.dp, top = 8.dp),
    )
}

/** Live preview: the same size, colour and background the player will use. */
@Composable
private fun SubtitlePreview(s: AppSettings) {
    Box(
        Modifier.fillMaxWidth().height(150.dp).clip(RoundedCornerShape(12.dp))
            .background(Brush.linearGradient(listOf(Color(0xFF2B3A55), Color(0xFF6B4E3D), Color(0xFF1C2230)))),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Text(
            t("This is how subtitles will look"),
            color = when (s.subColor) { "yellow" -> Color(0xFFFFE14D); "cyan" -> Color(0xFF7FE7FF); else -> Color.White },
            fontSize = (22f * s.subtitleScale).sp, textAlign = TextAlign.Center, fontWeight = FontWeight.Medium,
            style = androidx.compose.ui.text.TextStyle(
                shadow = androidx.compose.ui.graphics.Shadow(Color.Black, androidx.compose.ui.geometry.Offset(0f, 2f), if (s.subBgOpacity < 0.3f) 10f else 2f),
            ),
            modifier = Modifier.padding(bottom = 18.dp)
                .background(Color.Black.copy(alpha = s.subBgOpacity), RoundedCornerShape(6.dp))
                .padding(horizontal = 10.dp, vertical = 3.dp),
        )
    }
}

@Composable
private fun LanguagePane(s: AppSettings, first: FocusRequester, rowMod: Modifier, app: AppStateViewModel, open: (Picker) -> Unit) {
    val langs = listOf("en" to "English", "ar" to "العربية")
    SettingRow(t("App language"), rowMod.focusRequester(first), value = if (s.arabicUi) "العربية" else "English", chevron = true) {
        open(Picker(t("App language"), langs, if (s.arabicUi) "ar" else "en") { v -> app.update { it.copy(arabicUi = v == "ar") } })
    }
    val titles = listOf("en" to t("English titles"), "ar" to t("Arabic titles"))
    SettingRow(t("Titles"), rowMod, value = if (s.preferArabicTitles) t("Arabic titles") else t("English titles"), chevron = true) {
        open(Picker(t("Titles"), titles, if (s.preferArabicTitles) "ar" else "en") { v -> app.update { it.copy(preferArabicTitles = v == "ar") } })
    }
    SettingRow(t("Home rows language"), rowMod, value = (langs.firstOrNull { it.first == s.contentLang } ?: langs[0]).second, chevron = true) {
        open(Picker(t("Home rows language"), langs, s.contentLang) { v -> app.update { it.copy(contentLang = v) } })
    }
    val filters = listOf("0" to t("Default"), "1" to t("All"), "2" to t("Family"), "3" to t("Kids"))
    SettingRow(t("Content filter"), rowMod, value = filters.firstOrNull { it.first == s.parentalLevel }?.second ?: t("Default"), chevron = true) {
        open(Picker(t("Content filter"), filters, s.parentalLevel) { v -> app.update { it.copy(parentalLevel = v) } })
    }
}

@Composable
private fun AboutPane(first: FocusRequester, rowMod: Modifier) {
    val scope = rememberCoroutineScope()
    SettingRow(t("Version"), value = com.cinematv.app.BuildConfig.VERSION_NAME)
    SettingRow(
        if (UpdateUi.checking) t("Checking…") else t("Check for updates"), rowMod.focusRequester(first),
        sub = UpdateUi.lastResult, chevron = true,
    ) { if (!UpdateUi.checking) scope.launch { UpdateUi.check(manual = true) } }
}

// ------------------------------------------------------------------ Home rows editor

/** Show / hide each Home row and move it up or down. OK = show/hide, ▲▼ = move. */
@Composable
private fun HomeRowsPane(s: AppSettings, first: FocusRequester, rowMod: Modifier, app: AppStateViewModel) {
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
        HOME_CONTINUE, HOME_RECENT, "Featured" -> t(key)
        HOME_BYW1 -> t("Because you watched") + " … (1)"
        HOME_BYW2 -> t("Because you watched") + " … (2)"
        else -> key
    }

    Text(
        t("OK: show / hide") + "   ·   " + t("▲ ▼: move"),
        style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 4.dp, bottom = 8.dp),
    )
    ordered.forEachIndexed { i, key ->
        val hidden = key in s.homeHidden
        val isNew = seenAtOpen.isNotEmpty() && key !in seenAtOpen
        HomeRowItem(
            label(key), hidden, isNew,
            modifier = if (i == 0) rowMod.focusRequester(first) else rowMod,
            onToggle = { app.update { it.copy(homeHidden = if (hidden) it.homeHidden - key else it.homeHidden + key) } },
            onUp = { if (i > 0) save(ordered.toMutableList().also { l -> l[i] = l[i - 1]; l[i - 1] = key }) },
            onDown = { if (i < ordered.lastIndex) save(ordered.toMutableList().also { l -> l[i] = l[i + 1]; l[i + 1] = key }) },
        )
    }
    Spacer(Modifier.height(10.dp))
    SettingRow(t("Reset"), rowMod, sub = t("Show every row in Cinemana's order")) {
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
    val bg by animateColorAsState(if (focused) Color.White else C.Surface, tween(140), label = "hrBg")
    val fg = when { focused -> Color.Black; hidden -> C.TextFaint; else -> C.Text }
    Row(
        Modifier.fillMaxWidth().onFocusChanged { rowFocus = it.hasFocus },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier.weight(1f).clip(RoundedCornerShape(12.dp)).background(bg)
                .clickable(interactionSource = source, indication = null, onClick = onToggle)
                .padding(horizontal = 18.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Switch(!hidden, focused)
            Spacer(Modifier.width(16.dp))
            Text(
                label, color = fg, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                textDecoration = if (hidden) TextDecoration.LineThrough else null, modifier = Modifier.weight(1f, fill = false),
            )
            if (isNew) {
                Spacer(Modifier.width(10.dp))
                Text(
                    t("New"), color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.background(C.Accent, RoundedCornerShape(5.dp)).padding(horizontal = 6.dp, vertical = 1.dp),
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
    Box(
        Modifier.size(34.dp).clip(RoundedCornerShape(50))
            .background(if (focused) Color.White else C.SurfaceHi)
            .border(1.dp, if (focused) Color.White else Color.Transparent, RoundedCornerShape(50))
            .clickable(interactionSource = source, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, description, tint = if (focused) Color.Black else Color.White, modifier = Modifier.size(22.dp))
    }
}

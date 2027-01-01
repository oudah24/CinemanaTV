package com.cinematv.app.screens

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.onRoot
import com.cinematv.app.ui.components.verticalStop
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.LayoutDirection
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cinematv.app.CinemaApp
import com.cinematv.app.data.repo.AccountData
import com.cinematv.app.data.repo.Owner
import com.cinematv.app.data.repo.ProgressEntry
import com.cinematv.app.data.repo.Session
import com.cinematv.app.data.repo.Unclaimed
import com.cinematv.app.ui.Strings
import com.cinematv.app.ui.components.RAIL_COLLAPSED
import com.cinematv.app.ui.components.OverlayHost
import com.cinematv.app.ui.components.RoomLight
import com.cinematv.app.ui.components.SideRail
import com.cinematv.app.ui.components.roomBackground
import com.cinematv.app.ui.screens.AppStateViewModel
import com.cinematv.app.ui.screens.BrowseSection
import com.cinematv.app.ui.screens.BrowseViewModel
import com.cinematv.app.ui.screens.SearchSection
import com.cinematv.app.ui.screens.SearchViewModel
import com.cinematv.app.ui.screens.SettingsSection
import com.cinematv.app.ui.screens.UserListSection
import com.cinematv.app.ui.screens.HistorySection
import com.cinematv.app.ui.screens.railItems
import com.cinematv.app.ui.t
import com.cinematv.app.ui.theme.CinemaTheme
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Discovery: the Search page (keyboard, suggestions, results) and a Movies page (its filters and grid), laid out as
 * MainScreen lays a page out beside the closed side menu; their data seeded in memory (what Cinemana would answer).
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class DiscoveryShots {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Before fun darkRoom() = runBlocking { RoomLight.reset() }

    @After fun english() {
        Strings.arabic = false
        runBlocking { CinemaApp.instance.stores.updateSettings { it.copy(arabicUi = false, subFont = "default") } }
    }

    /**
     * [section]'s page beside the closed side menu; the highlight on the card or key showing [focusText], if given.
     * [shows]: words the page must show before it's drawn (what a stored setting changes: the settings come from the
     * TV's files a moment after the page opens, on their own thread, and a slow machine had drawn the page before).
     */
    private fun page(
        arabic: Boolean, section: String, name: String, focusText: String? = null, shows: String? = null,
        overlay: Boolean = false, then: (() -> Unit)? = null, content: @Composable (AppStateViewModel) -> Unit,
    ) {
        Strings.arabic = arabic
        // the app's language as the TV's settings keep it (the search keyboard's letters follow it)
        runBlocking { CinemaApp.instance.stores.updateSettings { it.copy(arabicUi = arabic) } }
        compose.mainClock.autoAdvance = false
        compose.activity.setContent {
            val input = LocalInputModeManager.current
            SideEffect { input.requestInputMode(InputMode.Keyboard) }
            CompositionLocalProvider(LocalLayoutDirection provides if (arabic) LayoutDirection.Rtl else LayoutDirection.Ltr) {
                CinemaTheme {
                    val appState: AppStateViewModel = viewModel()
                    // (a page's own panel dims the side menu's strip too, as MainScreen has it)
                    val pageShade = androidx.compose.runtime.remember { androidx.compose.runtime.mutableIntStateOf(0) }
                    CompositionLocalProvider(com.cinematv.app.ui.components.LocalPageShade provides pageShade) {
                    Box(Modifier.fillMaxSize().roomBackground()) {
                        Box(Modifier.fillMaxSize().padding(start = RAIL_COLLAPSED)) { content(appState) }
                        SideRail(railItems, section, onSelect = {})
                        // (the panels and messages above everything, last in the root, as MainActivity has them)
                        if (overlay) OverlayHost()
                    }
                    }
                }
            }
        }
        compose.settle(2_400)
        if (focusText != null) {
            compose.onAllNodes(hasText(focusText, substring = true) and hasClickAction())[0].performSemanticsAction(SemanticsActions.RequestFocus)
        }
        compose.settle(1_600)
        if (then != null) { then(); compose.settle(1_600) }
        if (shows != null) {
            fun shown() = compose.onAllNodes(hasText(shows)).fetchSemanticsNodes().isNotEmpty()
            var waited = 0
            while (!shown() && waited < 8_000) { compose.settle(160); waited += 160 }
            assertTrue("the page shows “$shows”", shown())
        }
        compose.activity.window.decorView.captureRoboImage("build/screens/$name.png")
    }

    /** "the" typed: what Cinemana finds for it, seeded. */
    private fun searched(query: String) {
        val vm = ViewModelProvider(compose.activity)[SearchViewModel::class.java]
        vm.seedForTests(query, Fake.videos(0, 10))
        vm.onQuery(query)
    }

    private fun movies() {
        val vm = ViewModelProvider(compose.activity, viewModelFactory { initializer { BrowseViewModel("1") } })["browse_1", BrowseViewModel::class.java]
        vm.paged.seedForTests(Fake.videos(0, 20))
    }

    /** Search, "the" typed: the keyboard has the highlight. */
    @Test fun search() {
        searched("the")
        page(false, "search", "40-search") { SearchSection(it) {} }
    }

    /** The same in Arabic, the highlight on a result. */
    @Test fun searchArabic() {
        searched("the")
        page(true, "search", "41-search-ar", focusText = "Neon Tide") { SearchSection(it) {} }
    }

    /** Movies: its filters and grid, the highlight on the first card. */
    @Test fun moviesPage() {
        movies()
        page(false, "movies", "42-movies", focusText = "The Long Horizon") { BrowseSection("1", t("Movies"), it) {} }
    }

    /** The same in Arabic. */
    @Test fun moviesPageArabic() {
        movies()
        page(true, "movies", "43-movies-ar", focusText = "The Long Horizon") { BrowseSection("1", t("Movies"), it) {} }
    }

    /** Settings, its first page (Account, signed out), English and Arabic. */
    @Test fun settings() = page(false, "settings", "44-settings") { SettingsSection(it, signIn = {}, signedOut = {}) }

    @Test fun settingsArabic() = page(true, "settings", "45-settings-ar") { SettingsSection(it, signIn = {}, signedOut = {}) }

    /** Settings → Subtitles with the TV's own font chosen: the preview draws it, the Font row says TV default. */
    @Test fun settingsSubtitlesClassic() {
        runBlocking { CinemaApp.instance.stores.updateSettings { it.copy(subFont = "tv") } }
        page(false, "settings", "48-settings-subtitles-classic", focusText = "Subtitles", shows = t("TV default")) { SettingsSection(it, signIn = {}, signedOut = {}) }
    }

    /** My List, signed out: what it says and offers. */
    @Test fun myListSignedOut() = page(false, "mylist", "46-mylist-signed-out") {
        UserListSection(com.cinematv.app.data.model.UserListKind.WATCH_LATER, t("My List"), it, openDetails = {}, signIn = {})
    }

    /** History, nothing watched yet. */
    @Test fun historyEmpty() = page(false, "history", "47-history-empty") { HistorySection(it) {} }

    /** About & updates: the version, Check for updates, Test builds (development builds on this TV), the credits. */
    @Test fun settingsAbout() = page(false, "settings", "58-settings-about", focusText = "About & updates") {
        SettingsSection(it, signIn = {}, signedOut = {})
    }

    /**
     * Settings → Account, signed in, on a TV several accounts used before 1.64: this TV's earlier viewing (whose it
     * was can't be told) is offered to this account, never given to it unasked.
     */
    @Test fun settingsAccountEarlier() {
        val stores = CinemaApp.instance.stores
        runBlocking {
            stores.saveSession(Session("token", "refresh", Long.MAX_VALUE, "user-a", "Mohammed"))
            stores.accounts.replace(
                Owner.GUEST,
                AccountData(
                    progress = mapOf("v1" to ProgressEntry(videoId = "v1", positionMs = 600_000, durationMs = 6_000_000, title = "Red Season")),
                    historyLog = mapOf("v1" to 1L, "v2" to 2L, "v3" to 3L),
                    unclaimed = Unclaimed(progress = setOf("v1"), historyLog = setOf("v1", "v2", "v3")),
                ),
            )
        }
        try {
            page(false, "settings", "62-settings-account-earlier", shows = "\u20663\u2069 " + t("titles watched here before each account kept its own") +
                com.cinematv.app.ui.Labels.SEP + t("OK: add them to this account")) { SettingsSection(it, signIn = {}, signedOut = {}) }
        } finally {
            runBlocking { stores.saveSession(null); stores.accounts.replace(Owner.GUEST, AccountData()) }
        }
    }

    /**
     * Shabakaty ended the sign-in itself (its answer to a refresh): the message at the bottom, over Settings → Account
     * as it is then (signed out). Since 1.64 the account's Continue watching goes with its sign-in: the screen says why.
     */
    @Test fun signInEnded() = message(false, "63-sign-in-ended", com.cinematv.app.SIGN_IN_ENDED)

    @Test fun signInEndedArabic() = message(true, "64-sign-in-ended-ar", com.cinematv.app.SIGN_IN_ENDED)

    /**
     * What was watched couldn't be written to the TV's storage, through every try again (1.64's last review): the
     * message at the bottom, as the sign-in one.
     */
    @Test fun saveTrouble() = message(false, "65-save-trouble", com.cinematv.app.SAVE_TROUBLE)

    @Test fun saveTroubleArabic() = message(true, "66-save-trouble-ar", com.cinematv.app.SAVE_TROUBLE)

    private fun message(arabic: Boolean, name: String, phrase: String) {
        try {
            Strings.arabic = arabic
            val text = t(phrase)
            com.cinematv.app.ui.components.Toaster.error(text, 60_000L)
            page(arabic, "settings", name, shows = text, overlay = true) { SettingsSection(it, signIn = {}, signedOut = {}) }
        } finally {
            com.cinematv.app.ui.components.Toaster.hide()
        }
    }

    /**
     * A person's page with a name in Arabic, the app in English (the owner's TV, 25 Dec: the dots under "زكى" ran into
     * "Actor" below it; the name now has Arabic's room between its lines).
     */
    @Test fun personArabicName() {
        Strings.arabic = false
        compose.mainClock.autoAdvance = false
        compose.activity.setContent {
            CinemaTheme {
                Box(Modifier.fillMaxSize().roomBackground().padding(start = com.cinematv.app.ui.theme.Ui.PageStart)) {
                    com.cinematv.app.ui.screens.PersonHeader(
                        com.cinematv.app.data.model.StaffPage(title = "أحمد زكى", role = "actor"), "أحمد زكى", 40,
                    )
                }
            }
        }
        compose.settle(1_600)
        compose.activity.window.decorView.captureRoboImage("build/screens/80-person-arabic-name.png")
    }

    /**
     * A choice of Settings open (Language & content → Home rows language): the page dims, and the side menu's strip
     * beside it dims with it (the owner's TV, 25 Dec: a lighter strip stayed down the screen's edge).
     */
    @Test fun settingsPanel() = settingsPanel(false, "81-settings-panel")

    /**
     * The real Home opening with the rows kept in memory (1.67): the highlight is on the top row's first card within a
     * few frames, its cards still coming one by one; ▼ pressed in that first moment goes to the row below all the
     * same, ▶ along it, and everything is there in the end (the picture).
     */
    @OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
    private fun homeOpens(
        early: Boolean, name: String?, shown: androidx.compose.runtime.State<Boolean> = androidx.compose.runtime.mutableStateOf(true),
        then: ((on: () -> Int?, press: (androidx.compose.ui.input.key.Key, Int) -> Unit) -> Unit)? = null,
    ) {
        Strings.arabic = false
        val app = CinemaApp.instance
        runBlocking {
            app.stores.updateSettings { it.copy(arabicUi = false) }
            app.repo.backdrops.loadSaved()
            app.repo.catalog.seedHomeForTests(listOf(0 to "Action", 20 to "Drama", 40 to "Comedy").map { (from, title) ->
                com.cinematv.app.data.repo.Row("t$from", title, Fake.videos(from, 10))
            })
        }
        com.cinematv.app.ui.components.FocusMemories.reset(); com.cinematv.app.ui.components.FocusRestore.reset()
        val rail = com.cinematv.app.ui.components.RailController()
        compose.mainClock.autoAdvance = false
        compose.activity.setContent {
            val input = LocalInputModeManager.current
            SideEffect { input.requestInputMode(InputMode.Keyboard) }
            CinemaTheme {
                val appState: AppStateViewModel = viewModel()
                Box(Modifier.fillMaxSize().roomBackground()) {
                    Box(Modifier.fillMaxSize().padding(start = RAIL_COLLAPSED).focusRequester(rail.page).verticalStop()) {
                        if (shown.value) com.cinematv.app.ui.screens.HomeSection(appState, {}, { _, _ -> }, { _, _ -> })
                    }
                    SideRail(railItems, "home", onSelect = {}, controller = rail)
                }
            }
        }
        // the title under the highlight, by its number (Home's top follows it)
        fun on() = ViewModelProvider(compose.activity)[com.cinematv.app.ui.screens.HomeViewModel::class.java].header.value?.video?.nb?.toInt()?.minus(90_000)
        var frames = 0
        while (on() == null && frames < 60) { frames++; compose.mainClock.advanceTimeByFrame(); org.robolectric.shadows.ShadowLooper.idleMainLooper() }
        assertEquals("the highlight's first place", 0, on())
        assertTrue("there after $frames frames", frames <= 8)
        fun press(key: androidx.compose.ui.input.key.Key, code: Int) {
            com.cinematv.app.ui.components.KeyLog.record(code)
            compose.onRoot().performKeyInput { pressKey(key) }
            compose.settle(700)
        }
        if (!early) compose.settle(1_500)
        press(androidx.compose.ui.input.key.Key.DirectionDown, android.view.KeyEvent.KEYCODE_DPAD_DOWN)
        assertEquals("▼: the row below, its first card", 20, on())
        press(androidx.compose.ui.input.key.Key.DirectionRight, android.view.KeyEvent.KEYCODE_DPAD_RIGHT)
        assertEquals(21, on())
        press(androidx.compose.ui.input.key.Key.DirectionUp, android.view.KeyEvent.KEYCODE_DPAD_UP)
        assertEquals("▲: back to the card left there", 0, on())
        then?.invoke(::on, ::press)
        if (name != null) { compose.settle(1_600); compose.activity.window.decorView.captureRoboImage("build/screens/$name.png") }
    }

    @Test fun homeOpens() = homeOpens(early = false, name = "90-home-opened")

    /** Back from a title opened from the second row: that row at the top, its card highlighted, and ▼ goes on from there. */
    @Test fun homeComeBackTo() {
        val shown = androidx.compose.runtime.mutableStateOf(true)
        homeOpens(early = false, name = null, shown = shown) { on, press ->
            press(androidx.compose.ui.input.key.Key.DirectionDown, android.view.KeyEvent.KEYCODE_DPAD_DOWN)
            press(androidx.compose.ui.input.key.Key.DirectionRight, android.view.KeyEvent.KEYCODE_DPAD_RIGHT)
            val card = on()
            com.cinematv.app.ui.components.FocusRestore.save("home|row:Drama/" + (90_000 + card!!))
            shown.value = false; compose.settle(300)
            ViewModelProvider(compose.activity)[com.cinematv.app.ui.screens.HomeViewModel::class.java].header.value = null
            shown.value = true; compose.settle(1_500)
            assertEquals("the card that was opened", card, on())
            press(androidx.compose.ui.input.key.Key.DirectionDown, android.view.KeyEvent.KEYCODE_DPAD_DOWN)
            assertEquals("the row below it", 40, on())
        }
    }

    @Test fun homeOpensAndDownAtOnce() = homeOpens(early = true, name = null)

    @Test fun settingsPanelArabic() = settingsPanel(true, "82-settings-panel-ar")

    private fun settingsPanel(arabic: Boolean, name: String) {
        Strings.arabic = arabic
        val row = t("Home rows language")
        page(arabic, "settings", name, focusText = t("Language & content"), then = {
            compose.onAllNodes(hasText(row, substring = true) and hasClickAction())[0].performSemanticsAction(SemanticsActions.OnClick)
        }) { SettingsSection(it, signIn = {}, signedOut = {}) }
    }

    /**
     * Settings' arrows, in both languages: from the list of pages, the arrow toward the page goes to its first option and
     * the one toward the side menu opens it; from an option, the arrow away from the list stays and the other goes back
     * to the list. Laid out as MainScreen lays a page beside the menu. (In Arabic, ▶ from the list went to the page
     * instead of the side menu, and ◀ from an option went back to the list: Compose read "start"/"end" by the window's
     * direction, not the app's. The owner's TV, 25 Dec.)
     */
    @Test fun settingsArrows() = settingsArrows(false)

    @Test fun settingsArrowsArabic() = settingsArrows(true)

    @OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
    private fun settingsArrows(arabic: Boolean) {
        Strings.arabic = arabic
        runBlocking { CinemaApp.instance.stores.updateSettings { it.copy(arabicUi = arabic) } }
        val rail = com.cinematv.app.ui.components.RailController()
        compose.mainClock.autoAdvance = false
        compose.activity.setContent {
            val input = LocalInputModeManager.current
            SideEffect { input.requestInputMode(InputMode.Keyboard) }
            CompositionLocalProvider(LocalLayoutDirection provides if (arabic) LayoutDirection.Rtl else LayoutDirection.Ltr) {
                CinemaTheme {
                    val appState: AppStateViewModel = viewModel()
                    Box(Modifier.fillMaxSize().roomBackground()) {
                        Box(
                            Modifier.fillMaxSize().padding(start = RAIL_COLLAPSED).focusRequester(rail.page).verticalStop()
                        ) { SettingsSection(appState, signIn = {}, signedOut = {}) }
                        SideRail(railItems, "settings", onSelect = {}, controller = rail)
                    }
                }
            }
        }
        compose.settle(2_400)
        fun focused() = compose.onAllNodes(androidx.compose.ui.test.isFocused()).fetchSemanticsNodes()
            .firstOrNull()?.config?.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Text)?.joinToString()
        val towardMenu = if (arabic) android.view.KeyEvent.KEYCODE_DPAD_RIGHT else android.view.KeyEvent.KEYCODE_DPAD_LEFT
        val towardPage = if (arabic) android.view.KeyEvent.KEYCODE_DPAD_LEFT else android.view.KeyEvent.KEYCODE_DPAD_RIGHT
        fun press(code: Int) {
            com.cinematv.app.ui.components.KeyLog.record(code)
            compose.onRoot().performKeyInput {
                pressKey(if (code == android.view.KeyEvent.KEYCODE_DPAD_LEFT) androidx.compose.ui.input.key.Key.DirectionLeft else androidx.compose.ui.input.key.Key.DirectionRight)
            }
            compose.settle(900)
        }
        // Settings opens with the highlight on its first page's name
        assertEquals(t("Account"), focused())
        press(towardPage)
        assertEquals("toward the page: its first option", t("Sign in"), focused())
        press(towardPage)
        assertEquals("on the page, away from the list: it stays", t("Sign in"), focused())
        press(towardMenu)
        assertEquals("toward the list: back to the page's name", t("Account"), focused())
        press(towardMenu)
        assertTrue("toward the menu: it opens (highlight on ${focused()})", rail.isOpen)
    }

    /** Subtitles in Arabic: the preview (two lines, one Arabic) and every line, Edge and Font among them. */
    @Test fun settingsSubtitlesArabic() = page(true, "settings", "59-settings-subtitles-ar", focusText = "الترجمة") {
        SettingsSection(it, signIn = {}, signedOut = {})
    }
}

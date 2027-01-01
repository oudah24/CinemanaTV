package com.cinematv.app.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import com.cinematv.app.ui.components.tryFocus
import androidx.compose.foundation.focusable
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cinematv.app.CinemaApp
import com.cinematv.app.data.repo.CardArt
import com.cinematv.app.ui.Strings
import com.cinematv.app.ui.components.AboutPanel
import com.cinematv.app.ui.components.BannerCard
import com.cinematv.app.ui.components.Covers
import com.cinematv.app.ui.components.EpisodeArt
import com.cinematv.app.ui.components.KeyLog
import com.cinematv.app.ui.components.MediaRow
import com.cinematv.app.ui.components.OverlayHost
import com.cinematv.app.ui.components.Picker
import com.cinematv.app.ui.components.PickerOverlay
import com.cinematv.app.ui.components.QuickOptions
import com.cinematv.app.ui.components.RailController
import com.cinematv.app.ui.components.RoomFollows
import com.cinematv.app.ui.components.RoomLight
import com.cinematv.app.ui.components.SideRail
import com.cinematv.app.ui.components.roomBackground
import com.cinematv.app.ui.screens.HeaderInfo
import com.cinematv.app.ui.screens.HeroBackdrop
import com.cinematv.app.ui.screens.HomeHeader
import com.cinematv.app.ui.screens.homeHeaderHeight
import com.cinematv.app.ui.screens.railItems
import com.cinematv.app.ui.t
import com.cinematv.app.ui.theme.CinemaTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * What opens over a page: a card's menu (its ‹ › Picture line) and the side menu, floating clear of the screen's
 * edges with rounded corners (1.62), over Home lit by the highlighted card, in English and Arabic.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class PanelShots {
    @get:Rule val compose = createComposeRule()

    @Before fun darkRoom() = runBlocking { RoomLight.reset(); Covers.reset(); QuickOptions.request = null }

    @After fun english() { Strings.arabic = false; QuickOptions.request = null }

    @Composable
    private fun Page(arabic: Boolean, content: @Composable BoxScope.() -> Unit) {
        // the remote's mode (keys, not touch): only then can a line take the highlight, as on the TV
        val input = LocalInputModeManager.current
        SideEffect { input.requestInputMode(InputMode.Keyboard) }
        CompositionLocalProvider(LocalLayoutDirection provides if (arabic) LayoutDirection.Rtl else LayoutDirection.Ltr) {
            CinemaTheme { Box(Modifier.fillMaxSize().roomBackground()) { content() } }
        }
    }

    /** Home behind: its top for title [i], lit by the highlighted card, and two rows (as HomeShots draws it). */
    @Composable
    private fun HomeBehind(i: Int, arabic: Boolean) {
        val hero = Fake.video(i)
        RoomFollows(remember { mutableStateOf(hero) })
        HeroBackdrop(hero)
        Column {
            HomeHeader(
                HeaderInfo(key = "h", video = hero, showId = hero.id, isShow = hero.isSeries, resolved = true),
                arabic, Modifier.fillMaxWidth().height(homeHeaderHeight()),
            )
            MediaRow(t("Featured"), listOf(hero) + Fake.videos(i + 1, 9), arabic, onFocus = {}, onClick = {})
            MediaRow(t("Recently added"), Fake.videos(i + 4), arabic, onFocus = {}, onClick = {})
        }
    }

    /** The highlight on the line (or card) showing [text]. */
    private fun focusOn(text: String) {
        compose.settle(300)
        compose.onAllNodes(hasText(text, substring = true) and hasClickAction())[0].performSemanticsAction(SemanticsActions.RequestFocus)
    }

    /** What TMDB has for [showId], kept on the TV as if looked up (made-up pictures: three looks). */
    @Suppress("UNCHECKED_CAST")
    private fun arts(): java.util.concurrent.ConcurrentHashMap<String, CardArt> {
        val b = CinemaApp.instance.repo.backdrops.cards
        return b.javaClass.getDeclaredField("arts").apply { isAccessible = true }.get(b) as java.util.concurrent.ConcurrentHashMap<String, CardArt>
    }

    private fun cardOptions(arabic: Boolean, name: String) {
        Strings.arabic = arabic
        val v = Fake.video(1)
        val backdrops = CinemaApp.instance.repo.backdrops
        try {
            compose.setContent { Page(arabic) { HomeBehind(1, arabic); OverlayHost() } }
            // (its card shows its poster with its name meanwhile: found by its name)
            focusOn(if (arabic) v.arTitle!! else v.enTitle!!)
            compose.settle(1_200)
            // its wide picture with its name on it, a plain one and its poster, as if looked up
            arts()[v.showId] = CardArt(titled = Fake.backdrop(1), scene = Fake.backdrop(5), poster = Fake.poster(1), name = v.enTitle!!, nameAr = v.arTitle!!)
            QuickOptions.forVideo(v, arabic)
            compose.settle(900)
            // Picture ‹ › : ▶ the next look, ◀ back to the automatic one, the menu staying open
            focusOn(t("Picture"))
            compose.press(Key.DirectionRight)
            val first = backdrops.cards.chosenLook(v.showId)
            assertNotNull("▶ on Picture chooses the next look", first)
            compose.press(Key.DirectionLeft)
            assertNull("◀ goes back to the automatic look", backdrops.cards.chosenLook(v.showId))
            assertNotNull("◀ on Picture changes it: the menu stays open", QuickOptions.request)
            compose.press(Key.DirectionLeft)
            assertTrue("◀ from Automatic: the last look", backdrops.cards.chosenLook(v.showId).let { it != null && it != first })
            compose.press(Key.DirectionRight, 2)
            assertEquals("and ▶ round to the first one again", first, backdrops.cards.chosenLook(v.showId))
            compose.shoot(name, 1_400)
            // the arrow pointing away still closes the menu on its other lines
            focusOn(t("About"))
            compose.press(Key.DirectionLeft)
            compose.settle(400)
            assertNull("◀ on About closes the menu", QuickOptions.request)
        } finally {
            backdrops.cards.chooseLook(v.showId, null)
            arts().remove(v.showId)
        }
    }

    @Test fun cardOptionsEnglish() = cardOptions(false, "13-card-options")

    @Test fun cardOptionsArabic() = cardOptions(true, "14-card-options-ar")

    private fun sideMenu(arabic: Boolean, name: String) {
        Strings.arabic = arabic
        val rail = RailController()
        val hero = Fake.video(3)
        compose.setContent {
            Page(arabic) {
                HomeBehind(3, arabic)
                Box(Modifier.fillMaxHeight()) { SideRail(railItems, "home", onSelect = {}, controller = rail) }
            }
        }
        focusOn(if (arabic) hero.arTitle!! else hero.enTitle!!)
        compose.settle(1_200)
        // into the menu as on the TV: ◀ (▶ in Arabic) from the page
        KeyLog.record(if (arabic) android.view.KeyEvent.KEYCODE_DPAD_RIGHT else android.view.KeyEvent.KEYCODE_DPAD_LEFT)
        compose.onAllNodes(hasContentDescription(t("Home")) and hasClickAction())[0].performSemanticsAction(SemanticsActions.RequestFocus)
        compose.settle(900)
        assertTrue("the menu is open", rail.isOpen)
        compose.shoot(name, 1_000)
    }

    /**
     * A title lights the room the same from Continue watching's card (its episode's picture) as from its own card
     * elsewhere (House: maroon from its episode, blue elsewhere, until 1.62): both report the title's own picture.
     */
    @Test fun oneColourPerTitle() {
        val v = Fake.video(1)
        val still = Fake.backdrop(7)    // the episode's own picture: another scene
        arts()[v.showId] = CardArt(titled = Fake.backdrop(1), scene = Fake.backdrop(5), poster = Fake.poster(1), name = v.enTitle!!, nameAr = v.arTitle!!)
        try {
            compose.setContent {
                Page(false) {
                    RoomFollows(remember { mutableStateOf(v) })
                    Row(Modifier.padding(start = 48.dp, top = 180.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        // Continue watching's card: the episode's picture, the title small at its top
                        BannerCard(v, false, line = "S1 · E3", titleTop = true, art = { EpisodeArt(still, v, false) }) {}
                        // the title's card anywhere else
                        BannerCard(v, false) {}
                    }
                }
            }
            compose.settle(1_500)
            val cards = compose.onAllNodes(hasClickAction())
            cards[0].performSemanticsAction(SemanticsActions.RequestFocus)
            compose.settle(2_400)
            val fromContinue = Covers.focused.value
            assertNotNull("Continue watching's card gives a picture for the room", fromContinue)
            assertNotEquals("not its episode's", still, fromContinue!!.picture)
            compose.shoot("17-one-colour-per-title", 800)
            cards[1].performSemanticsAction(SemanticsActions.RequestFocus)
            compose.settle(2_400)
            assertEquals("its own card elsewhere gives the same one: one colour", fromContinue, Covers.focused.value)
        } finally {
            arts().remove(v.showId)
        }
    }

    /**
     * Cards of titles TMDB has no plain wide picture for (1.67): another place's picture with the name written on it, or
     * the logo's place; the poster only when there's nothing else. Top: the usual cards; below: cards whose bottom says
     * where you are. The first one is on screen with its poster when its picture is found: it changes there.
     */
    private fun otherPictures(arabic: Boolean, name: String) {
        Strings.arabic = arabic
        val cards = CinemaApp.instance.repo.backdrops.cards
        val v = (1..4).map { i -> Fake.video(i).copy(nb = (97_000 + i).toString(), kind = "2") }
        fun art(i: Int, spare: List<String>) = CardArt(poster = Fake.poster(i), name = v[i - 1].enTitle!!, nameAr = v[i - 1].arTitle!!, spare = spare)
        arts()[v[0].showId] = art(1, emptyList())                       // a poster until its picture is found
        arts()[v[1].showId] = art(2, listOf(Fake.backdrop(2)))
        arts()[v[2].showId] = art(3, listOf(Fake.backdrop(3), Fake.backdrop(6)))
        arts()[v[3].showId] = art(4, emptyList())                       // nothing anywhere: the poster stays
        try {
            compose.setContent {
                Page(arabic) {
                    RoomFollows(remember { mutableStateOf(v[0]) })
                    Column(Modifier.padding(start = 48.dp, top = 60.dp), verticalArrangement = Arrangement.spacedBy(28.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { v.forEach { BannerCard(it, arabic) {} } }
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            v.forEach { BannerCard(it, arabic, line = "S1 · E3", titleTop = true) {} }
                        }
                    }
                }
            }
            compose.settle(1_500)
            compose.onAllNodes(hasClickAction())[0].performSemanticsAction(SemanticsActions.RequestFocus)
            compose.settle(2_400)
            assertEquals("its poster meanwhile", Fake.poster(1), Covers.focused.value?.picture)
            compose.shoot("$name-before", 800)
            arts()[v[0].showId] = art(1, listOf(Fake.backdrop(1)))
            assertTrue(cards.improved.tryEmit(v[0].showId))
            compose.settle(3_000)
            assertEquals("its picture, found while the card is on screen", Fake.backdrop(1), Covers.focused.value?.picture)
            compose.shoot(name, 800)
        } finally {
            v.forEach { arts().remove(it.showId) }
        }
    }

    @Test fun otherPicturesEnglish() = otherPictures(false, "94-other-pictures")

    @Test fun otherPicturesArabic() = otherPictures(true, "95-other-pictures-ar")

    /** About: the whole story in the panel, as wide as panels go (its lines are long). */
    @Test fun about() {
        val v = Fake.video(4)
        compose.setContent { Page(false) { HomeBehind(4, false); OverlayHost() } }
        compose.settle(600)
        AboutPanel.show(v, false)
        compose.shoot("18-about", 1_400)
        AboutPanel.close()
    }

    /** About in Arabic: a long Arabic story, its lines as far apart as Arabic letters need. */
    @Test fun aboutArabic() {
        Strings.arabic = true
        val v = Fake.video(4)
        compose.setContent { Page(true) { HomeBehind(4, true); OverlayHost() } }
        compose.settle(600)
        AboutPanel.show(v, true)
        compose.shoot("20-about-ar", 1_400)
        AboutPanel.close()
    }

    /**
     * A short list of choices: the panel only as wide as it needs (no wide empty band beside them), and no shading at
     * its top and bottom (there's nothing more to scroll to: 1.63 shaded them anyway, over the highlight too).
     */
    @Test fun picker() = picker("19-picker")

    private fun picker(name: String) {
        val picker = Picker(t("Quality"), listOf("auto" to t("Automatic"), "1080" to "1080p", "720" to "720p", "480" to "480p"), "auto") {}
        compose.setContent { Page(false) { HomeBehind(2, false); PickerOverlay(picker) {} } }
        compose.shoot(name, 1_400)
    }

    /**
     * Back with the menu open closes the menu, whatever page is behind it. The page's own Back was there first (Home's
     * "back to the top" when it's scrolled down) and answered instead: Home went to its top and the menu stayed open
     * (the owner, 24 Dec).
     */
    @Test fun backClosesTheMenu() {
        val rail = RailController()
        val hero = Fake.video(3)
        var pageBack = 0
        var back: androidx.activity.OnBackPressedDispatcher? = null
        compose.setContent {
            back = androidx.activity.compose.LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
            Page(false) {
                // the page's own Back, there before the menu opens (as Home's is)
                androidx.activity.compose.BackHandler { pageBack++ }
                HomeBehind(3, false)
                Box(Modifier.fillMaxHeight()) { SideRail(railItems, "home", onSelect = {}, controller = rail) }
            }
        }
        focusOn(hero.enTitle!!)
        compose.settle(1_200)
        KeyLog.record(android.view.KeyEvent.KEYCODE_DPAD_LEFT)
        compose.onAllNodes(hasContentDescription(t("Home")) and hasClickAction())[0].performSemanticsAction(SemanticsActions.RequestFocus)
        compose.settle(900)
        assertTrue("the menu is open", rail.isOpen)
        compose.runOnIdle { back!!.onBackPressed() }
        compose.settle(900)
        assertFalse("Back closed the menu", rail.isOpen)
        assertEquals("the page's own Back didn't answer", 0, pageBack)
        compose.runOnIdle { back!!.onBackPressed() }
        compose.settle(300)
        assertEquals("with the menu closed, Back is the page's again", 1, pageBack)
    }

    /**
     * Asking a card that won't take the highlight: Compose's `requestFocus()` (nothing in the brackets) says nothing, and
     * "it didn't fail" was taken for "it came", so Home's Back believed its top row had the highlight and kept sliding
     * up, the highlight left below, never asking to exit (the owner's TV, 25 Dec). [tryFocus] says whether it came.
     */
    @Test fun aRefusedHighlightIsNotTakenForOne() {
        val refuses = androidx.compose.ui.focus.FocusRequester()
        val takes = androidx.compose.ui.focus.FocusRequester()
        compose.setContent {
            Column {
                Box(
                    Modifier.height(40.dp).fillMaxWidth().focusRequester(refuses)
                        .focusProperties { canFocus = false }.focusable(),
                )
                Box(Modifier.height(40.dp).fillMaxWidth().focusRequester(takes).focusable())
            }
        }
        compose.settle(200)
        compose.runOnIdle {
            assertTrue("the old way calls a refusal a success", runCatching { refuses.requestFocus() }.isSuccess)
            assertFalse("a refusal is said to be one", refuses.tryFocus())
            assertTrue("a card that takes it says so", takes.tryFocus())
        }
    }

    /** Home opening: a row's cards come as they're given their turn, each in its own place, and then all of them (1.67). */
    @Test fun aRowIsMadeACardAtATime() {
        val made = com.cinematv.app.ui.components.CardsMade()
        val there = java.util.TreeSet<Int>()
        val at = HashMap<Int, Float>()
        compose.setContent {
            Page(false) {
                androidx.compose.runtime.CompositionLocalProvider(com.cinematv.app.ui.components.LocalCardsMade provides { made.cardsOf(0) }) {
                    com.cinematv.app.ui.components.TvRow(
                        Fake.videos(1, 9), key = { it.id }, frame = com.cinematv.app.ui.components.CardFrames.Wide,
                        memory = androidx.compose.runtime.remember { com.cinematv.app.ui.components.FocusMemory() }, home = true,
                    ) { v, i, _ ->
                        androidx.compose.runtime.SideEffect { there += i }
                        com.cinematv.app.ui.components.BannerCard(
                            v, false, Modifier.onGloballyPositioned { at[i] = it.positionInRoot().x }, onFocus = {}, onClick = {},
                        )
                    }
                }
            }
        }
        compose.waitForIdle()
        org.junit.Assert.assertEquals(listOf(0, 1), there.toList())
        compose.runOnIdle { made.next() }; compose.waitForIdle()
        org.junit.Assert.assertEquals(listOf(0, 1, 2), there.toList())
        compose.runOnIdle { made.all() }; compose.waitForIdle()
        org.junit.Assert.assertTrue("$there", there.size >= 4)
        // (a place kept empty is as wide as its card: nothing moved as they came)
        val step = at.getValue(1) - at.getValue(0)
        for (i in 2..3) org.junit.Assert.assertEquals(step * i, at.getValue(i) - at.getValue(0), 1f)
    }

    @Test fun sideMenuEnglish() = sideMenu(false, "15-side-menu")

    @Test fun sideMenuArabic() = sideMenu(true, "16-side-menu-ar")
}

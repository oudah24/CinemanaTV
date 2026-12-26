package com.cinematv.app.screens

import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cinematv.app.ui.Strings
import com.cinematv.app.ui.components.MediaRow
import com.cinematv.app.ui.components.followFocus
import com.cinematv.app.ui.components.memorized
import com.cinematv.app.ui.components.KeyLog
import com.cinematv.app.ui.components.RoomLight
import com.cinematv.app.ui.components.RAIL_COLLAPSED
import com.cinematv.app.ui.components.RailController
import com.cinematv.app.ui.components.RoomLit
import com.cinematv.app.ui.components.roomBackground
import com.cinematv.app.ui.components.SideRail
import com.cinematv.app.ui.screens.HeaderInfo
import com.cinematv.app.ui.screens.HeroBackdrop
import com.cinematv.app.ui.screens.HomeHeader
import com.cinematv.app.ui.screens.homeHeaderHeight
import com.cinematv.app.ui.screens.railItems
import com.cinematv.app.ui.t
import com.cinematv.app.ui.theme.CinemaTheme
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper

/**
 * Motion, frame by frame: Home's top follows the highlight (as HomeSection does: the top at once, the room's light and
 * the picture after it), and the frames after one press of ▶, then during fast presses, are drawn at set times.
 * The keys go to the window (as the remote's do) and the clock moves only as the scene moves it.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class MotionShots {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Before fun darkRoom() = runBlocking { RoomLight.reset() }

    @After fun english() { Strings.arabic = false }

    private fun stage() {
        var focused by mutableStateOf(Fake.video(2))
        var hero by mutableStateOf(Fake.video(2))
        compose.mainClock.autoAdvance = false
        compose.activity.setContent {
            val input = LocalInputModeManager.current
            SideEffect { input.requestInputMode(InputMode.Keyboard) }
            androidx.compose.runtime.LaunchedEffect(focused) { kotlinx.coroutines.delay(260); hero = focused }
            CinemaTheme {
                Box(Modifier.fillMaxSize().roomBackground()) {
                    RoomLit(hero.poster)
                    HeroBackdrop(hero)
                    Column {
                        HomeHeader(
                            HeaderInfo(key = focused.id, video = focused, showId = focused.id, isShow = focused.isSeries, resolved = true),
                            false, Modifier.fillMaxWidth().height(homeHeaderHeight()),
                        )
                        MediaRow(t("Featured"), Fake.videos(2), false, onFocus = { focused = it }, onClick = {})
                        MediaRow(t("Recently added"), Fake.videos(6), false, onFocus = {}, onClick = {})
                    }
                }
            }
        }
        compose.settle(3_000)
        compose.onAllNodes(hasText("White Silence", substring = true) and hasClickAction())[0]
            .performSemanticsAction(SemanticsActions.RequestFocus)
        compose.settle(2_000)
    }

    private fun key(code: Int) {
        compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
        compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
    }

    /** Moves the clock [ms] (in 16 ms frames), letting the pictures' threads and the main thread catch up. */
    private fun run(ms: Long) {
        var t = 0L
        while (t < ms) {
            compose.mainClock.advanceTimeBy(16)
            ShadowLooper.idleMainLooper()
            Thread.sleep(4)
            t += 16
        }
    }

    private fun frame(name: String) = compose.activity.window.decorView.captureRoboImage("build/screens/motion/$name.png")

    /** One ▶: the frames 0–900 ms after it. */
    @Test fun oneStep() {
        stage()
        frame("a-0000")
        key(KeyEvent.KEYCODE_DPAD_RIGHT)
        var at = 0L
        for (t in listOf(50L, 100L, 150L, 250L, 400L, 600L, 900L)) {
            run(t - at); at = t
            frame("a-%04d".format(t))
        }
    }

    /**
     * The menu opening (◀ from the first card: the remote's key, the menu found by its place on screen) and closing
     * (Back), frame by frame: the strip grows into the menu in one motion (see SideRail) and goes back into it.
     */
    @Test fun menu() {
        val rail = RailController()
        var pageBack = 0
        val hero = Fake.video(2)
        compose.mainClock.autoAdvance = false
        compose.activity.setContent {
            val input = LocalInputModeManager.current
            SideEffect { input.requestInputMode(InputMode.Keyboard) }
            // the page's own Back (Home's "back to the top"), there before the menu opens
            androidx.activity.compose.BackHandler { pageBack++ }
            CinemaTheme {
                Box(Modifier.fillMaxSize().roomBackground()) {
                    RoomLit(hero.poster)
                    HeroBackdrop(hero)
                    // (the page beside the closed menu, as the app places it)
                    Column(Modifier.padding(start = RAIL_COLLAPSED)) {
                        HomeHeader(
                            HeaderInfo(key = hero.id, video = hero, showId = hero.id, isShow = hero.isSeries, resolved = true),
                            false, Modifier.fillMaxWidth().height(homeHeaderHeight()),
                        )
                        MediaRow(t("Featured"), Fake.videos(2), false, onFocus = {}, onClick = {})
                        MediaRow(t("Recently added"), Fake.videos(6), false, onFocus = {}, onClick = {})
                    }
                    Box(Modifier.fillMaxHeight()) { SideRail(railItems, "home", onSelect = {}, controller = rail) }
                }
            }
        }
        compose.settle(3_000)
        compose.onAllNodes(hasText("White Silence", substring = true) and hasClickAction())[0]
            .performSemanticsAction(SemanticsActions.RequestFocus)
        compose.settle(2_000)
        frame("c-0000")
        KeyLog.record(KeyEvent.KEYCODE_DPAD_LEFT)      // (the app's window notes each key as it arrives)
        key(KeyEvent.KEYCODE_DPAD_LEFT)
        // every other frame (about 30 a second), through the whole opening (340 ms) and a little after
        var at = 0L
        for (t in (32L..416L step 32L)) {
            run(t - at); at = t
            frame("c-%04d".format(t))
        }
        assertTrue("◀ from the first card opened the menu", rail.isOpen)
        compose.activity.onBackPressedDispatcher.onBackPressed()
        at = 0L
        for (t in (32L..320L step 32L)) {
            run(t - at); at = t
            frame("d-%04d".format(t))
        }
        assertFalse("Back closed the menu", rail.isOpen)
        assertEquals("the page's own Back didn't answer", 0, pageBack)
    }

    /**
     * Back in a Home row on a TV that refuses the app's own asks for the highlight (the owner's TV, 25 Dec: Back slid
     * the row to its first card while the highlight stayed out of sight on the card Back was pressed on, and every
     * Back after it did nothing). The row's Back then takes the highlight back as ◀ does: it ends on the first card,
     * and the next Back goes on to the page.
     */
    @Test fun rowBackWhenACardRefusesTheAppsAsk() {
        var pageBack = 0
        val titles = Fake.videos(0, 8)
        compose.mainClock.autoAdvance = false
        compose.activity.setContent {
            val input = LocalInputModeManager.current
            SideEffect { input.requestInputMode(InputMode.Keyboard) }
            // the page's own Back (on Home: up to the top row, or "Exit Cinemana?")
            androidx.activity.compose.BackHandler { pageBack++ }
            CinemaTheme {
                Box(Modifier.fillMaxSize().roomBackground()) {
                    Column(Modifier.padding(top = 200.dp)) {
                        MediaRow(t("Recently added"), titles, false, onFocus = {}, onClick = {}, focusKeyPrefix = "refusing", home = true)
                    }
                }
            }
        }
        compose.settle(3_000)
        fun card(i: Int) = compose.onAllNodes(hasText(titles[i].enTitle!!, substring = true) and hasClickAction())[0]
        card(0).performSemanticsAction(SemanticsActions.RequestFocus)
        compose.settle(1_000)
        // along the row, past the cards on screen (the one Back is pressed on is then out of sight at the row's start)
        repeat(6) { KeyLog.record(KeyEvent.KEYCODE_DPAD_RIGHT); key(KeyEvent.KEYCODE_DPAD_RIGHT); run(400) }
        card(6).assertIsFocused()
        val memory = com.cinematv.app.ui.components.FocusMemories.get("row:refusing")
        val asks = memory.ask
        memory.ask = { false }                  // as on the TV: a card the app asks doesn't take the highlight
        try {
            compose.activity.onBackPressedDispatcher.onBackPressed()
            run(2_000)
            card(0).assertIsFocused()
            assertEquals("the row's Back went on to the page", 0, pageBack)
            compose.activity.onBackPressedDispatcher.onBackPressed()
            run(400)
            assertEquals("the next Back went on to the page", 1, pageBack)
        } finally {
            memory.ask = asks
        }
    }

    /**
     * ▼ and ▲ between Home's rows land on the row's own card, never on the one nearest to where the highlight was (the
     * owner's TV, 26 Dec: from Continue watching, the row below sometimes slid four cards along, as if ▶ had been
     * pressed). From the fourth card of a short row; with the row's card taking the app's ask, and refusing it.
     */
    private fun betweenRows(refusing: Boolean) {
        val above = Fake.videos(0, 4)
        val below = Fake.videos(4, 8)
        val prefix = "between$refusing"
        compose.mainClock.autoAdvance = false
        compose.activity.setContent {
            val input = LocalInputModeManager.current
            SideEffect { input.requestInputMode(InputMode.Keyboard) }
            CinemaTheme {
                Box(Modifier.fillMaxSize().roomBackground()) {
                    Column(Modifier.padding(top = 100.dp)) {
                        MediaRow(t("Continue watching"), above, false, onFocus = {}, onClick = {}, focusKeyPrefix = prefix + "above", home = true)
                        MediaRow(t("Recently added"), below, false, onFocus = {}, onClick = {}, focusKeyPrefix = prefix + "below", home = true)
                    }
                }
            }
        }
        compose.settle(3_000)
        fun card(v: com.cinematv.app.data.model.Video) = compose.onAllNodes(hasText(v.enTitle!!, substring = true) and hasClickAction())[0]
        fun press(code: Int) { KeyLog.record(code); key(code); run(500) }
        val rows = listOf("above", "below").map { com.cinematv.app.ui.components.FocusMemories.get("row:$prefix$it") }
        val asks = rows.map { it.ask }
        if (refusing) rows.forEach { it.ask = { false } }
        try {
            KeyLog.record(KeyEvent.KEYCODE_ENTER)
            card(above[0]).performSemanticsAction(SemanticsActions.RequestFocus)
            compose.settle(1_000)
            repeat(3) { press(KeyEvent.KEYCODE_DPAD_RIGHT) }
            card(above[3]).assertIsFocused()
            press(KeyEvent.KEYCODE_DPAD_DOWN)
            card(below[0]).assertIsFocused()               // not the fourth, right below
            press(KeyEvent.KEYCODE_DPAD_UP)
            card(above[3]).assertIsFocused()
            press(KeyEvent.KEYCODE_DPAD_DOWN)
            repeat(2) { press(KeyEvent.KEYCODE_DPAD_RIGHT) }
            card(below[2]).assertIsFocused()               // ▶ within the row goes on as before
            press(KeyEvent.KEYCODE_DPAD_UP)
            card(above[3]).assertIsFocused()
            press(KeyEvent.KEYCODE_DPAD_DOWN)
            card(below[2]).assertIsFocused()
        } finally {
            rows.forEachIndexed { i, m -> m.ask = asks[i] }
        }
    }

    @Test fun betweenRowsLandsOnTheRowsCard() = betweenRows(refusing = false)

    @Test fun betweenRowsWhenACardRefusesTheAppsAsk() = betweenRows(refusing = true)

    /**
     * Home's rows, recycled as they scroll away: every card on screen stays known to its row (the owner's TV, 26 Dec:
     * rows slid to their fifth card). Beside it, the way it was kept until then, one card per key: it must lose some here,
     * or this test doesn't show what went wrong.
     */
    @Test fun recycledCardsStayKnownToTheirRow() {
        val rows = 8
        val now = List(rows) { com.cinematv.app.ui.components.FocusMemory() }
        val before = List(rows) { HashMap<Any, Any>() }
        val list = androidx.compose.foundation.lazy.LazyListState()
        var at by mutableStateOf(0)
        compose.mainClock.autoAdvance = false
        compose.activity.setContent {
            androidx.compose.runtime.LaunchedEffect(at) { list.scrollToItem(at) }
            androidx.compose.foundation.lazy.LazyColumn(Modifier.height(265.dp), state = list) {
                items(rows, key = { it }, contentType = { 0 }) { row ->
                    androidx.compose.foundation.lazy.LazyRow {
                        items(8, key = { it }) { i ->
                            val id = androidx.compose.runtime.remember(row, i) { Any() }
                            Box(Modifier.memorized(now[row], i).then(OneEach(before[row], i, id)).size(190.dp, 150.dp))
                        }
                    }
                }
            }
        }
        compose.settle(500)
        var lostBefore = 0
        for (to in listOf(1, 2, 3, 4, 5, 4, 3, 2, 1, 0, 1, 2, 3, 2, 1, 0, 3, 0, 5, 2, 0)) {
            at = to
            run(200)
            for (row in list.layoutInfo.visibleItemsInfo.map { it.index }) for (i in 0 until 4) {
                assertEquals("row $row's card $i, at $to", i, now[row].entering(i) { null })
                if (i !in before[row]) lostBefore++
            }
        }
        println("recycled: $lostBefore cards on screen were unknown to their row the old way")
        assertTrue("the old way lost cards on screen", lostBefore > 0)
    }

    /** Cards kept one per key, as [com.cinematv.app.ui.components.FocusMemory] did until 26 Dec. */
    private data class OneEach(val on: HashMap<Any, Any>, val key: Any, val id: Any) : androidx.compose.ui.node.ModifierNodeElement<OneEachNode>() {
        override fun create() = OneEachNode(on, key, id)
        override fun update(node: OneEachNode) = node.set(on, key, id)
        override fun equals(other: Any?) = other is OneEach && other.on === on && other.key == key && other.id === id
        override fun hashCode() = key.hashCode()
    }

    private class OneEachNode(var on: HashMap<Any, Any>, var key: Any, var id: Any) : Modifier.Node() {
        private fun leave() { if (on[key] === id) on.remove(key) }
        override fun onAttach() { on[key] = id }
        override fun onDetach() = leave()
        fun set(o: HashMap<Any, Any>, k: Any, d: Any) {
            if (o === on && k == key && d === id) return
            if (isAttached) leave()
            on = o; key = k; id = d
            if (isAttached) on[key] = id
        }
    }

    /**
     * Down Home's rows and back up with the arrows, several times and at different paces: each row lands on its first card
     * (rows made ahead, let go once passed and gliding to the top, as Home's do).
     */
    @OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
    @Test fun upAndDownHomesRows() {
        val rows = List(8) { r -> Fake.videos(r, 9) }
        var seen = -1 to ""
        val list = androidx.compose.foundation.lazy.LazyListState(com.cinematv.app.ui.components.aheadWindow(keepPassed = false), 0, 0)
        compose.mainClock.autoAdvance = false
        compose.activity.setContent {
            val input = LocalInputModeManager.current
            SideEffect { input.requestInputMode(InputMode.Keyboard) }
            val scope = androidx.compose.runtime.rememberCoroutineScope()
            CinemaTheme {
                Column(Modifier.fillMaxSize().roomBackground().padding(top = 275.dp)) {
                    androidx.compose.foundation.lazy.LazyColumn(
                        Modifier.weight(1f), state = list,
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(top = 2.dp, bottom = 300.dp),
                    ) {
                        items(rows.size, key = { it }, contentType = { 0 }) { r ->
                            Box(Modifier.onFocusChanged { if (it.hasFocus) scope.launch { list.followFocus(r) } }) {
                                MediaRow("Row $r", rows[r], false, onFocus = { seen = r to it.id }, onClick = {}, focusKeyPrefix = "updown$r", home = true)
                            }
                        }
                    }
                }
            }
        }
        compose.settle(3_000)
        KeyLog.record(KeyEvent.KEYCODE_ENTER)
        compose.onAllNodes(hasText(rows[0][0].enTitle!!, substring = true) and hasClickAction())[0].performSemanticsAction(SemanticsActions.RequestFocus)
        compose.settle(1_000)
        assertEquals(0 to rows[0][0].id, seen)
        var row = 0
        val turns = List(6) { KeyEvent.KEYCODE_DPAD_DOWN } + List(6) { KeyEvent.KEYCODE_DPAD_UP } +
            List(3) { KeyEvent.KEYCODE_DPAD_DOWN } + List(2) { KeyEvent.KEYCODE_DPAD_UP } + List(5) { KeyEvent.KEYCODE_DPAD_DOWN } + List(6) { KeyEvent.KEYCODE_DPAD_UP }
        for (pace in listOf(700L, 160L, 350L)) turns.forEachIndexed { n, code ->
            KeyLog.record(code); key(code); run(pace)
            row += if (code == KeyEvent.KEYCODE_DPAD_DOWN) 1 else -1
            assertEquals("press $n at $pace ms", row to rows[row][0].id, seen)
        }
    }

    /**
     * The strip on a page that isn't one of its own (My List: its icon under the strip), then Back to Home: the icon
     * goes back behind the strip's last icon as the strip centres itself again (e-); then My List again: it comes out
     * from behind it (f-). Every other frame, about 30 a second. (It faded where it was: the owner, 25 Dec.)
     */
    @Test fun menuPageLeaves() {
        val hero = Fake.video(2)
        var page by mutableStateOf("mylist")
        compose.mainClock.autoAdvance = false
        compose.activity.setContent {
            CinemaTheme {
                Box(Modifier.fillMaxSize().roomBackground()) {
                    RoomLit(hero.poster)
                    HeroBackdrop(hero)
                    Box(Modifier.fillMaxHeight()) { SideRail(railItems, page, onSelect = {}, controller = RailController()) }
                }
            }
        }
        compose.settle(3_000)
        frame("e-0000")
        page = "home"
        var at = 0L
        for (t in (32L..480L step 32L)) {
            run(t - at); at = t
            frame("e-%04d".format(t))
        }
        run(400)
        page = "mylist"
        at = 0L
        for (t in (32L..480L step 32L)) {
            run(t - at); at = t
            frame("f-%04d".format(t))
        }
    }

    /**
     * Leaving Settings, its icon at the bottom of the closed strip shrinks and fades where it is, as a page's icon under
     * the strip does (it jumped behind the strip's last icon and faded over it: the owner, 26 Dec).
     */
    @Test fun settingsIconLeavesInPlace() {
        var page by mutableStateOf("settings")
        compose.mainClock.autoAdvance = false
        compose.activity.setContent {
            CinemaTheme {
                Box(Modifier.fillMaxSize().roomBackground()) {
                    Box(Modifier.fillMaxHeight()) { SideRail(railItems, page, onSelect = {}, controller = RailController()) }
                }
            }
        }
        compose.settle(3_000)
        fun middle() = compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("Settings"), useUnmergedTree = true)[0]
            .fetchSemanticsNode().boundsInRoot.center.y
        val there = middle()
        assertTrue("at the bottom of the screen", there > compose.activity.window.decorView.height * 0.8f)
        frame("g-0000")
        page = "home"
        var at = 0L
        for (t in (32L..128L step 32L)) {
            run(t - at); at = t
            frame("g-%04d".format(t))
            assertEquals("still in its place $t ms on", there, middle(), 2f)
        }
        run(600)
        page = "settings"
        run(400)
        assertEquals("and back in it", there, middle(), 2f)
    }

    /** ▶ pressed every 110 ms (a held key's pace), five times: a frame just before each press, then as it settles. */
    @Test fun fastSteps() {
        stage()
        for (i in 1..5) {
            key(KeyEvent.KEYCODE_DPAD_RIGHT)
            run(106)
            frame("b-%d".format(i))
        }
        run(300); frame("b-settle-0300")
        run(700); frame("b-settle-1000")
    }
}

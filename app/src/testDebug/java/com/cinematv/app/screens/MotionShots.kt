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
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cinematv.app.ui.Strings
import com.cinematv.app.ui.components.MediaRow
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

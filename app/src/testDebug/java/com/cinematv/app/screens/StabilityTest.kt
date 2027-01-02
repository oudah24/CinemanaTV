package com.cinematv.app.screens

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cinematv.app.CinemaApp
import com.cinematv.app.data.model.Person
import com.cinematv.app.ui.Strings
import com.cinematv.app.ui.components.CardFrames
import com.cinematv.app.ui.components.FocusMemories
import com.cinematv.app.ui.components.FocusRestore
import com.cinematv.app.ui.components.MediaRow
import com.cinematv.app.ui.components.PageMove
import com.cinematv.app.ui.components.PersonCard
import com.cinematv.app.ui.components.RAIL_COLLAPSED
import com.cinematv.app.ui.components.RailController
import com.cinematv.app.ui.components.RoomLight
import com.cinematv.app.ui.components.SideRail
import com.cinematv.app.ui.components.TvRow
import com.cinematv.app.ui.components.roomBackground
import com.cinematv.app.ui.components.verticalStop
import com.cinematv.app.ui.screens.HeroBackdrop
import com.cinematv.app.ui.screens.ShowBackdrop
import com.cinematv.app.ui.screens.ShownPicture
import com.cinematv.app.ui.screens.railItems
import com.cinematv.app.ui.theme.CinemaTheme
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.io.File
import java.util.concurrent.TimeUnit

/** 1.67's stabilization, from the owner's TV (1 Jan 2027): artwork never gives way to a bare room, and the side menu always lights the page you're on. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class StabilityTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val backgrounds get() = CinemaApp.instance.repo.backdrops.backgrounds

    @Before fun fresh() {
        runBlocking { RoomLight.reset() }
        FocusMemories.reset(); FocusRestore.reset(); ShownPicture.reset(); PageMove.reset(); PageMove.onForTests = true
        File("build/scratch").mkdirs()
        compose.mainClock.autoAdvance = false
    }

    @After fun english() {
        Strings.arabic = false; PageMove.reset(); PageMove.onForTests = null
        // (the pictures drawn here, larger than the cards', don't go on into the other scenes')
        coil.Coil.imageLoader(CinemaApp.instance).memoryCache?.clear(); CinemaApp.instance.bigPictures.memoryCache?.clear()
    }

    /** Every clock moves [ms]: the screen's, Android's, and the real one (the pictures' threads). */
    private fun pass(ms: Long, step: Long = 16, real: Long = 4) {
        var t = 0L
        while (t < ms) {
            compose.mainClock.advanceTimeBy(step)
            ShadowLooper.idleMainLooper(step, TimeUnit.MILLISECONDS)
            Thread.sleep(real)
            t += step
        }
    }

    private fun picture(name: String): Bitmap {
        compose.activity.window.decorView.captureRoboImage("build/scratch/$name.png")
        return BitmapFactory.decodeFile("build/scratch/$name.png")
    }

    /** How light the part of the screen from ([x0], [y0]) to ([x1], [y1]) is (shares of it), 0–255. */
    private fun Bitmap.light(x0: Double, y0: Double, x1: Double, y1: Double): Double {
        var sum = 0.0; var n = 0
        for (y in (height * y0).toInt() until (height * y1).toInt() step 6) for (x in (width * x0).toInt() until (width * x1).toInt() step 6) {
            val c = getPixel(x, y); sum += 0.299 * Color.red(c) + 0.587 * Color.green(c) + 0.114 * Color.blue(c); n++
        }
        return sum / n
    }

    /** The pictures' places are drawn once (a big picture's own fade starts then), and the fade let run. */
    private fun settled(name: String) { pass(4_000, step = 80, real = 25); picture(name); pass(1_600, step = 80, real = 10) }

    private fun title(i: Int, id: String) = Fake.video(i).copy(nb = id).also { backgrounds.seedForTests(id, listOf(Fake.backdrop(i))) }

    // ---- artwork

    /** A title's pictures take turns on screen; the TV asleep (the app out of sight), none is loaded; then they go on. */
    @Test fun picturesDontTakeTurnsWhileTheTvSleeps() {
        val a = Fake.video(2).copy(nb = "98011")
        backgrounds.seedForTests(a.id, listOf(Fake.backdrop(2), Fake.backdrop(3), Fake.backdrop(5)))
        compose.activity.setContent { CinemaTheme { Box(Modifier.fillMaxSize().roomBackground()) { HeroBackdrop(a) } } }
        settled("turns")
        fun turnsIn(ms: Long): Int {
            var last = ShownPicture.of(a.id); var n = 0
            repeat((ms / 400).toInt()) { pass(400, step = 80, real = 10); val now = ShownPicture.of(a.id); if (now != last) { n++; last = now } }
            return n
        }
        assertTrue("they take turns on screen", turnsIn(20_000) >= 1)
        compose.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.CREATED)
        assertEquals("asleep", 0, turnsIn(60_000))
        compose.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
        assertTrue("awake again", turnsIn(20_000) >= 1)
    }

    /** From a title to the next, then quickly on to a third: the picture's place is never darker than both titles' own. */
    @Test fun aPictureStaysUntilTheNextIsThere() {
        val a = title(2, "98001"); val b = title(2, "98002"); val c = title(2, "98003")
        var on by mutableStateOf(a)
        compose.activity.setContent { CinemaTheme { Box(Modifier.fillMaxSize().roomBackground()) { HeroBackdrop(on) } } }
        settled("first")
        fun now(name: String) = picture(name).light(0.62, 0.06, 0.96, 0.3)
        val whole = now("hero-0")
        assertTrue("the first title's picture is there ($whole)", whole > 40)
        on = b
        val seen = ArrayList<Double>()
        repeat(14) { i -> pass(48); seen += now("hero-b$i"); if (i == 3) on = c }
        assertTrue("never the bare room between: $whole, then $seen", seen.all { it > whole * 0.93 })
    }

    /** A title whose pictures don't come isn't waited for forever, and never shows the last title's as its own. */
    @Test fun aPictureThatDoesntComeIsntWaitedForever() {
        val a = title(2, "98011")
        val b = Fake.video(4).copy(nb = "98012", imgObjUrl = "file:///nowhere/none.jpg").also { backgrounds.seedForTests("98012", listOf("file:///nowhere/a.jpg", "file:///nowhere/b.jpg")) }
        var on by mutableStateOf(a)
        compose.activity.setContent { CinemaTheme { Box(Modifier.fillMaxSize().roomBackground()) { HeroBackdrop(on) } } }
        settled("first")
        val whole = picture("none-0").light(0.62, 0.06, 0.96, 0.3)
        on = b
        pass(4_000, step = 80, real = 10)
        val after = picture("none-1").light(0.62, 0.06, 0.96, 0.3)
        assertTrue("the last title's picture has gone: $whole → $after", after < whole * 0.6)
        assertEquals("98012", PageMove.homePicture.titleId)
    }

    /** Opened before its picture had come, then Back once it's there: the picture is carried back to Home's top. */
    @Test fun backCarriesAPictureThatCameLate() {
        val late = title(2, "98021")
        var page by mutableStateOf("home")
        compose.activity.setContent {
            CinemaTheme {
                Box(Modifier.fillMaxSize().roomBackground()) {
                    if (page == "home") Box(Modifier.fillMaxSize().onPlaced { PageMove.placed(PageMove.HOME) }) { HeroBackdrop(late) }
                    else Box(Modifier.fillMaxSize().onPlaced { _ -> PageMove.placed("98021") }) {
                        ShowBackdrop(
                            late.poster, late.id, false,
                            Modifier.align(Alignment.TopEnd).fillMaxWidth(PageMove.PAGE_PICTURE_WIDTH).fillMaxHeight(PageMove.PAGE_PICTURE_HEIGHT)
                                .onPlaced { c -> PageMove.pagePicture.placed(c) },
                            spot = PageMove.pagePicture,
                        )
                        PageMove.PictureSlot(PageMove.pagePicture)
                        SideEffect { PageMove.ready("98021") }
                    }
                    PageMove.Layer()
                }
            }
        }
        pass(160, real = 1)
        assertTrue("Home's top is there", PageMove.homePicture.onScreen())
        assertFalse("its picture isn't there yet", PageMove.homePicture.settled())
        PageMove.open("98021", { page = "title" }, PageMove.homeLogo, PageMove.homePicture, PageMove.homeText)
        settled("late-drawn")
        assertEquals("the title's page is open", "title", page)
        assertTrue("its picture has come", PageMove.pagePicture.settled())
        PageMove.back("98021") { page = "home" }
        var carried = false
        repeat(60) { pass(16, real = 20); if (page == "home" && PageMove.carrying(PageMove.homePicture)) carried = true }
        assertEquals("home", page)
        assertTrue("the picture glides back to Home's top (Home's: ${PageMove.homePicture.titleId}, the page's: ${PageMove.pagePicture.titleId})", carried)
    }

    /** The test build's look at a page at rest: a page that keeps moving says what moves it; a still one, nothing. */
    @Test fun aPageAtRestSaysWhatMovesIt() {
        var pulsing by mutableStateOf(true)
        compose.activity.setContent { CinemaTheme { Box(Modifier.fillMaxSize().roomBackground()) { if (pulsing) com.cinematv.app.ui.components.SkeletonRows(1) } } }
        pass(400)
        val window = compose.activity.window.decorView
        fun look(): com.cinematv.app.perf.Rest {
            var r: com.cinematv.app.perf.Rest? = null
            val t = Thread { r = com.cinematv.app.perf.lookAtRest("home", 600L, window) { 0 } }.apply { start() }
            while (t.isAlive) pass(16)
            return r!!
        }
        val moving = look()
        assertTrue("changes: $moving", moving.changes > 5)
        assertTrue("by: ${moving.by}", moving.by.first().first.startsWith("InfiniteTransition"))
        if (com.cinematv.app.perf.Perf.on) assertEquals(listOf("placeholders"), moving.moving)
        assertTrue("waiting: $moving", moving.waiting > 50)
        pulsing = false; pass(400)
        val still = look()
        assertEquals("$still", 0, still.changes)
        assertEquals(emptyList<String>(), still.moving)
        assertEquals("$still", 0, still.waiting)
    }

    // ---- the side menu

    /** A key of the remote, as the app's window takes it (MainActivity notes it first). */
    private fun key(code: Int) {
        com.cinematv.app.ui.components.KeyLog.record(code)
        compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
        compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
    }

    private fun where() = compose.onAllNodes(isFocused()).fetchSemanticsNodes().joinToString { n ->
        n.boundsInRoot.toString() + " " + n.config.joinToString { (k, v) -> if (k.name == "Text" || k.name == "ContentDescription") "$v" else "" }
    }

    private var section by mutableStateOf("home")
    private val rail = RailController()

    private fun menu(rtl: Boolean) {
        val titles = Fake.videos(0, 6)
        compose.activity.setContent {
            val input = LocalInputModeManager.current
            SideEffect { input.requestInputMode(InputMode.Keyboard) }
            CompositionLocalProvider(LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr) {
                CinemaTheme {
                    Box(Modifier.fillMaxSize().roomBackground()) {
                        Box(Modifier.fillMaxSize().padding(start = RAIL_COLLAPSED).focusRequester(rail.page).verticalStop()) {
                            Column(Modifier.padding(top = 200.dp)) { MediaRow("Row", titles, false, onFocus = {}, onClick = {}, focusKeyPrefix = "stable$rtl") }
                        }
                        Box(Modifier.fillMaxHeight()) { SideRail(railItems, section, onSelect = { section = it }, controller = rail) }
                    }
                }
            }
        }
        pass(2_000, step = 80, real = 10)
        com.cinematv.app.ui.components.KeyLog.record(KeyEvent.KEYCODE_DPAD_UP)
        compose.onAllNodes(hasText(titles[0].enTitle!!, substring = true) and hasClickAction())[0].performSemanticsAction(SemanticsActions.RequestFocus)
        pass(600)
        assertTrue("the highlight starts on the page's first card: ${where()}", where().contains(titles[0].enTitle!!))
    }

    /** [label]'s entry has the highlight, and it shows: white behind the entry, dark where its icon is. */
    private fun lit(label: String, why: String) {
        assertTrue("$why: the menu is open (the highlight: ${where()})", rail.isOpen)
        val nodes = compose.onAllNodes(hasContentDescription(label) and hasClickAction() and isFocused()).fetchSemanticsNodes()
        assertEquals("$why: the highlight is on $label", 1, nodes.size)
        val box = nodes[0].boundsInRoot
        val shot = picture("menu")
        val kx = shot.width / compose.activity.window.decorView.width.toFloat()
        var white = 0; var dark = 0
        for (y in (box.top * kx).toInt() + 4 until (box.bottom * kx).toInt() - 4) for (x in (box.left * kx).toInt() + 8 until (box.right * kx).toInt() - 8) {
            val g = Color.green(shot.getPixel(x, y)); if (g > 235) white++ else if (g < 60) dark++
        }
        assertTrue("$why: $label's highlight shows (white $white, its name and icon $dark)", white > 1_000 && dark > 100)
    }

    private fun inAndOut(rtl: Boolean) {
        val (into, out) = if (rtl) KeyEvent.KEYCODE_DPAD_RIGHT to KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_LEFT to KeyEvent.KEYCODE_DPAD_RIGHT
        menu(rtl)
        // every page, from its own place in the menu
        for (item in railItems) {
            section = item.key; pass(500)
            key(into); pass(500)
            lit(item.label, "into the menu on ${item.key}")
            key(out); pass(400)
            assertFalse("out of it again", rail.isOpen)
            assertTrue("back on the page's own card: ${where()}", where().contains("The Long Horizon"))
        }
        section = "home"; pass(500)
        // in, out and in again before the screen has drawn once: open, not a closed strip with the highlight lost on it
        key(into); key(out); key(into); pass(500)
        lit("Home", "in, out, in at once")
        key(out); key(into); pass(500)
        lit("Home", "out and in at once")
        // along the menu: the page you're on stays it until another is chosen
        key(KeyEvent.KEYCODE_DPAD_DOWN); pass(400)
        lit("Movies", "▼"); assertEquals("home", section)
        compose.activity.onBackPressedDispatcher.onBackPressed(); pass(500)
        assertFalse("Back closes it", rail.isOpen); assertTrue("… back on its card: ${where()}", where().contains("The Long Horizon"))
        key(into); pass(500)
        lit("Home", "in again: on the page you're on, not where you were in the menu")
    }

    @Test fun theMenuLightsThePageYoureOn() = inAndOut(rtl = false)
    @Test fun theMenuLightsThePageYoureOnArabic() = inAndOut(rtl = true)

    // ---- people

    private fun people(arabic: Boolean, name: String) {
        Strings.arabic = arabic
        val cast = listOf(
            Person("1", if (arabic) "أحمد زكي" else "Nora Fields", "Actor", Fake.poster(0)), Person("2", if (arabic) "ليلى مراد" else "Christopher Vandenberg", "Actor", Fake.poster(6)),
            Person("3", if (arabic) "يوسف شاهين" else "Omar Haddad", "Director", Fake.backdrop(2)), Person("4", if (arabic) "سعاد حسني" else "Ines Duarte", "Actor", null),
            Person("5", if (arabic) "عمر الشريف" else "Theo Marsh", "Writer", Fake.poster(4)), Person("6", if (arabic) "فاتن حمامة" else "Hana Sato", "Actor", Fake.poster(8)),
            Person("7", if (arabic) "محمود المليجي" else "Luca Ferri", "Actor", Fake.poster(5)), Person("8", if (arabic) "نادية لطفي" else "Maya Lind", "Actor", Fake.poster(3)),
        )
        compose.activity.setContent {
            val input = LocalInputModeManager.current
            SideEffect { input.requestInputMode(InputMode.Keyboard) }
            CompositionLocalProvider(LocalLayoutDirection provides if (arabic) LayoutDirection.Rtl else LayoutDirection.Ltr) {
                CinemaTheme {
                    Box(Modifier.fillMaxSize().roomBackground()) {
                        Column(Modifier.padding(start = RAIL_COLLAPSED, top = 40.dp)) {
                            com.cinematv.app.ui.components.RowTitle(com.cinematv.app.ui.t("Cast & crew"))
                            TvRow(cast, key = { p -> p.id!! }, frame = CardFrames.Person, memory = com.cinematv.app.ui.components.rememberFocusMemory("people$arabic")) { p, _, _ -> PersonCard(p) {} }
                            MediaRow(com.cinematv.app.ui.t("More like this"), Fake.videos(3, 8), arabic, onFocus = {}, onClick = {})
                        }
                    }
                }
            }
        }
        pass(3_000, step = 80, real = 25)
        compose.onAllNodes(hasContentDescription(cast[0].name) and hasClickAction())[0].performSemanticsAction(SemanticsActions.RequestFocus)
        pass(1_200, step = 80, real = 10)
        compose.activity.window.decorView.captureRoboImage("build/screens/$name.png")
    }

    @Test fun castRow() = people(false, "92-cast-row")
    @Test fun castRowArabic() = people(true, "93-cast-row-ar")
}

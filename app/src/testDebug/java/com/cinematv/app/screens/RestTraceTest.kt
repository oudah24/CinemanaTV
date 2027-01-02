package com.cinematv.app.screens

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cinematv.app.ui.screens.AppStateViewModel
import com.cinematv.app.CinemaApp
import com.cinematv.app.ui.Strings
import com.cinematv.app.ui.components.*
import com.cinematv.app.ui.screens.*
import com.cinematv.app.ui.theme.CinemaTheme
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class RestTraceTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val backgrounds get() = CinemaApp.instance.repo.backdrops.backgrounds

    @Before fun fresh() {
        runBlocking { RoomLight.reset() }
        FocusMemories.reset(); FocusRestore.reset(); ShownPicture.reset(); PageMove.reset(); PageMove.onForTests = true
        compose.mainClock.autoAdvance = false
    }
    @After fun done() {
        PageMove.reset(); PageMove.onForTests = null
        coil.Coil.imageLoader(CinemaApp.instance).memoryCache?.clear(); CinemaApp.instance.bigPictures.memoryCache?.clear()
    }
    private fun pass(ms: Long, step: Long = 16, real: Long = 3) {
        var t = 0L
        while (t < ms) { compose.mainClock.advanceTimeBy(step); ShadowLooper.idleMainLooper(step, TimeUnit.MILLISECONDS); Thread.sleep(real); t += step }
    }
    private fun rest(name: String, seconds: Int) {
        var draws = 0
        val writes = HashMap<String, Int>(); val sample = HashMap<String, String>()
        compose.activity.window.decorView.viewTreeObserver.addOnDrawListener { draws++ }
        val h = Snapshot.registerApplyObserver { set, _ -> set.forEach { o ->
            val k = o.javaClass.simpleName + "@" + System.identityHashCode(o).toString(16)
            synchronized(writes) { writes[k] = (writes[k] ?: 0) + 1; val s = o.toString().take(70); sample[k] = (sample[k]?.take(150) ?: "") + (if ((writes[k] ?: 0) % 40 == 1) " | $s" else "") }
        } }
        val per = ArrayList<Int>()
        repeat(seconds) { val b = draws; pass(1_000); per += draws - b }
        h.dispose()
        println("TRACE $name draws/s $per writes " + synchronized(writes) { writes.entries.sortedByDescending { it.value }.take(7).joinToString(" ;; ") { "${it.key} x${it.value} ${sample[it.key]}" } })
    }

    @Test fun hero() {
        val a = Fake.video(2).copy(nb = "98111")
        backgrounds.seedForTests(a.id, listOf(Fake.backdrop(2), Fake.backdrop(3), Fake.backdrop(5)))
        compose.activity.setContent { CinemaTheme { Box(Modifier.fillMaxSize().roomBackground()) { HeroBackdrop(a) } } }
        pass(11_000); rest("1-hero", 20)
    }

    @Test fun home() {
        Strings.arabic = false
        val app = CinemaApp.instance
        runBlocking {
            app.stores.updateSettings { it.copy(arabicUi = false) }; app.repo.backdrops.loadSaved()
            app.repo.catalog.seedHomeForTests(listOf(0 to "Action", 20 to "Drama", 40 to "Comedy").map { (from, title) ->
                com.cinematv.app.data.repo.Row("t$from", title, Fake.videos(from, 10))
            })
        }
        backgrounds.seedForTests(Fake.video(0).id, listOf(Fake.backdrop(2), Fake.backdrop(3), Fake.backdrop(5)))
        val rail = RailController()
        compose.activity.setContent {
            val input = LocalInputModeManager.current
            SideEffect { input.requestInputMode(InputMode.Keyboard) }
            CinemaTheme {
                val s: AppStateViewModel = viewModel()
                Box(Modifier.fillMaxSize().roomBackground()) {
                    Box(Modifier.fillMaxSize().padding(start = RAIL_COLLAPSED).focusRequester(rail.page).verticalStop()) { HomeSection(s, {}, { _, _ -> }, { _, _ -> }) }
                    SideRail(railItems, "home", onSelect = {}, controller = rail)
                    PageMove.Layer()
                }
            }
        }
        pass(14_000); rest("2-home", 20)
    }

    @Test fun cards() {
        val v = Fake.videos(0, 8).mapIndexed { i, x -> if (i == 0) x.copy(nb = "98120", enTitle = "A Very Long Title That Never Fits Under Its Own Card Whatever Is Done About It") else x }
        compose.activity.setContent {
            val input = LocalInputModeManager.current
            SideEffect { input.requestInputMode(InputMode.Keyboard) }
            CinemaTheme { Box(Modifier.fillMaxSize().roomBackground()) { Column(Modifier.padding(top = 200.dp)) { MediaRow("Row", v, false, onFocus = {}, onClick = {}) } } }
        }
        pass(2_000)
        compose.onAllNodes(hasText("A Very Long", substring = true) and hasClickAction())[0].performSemanticsAction(SemanticsActions.RequestFocus)
        pass(3_000); rest("3-long-name", 12)
    }

    @Test fun back() {
        val late = Fake.video(2).copy(nb = "98131")
        backgrounds.seedForTests(late.id, listOf(Fake.backdrop(2), Fake.backdrop(3), Fake.backdrop(5)))
        var page by mutableStateOf("home")
        compose.activity.setContent {
            CinemaTheme {
                Box(Modifier.fillMaxSize().roomBackground()) {
                    if (page == "home") Box(Modifier.fillMaxSize().onPlaced { PageMove.placed(PageMove.HOME) }) { HeroBackdrop(late) }
                    else Box(Modifier.fillMaxSize().onPlaced { PageMove.placed("98131") }) {
                        ShowBackdrop(late.poster, late.id, false,
                            Modifier.align(Alignment.TopEnd).fillMaxWidth(PageMove.PAGE_PICTURE_WIDTH).fillMaxHeight(PageMove.PAGE_PICTURE_HEIGHT).onPlaced { c -> PageMove.pagePicture.placed(c) },
                            spot = PageMove.pagePicture)
                        PageMove.PictureSlot(PageMove.pagePicture)
                        SideEffect { PageMove.ready("98131") }
                    }
                    PageMove.Layer()
                }
            }
        }
        pass(11_000)
        PageMove.open("98131", { page = "title" }, PageMove.homeLogo, PageMove.homePicture, PageMove.homeText)
        pass(4_000); rest("4-title", 11)
        PageMove.back("98131") { page = "home" }
        pass(4_000); rest("5-home-after-back", 20)
    }
}

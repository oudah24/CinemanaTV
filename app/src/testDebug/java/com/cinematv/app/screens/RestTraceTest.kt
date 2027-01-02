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
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class RestTraceTest {
    @get:Rule val compose = androidx.compose.ui.test.junit4.createAndroidComposeRule<ComponentActivity>()
    private val app get() = CinemaApp.instance
    private val act get() = compose.activity

    private fun pass(ms: Long, step: Long = 16, real: Long = 3) {
        var t = 0L
        while (t < ms) { compose.mainClock.advanceTimeBy(step); ShadowLooper.idleMainLooper(step, TimeUnit.MILLISECONDS); Thread.sleep(real); t += step }
    }
    private fun session(s: Any?) { com.cinematv.app.data.repo.Stores::class.java.getDeclaredField("cachedSession").apply { isAccessible = true }.set(app.stores, s) }
    private fun key(code: Int) { act.dispatchKeyEvent(android.view.KeyEvent(0, code)); act.dispatchKeyEvent(android.view.KeyEvent(1, code)) }
    private fun rest(name: String, seconds: Int) {
        val writes = HashMap<String, Int>(); val sample = HashMap<String, String>(); var n = 0
        val h = Snapshot.registerApplyObserver { set, _ -> synchronized(writes) { n++; set.forEach { o ->
            val k = o.javaClass.simpleName + "@" + System.identityHashCode(o).toString(16)
            writes[k] = (writes[k] ?: 0) + 1; if ((writes[k] ?: 0) % 60 == 1) sample[k] = (sample[k]?.take(160) ?: "") + " | " + o.toString().take(60)
        } } }
        val stacks = HashMap<String, Int>()
        val g = Snapshot.registerGlobalWriteObserver { o ->
            val st = Throwable().stackTrace.filter { e -> e.className.startsWith("com.cinematv") && "RestTrace" !in e.className || "animation" in e.className || "focus" in e.className || "Recomposer" in e.className }
                .take(5).joinToString("<") { e -> e.className.substringAfterLast('.') + "." + e.methodName + ":" + e.lineNumber }
            synchronized(stacks) { val k = o.javaClass.simpleName + "@" + System.identityHashCode(o).toString(16) + " " + st; stacks[k] = (stacks[k] ?: 0) + 1 }
        }
        val per = ArrayList<Int>()
        var wants = 0
        val pre = android.view.ViewTreeObserver.OnPreDrawListener { wants++; true }
        act.window.decorView.viewTreeObserver.addOnPreDrawListener(pre)
        val w = ArrayList<Int>()
        repeat(seconds) { val b = n; val c = wants; pass(1_000); per += n - b; w += wants - c }
        act.window.decorView.viewTreeObserver.removeOnPreDrawListener(pre)
        h.dispose(); g.dispose()
        println("TRACE $name stacks " + synchronized(stacks) { stacks.entries.sortedByDescending { it.value }.take(8).joinToString(" ;; ") { "x${it.value} ${it.key}" } })
        println("TRACE $name REDRAWS/s $w changes/s $per " +
            synchronized(writes) { writes.entries.sortedByDescending { it.value }.take(8).joinToString(" ;; ") { "${it.key} x${it.value} ${sample[it.key]}" } })
        runCatching { act.run { window.decorView.captureRoboImage("build/screens/trace-$name.png") } }
    }

    @Suppress("UNCHECKED_CAST")
    private fun arts(): MutableMap<String, com.cinematv.app.data.repo.CardArt> =
        com.cinematv.app.data.repo.CardLooks::class.java.getDeclaredField("arts").apply { isAccessible = true }.get(app.repo.backdrops.cards) as MutableMap<String, com.cinematv.app.data.repo.CardArt>

    private fun art(t: String, s: String, l: String, p: String, n: String) = com.cinematv.app.data.repo.CardArt(titled = t, scene = s, logo = l, poster = p, name = n)

    private fun likeHisTv() {
        com.cinematv.app.CinemaApp::class.java.getDeclaredField("lowMemory\$delegate").apply { isAccessible = true }.set(app, lazyOf(false))
    }

    @Test fun series() {
        likeHisTv(); compose.mainClock.autoAdvance = false
        val vm = androidx.lifecycle.ViewModelProvider(act, androidx.lifecycle.viewmodel.viewModelFactory { addInitializer(BrowseViewModel::class) { BrowseViewModel("2") } })["browse_2", BrowseViewModel::class.java]
        vm.paged.seedForTests(Fake.videos(0, 80))
        act.setContent { val input = LocalInputModeManager.current; SideEffect { input.requestInputMode(InputMode.Keyboard) }
            CinemaTheme { Box(Modifier.fillMaxSize().roomBackground()) { val s: AppStateViewModel = viewModel(); Box(Modifier.fillMaxSize().padding(start = RAIL_COLLAPSED)) { BrowseSection("2", "Series", s) {} } } } }
        pass(4_000)
        repeat(4) { KeyLog.record(android.view.KeyEvent.KEYCODE_DPAD_DOWN); key(android.view.KeyEvent.KEYCODE_DPAD_DOWN); pass(700) }
        pass(6_000); rest("s-series", 10)
    }

    @Test fun likeTheOwners() {
        likeHisTv()
        Strings.arabic = false
        PageMove.reset(); PageMove.onForTests = true
        runBlocking { RoomLight.reset() }
        FocusMemories.reset(); FocusRestore.reset(); ShownPicture.reset(); Covers.reset()
        compose.mainClock.autoAdvance = false
        val now = System.currentTimeMillis()
        val shows = (0 until 5).map { Fake.video(it).copy(nb = (95_000 + it).toString(), kind = if (it == 3) "1" else "2") }
        fun place(i: Int, pos: Long, up: Boolean) = com.cinematv.app.data.repo.ProgressEntry(
            videoId = if (i == 3) shows[3].id else (96_000 + i).toString(), positionMs = pos, durationMs = 2_640_000, updatedAt = now - i * 60_000,
            title = shows[i].enTitle!!, image = Fake.poster(i), seriesId = if (i == 3) null else shows[i].id, season = if (i == 3) 0 else 1, episode = if (i == 3) 0 else i + 3, upNext = up)
        runBlocking {
            app.stores.updateSettings { it.copy(arabicUi = false) }; app.repo.backdrops.loadSaved()
            app.repo.catalog.seedHomeForTests(listOf(0 to "Action", 20 to "Drama", 40 to "Comedy").map { (from, title) ->
                com.cinematv.app.data.repo.Row("t$from", title, Fake.videos(from, 10))
            }, now)
            app.stores.saveProgressFor(app.stores.ownerNow(), place(0, 900_000, false), place(1, 0, true), place(2, 1_200_000, false), place(3, 1_000_000, false), place(4, 300_000, false))
        }
        shows.forEach { app.repo.catalog.seedForTests(it) }
        val a = arts()
        a[shows[0].id] = art("", Fake.backdrop(0), Fake.poster(5), Fake.poster(0), "The Long Horizon")
        a[shows[1].id] = art(Fake.backdrop(1), "", "", Fake.poster(1), "Neon Tide")
        a[shows[2].id] = art("", "", "", Fake.poster(2), "White Silence")
        a[shows[3].id] = art("", Fake.backdrop(3), "", Fake.poster(3), "Roots")
        a["90000"] = art("", Fake.backdrop(0), Fake.poster(5), Fake.poster(0), "X"); a["90001"] = art(Fake.backdrop(1), Fake.backdrop(6), Fake.poster(5), Fake.poster(1), "Y")
        for (v in shows.map { it.id } + listOf("90000", "90001", "90002")) app.repo.backdrops.backgrounds.seedForTests(v, listOf(Fake.backdrop(2), Fake.backdrop(3), Fake.backdrop(5)))
        val rail = RailController()
        act.setContent {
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
        fun press(c: Int) { KeyLog.record(c); key(c); pass(600) }
        pass(14_000); rest("a-continue-1", 12)
        press(android.view.KeyEvent.KEYCODE_DPAD_RIGHT); pass(12_000); rest("b-continue-2", 12)
        press(android.view.KeyEvent.KEYCODE_DPAD_RIGHT); pass(12_000); rest("c-continue-3-poster", 12)
        press(android.view.KeyEvent.KEYCODE_DPAD_RIGHT); pass(12_000); rest("d-continue-4-film", 12)
        press(android.view.KeyEvent.KEYCODE_DPAD_DOWN); pass(12_000); rest("e-row-below", 12)
        press(android.view.KeyEvent.KEYCODE_DPAD_DOWN); pass(12_000); rest("f-row-below-2", 12)
        PageMove.reset(); PageMove.onForTests = null
    }
}

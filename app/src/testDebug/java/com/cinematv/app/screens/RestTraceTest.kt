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
    @get:Rule val compose = androidx.compose.ui.test.junit4.createEmptyComposeRule()
    private val app get() = CinemaApp.instance
    private lateinit var act: com.cinematv.app.MainActivity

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
        repeat(seconds) { val b = n; pass(1_000); per += n - b }
        h.dispose(); g.dispose()
        println("TRACE $name stacks " + synchronized(stacks) { stacks.entries.sortedByDescending { it.value }.take(8).joinToString(" ;; ") { "x${it.value} ${it.key}" } })
        println("TRACE $name changes/s $per " +
            synchronized(writes) { writes.entries.sortedByDescending { it.value }.take(8).joinToString(" ;; ") { "${it.key} x${it.value} ${sample[it.key]}" } })
        runCatching { act.run { window.decorView.captureRoboImage("build/screens/trace-$name.png") } }
    }

    @Test fun wholeApp() {
        Strings.arabic = false
        PageMove.reset(); PageMove.onForTests = true
        runBlocking {
            app.stores.updateSettings { it.copy(arabicUi = false) }; app.repo.backdrops.loadSaved()
            app.repo.catalog.seedHomeForTests(listOf(0 to "Action", 20 to "Drama", 40 to "Comedy").map { (from, title) ->
                com.cinematv.app.data.repo.Row("t$from", title, Fake.videos(from, 10))
            }, System.currentTimeMillis())
        }
        app.repo.catalog.seedForTests(Fake.video(0))
        app.repo.backdrops.backgrounds.seedForTests(Fake.video(0).id, listOf(Fake.backdrop(2), Fake.backdrop(3), Fake.backdrop(5)))
        session(com.cinematv.app.data.repo.Session("a", "", Long.MAX_VALUE, "", "Test"))
        compose.mainClock.autoAdvance = false
        val scenario = androidx.test.core.app.ActivityScenario.launch(com.cinematv.app.MainActivity::class.java)
        try {
            scenario.onActivity { act = it }
            pass(14_000); rest("1-home", 20)
            key(android.view.KeyEvent.KEYCODE_DPAD_CENTER); pass(12_000); rest("2-title", 20)
            key(android.view.KeyEvent.KEYCODE_BACK); pass(12_000); rest("3-home-after-back", 20)
            key(android.view.KeyEvent.KEYCODE_DPAD_LEFT); pass(1_000); key(android.view.KeyEvent.KEYCODE_DPAD_DOWN); pass(500); key(android.view.KeyEvent.KEYCODE_DPAD_CENTER)
            pass(12_000); rest("4-movies", 12)
        } finally {
            scenario.close(); session(null); PageMove.reset(); PageMove.onForTests = null
            coil.Coil.imageLoader(app).memoryCache?.clear(); app.bigPictures.memoryCache?.clear()
        }
    }
}

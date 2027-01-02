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
        repeat(seconds) { val b = n; pass(1_000); per += n - b }
        h.dispose(); g.dispose()
        println("TRACE $name stacks " + synchronized(stacks) { stacks.entries.sortedByDescending { it.value }.take(8).joinToString(" ;; ") { "x${it.value} ${it.key}" } })
        println("TRACE $name changes/s $per " +
            synchronized(writes) { writes.entries.sortedByDescending { it.value }.take(8).joinToString(" ;; ") { "${it.key} x${it.value} ${sample[it.key]}" } })
        runCatching { act.run { window.decorView.captureRoboImage("build/screens/trace-$name.png") } }
    }

    @Composable private fun Page(content: @Composable BoxScope.() -> Unit) {
        val input = LocalInputModeManager.current
        SideEffect { input.requestInputMode(InputMode.Keyboard) }
        CinemaTheme { Box(Modifier.fillMaxSize().roomBackground(), content = content) }
    }
    private fun focus(text: String) = compose.onAllNodes(hasText(text, substring = true) and hasClickAction())[0].performSemanticsAction(SemanticsActions.RequestFocus)

    @Test fun longName() {
        compose.mainClock.autoAdvance = false
        val v = Fake.videos(0, 3)
        act.setContent { Page { Row(Modifier.padding(60.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            v.forEachIndexed { i, x -> BannerCard(x, false, line = if (i == 0) "S1 \u00b7 E12 \u00b7 The Long Way Home Through the Mountains and Over the Sea" else "S1 \u00b7 E3", titleTop = true) {} }
        } } }
        pass(2_000); focus("The Long Way"); pass(3_000); rest("5-long-episode-name", 24)
    }

    @Test fun series() {
        compose.mainClock.autoAdvance = false
        val vm = androidx.lifecycle.ViewModelProvider(act, androidx.lifecycle.viewmodel.viewModelFactory { addInitializer(BrowseViewModel::class) { BrowseViewModel("2") } })["browse_2", BrowseViewModel::class.java]
        vm.paged.seedForTests(Fake.videos(0, 20))
        act.setContent { Page { val s: AppStateViewModel = viewModel(); Box(Modifier.fillMaxSize().padding(start = RAIL_COLLAPSED)) { BrowseSection("2", "Series", s) {} } } }
        pass(4_000); focus("Roots"); pass(4_000); rest("6-series", 15)
    }
}

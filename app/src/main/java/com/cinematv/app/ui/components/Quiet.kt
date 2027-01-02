package com.cinematv.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.cinematv.app.data.repo.Connection
import com.cinematv.app.ui.t
import com.cinematv.app.ui.theme.C
import com.cinematv.app.ui.theme.Motion
import com.cinematv.app.ui.theme.Ui
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

/**
 * When background work (the text reader, pictures fetched ahead) holds back: while the highlight moves (a key
 * pressed a moment ago: rows and pages glide, and every frame counts), while a page opens or closes
 * ([PageMove]), while a big picture fades in, and while the app isn't on screen.
 */
object Quiet {
    /** The app is in the background (MainActivity: between onStop and onStart). */
    var hidden: Boolean
        get() = away.value
        set(v) { away.value = v }
    private val away = kotlinx.coroutines.flow.MutableStateFlow(false)
    /** Waits until the app is on screen, without looking again and again meanwhile (until 1.67 each worker did, every second of the TV's sleep). */
    suspend fun untilShown() { away.first { !it } }
    val busy: Boolean get() = hidden || PageMove.running || System.currentTimeMillis().let { it - KeyLog.at < MOVING_MS || it < fadingUntil }

    /** How long since the last key (ms). */
    fun restedMs(): Long = System.currentTimeMillis() - KeyLog.at

    /** A big picture fades in, for [ms]: every frame counts as well. */
    fun fading(ms: Int) { fadingUntil = System.currentTimeMillis() + ms }
    @Volatile private var fadingUntil = 0L
    private const val MOVING_MS = 450L
}

/**
 * A small "Reconnecting…" note in the top corner while Cinemana can't be reached (what failed is tried again
 * by itself, see [Connection]). A single hiccup shows nothing; it goes when an answer comes, or a while
 * after the last failure. Never over a video.
 */
@Composable
fun BoxScope.ReconnectingPill() {
    val since by Connection.troubleSince.collectAsState()
    var show by remember { mutableStateOf(false) }
    LaunchedEffect(since) {
        show = false
        if (since == 0L) return@LaunchedEffect
        delay(1_500)
        while (Connection.failingLately()) { show = true; delay(1_000) }
        show = false
        Connection.settle(since)
    }
    AnimatedVisibility(
        visible = show && !PosterWarmer.playerOpen,
        enter = fadeIn(tween(Motion.IN_MS)), exit = fadeOut(tween(Motion.OUT_MS)),
        modifier = Modifier.align(Alignment.TopEnd).padding(top = 22.dp, end = 28.dp),
    ) {
        Row(
            Modifier.background(C.SurfaceHi, Ui.Pill).padding(horizontal = 16.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            com.cinematv.app.perf.MovingHere("Reconnecting")
            CircularProgressIndicator(Modifier.size(14.dp), color = Color.White, strokeWidth = 2.dp)
            Spacer(Modifier.width(10.dp))
            Text(t("Reconnecting…"), style = MaterialTheme.typography.labelLarge, color = C.Text)
        }
    }
}

@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.cinematv.app.player

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.media.MediaFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalContext
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.video.VideoFrameMetadataListener
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The TV's refresh rate matched to the video's frame rate while the player is open (#257): films (24 frames a
 * second) and series made at 25 play without the judder a 60 Hz screen gives them (3:2 pulldown), which shows most
 * in slow camera pans. Settings → Playback → "Match the video's frame rate":
 *
 * - "tv" (the default): on Android 12+ the video's surface asks for the video's exact rate with
 *   CHANGE_FRAME_RATE_ALWAYS, as Android recommends for films; whether the screen switches is then the TV's own
 *   "Match content frame rate" setting (Display & Sound). Android 11: Media3's own request (it switches only when
 *   that is seamless). Older: nothing.
 * - "always": the app picks the TV's screen mode itself through the window (preferredDisplayModeId): the same
 *   resolution, at a refresh rate showing every frame the same number of times. Back to the TV's own mode when
 *   the player closes.
 * - "off": the screen is never asked to change (Media3's own request switched off too).
 *
 * The video's rate: the one the stream declares, else measured from its first frames (the median of 48 gaps
 * between frames), snapped to the usual rates (23.976, 24, 25, 29.97, 30, 50, 59.94, 60…).
 */
internal class FrameRateMatch(
    private val activity: Activity?,
    private val player: ExoPlayer,
    private val surfaceView: () -> SurfaceView?,
    private val mode: String,
) : VideoFrameMetadataListener, Player.Listener {
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var stopped = true

    // measured on the player's own thread
    private val gaps = LongArray(48)
    private var count = 0
    private var lastPts = C.TIME_UNSET
    @Volatile private var known = false
    @Volatile private var measureAgain = false

    private var askedRate = 0f       // "tv": the rate the surface asked for
    private var modeSet = false      // "always": a screen mode of ours is in use

    // "tv": the video's surface is made again after the app was away (Home, then back): ask again on the new one
    private var holder: SurfaceHolder? = null
    private val surfaceAgain = object : SurfaceHolder.Callback {
        override fun surfaceCreated(h: SurfaceHolder) {
            val r = askedRate
            if (r > 0f && !stopped) { askedRate = 0f; apply(r, tries = 6) }
        }
        override fun surfaceChanged(h: SurfaceHolder, format: Int, width: Int, height: Int) {}
        override fun surfaceDestroyed(h: SurfaceHolder) {}
    }

    fun start() {
        stopped = false
        when (mode) {
            "off" -> { strategy(C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF); return }
            "tv" -> if (Build.VERSION.SDK_INT < 31) return     // Media3's own request (seamless only), as before
        }
        // asked by us (Media3's own request would undo ours: it asks only for seamless switches)
        strategy(C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF)
        runCatching { player.setVideoFrameMetadataListener(this) }
        player.addListener(this)
    }

    fun stop() {
        stopped = true
        main.removeCallbacksAndMessages(null)
        runCatching { player.clearVideoFrameMetadataListener(this) }
        runCatching { player.removeListener(this) }
        holder?.removeCallback(surfaceAgain)
        holder = null
        if (askedRate > 0f && Build.VERSION.SDK_INT >= 31) runCatching {
            surfaceView()?.holder?.surface?.takeIf { it.isValid }
                ?.setFrameRate(0f, Surface.FRAME_RATE_COMPATIBILITY_DEFAULT, Surface.CHANGE_FRAME_RATE_ONLY_IF_SEAMLESS)
        }
        askedRate = 0f
        if (modeSet) screenMode(0)
        strategy(C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_ONLY_IF_SEAMLESS)      // Media3's default again
    }

    private fun strategy(s: Int) { runCatching { player.setVideoChangeFrameRateStrategy(s) } }

    // ---- the video's rate (the player's own thread) ----

    override fun onVideoFrameAboutToBeRendered(presentationTimeUs: Long, releaseTimeNs: Long, format: Format, mediaFormat: MediaFormat?) {
        if (measureAgain) { measureAgain = false; known = false; count = 0; lastPts = C.TIME_UNSET }
        if (known) return
        if (format.frameRate > 1f) { found(format.frameRate); return }      // declared by the stream
        val last = lastPts
        lastPts = presentationTimeUs
        if (last == C.TIME_UNSET) return
        val gap = presentationTimeUs - last
        when {
            gap in 4_000L..100_000L -> if (count < gaps.size) gaps[count++] = gap      // 10 to 250 frames a second
            else -> count = 0                                                       // a jump (seeking): start over
        }
        if (count == gaps.size) found(1_000_000f / gaps.copyOf().apply { sort() }[count / 2])
    }

    private fun found(raw: Float) {
        known = true
        val fps = usualRate(raw)
        main.post { if (!stopped) apply(fps, tries = 6) }
    }

    // the next episode (or another video): its own rate
    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) { measureAgain = true; known = false }

    // ---- asking for it (main thread) ----

    private fun apply(fps: Float, tries: Int) {
        when (mode) {
            "tv" -> if (Build.VERSION.SDK_INT >= 31) {
                val h = surfaceView()?.holder
                if (h != null && holder == null) { holder = h; h.addCallback(surfaceAgain) }
                val s = h?.surface
                if (s == null || !s.isValid) {
                    if (tries > 0) main.postDelayed({ if (!stopped) apply(fps, tries - 1) }, 300)
                    return
                }
                if (askedRate == fps) return
                runCatching { s.setFrameRate(fps, Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE, Surface.CHANGE_FRAME_RATE_ALWAYS) }
                askedRate = fps
            }
            "always" -> {
                val m = bestMode(fps)
                // nothing fits this video: back to the TV's own mode if an earlier one was switched
                if (m == null) { if (modeSet) screenMode(0); return }
                screenMode(m.modeId)
            }
        }
    }

    private fun display(): Display? =
        if (Build.VERSION.SDK_INT >= 30) activity?.display
        else @Suppress("DEPRECATION") activity?.windowManager?.defaultDisplay

    /**
     * The screen mode for [fps]: the same resolution as now, at a refresh rate that is the video's rate (or 2, 3 or
     * 4 times it): every frame then shows the same number of times. The closest first; then the mode the screen is
     * in now, when it already fits (30 frames a second on a 60 Hz screen: no switch, no black moment); then the
     * lowest such rate (24 Hz rather than 48 for a film: the mode TVs know best). Null: none fits.
     */
    private fun bestMode(fps: Float): Display.Mode? {
        val d = display() ?: return null
        val now = d.mode
        return d.supportedModes
            .filter { it.physicalWidth == now.physicalWidth && it.physicalHeight == now.physicalHeight }
            .mapNotNull { m ->
                val r = m.refreshRate / fps
                val n = r.roundToInt()
                val off = abs(r - n) / n
                if (n in 1..4 && off < 0.002f) Triple(m, off, n) else null
            }
            .minWithOrNull(
                compareBy<Triple<Display.Mode, Float, Int>> { (it.second * 10_000).roundToInt() }
                    .thenBy { if (it.first.modeId == now.modeId) 0 else 1 }
                    .thenBy { it.third }
            )
            ?.first
    }

    private fun screenMode(id: Int) {
        val w = activity?.window ?: return
        val a = w.attributes
        if (a.preferredDisplayModeId != id) {
            a.preferredDisplayModeId = id
            runCatching { w.attributes = a }
        }
        modeSet = id != 0
    }
}

/** 23.976, 24, 25, 29.97, 30, 47.952, 48, 50, 59.94, 60: [raw] snapped to the nearest one within 1 %. */
internal fun usualRate(raw: Float): Float {
    val usual = floatArrayOf(23.976f, 24f, 25f, 29.97f, 30f, 47.952f, 48f, 50f, 59.94f, 60f)
    val best = usual.minBy { abs(it - raw) / it }
    return if (abs(best - raw) / best < 0.01f) best else raw
}

/** Matches the TV's refresh rate to what [player] plays, as Settings → Playback says ([mode]), while composed. */
@Composable
internal fun MatchFrameRate(player: ExoPlayer, mode: String, surfaceView: () -> SurfaceView?) {
    val context = LocalContext.current
    DisposableEffect(player, mode) {
        val match = FrameRateMatch(context.findActivity(), player, surfaceView, mode).also { it.start() }
        onDispose { match.stop() }
    }
}

private fun Context.findActivity(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper && c !is Activity) c = c.baseContext
    return c as? Activity
}

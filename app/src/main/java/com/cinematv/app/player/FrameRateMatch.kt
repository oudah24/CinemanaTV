@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.cinematv.app.player

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.media.MediaFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Display
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.video.VideoFrameMetadataListener
import com.cinematv.app.ui.t
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The TV's refresh rate matched to the video's frame rate while the player is open (#257): films (24 frames a
 * second) and series made at 25 play without the judder a 60 Hz screen gives them (3:2 pulldown), which shows most
 * in slow camera pans. Settings → Playback → "Match the video's frame rate":
 *
 * - "tv" (the default): on Android 12+ the video's surface asks for the video's exact rate with
 *   CHANGE_FRAME_RATE_ALWAYS, as Android recommends for films; whether the screen switches is then the TV's own
 *   "Match content frame rate" setting (Display & Sound). A Fire TV before that (Fire OS 5 to 8): through the window,
 *   as for "always"; its own "Match Original Frame Rate" setting (off as it comes) decides whether the screen
 *   switches. (Until 1.66 nothing was asked there: 24 and 25 frames a second stayed at 59.94 Hz, the owner's TV, 26
 *   Dec.) Other TVs before Android 12: Media3's own request, which switches only when that is seamless (Android 11),
 *   or nothing: they have no such setting, so the app doesn't switch their screen unasked.
 * - "always": the app picks the TV's screen mode itself through the window (preferredDisplayModeId): the same
 *   resolution, at a refresh rate showing every frame the same number of times. Back to the TV's own mode when
 *   the player closes.
 * - "off": the screen is never asked to change (Media3's own request switched off too).
 *
 * Asked for as soon as the file is open, before its first picture when the file declares its rate, so the screen's
 * moment of black falls into the start; not again for the next episode or quality at the same rate. The video's rate:
 * the one the stream declares, else measured from its first frames (the median of 48 gaps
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

    private val fireTv = Build.MANUFACTURER.equals("Amazon", ignoreCase = true)
    /** The screen is asked through the window (its mode), not through the video's surface. */
    private val throughWindow = mode == "always" || (mode == "tv" && fireTv && Build.VERSION.SDK_INT < 31)
    private val asks = throughWindow || (mode == "tv" && Build.VERSION.SDK_INT >= 31)

    private var askedRate = 0f       // "tv" on Android 12+: the rate the surface asked for
    private var modeSet = false      // through the window: a screen mode of ours is in use
    /** The video's rate, once known; and when a switch was asked for, to what (the details panel). */
    private var rate = 0f
    private var askedAt = 0L
    private var askedHz = 0f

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
        if (mode == "off") { strategy(C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF); return }
        if (!asks) return                                      // Media3's own request (seamless only), as before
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

    // the file is open: its video's own rate, before the first picture
    override fun onTracksChanged(tracks: Tracks) {
        val declared = tracks.groups.firstOrNull { it.type == C.TRACK_TYPE_VIDEO && it.isSelected }?.getTrackFormat(0)?.frameRate ?: 0f
        if (declared > 1f) found(declared)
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
        rate = fps
        when {
            !throughWindow -> if (Build.VERSION.SDK_INT >= 31) {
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
                asked(fps)
            }
            else -> {
                val now = screenNow() ?: return
                val m = bestMode(now, screenModes(), fps)
                // nothing fits this video: back to the TV's own mode if an earlier one was switched
                if (m == null) { if (modeSet) screenMode(0); return }
                if (m.id == now.id) return               // it shows this video evenly as it is: no switch, no black
                if (screenMode(m.id)) asked(m.hz)
            }
        }
    }

    private fun display(): Display? =
        if (Build.VERSION.SDK_INT >= 30) activity?.display
        else @Suppress("DEPRECATION") activity?.windowManager?.defaultDisplay

    private fun asked(hz: Float) { askedAt = SystemClock.elapsedRealtime(); askedHz = hz }

    private fun screenNow(): ScreenMode? = display()?.mode?.let(::screenModeOf)
    private fun screenModes(): List<ScreenMode> = display()?.supportedModes?.map(::screenModeOf).orEmpty()
    private fun screenModeOf(m: Display.Mode) = ScreenMode(m.modeId, m.physicalWidth, m.physicalHeight, m.refreshRate)

    /** Asks for the mode [id] (0: the TV's own again); false when it was asked for already. */
    private fun screenMode(id: Int): Boolean {
        val w = activity?.window ?: return false
        val a = w.attributes
        val new = a.preferredDisplayModeId != id
        if (new) {
            a.preferredDisplayModeId = id
            runCatching { w.attributes = a }
        }
        modeSet = id != 0
        return new
    }

    // ---- how it went (the details panel, asked once a second while it's on) ----

    /** The mode the screen is really in, as Android says: "3840×2160 · 23.976 Hz". */
    fun screenText(): String = screenNow()?.let { "${it.width}×${it.height} · ${fpsText(it.hz)} Hz" } ?: "—"

    /** The rates the TV offers at this resolution. */
    fun ratesText(): String {
        val now = screenNow() ?: return "—"
        return screenModes().filter { it.width == now.width && it.height == now.height }.map { it.hz }.sorted()
            .map(::fpsText).distinct().joinToString(", ").ifEmpty { "—" } + " Hz"
    }

    private fun fps() = rate.takeIf { it > 0f } ?: player.videoFormat?.frameRate?.takeIf { it > 1f }?.let(::usualRate) ?: 0f

    fun matched(): Boolean = screenNow()?.let { evenly(it.hz, fps()) } != null

    /** Whether the screen shows the video's frames evenly, and if not, why not. */
    fun matchText(): String {
        val now = screenNow() ?: return "—"
        val fps = fps()
        val since = if (askedAt == 0L) -1L else SystemClock.elapsedRealtime() - askedAt
        val asked = fpsText(askedHz) + " Hz"
        return when (matching(mode, asks, fps, now, screenModes(), since)) {
            Matching.UNKNOWN -> "—"
            Matching.MATCHED -> t("matched")
            Matching.OFF -> t("no: off in the app's Settings")
            Matching.NOT_ASKED -> t("no: choose Always in the app's Settings")
            Matching.NO_MODE -> t("no: the TV has no rate for this video")
            Matching.WAITING -> t("asked for") + " " + asked
            Matching.REFUSED -> t("no: the TV didn't switch to") + " " + asked +
                if (fireTv) " (" + t("its Match Original Frame Rate setting") + ")" else ""
        }
    }
}

/** A mode the TV's screen can be in. */
internal data class ScreenMode(val id: Int, val width: Int, val height: Int, val hz: Float)

/**
 * How many times each frame shows on a screen of [hz], when it's the same for every one (1 to 5); null: not evenly. A
 * rate a thousandth off (24 frames on 23.976 Hz) counts: one frame in 40 seconds.
 */
internal fun evenly(hz: Float, fps: Float): Int? {
    if (hz <= 0f || fps <= 0f) return null
    val times = hz / fps
    val n = times.roundToInt()
    return n.takeIf { it in 1..5 && abs(times - it) / it < 0.002f }
}

/**
 * The screen mode for a video of [fps]: the one it's in [now] when that shows every frame evenly (30 frames on 60 Hz: a
 * switch costs a moment of black); else, at the same resolution, the closest rate, and of those the lowest (24 Hz rather
 * than 48 for a film: the mode TVs know best). Null: none fits.
 */
internal fun bestMode(now: ScreenMode, modes: List<ScreenMode>, fps: Float): ScreenMode? {
    if (evenly(now.hz, fps) != null) return now
    return modes.filter { it.width == now.width && it.height == now.height }
        .mapNotNull { m -> evenly(m.hz, fps)?.let { Triple(m, abs(m.hz / fps - it) / it, it) } }
        .minWithOrNull(compareBy<Triple<ScreenMode, Float, Int>> { (it.second * 10_000).roundToInt() }.thenBy { it.third })
        ?.first
}

/** What became of matching the screen to the video. */
internal enum class Matching { UNKNOWN, MATCHED, OFF, NOT_ASKED, NO_MODE, WAITING, REFUSED }

/** ... judged by the mode the screen is in [now], whatever was asked. [askedForMs]: since the switch was asked for; -1: it wasn't. */
internal fun matching(setting: String, asks: Boolean, fps: Float, now: ScreenMode, modes: List<ScreenMode>, askedForMs: Long): Matching = when {
    fps <= 0f -> Matching.UNKNOWN
    evenly(now.hz, fps) != null -> Matching.MATCHED
    setting == "off" -> Matching.OFF
    !asks -> Matching.NOT_ASKED
    bestMode(now, modes, fps) == null -> Matching.NO_MODE
    askedForMs in 0L..SWITCH_MS -> Matching.WAITING
    askedForMs < 0 -> Matching.UNKNOWN
    else -> Matching.REFUSED
}

/** A TV may take a few seconds to switch (Amazon's guide to the same request says so). */
internal const val SWITCH_MS = 6_000L

/** 23.976, 24, 25, 29.97, 30, 47.952, 48, 50, 59.94, 60: [raw] snapped to the nearest one within 1 %. */
internal fun usualRate(raw: Float): Float {
    val usual = floatArrayOf(23.976f, 24f, 25f, 29.97f, 30f, 47.952f, 48f, 50f, 59.94f, 60f)
    val best = usual.minBy { abs(it - raw) / it }
    return if (abs(best - raw) / best < 0.01f) best else raw
}

/** Matches the TV's refresh rate to what [player] plays, as Settings → Playback says ([mode]), while composed. */
@Composable
internal fun matchFrameRate(player: ExoPlayer, mode: String, surfaceView: () -> SurfaceView?): FrameRateMatch {
    val context = LocalContext.current
    val match = remember(player, mode) { FrameRateMatch(context.findActivity(), player, surfaceView, mode) }
    DisposableEffect(match) {
        match.start()
        onDispose { match.stop() }
    }
    return match
}

private fun Context.findActivity(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper && c !is Activity) c = c.baseContext
    return c as? Activity
}

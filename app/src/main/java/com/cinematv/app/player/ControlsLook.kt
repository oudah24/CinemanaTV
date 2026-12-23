package com.cinematv.app.player

import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/** When the title ends if it plays on from now: what is left, at the speed chosen. Null while its length isn't known. */
internal fun endsAtMs(nowMs: Long, positionMs: Long, durationMs: Long, speed: Float): Long? {
    if (durationMs <= 0) return null
    val left = (durationMs - positionMs).coerceAtLeast(0)
    return nowMs + (left / speed.coerceAtLeast(0.25f)).toLong()
}

/**
 * A time of day as the TV shows it: "22:41", or "10:41 PM" ("10:41 م" in Arabic) on a TV set to the 12-hour clock.
 * The digits stay together, left to right, in an Arabic line.
 */
internal fun clockOfDay(atMs: Long, is24h: Boolean, arabic: Boolean, zone: TimeZone = TimeZone.getDefault()): String {
    val c = Calendar.getInstance(zone).apply { timeInMillis = atMs }
    val h = c.get(Calendar.HOUR_OF_DAY)
    val m = c.get(Calendar.MINUTE)
    if (is24h) return "\u2066" + String.format(Locale.US, "%02d:%02d", h, m) + "\u2069"
    val h12 = if (h % 12 == 0) 12 else h % 12
    val mark = if (arabic) (if (h < 12) "ص" else "م") else (if (h < 12) "AM" else "PM")
    return "\u2066" + String.format(Locale.US, "%d:%02d", h12, m) + "\u2069 " + mark
}

/**
 * Where the ⏪ / ⏩ ripple shows when skipping with the controls hidden: on the side of the arrow pressed, the screen's
 * left or right, never mirrored (the timeline runs left to right in Arabic too, and ◀ goes back in both).
 */
internal fun rippleSide(dir: Int): Alignment = if (dir < 0) AbsoluteAlignment.CenterLeft else AbsoluteAlignment.CenterRight

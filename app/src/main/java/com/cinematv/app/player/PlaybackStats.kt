package com.cinematv.app.player

import java.util.Locale
import kotlin.math.roundToLong

/**
 * What the player's details panel shows (Playback → Playback details): numbers the player itself measured on this
 * TV, for checking how a title really plays (its picture, dropped frames, how far ahead it's loaded, how long the
 * picture took) instead of guessing. Each line is ready to show; "—" when the player doesn't know it (yet).
 */
data class PlaybackStats(
    val video: String,
    /** The quality playing, and the one it would play (picked, or the highest the screen shows). */
    val quality: String,
    val decoder: String,
    val dropped: String,
    val loaded: String,
    val onTv: String,
    val speed: String,
    val pictureIn: String,
    val stops: String,
    /** The last change of quality made by itself, and why; "" when there was none. */
    val changed: String,
)

/** A bitrate in bits a second, as "4.8 Mbps" / "850 kbps"; "—" when not known. */
internal fun bitrateText(bps: Long): String = when {
    bps <= 0 -> "—"
    bps >= 1_000_000 -> String.format(Locale.US, "%.1f Mbps", bps / 1_000_000.0)
    else -> "${(bps / 1000.0).roundToLong()} kbps"
}

/** A frame rate as written on a box: "23.976", "25", "59.94"; "—" when not known. */
internal fun fpsText(fps: Float): String {
    if (fps <= 0f) return "—"
    return String.format(Locale.US, "%.3f", fps).trimEnd('0').trimEnd('.')
}

/** Frames dropped of those shown: "0", "12 / 35210 (0.03 %)". */
internal fun droppedText(dropped: Int, rendered: Int): String {
    if (dropped <= 0) return "0"
    val total = dropped + rendered
    val pct = if (total > 0) dropped * 100.0 / total else 0.0
    return "$dropped / $total (" + String.format(Locale.US, if (pct < 0.1) "%.2f" else "%.1f", pct) + " %)"
}

/** A time as "1.8 s" under 10 seconds, "42 s" under a minute, "31 min" from a minute on; "—" when not known. */
internal fun durationText(ms: Long): String = when {
    ms < 0 -> "—"
    ms < 10_000 -> String.format(Locale.US, "%.1f s", ms / 1000.0)
    ms < 60_000 -> "${ms / 1000} s"
    else -> "${ms / 60_000} min"
}

/** The video's codec by its common name: H.264, HEVC, AV1, VP9…; else what the file says. */
internal fun codecName(codecs: String?, mimeType: String?): String {
    val c = codecs?.substringBefore('.')?.lowercase(Locale.ROOT).orEmpty()
    return when {
        c == "avc1" || c == "avc3" || mimeType == "video/avc" -> "H.264"
        c == "hvc1" || c == "hev1" || mimeType == "video/hevc" -> "HEVC"
        c == "av01" || mimeType == "video/av01" -> "AV1"
        c == "vp09" || mimeType == "video/x-vnd.on2.vp9" -> "VP9"
        c.isNotEmpty() -> c
        else -> mimeType?.substringAfter('/').orEmpty().ifEmpty { "—" }
    }
}

/** "1920×1080 · 23.976 fps · H.264 · 4.8 Mbps"; parts not known are left out. */
internal fun videoText(width: Int, height: Int, fps: Float, codec: String, bps: Long): String =
    listOfNotNull(
        if (width > 0 && height > 0) "$width×$height" else null,
        fpsText(fps).takeIf { it != "—" }?.let { "$it fps" },
        codec.takeIf { it != "—" },
        bitrateText(bps).takeIf { it != "—" },
    ).joinToString(" · ").ifEmpty { "—" }

/*
 * The player's own times and speeds. Written with 0–9 on every TV, as everywhere in the app: formatted in the TV's
 * own language, a TV set to Arabic wrote the timeline as "١:٠٥:٠٩" and the speed as "٢٫٠٠×", and a German or
 * French one "1,5×" (and "2,×").
 */

/** A time on the timeline: "4:05", "1:04:05". */
internal fun clockText(ms: Long): String {
    val t = (ms / 1000).coerceAtLeast(0)
    val h = t / 3600; val m = (t % 3600) / 60; val s = t % 60
    return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s) else String.format(Locale.US, "%d:%02d", m, s)
}

/** A playback speed: "1.25×", "0.75×", "2×"; kept left to right in Arabic text too. */
internal fun speedText(speed: Float): String =
    "\u2066" + String.format(Locale.US, "%.2f", speed).trimEnd('0').trimEnd('.') + "×\u2069"

/**
 * The download speed from what the videos' downloads have brought in so far ([bytes], read about once a second at
 * [nowMs]): over about the last [windowMs]. -1 until there are two readings; 0 when nothing came in meanwhile.
 */
internal class SpeedMeter(private val windowMs: Long = 3_000) {
    private val readings = ArrayDeque<LongArray>()

    fun read(nowMs: Long, bytes: Long): Long {
        readings.addLast(longArrayOf(nowMs, bytes))
        // the oldest reading kept is the latest one at least [windowMs] old
        while (readings.size > 2 && nowMs - readings[1][0] >= windowMs) readings.removeFirst()
        val first = readings.first()
        val ms = nowMs - first[0]
        return if (ms <= 0) -1 else (bytes - first[1]).coerceAtLeast(0) * 8_000 / ms
    }
}

/** "Picture in" on the details panel: all of it, what opening the file (its index) took of it, and the time since Play was pressed. */
internal fun pictureInText(pictureMs: Long, openedMs: Long, sincePlayMs: Long, opening: String, sincePlay: String): String {
    val parts = listOfNotNull(
        if (pictureMs >= 0 && openedMs in 0..pictureMs) opening + " " + durationText(openedMs) else null,
        if (pictureMs in 0..sincePlayMs) sincePlay + " " + durationText(sincePlayMs) else null,
    )
    return durationText(pictureMs) + if (parts.isEmpty()) "" else parts.joinToString(" · ", " (", ")")
}

/** The download speed, and how much of it is the background's (what's coming, to the TV) when that's downloading. */
internal fun loadSpeedText(allBps: Long, backgroundBps: Long, background: String): String =
    downloadText(allBps) + if (allBps > 0 && backgroundBps > 0) " (" + background + " " + bitrateText(backgroundBps) + ")" else ""

/**
 * A details line's value, in reading order: numbers and units alone left to right, in Arabic too ("12 / 35212 (0.03 %)"
 * came out backwards); with Arabic words in it, right to left, each run of numbers and Latin words kept whole.
 */
internal fun inOrder(value: String): String =
    if (value.none { it in '\u0600'..'\u06FF' }) "\u2066$value\u2069"
    else "\u2067" + LATIN_RUN.replace(value) { "\u2066" + it.value + "\u2069" } + "\u2069"

private val LATIN_RUN = Regex("[0-9A-Za-z][0-9A-Za-z.,/×%]*(?: (?:· )?[0-9A-Za-z][0-9A-Za-z.,/×%]*)*")

/** Stops to load: "0", "2 (14 s)". */
internal fun stopsText(stops: Int, waitedMs: Long): String = if (stops <= 0) "0" else "$stops (${durationText(waitedMs)})"

/** The download speed as Playback details says it: "—" not known yet, "nothing downloading", "1.6 Mbps". */
internal fun downloadText(bps: Long): String = when {
    bps < 0 -> "—"
    bps == 0L -> com.cinematv.app.ui.t("nothing downloading")
    else -> bitrateText(bps)
}

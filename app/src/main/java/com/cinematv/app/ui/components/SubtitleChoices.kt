package com.cinematv.app.ui.components

import com.cinematv.app.ui.t

/**
 * The subtitle style's values, written one way in Settings and in the player, with every value each
 * line can show (so the ‹ value › arrows of the lines sit one under the other: see [OptionRow]).
 * Numbers are kept left-to-right in Arabic text.
 */
object SubtitleChoices {
    private fun n(s: String) = "\u2066$s\u2069"

    fun size(scale: Float) = n("${Math.round(scale * 100)}%")
    fun sizes() = (50..140 step 5).map { n("$it%") }

    fun background(opacity: Float) = if (opacity <= 0f) t("Off") else n("${Math.round(opacity * 100)}%")
    fun backgrounds() = listOf(t("Off")) + (10..100 step 10).map { n("$it%") }

    fun spacing(v: Float) = n("×%.2f".format(java.util.Locale.US, v))
    fun spacings() = (90..200 step 5).map { spacing(it / 100f) }

    fun position(lift: Float): String {
        val pct = Math.round(lift * 100)
        return when { pct == 0 -> t("Default"); pct > 0 -> n("↑ $pct%"); else -> n("↓ ${-pct}%") }
    }
    fun positions() = listOf(t("Default"), n("↑ 50%"), n("↓ 6%"))

    /** The subtitles' typeface: the app's (Plex, "default") or the TV's own, as before 1.54 ("tv"). */
    val fontKeys = listOf("default", "tv")
    fun font(key: String) = if (key == "tv") t("Classic") else t("New")
    fun fonts() = fontKeys.map { font(it) }
    fun fontFamily(key: String): androidx.compose.ui.text.font.FontFamily =
        if (key == "tv") androidx.compose.ui.text.font.FontFamily.Default else com.cinematv.app.ui.theme.Plex
    fun nextFont(key: String, d: Int): String = fontKeys[(fontKeys.indexOf(key).coerceAtLeast(0) + d + fontKeys.size) % fontKeys.size]

    val colourKeys = listOf("white", "yellow", "cyan")
    fun colour(key: String) = when (key) { "yellow" -> t("Yellow"); "cyan" -> t("Cyan"); else -> t("White") }
    fun colours() = colourKeys.map { colour(it) }

    /** The subtitles moved for one title (the player's "Timing"), half a second at a time. */
    fun timing(delayMs: Long) = when {
        delayMs == 0L -> t("As in the file")
        delayMs > 0 -> n("%.1f".format(java.util.Locale.US, delayMs / 1000f)) + " " + t("s later")
        else -> n("%.1f".format(java.util.Locale.US, -delayMs / 1000f)) + " " + t("s earlier")
    }
    fun timings() = listOf(timing(0), timing(9_500), timing(-9_500))
}

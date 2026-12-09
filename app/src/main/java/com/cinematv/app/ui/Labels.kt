package com.cinematv.app.ui

import com.cinematv.app.data.repo.ProgressEntry

/**
 * Text that appears in many places (cards, buttons, the show page, the player), written one way
 * everywhere. Numbers stay left-to-right inside Arabic text.
 */
object Labels {
    /** Between the facts on one line ("2024  ·  Movie  ·  1h 52m", "S1 · E3  ·  18m left"). */
    const val SEP = "  ·  "

    /** "S2 · E5" (specials: "SP · E5"); "E5" alone where the season is already clear. */
    fun episode(season: Int, episode: Int, withSeason: Boolean = true): String =
        "\u2066" + (if (withSeason) (if (season == 0) "SP" else "S$season") + " · " else "") + "E$episode\u2069"

    /** "Season 2" ("Specials" for season 0). */
    fun season(n: Int): String = if (n == 0) t("Specials") else t("Season") + " \u2066$n\u2069"

    /** "18m left" of a started title. */
    fun minutesLeft(p: ProgressEntry): String =
        "${((p.durationMs - p.positionMs).coerceAtLeast(0) / 60_000).coerceAtLeast(1)}" + t("m left")

    /** A title's length, the same way everywhere: "52m", "1h 52m", "2h" (Arabic "52 د", "1 س 52 د"). */
    fun length(seconds: Long): String {
        val minutes = (seconds / 60).coerceAtLeast(1)
        val h = minutes / 60
        val m = minutes % 60
        return when {
            h == 0L -> "$m" + t("m")
            m == 0L -> "$h" + t("h")
            else -> "$h" + t("h") + " $m" + t("m")
        }
    }

    /** "★ 8.6" */
    fun stars(value: Double): String = "\u2066★ ${"%.1f".format(java.util.Locale.US, value)}\u2069"
}

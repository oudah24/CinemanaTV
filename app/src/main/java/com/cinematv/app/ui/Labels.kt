package com.cinematv.app.ui

import com.cinematv.app.data.repo.ProgressEntry

/**
 * Text that appears in many places (cards, buttons, the show page, the player), written one way
 * everywhere. Numbers stay left-to-right inside Arabic text.
 */
object Labels {
    /** "S2 · E5" (specials: "SP · E5"); "E5" alone where the season is already clear. */
    fun episode(season: Int, episode: Int, withSeason: Boolean = true): String =
        "\u2066" + (if (withSeason) (if (season == 0) "SP" else "S$season") + " · " else "") + "E$episode\u2069"

    /** "Season 2" ("Specials" for season 0). */
    fun season(n: Int): String = if (n == 0) t("Specials") else t("Season") + " \u2066$n\u2069"

    /** "18m left" of a started title. */
    fun minutesLeft(p: ProgressEntry): String =
        "${((p.durationMs - p.positionMs).coerceAtLeast(0) / 60_000).coerceAtLeast(1)}" + t("m left")

    /** "52 min": a title's length. */
    fun length(seconds: Long): String = "${(seconds / 60).coerceAtLeast(1)} " + t("min")

    /** "★ 8.6" */
    fun stars(value: Double): String = "\u2066★ ${"%.1f".format(java.util.Locale.US, value)}\u2069"
}

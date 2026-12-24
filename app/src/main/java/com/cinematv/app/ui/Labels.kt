package com.cinematv.app.ui

import com.cinematv.app.data.repo.ProgressEntry

/**
 * Text that appears in many places (cards, buttons, the show page, the player), written one way
 * everywhere. Numbers stay left-to-right inside Arabic text.
 */
object Labels {
    /**
     * A title's own words (a story, a name) in their own direction, taken from their first letter, inside a page of
     * either direction: an Arabic story's full stop stays at its end in an English page, an English title's "?" in
     * an Arabic one (with the page's direction they came out at the start). The page keeps its own alignment.
     */
    fun own(s: String): String = if (s.isBlank()) s else "\u2068$s\u2069"

    /**
     * Words the person typed, quoted the way the page's language quotes: “horizon” in English, «الأفق» in Arabic
     * (its own quotation marks, which turn with the reading direction; English ones stood back to front there).
     * Inside, the words keep their own direction ([own]).
     */
    fun quoted(s: String): String = if (Strings.arabic) "«${own(s)}»" else "“${own(s)}”"

    /** Between the facts on one line ("2024  ·  Movie  ·  1h 52m", "S1 · E3  ·  18m left"). */
    const val SEP = "  ·  "

    /** "S2 · E5" (specials: "SP · E5"); "E5" alone where the season is already clear. */
    fun episode(season: Int, episode: Int, withSeason: Boolean = true): String =
        "\u2066" + (if (withSeason) (if (season == 0) "SP" else "S$season") + " · " else "") + "E$episode\u2069"

    /** A few seconds: "14s" (Arabic "14 ث", the number kept left to right). */
    fun seconds(n: Long): String = if (Strings.arabic) "\u2066$n\u2069 ث" else "${n}s"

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

    /**
     * When an episode airs on TV, the way people say it: "today", "tomorrow", "yesterday", a weekday
     * within the coming week ("Thursday"), else the date ("Thu 12 Dec"; in Arabic with Iraq's month
     * names). Always the TV's own time zone.
     */
    fun airDate(at: Long): String {
        val zone = java.util.TimeZone.getDefault()
        val day = 86_400_000L
        fun dayOf(ms: Long) = (ms + zone.getOffset(ms)) / day
        val diff = dayOf(at) - dayOf(System.currentTimeMillis())
        val locale = if (Strings.arabic) java.util.Locale.forLanguageTag("ar-IQ-u-nu-latn") else java.util.Locale.UK
        val text = when (diff) {
            0L -> return t("today")
            1L -> return t("tomorrow")
            -1L -> return t("yesterday")
            in 2L..6L -> java.text.SimpleDateFormat("EEEE", locale).format(java.util.Date(at))
            else -> java.text.SimpleDateFormat(if (Strings.arabic) "EEEE d MMMM" else "EEE d MMM", locale).format(java.util.Date(at))
        }
        // (some TVs write Arabic dates with Arabic-Indic digits; the app's numbers are 0–9 everywhere)
        return text.map { c -> if (c in '\u0660'..'\u0669') '0' + (c - '\u0660') else c }.joinToString("")
    }

    /** "★ 8.6" */
    fun stars(value: Double): String = "\u2066★ ${"%.1f".format(java.util.Locale.US, value)}\u2069"
}

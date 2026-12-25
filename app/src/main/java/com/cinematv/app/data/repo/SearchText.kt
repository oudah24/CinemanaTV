package com.cinematv.app.data.repo

// How typed words and titles are evened out before they're compared: the search's own rules, used by the search
// (TitleSearch, People, TitleMatch) and by the search page. Here, under the search, since 1.65: they were in the
// keyboard's file, so the data layer reached up into the screens' parts for them.

/** Arabic-aware matching: أ/إ/آ = ا, ة = ه, ى = ي, ؤ = و, ئ = ي, no diacritics, ٠–٩ = 0–9. */
fun normalizeForSearch(s: String): String {
    val sb = StringBuilder(s.length)
    for (ch in s.lowercase()) {
        when (ch) {
            'أ', 'إ', 'آ', 'ٱ' -> sb.append('ا')
            'ة' -> sb.append('ه')
            'ى', 'ئ' -> sb.append('ي')
            'ؤ' -> sb.append('و')
            // as typed on a Kurdish or Persian keyboard (common in Iraq): the Arabic letters titles are written with
            'ی', 'ێ' -> sb.append('ي')
            'ک' -> sb.append('ك')
            'ە', 'ھ' -> sb.append('ه')
            in '۰'..'۹' -> sb.append('0' + (ch - '۰'))
            'ـ' -> Unit
            in 'ً'..'ْ' -> Unit
            in '٠'..'٩' -> sb.append('0' + (ch - '٠'))
            else -> sb.append(ch)
        }
    }
    return sb.toString().replace(SPACES, " ").trim()
}

private val APOSTROPHES = Regex("['’`]")
private val PUNCTUATION = Regex("[\\p{P}\\p{S}]+")
private val SPACES = Regex("\\s+")

/**
 * [normalizeForSearch] without punctuation, for matching what was typed on the keyboard (which has
 * no symbols) against titles: "Spider-Man: Homecoming" → "spider man homecoming", "Grey's" → "greys".
 */
fun plainForSearch(s: String): String =
    normalizeForSearch(s).replace(APOSTROPHES, "").replace(PUNCTUATION, " ").replace(SPACES, " ").trim()

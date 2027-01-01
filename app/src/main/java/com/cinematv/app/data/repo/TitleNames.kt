package com.cinematv.app.data.repo

import com.cinematv.app.data.model.Video
import org.json.JSONObject

// Titles' and people's names as TMDB matching compares them: evened out, by alphabet, by year. Plain functions of their
// text (tested on their own: TitleNamesTest); until 1.65 private parts of Backdrops.

// (compiled once: titles' names are compared for every card and every lookup)
private val IMDB_ID = Regex("""tt\d{5,10}""")
private val NAME_PARTS = Regex("""[\s()\[\]]+""")
private val SPACES = Regex("""\s+""")
private val MARKS = Regex("""\p{Mn}+""")
private val NON_WORD = Regex("""[^\p{L}\p{N}]+""")
private val APOSTROPHES = Regex("""['’`]""")
private val COLLECTION_AT_END = Regex("""(?i)\s*[-–:]?\s*collection$""")
private val INVISIBLE_MARKS = Regex("[\\p{Cf}\u0640]")
private val ANY_SPACES = Regex("[\\s\\p{Z}]+")

/** A name written in Latin letters (accents allowed), not in another alphabet. */
internal fun latinName(s: String) = s.any { it.isLetter() } && s.all { !it.isLetter() || it.code < 0x0250 }

/** A name written in Arabic letters. */
internal fun arabicName(s: String) = s.any { it in '\u0600'..'\u06FF' }

internal fun imdbOf(video: Video) = IMDB_ID.find(video.imdbUrlRef.orEmpty())?.value

/** The show an episode's or season's IMDb id belongs to (TMDB id), from a /find answer. */
internal fun showOf(j: JSONObject): Int? =
    (j.optJSONArray("tv_episode_results")?.optJSONObject(0) ?: j.optJSONArray("tv_season_results")?.optJSONObject(0))
        ?.optInt("show_id")?.takeIf { it > 0 }

/** Cinemana's Arabic name, without words like "dubbed" (null when it has no Arabic letters). */
internal fun arabicTitle(video: Video): String? =
    video.arTitle?.let(::tidyName)?.split(NAME_PARTS)?.filter { it.isNotBlank() && it !in NOT_NAME }?.joinToString(" ")
        ?.takeIf { arabicName(it) }

private val NOT_NAME = setOf("مدبلج", "مدبلجة", "مترجم", "مترجمة", "دبلجة")

/** The fields a TMDB result names a title in. */
internal val NAME_KEYS = listOf("name", "original_name", "title", "original_title")

internal fun yearOf(o: JSONObject, isShow: Boolean) = o.optString(if (isShow) "first_air_date" else "release_date").take(4).toIntOrNull()

internal fun yearFits(o: JSONObject, year: Int, isShow: Boolean) =
    yearOf(o, isShow)?.let { y -> if (isShow) y in (year - 15)..(year + 1) else kotlin.math.abs(y - year) <= 1 } == true

/**
 * An Arabic name evened out for comparing: no short vowels or stretching, the different alifs as one
 * (أ إ آ ٱ → ا), ة → ه, ى → ي, ؤ → و, ئ → ي, Arabic digits as 0–9, and plain words ("أسمك" = "اسمك").
 */
internal fun arabicPlain(t: String): String {
    val b = StringBuilder(t.length)
    for (c in t.lowercase()) {
        when (c) {
            in '\u064B'..'\u065F', '\u0670', '\u0640' -> {}
            'أ', 'إ', 'آ', 'ٱ' -> b.append('ا')
            'ة' -> b.append('ه')
            'ى', 'ئ' -> b.append('ي')
            'ؤ' -> b.append('و')
            in '٠'..'٩' -> b.append('0' + (c - '٠'))
            else -> b.append(if (c.isLetterOrDigit()) c else ' ')
        }
    }
    return b.toString().replace(SPACES, " ").trim()
}

/** Letters and digits only, without accents ("Mugen Ressha-hen" → "mugenresshahen"). */
internal fun squeezed(t: String) =
    java.text.Normalizer.normalize(t, java.text.Normalizer.Form.NFD).replace(MARKS, "")
        .lowercase().replace(NON_WORD, "")

/** A name reduced to plain words for comparing ("Frieren: Beyond Journey's End" → "frieren beyond journeys end"). */
internal fun plainName(t: String) = t.lowercase().replace(APOSTROPHES, "").replace(NON_WORD, " ").trim()

/**
 * A name for comparing Japanese written in Latin letters, which sites spell their own way: [plainName] without accents,
 * long vowels written once, "wo" as "o" ("Jûkishi" = "Juukishi", "Majutsu wo" = "Majutsu o").
 */
private fun romajiPlain(t: String): String =
    java.text.Normalizer.normalize(plainName(t), java.text.Normalizer.Form.NFD).replace(MARKS, "").split(' ')
        .joinToString(" ") { w -> if (w == "wo") "o" else w.replace("ou", "o").replace("oo", "o").replace("uu", "u") }

/**
 * Whether [theirs] (one of a title's names on TMDB or TVmaze) is the title Cinemana calls [ours]: the same name, or the
 * long name Cinemana's is the beginning of. Cinemana often shortens an anime's Japanese name ("Tensei Shita Daiseijo"
 * is "Tensei Shita Daiseijo wa, Seijo de Aru Koto wo Hitakakusu"). Only a beginning that says enough: four words, or
 * two of a [japanese] title, and 12 letters.
 */
internal fun namesSame(ours: String, theirs: String, japanese: Boolean): Boolean {
    val a = romajiPlain(ours)
    val b = romajiPlain(theirs)
    if (a.isEmpty() || b.isEmpty()) return false
    if (a == b) return true
    return a.length >= 12 && a.count { it == ' ' } + 1 >= (if (japanese) 2 else 4) && b.startsWith("$a ")
}

/** A collection's own name, without the word "Collection" ("Mobile Suit Gundam: The Origin"). */
internal fun collectionName(j: JSONObject): String =
    j.optString("name").trim().takeIf { it != "null" }.orEmpty().replace(COLLECTION_AT_END, "").trim()

/**
 * A film's name as an episode of its collection: what comes after the collection's name and the
 * film's number ("Mobile Suit Gundam: The Origin II - Artesia's Sorrow" → "Artesia's Sorrow").
 */
internal fun partName(title: String, collection: String): String {
    if (collection.isBlank() || !title.startsWith(collection, ignoreCase = true)) return title
    val rest = title.substring(collection.length).replace(Regex("""^\s*(?:(?:[IVXLC]+|\d+)\b)?\s*[-–—:]?\s*"""), "").trim()
    return rest.ifBlank { title }
}

/**
 * A name as TMDB's search should get it: without invisible marks (direction marks, joiners: Cinemana's names
 * carry some at times) or stretching (ـ), its spaces single.
 */
internal fun tidyName(t: String): String = t.replace(INVISIBLE_MARKS, "").replace(ANY_SPACES, " ").trim()

/** The years a film is searched in when its name is common: Cinemana's, then the one before, then the one after. */
internal fun yearsAround(year: Int): List<Int> = listOf(year, year - 1, year + 1)

/**
 * A person's name for matching across sites: without accents, in any order, a long vowel written once
 * ("Ryûnosuke Kamiki" = "Kamiki Ryuunosuke").
 */
fun personKey(name: String): String =
    java.text.Normalizer.normalize(name, java.text.Normalizer.Form.NFD).replace(MARKS, "").lowercase()
        .split(NON_WORD).filter { it.isNotEmpty() }
        .map { it.replace("uu", "u").replace("ou", "o").replace("oo", "o") }
        .sorted().joinToString(" ")

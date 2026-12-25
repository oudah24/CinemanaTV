package com.cinematv.app.data.repo

import com.cinematv.app.data.model.Video
import com.cinematv.app.ui.components.plainForSearch

/*
 * How titles are matched to one another by their names: rules with no network, kept apart to be tested.
 */

/**
 * Where else the same title is ([CinemanaRepository.standIn]): among what a search found, the other entries with the
 * card's name (English or Arabic, matched as search matches them), its kind (a show is never stood in for by a film),
 * its year when both say one (a show's within 3 years: it may be its first season's or its last; a film's within 1),
 * and its audio when the card says it (a dubbed copy for a dubbed one). Where the card doesn't say its kind (a
 * person's list may not: The Last Man on Earth's stand-in wasn't found as a film, 25 Dec), the year has to be there,
 * within 1 (the show of 2015, not the film of 1964). Those with the card's audio first (an unknown one counts as the
 * original's), then the nearest year, then the most watched.
 */
internal fun sameTitleElsewhere(card: Video, found: List<Video>): List<Video> {
    val names = listOf(card.enTitle, card.arTitle).map { plainForSearch(it.orEmpty()) }.filter { it.isNotEmpty() }.toSet()
    if (names.isEmpty()) return emptyList()
    val year = yearOf(card)?.toIntOrNull()
    val kindKnown = card.kind?.trim() == "1" || card.kind?.trim() == "2"
    val within = if (kindKnown && card.isSeries) 3 else 1
    fun apart(v: Video): Int? = year?.let { c -> yearOf(v)?.toIntOrNull()?.let { kotlin.math.abs(it - c) } }
    val audioKnown = card.languageNb != null || card.saysDubbed
    return found.asSequence()
        .filter { !it.nb.isNullOrBlank() && it.id != card.id && (!kindKnown || it.isSeries == card.isSeries) }
        .filter { v -> plainForSearch(v.enTitle.orEmpty()) in names || plainForSearch(v.arTitle.orEmpty()) in names }
        .filter { v -> val d = apart(v); if (kindKnown) d == null || d <= within else d != null && d <= within }
        .filter { v -> !audioKnown || v.isArabicAudio == card.isArabicAudio }
        .distinctBy { it.id }
        .sortedWith(
            compareBy<Video> { if (it.isArabicAudio == card.isArabicAudio) 0 else 1 }
                .thenBy { apart(it) ?: 0 }
                .thenByDescending { it.views?.toLongOrNull() ?: 0L }
        )
        .toList()
}

/**
 * What to open for an entry Cinemana answers with nothing ([CinemanaRepository.standIn]), in turn: an episode's own
 * show (a person's page can list an episode: The Last Man on Earth's on Kristen Schaal's page was one, 25 Dec), then
 * each copy found, as search opens it (its own entry: the copy search found was marked an episode too, and it opens),
 * then that copy's show. Never the dead entry itself.
 */
internal fun standInTargets(card: Video, candidates: List<Video>): List<String> =
    (listOfNotNull(card.showId.takeIf { card.isEpisode }) + candidates.flatMap { listOf(it.id, it.showId) })
        .filter { it != card.id }.distinct()

/**
 * What's typed with its last word finished as [titles] finish it ("the last ma" → "the last man", from "The Last Man
 * on Earth"): the words before it matched whole and in order, the last only by its start, and only where it isn't a
 * whole word already. [typed]: plain words (see plainForSearch). The most common first.
 */
internal fun finishedPhrases(typed: List<String>, titles: List<String>): List<String> {
    if (typed.size < 2) return emptyList()
    val last = typed.last()
    val counts = LinkedHashMap<String, Int>()
    for (t in titles) {
        val w = plainForSearch(t).split(' ').filter { it.isNotEmpty() }
        for (s in 0..w.size - typed.size) {
            val word = w[s + typed.lastIndex]
            if (word == last || !word.startsWith(last)) continue
            if ((0 until typed.lastIndex).all { k -> w[s + k] == typed[k] }) {
                val phrase = (typed.dropLast(1) + word).joinToString(" ")
                counts[phrase] = (counts[phrase] ?: 0) + 1
            }
        }
    }
    return counts.entries.sortedByDescending { it.value }.map { it.key }
}

/**
 * What's typed without its short words (fewer than 3 letters) before the last: "the last man on earth" → "the last man
 * earth". Cinemana's search for shows seems not to take them (the shows were found by "the last man", not by "the last
 * ma", 25 Dec). Null when there's none to leave out or fewer than 2 words would be left; the last word is left as it
 * is (an unfinished one is [finishedPhrases]' to finish).
 */
internal fun withoutShortWords(typed: List<String>): String? {
    if (typed.size < 3) return null
    val kept = typed.dropLast(1).filter { it.length >= 3 } + typed.last()
    return if (kept.size == typed.size || kept.size < 2) null else kept.joinToString(" ")
}

private fun yearOf(v: Video): String? = v.year?.trim()?.takeIf { it.isNotEmpty() && it != "0" }

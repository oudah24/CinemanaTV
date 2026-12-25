package com.cinematv.app.data.repo

import com.cinematv.app.data.model.Video
import com.cinematv.app.ui.components.plainForSearch

/*
 * How titles are matched to one another by their names: rules with no network, kept apart to be tested.
 */

/**
 * Where else the same title is ([CinemanaRepository.standIn]): among what a search found, the other entries with the
 * card's name (English or Arabic, matched as search matches them), its kind (a show is never stood in for by a film),
 * its year when both say one, and its audio when the card says it (a dubbed copy for a dubbed one). Where the card
 * doesn't say its kind (a person's list may not: The Last Man on Earth's stand-in wasn't found as a film, 25 Dec),
 * the year has to be there and the same (the show of 2015, not the film of 1964). Those with the card's audio first
 * (an unknown one counts as the original's), then the most watched.
 */
internal fun sameTitleElsewhere(card: Video, found: List<Video>): List<Video> {
    val names = listOf(card.enTitle, card.arTitle).map { plainForSearch(it.orEmpty()) }.filter { it.isNotEmpty() }.toSet()
    if (names.isEmpty()) return emptyList()
    val year = yearOf(card)
    val kindKnown = card.kind?.trim() == "1" || card.kind?.trim() == "2"
    val audioKnown = card.languageNb != null || card.saysDubbed
    return found.asSequence()
        .filter { !it.nb.isNullOrBlank() && it.id != card.id && !it.isEpisode && (!kindKnown || it.isSeries == card.isSeries) }
        .filter { v -> plainForSearch(v.enTitle.orEmpty()) in names || plainForSearch(v.arTitle.orEmpty()) in names }
        .filter { v -> val y = yearOf(v); if (kindKnown) year == null || y == null || y == year else year != null && y == year }
        .filter { v -> !audioKnown || v.isArabicAudio == card.isArabicAudio }
        .distinctBy { it.id }
        .sortedWith(
            compareBy<Video> { if (it.isArabicAudio == card.isArabicAudio) 0 else 1 }
                .thenByDescending { it.views?.toLongOrNull() ?: 0L }
        )
        .toList()
}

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

private fun yearOf(v: Video): String? = v.year?.trim()?.takeIf { it.isNotEmpty() && it != "0" }

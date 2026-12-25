package com.cinematv.app.data.repo

import com.cinematv.app.attempt
import com.cinematv.app.data.model.*
import kotlinx.coroutines.flow.first

/**
 * A person's page (their titles as Cinemana lists them), and the same title under another entry for one Cinemana answers
 * with nothing (a person's list can name an entry it no longer has: [standIn]).
 */
class People internal constructor(
    private val net: Network,
    private val stores: Stores,
    private val catalog: Catalog,
    private val titles: TitleSearch,
) {
    private val api get() = net.cinemana
    private suspend fun level() = stores.contentLevel()

    suspend fun person(id: String): StaffPage = api.staff(id, level()).also { p ->
        if (listed.size > 2_000) listed.clear()
        p.items.orEmpty().forEach { v -> if (!v.nb.isNullOrBlank()) listed[v.id] = v }
    }

    /** The titles people's pages listed, as Cinemana's list for a person gave them: what each was called ([standIn]). */
    private val listed = java.util.concurrent.ConcurrentHashMap<String, Video>()

    /** Entries Cinemana answers with nothing → the entry of the same title that opens ([standIn]). */
    private val standIns = java.util.concurrent.ConcurrentHashMap<String, String>()

    /** Entries searched for with an answer and no other entry found: not searched again (the page retries by itself). */
    private val noStandIn: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    /** The entry found earlier for one Cinemana answers with nothing ([standIn]), if any. */
    fun standInFor(id: String): String? = standIns[id]

    /** A person's page listed this entry: there's a name to look for it by ([standIn]). */
    fun isListed(id: String): Boolean = listed.containsKey(id)

    /**
     * The same title under another entry, for one Cinemana answers with nothing: it still lists entries it no longer
     * has (Kristen Schaal's page names an entry of The Last Man on Earth that comes back empty, 24–25 Dec, while search
     * finds the show's other entry, which opens). Found as search finds it (the search page's own, shows and films:
     * a person's list may not say which a title is) by each name the person's page gave it, then picked by name, kind,
     * year and audio ([sameTitleElsewhere]). Null when there's none, or nothing to go by.
     */
    suspend fun standIn(id: String): Video? {
        standIns[id]?.let { known -> return attempt { catalog.info(known) }.getOrNull() }
        if (id in noStandIn) return null
        val card = listed[id] ?: return null
        val tried = HashSet<String>()
        suspend fun open(targets: List<String>): Video? {
            for (t in targets) {
                if (!tried.add(t)) continue
                val opened = attempt { catalog.info(t) }.getOrNull() ?: continue
                standIns[id] = opened.id
                return opened
            }
            return null
        }
        // an episode's own show first (no search needed when it's there)
        open(standInTargets(card, emptyList()))?.let { return it }
        val names = listOfNotNull(card.enTitle, card.arTitle).map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        var answered = false
        for (name in names) {
            // the whole name; without its short words; its first three (Cinemana's search for shows didn't take a
            // short word: The Last Man on Earth wasn't found by its whole name, 25 Dec). Only the whole name is taken.
            val words = com.cinematv.app.ui.components.plainForSearch(name).split(' ').filter { it.isNotEmpty() }
            val asked = listOfNotNull(name, withoutShortWords(words), words.take(3).joinToString(" ").takeIf { words.size > 3 }).distinct()
            for (q in asked) {
                val found = attempt { titles.search(q) }.onSuccess { answered = true }.getOrNull().orEmpty()
                open(standInTargets(card, sameTitleElsewhere(card, found).take(3)))?.let { return it }
            }
        }
        if (answered) noStandIn += id
        return null
    }
}

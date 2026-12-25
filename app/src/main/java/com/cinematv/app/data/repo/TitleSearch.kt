package com.cinematv.app.data.repo

import com.cinematv.app.attempt
import com.cinematv.app.data.model.*
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Search: shows and films by their words as typed so far, and the people of that name, asked of Cinemana in its several
 * ways at once; unfinished words finished from the titles found; the titles this TV already knows found at once.
 */
class TitleSearch internal constructor(
    private val net: Network,
    private val stores: Stores,
    private val catalog: Catalog,
    private val library: Library,
    private val recommendations: Recommendations,
    private val backdropsOf: () -> Backdrops,
) {
    private val api get() = net.cinemana
    private val backdrops: Backdrops get() = backdropsOf()
    private suspend fun level() = stores.contentLevel()

    /**
     * Runs the official AdvancedSearch for movies and series, the title-search endpoint and a search
     * by actor / director in parallel, plus the titles this TV already knows (instant, and they cover
     * one- and two-letter searches the server answers poorly).
     *
     * What's shown: titles whose name really contains what was typed (whole title, then the start of
     * a word, then every word in any order, then anywhere), the best known first. Results the server
     * returns loosely (nothing in the name matches) are never shown: nothing found is said as such.
     * People searches ("tom hanks") keep the actor / director results.
     * [onPartial] gets the results found so far as each request returns (results appear progressively).
     * type: "all" | "movies" | "series"
     *
     * Its matching (every title the TV knows, by each of its names) runs away from the screen's thread: on it, it held
     * the remote's keys up until it finished, so the highlight froze while results came and then jumped (1.63). One
     * lane of its own, one step at a time as on the screen's thread, so the order results arrive in is unchanged;
     * [onPartial] is called from that lane.
     */
    suspend fun search(
        query: String, type: String = "all", wordsToo: Boolean = true, onPartial: (List<Video>) -> Unit = {},
    ): List<Video> = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default.limitedParallelism(1)) {
        val lvl = level()
        val years = "1900," + (java.util.Calendar.getInstance().get(java.util.Calendar.YEAR) + 1)
        val movies = type != "series"
        val series = type != "movies"
        val q = com.cinematv.app.ui.components.normalizeForSearch(query)
        val short = q.length <= 3
        // every call failing (a bad connection) is an error, not "nothing found"
        val failed = java.util.concurrent.atomic.AtomicInteger(0)
        var firstError: Exception? = null
        suspend fun safe(block: suspend () -> List<Video>): List<Video> =
            attempt { block() }.onFailure { e -> if (failed.getAndIncrement() == 0) firstError = e as? Exception }.getOrDefault(emptyList())
        val titleCalls = buildList {
            if (movies) {
                add(async { safe { api.search(query, null, "movies", years, 0, lvl) } })
                add(async { safe { api.titleSearch("1", query) } })
                // short searches: the real matches are often further down the server's list
                if (short && q.length >= 2) for (p in 1..2) add(async { safe { api.search(query, null, "movies", years, p, lvl) } })
            }
            if (series) {
                add(async { safe { api.search(query, null, "series", years, 0, lvl) } })
                add(async { safe { api.titleSearch("2", query) } })
                if (short && q.length >= 2) for (p in 1..2) add(async { safe { api.search(query, null, "series", years, p, lvl) } })
            }
            // Arabic spelled with أ/إ/آ/ة/ى is also searched in its plain form (اسد finds أسد).
            if (q != query.trim().lowercase() && q.isNotBlank()) {
                if (movies) add(async { safe { api.titleSearch("1", q) } })
                if (series) add(async { safe { api.titleSearch("2", q) } })
            }
        }
        val personCall = if (movies && q.length >= 3) async { safe { api.search(null, query, "movies", years, 0, lvl) } } else null

        // Titles are matched without punctuation (the keyboard has none): "spider man" and "spiderman"
        // both find "Spider-Man", "greys" finds "Grey's Anatomy".
        val plain = com.cinematv.app.ui.components.plainForSearch(query)
        val joined = plain.replace(" ", "")
        val typedWords = plain.split(' ').filter { it.isNotEmpty() }
        fun matchScore(v: Video): Int {
            val titles = listOf(v.title(false), v.title(true), v.enTitle.orEmpty(), v.arTitle.orEmpty())
                .filter { it.isNotBlank() }.map { com.cinematv.app.ui.components.plainForSearch(it) }.distinct()
            if (plain.isEmpty()) return 9
            return when {
                titles.any { it == plain } -> 0
                titles.any { it.startsWith(plain) } -> 1
                // from the start of any word of the title, or the title written without spaces
                titles.any { t -> " $t".contains(" $plain") || (joined.length >= 3 && t.replace(" ", "").startsWith(joined)) } -> 2
                // every word typed starts a word of the title, in any order and with other words between
                // ("gundam hathaway" finds "Mobile Suit Gundam: Hathaway", "spider man home" "Spider-Man: No Way Home")
                typedWords.size >= 2 && titles.any { t -> allWordsIn(typedWords, t) } -> 3
                !short && titles.any { it.contains(plain) } -> 4
                else -> 9
            }
        }
        // each title's match is worked out once in a search (the results are merged again as each request returns)
        val scores = java.util.IdentityHashMap<Video, Int>()
        fun scoreOf(v: Video): Int = scores.getOrPut(v) { matchScore(v) }
        fun popularity(v: Video): Long = v.views?.toLongOrNull() ?: 0L
        fun typeOk(v: Video) = when (type) { "movies" -> !v.isSeries && !v.isEpisode; "series" -> v.isSeries || v.isEpisode; else -> true }

        val titleFound = java.util.Collections.synchronizedList(ArrayList<Video>())
        val personFound = java.util.Collections.synchronizedList(ArrayList<Video>())
        val known = knownTitles()
        val local = known.filter { typeOk(it) && scoreOf(it) <= 3 }

        // By the names people know: TMDB's names (English and Arabic) of the titles the TV has looked up ("Demon
        // Slayer" finds Cinemana's "Kimetsu no Yaiba"); only names that start with what's typed, or have a word that
        // does, or every word typed. They come first, ranked like the rest (the whole name, then one starting with
        // what's typed, then a word starting with it, then every word), the best known first (by TMDB's votes, known
        // for every one of them; Cinemana's views, known only for the titles in memory now, only between equals):
        // the best 16.
        val knownById = known.associateBy { it.id }
        fun nameScore(n: String): Int = when {
            n == plain -> 0
            n.startsWith(plain) -> 1
            " $n".contains(" $plain") -> 2
            typedWords.size >= 2 && allWordsIn(typedWords, n) -> 3
            else -> 9
        }
        val byKnownName = if (plain.length < 3) emptyList() else attempt {
            backdrops.cards.knownNames().mapNotNull { (id, names) ->
                names.minOfOrNull { nameScore(com.cinematv.app.ui.components.plainForSearch(it)) }?.takeIf { it < 9 }?.let { id to it }
            }.sortedWith(
                compareBy<Pair<String, Int>> { it.second }
                    .thenByDescending { backdrops.languages.votesOf(it.first) ?: 0 }
                    .thenByDescending { knownById[it.first]?.let(::popularity) ?: 0L }
            ).take(16).map { it.first }
        }.getOrDefault(emptyList())
        // (in that order, whichever arrives first: the list never shuffles as they come)
        val knownRank = byKnownName.withIndex().associate { it.value to it.index }
        val knownFound = java.util.Collections.synchronizedList(ArrayList<Video>())
        val knownCalls = byKnownName.map { id ->
            async { knownById[id] ?: attempt { listOf(catalog.info(id)) }.getOrNull()?.firstOrNull() }
        }

        fun realMatches(): List<Video> {
            val titles = synchronized(titleFound) { ArrayList(titleFound) }
            val byName = synchronized(knownFound) { ArrayList(knownFound) }.filter { !it.nb.isNullOrBlank() && typeOk(it) }
                .sortedBy { knownRank[it.id] ?: Int.MAX_VALUE }
            val own = (local + titles).filter { !it.nb.isNullOrBlank() && typeOk(it) }.distinctBy { it.id }
                .map { it to scoreOf(it) }.filter { it.second < 9 }
                .sortedWith(compareBy<Pair<Video, Int>> { it.second }.thenByDescending { popularity(it.first) })
                .map { it.first }
            return (byName + own).distinctBy { it.id }
        }
        // Cinemana's search by actor / director answers loosely too ("ازمة" brought stand-up shows): a title it
        // finds is kept only when one of its people really is who was typed (their name starts with it, has a word
        // that does, or every word typed). One whose people aren't known only when nothing is found by name.
        fun peopleOf(v: Video): List<String>? = runCatching {
            (v.takeIf { it.actorsInfo != null || it.directorsInfo != null } ?: catalog.cachedInfo(v.id))?.cast?.map { it.name }
        }.getOrNull()
        fun isTyped(person: String) = plain.isNotEmpty() &&
            com.cinematv.app.ui.components.plainForSearch(person).let { n -> n.isNotEmpty() && nameScore(n) < 9 }
        fun merged(): List<Video> {
            val people = synchronized(personFound) { ArrayList(personFound) }
            val real = realMatches()
            val shown = real.map { it.id }.toHashSet()
            val byPerson = people.filter { !it.nb.isNullOrBlank() && typeOk(it) && it.id !in shown }.distinctBy { it.id }
                .filter { v -> peopleOf(v)?.any(::isTyped) ?: real.isEmpty() }
            return when {
                real.isNotEmpty() -> real + (if (q.length >= 4) byPerson else emptyList())
                byPerson.isNotEmpty() -> byPerson
                // nothing really matches: nothing (titles the server only loosely relates are never shown;
                // the search page offers shorter searches instead)
                else -> emptyList()
            }
        }
        if (local.isNotEmpty()) onPartial(merged())
        knownCalls.map { d -> launch { d.await()?.takeIf { !it.isEpisode }?.let { knownFound.add(it); onPartial(merged()) } } }.forEach { it.join() }
        val jobs = titleCalls.map { d -> launch { titleFound.addAll(d.await()); onPartial(merged()) } } +
            listOfNotNull(personCall?.let { d ->
                launch {
                    val found = d.await()
                    // a name of two words or more (an actor's): the people of a few titles found are looked up, when
                    // the search didn't give them
                    if (typedWords.size >= 2) found.filter { peopleOf(it) == null }.take(8)
                        .map { v -> async { attempt { catalog.info(v.id) } } }.forEach { it.await() }
                    personFound.addAll(found)
                    onPartial(merged())
                }
            })
        jobs.forEach { it.join() }
        if (failed.get() == jobs.size && merged().isEmpty()) throw firstError ?: java.io.IOException("No connection")
        // Films found, no show (or the other way round) while the last word is still being typed: Cinemana didn't
        // take it ("the last ma": four films, no show; "the last man" finds the shows: the owner's TV, 25 Dec). The
        // word finished as the titles found finish it ("ma" → "man", from a film) is asked for the missing kind; what
        // it brings still has to match what's typed.
        if (wordsToo && typedWords.size >= 2) {
            val real = realMatches()
            val noShows = series && real.none { it.isSeries || it.isEpisode }
            val noFilms = movies && real.none { !(it.isSeries || it.isEpisode) }
            if (real.isNotEmpty() && (noShows || noFilms)) {
                val finished = finishedPhrases(typedWords, real.flatMap { listOf(it.title(false), it.title(true)) }).take(2) +
                    listOfNotNull(withoutShortWords(typedWords))
                val more = finished.flatMap { p ->
                    buildList {
                        if (noFilms) add(async { safe { api.search(p, null, "movies", years, 0, lvl) } })
                        if (noShows) add(async { safe { api.search(p, null, "series", years, 0, lvl) } })
                    }
                }
                more.map { d -> launch { titleFound.addAll(d.await()); onPartial(merged()) } }.forEach { it.join() }
            }
        }
        // The server found nothing for the whole phrase: its words are searched on their own as well (the
        // longest ones), and what has every word typed, in any order, is kept.
        if (wordsToo && realMatches().isEmpty() && typedWords.size >= 2) {
            val words = typedWords.filter { it.length >= 3 }.sortedByDescending { it.length }.take(2)
            val more = words.flatMap { w ->
                buildList {
                    if (movies) {
                        add(async { safe { api.titleSearch("1", w) } })
                        add(async { safe { api.search(w, null, "movies", years, 0, lvl) } })
                    }
                    if (series) {
                        add(async { safe { api.titleSearch("2", w) } })
                        add(async { safe { api.search(w, null, "series", years, 0, lvl) } })
                    }
                }
            }
            more.map { d -> launch { titleFound.addAll(d.await()); if (realMatches().isNotEmpty()) onPartial(merged()) } }.forEach { it.join() }
        }
        merged()
    }

    /** Every word of [words] starts a word of [title] (both already plain: see plainForSearch). */
    private fun allWordsIn(words: List<String>, title: String): Boolean {
        val own = title.split(' ').filter { it.isNotEmpty() }
        return words.all { w -> own.any { it.startsWith(w) } }
    }

    /** Titles this TV already has details of (Home rows, lists, history, opened pages): searched instantly. */
    private fun knownTitles(): List<Video> {
        val out = LinkedHashMap<String, Video>()
        fun add(v: Video) { if (!v.nb.isNullOrBlank() && !v.isEpisode) out.putIfAbsent(v.id, v) }
        // (in this order: the first copy of a title found is the one kept)
        (catalog.knownTitles() + recommendations.knownTitles() + library.knownTitles()).forEach(::add)
        return out.values.toList()
    }
}

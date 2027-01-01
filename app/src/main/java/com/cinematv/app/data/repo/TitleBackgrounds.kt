package com.cinematv.app.data.repo

import com.cinematv.app.attempt
import com.cinematv.app.data.model.Video
import com.cinematv.app.data.repo.Facts.FIRST
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Sharp background pictures for a title, from two places:
 *  - TMDB (movies and shows, found by the IMDb id Cinemana keeps; needs the key from the GitHub
 *    secret TMDB_API_KEY, otherwise it's simply skipped);
 *  - TVmaze (shows; see [EpisodeTitles]).
 * Only real background pictures, at their original size (up to 10). They go behind the title's own
 * logo, so TMDB's pictures without writing come first; TVmaze's (some have the show's name on them)
 * only when TMDB has few; pictures with the title written on them only when there's nothing else.
 * Kept on the TV for two weeks (an old copy shows at once and is refreshed quietly); a list TMDB had
 * nothing for is checked again after two days (TMDB's search gets better, titles get pictures). An
 * empty list means "none found": the title keeps Cinemana's own picture. Which one starts a visit is chosen here too
 * ([startOrder]). Until 1.65 part of Backdrops.
 */
internal class TitleBackgrounds(
    cacheDir: File?,
    private val tmdb: Tmdb,
    private val matcher: TmdbMatcher,
    private val tvmaze: EpisodeTitles,
    private val keeper: FactKeeper,
    private val scope: CoroutineScope,
) : Kept {
    // "backdrops3": pictures without writing first (behind the title's logo); older copies are dropped
    private val dir = cacheDir?.resolve("backdrops3")?.apply { mkdirs() }

    private val memory = ConcurrentHashMap<String, List<String>>()

    private val inflight = ConcurrentHashMap<String, Deferred<List<String>?>>()

    /** Known now (no waiting); null = not known yet. */
    fun cached(id: String): List<String>? = memory[id]

    /** Saved on the TV from an earlier visit (quick disk read); null = never looked up. */
    suspend fun saved(id: String): List<String>? = memory[id] ?: withContext(Dispatchers.IO) {
        read(file(id))?.first?.also { memory[id] = it }
    }

    /** Tests only: [id]'s pictures, known as if looked up before. */
    internal fun seedForTests(id: String, list: List<String>) { memory[id] = list }

    /** Tests only (the screens'): what TMDB would answer for a title not looked up before (nothing is kept). */
    internal var answerForTests: (suspend (Video) -> List<String>)? = null

    /** Told when a page's pictures become known: its card may still lack one ([CardLooks.pageFound]; set by [Backdrops]). */
    @Volatile internal var found: (Video) -> Unit = {}

    /** The title's pictures (looked up once, then kept). */
    suspend fun forTitle(video: Video, isShow: Boolean): List<String> {
        memory[video.id]?.let { return it }
        answerForTests?.let { return it(video) }
        val job = inflight.getOrPut(video.id) { scope.async(start = CoroutineStart.LAZY) { load(video, isShow) } }
        job.start()
        val list = try { job.await().orEmpty() } finally { inflight.remove(video.id, job) }
        if (list.isNotEmpty()) found(video)
        return list
    }

    private fun file(id: String) = dir?.resolve("$id.json")

    private suspend fun load(video: Video, isShow: Boolean): List<String>? {
        val f = file(video.id)
        read(f)?.let { (list, old) ->
            memory[video.id] = list
            if (old) scope.launch { fetchAndSave(video, isShow, f) }
            return list
        }
        return fetchAndSave(video, isShow, f)
    }

    private suspend fun fetchAndSave(video: Video, isShow: Boolean, f: File?): List<String>? {
        val fromTvmaze: List<Pic>? = if (isShow) attempt { tvmaze.backdrops(video) }.getOrNull() else emptyList()
        // null: no key in this build, or TMDB not reachable
        val fromTmdb: List<Pic>? = if (tmdb.noKey) null else tmdb.gate.withPermit { attempt { tmdbPictures(video, isShow) }.getOrNull() }
        // nothing could be asked: nothing is remembered, it's asked again next time
        if (fromTmdb == null && fromTvmaze.isNullOrEmpty()) return null
        val list = backgroundsFrom(fromTmdb, fromTvmaze)
        // A check that finds nothing now (TMDB's search no longer brings the title up: The Message) keeps the
        // pictures found before: they're still the title's (looked at again in two weeks, as any).
        if (list.isEmpty()) {
            val before = attempt { read(f)?.first }.getOrNull()
            if (!before.isNullOrEmpty()) {
                memory[video.id] = before
                attempt {
                    f?.writeText(
                        JSONObject().put("at", System.currentTimeMillis()).put("urls", JSONArray(before)).put("partial", false)
                            .put("tmdb", before.size).toString()
                    )
                }
                return before
            }
        }
        memory[video.id] = list
        // one of the two couldn't be asked: kept, but asked again the next time it's shown
        val partial = fromTmdb == null || fromTvmaze == null
        attempt {
            f?.writeText(
                JSONObject().put("at", System.currentTimeMillis()).put("urls", JSONArray(list)).put("partial", partial)
                    .put("tmdb", fromTmdb?.size ?: 0).toString()
            )
        }
        return list
    }

    /** (pictures, is the copy old?) or null when there's no copy. */
    private fun read(f: File?): Pair<List<String>, Boolean>? = runCatching {
        if (f == null || !f.exists()) return null
        val j = JSONObject(f.readText())
        val a = j.optJSONArray("urls") ?: JSONArray()
        val list = (0 until a.length()).mapNotNull { a.optString(it).takeIf { u -> u.startsWith("http") }?.let { u -> sized(u) } }
        val age = System.currentTimeMillis() - j.optLong("at")
        // A list TMDB gave nothing for (or one saved before that was noted), two days on: looked up again
        // right away, as if there were none (the page shows Cinemana's picture meanwhile, and the sharp
        // ones fade in over it), so a title TMDB now finds gets its pictures on this visit.
        val fromTmdb = j.optInt("tmdb", 0) > 0
        if (!fromTmdb && (!j.has("tmdb") || age > 2 * 24 * 3600_000L)) return null
        list to (j.optBoolean("partial") || age > 14 * 24 * 3600_000L)
    }.getOrNull()


    /** Title id -> [the picture planned to start the next visit, then the latest first pictures]. */
    private val firstShown = ConcurrentHashMap<String, List<String>>()

    /** Where earlier versions kept them: moved into the database once. */
    private val firstFile = dir?.resolve("_first2.json")

    /**
     * This visit's order, and the picture planned to start the next visit (to be fetched quietly in
     * the meantime, so that it appears at once). The first picture is the one planned last time,
     * the others come shuffled; the next visit's first is picked at random among the pictures that
     * haven't started a visit lately. A planned picture that isn't on the TV yet ([onTv]: you moved on before it
     * could be fetched) waits for another visit: one that is there starts this one, at once.
     */
    fun startOrder(id: String, list: List<String>, going: String? = null, onTv: (String) -> Boolean = { true }): Pair<List<String>, String?> {
        if (list.size < 2) return list to null
        val saved = firstShown[id].orEmpty()
        // the picture already on screen goes on (Home → the title's page, and back): not a new visit
        if (going != null && going in list)
            return (listOf(going) + (list - going).shuffled()) to saved.firstOrNull()?.takeIf { it in list && it != going }
        val recent = saved.drop(1).filter { it in list }
        val planned = saved.firstOrNull()?.takeIf { it in list && it != recent.firstOrNull() }
        val first = startsWith(list, recent, planned, onTv)
        // a few latest first pictures are kept out of the next draw (about half of them, at most 4)
        val history = (listOf(first) + recent.filter { it != first }).take((list.size / 2).coerceIn(1, 4))
        val next = planned?.takeIf { it != first } ?: (list - history.toSet()).ifEmpty { list - first }.random()
        firstShown[id] = listOf(next) + history
        changed(FIRST, id)
        return (listOf(first) + (list - first).shuffled()) to next
    }

    /** The picture a visit starts with: see [startOrder]. */
    private fun startsWith(list: List<String>, recent: List<String>, planned: String?, onTv: (String) -> Boolean): String {
        if (planned != null && onTv(planned)) return planned
        val there = list.filter(onTv)
        // (the last visit's own picture only when it's the only one there)
        return (there - recent.toSet()).randomOrNull() ?: (there - setOfNotNull(recent.firstOrNull())).randomOrNull() ?: there.firstOrNull()
            ?: planned ?: (list - recent.toSet()).ifEmpty { list }.random()
    }

    private fun readFirst() {
        runCatching {
            val m = JSONObject(firstFile?.takeIf { it.exists() }?.readText() ?: return@runCatching)
            m.keys().forEach { k ->
                val a = m.optJSONArray(k) ?: return@forEach
                firstShown.putIfAbsent(k, (0 until a.length()).map { a.optString(it) }.filter { it.startsWith("http") })
            }
        }
    }

    // ------------------------------------------------------------ TMDB

    /**
     * Background pictures from TMDB at their original size, sharpest first (then best rated); only
     * ones at least 1280 pixels wide. The ones with writing on them (marked with a language) are marked
     * as such (a title written on the picture looks odd behind the title's own logo). Empty = none;
     * throws when TMDB can't be reached.
     */
    private fun tmdbPictures(video: Video, isShow: Boolean): List<Pic> {
        val kind = matcher.findOnTmdb(video, isShow) ?: return emptyList()
        val body = tmdb.get("https://api.themoviedb.org/3/${kind.first}/${kind.second}/images?include_image_language=null,xx,en,ar")
            ?: return emptyList()
        val arr = JSONObject(body).optJSONArray("backdrops") ?: return emptyList()
        val all = (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
            .filter { it.optInt("width") >= 1280 && it.optString("file_path").startsWith("/") }
        fun clean(o: JSONObject) = o.isNull("iso_639_1") || o.optString("iso_639_1").let { it.isBlank() || it == "xx" || it == "null" }
        return all
            .sortedWith(compareByDescending<JSONObject> { clean(it) }.thenByDescending { it.optInt("width") }.thenByDescending { it.optDouble("vote_average") })
            .take(12)
            .map { Pic("https://image.tmdb.org/t/p/$backgroundSize" + it.optString("file_path"), it.optInt("width"), writing = !clean(it)) }
    }

    /**
     * Background pictures at the screen's size: on a TV 1280 wide or less, TMDB's 1280-wide copy (a much smaller
     * file, the same on that screen); else the original. (No screen to ask, as in the tests the build runs on a
     * computer: the original.)
     */
    private val backgroundSize =
        if (runCatching { android.content.res.Resources.getSystem().displayMetrics.widthPixels }.getOrDefault(0) in 1..1280) "w1280" else "original"

    private fun sized(url: String) = if (backgroundSize == "original") url else url.replace("/t/p/original/", "/t/p/$backgroundSize/")

    init {
        // copies kept by earlier versions
        scope.launch {
            attempt {
                cacheDir?.resolve("backdrops")?.deleteRecursively(); cacheDir?.resolve("backdrops2")?.deleteRecursively()
                cacheDir?.resolve("posters.json")?.delete()
            }
        }
    }

    /** Notes a change to keep ([key] in [name]): saved a few seconds later ([FactKeeper]). */
    private fun changed(name: String, key: String) = keeper.changed(name, key)

    // ------------------------------------------------------------ kept in the small database

    override val stores = setOf(FIRST)

    override fun row(store: String, key: String) =
        SavedStore.Change(store, key, firstShown[key]?.let { JSONArray(it).toString() }, System.currentTimeMillis())

    override fun read(db: SavedStore) {
        db.read(FIRST, 2000).forEach { r ->
            val a = runCatching { JSONArray(r.value) }.getOrNull() ?: return@forEach
            firstShown.putIfAbsent(r.key, (0 until a.length()).map { a.optString(it) }.filter { it.startsWith("http") })
        }
    }

    override fun readOld(): Map<String, Collection<String>> {
        readFirst()
        return mapOf(FIRST to firstShown.keys)
    }

    override val oldFiles get() = listOf(firstFile)
}

/**
 * A title's background pictures, from what TMDB and TVmaze have: TMDB's without writing first (sharpest first); TVmaze's
 * when TMDB has few of those (some have the show's name on them); the ones with the title written on them only when
 * there's nothing else. However few there are, nothing else is added; ten at most (tested: TitleBackgroundsTest).
 */
internal fun backgroundsFrom(fromTmdb: List<Pic>?, fromTvmaze: List<Pic>?): List<String> {
    val clean = fromTmdb.orEmpty().filter { !it.writing }.sortedByDescending { it.width }
    val tvmaze = if (clean.size < 3) fromTvmaze.orEmpty().sortedByDescending { it.width } else emptyList()
    return (clean + tvmaze).ifEmpty { fromTmdb.orEmpty().sortedByDescending { it.width } }
        .distinctBy { it.url }
        .take(10)
        .map { it.url }
}

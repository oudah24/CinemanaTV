package com.cinematv.app.data.repo

import com.cinematv.app.data.model.*
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

private val PART_AT_END = Regex("""\b(part|chapter|season|vol\.?|volume)\s*\w+$""")
private val NUMBER_AT_END = Regex("""\s+(\d+|[ivx]+)$""")

/**
 * One Home row. [id]: the list id the official app pages the category with (the first item's list_id,
 * else groupsID). [builtin]: the title is the app's own (translated), not Cinemana's. [collections]: a
 * row of collections (franchises) instead of titles.
 */
data class Row(
    val id: String, val title: String, val items: List<Video>, val pageable: Boolean = false, val wide: Boolean = false,
    val builtin: Boolean = false, val collections: List<com.cinematv.app.data.model.CollectionItem>? = null,
)

/** Keys of Home's own rows from Cinemana (also their titles, translated on screen). */
const val HOME_NEW = "Recently added"
const val HOME_COLLECTIONS = "Collections"
/** Page id of a collection from Home's collections row (opens its titles). */
const val COLLECTION_PREFIX = "collection:"

/** A thread-safe map that keeps only the [max] most recently used entries. */
class BoundedCache<K, V>(private val max: Int) {
    private val map = object : LinkedHashMap<K, V>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, V>?) = size > max
    }
    @Synchronized operator fun get(key: K): V? = map[key]
    @Synchronized operator fun set(key: K, value: V) { map[key] = value }
    /** A copy of the values (safe to walk while others add). */
    val values: List<V> @Synchronized get() = map.values.toList()
}

/** One card in History / Recently watched. `video` is the newest watched item of that show (or the movie). */
data class WatchedItem(val video: Video, val showId: String, val watchedAt: Long)

class CinemanaRepository(
    private val net: Network,
    private val stores: Stores,
    private val auth: AuthRepository,
    private val cacheDir: java.io.File? = null,
    /** The app's own files (kept: Android never clears them to make room, as it may the cache). */
    private val keepDir: java.io.File? = null,
) {
    private val gson = com.google.gson.Gson()
    private val api get() = net.cinemana
    private suspend fun level() = stores.currentSettings().parentalLevel

    // Kept in memory while the app runs (a TV app can stay open for days): the most recently used only.
    private val infoCache = BoundedCache<String, Video>(400)
    /** TMDB's and TVmaze's answers, kept on the TV for a while (see [Network.lookupHttp]). */
    private val lookupHttp by lazy { net.lookupHttp(cacheDir) }
    /** Episode names and stills from TVmaze (see [EpisodeTitles]). */
    val episodeInfo by lazy { EpisodeTitles(lookupHttp, cacheDir) }
    /** Sharp background pictures for movies and shows (TMDB + TVmaze, see [Backdrops]). */
    val backdrops by lazy { Backdrops(lookupHttp, cacheDir, episodeInfo, keepDir).also { b -> b.details = { id -> info(id) } } }
    /** Trailers: Cinemana's own, else YouTube's (found through TMDB, see [Trailers]). */
    val trailers by lazy { Trailers(backdrops, cacheDir) }

    /** Episode id -> its TVmaze still ("" = none), for Continue watching on Home. */
    private val stills = java.util.concurrent.ConcurrentHashMap<String, String>()
    fun cachedStill(videoId: String): String? { readKeptLooks(); return stills[videoId]?.takeIf { it.isNotEmpty() } }
    /** Whether the episode's still is known (found or not): looked up this session, or kept from an earlier one. */
    fun stillKnown(videoId: String): Boolean { readKeptLooks(); return stills.containsKey(videoId) }

    /** Episode id -> its name for Continue watching ("" = none), per title language ("a:"/"e:" first). */
    private val episodeNames = java.util.concurrent.ConcurrentHashMap<String, String>()
    private fun nameKey(videoId: String, ar: Boolean) = (if (ar) "a:" else "e:") + videoId
    fun cachedEpisodeName(videoId: String, ar: Boolean): String? { readKeptLooks(); return episodeNames[nameKey(videoId, ar)]?.takeIf { it.isNotEmpty() } }

    /** Episode id -> its length in seconds for Continue watching (0 = not known). */
    private val episodeLengths = java.util.concurrent.ConcurrentHashMap<String, Long>()
    fun cachedEpisodeLength(videoId: String): Long? { readKeptLooks(); return episodeLengths[videoId]?.takeIf { it > 0 } }

    /** What a Continue watching card shows of an episode: its still, name and length (null = not known). */
    data class EpisodeLook(val still: String?, val name: String?, val seconds: Long?)

    fun cachedEpisodeLook(videoId: String, ar: Boolean) = EpisodeLook(cachedStill(videoId), cachedEpisodeName(videoId, ar), cachedEpisodeLength(videoId))

    /**
     * The episode's own still, name and length (looked up once per show, then remembered): the name
     * Cinemana gives it, else TVmaze's; its length Cinemana's, else TMDB's — as on the show's page.
     */
    suspend fun episodeLook(showId: String, videoId: String, ar: Boolean): EpisodeLook {
        readKeptLooks()
        val key = nameKey(videoId, ar)
        if (key in looksChecked && stills.containsKey(videoId) && episodeNames.containsKey(key) && episodeLengths.containsKey(videoId)) return cachedEpisodeLook(videoId, ar)
        val show = runCatching { info(showId) }.getOrNull() ?: return cachedEpisodeLook(videoId, ar)
        episodeInfo.warm(show)
        val eps = runCatching { episodes(showId) }.getOrNull().orEmpty()
        if (eps.isEmpty()) return cachedEpisodeLook(videoId, ar)
        // lengths: Cinemana's, else TMDB's (kept on the TV, so this is quick after the first time)
        if (!episodeLengths.containsKey(videoId)) {
            val tmdb = if (eps.any { it.durationSeconds <= 0 }) {
                (backdrops.cachedMinutes(show.id) ?: runCatching { backdrops.episodeMinutes(show, eps.map { it.seasonNo }.toSet()) }.getOrNull())
                    ?.let { minutesById(eps, it) }.orEmpty()
            } else emptyMap()
            eps.forEach { e -> episodeLengths[e.id] = e.durationSeconds.takeIf { it > 0 } ?: tmdb[e.id]?.times(60L) ?: 0L }
        }
        // Nothing from TVmaze or TMDB (yet): Cinemana's own names for now, kept only once they have
        // answered (it's asked again next time, as the stills always were).
        val found = runCatching { episodeExtras(show, eps) }.getOrNull()
        val showTitle = show.title(ar)
        val names = eps.associate { e -> e.id to episodeName(e.title(ar).takeIf { it != showTitle }, found?.names?.get(e.id), ar).orEmpty() }
        if (found == null || (found.names.isEmpty() && found.images.isEmpty())) {
            // (Cinemana's own name is kept for the next start too: the card has a name at once; TVmaze's or
            // TMDB's take its place once they answer)
            names[videoId]?.takeIf { it.isNotEmpty() }?.let { episodeNames[key] = it; keepLook(videoId) }
            return EpisodeLook(cachedStill(videoId), names[videoId]?.ifEmpty { null }, cachedEpisodeLength(videoId))
        }
        found.images.forEach { (id, url) -> stills[id] = url }
        if (found.images.isNotEmpty() && videoId !in found.images) stills[videoId] = ""
        names.forEach { (id, name) -> episodeNames[nameKey(id, ar)] = name }
        if (videoId !in names) episodeNames[key] = ""
        eps.forEach { looksChecked.add(nameKey(it.id, ar)) }
        looksChecked.add(key)
        keepLook(videoId)
        return cachedEpisodeLook(videoId, ar)
    }

    /** Whether [videoId]'s look was checked this run (a look kept from an earlier start is checked once more). */
    fun episodeLookChecked(videoId: String, ar: Boolean): Boolean = nameKey(videoId, ar) in looksChecked

    /** Tests only (the screens' pictures): an episode's look on Continue watching as if TVmaze had just answered. */
    internal fun seedLookForTests(videoId: String, ar: Boolean, still: String?, name: String?, seconds: Long? = null) {
        readKeptLooks()
        stills[videoId] = still.orEmpty()
        episodeNames[nameKey(videoId, ar)] = name.orEmpty()
        episodeLengths[videoId] = seconds ?: 0L
        looksChecked.add(nameKey(videoId, ar))
    }

    // ---------------- Continue watching's episode looks, kept between starts ----------------
    // Before 1.58 they were remembered only while the app ran: every start asked Cinemana for each show and all its
    // episodes (and TVmaze) before Continue watching's cards had their names and pictures. Now the looks asked for
    // are kept in the app's own files (Android never clears those to make room): the cards show them at once, and
    // each is checked again once a start, a moment later.

    private val looksFile: java.io.File? = keepDir?.resolve("episode_looks.json")
    /** videoId -> its kept look (s: still, e / a: English / Arabic name, l: seconds), the latest last. */
    private val keptLooks = LinkedHashMap<String, org.json.JSONObject>()
    @Volatile private var looksRead = false
    /** The looks checked this run, by [nameKey]. */
    private val looksChecked: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
    private var looksWrite: kotlinx.coroutines.Job? = null

    /** Reads the kept looks, once (in the background at start, see CinemaApp; else at their first use). */
    fun readKeptLooks() {
        if (looksRead) return
        synchronized(keptLooks) {
            if (looksRead) return
            runCatching {
                val f = looksFile?.takeIf { it.exists() } ?: return@runCatching
                val o = org.json.JSONObject(f.readText())
                for (id in o.keys()) {
                    val j = o.optJSONObject(id) ?: continue
                    keptLooks[id] = j
                    if (j.has("s")) stills.putIfAbsent(id, j.optString("s"))
                    if (j.has("e")) episodeNames.putIfAbsent(nameKey(id, false), j.optString("e"))
                    if (j.has("a")) episodeNames.putIfAbsent(nameKey(id, true), j.optString("a"))
                    if (j.has("l")) episodeLengths.putIfAbsent(id, j.optLong("l"))
                }
            }
            looksRead = true
        }
    }

    /** Keeps [videoId]'s look as it's known now (the latest last; past [KEPT_LOOKS], the oldest go). */
    private fun keepLook(videoId: String) {
        val j = org.json.JSONObject()
        stills[videoId]?.let { j.put("s", it) }
        episodeNames[nameKey(videoId, false)]?.let { j.put("e", it) }
        episodeNames[nameKey(videoId, true)]?.let { j.put("a", it) }
        episodeLengths[videoId]?.let { j.put("l", it) }
        if (j.length() == 0 || looksFile == null) return
        synchronized(keptLooks) {
            keptLooks.remove(videoId)
            keptLooks[videoId] = j
            while (keptLooks.size > KEPT_LOOKS) keptLooks.remove(keptLooks.keys.first())
            // (several looks arriving together are written once)
            looksWrite?.cancel()
            looksWrite = com.cinematv.app.CinemaApp.instance.appScope.launch {
                kotlinx.coroutines.delay(1_500)
                writeKeptLooks()
            }
        }
    }

    private fun writeKeptLooks() {
        val f = looksFile ?: return
        val text = synchronized(keptLooks) { org.json.JSONObject().also { o -> keptLooks.forEach { (k, v) -> o.put(k, v) } }.toString() }
        runCatching {
            // written whole, then put in place (a start never finds a half-written file)
            val next = java.io.File(f.parentFile, f.name + ".new")
            next.writeText(text)
            if (!next.renameTo(f)) { f.writeText(text); next.delete() }
        }
    }

    /**
     * Cinemana episode id -> minutes, from TMDB's lengths ("season:episode"), only where the seasons line
     * up (see [SeasonMatch]).
     */
    fun minutesById(eps: List<Video>, byKey: Map<String, Int>): Map<String, Int> =
        SeasonMatch.byId(eps, byKey.keys).mapNotNull { (id, k) -> byKey[k]?.let { id to it } }.toMap()

    /**
     * Episode names and pictures: TVmaze's, with TMDB's where TVmaze has none (a show TVmaze doesn't know,
     * or knows without pictures: TMDB is asked only then). Null when neither could answer.
     */
    suspend fun episodeExtras(show: Video, eps: List<Video>): EpisodeExtras? {
        val mode = backdrops.episodeNames(show.id)
        val matcher = matcherFor(mode)
        val tv = runCatching { episodeInfo.forShow(show, eps, matcher) }.getOrNull()
        val numbered = eps.count { it.episodeNo > 0 }
        val thin = tv == null || tv.images.size < numbered / 2 || tv.names.size < numbered / 2
        if (!thin) return tv.shownAs(mode)
        val tmdb = runCatching { backdrops.episodes(show, eps.map { it.seasonNo }.toSet()) }.getOrNull()
        return withTmdb(tv, tmdb, eps, matcher).shownAs(mode)
    }

    /** The same, from what's already known (no waiting). */
    fun cachedEpisodeExtras(show: Video, eps: List<Video>): EpisodeExtras {
        val mode = backdrops.episodeNames(show.id)
        val matcher = matcherFor(mode)
        return withTmdb(episodeInfo.cached(show, eps, matcher), backdrops.cachedEpisodes(show.id), eps, matcher).shownAs(mode) ?: EpisodeExtras()
    }

    /** How episodes are lined up with TVmaze's and TMDB's (Episode names, chosen per show; null: automatic). */
    private fun matcherFor(mode: EpisodeNames): Matcher? = when (mode) {
        EpisodeNames.IN_ORDER -> SeasonMatch::flat
        EpisodeNames.AS_NUMBERED -> SeasonMatch::asNumbered
        else -> null
    }

    /** Episode names off: Cinemana's own numbers only (what's coming next stays). */
    private fun EpisodeExtras?.shownAs(mode: EpisodeNames): EpisodeExtras? =
        if (mode == EpisodeNames.OFF) this?.copy(names = emptyMap(), images = emptyMap()) else this

    private fun withTmdb(tv: EpisodeExtras?, tmdb: TmdbEpisodes?, eps: List<Video>, matcher: Matcher? = null): EpisodeExtras? {
        if (tmdb == null || (tmdb.names.isEmpty() && tmdb.stills.isEmpty())) return tv
        val keyOf = (matcher ?: SeasonMatch::byId).invoke(eps, tmdb.names.keys + tmdb.stills.keys)
        if (keyOf.isEmpty()) return tv
        val base = tv ?: EpisodeExtras()
        return base.copy(
            names = keyOf.mapNotNull { (id, k) -> tmdb.names[k]?.let { id to it } }.toMap() + base.names,
            images = keyOf.mapNotNull { (id, k) -> tmdb.stills[k]?.let { id to it } }.toMap() + base.images,
        )
    }
    /** Episodes per show, with when they were loaded (refreshed after a while so new episodes show up). */
    private val episodesCache = BoundedCache<String, Pair<Long, List<Video>>>(40)
    private val episodesMaxAge = 20 * 60_000L
    private val similarCache = BoundedCache<String, List<Video>>(80)
    /** Items shown in each home row (a collection's page falls back on them if the server returns nothing). */
    private val rowItems = java.util.concurrent.ConcurrentHashMap<String, List<Video>>()

    suspend fun home(): List<Row> = coroutineScope {
        // The sign-in is renewed alongside, holding Home up 4 seconds at most: a slow account server never keeps
        // Home waiting (its rows don't need the sign-in, and a request refused for an old one is renewed and
        // asked again by itself).
        val renewing = com.cinematv.app.CinemaApp.instance.appScope.async { runCatching { auth.ensureFresh() } }
        kotlinx.coroutines.withTimeoutOrNull(4_000) { renewing.await() }
        val s = stores.currentSettings()
        val banner = async { runCatching { api.banner(s.parentalLevel) }.getOrDefault(emptyList()) }
        val groups = async { runCatching { api.homeGroups(s.contentLang, s.parentalLevel).groups } }
        val recent = async { runCatching { api.recentlyAdded(s.parentalLevel) }.getOrDefault(emptyList()) }
        val collections = async { runCatching { api.collections(s.parentalLevel) }.getOrDefault(emptyList()) }
        val rows = mutableListOf<Row>()
        banner.await().takeIf { it.isNotEmpty() }?.let { rows += Row("banner", "Featured", it, wide = true) }
        val groupRows = mutableListOf<Row>()
        // Home's own rows didn't come (a bad connection): an error, never a Home of the banner alone (the copy
        // from last time stays on screen, and it's asked again)
        groups.await().getOrThrow().orEmpty().forEach { g ->
            val items = g.content.orEmpty().filter { !it.nb.isNullOrBlank() }
            val listId = items.firstNotNullOfOrNull { it.listId?.takeIf { l -> l.isNotBlank() && l != "0" } } ?: g.groupsID.orEmpty()
            // a row with a list id loads the rest of its category as you scroll along it
            if (items.isNotEmpty()) {
                groupRows += Row(listId, g.title.orEmpty(), items, pageable = listId.isNotBlank())
                rowItems[listId] = items
            }
        }
        // As in the official app: "Recently added" after the first two rows, the collections after five.
        val recentItems = recent.await().filter { !it.nb.isNullOrBlank() }.distinctBy { it.id }
        if (recentItems.isNotEmpty()) groupRows.add(minOf(2, groupRows.size), Row(HOME_NEW, HOME_NEW, recentItems, builtin = true))
        // (a collection may come without its titles: its page then asks for them)
        val franchises = collections.await().filter { c ->
            !c.id.isNullOrBlank() && c.name.isNotBlank() &&
                (!c.content.isNullOrEmpty() || !c.imgObjUrl.isNullOrBlank() || !c.imgMediumThumbObjUrl.isNullOrBlank())
        }
        if (franchises.isNotEmpty()) {
            franchises.forEach { c -> rowItems[COLLECTION_PREFIX + c.id] = c.content.orEmpty().filter { !it.nb.isNullOrBlank() } }
            val at = groupRows.indexOfFirst { it.id == HOME_NEW }.let { if (it >= 0) 5 else 4 }
            groupRows.add(minOf(at, groupRows.size), Row(HOME_COLLECTIONS, HOME_COLLECTIONS, emptyList(), builtin = true, collections = franchises))
        }
        rows += groupRows
        if (rows.isEmpty()) throw IllegalStateException(com.cinematv.app.ui.t("Couldn't load Cinemana. Check your connection (the service is only reachable from some networks)."))
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { saveHomeCache(s.contentLang + "_" + s.parentalLevel, rows) }
        rows
    }

    // ---------------- saved copy of Home: shown instantly on the next launch ----------------
    private val rowListType = object : com.google.gson.reflect.TypeToken<List<Row>>() {}.type
    // (in the app's own files since 1.58: Android may clear the cache whenever the TV runs short of space)
    private fun homeFile(key: String) = keptFile(cacheDir, keepDir, "home_$key.json")

    private fun saveHomeCache(key: String, rows: List<Row>) {
        runCatching { homeFile(key)?.writeText(gson.toJson(rows)) }
    }

    /** The Home rows from last time (null if none / unreadable). Read away from the screen's own thread. */
    suspend fun cachedHome(): List<Row>? {
        val s = stores.currentSettings()
        return kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { readHome(s.contentLang + "_" + s.parentalLevel) }
    }

    private fun readHome(key: String): List<Row>? {
        return runCatching {
            val f = homeFile(key) ?: return null
            if (!f.exists()) return null
            gson.fromJson<List<Row>>(f.readText(), rowListType)
                // (Gson can leave these empty despite their types: a damaged row is skipped)
                ?.filter { r -> runCatching { r.id.length + r.title.length + r.items.size }.isSuccess }
                ?.takeIf { it.isNotEmpty() }
                ?.also { list ->
                    list.forEach { r ->
                        if (r.id.isNotBlank()) rowItems[r.id] = r.items
                        r.collections?.forEach { c -> rowItems[COLLECTION_PREFIX + c.id] = c.content.orEmpty() }
                    }
                }
        }.getOrNull()
    }

    /**
     * The titles of a list page by page, exactly like the official app: videoListPagination with the
     * list id, pages from 0, 12 per page; a collection (Home's collections row) all on one page. Lists
     * that don't page fall back to getCollection, then to the titles the row showed.
     */
    suspend fun groupPage(listId: String, page: Int): List<Video> {
        val lvl = level()
        return remembered("g|$listId|$page|$lvl") { groupPageNow(listId, page, lvl) }
    }

    private suspend fun groupPageNow(listId: String, page: Int, lvl: String): List<Video> {
        // a collection (from Home's collections row): all of its titles on one page
        if (listId.startsWith(COLLECTION_PREFIX)) {
            if (page > 0) return emptyList()
            val id = listId.removePrefix(COLLECTION_PREFIX)
            val known = rowItems[listId].orEmpty()
            val full = safe { api.collection(id, lvl).flatMap { it.content.orEmpty() } }.filter { !it.nb.isNullOrBlank() }
            return (if (full.size >= known.size) full else known).distinctBy { it.id }
        }
        // a page that doesn't come (a bad connection) is an error, asked again: never the end of the list
        val paged = attempt { api.groupPage(listId, lvl, "12", page) }
        if (page > 0) return paged.getOrThrow()
        paged.getOrNull()?.takeIf { it.isNotEmpty() }?.let { return it }
        val collection = attempt { api.collection(listId, lvl).flatMap { it.content.orEmpty() } }
        collection.getOrNull()?.takeIf { it.isNotEmpty() }?.let { return it }
        rowItems[listId]?.takeIf { it.isNotEmpty() }?.let { return it }
        if (paged.isFailure && collection.isFailure) paged.getOrThrow()
        return emptyList()
    }

    /**
     * A Home row's titles page by page (12 a page, from 0), so the row can load the rest of its
     * category as you scroll along it. Errors are thrown (the row tries again later, instead of
     * taking a failed page for the end of the category).
     */
    suspend fun rowPage(listId: String, page: Int): List<Video> {
        val lvl = level()
        val paged = api.groupPage(listId, lvl, "12", page).filter { !it.nb.isNullOrBlank() }
        if (paged.isNotEmpty() || page > 0) return paged
        // some rows are a collection rather than a paged list: all of its titles at once
        return safe { api.collection(listId, lvl).flatMap { it.content.orEmpty() } }.filter { !it.nb.isNullOrBlank() }
    }

    /** kind: "1" movies, "2" series. */
    /**
     * "All" uses video/V/2 exactly like the official app. A genre runs every request shape the
     * official app uses for genres (video/V/2 by category, per-language variants of the category,
     * and AdvancedSearch by category_id) and merges the results.
     */
    /**
     * Genre pages, based on what the server actually answers (verified on device):
     *  - movies: only AdvancedSearch with category_id returns results
     *  - series: video/V/2 by categoryNb (AdvancedSearch merged in as a safety net)
     */
    suspend fun browse(kind: String, category: String, page: Int, sort: SortOption = SortOption.ADDED, lang: String = ""): List<Video> {
        val lvl = level()
        return remembered("b|$kind|$category|$page|${sort.name}|$lang|$lvl") { browseNow(kind, category, page, sort, lang, lvl) }
    }

    /**
     * Pages of lists asked for lately (5 minutes): going back to a list, or opening it again, shows it at once.
     * Only pages that came (a failure is never kept).
     */
    private val pageMemory = BoundedCache<String, Pair<Long, List<Video>>>(80)

    private suspend fun remembered(key: String, load: suspend () -> List<Video>): List<Video> {
        pageMemory[key]?.let { (at, list) -> if (System.currentTimeMillis() - at < 5 * 60_000L) return list }
        return load().also { if (it.isNotEmpty()) pageMemory[key] = System.currentTimeMillis() to it }
    }

    private suspend fun browseNow(kind: String, category: String, page: Int, sort: SortOption, lang: String, lvl: String): List<Video> = coroutineScope {
        if (category.isBlank() || category == "0") {
            return@coroutineScope api.browse("", kind, lang, "30", page.toString(), lvl, sort.server)
        }
        val year = java.util.Calendar.getInstance().get(java.util.Calendar.YEAR)
        val type = if (kind == "2") "series" else "movies"
        // AdvancedSearch can't sort on the server: when a sort is chosen, fetch 3 pages per step
        // and sort them here so each loaded block is in order.
        val span = if (sort == SortOption.ADDED) 1 else 3
        val searches = (0 until span).map { k ->
            async { attempt { api.search(null, null, type, "1900,${year + 1}", page * span + k, lvl, category) } }
        }
        val listing = if (kind == "2") async { attempt { api.browse(category, kind, "", "30", page.toString(), lvl, sort.server) } } else null
        val parts = searches.map { it.await() } + listOfNotNull(listing?.await())
        // nothing came (a bad connection): an error, asked again, never the end of the list
        if (parts.all { it.isFailure }) parts.first().getOrThrow()
        sort.local(parts.flatMap { it.getOrDefault(emptyList()) }.distinctBy { it.id })
    }

    /** Like runCatching, but lets coroutine cancellation through (so stale loads can't post "empty"). */
    private suspend fun <T> safe(block: suspend () -> List<T>): List<T> = attempt(block).getOrDefault(emptyList())

    /** The answer, or what went wrong (coroutine cancellation goes through). */
    private suspend fun <T> attempt(block: suspend () -> List<T>): Result<List<T>> =
        try { Result.success(block()) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { Result.failure(e) }

    /** Genres, biggest first (the server lists tiny niche tags before Action, Drama, …). */
    suspend fun categories(): List<Category> =
        runCatching { api.categories() }.getOrDefault(emptyList())
            .sortedByDescending { c -> c.langs.sumOf { it.langFreq?.toLongOrNull() ?: 0L } }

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
            attempt(block).onFailure { e -> if (failed.getAndIncrement() == 0) firstError = e as? Exception }.getOrDefault(emptyList())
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
        val byKnownName = if (plain.length < 3) emptyList() else runCatching {
            backdrops.knownNames().mapNotNull { (id, names) ->
                names.minOfOrNull { nameScore(com.cinematv.app.ui.components.plainForSearch(it)) }?.takeIf { it < 9 }?.let { id to it }
            }.sortedWith(
                compareBy<Pair<String, Int>> { it.second }
                    .thenByDescending { backdrops.votesOf(it.first) ?: 0 }
                    .thenByDescending { knownById[it.first]?.let(::popularity) ?: 0L }
            ).take(16).map { it.first }
        }.getOrDefault(emptyList())
        // (in that order, whichever arrives first: the list never shuffles as they come)
        val knownRank = byKnownName.withIndex().associate { it.value to it.index }
        val knownFound = java.util.Collections.synchronizedList(ArrayList<Video>())
        val knownCalls = byKnownName.map { id ->
            async { knownById[id] ?: attempt { listOf(info(id)) }.getOrNull()?.firstOrNull() }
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
            (v.takeIf { it.actorsInfo != null || it.directorsInfo != null } ?: infoCache[v.id])?.cast?.map { it.name }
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
                        .map { v -> async { runCatching { info(v.id) } } }.forEach { it.await() }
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
        infoCache.values.forEach(::add)
        rowItems.values.forEach { it.forEach(::add) }
        similarCache.values.forEach { it.forEach(::add) }
        liveLists.values.forEach { f -> f.value?.forEach(::add) }
        listCache.values.forEach { c -> c.items.forEach(::add) }
        return out.values.toList()
    }

    suspend fun info(id: String, force: Boolean = false): Video {
        if (!force) infoCache[id]?.let { return it }
        return api.videoInfo(id).also { infoCache[id] = it; backdrops.noteCast(it) }
    }

    fun cachedInfo(id: String): Video? = infoCache[id]

    /** Tests only (the screens' pictures): a title and its episodes as if they had just come from Cinemana. */
    internal fun seedForTests(video: Video, episodes: List<Video> = emptyList()) {
        infoCache[video.id] = video
        episodes.forEach { infoCache[it.id] = it }
        if (episodes.isNotEmpty()) episodesCache[video.id] = System.currentTimeMillis() to episodes
    }
    fun cachedEpisodes(rootId: String): List<Video>? = episodesCache[rootId]?.second

    /**
     * All episodes of a series, sorted by season / episode (kept for a while, then reloaded). A list shorter
     * than the last one seen (kept on the TV) is asked for again after a few seconds: Cinemana sometimes sends
     * part of it. A shorter list is only believed when it comes twice (an episode really removed); meanwhile
     * the fuller one stays.
     */
    suspend fun episodes(rootId: String, force: Boolean = false): List<Video> {
        val cached = episodesCache[rootId]
        if (!force) cached?.let { (at, list) -> if (System.currentTimeMillis() - at < episodesMaxAge) return list }
        // no answer (a bad connection): the list from earlier as it was, if there is one (asked again next time)
        val first = try { loadEpisodes(rootId) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
            return cached?.second ?: throw e
        }
        val known = maxOf(cached?.second?.size ?: 0, knownEpisodeCount(rootId))
        val list = if (first.size >= known) first else {
            kotlinx.coroutines.delay(3_000)
            val again = try { loadEpisodes(rootId) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { null }
            again ?: cached?.second?.takeIf { it.size > first.size } ?: first
        }
        if (list.isNotEmpty()) {
            episodesCache[rootId] = System.currentTimeMillis() to list
            noteEpisodeCount(rootId, list.size)
        }
        return list
    }

    private suspend fun loadEpisodes(rootId: String): List<Video> = api.seasons(rootId)
        .filter { !it.nb.isNullOrBlank() }
        .sortedWith(compareBy({ it.seasonNo }, { it.episodeNo }))

    /** How many episodes each show had when its list last came (kept on the TV, for [episodes]). */
    private val episodeCounts = java.util.concurrent.ConcurrentHashMap<String, Int>()
    @Volatile private var episodeCountsRead = false
    private fun episodeCountFile() = cacheDir?.resolve("episodecounts.json")

    private suspend fun knownEpisodeCount(rootId: String): Int {
        if (!episodeCountsRead) kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                val j = org.json.JSONObject(episodeCountFile()?.takeIf { it.exists() }?.readText() ?: return@runCatching)
                j.keys().forEach { k -> episodeCounts.putIfAbsent(k, j.optInt(k)) }
            }
            episodeCountsRead = true
        }
        return episodeCounts[rootId] ?: 0
    }

    private fun noteEpisodeCount(rootId: String, n: Int) {
        if (episodeCounts.put(rootId, n) == n) return
        if (episodeCounts.size > 600) episodeCounts.keys.take(100).forEach { if (it != rootId) episodeCounts.remove(it) }
        val copy = HashMap(episodeCounts)
        com.cinematv.app.CinemaApp.instance.appScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            runCatching { episodeCountFile()?.writeText(org.json.JSONObject(copy as Map<*, *>).toString()) }
        }
    }

    /**
     * Other pictures of a title, from its full details: used when every picture a card was given
     * fails (some rows list addresses that don't exist, while the title's own page has a working one).
     */
    suspend fun picturesOf(id: String): List<String> = runCatching { info(id) }.getOrNull()
        ?.let { listOfNotNull(it.imgMediumThumbObjUrl, it.imgObjUrl, it.imgThumbObjUrl) }
        ?.filter { it.isNotBlank() }.orEmpty()

    /** Warm everything a show page needs while its card is highlighted. */
    suspend fun prefetchDetails(id: String, isSeries: Boolean) = coroutineScope {
        val v = async { runCatching { info(id) }.getOrNull()?.also { if (isSeries) episodeInfo.warm(it) } }
        val eps = if (isSeries) async { runCatching { episodes(id) } } else null
        val w = async { runCatching { watchedServer() } }
        // sharp background pictures too, so the page opens with them
        val video = v.await()
        video?.let { launch { runCatching { backdrops.forTitle(it, isSeries) } } }
        // and the episodes' lengths, where Cinemana gives none (the cards show them as the page opens)
        val list = eps?.await()?.getOrNull()
        if (video != null && list != null && list.any { it.durationSeconds <= 0 }) launch {
            runCatching { backdrops.episodeMinutes(video, list.map { it.seasonNo }.toSet()) }
        }
        w.await()
    }

    /** Streams for a video, best quality first (kept a short while: Play then starts without asking again). */
    suspend fun streams(id: String): List<TranscodedFile> =
        api.transcodedFiles(id).filter { !it.videoUrl.isNullOrBlank() }.sortedByDescending { it.height }
            .also { if (it.isNotEmpty()) streamsCache[id] = System.currentTimeMillis() to it }

    private val streamsCache = BoundedCache<String, Pair<Long, List<TranscodedFile>>>(20)

    /**
     * A title's files when they were asked for within [maxAgeMs] (its page got them ready while you looked
     * at it); null otherwise. Kept only briefly: their addresses don't last forever.
     */
    fun freshStreams(id: String, maxAgeMs: Long = 150_000L): List<TranscodedFile>? =
        streamsCache[id]?.takeIf { System.currentTimeMillis() - it.first < maxAgeMs }?.second

    // ---------------- user lists (server side) ----------------
    private fun userId(): String? = stores.cachedSession?.userId?.takeIf { it.isNotBlank() }

    // Server lists are kept for a few minutes so show pages don't re-download them every time.
    private data class Cached(val items: List<Video>, val at: Long, val pages: Int)
    private val listCache = java.util.concurrent.ConcurrentHashMap<String, Cached>()
    private val listLocks = java.util.concurrent.ConcurrentHashMap<String, Mutex>()

    /** Same as [userList] but reuses a recent copy (fresh = newer than [maxAgeMs]). */
    suspend fun userListCached(kind: UserListKind, maxPages: Int, maxAgeMs: Long = 3 * 60_000L): List<Video> {
        val uid = userId() ?: return emptyList()
        val key = uid + ":" + kind.code
        val lock = listLocks.getOrPut(key) { Mutex() }
        return lock.withLock {
            val c = listCache[key]
            if (c != null && c.pages >= maxPages && System.currentTimeMillis() - c.at < maxAgeMs) return@withLock c.items
            userList(kind, maxPages).also {
                listCache[key] = Cached(it, System.currentTimeMillis(), maxPages)
                // A short copy (a show page only reads the first pages) never replaces a longer one
                // the My List page is showing; the full list does. (Into this account's own copy: an answer that
                // lands after another account signed in never shows as theirs.)
                if (kind != UserListKind.WATCHED) {
                    val cur = live(kind, uid)
                    if (maxPages >= (livePages[key] ?: 0) || it.size >= (cur.value?.size ?: 0)) {
                        cur.value = it
                        livePages[key] = maxPages
                    }
                }
            }
        }
    }

    // ---------------- My List / Favourites: one live copy every screen reads ----------------
    private val liveLists = java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.flow.MutableStateFlow<List<Video>?>>()
    private val livePages = java.util.concurrent.ConcurrentHashMap<String, Int>()
    private fun live(kind: UserListKind, uid: String? = userId()) = liveLists.getOrPut((uid ?: "-") + ":" + kind.code) { kotlinx.coroutines.flow.MutableStateFlow(null) }

    /** My List / Favourites as currently known (null = not loaded yet). Changes show up everywhere at once. */
    fun listFlow(kind: UserListKind): kotlinx.coroutines.flow.StateFlow<List<Video>?> = live(kind)

    /** Is [id] in the list? null when the list hasn't been loaded yet. */
    fun isInListNow(kind: UserListKind, id: String): Boolean? = live(kind).value?.any { it.id == id }

    /**
     * Adds or removes a title. The change is shown everywhere straight away. Without internet it stays
     * done and is sent when the connection is back (kept on the TV meanwhile, also if the app closes);
     * only when Cinemana refuses it is it undone again (false returned).
     */
    suspend fun setInList(kind: UserListKind, video: Video, add: Boolean): Boolean {
        val uid = userId() ?: return false
        val id = video.showId
        val flow = live(kind, uid)
        val before = flow.value
        // the list holds shows, not episodes: an episode is stored as its show until the list reloads
        val entry = if (video.id == id) video
            else video.copy(nb = id, rootSeries = null, season = null, episodeNummer = null, kind = "2")
        before?.let { cur -> flow.value = if (add) listOf(entry) + cur.filter { it.id != id } else cur.filter { it.id != id } }
        val change = PendingChange(
            PendingChange.LIST, id, kind.code, add, uid, System.currentTimeMillis(),
            video = if (add) runCatching { gson.toJson(entry) }.getOrNull() else null,
        )
        stores.outboxPut(change)                    // kept first: never lost, even if the app closes now
        val sent = send(change)
        if (sent == Sent.DROP) {
            stores.outboxDone(change)
            flow.value = before
            return false
        }
        if (sent == Sent.OK) stores.outboxDone(change) else retryLater()   // shown as done meanwhile
        // keep the saved copy in step instead of throwing it away (screens keep knowing the answer)
        val key = uid + ":" + kind.code
        val now = flow.value
        if (now != null) listCache[key]?.let { c -> listCache[key] = c.copy(items = now) }
        else listCache.remove(key)                   // not loaded yet: the next load fetches it fresh
        return true
    }

    // ---------------- changes waiting for the internet ----------------
    private enum class Sent { OK, DROP, LATER, OFFLINE, NOT_NOW }

    /**
     * Sends one kept change: OK; refused for good (DROP); Cinemana had trouble with it (LATER); no internet
     * (OFFLINE); or another account is signed in now (NOT_NOW: it waits for its own account, never sent with
     * another's sign-in; see [AccountChanged]).
     */
    private suspend fun send(c: PendingChange): Sent = if (userId() != c.user) Sent.NOT_NOW else try {
        when (c.what) {
            PendingChange.WATCHED -> api.addToList(c.user, c.videoId, UserListKind.WATCHED.code)
            PendingChange.LIST -> if (c.add) api.addToList(c.user, c.videoId, c.list) else api.removeFromList(c.user, c.videoId, c.list)
            else -> Unit
        }
        Sent.OK
    } catch (e: kotlinx.coroutines.CancellationException) { throw e
    } catch (e: AccountChanged) { Sent.NOT_NOW
    } catch (e: retrofit2.HttpException) {
        val code = e.code()
        if (code in 400..499 && code != 401 && code != 408 && code != 429) Sent.DROP else Sent.LATER
    } catch (e: Exception) { Sent.OFFLINE }

    private val flushLock = Mutex()
    @Volatile private var flushAgain = false
    @Volatile private var retryJob: kotlinx.coroutines.Job? = null
    @Volatile private var retryWait = 20_000L

    /**
     * Sends the changes kept on the TV, oldest first (one at a time, each once). Without internet it
     * stops and tries again later; also when the connection comes back and when the app starts. One
     * Cinemana has trouble with waits for the next round (never holding up the rest); after a month
     * it's given up.
     */
    suspend fun flushOutbox() {
        if (!flushLock.tryLock()) { flushAgain = true; return }
        var history = false
        // the changes sent, taken off the list a few at a time (one write of the account's file for each 25, not one
        // for each change: a whole show marked watched is hundreds); a few sent again if the app closes meanwhile, which
        // Cinemana takes as the same
        val done = ArrayList<PendingChange>()
        suspend fun letGo() { if (done.isNotEmpty()) { stores.outboxDone(done.toList()); done.clear() } }
        try {
            do {
                flushAgain = false
                val uid = userId() ?: return
                val owner = Owner.of(uid)
                var later = false
                for (c in stores.outbox(owner).filter { it.user == uid }) {
                    if (!stores.outboxHas(c)) continue                         // replaced by a newer change meanwhile
                    // (given up only after a month of trouble from Cinemana: never by its age on the TV's clock)
                    if (c.givenUp(System.currentTimeMillis())) { done += c; continue }
                    when (send(c)) {
                        Sent.OK -> { done += c; if (c.what == PendingChange.WATCHED) history = true }
                        Sent.DROP -> done += c
                        Sent.LATER -> { later = true; stores.outboxTrouble(c, System.currentTimeMillis()) }
                        Sent.OFFLINE -> { retryLater(); return }
                        Sent.NOT_NOW -> return          // signed out or another account meanwhile: theirs go when they're back
                    }
                    if (done.size >= 25) letGo()
                }
                letGo()
                if (later) retryLater() else retryWait = 20_000L
            } while (flushAgain)
        } finally {
            letGo()
            if (history) { invalidate(UserListKind.WATCHED); forgetShowWatched() }
            flushLock.unlock()
            // a change kept while this round was finishing goes too
            if (flushAgain) com.cinematv.app.CinemaApp.instance.appScope.launch { flushOutbox() }
        }
    }

    /** Another go in a while (waiting longer each time, at most 10 minutes) while the app is open. */
    private fun retryLater() {
        if (retryJob?.isActive == true) return
        val wait = retryWait
        retryWait = (retryWait * 2).coerceAtMost(10 * 60_000L)
        retryJob = com.cinematv.app.CinemaApp.instance.appScope.launch { kotlinx.coroutines.delay(wait); flushOutbox() }
    }

    /** My List / Favourites as Cinemana sent them, with the changes not sent yet applied on top. */
    private suspend fun withPending(kind: UserListKind, list: List<Video>, uid: String): List<Video> {
        if (kind == UserListKind.WATCHED) return list
        val pending = runCatching { stores.outbox(Owner.of(uid)) }.getOrDefault(emptyList())
            .filter { it.user == uid && it.what == PendingChange.LIST && it.list == kind.code }
        if (pending.isEmpty()) return list
        var out = list
        for (c in pending) {
            if (!c.add) { out = out.filter { it.id != c.videoId }; continue }
            val v = c.video?.let { runCatching { gson.fromJson(it, Video::class.java) }.getOrNull() } ?: continue
            out = listOf(v) + out.filter { it.id != c.videoId }
        }
        return out
    }

    // ---------------- subscriptions (new-episode announcements, as in the official app) ----------------
    /** Ids of the series this account subscribed to; null = not known yet. Changes show up everywhere. */
    val subscribedShows = kotlinx.coroutines.flow.MutableStateFlow<Set<String>?>(null)
    @Volatile private var subscribedAt = 0L
    @Volatile private var subscribedFor: String? = null      // the account these lists belong to

    /** Another account signed in: what was known about the previous one's subscriptions is dropped. */
    private fun subscriptionsOf(uid: String) {
        if (subscribedFor == uid) return
        subscribedFor = uid; subscribedAt = 0L; lastSubscriptions = null; subscribedShows.value = null
    }

    /** The subscribed series (asked again after 3 minutes; the last answer when Cinemana can't be asked). */
    suspend fun subscriptions(): Set<String>? {
        subscriptionsOf(userId() ?: return null)
        val now = System.currentTimeMillis()
        subscribedShows.value?.let { if (now - subscribedAt < 3 * 60_000L) return it }
        val uid = subscribedFor
        return try {
            api.subscriptions().mapNotNull { it.showId.takeIf { id -> id.isNotBlank() } }.toSet()
                .also { if (subscribedFor == uid && userId() == uid) { subscribedShows.value = it; subscribedAt = now } }
                .takeIf { subscribedFor == uid && userId() == uid } ?: subscribedShows.value
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { subscribedShows.value }
    }

    /**
     * The subscribed series themselves (titles, pictures), asked fresh from Cinemana: the list in
     * Settings → Subscriptions. Also refreshes [subscribedShows]. Throws when Cinemana can't be asked.
     */
    suspend fun subscriptionList(): List<Video> {
        val uid = userId() ?: return emptyList()
        subscriptionsOf(uid)
        val list = api.subscriptions().filter { it.showId.isNotBlank() }.distinctBy { it.showId }
        if (userId() != uid) throw AccountChanged()      // (signed out or another account meanwhile)
        subscribedShows.value = list.map { it.showId }.toSet()
        subscribedAt = System.currentTimeMillis()
        lastSubscriptions = list
        return list
    }

    @Volatile private var lastSubscriptions: List<Video>? = null

    /** The list as Cinemana last gave it to this account (shown at once while a fresh copy is asked for). */
    fun cachedSubscriptions(): List<Video>? = lastSubscriptions?.takeIf { subscribedFor != null && subscribedFor == userId() }

    /** Subscribes to (or leaves) a series. Shown everywhere at once, undone (false) if Cinemana refuses. */
    suspend fun setSubscribed(showId: String, on: Boolean): Boolean {
        val uid = userId() ?: return false
        subscriptionsOf(uid)
        val before = subscribedShows.value
        subscribedShows.value = (before.orEmpty() - showId) + (if (on) setOf(showId) else emptySet())
        val ok = try {
            if (on) api.subscribe(uid, showId) else api.unsubscribe(uid, showId); true
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { false }
        if (!ok && subscribedFor == uid) subscribedShows.value = before
        return ok
    }

    /** Bumped whenever a fresh copy of the watch history arrives (History refreshes itself quietly). */
    val historyVersion = kotlinx.coroutines.flow.MutableStateFlow(0L)
    /** The server history as last loaded (null = not known yet); every "watched" mark reads this. */
    val watchedList = kotlinx.coroutines.flow.MutableStateFlow<List<Video>?>(null)
    @Volatile private var watchedRefreshing = false
    private val historyListType = object : com.google.gson.reflect.TypeToken<List<Video>>() {}.type
    private fun watchedFile(uid: String) = cacheDir?.resolve("watched_$uid.json")

    /**
     * The server's watch history. Served instantly from memory, else from the copy saved on the TV
     * (refreshed in the background), else downloaded.
     */
    suspend fun watchedServer(): List<Video> {
        val uid = userId() ?: return emptyList()
        val key = uid + ":" + UserListKind.WATCHED.code
        listCache[key]?.let { c ->
            if (watchedList.value == null) watchedList.value = c.items
            if (watchedRefreshing || System.currentTimeMillis() - c.at < 3 * 60_000L) return c.items
            refreshWatched(uid)                      // stale: show it, refresh behind the scenes
            return c.items
        }
        val disk = runCatching {
            watchedFile(uid)?.takeIf { it.exists() }?.let { gson.fromJson<List<Video>>(it.readText(), historyListType) }
        }.getOrNull()
        if (!disk.isNullOrEmpty()) {
            listCache[key] = Cached(disk, 0L, 25)
            if (userId() == uid) watchedList.value = disk
            refreshWatched(uid)
            return disk
        }
        return userListCached(UserListKind.WATCHED, 25).also { list ->
            if (userId() == uid) watchedList.value = list
            runCatching { watchedFile(uid)?.writeText(gson.toJson(list)) }
        }
    }

    private fun refreshWatched(uid: String) {
        if (watchedRefreshing) return
        watchedRefreshing = true
        com.cinematv.app.CinemaApp.instance.appScope.launch {
            try {
                var fresh = userList(UserListKind.WATCHED, 25)
                // Shorter than the copy shown (not through this TV: its own changes start the list afresh):
                // Cinemana sometimes sends part of it. Asked again in a few seconds; a shorter list is only
                // believed when it comes twice, and the copy shown stays meanwhile.
                val shown = listCache[uid + ":" + UserListKind.WATCHED.code]?.items
                if (shown != null && fresh.size < shown.size) {
                    kotlinx.coroutines.delay(3_000)
                    fresh = userList(UserListKind.WATCHED, 25)
                }
                if (fresh.isNotEmpty()) {
                    listCache[uid + ":" + UserListKind.WATCHED.code] = Cached(fresh, System.currentTimeMillis(), 25)
                    runCatching { watchedFile(uid)?.writeText(gson.toJson(fresh)) }
                    // (an answer for the account before, when another signed in meanwhile, is only kept for it)
                    if (userId() == uid) {
                        watchedList.value = fresh
                        historyVersion.value = System.currentTimeMillis()
                    }
                }
            } catch (_: Exception) {
            } finally { watchedRefreshing = false }
        }
    }

    /** Ids of this show's episodes that count as watched (see [WatchedRule]). */
    fun watchedEpisodeIds(showId: String, showTitle: String, episodes: List<Video>, progress: Map<String, ProgressEntry>, server: List<Video>? = watchedList.value): Set<String> {
        val matcher = WatchedRule.serverMatcher(showId, showTitle, server.orEmpty())
        val inShow = cachedWatchedInShow(showId)
        val own = WatchedRule.withSlots(progress, showId, episodes)
        return episodes.filter { WatchedRule.isWatched(own[it.id], it.id in inShow || matcher(it)) }.map { it.id }.toSet()
    }

    // ---------------- one show's watched episodes, straight from Cinemana ----------------
    /** (account + show) -> when asked, the episodes watched: each account's apart. */
    private val showWatched = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, Set<String>>>()
    private fun showKey(showId: String) = (userId() ?: "-") + "|" + showId

    /**
     * The episodes of [showId] this account watched, as Cinemana knows them (the official app's
     * show page asks the same). Complete even for a long history that the History list doesn't reach.
     * Kept for 2 minutes; the last known answer when Cinemana can't be asked; empty when signed out.
     */
    suspend fun watchedInShow(showId: String): Set<String> {
        val uid = userId()
        if (uid == null || showId.isBlank()) return emptySet()
        val key = showKey(showId)
        val now = System.currentTimeMillis()
        val before = showWatched[key]
        before?.let { (at, ids) -> if (now - at < 2 * 60_000L) return ids }
        suspend fun ask(): Set<String>? = try {
            api.watchedEpisodes(showId).filter { it.isNotBlank() }.toSet()
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { null }
        var ids = ask() ?: return before?.second.orEmpty()
        // Fewer than before (and not through this TV: its own changes start the list afresh): Cinemana sometimes
        // sends part of it. Asked again in a few seconds; the second answer is kept (the fuller one meanwhile).
        if (before != null && !ids.containsAll(before.second)) {
            kotlinx.coroutines.delay(3_000)
            ids = ask() ?: (before.second + ids)
        }
        if (userId() != uid) return emptySet()          // signed out or another account meanwhile: not theirs
        showWatched[key] = System.currentTimeMillis() to ids
        return ids
    }

    /** [watchedInShow] as last fetched (empty when not asked yet). */
    fun cachedWatchedInShow(showId: String): Set<String> = showWatched[showKey(showId)]?.second.orEmpty()

    /** After this TV logs an episode as watched: the show's list is asked again next time. */
    private fun forgetShowWatched() = showWatched.clear()

    fun cachedList(kind: UserListKind): List<Video>? =
        (if (kind != UserListKind.WATCHED) live(kind).value else null) ?: userId()?.let { listCache[it + ":" + kind.code]?.items }

    private fun invalidate(kind: UserListKind) { userId()?.let { listCache.remove(it + ":" + kind.code) } }

    suspend fun userList(kind: UserListKind, maxPages: Int = 5): List<Video> {
        val uid = userId() ?: return emptyList()
        auth.ensureFresh()
        val out = LinkedHashMap<String, Video>()
        // Pages are requested a few at a time instead of one after another (much faster for History).
        var page = 0
        val batch = 5
        while (page < maxPages) {
            val pages = (page until minOf(page + batch, maxPages)).toList()
            val results = coroutineScope {
                pages.map { pg -> async { safe { api.userList(pg.toString(), uid, kind.code).data.orEmpty() } } }.map { it.await() }
            }
            var done = false
            for (items in results) {
                val before = out.size
                items.forEach { v -> v.nb?.let { out.putIfAbsent(it, v) } }
                if (items.isEmpty() || out.size == before) { done = true; break }
            }
            if (done) break
            page += batch
        }
        return withPending(kind, out.values.toList(), uid)
    }


    // ---------------- history: server + this TV, newest first ----------------
    /**
     * Everything watched, newest first. Items played on this TV are ordered by when they were
     * played here; the rest follow in the server's order. Works even if the server log failed.
     */
    suspend fun watchHistory(): List<WatchedItem> {
        val server = if (userId() != null) watchedServer() else emptyList()
        val log = stores.historyLog.first()
        // a few seconds opened by mistake doesn't count as watching
        val progress = stores.progress.first().filterValues { !it.upNext && it.durationMs > 0 && (it.positionMs >= 30_000 || it.isFinished) }
        val byId = server.associateBy { it.id }
        val localTimes = HashMap<String, Long>()
        log.forEach { (id, t) -> localTimes[id] = maxOf(localTimes[id] ?: 0, t) }
        progress.forEach { (id, e) -> localTimes[id] = maxOf(localTimes[id] ?: 0, e.updatedAt) }
        val local = localTimes.entries.sortedByDescending { it.value }.mapNotNull { (id, t) ->
            val v = byId[id] ?: progress[id]?.let { videoFromProgress(it) } ?: return@mapNotNull null
            WatchedItem(v, v.showId, t)
        }
        val seen = local.map { it.video.id }.toHashSet()
        val rest = server.filter { it.id !in seen }.map { WatchedItem(it, it.showId, 0L) }
        return local + rest
    }

    private fun videoFromProgress(e: ProgressEntry) = Video(
        nb = e.videoId, enTitle = e.title, imgObjUrl = e.image,
        kind = if (e.seriesId != null) "2" else "1", rootSeries = e.seriesId,
        season = e.season.takeIf { it > 0 }?.toString(), episodeNummer = e.episode.takeIf { it > 0 }?.toString(),
    )

    /** One card per show (newest episode of each), movies as they are. */
    fun groupByShow(items: List<WatchedItem>): List<WatchedItem> = items.distinctBy { it.showId }

    /**
     * Logs a play to the Cinemana history. Kept on the TV first, so it reaches Cinemana even if the
     * internet is down now (sent when it's back, also after the app was closed).
     */
    suspend fun logWatched(videoId: String, owner: String = stores.ownerNow()) = logWatchedAll(listOf(videoId), owner)

    /**
     * A season or a whole show marked as watched: every episode into the Cinemana history, one after
     * another, then one refresh. (This TV's own History lists the show once, at its last episode.)
     */
    suspend fun logWatchedAll(videoIds: List<String>, owner: String = stores.ownerNow()) {
        if (videoIds.isEmpty()) return
        stores.logWatched(videoIds.last(), owner)
        // into the Cinemana history of the account that watched (kept for it if it signed out meanwhile)
        val uid = Owner.userOf(owner) ?: return
        val now = System.currentTimeMillis()
        stores.outboxPut(*videoIds.mapIndexed { i, id -> PendingChange(PendingChange.WATCHED, id, user = uid, at = now + i) }.toTypedArray())
        flushOutbox()
    }

    // ---------------- people & recommendations ----------------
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

    /** What [standIn] saw of that name, for an entry it found no other copy of ([standInReport]). */
    private val standInSeen = java.util.concurrent.ConcurrentHashMap<String, String>()

    /**
     * For a test build's page (25 Dec, The Last Man on Earth: "no other copy found" twice, the rule's reason unknown
     * from here): what the person's page says of the entry, then each title of its name the search brought, as
     * "id year k<kind> a<audio>". Trimmed before 1.64 is released (TECHNICAL_DEBT.md).
     */
    fun standInReport(id: String): String? = listed[id]?.let { c ->
        "card “${c.enTitle.orEmpty()}” “${c.arTitle.orEmpty()}” " + standInFacts(c) + " · seen: " + (standInSeen[id] ?: "nothing")
    }

    private fun standInFacts(v: Video) =
        "${v.id} ${v.year?.takeIf { it.isNotBlank() } ?: "-"} k${v.kind ?: "?"} a${v.languageNb ?: "?"}" + if (v.isEpisode) " ep" else ""

    /**
     * The same title under another entry, for one Cinemana answers with nothing: it still lists entries it no longer
     * has (Kristen Schaal's page names an entry of The Last Man on Earth that comes back empty, 24–25 Dec, while search
     * finds the show's other entry, which opens). Found as search finds it (the search page's own, shows and films:
     * a person's list may not say which a title is) by each name the person's page gave it, then picked by name, kind,
     * year and audio ([sameTitleElsewhere]). Null when there's none, or nothing to go by.
     */
    suspend fun standIn(id: String): Video? {
        standIns[id]?.let { known -> return runCatching { info(known) }.getOrNull() }
        if (id in noStandIn) return null
        val card = listed[id] ?: return null
        val tried = HashSet<String>()
        suspend fun open(targets: List<String>): Video? {
            for (t in targets) {
                if (!tried.add(t)) continue
                val opened = runCatching { info(t) }.getOrNull() ?: continue
                standIns[id] = opened.id
                return opened
            }
            return null
        }
        // an episode's own show first (no search needed when it's there)
        open(standInTargets(card, emptyList()))?.let { return it }
        val names = listOfNotNull(card.enTitle, card.arTitle).map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        val plainNames = names.map { com.cinematv.app.ui.components.plainForSearch(it) }.toSet()
        val sameName = LinkedHashMap<String, Video>()
        var answered = false
        for (name in names) {
            // the whole name; without its short words; its first three (Cinemana's search for shows didn't take a
            // short word: The Last Man on Earth wasn't found by its whole name, 25 Dec). Only the whole name is taken.
            val words = com.cinematv.app.ui.components.plainForSearch(name).split(' ').filter { it.isNotEmpty() }
            val asked = listOfNotNull(name, withoutShortWords(words), words.take(3).joinToString(" ").takeIf { words.size > 3 }).distinct()
            for (q in asked) {
                val found = runCatching { search(q) }.onSuccess { answered = true }.getOrNull().orEmpty()
                found.filter { v ->
                    com.cinematv.app.ui.components.plainForSearch(v.enTitle.orEmpty()) in plainNames ||
                        com.cinematv.app.ui.components.plainForSearch(v.arTitle.orEmpty()) in plainNames
                }.forEach { sameName[it.id] = it }
                open(standInTargets(card, sameTitleElsewhere(card, found).take(3)))?.let { return it }
            }
        }
        standInSeen[id] = sameName.values.take(6).joinToString(", ") { standInFacts(it) }.ifEmpty { "none of that name" }
        if (answered) noStandIn += id
        return null
    }

    /**
     * "More like this". Candidates come from four places — Shabakaty's own recommendations, the
     * same franchise, the same director, and top-rated titles in the same genres — then each one is
     * scored. A title must share at least one genre and be the same type (series with series,
     * movies with movies); sequels of the same franchise always qualify. Things already watched are
     * left out. Fewer than 3 good matches → empty (the row is hidden).
     */
    suspend fun similar(v: Video, limit: Int = 20): List<Video> {
        val showId = v.showId
        similarCache[showId]?.let { return it.take(limit) }
        val src = if (v.id == showId) v else runCatching { info(showId) }.getOrDefault(v)
        val result = withTimeoutOrNull(20_000) { buildSimilar(src) } ?: return emptyList()
        if (result.isNotEmpty()) similarCache[showId] = result
        return result.take(limit)
    }

    private suspend fun buildSimilar(src: Video): List<Video> = coroutineScope {
        val lvl = level()
        val srcId = src.showId
        val series = src.isSeries
        val type = if (series) "series" else "movies"
        val years = "1900," + (java.util.Calendar.getInstance().get(java.util.Calendar.YEAR) + 1)
        val srcGenres = src.genres.map { it.lowercase() }.toSet()
        val core = franchiseCore(src.title(false))

        val shabakaty = async {
            safe {
                net.cinemana.recommendations(Endpoints.RECOMMEND, RecommendationsRequest(srcId, src.enTitle.orEmpty())).recommendations.orEmpty()
            }
        }
        val franchise = async {
            if (core.length < 4) emptyList() else safe { api.search(core, null, type, years, 0, lvl) }
                .filter { franchiseCore(it.title(false)) == core }
        }
        val director = async {
            src.directors.mapNotNull { it.id }.take(2).flatMap { id -> safe { listOf(api.staff(id, lvl)) }.flatMap { it.items.orEmpty() } }
        }
        val byGenre = async {
            src.genreIds.take(2).map { g -> async { safe { api.search(null, null, type, years, 0, lvl, g) } } }.flatMap { it.await() }
        }
        val watched = async {
            val server = runCatching { watchedServer() }.getOrDefault(emptyList()).map { it.showId }
            val local = runCatching { stores.historyLog.first().keys }.getOrDefault(emptySet())
            (server + local).toHashSet()
        }

        val fromShabakaty = shabakaty.await().map { it.showId }.toHashSet()
        val fromFranchise = franchise.await().map { it.showId }.toHashSet()
        val fromDirector = director.await().map { it.showId }.toHashSet()
        val genreList = byGenre.await()
        val fromGenre = genreList.map { it.showId }.toHashSet()
        val seen = watched.await()

        val candidates = (franchise.await() + shabakaty.await() + director.await() + genreList)
            .filter { !it.nb.isNullOrBlank() && it.showId != srcId && it.id != srcId }
            .distinctBy { it.showId }
            .filter { it.showId !in seen && it.id !in seen }
            .take(60)

        // Candidates without genre information get their details (in parallel, cached, capped).
        val needInfo = candidates.filter { (it.genres.isEmpty() && it.showId !in fromGenre) || it.id != it.showId }.take(24)
        val filled = needInfo.map { c -> async { c.showId to runCatching { info(c.showId) }.getOrNull() } }
            .associate { it.await() }
        val full = candidates.map { c -> filled[c.showId] ?: c }.filter { it.id == it.showId }   // shows, not single episodes

        val srcYear = src.year?.toIntOrNull()
        val srcActors = src.cast.filter { it.role == "Actor" }.map { it.name.lowercase() }.toSet()
        val srcDirectors = src.directors.map { it.name.lowercase() }.toSet()

        full.mapNotNull { c ->
            val isFranchise = c.showId in fromFranchise
            val sameType = c.isSeries == series || (series && c.isEpisode)
            if (!isFranchise && !sameType) return@mapNotNull null
            val g = c.genres.map { it.lowercase() }.toSet()
            val shared = if (c.showId in fromGenre && g.isEmpty()) 1 else g.intersect(srcGenres).size
            if (!isFranchise && srcGenres.isNotEmpty() && shared == 0) return@mapNotNull null
            var score = 0.0
            if (srcGenres.isNotEmpty()) score += 4.0 * shared / srcGenres.size
            if (isFranchise) score += 6.0
            val sameDirector = c.showId in fromDirector || c.directors.any { it.name.lowercase() in srcDirectors }
            if (sameDirector) score += 2.0
            if (c.showId in fromShabakaty) score += 1.5
            score += (c.stars?.toDoubleOrNull() ?: 0.0) / 10.0 * 1.5
            val y = c.year?.toIntOrNull()
            if (srcYear != null && y != null) {
                val d = kotlin.math.abs(srcYear - y)
                score += when { d <= 5 -> 1.0; d <= 10 -> 0.5; d > 25 -> -1.0; else -> 0.0 }
            }
            val sharedActors = c.cast.count { it.role == "Actor" && it.name.lowercase() in srcActors }
            score += minOf(sharedActors * 0.5, 1.5)
            c to score
        }.sortedByDescending { it.second }.map { it.first }.let { if (it.size >= 3) it.take(20) else emptyList() }
    }

    /** "The Conjuring 2: …" → "conjuring". Only exact core matches count as the same franchise. */
    private fun franchiseCore(title: String): String {
        var t = title.lowercase().trim()
        t = t.substringBefore(':').substringBefore(" - ").trim()
        t = t.removePrefix("the ").trim()
        t = t.replace(PART_AT_END, "").trim()
        t = t.replace(NUMBER_AT_END, "").trim()
        return t
    }

    /** "Because you watched …" rows for Home: up to two recent titles with at least 3 good matches. */
    suspend fun becauseYouWatched(history: List<WatchedItem>): List<Pair<Video, List<Video>>> {
        val out = mutableListOf<Pair<Video, List<Video>>>()
        for (item in history.distinctBy { it.showId }.take(4)) {
            if (out.size >= 2) break
            val show = runCatching { info(item.showId) }.getOrNull() ?: continue
            val recs = runCatching { similar(show, 15) }.getOrDefault(emptyList())
            if (recs.size >= 3) out += show to recs
        }
        return out
    }

    // ---------------- new season / new episode alerts ----------------
    /** Called when the last available episode of a show has been watched (its [season] and [episode] number too). */
    suspend fun rememberFinishedShow(
        showId: String, title: String, image: String?, lastEpisodeId: String, count: Int,
        season: Int = 0, episode: Int = 0, owner: String = stores.ownerNow(),
    ) {
        stores.updateSeriesWatch(showId, owner) {
            SeriesWatch(showId, title, image, lastEpisodeId, count, checkedAt = System.currentTimeMillis(), lastSeason = season, lastEpisodeNo = episode)
        }
    }

    /** Checks finished shows (at most every 6 hours each) for episodes added since. */
    suspend fun checkNewEpisodes() {
        val now = System.currentTimeMillis()
        // for the account signed in now: what it finds is its own, also if another signs in meanwhile
        val owner = stores.ownerNow()
        runCatching { watchFollowedAndRecent(now, owner) }
        // the 12 checked longest ago first (until 1.64 the 12 checked most lately: with more than 12 finished shows,
        // the same 12 were checked every time and the others never again)
        val due = dueForCheck(stores.seriesWatchOf(owner).values, now)
        for (w in due) {
            val eps = safe { episodes(w.seriesId, force = true) }
            if (eps.isEmpty()) continue
            // (its last episode found by its id, else by its season and number: see afterCheck)
            stores.updateSeriesWatch(w.seriesId, owner) { cur -> cur?.let { afterCheck(it, eps, now) } }
        }
    }

    /**
     * Shows you follow (their bell) and shows you watched in the last 3 weeks are watched for new episodes too
     * (their episodes now are the starting point); dropped when no longer followed, or not watched for 2 months
     * (unless a new episode is waiting).
     */
    private suspend fun watchFollowedAndRecent(now: Long, owner: String) {
        val DAY = 24 * 3600_000L
        val watch = stores.seriesWatchOf(owner)
        // (the bells are the account signed in now's: another one's, or none, aren't asked of this one's alerts)
        val followed = subscribedShows.value.takeIf { owner != Owner.GUEST && subscribedFor == Owner.userOf(owner) }
        val lately = stores.progressOf(owner).values.mapNotNull { p -> p.seriesId?.let { it to p.updatedAt } }
            .groupBy({ it.first }, { it.second }).mapValues { (_, at) -> at.max() }
        // no longer followed / watched: let go
        for (w in watch.values) {
            if (w.newEpisodeId != null) continue
            val drop = when (w.reason) {
                "followed" -> followed != null && w.seriesId !in followed && now - (lately[w.seriesId] ?: 0L) > 21 * DAY
                "recent" -> now - (lately[w.seriesId] ?: 0L) > 60 * DAY && followed?.contains(w.seriesId) != true
                else -> false
            }
            if (drop) stores.updateSeriesWatch(w.seriesId, owner) { null }
        }
        val wanted = (followed.orEmpty().map { it to "followed" } +
            lately.filter { now - it.value < 21 * DAY }.keys.map { it to "recent" })
            .distinctBy { it.first }.filter { it.first !in watch }.take(6)
        for ((id, reason) in wanted) {
            val eps = safe { episodes(id) }
            if (eps.isEmpty()) continue
            val show = runCatching { info(id) }.getOrNull() ?: continue
            stores.updateSeriesWatch(id, owner) { cur ->
                cur ?: SeriesWatch(
                    id, show.enTitle ?: show.title(false), show.thumb, eps.last().id, eps.size, checkedAt = now, reason = reason,
                    lastSeason = eps.last().seasonNo, lastEpisodeNo = eps.last().episodeNo,
                )
            }
        }
    }

    /**
     * Once the new episode is played (or marked watched), the alert is cleared: found by the episode's id, or by its
     * [showId], [season] and [episode] number when given (its copy replaced since the alert came: see [announces]).
     */
    suspend fun clearNewEpisode(videoId: String, owner: String = stores.ownerNow(), showId: String? = null, season: Int = 0, episode: Int = 0) {
        stores.seriesWatchOf(owner).values.filter { it.announces(videoId, showId, season, episode) }
            .forEach { stores.updateSeriesWatch(it.seriesId, owner) { null } }
    }

    // ---------------- another account signed in (or none) ----------------
    @Volatile private var shownFor: String? = null

    /**
     * Whose things are on show changed (see [Stores.accounts]): what the app held in memory of the account before
     * (its Cinemana history, its bells) goes, and the new one's is fetched; Home and History read the new one's.
     */
    fun accountChanged(owner: String) {
        val before = shownFor
        shownFor = owner
        if (before == null || before == owner) return
        watchedList.value = null
        subscribedFor = null; subscribedAt = 0L; lastSubscriptions = null; subscribedShows.value = null
        historyVersion.value = System.currentTimeMillis()
        com.cinematv.app.CinemaApp.instance.appScope.launch {
            if (userId() != null) runCatching { watchedServer() }
            runCatching { flushOutbox() }
        }
    }
}

/** How many episode looks are kept between starts (see CinemanaRepository.readKeptLooks): Continue watching and more. */
private const val KEPT_LOOKS = 300

package com.cinematv.app.data.repo

import kotlinx.coroutines.sync.withLock
import com.cinematv.app.stopIfCancelled
import com.cinematv.app.attempt
import com.cinematv.app.data.model.*
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * What Cinemana has: a title's details and episodes, its files, Home's rows (and their copy shown at once on the next
 * start), the pages of a category or a row, the categories. Kept in memory a while. Uses nothing above it.
 */
class Catalog internal constructor(
    private val net: Network,
    private val stores: Stores,
    private val auth: AuthRepository,
    private val cacheDir: java.io.File?,
    private val keepDir: java.io.File?,
    private val gson: com.google.gson.Gson,
    private val backdropsOf: () -> Backdrops,
) {
    private val api get() = net.cinemana
    private val backdrops: Backdrops get() = backdropsOf()
    private suspend fun level() = stores.contentLevel()

    // Kept in memory while the app runs (a TV app can stay open for days): the most recently used only.
    private val infoCache = BoundedCache<String, Video>(400)

    /** Episodes per show, with when they were loaded (refreshed after a while so new episodes show up). */
    private val episodesCache = BoundedCache<String, Pair<Long, List<Video>>>(40)

    private val episodesMaxAge = 20 * 60_000L

    /** Items shown in each home row (a collection's page falls back on them if the server returns nothing). */
    private val rowItems = java.util.concurrent.ConcurrentHashMap<String, List<Video>>()

    suspend fun home(): List<Row> = coroutineScope {
        // The sign-in is renewed alongside, holding Home up 4 seconds at most: a slow account server never keeps
        // Home waiting (its rows don't need the sign-in, and a request refused for an old one is renewed and
        // asked again by itself).
        val renewing = com.cinematv.app.CinemaApp.instance.appScope.async { attempt { auth.ensureFresh() } }
        kotlinx.coroutines.withTimeoutOrNull(4_000) { renewing.await() }
        val s = stores.currentSettings()
        val banner = async { attempt { api.banner(s.parentalLevel) } }
        val groups = async { attempt { api.homeGroups(s.contentLang, s.parentalLevel).groups } }
        val recent = async { attempt { api.recentlyAdded(s.parentalLevel) } }
        val collections = async { attempt { api.collections(s.parentalLevel) } }
        val rows = mutableListOf<Row>()
        banner.await().getOrDefault(emptyList()).takeIf { it.isNotEmpty() }?.let { rows += Row("banner", "Featured", it, wide = true) }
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
        val recentItems = recent.await().getOrDefault(emptyList()).filter { !it.nb.isNullOrBlank() }.distinctBy { it.id }
        if (recentItems.isNotEmpty()) groupRows.add(minOf(2, groupRows.size), Row(HOME_NEW, HOME_NEW, recentItems, builtin = true))
        // (a collection may come without its titles: its page then asks for them)
        val franchises = collections.await().getOrDefault(emptyList()).filter { c ->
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
        // (fresh only if every part came: with one missing, the next window asks again)
        val whole = banner.await().isSuccess && recent.await().isSuccess && collections.await().isSuccess
        homeKept = HomeKept(homeKey(s), rows, if (whole) System.currentTimeMillis() else 0L)
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { saveHomeCache(homeKey(s), rows) }
        rows
    }

    private val rowListType = object : com.google.gson.reflect.TypeToken<List<Row>>() {}.type

    // (in the app's own files since 1.58: Android may clear the cache whenever the TV runs short of space)
    private fun homeFile(key: String) = keptFile(cacheDir, keepDir, "home_$key.json")

    private fun saveHomeCache(key: String, rows: List<Row>) {
        runCatching { homeFile(key)?.writeText(gson.toJson(rows)) }
    }

    /** The Home rows from last time (null if none / unreadable). Read away from the screen's own thread. */
    suspend fun cachedHome(): List<Row>? {
        val key = homeKey(stores.currentSettings())
        return homeReading.withLock {
            homeKept?.takeIf { it.key == key }?.rows
                ?: kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { readHome(key) }?.also { homeKept = HomeKept(key, it, 0L) }
        }
    }

    /**
     * Home's rows kept in memory while the app is (1.67): a window opened again has them at once. [key]: what they were
     * asked for (the language and the parental level; Home's rows are the same for every account). [at]: when Cinemana
     * sent them (0: read from the TV's copy).
     */
    private class HomeKept(val key: String, val rows: List<Row>, val at: Long)
    @Volatile private var homeKept: HomeKept? = null
    private val homeReading = kotlinx.coroutines.sync.Mutex()
    private fun homeKey(s: AppSettings) = s.contentLang + "_" + s.parentalLevel
    private fun keptNow(): HomeKept? = homeKept?.takeIf { k -> stores.settingsNow?.let { homeKey(it) } == k.key }

    /** Tests only: Home's rows as kept from a while ago ([at] 0) or just sent by Cinemana. */
    internal suspend fun seedHomeForTests(rows: List<Row>, at: Long = 0L) { homeKept = HomeKept(homeKey(stores.currentSettings()), rows, at) }

    /** Home's rows if they're in memory, for the settings as they are. */
    fun homeNow(): List<Row>? = keptNow()?.rows

    /** Cinemana sent Home's rows a few minutes ago: a window opened again doesn't ask for them. */
    fun homeIsFresh(now: Long = System.currentTimeMillis()): Boolean = keptNow()?.let { now - it.at in 0 until HOME_FRESH_MS } == true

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
            val full = listOrNone { api.collection(id, lvl).flatMap { it.content.orEmpty() } }.filter { !it.nb.isNullOrBlank() }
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
        return listOrNone { api.collection(listId, lvl).flatMap { it.content.orEmpty() } }.filter { !it.nb.isNullOrBlank() }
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

    /** The list, or none when it can't be had (a cancelled load stops instead of posting "empty": [attempt]). */
    private suspend inline fun <T> safe(block: () -> List<T>): List<T> = attempt(block).getOrDefault(emptyList())

    /**
     * Genres, biggest first (the server lists tiny niche tags before Action, Drama, …). Movies and Series share them, for
     * an hour. Throws when they can't be had (until 1.67 it gave none, and the page's genres stayed empty).
     */
    suspend fun categories(): List<Category> =
        genresKept?.takeIf { System.currentTimeMillis() - it.first in 0 until GENRES_FRESH_MS }?.second
            ?: one.run("genres", JOIN_MS) {
                genresKept?.takeIf { System.currentTimeMillis() - it.first in 0 until GENRES_FRESH_MS }?.second
                    ?: api.categories().sortedByDescending { c -> c.langs.sumOf { it.langFreq?.toLongOrNull() ?: 0L } }
                        .also { if (it.isNotEmpty()) genresKept = System.currentTimeMillis() to it }
            }
    @Volatile private var genresKept: Pair<Long, List<Category>>? = null

    /**
     * What's asked for by several at once is asked once (1.67, Stage D; a title's details until then, the only one): the
     * highlighted card's loading ahead, its page, the player and Continue watching want the same episodes, files and
     * details within a moment of each other. Who comes second waits for the first one's answer, [JOIN_MS] at most: then
     * it asks itself (the first one's connection may be stuck).
     */
    private val one = com.cinematv.app.OnePerKey()

    suspend fun info(id: String, force: Boolean = false): Video {
        if (!force) infoCache[id]?.let { return it }
        return one.run("i:$id", JOIN_MS) {
            infoCache[id]?.takeIf { !force } ?: api.videoInfo(id).also { infoCache[id] = it; backdrops.noteCast(it) }
        }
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
        val asked = System.currentTimeMillis()
        fun kept(now: Long) = episodesCache[rootId]?.takeIf { (at, _) -> at >= asked || (!force && now - at < episodesMaxAge) }?.second
        return kept(asked) ?: one.run("e:$rootId", JOIN_MS) { kept(System.currentTimeMillis()) ?: episodesNow(rootId) }
    }

    private suspend fun episodesNow(rootId: String): List<Video> {
        val cached = episodesCache[rootId]
        // no answer (a bad connection): the list from earlier as it was, if there is one (asked again next time)
        val first = try { loadEpisodes(rootId) } catch (e: Exception) {
            stopIfCancelled()
            return cached?.second ?: throw e
        }
        val known = maxOf(cached?.second?.size ?: 0, knownEpisodeCount(rootId))
        val list = if (first.size >= known) first else {
            kotlinx.coroutines.delay(3_000)
            val again = try { loadEpisodes(rootId) } catch (e: Exception) { stopIfCancelled(); null }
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
            attempt {
                val j = org.json.JSONObject(episodeCountFile()?.takeIf { it.exists() }?.readText() ?: return@attempt)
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
            attempt { episodeCountFile()?.writeText(org.json.JSONObject(copy as Map<*, *>).toString()) }
        }
    }

    /**
     * Other pictures of a title, from its full details: used when every picture a card was given
     * fails (some rows list addresses that don't exist, while the title's own page has a working one).
     */
    suspend fun picturesOf(id: String): List<String> = attempt { info(id) }.getOrNull()
        ?.let { listOfNotNull(it.imgMediumThumbObjUrl, it.imgObjUrl, it.imgThumbObjUrl) }
        ?.filter { it.isNotBlank() }.orEmpty()

    /** Streams for a video, best quality first (kept a short while: Play then starts without asking again). */
    suspend fun streams(id: String): List<TranscodedFile> =
        api.transcodedFiles(id).filter { !it.videoUrl.isNullOrBlank() }.sortedByDescending { it.height }
            .also { if (it.isNotEmpty()) streamsCache[id] = System.currentTimeMillis() to it }

    /**
     * The same, for who can start with files asked for a moment ago, or being asked for now (Play pressed while the title's
     * page gets them ready): never asked for twice, nor waited for long behind another's request.
     */
    suspend fun readyStreams(id: String): List<TranscodedFile> =
        freshStreams(id) ?: one.run("s:$id", PLAY_JOIN_MS) { freshStreams(id) ?: streams(id) }

    private val streamsCache = BoundedCache<String, Pair<Long, List<TranscodedFile>>>(20)

    /**
     * A title's files when they were asked for within [maxAgeMs] (its page got them ready while you looked
     * at it); null otherwise. Kept only briefly: their addresses don't last forever.
     */
    fun freshStreams(id: String, maxAgeMs: Long = 150_000L): List<TranscodedFile>? =
        streamsCache[id]?.takeIf { System.currentTimeMillis() - it.first < maxAgeMs }?.second

    /** The titles of which details or a row are held (search finds them at once). */
    internal fun knownTitles(): List<Video> = buildList {
        addAll(infoCache.values)
        rowItems.values.forEach(::addAll)
    }
}

/** How long Home's rows from Cinemana count as fresh for a window opened again (Home chosen in the side menu always asks). */
private const val HOME_FRESH_MS = 10 * 60_000L

/** How long genres are kept (Movies and Series show the same ones). */
private const val GENRES_FRESH_MS = 60 * 60_000L

/** How long one waits for the same thing asked for by another, before asking itself; and for a title's files, as Play does. */
private const val JOIN_MS = 4_000L
private const val PLAY_JOIN_MS = 1_500L

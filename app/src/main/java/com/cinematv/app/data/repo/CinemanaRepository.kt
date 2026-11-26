package com.cinematv.app.data.repo

import com.cinematv.app.data.model.*
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

data class Row(val id: String, val title: String, val items: List<Video>, val pageable: Boolean = false, val wide: Boolean = false)

class CinemanaRepository(
    private val net: Network,
    private val stores: Stores,
    private val auth: AuthRepository,
) {
    private val api get() = net.cinemana
    private suspend fun level() = stores.currentSettings().parentalLevel

    private val infoCache = HashMap<String, Video>()

    suspend fun home(): List<Row> = coroutineScope {
        auth.ensureFresh()
        val s = stores.currentSettings()
        val banner = async { runCatching { api.banner(s.parentalLevel) }.getOrDefault(emptyList()) }
        val groups = async { runCatching { api.homeGroups(s.contentLang, s.parentalLevel).groups }.getOrNull().orEmpty() }
        val rows = mutableListOf<Row>()
        banner.await().takeIf { it.isNotEmpty() }?.let { rows += Row("banner", "Featured", it, wide = true) }
        groups.await().forEach { g ->
            val items = g.content.orEmpty().filter { !it.nb.isNullOrBlank() }
            if (items.isNotEmpty()) rows += Row(g.groupsID.orEmpty(), g.title.orEmpty(), items, g.hasPagination == 1)
        }
        if (rows.isEmpty()) throw IllegalStateException("Couldn't load Cinemana. Check your connection (the service is only reachable from some networks).")
        rows
    }

    suspend fun groupPage(groupId: String, page: Int): List<Video> =
        api.groupPage(groupId, level(), "30", page)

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
    suspend fun browse(kind: String, category: String, page: Int, sort: SortOption = SortOption.ADDED): List<Video> = coroutineScope {
        val lvl = level()
        if (category.isBlank() || category == "0") {
            return@coroutineScope api.browse("", kind, "", "30", page.toString(), lvl, sort.server)
        }
        val year = java.util.Calendar.getInstance().get(java.util.Calendar.YEAR)
        val type = if (kind == "2") "series" else "movies"
        // AdvancedSearch can't sort on the server: when a sort is chosen, fetch 3 pages per step
        // and sort them here so each loaded block is in order.
        val span = if (sort == SortOption.ADDED) 1 else 3
        val searches = (0 until span).map { k ->
            async { safe { api.search(null, null, type, "1900,${year + 1}", page * span + k, lvl, category) } }
        }
        val listing = if (kind == "2") async { safe { api.browse(category, kind, "", "30", page.toString(), lvl, sort.server) } } else null
        val merged = (searches.flatMap { it.await() } + (listing?.await() ?: emptyList())).distinctBy { it.id }
        sort.local(merged)
    }

    /** Like runCatching, but lets coroutine cancellation through (so stale loads can't post "empty"). */
    private suspend fun <T> safe(block: suspend () -> List<T>): List<T> =
        try { block() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { emptyList() }

    /** Genres, biggest first (the server lists tiny niche tags before Action, Drama, …). */
    suspend fun categories(): List<Category> =
        runCatching { api.categories() }.getOrDefault(emptyList())
            .sortedByDescending { c -> c.langs.sumOf { it.langFreq?.toLongOrNull() ?: 0L } }

    /**
     * Runs the official AdvancedSearch for movies and series plus the title-search
     * endpoint in parallel, then merges: exact/starts-with title matches first.
     */
    /** type: "all" | "movies" | "series" */
    suspend fun search(query: String, type: String = "all"): List<Video> = coroutineScope {
        val lvl = level()
        val years = "1900," + (java.util.Calendar.getInstance().get(java.util.Calendar.YEAR) + 1)
        val movies = type != "series"
        val series = type != "movies"
        val calls = buildList {
            if (movies) {
                add(async { safe { api.search(query, null, "movies", years, 0, lvl) } })
                add(async { safe { api.titleSearch("1", query) } })
                add(async { safe { api.search(null, query, "movies", years, 0, lvl) } })   // by actor / director
            }
            if (series) {
                add(async { safe { api.search(query, null, "series", years, 0, lvl) } })
                add(async { safe { api.titleSearch("2", query) } })
            }
        }
        val all = calls.flatMap { it.await() }.filter { !it.nb.isNullOrBlank() }.distinctBy { it.id }
            .filter { v -> when (type) { "movies" -> !v.isSeries; "series" -> v.isSeries || v.episodeNo > 0; else -> true } }
        val q = query.trim().lowercase()
        fun score(v: Video): Int {
            val titles = listOf(v.title(false), v.title(true), v.enTitle.orEmpty(), v.arTitle.orEmpty()).map { it.lowercase() }
            return when {
                titles.any { it == q } -> 0
                titles.any { it.startsWith(q) } -> 1
                titles.any { it.contains(q) } -> 2
                else -> 3
            }
        }
        all.sortedBy { score(it) }
    }

    suspend fun info(id: String, force: Boolean = false): Video {
        if (!force) infoCache[id]?.let { return it }
        return api.videoInfo(id).also { infoCache[id] = it }
    }

    /** All episodes of a series, sorted by season / episode. */
    suspend fun episodes(rootId: String): List<Video> =
        api.seasons(rootId)
            .filter { !it.nb.isNullOrBlank() }
            .sortedWith(compareBy({ it.seasonNo }, { it.episodeNo }))

    /** Streams for a video, best quality first. */
    suspend fun streams(id: String): List<TranscodedFile> =
        api.transcodedFiles(id).filter { !it.videoUrl.isNullOrBlank() }.sortedByDescending { it.height }

    // ---------------- user lists (server side) ----------------
    private fun userId(): String? = stores.cachedSession?.userId?.takeIf { it.isNotBlank() }

    suspend fun userList(kind: UserListKind, maxPages: Int = 5): List<Video> {
        val uid = userId() ?: return emptyList()
        auth.ensureFresh()
        val out = LinkedHashMap<String, Video>()
        for (page in 0 until maxPages) {
            val items = safe { api.userList(page.toString(), uid, kind.code).data.orEmpty() }
            val before = out.size
            items.forEach { v -> v.nb?.let { out.putIfAbsent(it, v) } }
            if (items.isEmpty() || out.size == before) break
        }
        return out.values.toList()
    }

    suspend fun addTo(kind: UserListKind, videoId: String): Boolean {
        val uid = userId() ?: return false
        return runCatching { api.addToList(uid, videoId, kind.code); true }.getOrDefault(false)
    }

    suspend fun removeFrom(kind: UserListKind, videoId: String): Boolean {
        val uid = userId() ?: return false
        return runCatching { api.removeFromList(uid, videoId, kind.code); true }.getOrDefault(false)
    }

    suspend fun isInList(kind: UserListKind, videoId: String): Boolean =
        userList(kind, maxPages = 3).any { it.nb == videoId }
}

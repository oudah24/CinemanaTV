package com.cinematv.app.data.repo


import com.cinematv.app.attempt

import com.cinematv.app.data.model.*
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch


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



    /** TMDB's and TVmaze's answers, kept on the TV for a while (see [Network.lookupHttp]). */
    private val lookupHttp by lazy { net.lookupHttp(cacheDir) }

    /** Episode names and stills from TVmaze (see [EpisodeTitles]). */
    val episodeInfo by lazy { EpisodeTitles(lookupHttp, cacheDir) }

    /** What TMDB and TVmaze tell about titles, and the TV keeps: pictures, cards, languages, episodes (see [Backdrops]). */
    val backdrops: Backdrops by lazy { Backdrops(lookupHttp, cacheDir, episodeInfo, keepDir).also { b -> b.details = { id -> catalog.info(id) } } }

    /** Trailers: Cinemana's own, else YouTube's (found through TMDB, see [Trailers]). */
    val trailers by lazy { Trailers(backdrops, cacheDir) }

    /** Warm everything a show page needs while its card is highlighted. */
    suspend fun prefetchDetails(id: String, isSeries: Boolean) = coroutineScope {
        val v = async { attempt { catalog.info(id) }.getOrNull()?.also { if (isSeries) episodeInfo.warm(it) } }
        val eps = if (isSeries) async { attempt { catalog.episodes(id) } } else null
        val w = async { attempt { library.watchedServer() } }
        // sharp background pictures too, so the page opens with them
        val video = v.await()
        video?.let { launch { attempt { backdrops.backgrounds.forTitle(it, isSeries) } } }
        // and the episodes' lengths, where Cinemana gives none (the cards show them as the page opens)
        val list = eps?.await()?.getOrNull()
        if (video != null && list != null && list.any { it.durationSeconds <= 0 }) launch {
            attempt { backdrops.episodes.episodeMinutes(video, list.map { it.seasonNo }.toSet()) }
        }
        w.await()
    }




    @Volatile private var shownFor: String? = null

    /**
     * Whose things are on show changed (see [Stores.accounts]): what the app held in memory of the account before
     * (its Cinemana history, its bells) goes, and the new one's is fetched; Home and History read the new one's.
     */
    fun accountChanged(owner: String) {
        val before = shownFor
        shownFor = owner
        if (before == null || before == owner) return
        library.forgetAccount()
        subscriptions.forgetAccount()
        com.cinematv.app.CinemaApp.instance.appScope.launch {
            if (stores.signedInUserId() != null) attempt { library.watchedServer() }
            attempt { library.flushOutbox() }
        }
    }

    // The parts (each owns its state; arrows only downward: Library and Catalog use nothing above them).
    val library = Library(net, stores, auth, cacheDir, gson)
    val catalog: Catalog = Catalog(net, stores, auth, cacheDir, keepDir, gson) { backdrops }
    val recommendations = Recommendations(net, stores, catalog, library)
    val titleSearch = TitleSearch(net, stores, catalog, library, recommendations) { backdrops }
    val people = People(net, stores, catalog, titleSearch)
    val subscriptions = Subscriptions(net, stores, catalog)
    val episodeLooks = EpisodeLooks(keepDir, catalog, { backdrops }, { episodeInfo })
}

/** The content filter chosen in Settings (Cinemana's level: default, all, family, kids). */
internal suspend fun Stores.contentLevel(): String = currentSettings().parentalLevel

/** The account signed in now (Cinemana's user id), or none. */
internal fun Stores.signedInUserId(): String? = cachedSession?.userId?.takeIf { it.isNotBlank() }

/** A list, or none when it can't be had (a cancelled load stops instead of posting "none": [attempt]). */
internal suspend inline fun <T> listOrNone(block: () -> List<T>): List<T> = attempt(block).getOrDefault(emptyList())

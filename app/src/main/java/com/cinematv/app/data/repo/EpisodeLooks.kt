package com.cinematv.app.data.repo

import com.cinematv.app.attempt
import com.cinematv.app.data.model.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Continue watching's episode looks (each episode's still, names and length), kept in the app's files between starts
 * and checked again once a start; and a show's episode names and stills (Cinemana's, TVmaze's, TMDB's: [episodeExtras]).
 */
class EpisodeLooks internal constructor(
    private val keepDir: java.io.File?,
    private val catalog: Catalog,
    private val backdropsOf: () -> Backdrops,
    private val episodeInfoOf: () -> EpisodeTitles,
) {
    private val backdrops: Backdrops get() = backdropsOf()
    private val episodeInfo: EpisodeTitles get() = episodeInfoOf()

    /** Episode id -> its TVmaze still ("" = none), for Continue watching on Home. */
    private val stills = java.util.concurrent.ConcurrentHashMap<String, String>()

    private fun cachedStill(videoId: String): String? { readKeptLooks(); return stills[videoId]?.takeIf { it.isNotEmpty() } }

    /** Whether the episode's still is known (found or not): looked up this session, or kept from an earlier one. */
    fun stillKnown(videoId: String): Boolean { readKeptLooks(); return stills.containsKey(videoId) }

    /** Episode id -> its name for Continue watching ("" = none), per title language ("a:"/"e:" first). */
    private val episodeNames = java.util.concurrent.ConcurrentHashMap<String, String>()

    private fun nameKey(videoId: String, ar: Boolean) = (if (ar) "a:" else "e:") + videoId

    fun cachedEpisodeName(videoId: String, ar: Boolean): String? { readKeptLooks(); return episodeNames[nameKey(videoId, ar)]?.takeIf { it.isNotEmpty() } }

    /** Episode id -> its length in seconds for Continue watching (0 = not known). */
    private val episodeLengths = java.util.concurrent.ConcurrentHashMap<String, Long>()

    private fun cachedEpisodeLength(videoId: String): Long? { readKeptLooks(); return episodeLengths[videoId]?.takeIf { it > 0 } }

    /** What a Continue watching card shows of an episode: its still, name and length (null = not known). */
    data class EpisodeLook(val still: String?, val name: String?, val seconds: Long?)

    fun cachedEpisodeLook(videoId: String, ar: Boolean) = EpisodeLook(cachedStill(videoId), cachedEpisodeName(videoId, ar), cachedEpisodeLength(videoId))

    /**
     * The episode's own still, name and length (looked up once per show, then remembered): the name
     * Cinemana gives it, else TVmaze's; its length Cinemana's, else TMDB's — as on the show's page.
     * Worked out away from the screen's own thread (1.67): each of Continue watching's cards asks a few seconds after every
     * start, and a show's whole list is lined up and named for it. Until then that was done on the caller's: the screen's.
     */
    suspend fun episodeLook(showId: String, videoId: String, ar: Boolean): EpisodeLook = withContext(Dispatchers.Default) { lookNow(showId, videoId, ar) }

    private suspend fun lookNow(showId: String, videoId: String, ar: Boolean): EpisodeLook {
        readKeptLooks()
        val key = nameKey(videoId, ar)
        if (key in looksChecked && stills.containsKey(videoId) && episodeNames.containsKey(key) && episodeLengths.containsKey(videoId)) return cachedEpisodeLook(videoId, ar)
        val show = attempt { catalog.info(showId) }.getOrNull() ?: return cachedEpisodeLook(videoId, ar)
        episodeInfo.warm(show)
        val eps = attempt { catalog.episodes(showId) }.getOrNull().orEmpty()
        if (eps.isEmpty()) return cachedEpisodeLook(videoId, ar)
        // lengths: Cinemana's, else TMDB's (kept on the TV, so this is quick after the first time)
        if (!episodeLengths.containsKey(videoId)) {
            val tmdb = if (eps.any { it.durationSeconds <= 0 }) {
                (backdrops.episodes.cachedMinutes(show.id) ?: attempt { backdrops.episodes.episodeMinutes(show, eps.map { it.seasonNo }.toSet()) }.getOrNull())
                    ?.let { minutesById(eps, it) }.orEmpty()
            } else emptyMap()
            eps.forEach { e -> episodeLengths[e.id] = e.durationSeconds.takeIf { it > 0 } ?: tmdb[e.id]?.times(60L) ?: 0L }
        }
        // Nothing from TVmaze or TMDB (yet): Cinemana's own names for now, kept only once they have
        // answered (it's asked again next time, as the stills always were).
        val found = attempt { episodeExtras(show, eps) }.getOrNull()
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
     * or knows without pictures: TMDB is asked only then). Null when neither could answer. Away from the screen's thread.
     */
    suspend fun episodeExtras(show: Video, eps: List<Video>): EpisodeExtras? = withContext(Dispatchers.Default) { extrasNow(show, eps) }

    private suspend fun extrasNow(show: Video, eps: List<Video>): EpisodeExtras? {
        val mode = backdrops.episodes.episodeNames(show.id)
        val matcher = matcherFor(mode)
        val tv = attempt { episodeInfo.forShow(show, eps, matcher) }.getOrNull()
        val numbered = eps.count { it.episodeNo > 0 }
        val thin = tv == null || tv.images.size < numbered / 2 || tv.names.size < numbered / 2
        if (!thin) return tv.shownAs(mode)
        val tmdb = attempt { backdrops.episodes.episodes(show, eps.map { it.seasonNo }.toSet()) }.getOrNull()
        return withTmdb(tv, tmdb, eps, matcher).shownAs(mode)
    }

    /** The same, from what's already known (no waiting). */
    fun cachedEpisodeExtras(show: Video, eps: List<Video>): EpisodeExtras {
        val mode = backdrops.episodes.episodeNames(show.id)
        val matcher = matcherFor(mode)
        return withTmdb(episodeInfo.cached(show, eps, matcher), backdrops.episodes.cachedEpisodes(show.id), eps, matcher).shownAs(mode) ?: EpisodeExtras()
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
}

/** How many episode looks are kept between starts (see [EpisodeLooks.readKeptLooks]): Continue watching and more. */
private const val KEPT_LOOKS = 300

package com.cinematv.app.data.repo

import com.cinematv.app.stopIfCancelled
import com.cinematv.app.attempt
import com.cinematv.app.data.model.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * The account's library on Cinemana: My List, Favourites and the history (server lists, one live copy every screen
 * reads), changes made without internet waiting to be sent in order, one show's watched episodes, and the history
 * shown (Cinemana's and this TV's). Each account's apart (the session's user). Uses nothing above it.
 */
class Library internal constructor(
    private val net: Network,
    private val stores: Stores,
    private val auth: AuthRepository,
    private val cacheDir: java.io.File?,
    private val gson: com.google.gson.Gson,
) {
    private val api get() = net.cinemana

    // Server lists are kept for a few minutes so show pages don't re-download them every time.
    private data class Cached(val items: List<Video>, val at: Long, val pages: Int)

    private val listCache = java.util.concurrent.ConcurrentHashMap<String, Cached>()

    private val listLocks = java.util.concurrent.ConcurrentHashMap<String, Mutex>()

    /** Same as [userList] but reuses a recent copy (fresh = newer than [maxAgeMs]). */
    suspend fun userListCached(kind: UserListKind, maxPages: Int, maxAgeMs: Long = 3 * 60_000L): List<Video> {
        val uid = stores.signedInUserId() ?: return emptyList()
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

    private val liveLists = java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.flow.MutableStateFlow<List<Video>?>>()

    private val livePages = java.util.concurrent.ConcurrentHashMap<String, Int>()

    private fun live(kind: UserListKind, uid: String? = stores.signedInUserId()) = liveLists.getOrPut((uid ?: "-") + ":" + kind.code) { kotlinx.coroutines.flow.MutableStateFlow(null) }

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
        val uid = stores.signedInUserId() ?: return false
        val id = video.showId
        val flow = live(kind, uid)
        val before = flow.value
        // the list holds shows, not episodes: an episode is stored as its show until the list reloads
        val entry = if (video.id == id) video
            else video.copy(nb = id, rootSeries = null, season = null, episodeNummer = null, kind = "2")
        before?.let { cur -> flow.value = if (add) listOf(entry) + cur.filter { it.id != id } else cur.filter { it.id != id } }
        val change = PendingChange(
            PendingChange.LIST, id, kind.code, add, uid, System.currentTimeMillis(),
            video = if (add) attempt { gson.toJson(entry) }.getOrNull() else null,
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

    private enum class Sent { OK, DROP, LATER, OFFLINE, NOT_NOW }

    /**
     * Sends one kept change: OK; refused for good (DROP); Cinemana had trouble with it (LATER); no internet
     * (OFFLINE); or another account is signed in now (NOT_NOW: it waits for its own account, never sent with
     * another's sign-in; see [AccountChanged]).
     */
    private suspend fun send(c: PendingChange): Sent = if (stores.signedInUserId() != c.user) Sent.NOT_NOW else try {
        when (c.what) {
            PendingChange.WATCHED -> api.addToList(c.user, c.videoId, UserListKind.WATCHED.code)
            PendingChange.LIST -> if (c.add) api.addToList(c.user, c.videoId, c.list) else api.removeFromList(c.user, c.videoId, c.list)
            else -> Unit
        }
        Sent.OK
    } catch (e: AccountChanged) { Sent.NOT_NOW
    } catch (e: retrofit2.HttpException) {
        val code = e.code()
        if (code in 400..499 && code != 401 && code != 408 && code != 429) Sent.DROP else Sent.LATER
    } catch (e: Exception) { stopIfCancelled(); Sent.OFFLINE }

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
                val uid = stores.signedInUserId() ?: return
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
        val pending = attempt { stores.outbox(Owner.of(uid)) }.getOrDefault(emptyList())
            .filter { it.user == uid && it.what == PendingChange.LIST && it.list == kind.code }
        if (pending.isEmpty()) return list
        var out = list
        for (c in pending) {
            if (!c.add) { out = out.filter { it.id != c.videoId }; continue }
            val v = c.video?.let { attempt { gson.fromJson(it, Video::class.java) }.getOrNull() } ?: continue
            out = listOf(v) + out.filter { it.id != c.videoId }
        }
        return out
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
        val uid = stores.signedInUserId() ?: return emptyList()
        val key = uid + ":" + UserListKind.WATCHED.code
        listCache[key]?.let { c ->
            if (watchedList.value == null) watchedList.value = c.items
            if (watchedRefreshing || System.currentTimeMillis() - c.at < 3 * 60_000L) return c.items
            refreshWatched(uid)                      // stale: show it, refresh behind the scenes
            return c.items
        }
        // (hundreds of titles: read away from the caller's thread, which is the screen's for a title's page, History and
        // the player's episode list, and read once; until 1.67 it held the screen up after each episode watched)
        val disk = reading.run(key) {
            listCache[key]?.items ?: withContext(Dispatchers.IO) {
                attempt { watchedFile(uid)?.takeIf { it.exists() }?.let { gson.fromJson<List<Video>>(it.readText(), historyListType) } }.getOrNull()
            }?.also { if (it.isNotEmpty()) listCache[key] = Cached(it, 0L, 25) }
        }
        if (!disk.isNullOrEmpty()) {
            if (stores.signedInUserId() == uid) watchedList.value = disk
            refreshWatched(uid)
            return disk
        }
        return userListCached(UserListKind.WATCHED, 25).also { list ->
            if (stores.signedInUserId() == uid) watchedList.value = list
            withContext(Dispatchers.IO) { attempt { watchedFile(uid)?.writeText(gson.toJson(list)) } }
        }
    }
    private val reading = com.cinematv.app.OnePerKey()

    /** Each account's [WatchedMark], kept beside its copy of the history. */
    private val marks = object {
        private fun file(uid: String) = cacheDir?.resolve("watched_$uid.mark")
        fun of(uid: String): WatchedMark? = runCatching { file(uid)?.takeIf { it.exists() }?.let { gson.fromJson(it.readText(), WatchedMark::class.java) } }.getOrNull()
        fun put(uid: String, mark: WatchedMark?) { runCatching { file(uid)?.let { f -> if (mark == null) f.delete() else f.writeText(gson.toJson(mark)) } } }
    }

    /** The ids on one page of the history (an error is thrown: nothing is concluded from it). */
    private suspend fun watchedPage(uid: String, page: Int): List<String> {
        if (page == 0) auth.ensureFresh()
        return api.userList(page.toString(), uid, UserListKind.WATCHED.code).data.orEmpty().mapNotNull { it.nb }
    }

    private fun refreshWatched(uid: String) {
        if (watchedRefreshing) return
        watchedRefreshing = true
        com.cinematv.app.CinemaApp.instance.appScope.launch {
            try {
                // nothing watched since, here or on another device: the copy shown is still right
                if (marks.of(uid)?.still(System.currentTimeMillis()) { page -> watchedPage(uid, page) } == true) {
                    listCache.computeIfPresent(uid + ":" + UserListKind.WATCHED.code) { _, c -> c.copy(at = System.currentTimeMillis()) }
                    return@launch
                }
                val pages = ArrayList<List<String>>()
                var fresh = userList(UserListKind.WATCHED, 25, pages, behind = true)
                // Shorter than the copy shown (not through this TV: its own changes start the list afresh):
                // Cinemana sometimes sends part of it. Asked again in a few seconds; a shorter list is only
                // believed when it comes twice, and the copy shown stays meanwhile.
                val shown = listCache[uid + ":" + UserListKind.WATCHED.code]?.items
                if (shown != null && fresh.size < shown.size) {
                    kotlinx.coroutines.delay(3_000)
                    pages.clear()
                    fresh = userList(UserListKind.WATCHED, 25, pages, behind = true)
                }
                if (fresh.isNotEmpty()) {
                    listCache[uid + ":" + UserListKind.WATCHED.code] = Cached(fresh, System.currentTimeMillis(), 25)
                    // (the mark goes first and comes back last: never one of a list that wasn't kept)
                    marks.put(uid, null)
                    attempt { watchedFile(uid)?.writeText(gson.toJson(fresh)) }.onSuccess { marks.put(uid, WatchedMark.of(pages, System.currentTimeMillis())) }
                    // (an answer for the account before, when another signed in meanwhile, is only kept for it)
                    if (stores.signedInUserId() == uid) {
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

    /** (account + show) -> when asked, the episodes watched: each account's apart. */
    private val showWatched = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, Set<String>>>()

    private fun showKey(showId: String) = (stores.signedInUserId() ?: "-") + "|" + showId

    /**
     * The episodes of [showId] this account watched, as Cinemana knows them (the official app's
     * show page asks the same). Complete even for a long history that the History list doesn't reach.
     * Kept for 2 minutes; the last known answer when Cinemana can't be asked; empty when signed out.
     */
    suspend fun watchedInShow(showId: String): Set<String> {
        val uid = stores.signedInUserId()
        if (uid == null || showId.isBlank()) return emptySet()
        val key = showKey(showId)
        val now = System.currentTimeMillis()
        val before = showWatched[key]
        before?.let { (at, ids) -> if (now - at < 2 * 60_000L) return ids }
        suspend fun ask(): Set<String>? = try {
            api.watchedEpisodes(showId).filter { it.isNotBlank() }.toSet()
        } catch (e: Exception) { stopIfCancelled(); null }
        var ids = ask() ?: return before?.second.orEmpty()
        // Fewer than before (and not through this TV: its own changes start the list afresh): Cinemana sometimes
        // sends part of it. Asked again in a few seconds; the second answer is kept (the fuller one meanwhile).
        if (before != null && !ids.containsAll(before.second)) {
            kotlinx.coroutines.delay(3_000)
            ids = ask() ?: (before.second + ids)
        }
        if (stores.signedInUserId() != uid) return emptySet()          // signed out or another account meanwhile: not theirs
        showWatched[key] = System.currentTimeMillis() to ids
        return ids
    }

    /** [watchedInShow] as last fetched (empty when not asked yet). */
    fun cachedWatchedInShow(showId: String): Set<String> = showWatched[showKey(showId)]?.second.orEmpty()

    /** After this TV logs an episode as watched: the show's list is asked again next time. */
    private fun forgetShowWatched() = showWatched.clear()

    fun cachedList(kind: UserListKind): List<Video>? =
        (if (kind != UserListKind.WATCHED) live(kind).value else null) ?: stores.signedInUserId()?.let { listCache[it + ":" + kind.code]?.items }

    private fun invalidate(kind: UserListKind) { stores.signedInUserId()?.let { listCache.remove(it + ":" + kind.code) } }

    /** [read]: the ids of each page read, in order (for [WatchedMark]). [behind]: no one waits for it ([Behind]). */
    suspend fun userList(kind: UserListKind, maxPages: Int = 5, read: MutableList<List<String>>? = null, behind: Boolean = false): List<Video> {
        val uid = stores.signedInUserId() ?: return emptyList()
        auth.ensureFresh()
        val out = LinkedHashMap<String, Video>()
        suspend fun ask(pg: Int) = listOrNone { api.userList(pg.toString(), uid, kind.code).data.orEmpty() }
        // Pages are requested a few at a time instead of one after another (much faster for History).
        var page = 0
        val batch = 5
        while (page < maxPages) {
            val pages = (page until minOf(page + batch, maxPages)).toList()
            val results = coroutineScope {
                pages.map { pg -> async { if (behind) Behind.ask { ask(pg) } else ask(pg) } }.map { it.await() }
            }
            read?.addAll(results.map { p -> p.mapNotNull { it.nb } })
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

    /**
     * Everything watched, newest first. Items played on this TV are ordered by when they were
     * played here; the rest follow in the server's order. Works even if the server log failed.
     */
    suspend fun watchHistory(): List<WatchedItem> {
        val server = if (stores.signedInUserId() != null) watchedServer() else emptyList()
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

    /** The titles the lists hold (search finds them at once). */
    internal fun knownTitles(): List<Video> = buildList {
        liveLists.values.forEach { f -> f.value?.let(::addAll) }
        listCache.values.forEach { c -> addAll(c.items) }
    }

    /** Another account shown: what was held of the last one's history goes (fetched again for the new one). */
    internal fun forgetAccount() {
        watchedList.value = null
        historyVersion.value = System.currentTimeMillis()
    }
}

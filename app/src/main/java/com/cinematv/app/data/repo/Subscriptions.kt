package com.cinematv.app.data.repo

import com.cinematv.app.stopIfCancelled
import com.cinematv.app.attempt
import com.cinematv.app.data.model.*
import kotlinx.coroutines.flow.first

/**
 * Subscribed shows (Cinemana's new-episode announcements, as in the official app) and the alerts this TV raises for a new
 * season or episode of a show followed or watched lately.
 */
class Subscriptions internal constructor(
    private val net: Network,
    private val stores: Stores,
    private val catalog: Catalog,
) {
    private val api get() = net.cinemana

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
        subscriptionsOf(stores.signedInUserId() ?: return null)
        val now = System.currentTimeMillis()
        subscribedShows.value?.let { if (now - subscribedAt < 3 * 60_000L) return it }
        val uid = subscribedFor
        return try {
            api.subscriptions().mapNotNull { it.showId.takeIf { id -> id.isNotBlank() } }.toSet()
                .also { if (subscribedFor == uid && stores.signedInUserId() == uid) { subscribedShows.value = it; subscribedAt = now } }
                .takeIf { subscribedFor == uid && stores.signedInUserId() == uid } ?: subscribedShows.value
        } catch (e: Exception) { stopIfCancelled(); subscribedShows.value }
    }

    /**
     * The subscribed series themselves (titles, pictures), asked fresh from Cinemana: the list in
     * Settings → Subscriptions. Also refreshes [subscribedShows]. Throws when Cinemana can't be asked.
     */
    suspend fun subscriptionList(): List<Video> {
        val uid = stores.signedInUserId() ?: return emptyList()
        subscriptionsOf(uid)
        val list = api.subscriptions().filter { it.showId.isNotBlank() }.distinctBy { it.showId }
        if (stores.signedInUserId() != uid) throw AccountChanged()      // (signed out or another account meanwhile)
        subscribedShows.value = list.map { it.showId }.toSet()
        subscribedAt = System.currentTimeMillis()
        lastSubscriptions = list
        return list
    }



    @Volatile private var lastSubscriptions: List<Video>? = null

    /** The list as Cinemana last gave it to this account (shown at once while a fresh copy is asked for). */
    fun cachedSubscriptions(): List<Video>? = lastSubscriptions?.takeIf { subscribedFor != null && subscribedFor == stores.signedInUserId() }

    /** Subscribes to (or leaves) a series. Shown everywhere at once, undone (false) if Cinemana refuses. */
    suspend fun setSubscribed(showId: String, on: Boolean): Boolean {
        val uid = stores.signedInUserId() ?: return false
        subscriptionsOf(uid)
        val before = subscribedShows.value
        subscribedShows.value = (before.orEmpty() - showId) + (if (on) setOf(showId) else emptySet())
        val ok = try {
            if (on) api.subscribe(uid, showId) else api.unsubscribe(uid, showId); true
        } catch (e: Exception) { stopIfCancelled(); false }
        if (!ok && subscribedFor == uid) subscribedShows.value = before
        return ok
    }

    /** Called when the last available episode of a show has been watched (its [season] and [episode] number too). */
    suspend fun rememberFinishedShow(
        showId: String, title: String, image: String?, lastEpisodeId: String, count: Int,
        season: Int = 0, episode: Int = 0, owner: String = stores.ownerNow(),
    ) {
        stores.updateSeriesWatch(showId, owner) {
            SeriesWatch(showId, title, image, lastEpisodeId, count, checkedAt = System.currentTimeMillis(), lastSeason = season, lastEpisodeNo = episode)
        }
    }

    /**
     * Checks finished shows (at most every 6 hours each) for episodes added since. Home asks for it each time it loads:
     * one check at a time for an account (until 1.67 a second one began beside the first and asked for the same shows).
     */
    suspend fun checkNewEpisodes() {
        // for the account signed in now: what it finds is its own, also if another signs in meanwhile
        val owner = stores.ownerNow()
        if (!checking.add(owner)) return
        try { check(owner) } finally { checking.remove(owner) }
    }
    private val checking: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    private suspend fun check(owner: String) {
        val now = System.currentTimeMillis()
        attempt { watchFollowedAndRecent(now, owner) }
        // the 12 checked longest ago first (until 1.64 the 12 checked most lately: with more than 12 finished shows,
        // the same 12 were checked every time and the others never again)
        val due = dueForCheck(stores.seriesWatchOf(owner).values, now)
        for (w in due) {
            val eps = listOrNone { catalog.episodes(w.seriesId, force = true) }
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
            val eps = listOrNone { catalog.episodes(id) }
            if (eps.isEmpty()) continue
            val show = attempt { catalog.info(id) }.getOrNull() ?: continue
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

    /** Another account shown: what was held of the last one's subscriptions goes. */
    internal fun forgetAccount() {
        subscribedFor = null; subscribedAt = 0L; lastSubscriptions = null; subscribedShows.value = null
    }
}

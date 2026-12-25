package com.cinematv.app.data.repo

import com.cinematv.app.attempt

/**
 * Whose saved things they are: an account's ("u:" and its Shabakaty user id) or this TV's when no one is signed in
 * ([GUEST]). Until 1.64 everything below was one pool for the whole TV: a second account signing in saw the first
 * one's places, history and alerts, and the first one's came back changed.
 */
object Owner {
    const val GUEST = "guest"

    fun of(userId: String?): String = userId?.trim()?.takeIf { it.isNotEmpty() }?.let { "u:$it" } ?: GUEST

    /** The account's user id ([of] backwards); null for the guest. */
    fun userOf(owner: String): String? = if (owner.startsWith("u:")) owner.substring(2).takeIf { it.isNotEmpty() } else null
}

/**
 * One account's own things on this TV (or the guest's). The TV's own things (settings, per-show player choices, its
 * id) stay with the TV, whoever is signed in: see [Stores].
 *
 * [unclaimed]: the guest only: what this TV kept before 1.64 that can't be told whose it is (several accounts had
 * used the TV, or none could be named). It shows while no one is signed in, as it did; an account adds it to its own
 * only when asked to (Settings → Account), so nothing goes to the wrong account by a guess.
 */
data class AccountData(
    val progress: Map<String, ProgressEntry> = emptyMap(),
    val historyLog: Map<String, Long> = emptyMap(),           // video id -> last played on this TV
    val seriesWatch: Map<String, SeriesWatch> = emptyMap(),   // new episode / new season alerts
    val recentHidden: Map<String, Long> = emptyMap(),         // titles taken off Home's Recently watched
    val searches: List<String> = emptyList(),                 // recent searches, newest first
    val outbox: List<PendingChange> = emptyList(),            // changes for Cinemana not sent yet, oldest first
    val unclaimed: Unclaimed? = null,
    /**
     * This owner's part of what the TV kept before 1.64 is in here (taken in once, in the same write as the part
     * itself: [AccountStore.takeIn]). A move from the settings file cut short and done again skips it: what moved on
     * since (Settings → Account's "Earlier viewing") is never offered again.
     */
    val movedIn: Boolean = false,
)

/** Which of the guest's things came from before 1.64 and aren't anyone's yet (see [AccountData.unclaimed]). */
data class Unclaimed(
    val progress: Set<String> = emptySet(),
    val historyLog: Set<String> = emptySet(),
    val seriesWatch: Set<String> = emptySet(),
    val recentHidden: Set<String> = emptySet(),
    val searches: List<String> = emptyList(),
    /** On their way to this account (asked for in Settings → Account; see [AccountStore.moveUnclaimed]): offered to no one else. */
    val movingTo: String? = null,
) {
    val isEmpty: Boolean get() = progress.isEmpty() && historyLog.isEmpty() && seriesWatch.isEmpty() && recentHidden.isEmpty() && searches.isEmpty()

    /** How many titles it holds (what Settings → Account says). */
    val titles: Int get() = (progress + historyLog).size
}

/** How much of each is kept per account (the oldest go first; see [pruneProgress] for the places). */
internal object Keep {
    const val PROGRESS = 1_000
    const val HISTORY_LOG = 500
    const val RECENT_HIDDEN = 300
    const val SEARCHES = 8
    /**
     * Changes waiting for Cinemana: until 1.64's last review 400, so marking a show of more episodes as watched let
     * its first ones go before they were even sent (the whole list is kept first, then sent). 2,000 covers the longest
     * shows; about 130 bytes each, and the list is long only while Cinemana can't be reached or it's being sent.
     */
    const val OUTBOX = 2_000
    const val SERIES_WATCH = 300
}

/**
 * The places kept when there are more than [cap] (until 1.64 the 300 newest of everything, so a long binge pushed
 * out a film paused weeks before, and "not watched" marks went with the oldest): first to go are titles only
 * glanced at (under half a minute, nothing to resume or mark), then finished ones (Cinemana's history knows them
 * too), oldest first; places to resume, "up next" and "not watched" marks go last.
 */
internal fun pruneProgress(map: Map<String, ProgressEntry>, cap: Int = Keep.PROGRESS): Map<String, ProgressEntry> {
    if (map.size <= cap) return map
    fun rank(e: ProgressEntry) = when {
        e.isGlance -> 0
        e.isFinished -> 1
        else -> 2
    }
    return map.values.sortedWith(compareByDescending<ProgressEntry> { rank(it) }.thenByDescending { it.updatedAt })
        .take(cap).associateBy { it.videoId }
}

/** The newest [cap] of a log (id -> when). */
internal fun Map<String, Long>.newest(cap: Int): Map<String, Long> =
    if (size <= cap) this else entries.sortedByDescending { it.value }.take(cap).associate { it.key to it.value }

/**
 * The shows watched for new episodes, at most [cap]: those with a new episode waiting are kept, then the ones checked
 * most lately (a show finished years ago and never back goes first).
 */
internal fun pruneSeriesWatch(map: Map<String, SeriesWatch>, cap: Int = Keep.SERIES_WATCH): Map<String, SeriesWatch> {
    if (map.size <= cap) return map
    return map.values.sortedWith(compareByDescending<SeriesWatch> { it.newEpisodeId != null }.thenByDescending { it.checkedAt })
        .take(cap).associateBy { it.seriesId }
}

/** [AccountData] with each part held to its size. */
internal fun AccountData.pruned(): AccountData = copy(
    progress = pruneProgress(progress),
    seriesWatch = pruneSeriesWatch(seriesWatch),
    historyLog = historyLog.newest(Keep.HISTORY_LOG),
    recentHidden = recentHidden.newest(Keep.RECENT_HIDDEN),
    searches = searches.take(Keep.SEARCHES),
    outbox = if (outbox.size <= Keep.OUTBOX) outbox else outbox.sortedBy { it.at }.takeLast(Keep.OUTBOX),
)

/** What this TV kept before 1.64, all in one pool (read from the settings file, where it was). */
data class LegacyData(
    val progress: Map<String, ProgressEntry> = emptyMap(),
    val historyLog: Map<String, Long> = emptyMap(),
    val seriesWatch: Map<String, SeriesWatch> = emptyMap(),
    val recentHidden: Map<String, Long> = emptyMap(),
    val searches: List<String> = emptyList(),
    val outbox: List<PendingChange> = emptyList(),
) {
    val isEmpty: Boolean get() =
        progress.isEmpty() && historyLog.isEmpty() && seriesWatch.isEmpty() && recentHidden.isEmpty() && searches.isEmpty() && outbox.isEmpty()
}

/**
 * Who gets this TV's things from before 1.64 ([LegacyData]), as each owner's [AccountData]:
 *  - changes waiting for Cinemana each name their account: each goes to it;
 *  - the rest (places, history, alerts, hidden titles, searches) were one pool. When exactly one account is known
 *    to have used this TV ([accounts]: the one signed in, those named by waiting changes or by a saved copy of their
 *    history), it was that account's: it gets them. Otherwise (none known, or several) they can't be told apart:
 *    they stay with the TV ([Owner.GUEST]), marked [Unclaimed], shown while no one is signed in, as before.
 *
 * Places saved by "Mark as not watched" (at exactly 0:00) are told apart from a title merely opened: before 1.64
 * nothing said so.
 */
internal fun splitLegacy(legacy: LegacyData, accounts: Set<String>): Map<String, AccountData> = splitLegacyTo(legacy, poolOwnerOf(accounts))

/** Whose this TV's pool from before 1.64 is, from the accounts known to have used it (see [splitLegacy]). */
internal fun poolOwnerOf(accounts: Set<String>): String {
    val known = accounts.filter { it.isNotBlank() }.toSet()
    return if (known.size == 1) Owner.of(known.first()) else Owner.GUEST
}

/**
 * Whose the pool is when moving it: as decided the first time ([recorded], kept in the settings file before any file
 * takes it), else from what the TV knows now ([seen]). A move cut short and done again at the next start gives it to
 * the same owner, whatever the TV knows by then (its cache, where a second account shows, may have been emptied).
 */
internal fun poolOwner(recorded: String?, seen: () -> Set<String>): String = recorded ?: poolOwnerOf(seen())

/** [splitLegacy], the pool going to [owner]. */
internal fun splitLegacyTo(legacy: LegacyData, owner: String): Map<String, AccountData> {
    val out = HashMap<String, AccountData>()
    for ((user, changes) in legacy.outbox.filter { it.user.isNotBlank() }.groupBy { it.user }) {
        val o = Owner.of(user)
        out[o] = (out[o] ?: AccountData()).copy(outbox = changes.sortedBy { it.at })
    }
    val progress = legacy.progress.mapValues { (_, e) -> e.markedIfLegacyMark() }
    val pool = AccountData(
        progress = progress, historyLog = legacy.historyLog, seriesWatch = legacy.seriesWatch,
        recentHidden = legacy.recentHidden, searches = legacy.searches,
    )
    val hasPool = progress.isNotEmpty() || legacy.historyLog.isNotEmpty() || legacy.seriesWatch.isNotEmpty() ||
        legacy.recentHidden.isNotEmpty() || legacy.searches.isNotEmpty()
    if (hasPool) {
        val cur = out[owner] ?: AccountData()
        out[owner] = pool.copy(
            outbox = cur.outbox,
            unclaimed = if (owner != Owner.GUEST) null else Unclaimed(
                progress = progress.keys, historyLog = legacy.historyLog.keys, seriesWatch = legacy.seriesWatch.keys,
                recentHidden = legacy.recentHidden.keys, searches = legacy.searches,
            ).takeUnless { it.isEmpty },
        )
    }
    return out.mapValues { it.value.pruned() }
}

/** A place saved before 1.64 at exactly 0:00 with its length known: "Mark as not watched" (the player never saves 0:00 there). */
private fun ProgressEntry.markedIfLegacyMark(): ProgressEntry =
    if (!upNext && durationMs > 0 && positionMs == 0L && !unwatched) copy(unwatched = true) else this

/**
 * The guest's things from before 1.64 ([AccountData.unclaimed]) added to [account]'s own, when someone signed in says
 * they're theirs (Settings → Account). Their own wins where both have something (a place saved since, a log entry
 * newer); what's added leaves the guest's.
 *
 * @return the account's data and the guest's after the move.
 */
internal fun claimUnclaimed(guest: AccountData, account: AccountData): Pair<AccountData, AccountData> {
    val u = guest.unclaimed ?: return account to guest
    val movedProgress = guest.progress.filterKeys { it in u.progress }
    val progress = account.progress.toMutableMap()
    for ((id, e) in movedProgress) if (id !in progress) progress[id] = e
    val log = account.historyLog.toMutableMap()
    for (id in u.historyLog) guest.historyLog[id]?.let { t -> log[id] = maxOf(log[id] ?: 0L, t) }
    val watch = account.seriesWatch.toMutableMap()
    for (id in u.seriesWatch) guest.seriesWatch[id]?.let { w -> watch.putIfAbsent(id, w) }
    val hidden = account.recentHidden.toMutableMap()
    for (id in u.recentHidden) guest.recentHidden[id]?.let { t -> hidden[id] = maxOf(hidden[id] ?: 0L, t) }
    val searches = (account.searches + u.searches.filter { s -> account.searches.none { it.equals(s, true) } })
    val newAccount = account.copy(progress = progress, historyLog = log, seriesWatch = watch, recentHidden = hidden, searches = searches).pruned()
    val newGuest = guest.copy(
        progress = guest.progress - u.progress,
        historyLog = guest.historyLog - u.historyLog,
        seriesWatch = guest.seriesWatch - u.seriesWatch,
        recentHidden = guest.recentHidden - u.recentHidden,
        searches = guest.searches.filterNot { it in u.searches },
        unclaimed = null,
    )
    return newAccount to newGuest
}

/**
 * [unclaimed] once the guest has changed something of it since: that something is the guest's own now (no longer
 * offered to an account).
 */
internal fun Unclaimed.without(progress: Set<String> = emptySet(), historyLog: Set<String> = emptySet(), seriesWatch: Set<String> = emptySet(),
                               recentHidden: Set<String> = emptySet(), searchesChanged: Boolean = false): Unclaimed? =
    copy(
        progress = this.progress - progress, historyLog = this.historyLog - historyLog, seriesWatch = this.seriesWatch - seriesWatch,
        recentHidden = this.recentHidden - recentHidden, searches = if (searchesChanged) emptyList() else searches,
    ).takeUnless { it.isEmpty }

/**
 * [moved] (this TV's things from before 1.64, see [splitLegacy]) added to what [existing] already holds (a move that
 * was cut short and is done again): what's there already wins.
 */
internal fun combineMoved(existing: AccountData, moved: AccountData): AccountData = AccountData(
    progress = moved.progress + existing.progress,
    historyLog = (moved.historyLog.keys + existing.historyLog.keys).associateWith { maxOf(moved.historyLog[it] ?: 0L, existing.historyLog[it] ?: 0L) },
    seriesWatch = moved.seriesWatch + existing.seriesWatch,
    recentHidden = (moved.recentHidden.keys + existing.recentHidden.keys).associateWith { maxOf(moved.recentHidden[it] ?: 0L, existing.recentHidden[it] ?: 0L) },
    searches = (existing.searches + moved.searches.filter { s -> existing.searches.none { it.equals(s, true) } }),
    outbox = (existing.outbox + moved.outbox.filter { m -> existing.outbox.none { it.sameAs(m) } }).sortedBy { it.at },
    unclaimed = listOfNotNull(existing.unclaimed, moved.unclaimed).takeIf { it.isNotEmpty() }?.reduce { a, b ->
        Unclaimed(
            a.progress + b.progress, a.historyLog + b.historyLog, a.seriesWatch + b.seriesWatch, a.recentHidden + b.recentHidden,
            (a.searches + b.searches).distinct(), movingTo = a.movingTo ?: b.movingTo,
        )
    },
    movedIn = existing.movedIn || moved.movedIn,
).pruned()

/**
 * The finished shows to check now for new episodes: not checked for 6 hours, the longest ago first, 12 at most (until
 * 1.64 the 12 checked most lately: with more than 12 finished shows, the same 12 were checked each time).
 */
internal fun dueForCheck(all: Collection<SeriesWatch>, now: Long): List<SeriesWatch> =
    all.filter { it.newEpisodeId == null && now - it.checkedAt > 6 * 3600_000L }.sortedBy { it.checkedAt }.take(12)

/**
 * Where [w]'s last episode (the one finished, or the last there was when the show was taken in) is among [eps] (the
 * show's episodes now, in order): by its id; else by its season and number (Cinemana replaced its copy: a new id);
 * else the last of the episodes there were at the last look ([SeriesWatch.episodeCount]: a record from before 1.64
 * knows no numbers). -1: nowhere.
 */
internal fun lastEpisodeAt(w: SeriesWatch, eps: List<com.cinematv.app.data.model.Video>): Int {
    eps.indexOfFirst { it.id == w.lastEpisodeId }.let { if (it >= 0) return it }
    if (w.lastEpisodeNo > 0) eps.indexOfFirst { it.seasonNo == w.lastSeason && it.episodeNo == w.lastEpisodeNo }.let { if (it >= 0) return it }
    return if (w.episodeCount in 1..eps.size) w.episodeCount - 1 else -1
}

/**
 * [w] after a look at its show's episodes now ([eps], in order): the first episode after its last one when the show
 * has more than before (a new episode, or a new season); else just checked. Either way its last episode is kept by
 * the id it has now: until 1.64 a copy Cinemana replaced (a new id) was never found again, and the show's alerts
 * stopped for good (each look took the new episodes in as known).
 */
internal fun afterCheck(w: SeriesWatch, eps: List<com.cinematv.app.data.model.Video>, now: Long): SeriesWatch {
    val at = lastEpisodeAt(w, eps)
    val last = eps.getOrNull(at)
    val next = if (at >= 0) eps.getOrNull(at + 1) else null
    val found = if (last == null) w else w.copy(lastEpisodeId = last.id, lastSeason = last.seasonNo, lastEpisodeNo = last.episodeNo)
    return if (next != null && eps.size > w.episodeCount) found.copy(
        newEpisodeId = next.id, newSeason = next.seasonNo > (last?.seasonNo ?: 0),
        newSeasonNo = next.seasonNo, newEpisodeNo = next.episodeNo, checkedAt = now,
    ) else found.copy(checkedAt = now, episodeCount = eps.size)
}

/**
 * Whether [this] alert is for the episode played or marked: its id, or the same show, season and number (the new
 * episode's copy replaced since the alert came: until 1.64 its alert stayed after it was watched).
 */
internal fun SeriesWatch.announces(videoId: String, showId: String?, season: Int, episode: Int): Boolean =
    newEpisodeId != null && (newEpisodeId == videoId ||
        (showId != null && showId == seriesId && episode > 0 && season == newSeasonNo && episode == newEpisodeNo))

/**
 * This TV's things from before 1.64 as 1.63 wrote them in the settings file (each part a JSON text, read with the
 * types it was written with); a part that can't be read is left out (it stays in the settings file meanwhile).
 */
internal fun legacyFrom(progress: String?, historyLog: String?, seriesWatch: String?, recentHidden: String?, searches: String?, outbox: String?): LegacyData {
    val gson = com.google.gson.Gson()
    fun <T> read(json: String?, type: java.lang.reflect.Type): T? = json?.let { runCatching { gson.fromJson<T>(it, type) }.getOrNull() }
    val log = object : com.google.gson.reflect.TypeToken<Map<String, Long>>() {}.type
    return LegacyData(
        progress = read<Map<String, ProgressEntry>>(progress, object : com.google.gson.reflect.TypeToken<Map<String, ProgressEntry>>() {}.type).orEmpty(),
        historyLog = read<Map<String, Long>>(historyLog, log).orEmpty(),
        seriesWatch = read<Map<String, SeriesWatch>>(seriesWatch, object : com.google.gson.reflect.TypeToken<Map<String, SeriesWatch>>() {}.type).orEmpty(),
        recentHidden = read<Map<String, Long>>(recentHidden, log).orEmpty(),
        searches = read<List<String>>(searches, object : com.google.gson.reflect.TypeToken<List<String>>() {}.type).orEmpty(),
        outbox = read<List<PendingChange>>(outbox, object : com.google.gson.reflect.TypeToken<List<PendingChange>>() {}.type).orEmpty(),
    ).let { it.copy(progress = AccountData(progress = it.progress).sane().progress, seriesWatch = AccountData(seriesWatch = it.seriesWatch).sane().seriesWatch,
        outbox = AccountData(outbox = it.outbox).sane().outbox) }
}

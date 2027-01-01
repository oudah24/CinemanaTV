package com.cinematv.app.data.repo

import com.cinematv.app.attempt

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.withLock

// A TV unplugged in the middle of a save can leave the file damaged: it then starts over empty
// (settings and resume points are lost) instead of the app failing to open.
private val Context.prefs: DataStore<Preferences> by preferencesDataStore(
    name = "cinema_tv",
    corruptionHandler = androidx.datastore.core.handlers.ReplaceFileCorruptionHandler { androidx.datastore.preferences.core.emptyPreferences() },
)

data class Session(
    val accessToken: String,
    val refreshToken: String,
    val expiresAt: Long,
    val userId: String,
    val displayName: String,
    val clientId: String = "Cinemana.Mobile.Id",
) {
    val isExpired: Boolean get() = System.currentTimeMillis() > expiresAt - 60_000
}

data class AppSettings(
    val parentalLevel: String = "0",     // 0 default, 1 all, 2 family, 3 kids (same as official app)
    val contentLang: String = "en",      // language for home rows: "en" or "ar"
    val preferArabicTitles: Boolean = false,
    val subtitlesEnabled: Boolean = true,
    val subtitleScale: Float = 1.0f,
    val autoplayNext: Boolean = true,
    /** Skip the scenes Cinemana marks as unsuitable for families (the official app's "Skip inappropriate scenes"; off there too). */
    val skipMarkedScenes: Boolean = false,
    val subBgOpacity: Float = 0f,        // 0 = no box, otherwise opacity of the black box behind text
    val subLineSpacing: Float = 1.25f,   // line height multiplier
    val subColor: String = "white",      // white | yellow
    val subLift: Float = 0f,             // extra distance from the bottom, as a fraction of screen height
    val subFont: String = "default",     // the subtitles' typeface: "default" the app's (Google Sans; Plex until 1.61), "tv" the TV's own, "lateef", "alyamama", "cascadia"
    val subEdge: String = "soft",        // how their letters stand out: "soft" shadow, "outline_shadow", "outline", "sharp" shadow, "none"
    val testBuilds: Boolean = false,     // the updater offers development builds too (Settings → About → Test builds)
    val autoSkipIntro: Boolean = false,  // no longer used: auto-skip is chosen per show (ShowPrefs)
    val arabicUi: Boolean = false,       // interface language
    val homeHidden: Set<String> = emptySet(),   // home row titles the user hid
    val homeOrder: List<String> = emptyList(),  // home row titles in the user's order (others follow)
    val homeSeen: Set<String> = emptySet(),     // rows already shown in Settings (new ones get a "New" tag)
    val recentSearches: List<String> = emptyList(),
    val keyboardLang: String = "",              // "", "en" or "ar": last layout used on the search keyboard
    // Settings → Pictures
    val hdBackdrops: Boolean = true,            // sharp background pictures (TMDB / TVmaze) instead of Cinemana's
    val backdropTurns: Boolean = true,          // several background pictures taking turns (else one)
    val backdropSeconds: Int = 9,               // how long each background picture stays
    val hdPosters: Boolean = true,              // sharp card pictures (TMDB): wide pictures with the title, logos
    val readTitles: Boolean = true,             // the text reader checks the titles written on the card pictures
    // Settings → Playback: the TV's refresh rate matched to the video's frame rate (#257)
    val matchFrameRate: String = "tv",          // "tv": the TV's own Match content frame rate decides; "always"; "off"
    val playbackDetails: Boolean = false,       // the player's details panel (picture, dropped frames, loading) on screen
)

/** Per-series choices remembered by the player. */
data class ShowPrefs(
    val subtitle: String? = null,   // subtitle label, "off", or null = default
    val qualityHeight: Int = 0,     // 0 = default
    val autoSkipIntro: Boolean = false,   // skip this show's intros automatically (off unless chosen for this show)
    val title: String? = null,      // the show's name, for the list in Settings
)

/**
 * What we knew about a series, to detect new episodes later: a finished one, a followed one (its bell) or one
 * watched lately ([reason]: null = finished, "followed", "recent").
 */
data class SeriesWatch(
    val seriesId: String = "",
    val title: String = "",
    val image: String? = null,
    val lastEpisodeId: String = "",
    val episodeCount: Int = 0,
    val newEpisodeId: String? = null,   // first new episode, when new content was found
    val newSeason: Boolean = false,
    val newSeasonNo: Int = 0,
    val newEpisodeNo: Int = 0,
    val checkedAt: Long = 0,
    val reason: String? = null,
    /**
     * The last episode's season and number (with [lastEpisodeId]): found again by them when Cinemana replaces its
     * copy (a new id). 0: kept before 1.64 (found by [episodeCount] then).
     */
    val lastSeason: Int = 0,
    val lastEpisodeNo: Int = 0,
)

/**
 * A change for Cinemana that couldn't be sent yet (no internet): kept on the TV and sent, in order,
 * when the connection is back (also after the app was closed). A newer change about the same title
 * and list replaces an older one.
 */
data class PendingChange(
    val what: String = "",          // WATCHED (into the history) or LIST (My List / Favourites)
    val videoId: String = "",
    val list: String = "",          // for LIST: the list's code
    val add: Boolean = true,
    val user: String = "",          // the account it belongs to
    val at: Long = 0,
    val video: String? = null,      // for a LIST add: the title (JSON), so the list shows it meanwhile
    /**
     * When Cinemana first had trouble with it (an answer, not a missing connection: the TV online, its clock set);
     * 0: none yet. A change it keeps having trouble with is given up a month after ([givenUp]).
     */
    val troubleSince: Long = 0,
) {
    fun sameAs(o: PendingChange) = what == o.what && videoId == o.videoId && list == o.list && user == o.user

    /** The same change, whatever has happened to it since ([troubleSince]). */
    fun isThe(o: PendingChange) = sameAs(o) && at == o.at

    /**
     * Given up: Cinemana has had trouble with it for over a month. Until this review, any change made over a month
     * before by the TV's clock: one made while the clock was set back (Fire TV sets it from the internet a while after
     * it starts, so after a power cut with the internet down too) was dropped unsent the moment the clock was right.
     */
    fun givenUp(now: Long): Boolean = troubleSince > 0 && now - troubleSince > 30L * 24 * 3600_000

    companion object {
        const val WATCHED = "watched"
        const val LIST = "list"
    }
}


/**
 * Watched this far (of its length), a title is finished: one rule for the player deciding it as it plays
 * (`finishedAt`) and the places saved ([ProgressEntry.isFinished]). Until 1.65 each had its own 0.93.
 */
const val FINISHED_AT = 0.93f
data class ProgressEntry(
    val videoId: String = "",
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val updatedAt: Long = 0,
    val title: String = "",
    val image: String? = null,
    val seriesId: String? = null,     // root series id when this is an episode
    val season: Int = 0,
    val episode: Int = 0,
    val upNext: Boolean = false,      // placeholder for "next episode" shown in Continue watching
    val session: Long = 0,            // which playback session wrote it (a finished episode stays finished in that session)
    /**
     * It was under way and then went back near its start (rewound to 00:00, or started over): it stays
     * in Continue watching, without a bar. (A title opened by mistake and left at once never was.)
     */
    val kept: Boolean = false,
    /** "Mark as not watched" was chosen for it (it decides over Cinemana's history until it's watched again). */
    val unwatched: Boolean = false,
    /**
     * Which run of the app made this save ([ProgressOrder.RUN]) and in what order ([seq]): saves of one run are
     * applied in the order they were made, whatever the TV's clock says (it can jump back when the TV sets its time
     * after starting). 0: saved before 1.64.
     */
    val run: Long = 0,
    val seq: Long = 0,
    /**
     * "Remove from Continue watching" was chosen: the place stays (the title resumes there, its bar shows on its page),
     * off the row until the title is played again (the player saves new entries, without this). Until 1.64's last
     * test the places went: the owner's place in House's E11 was lost that way (25 Dec).
     */
    val offRow: Boolean = false,
) {
    val isFinished: Boolean get() = !upNext && durationMs > 0 && fraction >= FINISHED_AT
    val fraction: Float get() = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    val isInProgress: Boolean get() = durationMs > 0 && positionMs > 30_000 && fraction < FINISHED_AT
    /** On Continue watching: under way, or under way before and back near its start ([kept]). */
    val inContinue: Boolean get() = isInProgress || (kept && !upNext && durationMs > 0 && !isFinished)
    /** On the Continue watching row: under way or up next, and not taken off it ([offRow]). */
    val onRow: Boolean get() = (inContinue || upNext) && !offRow
    /**
     * Stands for its show now (the show's current episode is the latest entry that does): under way, or up next unless
     * it's [watched] already (asked only of an up next; a title page knows Cinemana's history, the cards don't yet:
     * TECHNICAL_DEBT.md #4e). One rule for a title page's Play, Recently watched's and History's cards.
     */
    inline fun standsForShow(watched: () -> Boolean = { false }): Boolean = inContinue || (upNext && !watched())
    /**
     * Only glanced at: opened and left within its first half minute, nothing more (no place to resume, not finished,
     * not marked). It says nothing about whether the title was watched, and never replaces what was known of it.
     */
    val isGlance: Boolean get() = !upNext && !isFinished && !unwatched && !kept && positionMs <= 30_000
}

/**
 * Orders the saves of one run of the app ([ProgressEntry.run], [ProgressEntry.seq]): [stamp] them when they're made
 * (before any wait), so a save that lands late never undoes a later one.
 */
object ProgressOrder {
    /**
     * This run of the app: saves of another run are older as a whole. A number drawn at random when it starts (until
     * 1.64's last review, the clock at its start: after a power cut the TV's clock can start from the same value each
     * time, and a run sharing an earlier one's number had its first saves taken as older than that run's last).
     */
    val RUN: Long = runId()
    private val counter = java.util.concurrent.atomic.AtomicLong()

    fun stamp(e: ProgressEntry): ProgressEntry = e.copy(run = RUN, seq = counter.incrementAndGet())
}

class Stores(private val context: Context) {
    private val gson = Gson()
    /**
     * The settings file is one file, so any change to it wakes every reader. Each value read from it below is
     * therefore read once, shared by all screens, and only re-parsed when its own part of the file actually changed.
     * (The accounts' own things, the places the player saves every few seconds among them, are in their own files
     * since 1.64: [AccountStore].)
     */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private fun <T> Flow<T>.shared(): kotlinx.coroutines.flow.SharedFlow<T> = distinctUntilChanged().shareIn(scope, SharingStarted.Eagerly, replay = 1)

    /**
     * Each account's own things, and the guest's (see the account's part below and [AccountStore]); made first, as
     * the settings read the recent searches from it.
     */
    val accounts = AccountStore(java.io.File(context.filesDir, "accounts"))
    private val accountsReady = kotlinx.coroutines.CompletableDeferred<Unit>()

    private object K {
        val access = stringPreferencesKey("access")
        val refresh = stringPreferencesKey("refresh")
        val expires = longPreferencesKey("expires")
        val userId = stringPreferencesKey("user_id")
        val name = stringPreferencesKey("name")
        val client = stringPreferencesKey("client")
        val deviceId = stringPreferencesKey("device_id")
        val level = stringPreferencesKey("level")
        val lang = stringPreferencesKey("lang")
        val arTitles = booleanPreferencesKey("ar_titles")
        val subs = booleanPreferencesKey("subs")
        val subScale = floatPreferencesKey("sub_scale")
        val autoplay = booleanPreferencesKey("autoplay")
        val skipScenes = booleanPreferencesKey("skip_scenes")
        val subBg = floatPreferencesKey("sub_bg")
        val subLine = floatPreferencesKey("sub_line")
        val subColor = stringPreferencesKey("sub_color")
        val subLift = floatPreferencesKey("sub_lift")
        val subFont = stringPreferencesKey("sub_font")
        val subEdge = stringPreferencesKey("sub_edge")
        val testBuilds = booleanPreferencesKey("test_builds")
        val progress = stringPreferencesKey("progress")
        val autoSkip = booleanPreferencesKey("auto_skip")
        val arabicUi = booleanPreferencesKey("arabic_ui")
        val homeHidden = stringPreferencesKey("home_hidden")
        val homeOrder = stringPreferencesKey("home_order")
        val homeSeen = stringPreferencesKey("home_seen")
        val recentSearches = stringPreferencesKey("recent_searches")
        val keyboardLang = stringPreferencesKey("keyboard_lang")
        val hdBackdrops = booleanPreferencesKey("hd_backdrops")
        val backdropTurns = booleanPreferencesKey("backdrop_turns")
        val backdropSeconds = intPreferencesKey("backdrop_seconds")
        val hdPosters = booleanPreferencesKey("hd_posters")
        val readTitles = booleanPreferencesKey("read_titles")
        val matchFrameRate = stringPreferencesKey("match_frame_rate")
        val playbackDetails = booleanPreferencesKey("playback_details")
        val showPrefs = stringPreferencesKey("show_prefs")
        val qualitiesCleared = booleanPreferencesKey("show_qualities_cleared")
        val seriesWatch = stringPreferencesKey("series_watch")
        val historyLog = stringPreferencesKey("history_log")
        val outbox = stringPreferencesKey("outbox")
        val recentHidden = stringPreferencesKey("recent_hidden")
        val accountsMoved = booleanPreferencesKey("accounts_moved")   // 1.64: the pool above moved to each account's file
        val accountsPoolOwner = stringPreferencesKey("accounts_pool_owner")   // 1.64: whose the pool was decided to be
    }

    private val listType = object : TypeToken<List<String>>() {}.type
    private fun strList(json: String?): List<String> =
        json?.let { runCatching { gson.fromJson<List<String>>(it, listType) }.getOrNull() }.orEmpty()

    // ---------- session ----------
    val session: Flow<Session?> = context.prefs.data.map { p ->
        val a = p[K.access] ?: return@map null
        Session(a, p[K.refresh].orEmpty(), p[K.expires] ?: 0, p[K.userId].orEmpty(), p[K.name].orEmpty(), p[K.client] ?: "Cinemana.Mobile.Id")
    }.shared()

    /** Cached copy for the OkHttp interceptor (which cannot suspend). */
    @Volatile var cachedSession: Session? = runBlocking { session.first() }
        private set

    suspend fun saveSession(s: Session?) {
        context.prefs.edit { p ->
            if (s == null) {
                listOf(K.access, K.refresh, K.userId, K.name, K.client).forEach { p.remove(it) }
                p.remove(K.expires)
            } else {
                p[K.access] = s.accessToken; p[K.refresh] = s.refreshToken
                p[K.expires] = s.expiresAt; p[K.userId] = s.userId; p[K.name] = s.displayName; p[K.client] = s.clientId
            }
        }
        cachedSession = s
        // another account (or none): its own things show (places, history, alerts, searches…)
        ready()
        accounts.show(ownerNow())
    }

    suspend fun deviceId(): String {
        val existing = context.prefs.data.first()[K.deviceId]
        if (existing != null) return existing
        val id = java.util.UUID.randomUUID().toString()
        context.prefs.edit { it[K.deviceId] = id }
        return id
    }

    // ---------- settings ----------
    /** The TV's settings, with the recent searches of whoever is on show (each account's own, since 1.64). */
    val settings: Flow<AppSettings> = combine(
        context.prefs.data.map { p -> settingsOf(p) }.distinctUntilChanged(),
        accounts.data.map { it?.searches.orEmpty() }.distinctUntilChanged(),
    ) { s, searches -> s.copy(recentSearches = searches) }.onEach { settingsNow = it }.shared()

    /** The settings as last read, for a screen that starts with them at once (null until read once). */
    @Volatile var settingsNow: AppSettings? = null
        private set

    private fun settingsOf(p: Preferences): AppSettings = run {
        AppSettings(
            parentalLevel = p[K.level] ?: "0",
            contentLang = p[K.lang] ?: "en",
            preferArabicTitles = p[K.arTitles] ?: false,
            subtitlesEnabled = p[K.subs] ?: true,
            subtitleScale = p[K.subScale] ?: 1.0f,
            autoplayNext = p[K.autoplay] ?: true,
            skipMarkedScenes = p[K.skipScenes] ?: false,
            subBgOpacity = p[K.subBg] ?: 0f,
            subLineSpacing = lineSpacingKept(p[K.subLine] ?: 1.25f),
            subColor = p[K.subColor] ?: "white",
            subLift = p[K.subLift] ?: 0f,
            subFont = p[K.subFont] ?: "default",
            subEdge = p[K.subEdge] ?: "soft",
            testBuilds = p[K.testBuilds] ?: false,
            autoSkipIntro = p[K.autoSkip] ?: false,
            arabicUi = p[K.arabicUi] ?: false,
            homeHidden = strList(p[K.homeHidden]).toSet(),
            homeOrder = strList(p[K.homeOrder]),
            homeSeen = strList(p[K.homeSeen]).toSet(),
            keyboardLang = p[K.keyboardLang] ?: "",
            hdBackdrops = p[K.hdBackdrops] ?: true,
            backdropTurns = p[K.backdropTurns] ?: true,
            backdropSeconds = p[K.backdropSeconds] ?: 9,
            hdPosters = p[K.hdPosters] ?: true,
            readTitles = p[K.readTitles] ?: true,
            matchFrameRate = p[K.matchFrameRate] ?: "tv",
            playbackDetails = p[K.playbackDetails] ?: false,
        )
    }

    suspend fun currentSettings(): AppSettings = settings.first()

    private val settingsLock = kotlinx.coroutines.sync.Mutex()

    /**
     * Changes the settings: [transform] gets them as they are in the file at this moment (until 1.64 as last read,
     * which lags a moment behind: two changes close together, the second wrote the first back; seen in the renders).
     * One change at a time.
     */
    suspend fun updateSettings(transform: (AppSettings) -> AppSettings) = settingsLock.withLock {
        ready()
        val searchesBefore = accounts.data.value?.searches.orEmpty()
        var n = AppSettings()
        context.prefs.edit { p ->
            n = transform(settingsOf(p).copy(recentSearches = searchesBefore))
            p[K.level] = n.parentalLevel; p[K.lang] = n.contentLang
            p[K.arTitles] = n.preferArabicTitles; p[K.subs] = n.subtitlesEnabled
            p[K.subScale] = n.subtitleScale; p[K.autoplay] = n.autoplayNext; p[K.skipScenes] = n.skipMarkedScenes
            p[K.subBg] = n.subBgOpacity; p[K.subLine] = n.subLineSpacing
            p[K.subColor] = n.subColor; p[K.subLift] = n.subLift; p[K.subFont] = n.subFont; p[K.subEdge] = n.subEdge; p[K.testBuilds] = n.testBuilds
            p[K.autoSkip] = n.autoSkipIntro; p[K.arabicUi] = n.arabicUi
            p[K.homeHidden] = gson.toJson(n.homeHidden.toList()); p[K.homeOrder] = gson.toJson(n.homeOrder)
            p[K.homeSeen] = gson.toJson(n.homeSeen.toList())
            p[K.keyboardLang] = n.keyboardLang
            p[K.hdBackdrops] = n.hdBackdrops; p[K.backdropTurns] = n.backdropTurns
            p[K.backdropSeconds] = n.backdropSeconds; p[K.hdPosters] = n.hdPosters; p[K.readTitles] = n.readTitles
            p[K.matchFrameRate] = n.matchFrameRate
            p[K.playbackDetails] = n.playbackDetails
        }
        // the recent searches are the account's (or the guest's) own
        if (n.recentSearches != searchesBefore) accounts.edit(ownerNow()) { it.copy(searches = n.recentSearches) }
    }

    // ---------- the account's own things (each account's, and the guest's, apart: see AccountStore) ----------
    /**
     * Places, the play log, new-episode alerts, titles taken off Recently watched, recent searches and the changes
     * waiting for Cinemana, each account's (and the guest's) in a file of its own (until 1.64 one pool in this file
     * for the whole TV). Settings and per-show player choices stay the TV's.
     */

    /** Whose things are on show now: the account signed in, or the guest. */
    fun ownerNow(): String = Owner.of(cachedSession?.userId)

    private suspend fun ready() = accountsReady.await()

    /** Which accounts are known to have used this TV: the one signed in, those named by changes waiting for Cinemana, those with a saved copy of their history. */
    private fun accountsSeen(legacy: LegacyData): Set<String> {
        val out = HashSet<String>()
        cachedSession?.userId?.takeIf { it.isNotBlank() }?.let { out += it }
        legacy.outbox.mapNotNullTo(out) { it.user.takeIf { u -> u.isNotBlank() } }
        runCatching {
            context.cacheDir.listFiles()?.forEach { f ->
                val n = f.name
                if (n.startsWith("watched_") && n.endsWith(".json")) n.removePrefix("watched_").removeSuffix(".json").takeIf { it.isNotBlank() }?.let { out += it }
            }
        }
        return out
    }

    /**
     * Once (1.64): this TV's things from before, all in one pool in this file, go to their owners' files (see
     * [splitLegacy]). The old copy stays here, untouched, in case it's ever needed again; nothing reads it after.
     *
     * Whose the pool is, is decided once and kept here before any file takes it ([poolOwner]). The move is marked done
     * only when every owner's file has its part; else it's done again at the next start, each owner who has theirs
     * already left as is ([AccountStore.takeIn]). (Until 1.64's last review it was marked done even when a file
     * couldn't be written: the part only in memory was gone at the next start.)
     */
    private suspend fun moveLegacyOnce() {
        val p = context.prefs.data.first()
        if (p[K.accountsMoved] == true) return
        val legacy = legacyFrom(
            progress = p[K.progress], historyLog = p[K.historyLog], seriesWatch = p[K.seriesWatch],
            recentHidden = p[K.recentHidden], searches = p[K.recentSearches], outbox = p[K.outbox],
        )
        if (!legacy.isEmpty) {
            val owner = poolOwner(p[K.accountsPoolOwner]) { accountsSeen(legacy) }
            if (p[K.accountsPoolOwner] == null) context.prefs.edit { it[K.accountsPoolOwner] = owner }
            if (!accounts.takeIn(splitLegacyTo(legacy, owner))) return
        }
        context.prefs.edit { it[K.accountsMoved] = true }
    }

    // places (kept on the TV; Cinemana has no place-to-resume of its own)
    /** The places of whoever is on show (another account's the moment they sign in: see [AccountStore.view]). */
    val progress: Flow<Map<String, ProgressEntry>> = accounts.view { it.progress }

    /** The saved positions as last read, for a menu that must answer at once (empty until read once). */
    fun progressNow(): Map<String, ProgressEntry> = accounts.data.value?.progress ?: emptyMap()
    fun seriesWatchNow(): Map<String, SeriesWatch> = accounts.data.value?.seriesWatch ?: emptyMap()

    /** [owner]'s places (another account's too: a save of theirs that lands after they signed out). */
    suspend fun progressOf(owner: String): Map<String, ProgressEntry> { ready(); return accounts.read(owner).progress }

    /**
     * Saves playback positions (several in one step, e.g. "E19 finished" + "E20 is next") for [owner]'s: always named
     * (the player saves for the account that was signed in when it started; nothing saves for "whoever is on show",
     * which a sign-in can change in between).
     * An older save never replaces a newer one, and an episode finished during a playback session
     * stays finished for the rest of that session (a late background save can't undo it). See [mergeProgress].
     */
    suspend fun saveProgressFor(owner: String, vararg entries: ProgressEntry) {
        if (entries.isEmpty()) return
        ready()
        accounts.edit(owner) { it.copy(progress = mergeProgress(it.progress, entries.asList())) }
    }

    /**
     * "Mark as watched / not watched" on an episode (☰ or holding OK on it).
     * Watched: finished on this TV; if it was the show's current one (under way or "up next"), [next]
     * becomes "up next", as if it had been watched here.
     * Not watched: this TV's record says so (it decides over the Cinemana history); if Continue
     * watching already points at a later episode of the show, it points back at this one.
     */
    suspend fun markEpisode(entry: ProgressEntry, watched: Boolean, next: ProgressEntry?) = markEpisodes(listOf(entry), watched, next)

    /**
     * [markEpisode] for many episodes of one show at once (a season, the whole show), in one change.
     * Watched: the episode after them ([next]) comes up next if one of them was the one being watched.
     * Not watched: the first of them comes up next instead of a later one.
     */
    suspend fun markEpisodes(entries: List<ProgressEntry>, watched: Boolean, next: ProgressEntry?) {
        if (entries.isEmpty()) return
        ready()
        val stamped = entries.map { ProgressOrder.stamp(it) }
        accounts.edit(ownerNow()) { it.copy(progress = markProgress(it.progress, stamped, watched, next?.let { n -> ProgressOrder.stamp(n) })) }
    }

    /** [owner]'s place kept under an episode's earlier copy ([from]) is kept under the copy listed now ([to]): see [movePlace]. */
    suspend fun movePlaceFor(owner: String, from: String, to: String) {
        ready()
        accounts.edit(owner) { it.copy(progress = movePlace(it.progress, from, to)) }
    }

    /** "Remove from Continue watching": the saved positions matching [which] go off the row, kept (see [removeFromContinue]). */
    suspend fun clearProgressWhere(which: (ProgressEntry) -> Boolean) {
        ready()
        accounts.edit(ownerNow()) { d -> d.copy(progress = removeFromContinue(d.progress, which)) }
    }

    // ---------- per-show player choices ----------
    private val showPrefsType = object : TypeToken<Map<String, ShowPrefs>>() {}.type

    /** Every show's player choices (Settings lists the shows that skip intros). */
    val allShowPrefs: Flow<Map<String, ShowPrefs>> = context.prefs.data.map { it[K.showPrefs] }.distinctUntilChanged().map { json ->
        json?.let { attempt { gson.fromJson<Map<String, ShowPrefs>>(it, showPrefsType) }.getOrNull() } ?: emptyMap()
    }.shared()

    suspend fun showPrefs(seriesId: String): ShowPrefs? = allShowPrefs.first()[seriesId]

    suspend fun saveShowPrefs(seriesId: String, transform: (ShowPrefs) -> ShowPrefs) {
        context.prefs.edit { p ->
            val map = p[K.showPrefs]?.let { attempt { gson.fromJson<Map<String, ShowPrefs>>(it, showPrefsType) }.getOrNull() }
                ?.toMutableMap() ?: mutableMapOf()
            // the show just changed moves to the end (newest); old entries are dropped first, but a show
            // that skips intros is never forgotten
            map[seriesId] = transform(map.remove(seriesId) ?: ShowPrefs())
            val entries = map.entries.toList()
            val kept = if (entries.size <= 200) entries
                else entries.filter { it.value.autoSkipIntro } + entries.filterNot { it.value.autoSkipIntro }.takeLast(200)
            p[K.showPrefs] = gson.toJson(kept.associate { it.key to it.value })
        }
    }

    /**
     * Once (1.50): the quality kept for each show is cleared. Until then, taking the player's "slow connection"
     * offer kept its lower quality for the whole show, the same way as a quality picked in the Quality panel, so
     * the two can't be told apart; from 1.50 titles start at their highest and only a quality picked is kept.
     */
    suspend fun clearShowQualitiesOnce() {
        context.prefs.edit { p ->
            if (p[K.qualitiesCleared] == true) return@edit
            p[K.qualitiesCleared] = true
            val map = p[K.showPrefs]?.let { attempt { gson.fromJson<Map<String, ShowPrefs>>(it, showPrefsType) }.getOrNull() }
            if (map == null || map.values.none { it.qualityHeight > 0 }) return@edit
            // (the order is kept: the newest show last)
            p[K.showPrefs] = gson.toJson(map.mapValues { it.value.copy(qualityHeight = 0) })
        }
    }

    // ---------- finished series (for "new season / new episode" alerts) ----------
    val seriesWatch: Flow<Map<String, SeriesWatch>> = accounts.view { it.seriesWatch }

    /** [owner]'s alerts (the checks for new episodes run for the account signed in when they started). */
    suspend fun seriesWatchOf(owner: String): Map<String, SeriesWatch> { ready(); return accounts.read(owner).seriesWatch }

    suspend fun updateSeriesWatch(seriesId: String, owner: String = ownerNow(), transform: (SeriesWatch?) -> SeriesWatch?) {
        ready()
        accounts.edit(owner) { d ->
            val n = transform(d.seriesWatch[seriesId])
            d.copy(seriesWatch = if (n == null) d.seriesWatch - seriesId else d.seriesWatch + (seriesId to n))
        }
    }

    // ---------- local watch log (newest first): the order History is shown in ----------
    /** videoId -> last time it was played on this TV. Survives even if the server log fails. */
    val historyLog: Flow<Map<String, Long>> = accounts.view { it.historyLog }

    // ---------- Home's Recently watched: titles taken off it ----------
    /** Show (or film) id -> when it was taken off Recently watched. It comes back once watched again. */
    val recentHidden: Flow<Map<String, Long>> = accounts.view { it.recentHidden }

    suspend fun hideFromRecent(showId: String) {
        ready()
        accounts.edit(ownerNow()) { it.copy(recentHidden = it.recentHidden + (showId to System.currentTimeMillis())) }
    }

    // ---------- changes waiting for the internet ----------
    /** [owner]'s changes not sent to Cinemana yet, oldest first (each account keeps its own). */
    suspend fun outbox(owner: String = ownerNow()): List<PendingChange> {
        ready()
        return accounts.read(owner).outbox.sortedBy { it.at }
    }

    /** Keeps [changes] to send, each with its own account (each replaces an older one about the same title and list). */
    suspend fun outboxPut(vararg changes: PendingChange) {
        if (changes.isEmpty()) return
        ready()
        for ((user, mine) in changes.groupBy { it.user }) {
            if (user.isBlank()) continue
            accounts.edit(Owner.of(user)) { d -> d.copy(outbox = (d.outbox.filterNot { old -> mine.any { it.sameAs(old) } } + mine).sortedBy { it.at }) }
        }
    }

    /** Whether [change] is still waiting (not replaced by a newer one about the same title, nor sent). */
    suspend fun outboxHas(change: PendingChange): Boolean {
        if (change.user.isBlank()) return false
        ready()
        return accounts.read(Owner.of(change.user)).outbox.any { it.isThe(change) }
    }

    /** [change] reached Cinemana (or was refused for good): no longer kept. */
    suspend fun outboxDone(change: PendingChange) = outboxDone(listOf(change))

    /**
     * [changes] reached Cinemana (or were refused for good): no longer kept, in one write for each account (a round
     * of many, as after a whole show is marked watched, wrote the account's file once per change).
     */
    suspend fun outboxDone(changes: List<PendingChange>) {
        val mine = changes.filter { it.user.isNotBlank() }
        if (mine.isEmpty()) return
        ready()
        for ((user, done) in mine.groupBy { it.user }) {
            accounts.edit(Owner.of(user)) { d ->
                if (d.outbox.none { o -> done.any { it.isThe(o) } }) d else d.copy(outbox = d.outbox.filterNot { o -> done.any { it.isThe(o) } })
            }
        }
    }

    /** Cinemana had trouble with [change] (the first time: see [PendingChange.troubleSince]). */
    suspend fun outboxTrouble(change: PendingChange, now: Long) {
        if (change.user.isBlank() || change.troubleSince > 0) return
        ready()
        accounts.edit(Owner.of(change.user)) { d ->
            d.copy(outbox = d.outbox.map { if (it.isThe(change) && it.troubleSince == 0L) it.copy(troubleSince = now) else it })
        }
    }

    /** A play on this TV, in [owner]'s own log (the account that was signed in when it played). */
    suspend fun logWatched(videoId: String, owner: String = ownerNow()) {
        ready()
        accounts.edit(owner) { it.copy(historyLog = it.historyLog + (videoId to System.currentTimeMillis())) }
    }

    // ---------- the guest's things from before 1.64 ----------
    /** How many titles the guest has from before 1.64 that no one has said are theirs (0: none). */
    val unclaimedTitles: Flow<Int> = kotlinx.coroutines.flow.flow {
        ready()
        emitAll(accounts.version.map { accounts.read(Owner.GUEST).unclaimed?.takeIf { it.movingTo == null }?.titles ?: 0 }.distinctUntilChanged())
    }

    /**
     * The guest's things from before 1.64 become the account signed in's own (asked for in Settings → Account), safely
     * across the two files ([AccountStore.moveUnclaimed]). False: not all written yet (finished later by itself).
     */
    suspend fun claimUnclaimed(): Boolean {
        ready()
        val owner = ownerNow().takeIf { it != Owner.GUEST } ?: return false
        return accounts.moveUnclaimed(owner)
    }

    // (last: everything above is made before this starts on its own thread)
    init {
        scope.launch {
            // this TV's things from before 1.64 go to their owners first (once); then the one signed in shows
            attempt { moveLegacyOnce() }.onFailure { attempt { moveLegacyOnce() } }
            // a move between the guest's file and an account's cut short last time is finished first
            attempt { accounts.finishMoves() }
            accounts.show(ownerNow())
            accountsReady.complete(Unit)
        }
    }
}

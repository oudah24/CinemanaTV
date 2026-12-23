package com.cinematv.app.data.repo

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
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.runBlocking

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
    val subFont: String = "default",     // kept for compatibility (font picker was removed)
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
) {
    fun sameAs(o: PendingChange) = what == o.what && videoId == o.videoId && list == o.list && user == o.user

    companion object {
        const val WATCHED = "watched"
        const val LIST = "list"
    }
}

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
) {
    val isFinished: Boolean get() = !upNext && durationMs > 0 && fraction >= 0.93f
    val fraction: Float get() = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    val isInProgress: Boolean get() = durationMs > 0 && positionMs > 30_000 && fraction < 0.93f
    /** On Continue watching: under way, or under way before and back near its start ([kept]). */
    val inContinue: Boolean get() = isInProgress || (kept && !upNext && durationMs > 0 && !isFinished)
}

class Stores(private val context: Context) {
    private val gson = Gson()
    /**
     * Every saved value lives in one file, so any save (the player stores its position every few
     * seconds) wakes every reader. Each value below is therefore read once, shared by all screens,
     * and only re-parsed when its own part of the file actually changed.
     */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private fun <T> Flow<T>.shared(): kotlinx.coroutines.flow.SharedFlow<T> = distinctUntilChanged().shareIn(scope, SharingStarted.Eagerly, replay = 1)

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
    }

    suspend fun deviceId(): String {
        val existing = context.prefs.data.first()[K.deviceId]
        if (existing != null) return existing
        val id = java.util.UUID.randomUUID().toString()
        context.prefs.edit { it[K.deviceId] = id }
        return id
    }

    // ---------- settings ----------
    val settings: Flow<AppSettings> = context.prefs.data.map { p ->
        AppSettings(
            parentalLevel = p[K.level] ?: "0",
            contentLang = p[K.lang] ?: "en",
            preferArabicTitles = p[K.arTitles] ?: false,
            subtitlesEnabled = p[K.subs] ?: true,
            subtitleScale = p[K.subScale] ?: 1.0f,
            autoplayNext = p[K.autoplay] ?: true,
            skipMarkedScenes = p[K.skipScenes] ?: false,
            subBgOpacity = p[K.subBg] ?: 0f,
            subLineSpacing = p[K.subLine] ?: 1.25f,
            subColor = p[K.subColor] ?: "white",
            subLift = p[K.subLift] ?: 0f,
            subFont = p[K.subFont] ?: "default",
            autoSkipIntro = p[K.autoSkip] ?: false,
            arabicUi = p[K.arabicUi] ?: false,
            homeHidden = strList(p[K.homeHidden]).toSet(),
            homeOrder = strList(p[K.homeOrder]),
            homeSeen = strList(p[K.homeSeen]).toSet(),
            recentSearches = strList(p[K.recentSearches]),
            keyboardLang = p[K.keyboardLang] ?: "",
            hdBackdrops = p[K.hdBackdrops] ?: true,
            backdropTurns = p[K.backdropTurns] ?: true,
            backdropSeconds = p[K.backdropSeconds] ?: 9,
            hdPosters = p[K.hdPosters] ?: true,
            readTitles = p[K.readTitles] ?: true,
            matchFrameRate = p[K.matchFrameRate] ?: "tv",
            playbackDetails = p[K.playbackDetails] ?: false,
        )
    }.shared()

    suspend fun currentSettings(): AppSettings = settings.first()

    suspend fun updateSettings(transform: (AppSettings) -> AppSettings) {
        val n = transform(currentSettings())
        context.prefs.edit { p ->
            p[K.level] = n.parentalLevel; p[K.lang] = n.contentLang
            p[K.arTitles] = n.preferArabicTitles; p[K.subs] = n.subtitlesEnabled
            p[K.subScale] = n.subtitleScale; p[K.autoplay] = n.autoplayNext; p[K.skipScenes] = n.skipMarkedScenes
            p[K.subBg] = n.subBgOpacity; p[K.subLine] = n.subLineSpacing
            p[K.subColor] = n.subColor; p[K.subLift] = n.subLift; p[K.subFont] = n.subFont
            p[K.autoSkip] = n.autoSkipIntro; p[K.arabicUi] = n.arabicUi
            p[K.homeHidden] = gson.toJson(n.homeHidden.toList()); p[K.homeOrder] = gson.toJson(n.homeOrder)
            p[K.homeSeen] = gson.toJson(n.homeSeen.toList())
            p[K.recentSearches] = gson.toJson(n.recentSearches)
            p[K.keyboardLang] = n.keyboardLang
            p[K.hdBackdrops] = n.hdBackdrops; p[K.backdropTurns] = n.backdropTurns
            p[K.backdropSeconds] = n.backdropSeconds; p[K.hdPosters] = n.hdPosters; p[K.readTitles] = n.readTitles
            p[K.matchFrameRate] = n.matchFrameRate
            p[K.playbackDetails] = n.playbackDetails
        }
    }

    // ---------- playback progress (kept on-device; the API has no resume-point endpoint) ----------
    private val progressType = object : TypeToken<Map<String, ProgressEntry>>() {}.type

    private fun parseProgress(json: String?): Map<String, ProgressEntry>? =
        json?.let { runCatching { gson.fromJson<Map<String, ProgressEntry>>(it, progressType) }.getOrNull() }

    /** Writes the saved positions back, keeping the 300 most recent. */
    private fun putProgress(p: androidx.datastore.preferences.core.MutablePreferences, map: Map<String, ProgressEntry>) {
        p[K.progress] = gson.toJson(map.values.sortedByDescending { it.updatedAt }.take(300).associateBy { it.videoId })
    }

    val progress: kotlinx.coroutines.flow.SharedFlow<Map<String, ProgressEntry>> = context.prefs.data.map { it[K.progress] }.distinctUntilChanged().map { json ->
        parseProgress(json) ?: emptyMap()
    }.shared()

    /** The saved positions as last read, for a menu that must answer at once (empty until read once). */
    fun progressNow(): Map<String, ProgressEntry> = progress.replayCache.lastOrNull() ?: emptyMap()

    suspend fun progressFor(videoId: String): ProgressEntry? = progress.first()[videoId]

    /**
     * Saves playback positions (several in one step, e.g. "E19 finished" + "E20 is next").
     * An older save never replaces a newer one, and an episode finished during a playback session
     * stays finished for the rest of that session (a late background save can't undo it).
     */
    suspend fun saveProgress(vararg entries: ProgressEntry) {
        context.prefs.edit { p ->
            val map = parseProgress(p[K.progress])?.toMutableMap() ?: mutableMapOf()
            for (e in entries) {
                var entry = e
                val old = map[entry.videoId]
                if (old != null) {
                    if (old.updatedAt > entry.updatedAt) continue
                    if (old.isFinished && !entry.isFinished && !entry.upNext && old.session != 0L && old.session == entry.session) continue
                    // an "up next" placeholder never replaces a real position
                    if (entry.upNext && old.inContinue) continue
                    // … and a few seconds of an "up next" episode (opened and closed again) never replace
                    // the placeholder, so the show stays in Continue watching
                    if (old.upNext && !entry.upNext && !entry.isInProgress && !entry.isFinished) continue
                    // under way before and now back near its start (rewound, started over): it stays in
                    // Continue watching, from where it was left
                    if (old.inContinue && !entry.upNext && !entry.isInProgress && !entry.isFinished && entry.durationMs > 0)
                        entry = entry.copy(kept = true)
                }
                map[entry.videoId] = entry
            }
            putProgress(p, map)
        }
    }

    /**
     * "Mark as watched / not watched" on an episode (☰ or holding OK on it).
     * Watched: finished on this TV; if it was the show's current one (under way or "up next"), [next]
     * becomes "up next", as if it had been watched here.
     * Not watched: this TV's record says so (it decides over the Cinemana history); if Continue
     * watching already points at a later episode of the show, it points back at this one.
     */
    suspend fun markEpisode(entry: ProgressEntry, watched: Boolean, next: ProgressEntry?) {
        context.prefs.edit { p ->
            val map = parseProgress(p[K.progress])?.toMutableMap() ?: mutableMapOf()
            val old = map[entry.videoId]
            if (watched) {
                map[entry.videoId] = entry.copy(positionMs = entry.durationMs, upNext = false)
                val wasCurrent = old != null && (old.upNext || old.inContinue)
                if (wasCurrent && next != null && map[next.videoId]?.let { it.inContinue || it.isFinished } != true) map[next.videoId] = next
            } else {
                val sid = entry.seriesId
                val later = if (sid == null) emptyList() else map.values.filter {
                    it.upNext && it.seriesId == sid && it.videoId != entry.videoId &&
                        (it.season > entry.season || (it.season == entry.season && it.episode > entry.episode))
                }
                later.forEach { map.remove(it.videoId) }
                map[entry.videoId] = entry.copy(positionMs = 0, upNext = later.isNotEmpty())
            }
            putProgress(p, map)
        }
    }

    /**
     * [markEpisode] for many episodes of one show at once (a season, the whole show), in one change.
     * Watched: the episode after them ([next]) comes up next if one of them was the one being watched.
     * Not watched: the first of them comes up next instead of a later one.
     */
    suspend fun markEpisodes(entries: List<ProgressEntry>, watched: Boolean, next: ProgressEntry?) {
        if (entries.isEmpty()) return
        context.prefs.edit { p ->
            val map = parseProgress(p[K.progress])?.toMutableMap() ?: mutableMapOf()
            val ids = entries.map { it.videoId }.toSet()
            val sid = entries.first().seriesId
            if (watched) {
                val wasCurrent = entries.any { e -> map[e.videoId]?.let { it.upNext || it.inContinue } == true }
                entries.forEach { e -> map[e.videoId] = e.copy(positionMs = e.durationMs, upNext = false) }
                if (wasCurrent && next != null && next.videoId !in ids && map[next.videoId]?.let { it.inContinue || it.isFinished } != true) {
                    map[next.videoId] = next
                }
            } else {
                val first = entries.minWithOrNull(compareBy({ it.season }, { it.episode }))!!
                val later = if (sid == null) emptyList() else map.values.filter {
                    it.upNext && it.seriesId == sid && it.videoId !in ids &&
                        (it.season > first.season || (it.season == first.season && it.episode > first.episode))
                }
                later.forEach { map.remove(it.videoId) }
                entries.forEach { e -> map[e.videoId] = e.copy(positionMs = 0, upNext = e.videoId == first.videoId && later.isNotEmpty()) }
            }
            putProgress(p, map)
        }
    }

    /** Removes every saved position matching [which] (used by "Remove from Continue watching"). */
    suspend fun clearProgressWhere(which: (ProgressEntry) -> Boolean) {
        context.prefs.edit { p ->
            val map = parseProgress(p[K.progress])?.toMutableMap() ?: return@edit
            map.values.filter(which).forEach { map.remove(it.videoId) }
            putProgress(p, map)
        }
    }

    // ---------- per-show player choices ----------
    private val showPrefsType = object : TypeToken<Map<String, ShowPrefs>>() {}.type

    /** Every show's player choices (Settings lists the shows that skip intros). */
    val allShowPrefs: Flow<Map<String, ShowPrefs>> = context.prefs.data.map { it[K.showPrefs] }.distinctUntilChanged().map { json ->
        json?.let { runCatching { gson.fromJson<Map<String, ShowPrefs>>(it, showPrefsType) }.getOrNull() } ?: emptyMap()
    }.shared()

    suspend fun showPrefs(seriesId: String): ShowPrefs? = allShowPrefs.first()[seriesId]

    suspend fun saveShowPrefs(seriesId: String, transform: (ShowPrefs) -> ShowPrefs) {
        context.prefs.edit { p ->
            val map = p[K.showPrefs]?.let { runCatching { gson.fromJson<Map<String, ShowPrefs>>(it, showPrefsType) }.getOrNull() }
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
            val map = p[K.showPrefs]?.let { runCatching { gson.fromJson<Map<String, ShowPrefs>>(it, showPrefsType) }.getOrNull() }
            if (map == null || map.values.none { it.qualityHeight > 0 }) return@edit
            // (the order is kept: the newest show last)
            p[K.showPrefs] = gson.toJson(map.mapValues { it.value.copy(qualityHeight = 0) })
        }
    }

    // ---------- finished series (for "new season / new episode" alerts) ----------
    private val seriesWatchType = object : TypeToken<Map<String, SeriesWatch>>() {}.type

    val seriesWatch: Flow<Map<String, SeriesWatch>> = context.prefs.data.map { it[K.seriesWatch] }.distinctUntilChanged().map { json ->
        json?.let { runCatching { gson.fromJson<Map<String, SeriesWatch>>(it, seriesWatchType) }.getOrNull() } ?: emptyMap()
    }.shared()

    suspend fun updateSeriesWatch(seriesId: String, transform: (SeriesWatch?) -> SeriesWatch?) {
        context.prefs.edit { p ->
            val map = p[K.seriesWatch]?.let { runCatching { gson.fromJson<Map<String, SeriesWatch>>(it, seriesWatchType) }.getOrNull() }
                ?.toMutableMap() ?: mutableMapOf()
            val n = transform(map[seriesId])
            if (n == null) map.remove(seriesId) else map[seriesId] = n
            p[K.seriesWatch] = gson.toJson(map)
        }
    }

    // ---------- local watch log (newest first): the order History is shown in ----------
    /** videoId -> last time it was played on this TV. Survives even if the server log fails. */
    private val logType = object : TypeToken<Map<String, Long>>() {}.type

    val historyLog: Flow<Map<String, Long>> = context.prefs.data.map { it[K.historyLog] }.distinctUntilChanged().map { json ->
        json?.let { runCatching { gson.fromJson<Map<String, Long>>(it, logType) }.getOrNull() } ?: emptyMap()
    }.shared()

    // ---------- Home's Recently watched: titles taken off it ----------
    /** Show (or film) id -> when it was taken off Recently watched. It comes back once watched again. */
    val recentHidden: Flow<Map<String, Long>> = context.prefs.data.map { it[K.recentHidden] }.distinctUntilChanged().map { json ->
        json?.let { runCatching { gson.fromJson<Map<String, Long>>(it, logType) }.getOrNull() } ?: emptyMap()
    }.shared()

    suspend fun hideFromRecent(showId: String) {
        context.prefs.edit { p ->
            val map = p[K.recentHidden]?.let { runCatching { gson.fromJson<Map<String, Long>>(it, logType) }.getOrNull() }
                ?.toMutableMap() ?: mutableMapOf()
            map[showId] = System.currentTimeMillis()
            p[K.recentHidden] = gson.toJson(map.entries.sortedByDescending { it.value }.take(300).associate { it.key to it.value })
        }
    }

    // ---------- changes waiting for the internet ----------
    private val outboxType = object : TypeToken<List<PendingChange>>() {}.type
    private fun parseOutbox(json: String?): List<PendingChange> =
        json?.let { runCatching { gson.fromJson<List<PendingChange>>(it, outboxType) }.getOrNull() }.orEmpty()

    /** The changes not sent to Cinemana yet, oldest first. */
    suspend fun outbox(): List<PendingChange> = parseOutbox(context.prefs.data.first()[K.outbox]).sortedBy { it.at }

    /** Keeps [changes] to send (each replaces an older one about the same title and list). */
    suspend fun outboxPut(vararg changes: PendingChange) {
        if (changes.isEmpty()) return
        context.prefs.edit { p ->
            val list = parseOutbox(p[K.outbox]).filterNot { old -> changes.any { it.sameAs(old) } } + changes
            p[K.outbox] = gson.toJson(list.sortedBy { it.at }.takeLast(400))
        }
    }

    /** [change] reached Cinemana (or was refused for good): no longer kept. */
    suspend fun outboxDone(change: PendingChange) {
        context.prefs.edit { p ->
            val list = parseOutbox(p[K.outbox])
            if (list.any { it == change }) p[K.outbox] = gson.toJson(list.filterNot { it == change })
        }
    }

    suspend fun logWatched(videoId: String) {
        context.prefs.edit { p ->
            val map = p[K.historyLog]?.let { runCatching { gson.fromJson<Map<String, Long>>(it, logType) }.getOrNull() }
                ?.toMutableMap() ?: mutableMapOf()
            map[videoId] = System.currentTimeMillis()
            p[K.historyLog] = gson.toJson(map.entries.sortedByDescending { it.value }.take(500).associate { it.key to it.value })
        }
    }
}

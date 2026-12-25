package com.cinematv.app.data.repo

import com.cinematv.app.attempt

import com.cinematv.app.BuildConfig
import com.cinematv.app.data.model.Video
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap

// (compiled once: titles' names are compared for every card and every lookup)
private val SVG_END = Regex("""\.svg$""")
private val IMDB_ID = Regex("""tt\d{5,10}""")
private val GEKIJOUBAN = Regex("""^gekij(?:ou|oo|o|ō)ban\s+""")
private val MOVIE_AT_END = Regex("""\s+(?:the\s+)?(?:movie|film)$""")
private val NAME_PARTS = Regex("""[\s()\[\]]+""")
private val SPACES = Regex("""\s+""")
private val MARKS = Regex("""\p{Mn}+""")
private val NON_WORD = Regex("""[^\p{L}\p{N}]+""")
private val APOSTROPHES = Regex("""['’`]""")
private val COLLECTION_AT_END = Regex("""(?i)\s*[-–:]?\s*collection$""")
private val INVISIBLE_MARKS = Regex("[\\p{Cf}\u0640]")
private val ANY_SPACES = Regex("[\\s\\p{Z}]+")
private val TMDB_SIZE = Regex("/t/p/[^/]+/")

/**
 * Sharp background pictures for a title, from two places:
 *  - TMDB (movies and shows, found by the IMDb id Cinemana keeps; needs the key from the GitHub
 *    secret TMDB_API_KEY, otherwise it's simply skipped);
 *  - TVmaze (shows; see [EpisodeTitles]).
 * Only real background pictures, at their original size (up to 10). They go behind the title's own
 * logo, so TMDB's pictures without writing come first; TVmaze's (some have the show's name on them)
 * only when TMDB has few; pictures with the title written on them only when there's nothing else.
 * Kept on the TV for two weeks (an old copy shows at once and is refreshed quietly); a list TMDB had
 * nothing for is checked again after two days (TMDB's search gets better, titles get pictures). An
 * empty list means "none found": the title keeps Cinemana's own picture.
 */
class Backdrops(
    private val http: OkHttpClient,
    cacheDir: File?,
    private val tvmaze: EpisodeTitles,
    /** The app's own files: the small database is kept there (see [keptFile]). */
    keepDir: File? = null,
) {
    // "backdrops3": pictures without writing first (behind the title's logo); older copies are dropped
    private val dir = cacheDir?.resolve("backdrops3")?.apply { mkdirs() }
    private val memory = ConcurrentHashMap<String, List<String>>()
    private val inflight = ConcurrentHashMap<String, Deferred<List<String>?>>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val gate = Semaphore(4)
    private val key = BuildConfig.TMDB_API_KEY.trim()

    /** Known now (no waiting); null = not known yet. */
    fun cached(id: String): List<String>? = memory[id]

    /** Saved on the TV from an earlier visit (quick disk read); null = never looked up. */
    suspend fun saved(id: String): List<String>? = memory[id] ?: withContext(Dispatchers.IO) {
        read(file(id))?.first?.also { memory[id] = it }
    }

    /** Tests only (the screens'): what TMDB would answer for a title not looked up before (nothing is kept). */
    internal var answerForTests: (suspend (Video) -> List<String>)? = null

    /** The title's pictures (looked up once, then kept). */
    suspend fun forTitle(video: Video, isShow: Boolean): List<String> {
        memory[video.id]?.let { return it }
        answerForTests?.let { return it(video) }
        val job = inflight.getOrPut(video.id) { scope.async(start = CoroutineStart.LAZY) { load(video, isShow) } }
        job.start()
        return try { job.await().orEmpty() } finally { inflight.remove(video.id, job) }
    }

    private fun file(id: String) = dir?.resolve("$id.json")

    private suspend fun load(video: Video, isShow: Boolean): List<String>? {
        val f = file(video.id)
        read(f)?.let { (list, old) ->
            memory[video.id] = list
            if (old) scope.launch { fetchAndSave(video, isShow, f) }
            return list
        }
        return fetchAndSave(video, isShow, f)
    }

    private suspend fun fetchAndSave(video: Video, isShow: Boolean, f: File?): List<String>? {
        val fromTvmaze: List<Pic>? = if (isShow) attempt { tvmaze.backdrops(video) }.getOrNull() else emptyList()
        // null: no key in this build, or TMDB not reachable
        val fromTmdb: List<Pic>? = if (key.isBlank()) null else gate.withPermit { attempt { tmdb(video, isShow) }.getOrNull() }
        // nothing could be asked: nothing is remembered, it's asked again next time
        if (fromTmdb == null && fromTvmaze.isNullOrEmpty()) return null
        // TMDB's pictures without writing first (sharpest first); TVmaze's when TMDB has few of those (some
        // have the show's name on them); the ones with the title written on them only when there's nothing
        // else. However few there are, nothing else is added.
        val clean = fromTmdb.orEmpty().filter { !it.writing }.sortedByDescending { it.width }
        val tvmaze = if (clean.size < 3) fromTvmaze.orEmpty().sortedByDescending { it.width } else emptyList()
        val list = (clean + tvmaze).ifEmpty { fromTmdb.orEmpty().sortedByDescending { it.width } }
            .distinctBy { it.url }
            .take(10)
            .map { it.url }
        // A check that finds nothing now (TMDB's search no longer brings the title up: The Message) keeps the
        // pictures found before: they're still the title's (looked at again in two weeks, as any).
        if (list.isEmpty()) {
            val before = attempt { read(f)?.first }.getOrNull()
            if (!before.isNullOrEmpty()) {
                memory[video.id] = before
                attempt {
                    f?.writeText(
                        JSONObject().put("at", System.currentTimeMillis()).put("urls", JSONArray(before)).put("partial", false)
                            .put("tmdb", before.size).toString()
                    )
                }
                return before
            }
        }
        memory[video.id] = list
        // one of the two couldn't be asked: kept, but asked again the next time it's shown
        val partial = fromTmdb == null || fromTvmaze == null
        attempt {
            f?.writeText(
                JSONObject().put("at", System.currentTimeMillis()).put("urls", JSONArray(list)).put("partial", partial)
                    .put("tmdb", fromTmdb?.size ?: 0).toString()
            )
        }
        return list
    }

    /** (pictures, is the copy old?) or null when there's no copy. */
    private fun read(f: File?): Pair<List<String>, Boolean>? = runCatching {
        if (f == null || !f.exists()) return null
        val j = JSONObject(f.readText())
        val a = j.optJSONArray("urls") ?: JSONArray()
        val list = (0 until a.length()).mapNotNull { a.optString(it).takeIf { u -> u.startsWith("http") }?.let { u -> sized(u) } }
        val age = System.currentTimeMillis() - j.optLong("at")
        // A list TMDB gave nothing for (or one saved before that was noted), two days on: looked up again
        // right away, as if there were none (the page shows Cinemana's picture meanwhile, and the sharp
        // ones fade in over it), so a title TMDB now finds gets its pictures on this visit.
        val fromTmdb = j.optInt("tmdb", 0) > 0
        if (!fromTmdb && (!j.has("tmdb") || age > 2 * 24 * 3600_000L)) return null
        list to (j.optBoolean("partial") || age > 14 * 24 * 3600_000L)
    }.getOrNull()

    // ------------------------------------------------------------ which picture comes first

    /** Title id -> [the picture planned to start the next visit, then the latest first pictures]. */
    private val firstShown = ConcurrentHashMap<String, List<String>>()
    /** Where earlier versions kept them: moved into the database once. */
    private val firstFile = dir?.resolve("_first2.json")

    /**
     * This visit's order, and the picture planned to start the next visit (to be fetched quietly in
     * the meantime, so that it appears at once). The first picture is the one planned last time,
     * the others come shuffled; the next visit's first is picked at random among the pictures that
     * haven't started a visit lately.
     */
    fun startOrder(id: String, list: List<String>, going: String? = null): Pair<List<String>, String?> {
        if (list.size < 2) return list to null
        // the picture already on screen goes on (Home → the title's page, and back): not a new visit
        if (going != null && going in list) return (listOf(going) + (list - going).shuffled()) to null
        val saved = firstShown[id].orEmpty()
        val recent = saved.drop(1).filter { it in list }
        val first = saved.firstOrNull()?.takeIf { it in list && it != recent.firstOrNull() }
            ?: (list - recent.toSet()).ifEmpty { list }.random()
        // a few latest first pictures are kept out of the next draw (about half of them, at most 4)
        val history = (listOf(first) + recent.filter { it != first }).take((list.size / 2).coerceIn(1, 4))
        val next = (list - history.toSet()).ifEmpty { list - first }.random()
        firstShown[id] = listOf(next) + history
        changed(FIRST, id)
        return (listOf(first) + (list - first).shuffled()) to next
    }

    // ------------------------------------------------------------ titles' own languages (TMDB)

    /** A title's own language on TMDB ("en", "ar"…), by Cinemana id: learnt when it's found there, kept on the TV. */
    private val languages = ConcurrentHashMap<String, String>()
    /** Goes up when a title's language is learnt (cards showing DUBBED look again). */
    val languagesChanged = kotlinx.coroutines.flow.MutableStateFlow(0)
    private fun languageNews() = languagesChanged.update { it + 1 }
    /** Where earlier versions kept the languages: moved into the database once ([loadSaved]). */
    private val languageFile = cacheDir?.resolve("languages.json")
    private val oldPosterFile = cacheDir?.resolve("posters2.json")
    private val readStarted = java.util.concurrent.atomic.AtomicBoolean(false)
    private val savedRead = kotlinx.coroutines.CompletableDeferred<Unit>()
    /** Lookups made ahead of time take turns here, so a card on screen never waits behind them. */
    private val aheadGate = Semaphore(2)

    init {
        // copies kept by earlier versions
        scope.launch {
            attempt {
                cacheDir?.resolve("backdrops")?.deleteRecursively(); cacheDir?.resolve("backdrops2")?.deleteRecursively()
                cacheDir?.resolve("posters.json")?.delete()
            }
        }
    }

    /**
     * Cinemana lists a title's Arabic-dubbed copy as a title of its own, marked as Arabic
     * (language_lighttigerNb 9; English is 7) — often with the same English name as the original.
     * Arabic films and shows are marked the same way; a title named only in Arabic counts too.
     * Their cards show TMDB's Arabic picture and logo first (and their trailers are looked for in
     * Arabic first).
     */
    fun isArabicVersion(v: Video) = v.isArabicAudio || (v.enTitle.isNullOrBlank() && !v.arTitle.isNullOrBlank())

    /** How many votes the title has on TMDB (how well known it is), when it was found there. */
    fun votesOf(showId: String): Int? = votes[showId]

    /** A title made in Arabic (its own language on TMDB, once it's found there), not an Arabic copy of a foreign one. */
    fun isArabicOriginal(v: Video) = languages[v.showId] == "ar"

    /**
     * An Arabic-dubbed copy of a foreign title: its name says so, or it's in Arabic on Cinemana while the
     * title's own language isn't (TMDB, learnt when it's found there: see [ownLanguage]). Arabic films and
     * shows never are, nor a title filmed in Arabic too ([twins]). A cast Cinemana writes in Arabic
     * ([noteCast]) outweighs TMDB only where TMDB may well be wrong: an English title on a little-known
     * entry (Mawkib Al-Ebaa's), or while that isn't known yet. A Japanese, Korean, Turkish… original stays
     * DUBBED whatever its cast (a dubbed cartoon lists its Arabic voices: Captain Majid, Your Name).
     */
    fun isDubbed(v: Video): Boolean {
        if (v.saysDubbed) return true
        if (v.languageNb?.trim() != "9") return false
        val id = v.showId
        if (id in twins) return false
        val own = languages[id] ?: return false
        if (own == "ar") return false
        val castSays = id in arabicCast && own == "en"
        if (id !in checked || id !in castChecked || (castSays && !votes.containsKey(id))) checkLanguage(v)
        return !castSays || (votes[id] ?: 0) >= LITTLE_KNOWN
    }

    /** Titles whose language was decided from their full details on TMDB (countries, spoken languages). */
    private val checked: MutableSet<String> = ConcurrentHashMap.newKeySet()
    /** Titles whose cast Cinemana writes mostly in Arabic. */
    private val arabicCast: MutableSet<String> = ConcurrentHashMap.newKeySet()
    /** Titles whose cast was looked at ([noteCast]). */
    private val castChecked: MutableSet<String> = ConcurrentHashMap.newKeySet()
    /** Titles filmed twice, in English and in Arabic (The Message): never DUBBED, whichever's pictures they show. */
    private val twins: MutableSet<String> = ConcurrentHashMap.newKeySet()
    /** How many votes the title's entry has on TMDB (how well known it is: see [isDubbed]). */
    private val votes = ConcurrentHashMap<String, Int>()
    private val checking: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** Loads a title's full details from Cinemana (its cast: see [noteCast]); set by the repository. */
    @Volatile var details: (suspend (String) -> Unit)? = null

    /**
     * The title's cast, as its full details on Cinemana list it: mostly written in Arabic means an Arabic
     * title (dubbed copies list the original actors in Latin letters), or Arabic voices.
     */
    fun noteCast(video: Video) {
        if (video.actorsInfo == null && video.directorsInfo == null) return
        val id = video.showId
        val arabic = hasArabicCast(video, ownOnly = true)
        if (castChecked.add(id)) changed(KCAST, id)
        if (!(if (arabic) arabicCast.add(id) else arabicCast.remove(id))) return
        changed(ACAST, id)
        // an English title found before its cast was known: looked up again, so a title filmed twice gets its
        // Arabic version's pictures when that has wide ones ([found])
        if (arabic && languages[id] == "en" && id !in twins) {
            foundOn.keys.removeIf { it.startsWith("$id:") }
            if (arts.remove(id) != null) changed(ART, id)
        }
        languageNews()
    }

    private fun hasArabicCast(video: Video, ownOnly: Boolean = false): Boolean {
        if (!ownOnly && video.showId in arabicCast) return true
        val names = runCatching { video.cast.map { it.name } }.getOrNull().orEmpty()
        return names.size >= 2 && names.count { arabicName(it) } * 10 >= names.size * 6
    }

    /**
     * A title shown as DUBBED before its cast, countries and spoken languages (or how well known it is) were
     * looked at: its full details are asked for once, on Cinemana (its cast) and on TMDB (in turn with the
     * other lookups made ahead), and its DUBBED sign follows.
     */
    private fun checkLanguage(v: Video) {
        if (key.isBlank() || !checking.add(v.showId)) return
        scope.launch {
            aheadGate.withPermit {
                if (v.showId !in castChecked) attempt { details?.invoke(v.showId) }
                if (v.showId in checked && votes.containsKey(v.showId)) return@withPermit
                withContext(Dispatchers.IO) {
                    attempt {
                        val (kind, id) = findOnTmdb(v, v.isSeries || v.isEpisode) ?: return@attempt
                        if (kind != "collection") get("https://api.themoviedb.org/3/$kind/$id")?.let { noteLanguage(v, JSONObject(it), full = true) }
                    }
                }
            }
        }
    }

    /**
     * The title's own language as the DUBBED sign needs it: "ar" for an Arabic original, also one TMDB lists
     * under another language: Arabic is its original language; or it comes from an Arab country (its
     * country of origin; or one of its production countries, for an English-language title only when Arabic
     * is spoken in it too: a film only shot there isn't); or Arabic is among its spoken languages and its
     * original language isn't English (Ajami: Arabic and Hebrew; not The Swimmers: English with some Arabic).
     * Countries and spoken languages come with a title's full details (a film's not with a search result).
     */
    private fun ownLanguage(j: JSONObject): String? {
        val lang = j.optString("original_language").takeIf { it.length in 2..3 } ?: return null
        if (lang == "ar") return lang
        fun strings(name: String) = j.optJSONArray(name)?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty()
        fun codes(name: String, key: String) =
            j.optJSONArray(name)?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it)?.optString(key) } }.orEmpty()
        fun arab(list: List<String>) = list.any { it.uppercase() in ARAB_COUNTRIES }
        val spokenArabic = "ar" in strings("languages") + codes("spoken_languages", "iso_639_1")
        val arabic = arab(strings("origin_country")) ||
            (arab(codes("production_countries", "iso_3166_1")) && (lang != "en" || spokenArabic)) ||
            (spokenArabic && lang != "en")
        return if (arabic) "ar" else lang
    }

    /** [full]: from the title's full details, which a search result never undoes. */
    private fun noteLanguage(video: Video, found: JSONObject, full: Boolean = false) {
        val lang = ownLanguage(found) ?: return
        val id = video.showId
        // how well known its entry is
        found.optInt("vote_count", -1).takeIf { it >= 0 }?.let { n ->
            if (votes.put(id, n) != n) { changed(VOTES, id); if (id in arabicCast) languageNews() }
        }
        if (!full && id in checked && languages[id] != null) return
        if (full && checked.add(id)) changed(CHECKED, id)
        if (languages.put(id, lang) != lang) { changed(LANG, id); languageNews() }
    }

    /**
     * Reads what was saved (once, at start) so cards and backgrounds can use it straight away. Everyone
     * who asks waits until it's read (Home shows its cards after this, so no card starts as a plain one
     * just because the list wasn't read yet, then changes).
     */
    suspend fun loadSaved() {
        if (readStarted.compareAndSet(false, true)) {
            try {
                withContext(Dispatchers.IO + kotlinx.coroutines.NonCancellable) { attempt { readSaved() } }
            } finally { savedRead.complete(Unit) }
        } else savedRead.await()
    }

    // Earlier versions' files (read once, to move them into the database)

    private fun readLanguages() {
        for (f in listOf(languageFile, oldPosterFile)) runCatching {
            val j = JSONObject(f?.takeIf { it.exists() }?.readText() ?: return@runCatching)
            j.optJSONObject("l")?.let { l -> l.keys().forEach { k -> l.optString(k).takeIf { it.isNotEmpty() }?.let { languages.putIfAbsent(k, it) } } }
            j.optJSONArray("c")?.let { a -> for (i in 0 until a.length()) a.optString(i).takeIf { it.isNotEmpty() }?.let { checked.add(it) } }
            j.optJSONArray("a")?.let { a -> for (i in 0 until a.length()) a.optString(i).takeIf { it.isNotEmpty() }?.let { arabicCast.add(it) } }
            j.optJSONArray("k")?.let { a -> for (i in 0 until a.length()) a.optString(i).takeIf { it.isNotEmpty() }?.let { castChecked.add(it) } }
        }
    }

    private fun readFirst() {
        runCatching {
            val m = JSONObject(firstFile?.takeIf { it.exists() }?.readText() ?: return@runCatching)
            m.keys().forEach { k ->
                val a = m.optJSONArray(k) ?: return@forEach
                firstShown.putIfAbsent(k, (0 until a.length()).map { a.optString(it) }.filter { it.startsWith("http") })
            }
        }
    }

    // ------------------------------------------------------------ wide card pictures (TMDB)

    /** Show id -> what its wide card is made from (kept on the TV). */
    private val arts = ConcurrentHashMap<String, CardArt>()
    /** Where earlier versions kept them: moved into the database once. */
    private val artFile = cacheDir?.resolve("cardart2.json")
    private val oldArtFile = cacheDir?.resolve("cardart.json")
    private val artInflight = ConcurrentHashMap<String, Deferred<CardArt?>>()

    /** Known now (no waiting); null when not looked up yet. */
    fun cachedArt(video: Video): CardArt? = arts[video.showId]
    fun cachedArtOf(showId: String): CardArt? = arts[showId]

    /** Show id -> how its episode names are lined up (Episode names; none: automatic). */
    private val episodeNameModes = ConcurrentHashMap<String, String>()
    /** Goes up when a show's Episode names choice changes (its page shows the names again). */
    val episodeNamesChanged = kotlinx.coroutines.flow.MutableStateFlow(0)

    fun episodeNames(showId: String): EpisodeNames =
        episodeNameModes[showId]?.let { m -> EpisodeNames.entries.firstOrNull { it.name == m } } ?: EpisodeNames.AUTOMATIC

    fun setEpisodeNames(showId: String, mode: EpisodeNames) {
        if (mode == EpisodeNames.AUTOMATIC) episodeNameModes.remove(showId) else episodeNameModes[showId] = mode.name
        changed(EPNAMES, showId)
        episodeNamesChanged.update { it + 1 }
    }

    /** The titles the TV knows TMDB's names of (English and Arabic), by show id: searched by them too. */
    fun knownNames(): Map<String, List<String>> =
        arts.mapNotNull { (id, a) -> listOf(a.name, a.nameAr).filter { it.isNotBlank() }.takeIf { it.isNotEmpty() }?.let { id to it } }.toMap()

    // ------------------------------------------------------------ a card's look chosen by hand (Change picture)

    private val cardPictureCache = ConcurrentHashMap<String, List<String>>()

    /** The title's plain wide pictures, when they were looked up ([cardPictures]). */
    fun cachedCardPictures(showId: String): List<String>? = cardPictureCache[showId]

    /**
     * The title's wide pictures without writing on TMDB (marked with no language), at a card's size, the best
     * liked first: Change picture offers them all, each with the title's logo. Empty: none, or TMDB not reachable.
     */
    suspend fun cardPictures(video: Video): List<String> {
        cardPictureCache[video.showId]?.let { return it }
        if (key.isBlank()) return emptyList()
        val found = withContext(Dispatchers.IO) {
            attempt {
                val (kind, id) = findOnTmdb(video, video.isSeries || video.isEpisode) ?: return@attempt emptyList()
                val body = get("https://api.themoviedb.org/3/$kind/$id/images?include_image_language=null,xx") ?: return@attempt emptyList()
                val a = JSONObject(body).optJSONArray("backdrops") ?: return@attempt emptyList()
                (0 until a.length()).mapNotNull { a.optJSONObject(it) }
                    .filter { it.optInt("width") >= 780 && it.optString("file_path").startsWith("/") }
                    .sortedWith(
                        compareByDescending<JSONObject> { if (it.optInt("vote_count") > 0) it.optDouble("vote_average") else 0.0 }
                            .thenByDescending { it.optInt("vote_count") }.thenByDescending { it.optInt("width") }
                    )
                    .take(12)
                    .map { "https://image.tmdb.org/t/p/w780" + it.optString("file_path") }
            }.getOrNull()
        } ?: return emptyList()
        // (TMDB doesn't find the title now: the title page's pictures saved on the TV, when there are some)
        val pics = found.ifEmpty { pagePicturesForCard(attempt { saved(video.showId) }.getOrNull().orEmpty()) }
        cardPictureCache[video.showId] = pics
        return pics
    }

    /** Show id -> the look chosen for its cards ([ArtPick.key]); none = the automatic one. */
    private val looks = ConcurrentHashMap<String, String>()
    /** Goes up when a look is chosen (the title's cards change at once). */
    val looksChanged = kotlinx.coroutines.flow.MutableStateFlow(0)

    fun chosenLook(showId: String): String? = looks[showId]

    /** [key] null: back to the automatic look. */
    fun chooseLook(showId: String, key: String?) {
        if (key == null) looks.remove(showId) else looks[showId] = key
        changed(LOOK, showId)
        looksChanged.update { it + 1 }
    }

    /**
     * What the title's wide card is made from (TMDB), looked up once: its wide pictures with and
     * without the title written on them, its logo and its poster. Null = not reachable (asked again
     * another time). A series often comes as one of its episodes: the show's are used (when an
     * episode's own details don't find the show, the show's are asked for: [show]). [ahead]: asked
     * ahead of time (PosterWarmer), so it takes its turn after the cards on screen.
     */
    suspend fun cardArt(video: Video, ahead: Boolean = false, show: (suspend () -> Video?)? = null): CardArt? {
        val id = video.showId
        arts[id]?.let { return it }
        if (key.isBlank()) return null
        loadSaved()
        arts[id]?.let { return it }
        // a lookup that failed a moment ago (TMDB busy, the internet down) waits a while before it's asked again
        artFailures[id]?.let { (at, _) -> if (System.currentTimeMillis() - at < ART_RETRY_MS) return null }
        val job = artInflight.getOrPut(id) {
            scope.async(start = CoroutineStart.LAZY) { lookUpArt(video, if (ahead) aheadGate else gate, show) }
        }
        job.start()
        return try { job.await() } finally { artInflight.remove(id, job) }
    }

    private suspend fun lookUpArt(video: Video, turn: Semaphore, show: (suspend () -> Video?)?): CardArt? {
        suspend fun ask(v: Video, asShow: Boolean): CardArt? = turn.withPermit {
            withContext(Dispatchers.IO) {
                attempt { tmdbArt(v, asShow) }.getOrElse { e ->
                    if (artFailures.size > 500) artFailures.clear()
                    artFailures[video.showId] = System.currentTimeMillis() to (e.message ?: e.javaClass.simpleName)
                    return@withContext null
                }
            }
        }
        // A card that came without its IMDb id (Continue watching's, some rows'): its full details (or its
        // show's) find it on TMDB surely, rather than by name.
        val full = if (imdbOf(video) == null && show != null) attempt { show() }.getOrNull() else null
        var found = ask(full ?: video, video.isSeries || video.isEpisode || full?.isSeries == true) ?: return null
        if (found.isEmpty && video.isEpisode && show != null && full == null) {
            val root = attempt { show() }.getOrNull()
            if (root != null) found = ask(root, true) ?: return null
        }
        // no wide picture of its own (not found on TMDB now, or none there): the title page's, saved on the TV
        if (!found.hasWide) borrowed(video.showId, found)?.let { found = it }
        arts[video.showId] = found
        artFailures.remove(video.showId)
        changed(ART, video.showId)
        return found
    }

    /**
     * A card's lookup failed lately (TMDB busy, as when many cards ask at once just after an update; the internet
     * down): how long until it may be asked again (ms). Null: it didn't fail.
     */
    fun artRetryIn(showId: String): Long? =
        artFailures[showId]?.let { (at, _) -> (ART_RETRY_MS - (System.currentTimeMillis() - at)).coerceAtLeast(0L) }

    /**
     * The title page's pictures saved on the TV ([saved]: TMDB's, from an earlier lookup that found the title: The
     * Message, which TMDB's search no longer brings up), for a card whose own lookup has no wide picture: the first
     * is its picture, all of them are Change picture's ([borrowedArt]). Null: none saved.
     */
    private suspend fun borrowed(showId: String, art: CardArt): CardArt? {
        val pics = pagePicturesForCard(attempt { saved(showId) }.getOrNull().orEmpty())
        val card = borrowedArt(pics, art) ?: return null
        cardPictureCache[showId] = pics
        noteFoundOn(showId, FROM_PAGE)
        return card
    }

    /** Card pictures' lookups that failed this session (show id -> when, and why). */
    private val artFailures = ConcurrentHashMap<String, Pair<Long, String>>()
    /** Where this session's lookups found the titles' card pictures (show id -> "movie/123"; "" = not found). */
    private val artFoundOn = ConcurrentHashMap<String, String>()

    private fun noteFoundOn(showId: String, on: String) {
        if (artFoundOn.size > 3000) artFoundOn.clear()
        artFoundOn[showId] = on
    }

    /**
     * What a title's card pictures came from, for the About panel (so a card that looks wrong can be read off the
     * TV): where TMDB has it (this session's lookup), or that it wasn't found there or didn't answer, and how many
     * wide pictures the card has. Null: nothing known yet.
     */
    fun artNote(showId: String): ArtNote? {
        val art = arts[showId]
        val on = artFoundOn[showId]
        val failed = artFailures[showId]?.second
        if (art == null && on == null && failed == null) return null
        val wide = if (on == FROM_PAGE) cardPictureCache[showId]?.size ?: 1
            else listOf(art?.titled, art?.titledAr, art?.scene).count { !it.isNullOrEmpty() }
        return ArtNote(on, failed, wide)
    }

    // ------------------------------------------------------------ what's written on the pictures (text reader)

    /** Picture -> what the text reader found written on it. Kept on the TV (a picture is read once). */
    private val writings = ConcurrentHashMap<String, Writing>()
    /**
     * Pictures read by an earlier version, which didn't look for a title written twice or for writing it
     * can't read: read again when a card shows them (their answer counts meanwhile).
     */
    private val oldWritings: MutableSet<String> = ConcurrentHashMap.newKeySet()
    /** Where earlier versions kept them: moved into the database once. */
    private val writingFile = cacheDir?.resolve("titletext.json")

    /**
     * Picture -> which of its corners have writing in them ([Corners]: where a card's label mustn't go). Known for
     * pictures read since 1.41.
     */
    private val writingCorners = ConcurrentHashMap<String, Int>()

    /** What's written on the picture at [url], when it was read already (null = not read yet). */
    fun writing(url: String): Writing? = writings[url]

    /** Which corners of the picture at [url] have writing in them ([Corners]); null = not known. */
    fun cornersOf(url: String): Int? = writingCorners[url]

    /** Read by an earlier version (see [oldWritings]). */
    fun writingIsOld(url: String): Boolean = url in oldWritings

    /** Notes what the text reader found on the picture at [url] (and in which of its [corners]). */
    fun noteWriting(url: String, w: Writing, corners: Int? = null) {
        val wasOld = oldWritings.remove(url)
        val newCorners = corners != null && writingCorners.put(url, corners) != corners
        if (writings.put(url, w) != w || wasOld || newCorners) changed(TEXT, url)
    }

    /**
     * Saved as the reader's version + a letter ([READER] now) + (since 1.41) its corners as one character
     * ([CORNERS_FROM] + the corners' bits, since 1.42: corners as wide as a card's badge; 1.41's narrower ones, one
     * hex digit, are read again when a card needs them); anything else was read by an earlier version of the reader
     * (it's read again before a card uses it: each version reads titles better, 1.40's "written twice").
     */
    private fun writingOf(code: String): Writing? = when (if (code.length >= 2 && code[0].isDigit()) code[1] else code.firstOrNull()) {
        'B' -> Writing.BIG; 'S' -> Writing.SMALL; 'N' -> Writing.NONE; 'T' -> Writing.TWICE; 'O' -> Writing.OTHER
        else -> null
    }

    private fun isCurrent(code: String) = code.length in 2..3 && code.startsWith(READER)

    private fun cornersIn(code: String): Int? =
        code.takeIf { it.length == 3 && isCurrent(it) }?.get(2)?.let { c -> (c - CORNERS_FROM).takeIf { it in 0..15 } }

    private fun letterOf(w: Writing) = when (w) { Writing.BIG -> "B"; Writing.SMALL -> "S"; Writing.NONE -> "N"; Writing.TWICE -> "T"; Writing.OTHER -> "O" }

    private fun readWritings() {
        runCatching {
            val j = JSONObject(writingFile?.takeIf { it.exists() }?.readText() ?: return@runCatching)
            j.keys().forEach { k ->
                val code = j.optString(k)
                val w = writingOf(code) ?: return@forEach
                val url = unpack(k)
                if (writings.putIfAbsent(url, w) == null && !isCurrent(code)) oldWritings.add(url)
            }
        }
    }

    /** Titles' stories on TMDB ("e:"/"a:" + show id; "" = none), asked only when Cinemana has none. */
    private val stories = ConcurrentHashMap<String, String>()

    /** Known now (no waiting): the title's story on TMDB, when it was asked for this session. */
    fun cachedStory(video: Video, arabic: Boolean): String? = stories[(if (arabic) "a:" else "e:") + video.showId]?.ifEmpty { null }

    /**
     * A title's story from TMDB, for a title Cinemana has none for ([arabic]: in Arabic, else in English).
     * Null when there's none (or TMDB can't be reached).
     */
    suspend fun story(video: Video, isShow: Boolean, arabic: Boolean): String? {
        if (key.isBlank()) return null
        val k = (if (arabic) "a:" else "e:") + video.showId
        stories[k]?.let { return it.ifEmpty { null } }
        val found = gate.withPermit {
            withContext(Dispatchers.IO) {
                attempt {
                    val (kind, id) = findOnTmdb(video, isShow) ?: return@attempt ""
                    fun overview(lang: String) = get("https://api.themoviedb.org/3/$kind/$id?language=$lang")
                        ?.let { JSONObject(it).optString("overview").trim().takeIf { o -> o != "null" } }.orEmpty()
                    overview(if (arabic) "ar" else "en").ifEmpty { if (arabic) overview("en") else "" }
                }.getOrNull()
            }
        } ?: return null
        stories[k] = found
        return found.ifEmpty { null }
    }

    /**
     * The name to show for a title on cards and at the top of pages: TMDB's (in Arabic with Arabic
     * titles, when TMDB has one), else Cinemana's own. Known now (no waiting).
     */
    fun cleanName(video: Video, arabic: Boolean): String {
        val art = arts[video.showId]
        val tmdb = if (arabic) art?.nameAr else art?.name
        return tmdb?.takeIf { it.isNotBlank() } ?: video.title(arabic)
    }

    /**
     * The title's card pictures on TMDB, and its names there (empty when it isn't found). One answer
     * holds its details, its pictures and its names in other languages. Throws when TMDB can't be reached.
     */
    private fun tmdbArt(video: Video, isShow: Boolean): CardArt {
        val (kind, tmdbId) = findOnTmdb(video, isShow)
            ?: video.takeIf { !it.isEpisode && imdbOf(it) == null }?.let { findOnTmdb(it, !isShow) }
            ?: run { noteFoundOn(video.showId, ""); return CardArt() }
        noteFoundOn(video.showId, "$kind/$tmdbId")
        val j = if (kind == "collection") {
            // a collection's details come without its pictures: asked for on their own
            val c = JSONObject((collection(tmdbId) ?: return CardArt()).toString())
            val images = get("https://api.themoviedb.org/3/collection/$tmdbId/images?include_image_language=en,ar,null,xx")
            c.put("images", images?.let { JSONObject(it) } ?: JSONObject())
        } else JSONObject(
            get("https://api.themoviedb.org/3/$kind/$tmdbId?append_to_response=images,translations&include_image_language=en,ar,null,xx")
                ?: return CardArt()
        )
        if (kind != "collection") noteLanguage(video, j, full = true)
        val images = j.optJSONObject("images") ?: JSONObject()
        fun list(name: String) = images.optJSONArray(name)?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } }.orEmpty()
            .filter { it.optString("file_path").startsWith("/") }
        fun lang(o: JSONObject) = if (o.isNull("iso_639_1")) "" else o.optString("iso_639_1").let { if (it == "null" || it == "xx") "" else it }
        // the best liked first (TMDB's votes), then the most voted, then the sharpest
        val best = compareByDescending<JSONObject> { if (it.optInt("vote_count") > 0) it.optDouble("vote_average") else 0.0 }
            .thenByDescending { it.optInt("vote_count") }.thenByDescending { it.optInt("width") }
        // wide pictures sharp enough for a card; the ones marked with a language have the title written on them
        val wide = list("backdrops").filter { it.optInt("width") >= 780 }
        fun wideOf(l: String) = wide.filter { lang(it) == l }.sortedWith(best).firstOrNull()
            ?.let { "https://image.tmdb.org/t/p/w780" + it.optString("file_path") }.orEmpty()
        // logos: the best rated one light enough to read over a dark picture (a few are black)
        val logos = list("logos")
        fun logoOf(l: String) = logos.filter { lang(it) == l }.sortedWith(best).take(3)
            .map { it.optString("file_path").replace(SVG_END, ".png") }
            .firstOrNull { isLight("https://image.tmdb.org/t/p/w92$it") }
            ?.let { "https://image.tmdb.org/t/p/w300$it" }.orEmpty()
        val posters = list("posters")
        val poster = (posters.filter { lang(it) == "en" }.sortedWith(best) + posters.filter { lang(it) == "" }.sortedWith(best))
            .firstOrNull()?.let { "https://image.tmdb.org/t/p/w342" + it.optString("file_path") }.orEmpty()
        // Its names: in English (only when written in Latin letters: a title with no English name comes in
        // its own language) and in Arabic, from its translations (a collection: its name without the word
        // "Collection", and Cinemana's own Arabic name)
        val key = if (kind == "movie") "title" else "name"
        val en = (if (kind == "collection") collectionName(j) else j.optString(key).trim())
            .takeIf { it.isNotBlank() && it != "null" && latinName(it) }.orEmpty()
        val tr = j.optJSONObject("translations")?.optJSONArray("translations")
        val ar = tr?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } }.orEmpty()
            .firstOrNull { it.optString("iso_639_1") == "ar" }
            ?.optJSONObject("data")?.optString(key)?.trim()?.takeIf { it.isNotBlank() && it != "null" && arabicName(it) }.orEmpty()
        return CardArt(
            titled = wideOf("en"), titledAr = wideOf("ar"), scene = wideOf(""),
            logo = logoOf("en"), logoAr = logoOf("ar"), poster = poster, name = en, nameAr = ar,
        )
    }

    /** A name written in Latin letters (accents allowed), not in another alphabet. */
    private fun latinName(s: String) = s.any { it.isLetter() } && s.all { !it.isLetter() || it.code < 0x0250 }

    /** A name written in Arabic letters. */
    private fun arabicName(s: String) = s.any { it in '\u0600'..'\u06FF' }

    /** Whether a logo reads over a dark picture: its drawn part is light enough on average. */
    private fun isLight(url: String): Boolean = runCatching {
        val bytes = http.newCall(Request.Builder().url(url).build()).execute().use { r -> if (r.isSuccessful) r.body?.bytes() else null }
            ?: return false
        val bmp = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return false
        var sum = 0.0
        var n = 0
        val px = IntArray(bmp.width * bmp.height)
        bmp.getPixels(px, 0, bmp.width, 0, 0, bmp.width, bmp.height)
        bmp.recycle()
        for (c in px) {
            if ((c ushr 24) < 160) continue                  // see-through: not part of the logo
            val r = (c shr 16) and 0xFF; val g = (c shr 8) and 0xFF; val b = c and 0xFF
            sum += (0.299 * r + 0.587 * g + 0.114 * b) / 255.0
            n++
        }
        n > 0 && sum / n >= 0.27
    }.getOrDefault(false)

    private fun readArts() {
        runCatching {
            val j = JSONObject(artFile?.takeIf { it.exists() }?.readText() ?: return@runCatching)
            val m = j.optJSONObject("a") ?: return@runCatching
            val now = System.currentTimeMillis()
            val version = j.optInt("v", 1)
            m.keys().forEach { k ->
                val a = m.optJSONArray(k) ?: return@forEach
                fun s(i: Int) = unpack(a.optString(i))
                val art = CardArt(s(0), s(1), s(2), s(3), s(4), s(5), a.optString(6), a.optString(7), at = a.optLong(8))
                if (fresh(art, version, now)) arts.putIfAbsent(k, art)
            }
        }
    }

    /** A saved card look still used: not one an older version's search found no wide picture for, and not old. */
    private fun fresh(art: CardArt, version: Int, now: Long): Boolean {
        // looked for again: an older version's search found nothing, or no wide picture (it finds more now)
        if ((art.isEmpty || !art.hasWide) && version < ART_VERSION) return false
        // looked up again after a month; a title not found, after a week (the search gets better)
        val keep = if (art.isEmpty) 7L else 30L
        return now - art.at < keep * 24 * 3600_000L
    }

    /** Picture addresses are kept without TMDB's part every one shares. */
    private fun pack(url: String) = url.removePrefix(TMDB_IMAGES)
    private fun unpack(v: String) = when {
        v.isEmpty() || v == "null" -> ""
        v.startsWith("http") -> v
        else -> TMDB_IMAGES + v
    }

    // ------------------------------------------------------------ kept on the TV (a small database)

    private val store = SavedStore(keptFile(cacheDir, keepDir, "saved.db"))
    /** What changed since the last save: store -> keys. */
    private val dirty = ConcurrentHashMap<String, MutableSet<String>>()
    private val saveLock = Any()
    private var saveJob: kotlinx.coroutines.Job? = null
    private var savePending = false

    /** Notes a change to keep ([key] in [name]): saved a few seconds later, with the others made meanwhile. */
    private fun changed(name: String, key: String) {
        dirty.getOrPut(name) { ConcurrentHashMap.newKeySet() }.add(key)
        saveSoon()
    }

    private fun saveSoon() {
        synchronized(saveLock) {
            savePending = true
            if (saveJob?.isActive == true) return
            saveJob = scope.launch {
                while (true) {
                    kotlinx.coroutines.delay(5_000)
                    synchronized(saveLock) {
                        if (!savePending) { saveJob = null; return@launch }
                        savePending = false
                    }
                    attempt { save() }
                }
            }
        }
    }

    /** Saves what changed, now (the app goes to the background, where it may be closed). */
    fun saveNow() {
        scope.launch { attempt { save() } }
    }

    /** Writes what changed in one go; false when it couldn't (tried again with the next change). */
    @Synchronized private fun save(): Boolean {
        if (!store.works) { dirty.clear(); return false }
        val taken = HashMap<String, List<String>>()
        val rows = ArrayList<SavedStore.Change>()
        for ((name, keys) in dirty) {
            val now = keys.toList()
            if (now.isEmpty()) continue
            keys.removeAll(now.toSet())
            taken[name] = now
            now.forEach { k -> rows += row(name, k) }
        }
        if (rows.isEmpty() || store.write(rows)) return true
        taken.forEach { (name, keys) -> dirty.getOrPut(name) { ConcurrentHashMap.newKeySet() }.addAll(keys) }
        return false
    }

    /** A change as the database keeps it (no value: removed). */
    private fun row(name: String, k: String): SavedStore.Change {
        val now = System.currentTimeMillis()
        fun flag(set: Set<String>) = SavedStore.Change(name, k, if (k in set) "1" else null, now)
        return when (name) {
            ART -> arts[k].let { a ->
                SavedStore.Change(name, k, a?.let {
                    JSONArray(listOf(pack(it.titled), pack(it.titledAr), pack(it.scene), pack(it.logo), pack(it.logoAr), pack(it.poster), it.name, it.nameAr, ART_VERSION)).toString()
                }, a?.at ?: now)
            }
            TEXT -> SavedStore.Change(name, pack(k), writings[k]?.let { w ->
                letterOf(w).let { if (k in oldWritings) "1$it" else "$READER$it" + (writingCorners[k]?.let { c -> (CORNERS_FROM + c).toString() } ?: "") }
            }, now)
            LANG -> SavedStore.Change(name, k, languages[k], now)
            VOTES -> SavedStore.Change(name, k, votes[k]?.toString(), now)
            FIRST -> SavedStore.Change(name, k, firstShown[k]?.let { JSONArray(it).toString() }, now)
            CHECKED -> flag(checked)
            ACAST -> flag(arabicCast)
            KCAST -> flag(castChecked)
            TWIN -> flag(twins)
            LOOK -> SavedStore.Change(name, k, looks[k], now)
            EPNAMES -> SavedStore.Change(name, k, episodeNameModes[k], now)
            else -> SavedStore.Change(name, k, null, now)
        }
    }

    /** Everything kept on the TV, read once at start ([loadSaved]). */
    private fun readSaved() {
        if (!store.works || store.isEmpty()) {
            // the files earlier versions kept: moved into the database (once); only read when it can't be used
            readLanguages(); readFirst(); readArts(); readWritings()
            if (!store.works) return
            for ((name, keys) in listOf(
                LANG to languages.keys, CHECKED to checked, ACAST to arabicCast, KCAST to castChecked,
                FIRST to firstShown.keys, ART to arts.keys, TEXT to writings.keys,
            )) dirty.getOrPut(name) { ConcurrentHashMap.newKeySet() }.addAll(keys)
            if (save()) listOf(languageFile, oldPosterFile, artFile, oldArtFile, writingFile, firstFile).forEach { f -> runCatching { f?.delete() } }
            return
        }
        store.read(LANG, 6000).forEach { languages.putIfAbsent(it.key, it.value) }
        store.read(CHECKED, 6000).forEach { checked.add(it.key) }
        store.read(ACAST, 2000).forEach { arabicCast.add(it.key) }
        store.read(KCAST, 6000).forEach { castChecked.add(it.key) }
        store.read(TWIN, 2000).forEach { twins.add(it.key) }
        store.read(LOOK, 3000).forEach { looks.putIfAbsent(it.key, it.value) }
        store.read(EPNAMES, 2000).forEach { episodeNameModes.putIfAbsent(it.key, it.value) }
        store.read(VOTES, 6000).forEach { r -> r.value.toIntOrNull()?.let { votes.putIfAbsent(r.key, it) } }
        store.read(FIRST, 2000).forEach { r ->
            val a = runCatching { JSONArray(r.value) }.getOrNull() ?: return@forEach
            firstShown.putIfAbsent(r.key, (0 until a.length()).map { a.optString(it) }.filter { it.startsWith("http") })
        }
        val now = System.currentTimeMillis()
        store.read(ART, 6000).forEach { r ->
            val a = runCatching { JSONArray(r.value) }.getOrNull() ?: return@forEach
            fun s(i: Int) = unpack(a.optString(i))
            val art = CardArt(s(0), s(1), s(2), s(3), s(4), s(5), a.optString(6), a.optString(7), at = r.at)
            // an old one is dropped (looked up again when its card shows)
            if (fresh(art, a.optInt(8, 1), now)) arts.putIfAbsent(r.key, art) else changed(ART, r.key)
        }
        store.read(TEXT, 8000).forEach { r ->
            val w = writingOf(r.value) ?: return@forEach
            val url = unpack(r.key)
            if (writings.putIfAbsent(url, w) == null) {
                if (!isCurrent(r.value)) oldWritings.add(url)
                cornersIn(r.value)?.let { writingCorners[url] = it }
            }
        }
    }

    // ------------------------------------------------------------ is TMDB working? (Settings)

    /** "ok", "nokey" (none in this build), "badkey" (not accepted), "images" (pictures blocked) or "net:<reason>". */
    suspend fun check(): String = withContext(Dispatchers.IO) {
        if (key.isBlank()) return@withContext "nokey"
        val body = try {
            get("https://api.themoviedb.org/3/movie/550", fresh = true)
        } catch (e: Exception) {
            val m = e.message.orEmpty()
            return@withContext if ("HTTP 401" in m || "HTTP 403" in m) "badkey"
                else "net:" + (e.message ?: e.javaClass.simpleName).take(90)
        }
        val path = body?.let { attempt { JSONObject(it).optString("poster_path") }.getOrNull() }
            ?.takeIf { it.startsWith("/") } ?: return@withContext "ok"
        val pictures = attempt {
            http.newCall(Request.Builder().url("https://image.tmdb.org/t/p/w92$path").build()).execute().use { it.isSuccessful }
        }.getOrDefault(false)
        if (pictures) "ok" else "images"
    }

    private fun imdbOf(video: Video) = IMDB_ID.find(video.imdbUrlRef.orEmpty())?.value

    /** The show an episode's or season's IMDb id belongs to (TMDB id), from a /find answer. */
    private fun showOf(j: JSONObject): Int? =
        (j.optJSONArray("tv_episode_results")?.optJSONObject(0) ?: j.optJSONArray("tv_season_results")?.optJSONObject(0))
            ?.optInt("show_id")?.takeIf { it > 0 }

    /** What a search by name found: the title itself ([exact]), else, for a show, the one show whose name starts with it ([close]). */
    private class ByName(val exact: JSONObject?, val close: JSONObject?)

    /**
     * Found by English title: the same name, and a year that fits. A show's first year may be earlier than
     * the year Cinemana gives (often its newest season's); a movie's may be a year off (released at
     * different times in different places). The closest year wins.
     *
     * Not found under that name: one of the first results may know it under another name (Cinemana
     * often names anime in Japanese written in Latin letters: "Sousou no Frieren" is TMDB's "Frieren:
     * Beyond Journey's End"), checked in its other names, with the year. For a show, the one result
     * whose name only goes on after Cinemana's ("… The Origin" → "… The Origin - Advent of the Red
     * Comet"), in the right years, is kept as [ByName.close] (used when nothing surer is found).
     */
    private fun byEnglishName(name: String, year: Int?, isShow: Boolean): ByName? {
        val type = if (isShow) "tv" else "movie"
        val page = searchPage(type, name, null) ?: return null
        val results = page.results
        val want = plainName(name)
        fun named(o: JSONObject) = NAME_KEYS.any { k -> plainName(o.optString(k)) == want }
        fun closest(list: List<JSONObject>) = list.minByOrNull { o -> kotlin.math.abs((yearOf(o, isShow) ?: 0) - (year ?: 0)) }
        val same = results.filter(::named)
        if (year == null) return ByName(same.singleOrNull(), null)             // without a year only when there's no doubt
        closest(same.filter { yearFits(it, year, isShow) })?.let { return ByName(it, null) }
        for (o in results.filter { yearFits(it, year, isShow) }.take(3)) {
            if (otherNames(o, isShow).any { plainName(it) == want }) return ByName(o, null)
        }
        // a common name: the first page may be all other titles of that name (the best known first); a film is
        // searched again among that year's titles ([yearsAround])
        if (!isShow && page.more) for (y in yearsAround(year)) {
            val inYear = searchPage(type, name, null, y)?.results ?: continue
            closest(inYear.filter { yearFits(it, year, false) && named(it) })?.let { return ByName(it, null) }
        }
        val close = if (!isShow || want.length < 4) null
            else results.filter { o -> yearFits(o, year, isShow) && NAME_KEYS.any { k -> plainName(o.optString(k)).startsWith("$want ") } }.singleOrNull()
        return ByName(null, close)
    }

    /**
     * A long name TMDB doesn't know as written (anime in Japanese written in Latin letters: "Kimetsu no Yaiba
     * Movie: Mugen Ressha-hen" is TMDB's "Demon Slayer -Kimetsu no Yaiba- The Movie: Mugen Train"): searched
     * again by the part before ":" or " - " (without "Movie" / "Film"), and kept when a result in the right
     * years has the rest of the name in one of its names or other names; a show named twice ("Slam Dunk:
     * Suramu danku": its name, then said in Japanese) is the one show of the first part's name; else searched
     * by the rest, kept when a result has the first part in its names. Films have no TVmaze to fall back on,
     * so this is their other way in; shows try it after TVmaze and collections.
     */
    private fun byShorterName(name: String, year: Int?, isShow: Boolean): JSONObject? {
        year ?: return null
        val cut = Regex("""\s*(?::|\s[-–—]\s)\s*""").find(name) ?: return null
        val short = plainName(name.substring(0, cut.range.first))
            .replace(GEKIJOUBAN, "")
            .replace(MOVIE_AT_END, "").trim()
        val restText = name.substring(cut.range.last + 1).replace(Regex("""(?i)[-\s]hen$"""), "").trim()
        val rest = squeezed(restText)
        if (short.length < 4 || rest.length < 4) return null
        val type = if (isShow) "tv" else "movie"
        fun has(o: JSONObject, part: String) = NAME_KEYS.any { k -> squeezed(o.optString(k)).contains(part) }
        fun hasOther(o: JSONObject, part: String) = otherNames(o, isShow).any { squeezed(it).contains(part) }
        val byFirst = search(type, short, null)?.filter { yearFits(it, year, isShow) }.orEmpty()
        byFirst.firstOrNull { has(it, rest) }?.let { return it }
        byFirst.take(4).firstOrNull { hasOther(it, rest) }?.let { return it }
        if (isShow) byFirst.filter { o -> NAME_KEYS.any { k -> plainName(o.optString(k)) == short } }.singleOrNull()?.let { return it }
        if (rest.length < 8) return null                         // a short rest ("Part 2") says too little on its own
        val first = squeezed(short)
        val byRest = search(type, restText, null)?.filter { yearFits(it, year, isShow) }.orEmpty()
        byRest.firstOrNull { has(it, first) }?.let { return it }
        return byRest.take(3).firstOrNull { hasOther(it, first) }
    }

    /**
     * Found by Arabic name: titles named only in Arabic on Cinemana (dubbed copies: "أسمك" is Your Name;
     * Arabic films), searched in Arabic (TMDB looks through its translations too) and compared with the
     * Arabic spelling evened out ([arabicPlain]), with a year that fits; else in the other names of the first
     * results in the right years. [arabicOnly]: an Arabic-language title only (the Arabic version of a title
     * filmed twice).
     */
    private fun byArabicName(name: String, year: Int?, isShow: Boolean, arabicOnly: Boolean = false): JSONObject? {
        year ?: return null
        val want = arabicPlain(name)
        if (want.length < 2) return null
        val type = if (isShow) "tv" else "movie"
        fun fits(o: JSONObject) = yearFits(o, year, isShow) && (!arabicOnly || o.optString("original_language") == "ar")
        fun named(o: JSONObject) = NAME_KEYS.any { k -> arabicPlain(o.optString(k)) == want }
        fun closest(list: List<JSONObject>) = list.minByOrNull { o -> kotlin.math.abs((yearOf(o, isShow) ?: 0) - year) }
        fun knownAs(o: JSONObject) = otherNames(o, isShow).any { arabicPlain(it) == want }
        var more = false
        // as written, then as evened out (TMDB's search may not even out "أ" and "ا" itself)
        for (query in listOf(name, want).distinct()) {
            val page = searchPage(type, query, "ar") ?: continue
            more = more || page.more
            val results = page.results.filter(::fits)
            closest(results.filter(::named))?.let { return it }
            results.take(3).firstOrNull(::knownAs)?.let { return it }
        }
        // a common name ("الرسالة" is The Letter, The Message…): the first page may be all other titles of that name,
        // the best known first; a film is searched again among that year's titles ([yearsAround])
        if (isShow || !more) return null
        for (y in yearsAround(year)) {
            val results = searchPage(type, name, "ar", y)?.results?.filter(::fits) ?: continue
            closest(results.filter(::named))?.let { return it }
            results.take(2).firstOrNull(::knownAs)?.let { return it }
        }
        return null
    }

    /**
     * A film its name doesn't find ("الرسالة" is many films' name; TMDB's search doesn't bring The Message up), found
     * through the people Cinemana lists for it: its director, then its first two actors, looked up on TMDB as
     * Cinemana writes them (TMDB knows people by their other names too: Moustapha Akkad is also مصطفى العقاد), and
     * their films in the right years ([yearFits]): for an Arabic cast, the Arabic-language one (named as Cinemana
     * names it, else the only one: a title filmed twice in English and Arabic is its Arabic version); then one named
     * so; else a director's only film those years. Each person: the first two people TMDB finds by that name.
     */
    private fun byPeople(video: Video, year: Int?): JSONObject? {
        year ?: return null
        val cast = runCatching { video.cast }.getOrNull().orEmpty()
        val directors = cast.filter { it.role == "Director" }.map { tidyName(it.name) }
        val actors = cast.filter { it.role == "Actor" }.map { tidyName(it.name) }.take(2)
        val people = (directors.map { it to true } + actors.map { it to false })
            .filter { (n, _) -> n.length >= 4 }.distinctBy { it.first }.take(3)
        if (people.isEmpty()) return null
        val wantAr = arabicTitle(video)?.let(::arabicPlain)?.takeIf { it.length >= 2 }
        val wantEn = video.enTitle?.let(::tidyName)?.takeIf { it.isNotBlank() && latinName(it) }?.let(::plainName)
        fun named(o: JSONObject) = NAME_KEYS.any { k ->
            val n = o.optString(k)
            n.isNotBlank() && ((wantAr != null && arabicPlain(n) == wantAr) || (wantEn != null && plainName(n) == wantEn))
        }
        val arabic = hasArabicCast(video)
        fun ar(o: JSONObject) = o.optString("original_language") == "ar"
        for ((name, directed) in people) {
            for (person in search("person", name, null).orEmpty().take(2)) {
                val id = person.optInt("id").takeIf { it > 0 } ?: continue
                val credits = JSONObject(get("https://api.themoviedb.org/3/person/$id/movie_credits?language=ar") ?: continue)
                val list = credits.optJSONArray(if (directed) "crew" else "cast") ?: continue
                val films = (0 until list.length()).mapNotNull { list.optJSONObject(it) }
                    .filter { (!directed || it.optString("job") == "Director") && it.optInt("id") > 0 && yearFits(it, year, false) }
                    .distinctBy { it.optInt("id") }
                if (films.isEmpty()) continue
                // an Arabic cast: the Arabic-language film (named so, else the only one: The Message's Arabic version,
                // its English one aside), then any named so; a director's only film those years (an actor's only one
                // could be another person's of the same name)
                val arFilms = if (arabic) films.filter(::ar) else emptyList()
                arFilms.firstOrNull(::named)?.let { return it }
                arFilms.singleOrNull()?.let { return it }
                films.firstOrNull(::named)?.let { return it }
                if (directed) films.singleOrNull()?.let { return it }
            }
        }
        return null
    }

    /** Cinemana's Arabic name, without words like "dubbed" (null when it has no Arabic letters). */
    private fun arabicTitle(video: Video): String? =
        video.arTitle?.let(::tidyName)?.split(NAME_PARTS)?.filter { it.isNotBlank() && it !in NOT_NAME }?.joinToString(" ")
            ?.takeIf { arabicName(it) }

    private val NOT_NAME = setOf("مدبلج", "مدبلجة", "مترجم", "مترجمة", "دبلجة")

    private val NAME_KEYS = listOf("name", "original_name", "title", "original_title")

    /** TMDB's search results (the first page), in [language] when given. */
    private fun search(type: String, query: String, language: String?): List<JSONObject>? = searchPage(type, query, language)?.results

    /** A search's first page, and whether TMDB found more titles than it holds ([more]). */
    private class Page(val results: List<JSONObject>, val more: Boolean)

    /**
     * [search]'s first page (20 titles, the best known first). [year]: films with a release that year only
     * (TMDB's `year`: any of a film's release dates, in any country).
     */
    private fun searchPage(type: String, query: String, language: String?, year: Int? = null): Page? {
        val url = "https://api.themoviedb.org/3/search/$type?query=" + java.net.URLEncoder.encode(query, "UTF-8") +
            (language?.let { "&language=$it" } ?: "") + (year?.let { "&year=$it" } ?: "")
        val j = JSONObject(get(url) ?: return null)
        val arr = j.optJSONArray("results") ?: return null
        val results = (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
        return Page(results, j.optInt("total_results") > results.size)
    }

    private fun yearOf(o: JSONObject, isShow: Boolean) = o.optString(if (isShow) "first_air_date" else "release_date").take(4).toIntOrNull()

    private fun yearFits(o: JSONObject, year: Int, isShow: Boolean) =
        yearOf(o, isShow)?.let { y -> if (isShow) y in (year - 15)..(year + 1) else kotlin.math.abs(y - year) <= 1 } == true

    /** A title's other names on TMDB (alternative titles). Throws when TMDB can't be reached. */
    private fun otherNames(o: JSONObject, isShow: Boolean): List<String> {
        val id = o.optInt("id").takeIf { it > 0 } ?: return emptyList()
        val type = if (isShow) "tv" else "movie"
        val list = JSONObject(get("https://api.themoviedb.org/3/$type/$id/alternative_titles") ?: return emptyList())
            .optJSONArray(if (isShow) "results" else "titles") ?: return emptyList()
        return (0 until list.length()).mapNotNull { list.optJSONObject(it)?.optString("title")?.takeIf { t -> t.isNotBlank() } }
    }

    /**
     * An Arabic name evened out for comparing: no short vowels or stretching, the different alifs as one
     * (أ إ آ ٱ → ا), ة → ه, ى → ي, ؤ → و, ئ → ي, Arabic digits as 0–9, and plain words ("أسمك" = "اسمك").
     */
    private fun arabicPlain(t: String): String {
        val b = StringBuilder(t.length)
        for (c in t.lowercase()) {
            when (c) {
                in '\u064B'..'\u065F', '\u0670', '\u0640' -> {}
                'أ', 'إ', 'آ', 'ٱ' -> b.append('ا')
                'ة' -> b.append('ه')
                'ى', 'ئ' -> b.append('ي')
                'ؤ' -> b.append('و')
                in '٠'..'٩' -> b.append('0' + (c - '٠'))
                else -> b.append(if (c.isLetterOrDigit()) c else ' ')
            }
        }
        return b.toString().replace(SPACES, " ").trim()
    }

    /** Letters and digits only, without accents ("Mugen Ressha-hen" → "mugenresshahen"). */
    private fun squeezed(t: String) =
        java.text.Normalizer.normalize(t, java.text.Normalizer.Form.NFD).replace(MARKS, "")
            .lowercase().replace(NON_WORD, "")

    /** A name reduced to plain words for comparing ("Frieren: Beyond Journey's End" → "frieren beyond journeys end"). */
    private fun plainName(t: String) = t.lowercase().replace(APOSTROPHES, "").replace(NON_WORD, " ").trim()

    /**
     * A show TMDB doesn't find by its name on Cinemana: TVmaze's looser search finds it (by its name or
     * one of its other names, in the right years), and says its IMDb or TheTVDB number, which TMDB knows
     * (as a show, or as one of the films of a collection: a show made of films, see [collectionOfMovie]).
     */
    private fun findThroughTvmaze(video: Video): Pair<String, Int>? {
        val ids = runCatching { tvmaze.externalIds(video) }.getOrNull() ?: return null
        fun from(body: String?): Pair<String, Int>? {
            val j = JSONObject(body ?: return null)
            j.optJSONArray("tv_results")?.optJSONObject(0)?.takeIf { it.optInt("id") > 0 }?.let { noteLanguage(video, it); return "tv" to it.optInt("id") }
            val movie = j.optJSONArray("movie_results")?.optJSONObject(0)?.optInt("id")?.takeIf { it > 0 } ?: return null
            return collectionOfMovie(movie)?.let { "collection" to it }
        }
        ids.first?.let { imdb -> from(get("https://api.themoviedb.org/3/find/$imdb?external_source=imdb_id"))?.let { return it } }
        ids.second?.let { tvdb -> from(get("https://api.themoviedb.org/3/find/$tvdb?external_source=tvdb_id"))?.let { return it } }
        return null
    }

    // ------------------------------------------------------------ collections (shows made of films)

    /**
     * Some shows on Cinemana are a set of films on TMDB, gathered in a collection ("Mobile Suit Gundam:
     * The Origin" is TMDB's "… The Origin Collection", films I to VI): its pictures are the title's, and
     * its films, in order, are the show's episodes. Kept for the session.
     */
    private val collections = ConcurrentHashMap<Int, JSONObject>()

    /** The collection's details (its name, story and films), or null. Throws when TMDB can't be reached. */
    private fun collection(id: Int): JSONObject? {
        collections[id]?.let { return it }
        val j = JSONObject(get("https://api.themoviedb.org/3/collection/$id") ?: return null)
        collections[id] = j
        return j
    }

    /** The collection's films, in the order they came out (the ones without a date last). */
    private fun collectionParts(id: Int): List<JSONObject> {
        val parts = collection(id)?.optJSONArray("parts") ?: return emptyList()
        return (0 until parts.length()).mapNotNull { parts.optJSONObject(it) }
            .filter { it.optInt("id") > 0 }
            .sortedWith(compareBy<JSONObject> { it.optString("release_date").ifBlank { "9999" } })
    }

    /** A collection's own name, without the word "Collection" ("Mobile Suit Gundam: The Origin"). */
    private fun collectionName(j: JSONObject): String =
        j.optString("name").trim().takeIf { it != "null" }.orEmpty().replace(COLLECTION_AT_END, "").trim()

    /**
     * The collection a film belongs to, for a show TMDB knows only as films. Null when it isn't part of
     * one. Throws when TMDB can't be reached.
     */
    private fun collectionOfMovie(movieId: Int): Int? =
        get("https://api.themoviedb.org/3/movie/$movieId")?.let { JSONObject(it).optJSONObject("belongs_to_collection")?.optInt("id")?.takeIf { id -> id > 0 } }

    /**
     * A show found as a collection by its name: the collection named like the show ("… Collection"),
     * whose first film came out in the right years.
     */
    private fun findCollection(video: Video): Int? {
        val name = video.enTitle?.trim()?.takeIf { it.isNotBlank() } ?: return null
        val year = video.year?.take(4)?.toIntOrNull()
        val body = get("https://api.themoviedb.org/3/search/collection?query=" + java.net.URLEncoder.encode(name, "UTF-8")) ?: return null
        val arr = JSONObject(body).optJSONArray("results") ?: return null
        val want = plainName(name)
        val same = (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
            .filter { o -> listOf("name", "original_name").any { k -> plainName(collectionName(JSONObject().put("name", o.optString(k)))) == want } }
            .mapNotNull { it.optInt("id").takeIf { id -> id > 0 } }
        if (year == null) return same.singleOrNull()
        return same.take(2).firstOrNull { id ->
            val first = collectionParts(id).firstOrNull()?.optString("release_date")?.take(4)?.toIntOrNull()
            first != null && first in (year - 15)..(year + 1)
        }
    }

    /**
     * A film's name as an episode of its collection: what comes after the collection's name and the
     * film's number ("Mobile Suit Gundam: The Origin II - Artesia's Sorrow" → "Artesia's Sorrow").
     */
    private fun partName(title: String, collection: String): String {
        if (collection.isBlank() || !title.startsWith(collection, ignoreCase = true)) return title
        val rest = title.substring(collection.length).replace(Regex("""^\s*(?:(?:[IVXLC]+|\d+)\b)?\s*[-–—:]?\s*"""), "").trim()
        return rest.ifBlank { title }
    }

    // ------------------------------------------------------------ episodes: lengths, names, pictures (TMDB)

    private val episodeData = ConcurrentHashMap<String, TmdbEpisodes>()
    private val minutesDir = cacheDir?.resolve("lengths")?.apply { mkdirs() }

    /**
     * How long a show's episodes run, in minutes ("season:episode"), as TMDB lists them, for its
     * [seasons]. Empty = none known; null = no key in this build, or TMDB not reachable (asked again next time).
     */
    suspend fun episodeMinutes(show: Video, seasons: Set<Int>): Map<String, Int>? = episodes(show, seasons)?.minutes

    /** Known now (no waiting): the lengths already looked up for [showId] while the app runs. */
    fun cachedMinutes(showId: String): Map<String, Int>? = episodeData[showId]?.minutes

    /**
     * A show's episodes on TMDB, for its [seasons]: their lengths, names and pictures ("season:episode";
     * a show made of films: its collection's films in order, as season 1). One question per season, kept
     * on the TV for a week. Null = no key in this build, or TMDB not reachable (asked again next time).
     */
    suspend fun episodes(show: Video, seasons: Set<Int>): TmdbEpisodes? {
        val wanted = seasons.filter { it > 0 }.toSet()
        if (key.isBlank() || wanted.isEmpty()) return null
        episodeData[show.id]?.let { return it }
        return withContext(Dispatchers.IO) {
            val f = minutesDir?.resolve("${show.id}.json")
            val saved = attempt { f?.takeIf { it.exists() }?.let { JSONObject(it.readText()) } }.getOrNull()
            val asked = saved?.optJSONArray("s")?.let { a -> (0 until a.length()).map { a.optInt(it) }.toSet() }.orEmpty()
            fun map(name: String) = saved?.optJSONObject(name)?.let { o -> o.keys().asSequence().associateWith { o.optString(it) } }.orEmpty()
            val savedData = TmdbEpisodes(
                map("m").mapNotNull { (k, v) -> v.toIntOrNull()?.let { k to it } }.toMap(),
                map("n"), map("i").mapValues { unpack(it.value) },
            )
            // (copies from before names and pictures were kept, or before the seasons around Cinemana's were
            // asked too, are asked again once)
            val fresh = saved != null && saved.optInt("v") >= 4 && System.currentTimeMillis() - saved.optLong("at") < 7 * 24 * 3600_000L
            if (fresh && asked.containsAll(wanted)) { episodeData[show.id] = savedData; return@withContext savedData }
            val got = attempt { fetchEpisodes(show, wanted) }.getOrNull()
                ?: return@withContext savedData.takeIf { saved != null }
            episodeData[show.id] = got
            attempt {
                f?.writeText(
                    JSONObject().put("at", System.currentTimeMillis()).put("v", 4).put("s", JSONArray(wanted.toList()))
                        .put("m", JSONObject(got.minutes as Map<*, *>)).put("n", JSONObject(got.names as Map<*, *>))
                        .put("i", JSONObject(got.stills.mapValues { pack(it.value) } as Map<*, *>)).toString(),
                )
            }
            got
        }
    }

    /** Known now (no waiting): the episodes already looked up for [showId] while the app runs. */
    fun cachedEpisodes(showId: String): TmdbEpisodes? = episodeData[showId]

    /**
     * TMDB's episodes, all seasons at once (a few at a time), so a show with many seasons isn't slower. The
     * seasons TMDB has around Cinemana's come too (up to 3 either side), so a shifted numbering can be lined
     * up (SeasonMatch).
     */
    private suspend fun fetchEpisodes(show: Video, seasons: Set<Int>): TmdbEpisodes = kotlinx.coroutines.coroutineScope {
        val none = TmdbEpisodes(emptyMap(), emptyMap(), emptyMap())
        val (kind, tmdbId) = gate.withPermit { findOnTmdb(show, true) } ?: return@coroutineScope none
        if (kind == "collection") return@coroutineScope gate.withPermit { collectionEpisodes(tmdbId) }
        if (kind != "tv") return@coroutineScope none
        val listed = gate.withPermit { get("https://api.themoviedb.org/3/tv/$tmdbId") }
            ?.let { body -> attempt { JSONObject(body).optJSONArray("seasons") }.getOrNull() }
            ?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it)?.optInt("season_number", -1) }.filter { it > 0 } }
        val low = seasons.min() - 3
        val high = seasons.max() + 3
        val ask = listed?.filter { it in low..high }?.toSet() ?: seasons
        val minutes = HashMap<String, Int>(); val names = HashMap<String, String>(); val stills = HashMap<String, String>()
        val count = HashMap<Int, Int>()
        ask.sorted().take(40).map { s ->
            async(Dispatchers.IO) {
                val body = gate.withPermit { get("https://api.themoviedb.org/3/tv/$tmdbId/season/$s") }
                s to body?.let { attempt { JSONObject(it).optJSONArray("episodes") }.getOrNull() }
            }
        }.forEach { part ->
            val (s, arr) = part.await()
            if (arr != null) for (i in 0 until arr.length()) {
                val e = arr.optJSONObject(i) ?: continue
                val n = e.optInt("episode_number").takeIf { it > 0 } ?: continue
                val k = "$s:$n"
                count[s] = (count[s] ?: 0) + 1
                e.optInt("runtime").takeIf { it > 0 }?.let { minutes[k] = it }
                e.optString("name").trim().takeIf { it.isNotBlank() && it != "null" && latinName(it) && !GENERIC_NAME.matches(it) }?.let { names[k] = it }
                e.optString("still_path").takeIf { it.startsWith("/") }?.let { stills[k] = "https://image.tmdb.org/t/p/w780$it" }
            }
        }
        // seasons with (almost) no English names (an anime TMDB names only in Japanese: Captain Tsubasa): their
        // Arabic names, when TMDB has them
        count.filter { (s, n) -> names.keys.count { it.startsWith("$s:") } * 2 < n }.keys.map { s ->
            async(Dispatchers.IO) {
                val body = gate.withPermit { attempt { get("https://api.themoviedb.org/3/tv/$tmdbId/season/$s?language=ar") }.getOrNull() }
                s to body?.let { attempt { JSONObject(it).optJSONArray("episodes") }.getOrNull() }
            }
        }.forEach { part ->
            val (s, arr) = part.await()
            if (arr != null) for (i in 0 until arr.length()) {
                val e = arr.optJSONObject(i) ?: continue
                val n = e.optInt("episode_number").takeIf { it > 0 } ?: continue
                e.optString("name").trim().takeIf { it.isNotBlank() && arabicName(it) && !GENERIC_NAME_AR.matches(it) }
                    ?.let { names.putIfAbsent("$s:$n", it) }
            }
        }
        TmdbEpisodes(minutes, names, stills)
    }

    /** A collection's films as a show's episodes: season 1, in the order they came out (names, pictures). */
    private fun collectionEpisodes(id: Int): TmdbEpisodes {
        val base = collectionName(collection(id) ?: return TmdbEpisodes(emptyMap(), emptyMap(), emptyMap()))
        val names = HashMap<String, String>(); val stills = HashMap<String, String>()
        collectionParts(id).forEachIndexed { i, part ->
            val k = "1:${i + 1}"
            part.optString("title").trim().takeIf { it.isNotBlank() && it != "null" }?.let { names[k] = partName(it, base) }
            part.optString("backdrop_path").takeIf { it.startsWith("/") }?.let { stills[k] = "https://image.tmdb.org/t/p/w780$it" }
        }
        return TmdbEpisodes(emptyMap(), names, stills)
    }

    // ------------------------------------------------------------ cast photos (TMDB)

    private val castPhotoCache = ConcurrentHashMap<String, Map<String, String>>()
    private val castNameCache = ConcurrentHashMap<String, Map<String, String>>()

    /**
     * Photos of the title's cast and crew on TMDB, by [personKey] of their names, for the people Cinemana
     * has no photo of. Empty = none found; null = no key in this build, or TMDB not reachable. Their full
     * names come with them ([castNames]).
     */
    suspend fun castPhotos(video: Video, isShow: Boolean): Map<String, String>? {
        if (key.isBlank()) return null
        castPhotoCache[video.showId]?.let { return it }
        return gate.withPermit {
            withContext(Dispatchers.IO) {
                val names = HashMap<String, String>()
                attempt {
                    val (kind, id) = findOnTmdb(video, isShow) ?: return@attempt emptyMap<String, String>()
                    val url = when (kind) {
                        "tv" -> "https://api.themoviedb.org/3/tv/$id/aggregate_credits"
                        "movie" -> "https://api.themoviedb.org/3/movie/$id/credits"
                        else -> return@attempt emptyMap<String, String>()
                    }
                    val j = JSONObject(get(url) ?: return@attempt emptyMap<String, String>())
                    val out = HashMap<String, String>()
                    for (part in listOf("cast", "crew")) {
                        val a = j.optJSONArray(part) ?: continue
                        for (i in 0 until a.length()) {
                            val p = a.optJSONObject(i) ?: continue
                            val own = listOf(p.optString("name"), p.optString("original_name")).filter { it.isNotBlank() && it != "null" }
                            // names of two words or more (a name Cinemana splits in two is joined into it: joinSplitNames)
                            own.forEach { n -> if (' ' in n.trim()) personKey(n).takeIf { it.isNotEmpty() }?.let { names.putIfAbsent(it, n.trim()) } }
                            val photo = p.optString("profile_path").takeIf { it.startsWith("/") } ?: continue
                            for (n in own) {
                                personKey(n).takeIf { it.isNotEmpty() }?.let { out.putIfAbsent(it, "https://image.tmdb.org/t/p/w185$photo") }
                            }
                        }
                    }
                    findSplitNames(video, names, out)
                    out as Map<String, String>
                }.getOrNull()?.also {
                    if (castPhotoCache.size > 60) { castPhotoCache.clear(); castNameCache.clear() }
                    castPhotoCache[video.showId] = it
                    castNameCache[video.showId] = names
                }
            }
        }
    }

    /** The full names of the title's cast and crew on TMDB, by [personKey] (looked up with [castPhotos]); null: not yet. */
    fun castNames(showId: String): Map<String, String>? = castNameCache[showId]

    /**
     * Cinemana's people listed in two halves that the title's credits on TMDB don't name (a series keeps its
     * directors per episode there: Gundam The Origin's "Imanishi" and "Takashi"): two one-word names of the same
     * role side by side are looked up as one person on TMDB, both ways round (a few at most per title). A person of
     * that very name, known there for that kind of work, joins them ([names], and their photo in [photos]).
     */
    private fun findSplitNames(video: Video, names: MutableMap<String, String>, photos: MutableMap<String, String>) {
        val department = mapOf("Director" to "Directing", "Actor" to "Acting")
        fun oneWord(n: String) = n.isNotBlank() && ' ' !in n.trim()
        val people = video.cast
        val pairs = people.zipWithNext()
            .filter { (a, b) -> a.role == b.role && a.role in department && oneWord(a.name) && oneWord(b.name) }
            .filter { (a, b) -> personKey(a.name + " " + b.name) !in names }
            .take(3)
        for ((a, b) in pairs) {
            val key = personKey(a.name + " " + b.name)
            val wanted = department.getValue(a.role)
            for (query in listOf(a.name.trim() + " " + b.name.trim(), b.name.trim() + " " + a.name.trim())) {
                val found = runCatching {
                    val res = JSONObject(get("https://api.themoviedb.org/3/search/person?include_adult=false&query=" +
                        java.net.URLEncoder.encode(query, "UTF-8")) ?: return@runCatching null).optJSONArray("results")
                    (0 until minOf(res?.length() ?: 0, 5)).mapNotNull { res?.optJSONObject(it) }.firstOrNull { p ->
                        personKey(p.optString("name")) == key && p.optString("known_for_department") == wanted
                    }
                }.getOrNull() ?: continue
                names[key] = found.optString("name").trim()
                found.optString("profile_path").takeIf { it.startsWith("/") }?.let { photos.putIfAbsent(key, "https://image.tmdb.org/t/p/w185$it") }
                break
            }
        }
    }

    // ------------------------------------------------------------ trailers (TMDB)

    /**
     * The title's trailers and teasers on YouTube, as TMDB lists them: in English or Arabic, else (when
     * there are none of those) in the title's own language (a Korean or Turkish show…).
     * Empty = none; null = no key in this build, or TMDB not reachable (asked again next time).
     */
    suspend fun trailerVideos(video: Video, isShow: Boolean): List<TmdbVideo>? {
        if (key.isBlank()) return null
        return gate.withPermit { withContext(Dispatchers.IO) { attempt { tmdbVideos(video, isShow) }.getOrNull() } }
    }

    private fun tmdbVideos(video: Video, isShow: Boolean): List<TmdbVideo> {
        val (found, foundId) = findOnTmdb(video, isShow)
            ?: video.takeIf { !it.isEpisode && imdbOf(it) == null }?.let { findOnTmdb(it, !isShow) }
            ?: return emptyList()
        // a collection: its first film's trailers
        val (kind, tmdbId) = if (found != "collection") found to foundId
            else "movie" to (collectionParts(foundId).firstOrNull()?.optInt("id") ?: return emptyList())
        val base = "https://api.themoviedb.org/3/$kind/$tmdbId"
        // the details come along: they say the title's own language
        val j = JSONObject(get("$base?append_to_response=videos&include_video_language=en,ar,null") ?: return emptyList())
        youtubeTrailers(j.optJSONObject("videos")).takeIf { it.isNotEmpty() }?.let { return it }
        val own = j.optString("original_language").takeIf { it.length == 2 && it != "en" && it != "ar" } ?: return emptyList()
        return youtubeTrailers(JSONObject(get("$base/videos?language=$own") ?: return emptyList()))
    }

    private fun youtubeTrailers(j: JSONObject?): List<TmdbVideo> {
        val arr = j?.optJSONArray("results") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }.mapNotNull { o ->
            val type = o.optString("type")
            val id = o.optString("key")
            if (!o.optString("site").equals("YouTube", ignoreCase = true) || (type != "Trailer" && type != "Teaser") ||
                !YOUTUBE_ID.matches(id)) null
            else TmdbVideo(id, o.optString("iso_639_1"), type == "Trailer", o.optBoolean("official"), o.optInt("size"), o.optString("published_at"))
        }
    }

    // ------------------------------------------------------------ TMDB

    /**
     * Background pictures from TMDB at their original size, sharpest first (then best rated); only
     * ones at least 1280 pixels wide. The ones with writing on them (marked with a language) are marked
     * as such (a title written on the picture looks odd behind the title's own logo). Empty = none;
     * throws when TMDB can't be reached.
     */
    private fun tmdb(video: Video, isShow: Boolean): List<Pic> {
        val kind = findOnTmdb(video, isShow) ?: return emptyList()
        val body = get("https://api.themoviedb.org/3/${kind.first}/${kind.second}/images?include_image_language=null,xx,en,ar")
            ?: return emptyList()
        val arr = JSONObject(body).optJSONArray("backdrops") ?: return emptyList()
        val all = (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
            .filter { it.optInt("width") >= 1280 && it.optString("file_path").startsWith("/") }
        fun clean(o: JSONObject) = o.isNull("iso_639_1") || o.optString("iso_639_1").let { it.isBlank() || it == "xx" || it == "null" }
        return all
            .sortedWith(compareByDescending<JSONObject> { clean(it) }.thenByDescending { it.optInt("width") }.thenByDescending { it.optDouble("vote_average") })
            .take(12)
            .map { Pic("https://image.tmdb.org/t/p/$backgroundSize" + it.optString("file_path"), it.optInt("width"), writing = !clean(it)) }
    }

    /**
     * Background pictures at the screen's size: on a TV 1280 wide or less, TMDB's 1280-wide copy (a much smaller
     * file, the same on that screen); else the original. (No screen to ask, as in the tests the build runs on a
     * computer: the original.)
     */
    private val backgroundSize =
        if (runCatching { android.content.res.Resources.getSystem().displayMetrics.widthPixels }.getOrDefault(0) in 1..1280) "w1280" else "original"
    private fun sized(url: String) = if (backgroundSize == "original") url else url.replace("/t/p/original/", "/t/p/$backgroundSize/")

    /** Titles found on TMDB this session ("show id:kind" → where), and the ones not found (when). */
    private val foundOn = ConcurrentHashMap<String, Pair<String, Int>>()
    private val notFound = ConcurrentHashMap<String, Long>()

    /**
     * ("movie" | "tv" | "collection", TMDB id): by IMDb id; else by name ([lookUp]). Remembered for the
     * session (the cards, the background, the trailers and the episodes' lengths all ask).
     */
    private fun findOnTmdb(video: Video, isShow: Boolean): Pair<String, Int>? {
        val memo = video.showId + ":" + isShow + ":" + (imdbOf(video) ?: "")
        foundOn[memo]?.let { return it }
        notFound[memo]?.let { if (System.currentTimeMillis() - it < 10 * 60_000L) return null }
        val found = lookUp(video, isShow)
        if (found != null) foundOn[memo] = found else notFound[memo] = System.currentTimeMillis()
        return found
    }

    private fun lookUp(video: Video, isShow: Boolean): Pair<String, Int>? {
        imdbOf(video)?.let { imdb -> byImdb(video, imdb, isShow)?.let { return it } }
        // by name (no IMDb id, or one TMDB doesn't know): English, then a show through TVmaze or as a collection
        // of films, then by a shorter name; then the Arabic name; then a show by the one close name
        val year = video.year?.take(4)?.toIntOrNull()
        val en = video.enTitle?.let(::tidyName)?.takeIf { it.isNotBlank() && latinName(it) }
        val english = en?.let { byEnglishName(it, year, isShow) }
        english?.exact?.let { return found(video, isShow, it) }
        if (isShow) {
            findThroughTvmaze(video)?.let { return it }
            findCollection(video)?.let { return "collection" to it }
        }
        en?.let { byShorterName(it, year, isShow) }?.let { return found(video, isShow, it) }
        arabicTitle(video)?.let { byArabicName(it, year, isShow) }?.let { return found(video, isShow, it) }
        if (!isShow) byPeople(video, year)?.let { return found(video, false, it) }
        return english?.close?.let { found(video, true, it) }
    }

    /** By IMDb id; null when TMDB doesn't know it (looked for by name then). */
    private fun byImdb(video: Video, imdb: String, isShow: Boolean): Pair<String, Int>? {
        val j = JSONObject(get("https://api.themoviedb.org/3/find/$imdb?external_source=imdb_id") ?: return null)
        val tv = j.optJSONArray("tv_results")?.optJSONObject(0)?.takeIf { it.optInt("id") > 0 }
        val movie = j.optJSONArray("movie_results")?.optJSONObject(0)?.takeIf { it.optInt("id") > 0 }
        // a show TMDB knows only as one of a collection's films: the collection
        if (isShow && tv == null && movie != null) collectionOfMovie(movie.optInt("id"))?.let { return "collection" to it }
        return when {
            isShow && tv != null -> found(video, true, tv)
            !isShow && movie != null -> found(video, false, movie)
            tv != null -> found(video, true, tv)
            movie != null -> found(video, false, movie)
            else -> showOf(j)?.let { "tv" to it }          // an episode's IMDb id: its show
        }
    }

    /**
     * The title found ([o]: a search or /find result), its language noted. A title filmed twice, in English
     * and in Arabic (The Message), whose cast on Cinemana is Arabic: noted as such ([twins]: never DUBBED),
     * and TMDB's Arabic-language one of the same name and year is used instead when it has wide pictures of
     * its own (The Message's has none: the English one's are kept).
     */
    private fun found(video: Video, isShow: Boolean, o: JSONObject): Pair<String, Int>? {
        // (TMDB not answering here fails the whole lookup, asked again later: never taken for "no twin")
        val twin = if (o.optString("original_language") != "en" || !hasArabicCast(video)) null
            else unlessOffline { arabicTitle(video)?.let { byArabicName(it, video.year?.take(4)?.toIntOrNull(), isShow, arabicOnly = true) } }
        // the other way round: Cinemana's copy is the Arabic version, found directly (The Message's has its own IMDb
        // entry), with no wide picture: the English version's pictures (same year, same director)
        val english = if (twin != null || isShow || o.optString("original_language") != "ar" || hasWide("movie", o.optInt("id"))) null
            else unlessOffline { englishTwin(video, o) }
        if ((twin != null || english != null) && twins.add(video.showId)) { changed(TWIN, video.showId); languageNews() }
        val pick = english
            ?: twin?.takeIf { it.optString("backdrop_path").startsWith("/") && hasWide(if (isShow) "tv" else "movie", it.optInt("id")) }
            ?: o
        val id = pick.optInt("id").takeIf { it > 0 } ?: return null
        noteLanguage(video, pick)
        return (if (isShow) "tv" else "movie") to id
    }

    /**
     * The English version of an Arabic film filmed twice ([o]: TMDB's Arabic entry): a film in English of the same
     * year, by the same director, named as the Arabic entry is in English (or as Cinemana names it), that has wide
     * pictures. Null when there's none.
     */
    private fun englishTwin(video: Video, o: JSONObject): JSONObject? {
        val year = yearOf(o, false) ?: video.year?.take(4)?.toIntOrNull() ?: return null
        val names = listOf(o.optString("title"), video.enTitle.orEmpty()).map { it.trim() }
            .filter { it.isNotBlank() && it != "null" && latinName(it) }.distinctBy { plainName(it) }
        if (names.isEmpty()) return null
        val directors = directorsOf(o.optInt("id")).ifEmpty { return null }
        for (n in names) {
            search("movie", n, null).orEmpty()
                .filter { it.optString("original_language") == "en" && it.optInt("id") != o.optInt("id") && yearOf(it, false) == year }
                .take(3)
                .firstOrNull { c -> directorsOf(c.optInt("id")).any { it in directors } && hasWide("movie", c.optInt("id")) }
                ?.let { return it }
        }
        return null
    }

    /** A film's directors on TMDB (their ids). */
    private fun directorsOf(id: Int): Set<Int> = if (id <= 0) emptySet() else unlessOffline {
        val crew = JSONObject(get("https://api.themoviedb.org/3/movie/$id/credits") ?: return emptySet()).optJSONArray("crew")
            ?: return emptySet()
        (0 until crew.length()).mapNotNull { crew.optJSONObject(it) }.filter { it.optString("job") == "Director" }
            .map { it.optInt("id") }.filter { it > 0 }.toSet()
    } ?: emptySet()

    /** Whether the title has a wide picture sharp enough for a card (as [tmdbArt] takes them). */
    private fun hasWide(kind: String, id: Int): Boolean = id > 0 && unlessOffline {
        val a = JSONObject(get("https://api.themoviedb.org/3/$kind/$id/images?include_image_language=en,ar,null,xx") ?: return false)
            .optJSONArray("backdrops") ?: return false
        (0 until a.length()).any { (a.optJSONObject(it)?.optInt("width") ?: 0) >= 780 }
    } == true

    /**
     * [block]'s answer, or null when it went wrong in a way that says nothing about the title (an answer it
     * couldn't read); TMDB or the internet not answering is passed on, so the lookup fails as a whole and is asked
     * again later, instead of being kept as "not there" (1.41: The Message's card kept without its English version's
     * wide pictures).
     */
    private inline fun <T> unlessOffline(block: () -> T): T? = try {
        block()
    } catch (e: java.io.IOException) {
        throw e
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e         // the lookup stopped: nothing known about the title either (until 1.65 kept as "not there")
    } catch (e: Exception) {
        null
    }

    /**
     * Body of a successful answer; null for "not found". Throws when TMDB can't be reached. Answers are kept
     * on the TV for a few days (Network.lookupHttp); [fresh]: asked again anyway (Settings' check).
     * Works with either kind of TMDB key: the short "API Key" or the long "Read Access Token".
     */
    private fun get(url: String, fresh: Boolean = false): String? {
        val token = key.startsWith("eyJ")
        val full = if (token) url else url + (if ('?' in url) "&" else "?") + "api_key=" + key
        val req = Request.Builder().url(full).header("Accept", "application/json")
            .apply { if (token) header("Authorization", "Bearer $key") }
            .apply { if (fresh) cacheControl(okhttp3.CacheControl.FORCE_NETWORK) }
            .build()
        http.newCall(req).execute().use { r ->
            if (r.code == 404) return null
            if (!r.isSuccessful) throw java.io.IOException("HTTP ${r.code}")
            return r.body?.string()
        }
    }

    private companion object {
        val YOUTUBE_ID = Regex("""[A-Za-z0-9_-]{11}""")
        const val TMDB_IMAGES = "https://image.tmdb.org/t/p/"
        /**
         * cardart2.json's format: 2 = saved by a version whose search also finds collections and close names;
         * 3 = also by Arabic names, by shorter film names, and by name when TMDB doesn't know the IMDb id;
         * 4 = also by shorter show names, and a title filmed twice keeps the version with wide pictures;
         * 5 = an Arabic film found directly with no wide picture takes its English version's (The Message);
         * 6 = pictures TMDB marks "no language" with "xx" (not only with none) count as plain ones (The Message's);
         * 7 = TMDB not answering half way through a lookup fails it (asked again later), never "no wide picture";
         * 8 = a film with a common name is searched again among its year's titles (The Message: "الرسالة");
         * 9 = a film found through its director (or actors), and a card with no wide picture of its own takes the
         * title page's saved pictures.
         * Titles an older version found nothing for (or no wide picture) are looked for again.
         */
        const val ART_VERSION = 9
        /** A card's pictures whose lookup failed are asked for again after this long (ms). */
        const val ART_RETRY_MS = 60_000L
        /** The text reader's version, saved with each answer (3 = 1.40: "written twice" with the same words). */
        const val READER = "3"
        /** The corners with writing in them are saved as this letter + their bits (1.42; see [cornersIn]). */
        const val CORNERS_FROM = 'g'
        /** The database's stores (see [row]). */
        const val ART = "art"; const val TEXT = "text"; const val LANG = "lang"; const val VOTES = "votes"; const val FIRST = "first"
        const val CHECKED = "checked"; const val ACAST = "acast"; const val KCAST = "kcast"; const val TWIN = "twin"
        const val LOOK = "look"; const val EPNAMES = "epnames"
        /** An entry with fewer votes on TMDB is little known (its details may be sloppy: see [isDubbed]). */
        const val LITTLE_KNOWN = 25
        /** An episode name that's only its number ("Episode 4"): not a name. */
        val GENERIC_NAME = Regex("""(?i)^(episode|chapter|part)\s*\d+$""")
        /** The same in Arabic ("الحلقة 1"). */
        val GENERIC_NAME_AR = Regex("""^(الحلقة|حلقة|الجزء)\s*[\d٠-٩]+$""")
        /** Countries whose films and shows are in Arabic (ISO 3166-1). */
        val ARAB_COUNTRIES = setOf(
            "AE", "BH", "DZ", "EG", "IQ", "JO", "KW", "LB", "LY", "MA", "OM", "PS", "QA", "SA", "SD", "SY", "TN", "YE",
        )
    }
}

/**
 * What a title's wide card is made from (TMDB; "" = none): wide pictures with the title written on
 * them ([titled], [titledAr]: English, Arabic), one without writing ([scene]), the title's logo
 * ([logo], [logoAr]: transparent, light enough for a dark picture), its [poster], and its names on TMDB
 * ([name], [nameAr]). [at]: when it was looked up. See [Backdrops.cardArt].
 */
class CardArt(
    val titled: String = "", val titledAr: String = "", val scene: String = "",
    val logo: String = "", val logoAr: String = "", val poster: String = "",
    val name: String = "", val nameAr: String = "",
    val at: Long = System.currentTimeMillis(),
) {
    val isEmpty: Boolean
        get() = titled.isEmpty() && titledAr.isEmpty() && scene.isEmpty() && logo.isEmpty() && logoAr.isEmpty() && poster.isEmpty()

    /** Has a wide picture (with or without the title written on it). */
    val hasWide: Boolean get() = titled.isNotEmpty() || titledAr.isNotEmpty() || scene.isNotEmpty()

    /**
     * The look a card gets, the same way for every title: the picture with the title written on it;
     * else the plain picture with the logo; else the plain picture with the name; else the poster.
     * [arabic] (Arabic titles, or a title in Arabic): the Arabic picture and logo come first.
     * [plainOnly]: cards whose bottom says where you are (Continue watching, History) never show a picture
     * with the title written on it (it would sit under the bar and the time): the plain picture with the
     * logo or the name small in the top corner, else the poster card.
     *
     * Checked against what is really written on the pictures ([read]: the text reader's answer for a
     * picture, null while it isn't known; no reader: TMDB's marks are trusted):
     *  - a picture marked as having the title on it is used only when the title is seen written big on
     *    it. Seen tiny, or not seen (too small or too fancy to read), the plain picture with the logo (or
     *    the name) comes first; without one, the picture with a tiny title gets the logo or the name like a
     *    plain one, and one where nothing was read keeps its mark (a drawn logo the reader can't read);
     *  - a picture with the title written in two places or more is never used;
     *  - a plain picture that turns out to have the title written big on it shows as it is (no logo or
     *    name added over the title). Big writing the reader can't read (Arabic letters) counts as the title
     *    on TMDB's Arabic picture with the title; on a plain picture, as the title only for a title made in
     *    Arabic ([ownArabic]: Wanees's Diaries, its Arabic title on its picture); for an Arabic copy of a
     *    foreign title it's other writing (a sign, Buzz Lightyear's box on Toy Story's), and the Arabic logo
     *    is added as usual.
     * [Decision.next]: the picture whose answer is still needed (the pick is final when it's null).
     */
    fun decide(arabic: Boolean, read: ((String) -> Writing?)?, plainOnly: Boolean = false, ownArabic: Boolean = false): Decision {
        val logoFor = if (arabic) logoAr.ifEmpty { logo } else logo
        val options = buildList {
            if (arabic) {
                if (titledAr.isNotEmpty() && !plainOnly) add(Option.Titled(titledAr))
                if (logoAr.isNotEmpty() && scene.isNotEmpty()) add(Option.Plain(scene, logoAr))
            }
            if (titled.isNotEmpty() && !plainOnly) add(Option.Titled(titled))
            if (scene.isNotEmpty()) add(Option.Plain(scene, logoFor))
        }
        var tiny: String? = null
        var unsure: String? = null
        for (o in options) {
            val answer = read?.invoke(o.picture)
            if (read != null && answer == null) return Decision(o.pick(), o.picture)      // asked: meanwhile as marked
            // big writing that can't be read is the title on an Arabic title's picture
            val big = answer == Writing.BIG || (arabic && answer == Writing.OTHER)
            when (o) {
                is Option.Titled -> when {
                    read == null || big -> return Decision(o.pick(), null)
                    answer == Writing.SMALL -> if (tiny == null) tiny = o.picture
                    answer == Writing.TWICE -> {}
                    else -> if (unsure == null) unsure = o.picture
                }
                is Option.Plain -> when {
                    answer == Writing.TWICE -> {}
                    answer == Writing.BIG || (ownArabic && answer == Writing.OTHER) ->
                        if (!plainOnly) return Decision(ArtPick(ArtKind.TITLED, o.picture), null)
                    else -> return Decision(o.pick(), null)
                }
            }
        }
        // no plain picture: one where no title was read keeps its mark; one with a tiny title gets the logo
        // (or the name) as on a plain one
        unsure?.let { return Decision(ArtPick(ArtKind.TITLED, it), null) }
        tiny?.let { return Decision(if (logoFor.isNotEmpty()) ArtPick(ArtKind.LOGO, it, logoFor) else ArtPick(ArtKind.SCENE, it), null) }
        return Decision(ArtPick(ArtKind.POSTER, poster), null)
    }

    private sealed class Option(val picture: String) {
        abstract fun pick(): ArtPick
        class Titled(picture: String) : Option(picture) { override fun pick() = ArtPick(ArtKind.TITLED, picture) }
        class Plain(picture: String, val logo: String) : Option(picture) {
            override fun pick() = if (logo.isNotEmpty()) ArtPick(ArtKind.LOGO, picture, logo) else ArtPick(ArtKind.SCENE, picture)
        }
    }

    /**
     * Every look the card can have, for choosing one by hand (Change picture), one per picture: the pictures with
     * the title written on them (not on cards whose bottom says where you are: [plainOnly]), the plain picture and
     * the title's [more] plain pictures (its backgrounds), each with the logo as the card puts it ([arabic]: the
     * Arabic one first; no logo: the name), then the poster card.
     */
    fun looks(arabic: Boolean, plainOnly: Boolean = false, more: List<String> = emptyList()): List<ArtPick> = buildList {
        val logoFor = if (arabic) logoAr.ifEmpty { logo } else logo
        fun plain(picture: String) = if (logoFor.isNotEmpty()) ArtPick(ArtKind.LOGO, picture, logoFor) else ArtPick(ArtKind.SCENE, picture)
        if (!plainOnly) {
            if (arabic && titledAr.isNotEmpty()) add(ArtPick(ArtKind.TITLED, titledAr))
            if (titled.isNotEmpty()) add(ArtPick(ArtKind.TITLED, titled))
            if (!arabic && titledAr.isNotEmpty()) add(ArtPick(ArtKind.TITLED, titledAr))
        }
        if (scene.isNotEmpty()) add(plain(scene))
        more.forEach { add(plain(it)) }
        add(ArtPick(ArtKind.POSTER, poster))
    }.distinctBy { it.picture }

    /** The logo for the top of a page, at its size ([arabic]: the Arabic one first); "" = none. */
    fun bigLogo(arabic: Boolean): String =
        (if (arabic) logoAr.ifEmpty { logo } else logo).replace("/t/p/w300/", "/t/p/w500/")
}

/**
 * The corners of a picture (as bits): where the text reader found writing ([Backdrops.cornersOf]), so a card's
 * label (DUBBED…) goes to a corner where nothing is written. Measured on the picture, never mirrored.
 */
object Corners {
    const val TOP_LEFT = 1
    const val TOP_RIGHT = 2
    const val BOTTOM_LEFT = 4
    const val BOTTOM_RIGHT = 8
}

/**
 * What the text reader found written on a picture: the title written big, written tiny, written in two
 * places or more ([TWICE]), no title but other big writing it couldn't match ([OTHER]: Arabic letters, which
 * it can't read), or no title.
 */
enum class Writing { BIG, SMALL, NONE, TWICE, OTHER }

/** A card's look ([pick]) and the picture still to be read before it's final ([next], null = final). */
class Decision(val pick: ArtPick, val next: String?)

/** How a wide card looks (see [CardArt.decide]). */
enum class ArtKind { TITLED, LOGO, SCENE, POSTER }

/**
 * How a show's episode names and pictures are lined up with TVmaze's and TMDB's (chosen per show from an episode's
 * menu): the automatic matching, counted on in order whatever the seasons, as Cinemana numbers them, or none.
 */
enum class EpisodeNames { AUTOMATIC, IN_ORDER, AS_NUMBERED, OFF }

/** A card's look: its [picture] (POSTER: the poster, "" = Cinemana's own) and, for LOGO, the [logo]. */
data class ArtPick(val kind: ArtKind, val picture: String, val logo: String = "") {
    /** As a chosen look is kept on the TV. */
    val key: String get() = "${kind.name}|$picture|$logo"

    companion object {
        /** A look kept on the TV ([key]); null when it can't be read. */
        fun fromKey(key: String): ArtPick? {
            val parts = key.split('|', limit = 3)
            if (parts.size != 3) return null
            val kind = ArtKind.entries.firstOrNull { it.name == parts[0] } ?: return null
            return ArtPick(kind, parts[1], parts[2])
        }
    }
}

/** A show's episodes on TMDB, by "season:episode": lengths (minutes), English names, pictures. */
class TmdbEpisodes(val minutes: Map<String, Int>, val names: Map<String, String>, val stills: Map<String, String>)

/** One of a title's YouTube trailers or teasers, as TMDB lists it ([published]: an ISO date). */
class TmdbVideo(
    val key: String, val language: String, val trailer: Boolean, val official: Boolean, val size: Int, val published: String,
)

/**
 * A name as TMDB's search should get it: without invisible marks (direction marks, joiners: Cinemana's names
 * carry some at times) or stretching (ـ), its spaces single.
 */
internal fun tidyName(t: String): String = t.replace(INVISIBLE_MARKS, "").replace(ANY_SPACES, " ").trim()

/** Where a card's pictures came from when they're the title page's ([Backdrops.artNote]: About's Pictures line). */
const val FROM_PAGE = "page"

/** The title page's saved pictures (TMDB's, at the screen's size) at a card's size: TMDB's only, each once. */
internal fun pagePicturesForCard(urls: List<String>): List<String> =
    urls.filter { it.startsWith("https://image.tmdb.org/t/p/") }
        .map { it.replace(TMDB_SIZE, "/t/p/w780/") }
        .distinct()

/**
 * A card's pictures with the title page's ([pics]) when its own ([art]) have no wide one: the first as its plain
 * picture (its name written on it as on any plain picture, or the logo when it has one), its poster, logo and
 * names kept. Null: no pictures to take.
 */
internal fun borrowedArt(pics: List<String>, art: CardArt): CardArt? {
    val first = pics.firstOrNull() ?: return null
    return CardArt(scene = first, logo = art.logo, logoAr = art.logoAr, poster = art.poster, name = art.name, nameAr = art.nameAr)
}

/** The years a film is searched in when its name is common: Cinemana's, then the one before, then the one after. */
internal fun yearsAround(year: Int): List<Int> = listOf(year, year - 1, year + 1)

/**
 * Where a title's card pictures came from (About's Pictures line): [on] TMDB's entry ("movie/123"; "": not found
 * there; null: not looked up this session), [failed] why the last lookup failed (null: it didn't), [wide] how many
 * wide pictures the card has.
 */
class ArtNote(val on: String?, val failed: String?, val wide: Int)

/**
 * Cinemana sometimes lists one person as two, their name in two halves ("Imanishi" and "Takashi", the same photo
 * on both at times): two one-word names of the same role that together make a name TMDB lists for the title
 * ([tmdbNames]: [Backdrops.castNames]) are one person, with that name, where the first half was (the half with a
 * photo is kept); so are two side by side that share a photo nobody else has (as Cinemana lists them, TMDB not
 * knowing them: "Yasuhiko Yoshikazu").
 */
fun joinSplitNames(people: List<com.cinematv.app.data.model.Person>, tmdbNames: Map<String, String>?): List<com.cinematv.app.data.model.Person> {
    fun oneWord(n: String) = n.isNotBlank() && ' ' !in n.trim()
    // a photo that two one-word names side by side share, and nobody else has: one person in two halves
    val photoCount = people.mapNotNull { it.image?.takeIf { u -> u.isNotBlank() } }.groupingBy { it }.eachCount()
    fun samePhoto(a: com.cinematv.app.data.model.Person, b: com.cinematv.app.data.model.Person) =
        !a.image.isNullOrBlank() && a.image == b.image && photoCount[a.image] == 2
    val used = BooleanArray(people.size)
    val out = ArrayList<com.cinematv.app.data.model.Person>(people.size)
    for (i in people.indices) {
        if (used[i]) continue
        val a = people[i]
        var joined: com.cinematv.app.data.model.Person? = null
        if (oneWord(a.name)) for (j in i + 1 until people.size) {
            val b = people[j]
            if (used[j] || b.role != a.role || !oneWord(b.name)) continue
            val full = tmdbNames?.get(personKey(a.name + " " + b.name))
                ?: (a.name.trim() + " " + b.name.trim()).takeIf { j == i + 1 && samePhoto(a, b) }
                ?: continue
            used[j] = true
            joined = (if (a.image.isNullOrBlank() && !b.image.isNullOrBlank()) b else a).copy(name = full)
            break
        }
        out += joined ?: a
    }
    return out
}

/**
 * A person's name for matching across sites: without accents, in any order, a long vowel written once
 * ("Ryûnosuke Kamiki" = "Kamiki Ryuunosuke").
 */
fun personKey(name: String): String =
    java.text.Normalizer.normalize(name, java.text.Normalizer.Form.NFD).replace(MARKS, "").lowercase()
        .split(NON_WORD).filter { it.isNotEmpty() }
        .map { it.replace("uu", "u").replace("ou", "o").replace("oo", "o") }
        .sorted().joinToString(" ")

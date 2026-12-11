package com.cinematv.app.data.repo

import com.cinematv.app.BuildConfig
import com.cinematv.app.data.model.Video
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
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

/**
 * Sharp background pictures for a title, from two places:
 *  - TMDB (movies and shows, found by the IMDb id Cinemana keeps; needs the key from the GitHub
 *    secret TMDB_API_KEY, otherwise it's simply skipped);
 *  - TVmaze (shows; see [EpisodeTitles]).
 * Only real background pictures, at their original size (up to 10). They go behind the title's own
 * logo, so TMDB's pictures without writing come first; TVmaze's (some have the show's name on them)
 * only when TMDB has few; pictures with the title written on them only when there's nothing else.
 * Kept on the TV for two weeks (an old copy shows at once and is refreshed quietly). An empty list
 * means "none found": the title keeps Cinemana's own picture.
 */
class Backdrops(
    private val http: OkHttpClient,
    cacheDir: File?,
    private val tvmaze: EpisodeTitles,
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

    /** The title's pictures (looked up once, then kept). */
    suspend fun forTitle(video: Video, isShow: Boolean): List<String> {
        memory[video.id]?.let { return it }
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
        val fromTvmaze: List<Pic>? = if (isShow) runCatching { tvmaze.backdrops(video) }.getOrNull() else emptyList()
        // null: no key in this build, or TMDB not reachable
        val fromTmdb: List<Pic>? = if (key.isBlank()) null else gate.withPermit { runCatching { tmdb(video, isShow) }.getOrNull() }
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
        memory[video.id] = list
        // one of the two couldn't be asked: kept, but asked again the next time it's shown
        val partial = fromTmdb == null || fromTvmaze == null
        runCatching {
            f?.writeText(JSONObject().put("at", System.currentTimeMillis()).put("urls", JSONArray(list)).put("partial", partial).toString())
        }
        return list
    }

    /** (pictures, is the copy old?) or null when there's no copy. */
    private fun read(f: File?): Pair<List<String>, Boolean>? = runCatching {
        if (f == null || !f.exists()) return null
        val j = JSONObject(f.readText())
        val a = j.optJSONArray("urls") ?: JSONArray()
        val list = (0 until a.length()).mapNotNull { a.optString(it).takeIf { u -> u.startsWith("http") } }
        val age = System.currentTimeMillis() - j.optLong("at")
        list to (j.optBoolean("partial") || age > (if (list.isNotEmpty()) 14 else 2) * 24 * 3600_000L)
    }.getOrNull()

    // ------------------------------------------------------------ which picture comes first

    /** Title id -> [the picture planned to start the next visit, then the latest first pictures]. */
    private val firstShown = ConcurrentHashMap<String, List<String>>()
    private val firstFile = dir?.resolve("_first2.json")
    @Volatile private var firstDirty = false

    /**
     * This visit's order, and the picture planned to start the next visit (to be fetched quietly in
     * the meantime, so that it appears at once). The first picture is the one planned last time,
     * the others come shuffled; the next visit's first is picked at random among the pictures that
     * haven't started a visit lately.
     */
    fun startOrder(id: String, list: List<String>): Pair<List<String>, String?> {
        if (list.size < 2) return list to null
        val saved = firstShown[id].orEmpty()
        val recent = saved.drop(1).filter { it in list }
        val first = saved.firstOrNull()?.takeIf { it in list && it != recent.firstOrNull() }
            ?: (list - recent.toSet()).ifEmpty { list }.random()
        // a few latest first pictures are kept out of the next draw (about half of them, at most 4)
        val history = (listOf(first) + recent.filter { it != first }).take((list.size / 2).coerceIn(1, 4))
        val next = (list - history.toSet()).ifEmpty { list - first }.random()
        firstShown[id] = listOf(next) + history
        firstDirty = true
        saveSoon()
        return (listOf(first) + (list - first).shuffled()) to next
    }

    // ------------------------------------------------------------ titles' own languages (TMDB)

    /** A title's own language on TMDB ("en", "ar"…), by Cinemana id: learnt when it's found there, kept on the TV. */
    private val languages = ConcurrentHashMap<String, String>()
    /** Goes up when a title's language is learnt (cards showing DUBBED look again). */
    val languagesChanged = kotlinx.coroutines.flow.MutableStateFlow(0)
    private val languageFile = cacheDir?.resolve("languages.json")
    /** Where earlier versions kept the languages (with the posters cards no longer show): read once, then dropped. */
    private val oldPosterFile = cacheDir?.resolve("posters2.json")
    private val readStarted = java.util.concurrent.atomic.AtomicBoolean(false)
    private val savedRead = kotlinx.coroutines.CompletableDeferred<Unit>()
    @Volatile private var languagesDirty = false
    /** Lookups made ahead of time take turns here, so a card on screen never waits behind them. */
    private val aheadGate = Semaphore(2)

    init {
        // copies kept by earlier versions
        scope.launch {
            runCatching {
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

    /**
     * An Arabic-dubbed copy of a foreign title: its name says so, or it's in Arabic on Cinemana while the
     * title's own language isn't (TMDB, learnt when it's found there). Arabic films and shows never are.
     */
    fun isDubbed(v: Video): Boolean {
        if (v.saysDubbed) return true
        if (v.languageNb?.trim() != "9") return false
        val own = languages[v.showId] ?: return false
        return own != "ar"
    }

    private fun noteLanguage(video: Video, found: JSONObject) {
        val lang = found.optString("original_language").takeIf { it.length in 2..3 } ?: return
        if (languages.put(video.showId, lang) != lang) {
            languagesDirty = true
            languagesChanged.value = languagesChanged.value + 1
            saveSoon()
        }
    }

    /**
     * Reads what was saved (once, at start) so cards and backgrounds can use it straight away. Everyone
     * who asks waits until it's read (Home shows its cards after this, so no card starts as a plain one
     * just because the list wasn't read yet, then changes).
     */
    suspend fun loadSaved() {
        if (readStarted.compareAndSet(false, true)) {
            try {
                withContext(Dispatchers.IO + kotlinx.coroutines.NonCancellable) { runCatching { readLanguages(); readFirst(); readArts(); readWritings() } }
            } finally { savedRead.complete(Unit) }
        } else savedRead.await()
    }

    private fun readLanguages() {
        for (f in listOf(languageFile, oldPosterFile)) runCatching {
            val j = JSONObject(f?.takeIf { it.exists() }?.readText() ?: return@runCatching)
            j.optJSONObject("l")?.let { l -> l.keys().forEach { k -> l.optString(k).takeIf { it.isNotEmpty() }?.let { languages.putIfAbsent(k, it) } } }
        }
        // the old file is dropped once its languages are kept in the new one
        if (oldPosterFile?.exists() == true && languages.isNotEmpty()) { languagesDirty = true; saveSoon() }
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

    /** Show id -> what its wide card is made from. All kept in one small file on the TV. */
    private val arts = ConcurrentHashMap<String, CardArt>()
    /** "cardart2": with the titles' names, and a date for each (the older copy had neither). */
    private val artFile = cacheDir?.resolve("cardart2.json")
    private val oldArtFile = cacheDir?.resolve("cardart.json")
    @Volatile private var artsDirty = false
    private val artInflight = ConcurrentHashMap<String, Deferred<CardArt?>>()

    /** Known now (no waiting); null when not looked up yet. */
    fun cachedArt(video: Video): CardArt? = arts[video.showId]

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
        val job = artInflight.getOrPut(id) {
            scope.async(start = CoroutineStart.LAZY) { lookUpArt(video, if (ahead) aheadGate else gate, show) }
        }
        job.start()
        return try { job.await() } finally { artInflight.remove(id, job) }
    }

    private suspend fun lookUpArt(video: Video, turn: Semaphore, show: (suspend () -> Video?)?): CardArt? {
        suspend fun ask(v: Video, asShow: Boolean): CardArt? = turn.withPermit {
            withContext(Dispatchers.IO) { runCatching { tmdbArt(v, asShow) }.getOrElse { return@withContext null } }
        }
        // A card that came without its IMDb id (Continue watching's, some rows'): its full details (or its
        // show's) find it on TMDB surely, rather than by name.
        val full = if (imdbOf(video) == null && show != null) runCatching { show() }.getOrNull() else null
        var found = ask(full ?: video, video.isSeries || video.isEpisode || full?.isSeries == true) ?: return null
        if (found.isEmpty && video.isEpisode && show != null && full == null) {
            val root = runCatching { show() }.getOrNull()
            if (root != null) found = ask(root, true) ?: return null
        }
        arts[video.showId] = found
        artsDirty = true
        saveSoon()
        return found
    }

    // ------------------------------------------------------------ what's written on the pictures (text reader)

    /** Picture -> what the text reader found written on it. Kept on the TV (a picture is read once). */
    private val writings = ConcurrentHashMap<String, Writing>()
    private val writingFile = cacheDir?.resolve("titletext.json")
    @Volatile private var writingsDirty = false

    /** What's written on the picture at [url], when it was read already (null = not read yet). */
    fun writing(url: String): Writing? = writings[url]

    /** Notes what the text reader found on the picture at [url]. */
    fun noteWriting(url: String, w: Writing) {
        if (writings.put(url, w) != w) { writingsDirty = true; saveSoon() }
    }

    private fun readWritings() {
        runCatching {
            val j = JSONObject(writingFile?.takeIf { it.exists() }?.readText() ?: return@runCatching)
            j.keys().forEach { k ->
                val w = when (j.optString(k)) { "B" -> Writing.BIG; "S" -> Writing.SMALL; "N" -> Writing.NONE; else -> null } ?: return@forEach
                writings.putIfAbsent(unpack(k), w)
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
                runCatching {
                    val (kind, id) = findOnTmdb(video, isShow) ?: return@runCatching ""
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
            ?: return CardArt()
        val j = JSONObject(
            get("https://api.themoviedb.org/3/$kind/$tmdbId?append_to_response=images,translations&include_image_language=en,ar,null")
                ?: return CardArt()
        )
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
            .map { it.optString("file_path").replace(Regex("""\.svg$"""), ".png") }
            .firstOrNull { isLight("https://image.tmdb.org/t/p/w92$it") }
            ?.let { "https://image.tmdb.org/t/p/w300$it" }.orEmpty()
        val posters = list("posters")
        val poster = (posters.filter { lang(it) == "en" }.sortedWith(best) + posters.filter { lang(it) == "" }.sortedWith(best))
            .firstOrNull()?.let { "https://image.tmdb.org/t/p/w342" + it.optString("file_path") }.orEmpty()
        // Its names: in English (only when written in Latin letters: a title with no English name comes in
        // its own language) and in Arabic, from its translations
        val key = if (kind == "tv") "name" else "title"
        val en = j.optString(key).trim().takeIf { it.isNotBlank() && it != "null" && latinName(it) }.orEmpty()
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
        runCatching { oldArtFile?.delete() }               // the copy kept by earlier versions (no names)
        runCatching {
            val j = JSONObject(artFile?.takeIf { it.exists() }?.readText() ?: return@runCatching)
            val m = j.optJSONObject("a") ?: return@runCatching
            val now = System.currentTimeMillis()
            m.keys().forEach { k ->
                val a = m.optJSONArray(k) ?: return@forEach
                fun s(i: Int) = unpack(a.optString(i))
                val art = CardArt(s(0), s(1), s(2), s(3), s(4), s(5), a.optString(6), a.optString(7), at = a.optLong(8))
                // looked up again after a month; a title not found, after two weeks (the search gets better)
                val keep = if (art.isEmpty) 14L else 30L
                if (now - art.at < keep * 24 * 3600_000L) arts.putIfAbsent(k, art)
            }
        }
    }

    /** Picture addresses are kept without TMDB's part every one shares. */
    private fun pack(url: String) = url.removePrefix(TMDB_IMAGES)
    private fun unpack(v: String) = when {
        v.isEmpty() || v == "null" -> ""
        v.startsWith("http") -> v
        else -> TMDB_IMAGES + v
    }

    private var saveJob: kotlinx.coroutines.Job? = null
    @Synchronized private fun saveSoon() {
        if (saveJob?.isActive == true) return
        saveJob = scope.launch {
            kotlinx.coroutines.delay(5_000)
            if (artsDirty) {
                artsDirty = false
                runCatching {
                    val m = JSONObject()
                    arts.entries.toList().takeLast(6000).forEach { (k, a) ->
                        m.put(k, JSONArray(listOf(pack(a.titled), pack(a.titledAr), pack(a.scene), pack(a.logo), pack(a.logoAr), pack(a.poster), a.name, a.nameAr, a.at)))
                    }
                    artFile?.writeText(JSONObject().put("at", System.currentTimeMillis()).put("a", m).toString())
                }
            }
            if (writingsDirty) {
                writingsDirty = false
                runCatching {
                    val m = JSONObject()
                    writings.entries.toList().takeLast(8000).forEach { (k, w) ->
                        m.put(pack(k), when (w) { Writing.BIG -> "B"; Writing.SMALL -> "S"; Writing.NONE -> "N" })
                    }
                    writingFile?.writeText(m.toString())
                }
            }
            if (languagesDirty) {
                languagesDirty = false
                runCatching {
                    val l = JSONObject(); languages.entries.toList().takeLast(6000).forEach { (k, v) -> l.put(k, v) }
                    languageFile?.writeText(JSONObject().put("at", System.currentTimeMillis()).put("l", l).toString())
                    oldPosterFile?.delete()
                }
            }
            if (firstDirty) {
                firstDirty = false
                runCatching {
                    val m = JSONObject(); firstShown.entries.toList().takeLast(2000).forEach { (k, v) -> m.put(k, JSONArray(v)) }
                    firstFile?.writeText(m.toString())
                }
            }
        }
    }

    // ------------------------------------------------------------ is TMDB working? (Settings)

    /** "ok", "nokey" (none in this build), "badkey" (not accepted), "images" (pictures blocked) or "net:<reason>". */
    suspend fun check(): String = withContext(Dispatchers.IO) {
        if (key.isBlank()) return@withContext "nokey"
        val body = try {
            get("https://api.themoviedb.org/3/movie/550")
        } catch (e: Exception) {
            val m = e.message.orEmpty()
            return@withContext if ("HTTP 401" in m || "HTTP 403" in m) "badkey"
                else "net:" + (e.message ?: e.javaClass.simpleName).take(90)
        }
        val path = body?.let { runCatching { JSONObject(it).optString("poster_path") }.getOrNull() }
            ?.takeIf { it.startsWith("/") } ?: return@withContext "ok"
        val pictures = runCatching {
            http.newCall(Request.Builder().url("https://image.tmdb.org/t/p/w92$path").build()).execute().use { it.isSuccessful }
        }.getOrDefault(false)
        if (pictures) "ok" else "images"
    }

    private fun imdbOf(video: Video) = Regex("""tt\d{5,10}""").find(video.imdbUrlRef.orEmpty())?.value

    /** The show an episode's or season's IMDb id belongs to (TMDB id), from a /find answer. */
    private fun showOf(j: JSONObject): Int? =
        (j.optJSONArray("tv_episode_results")?.optJSONObject(0) ?: j.optJSONArray("tv_season_results")?.optJSONObject(0))
            ?.optInt("show_id")?.takeIf { it > 0 }

    /**
     * Found by English title (no IMDb id): the same name, and a year that fits. A show's first year
     * may be earlier than the year Cinemana gives (often its newest season's); a movie's may be a year
     * off (released at different times in different places). The closest year wins.
     *
     * Not found under that name: one of the first results may know it under another name (Cinemana
     * often names anime in Japanese written in Latin letters: "Sousou no Frieren" is TMDB's "Frieren:
     * Beyond Journey's End"), checked in its other names, with the year.
     */
    private fun searchByName(video: Video, isShow: Boolean): JSONObject? {
        val name = video.enTitle?.trim()?.takeIf { it.isNotBlank() } ?: return null
        val year = video.year?.take(4)?.toIntOrNull()
        val type = if (isShow) "tv" else "movie"
        val body = get("https://api.themoviedb.org/3/search/$type?query=" + java.net.URLEncoder.encode(name, "UTF-8")) ?: return null
        val arr = JSONObject(body).optJSONArray("results") ?: return null
        val results = (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
        val want = plainName(name)
        fun yearOf(o: JSONObject) = o.optString(if (isShow) "first_air_date" else "release_date").take(4).toIntOrNull()
        fun yearFits(o: JSONObject) = year != null &&
            yearOf(o)?.let { y -> if (isShow) y in (year - 15)..(year + 1) else kotlin.math.abs(y - year) <= 1 } == true
        val same = results.filter { o -> listOf("name", "original_name", "title", "original_title").any { k -> plainName(o.optString(k)) == want } }
        if (year == null) return same.singleOrNull()             // without a year only when there's no doubt
        same.filter { yearFits(it) }.minByOrNull { o -> kotlin.math.abs((yearOf(o) ?: 0) - year) }?.let { return it }
        for (o in results.filter { yearFits(it) }.take(3)) {
            val id = o.optInt("id").takeIf { it > 0 } ?: continue
            val alt = get("https://api.themoviedb.org/3/$type/$id/alternative_titles") ?: continue
            val list = JSONObject(alt).optJSONArray(if (isShow) "results" else "titles") ?: continue
            if ((0 until list.length()).any { i -> plainName(list.optJSONObject(i)?.optString("title").orEmpty()) == want }) return o
        }
        return null
    }

    /** A name reduced to plain words for comparing ("Frieren: Beyond Journey's End" → "frieren beyond journeys end"). */
    private fun plainName(t: String) = t.lowercase().replace(Regex("""['’`]"""), "").replace(Regex("""[^\p{L}\p{N}]+"""), " ").trim()

    /**
     * A show TMDB doesn't find by its name on Cinemana: TVmaze's looser search finds it (by its name or
     * one of its other names, in the right years), and says its IMDb or TheTVDB number, which TMDB knows.
     */
    private fun findThroughTvmaze(video: Video): JSONObject? {
        val ids = runCatching { tvmaze.externalIds(video) }.getOrNull() ?: return null
        ids.first?.let { imdb ->
            get("https://api.themoviedb.org/3/find/$imdb?external_source=imdb_id")?.let { body ->
                JSONObject(body).optJSONArray("tv_results")?.optJSONObject(0)?.takeIf { it.optInt("id") > 0 }?.let { return it }
            }
        }
        ids.second?.let { tvdb ->
            get("https://api.themoviedb.org/3/find/$tvdb?external_source=tvdb_id")?.let { body ->
                JSONObject(body).optJSONArray("tv_results")?.optJSONObject(0)?.takeIf { it.optInt("id") > 0 }?.let { return it }
            }
        }
        return null
    }

    // ------------------------------------------------------------ episode lengths (TMDB)

    private val minutes = ConcurrentHashMap<String, Map<String, Int>>()
    private val minutesDir = cacheDir?.resolve("lengths")?.apply { mkdirs() }

    /**
     * How long a show's episodes run, in minutes ("season:episode"), as TMDB lists them, for its
     * [seasons] (one question per season, kept on the TV for a week). Empty = none known; null = no
     * key in this build, or TMDB not reachable (asked again next time).
     */
    suspend fun episodeMinutes(show: Video, seasons: Set<Int>): Map<String, Int>? {
        val wanted = seasons.filter { it > 0 }.toSet()
        if (key.isBlank() || wanted.isEmpty()) return null
        minutes[show.id]?.let { return it }
        return withContext(Dispatchers.IO) {
            val f = minutesDir?.resolve("${show.id}.json")
            val saved = runCatching { f?.takeIf { it.exists() }?.let { JSONObject(it.readText()) } }.getOrNull()
            val asked = saved?.optJSONArray("s")?.let { a -> (0 until a.length()).map { a.optInt(it) }.toSet() }.orEmpty()
            val savedMap = saved?.optJSONObject("m")?.let { o -> o.keys().asSequence().associateWith { o.optInt(it) } }.orEmpty()
            val fresh = saved != null && System.currentTimeMillis() - saved.optLong("at") < 7 * 24 * 3600_000L
            if (fresh && asked.containsAll(wanted)) { minutes[show.id] = savedMap; return@withContext savedMap }
            val got = runCatching { fetchMinutes(show, wanted) }.getOrNull()
                ?: return@withContext savedMap.takeIf { saved != null }
            minutes[show.id] = got
            runCatching {
                f?.writeText(
                    JSONObject().put("at", System.currentTimeMillis()).put("s", JSONArray(wanted.toList()))
                        .put("m", JSONObject(got as Map<*, *>)).toString(),
                )
            }
            got
        }
    }

    /** Known now (no waiting): the lengths already looked up for [showId] while the app runs. */
    fun cachedMinutes(showId: String): Map<String, Int>? = minutes[showId]

    /** TMDB's lengths, all seasons at once (a few at a time), so a show with many seasons isn't slower. */
    private suspend fun fetchMinutes(show: Video, seasons: Set<Int>): Map<String, Int> = kotlinx.coroutines.coroutineScope {
        val (kind, tmdbId) = gate.withPermit { findOnTmdb(show, true) } ?: return@coroutineScope emptyMap()
        if (kind != "tv") return@coroutineScope emptyMap()
        seasons.sorted().take(40).map { s ->
            async(Dispatchers.IO) {
                val body = gate.withPermit { get("https://api.themoviedb.org/3/tv/$tmdbId/season/$s") }
                val arr = body?.let { runCatching { JSONObject(it).optJSONArray("episodes") }.getOrNull() }
                val out = HashMap<String, Int>()
                if (arr != null) for (i in 0 until arr.length()) {
                    val e = arr.optJSONObject(i) ?: continue
                    val n = e.optInt("episode_number"); val r = e.optInt("runtime")
                    if (n > 0 && r > 0) out["$s:$n"] = r
                }
                out
            }
        }.fold(HashMap<String, Int>()) { all, part -> all.apply { putAll(part.await()) } }
    }

    // ------------------------------------------------------------ trailers (TMDB)

    /**
     * The title's trailers and teasers on YouTube, as TMDB lists them: in English or Arabic, else (when
     * there are none of those) in the title's own language (a Korean or Turkish show…).
     * Empty = none; null = no key in this build, or TMDB not reachable (asked again next time).
     */
    suspend fun trailerVideos(video: Video, isShow: Boolean): List<TmdbVideo>? {
        if (key.isBlank()) return null
        return gate.withPermit { withContext(Dispatchers.IO) { runCatching { tmdbVideos(video, isShow) }.getOrNull() } }
    }

    private fun tmdbVideos(video: Video, isShow: Boolean): List<TmdbVideo> {
        val (kind, tmdbId) = findOnTmdb(video, isShow)
            ?: video.takeIf { !it.isEpisode && imdbOf(it) == null }?.let { findOnTmdb(it, !isShow) }
            ?: return emptyList()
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
            .map { Pic("https://image.tmdb.org/t/p/original" + it.optString("file_path"), it.optInt("width"), writing = !clean(it)) }
    }

    /** Titles found on TMDB this session ("show id:kind" → where), and the ones not found (when). */
    private val foundOn = ConcurrentHashMap<String, Pair<String, Int>>()
    private val notFound = ConcurrentHashMap<String, Long>()

    /**
     * ("movie" | "tv", TMDB id), by IMDb id; else by English title when the year fits too (or one of its
     * other names); else, for a show, through TVmaze. Remembered for the session (the cards, the
     * background, the trailers and the episodes' lengths all ask).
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
        val imdb = imdbOf(video)
        if (imdb != null) {
            val j = JSONObject(get("https://api.themoviedb.org/3/find/$imdb?external_source=imdb_id") ?: return null)
            val tv = j.optJSONArray("tv_results")?.optJSONObject(0)?.takeIf { it.optInt("id") > 0 }
            val movie = j.optJSONArray("movie_results")?.optJSONObject(0)?.takeIf { it.optInt("id") > 0 }
            val pick = when {
                isShow && tv != null -> "tv" to tv
                !isShow && movie != null -> "movie" to movie
                tv != null -> "tv" to tv
                movie != null -> "movie" to movie
                else -> return showOf(j)?.let { "tv" to it }          // an episode's IMDb id: its show
            }
            noteLanguage(video, pick.second)
            return pick.first to pick.second.optInt("id")
        }
        val o = searchByName(video, isShow) ?: (if (isShow) findThroughTvmaze(video) else null) ?: return null
        val found = o.optInt("id").takeIf { it > 0 } ?: return null
        noteLanguage(video, o)
        return (if (isShow) "tv" else "movie") to found
    }

    /**
     * Body of a successful answer; null for "not found". Throws when TMDB can't be reached.
     * Works with either kind of TMDB key: the short "API Key" or the long "Read Access Token".
     */
    private fun get(url: String): String? {
        val token = key.startsWith("eyJ")
        val full = if (token) url else url + (if ('?' in url) "&" else "?") + "api_key=" + key
        val req = Request.Builder().url(full).header("Accept", "application/json")
            .apply { if (token) header("Authorization", "Bearer $key") }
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

    /**
     * The look a card gets, the same way for every title: the picture with the title written on it;
     * else the plain picture with the logo; else the plain picture with the name; else the poster.
     * [arabic] (Arabic titles, or a title in Arabic): the Arabic picture and logo come first.
     *
     * Checked against what is really written on the pictures ([read]: the text reader's answer for a
     * picture, null while it isn't known; no reader: TMDB's marks are trusted):
     *  - a picture marked as having the title on it, where the title turns out tiny, is passed over
     *    (the plain picture with the logo instead; it's only used, with the logo, when there's no other);
     *  - a plain picture that turns out to have the title written big on it shows as it is (no logo or
     *    name added over the title);
     *  - a marked picture where no title could be read keeps its mark (a drawn logo the reader can't read).
     * [Decision.next]: the picture whose answer is still needed (the pick is final when it's null).
     */
    fun decide(arabic: Boolean, read: ((String) -> Writing?)?): Decision {
        val options = buildList {
            if (arabic) {
                if (titledAr.isNotEmpty()) add(Option.Titled(titledAr))
                if (logoAr.isNotEmpty() && scene.isNotEmpty()) add(Option.Plain(scene, logoAr))
            }
            if (titled.isNotEmpty()) add(Option.Titled(titled))
            if (scene.isNotEmpty()) add(Option.Plain(scene, if (arabic) logoAr.ifEmpty { logo } else logo))
        }
        val logoFor = if (arabic) logoAr.ifEmpty { logo } else logo
        var tiny: String? = null
        for (o in options) {
            val answer = read?.invoke(o.picture)
            if (read != null && answer == null) return Decision(o.pick(), o.picture)      // asked: meanwhile as marked
            when (o) {
                is Option.Titled -> if (answer == Writing.SMALL) { if (tiny == null) tiny = o.picture } else return Decision(o.pick(), null)
                is Option.Plain -> return Decision(if (answer == Writing.BIG) ArtPick(ArtKind.TITLED, o.picture) else o.pick(), null)
            }
        }
        // only pictures with a tiny title: the best of them, with the logo (or the name) as on a plain one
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

    /** The logo for the top of a page, at its size ([arabic]: the Arabic one first); "" = none. */
    fun bigLogo(arabic: Boolean): String =
        (if (arabic) logoAr.ifEmpty { logo } else logo).replace("/t/p/w300/", "/t/p/w500/")
}

/** What the text reader found written on a picture: the title written big, the title written tiny, or no title. */
enum class Writing { BIG, SMALL, NONE }

/** A card's look ([pick]) and the picture still to be read before it's final ([next], null = final). */
class Decision(val pick: ArtPick, val next: String?)

/** How a wide card looks (see [CardArt.decide]). */
enum class ArtKind { TITLED, LOGO, SCENE, POSTER }

/** A card's look: its [picture] (POSTER: the poster, "" = Cinemana's own) and, for LOGO, the [logo]. */
data class ArtPick(val kind: ArtKind, val picture: String, val logo: String = "")

/** One of a title's YouTube trailers or teasers, as TMDB lists it ([published]: an ISO date). */
class TmdbVideo(
    val key: String, val language: String, val trailer: Boolean, val official: Boolean, val size: Int, val published: String,
)

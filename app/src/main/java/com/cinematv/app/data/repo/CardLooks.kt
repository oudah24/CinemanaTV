package com.cinematv.app.data.repo

import com.cinematv.app.attempt
import com.cinematv.app.data.model.Video
import com.cinematv.app.data.repo.Facts.ART
import com.cinematv.app.data.repo.Facts.LOOK
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap

private val SVG_END = Regex("""\.svg$""")

/**
 * What the titles' wide cards are made from (TMDB: pictures with and without the title on them, logos, posters, names),
 * looked up once and kept; the look chosen by hand (Change picture) and the pictures it offers; where a card's pictures
 * came from (About). Which look a card gets is [CardArt.decide]'s. Until 1.65 part of Backdrops.
 */
internal class CardLooks(
    cacheDir: File?,
    private val tmdb: Tmdb,
    private val matcher: TmdbMatcher,
    private val languages: TitleLanguages,
    private val backgrounds: TitleBackgrounds,
    private val keeper: FactKeeper,
    private val scope: CoroutineScope,
) : Kept {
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

    /** The titles the TV knows TMDB's names of (English and Arabic), by show id: searched by them too. */
    fun knownNames(): Map<String, List<String>> =
        arts.mapNotNull { (id, a) -> listOf(a.name, a.nameAr).filter { it.isNotBlank() }.takeIf { it.isNotEmpty() }?.let { id to it } }.toMap()


    private val cardPictureCache = ConcurrentHashMap<String, List<String>>()

    /** The title's plain wide pictures, when they were looked up ([cardPictures]). */
    fun cachedCardPictures(showId: String): List<String>? = cardPictureCache[showId]

    /**
     * The title's wide pictures without writing on TMDB (marked with no language), at a card's size, the best
     * liked first: Change picture offers them all, each with the title's logo. Empty: none, or TMDB not reachable.
     */
    suspend fun cardPictures(video: Video): List<String> {
        cardPictureCache[video.showId]?.let { return it }
        if (tmdb.noKey) return emptyList()
        val found = withContext(Dispatchers.IO) {
            attempt {
                val (kind, id) = matcher.findOnTmdb(video, video.isSeries || video.isEpisode) ?: return@attempt emptyList()
                val body = tmdb.get("https://api.themoviedb.org/3/$kind/$id/images?include_image_language=null,xx") ?: return@attempt emptyList()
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
        val pics = found.ifEmpty { pagePicturesForCard(attempt { backgrounds.saved(video.showId) }.getOrNull().orEmpty()) }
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
        if (tmdb.noKey) return null
        keeper.loadSaved()
        arts[id]?.let { return it }
        // a lookup that failed a moment ago (TMDB busy, the internet down) waits a while before it's asked again
        artFailures[id]?.let { (at, _) -> if (System.currentTimeMillis() - at < ART_RETRY_MS) return null }
        val job = artInflight.getOrPut(id) {
            scope.async(start = CoroutineStart.LAZY) { lookUpArt(video, if (ahead) tmdb.aheadGate else tmdb.gate, show) }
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
     * The title page's pictures saved on the TV ([TitleBackgrounds.saved]: TMDB's, from an earlier lookup that found the title: The
     * Message, which TMDB's search no longer brings up), for a card whose own lookup has no wide picture: the first
     * is its picture, all of them are Change picture's ([borrowedArt]). Null: none saved.
     */
    private suspend fun borrowed(showId: String, art: CardArt): CardArt? {
        val pics = pagePicturesForCard(attempt { backgrounds.saved(showId) }.getOrNull().orEmpty())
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
        val (kind, tmdbId) = matcher.findOnTmdb(video, isShow)
            ?: video.takeIf { !it.isEpisode && imdbOf(it) == null }?.let { matcher.findOnTmdb(it, !isShow) }
            ?: run { noteFoundOn(video.showId, ""); return CardArt() }
        noteFoundOn(video.showId, "$kind/$tmdbId")
        val j = if (kind == "collection") {
            // a collection's details come without its pictures: asked for on their own
            val c = JSONObject((matcher.collection(tmdbId) ?: return CardArt()).toString())
            val images = tmdb.get("https://api.themoviedb.org/3/collection/$tmdbId/images?include_image_language=en,ar,null,xx")
            c.put("images", images?.let { JSONObject(it) } ?: JSONObject())
        } else JSONObject(
            tmdb.get("https://api.themoviedb.org/3/$kind/$tmdbId?append_to_response=images,translations&include_image_language=en,ar,null,xx")
                ?: return CardArt()
        )
        if (kind != "collection") languages.noteLanguage(video, j, full = true)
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

    /** Whether a logo reads over a dark picture: its drawn part is light enough on average. */
    private fun isLight(url: String): Boolean {
        lightLogos[url]?.let { return it }
        // (a title looked up again, its cast known now, had its logos downloaded again each time)
        return runCatching { lightNow(url) }.onSuccess { lightLogos[url] = it }.getOrDefault(false)
    }
    private val lightLogos = BoundedCache<String, Boolean>(1_000)

    /** Throws when the picture can't be reached. */
    private fun lightNow(url: String): Boolean {
        val bytes = tmdb.picture(url) ?: return false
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
        return n > 0 && sum / n >= 0.27
    }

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
                if (keptArtFresh(art, version, now)) arts.putIfAbsent(k, art)
            }
        }
    }


    /** Forgets the title's card (looked up again when it shows: its cast turned out Arabic). */
    fun forget(showId: String) {
        if (arts.remove(showId) != null) changed(ART, showId)
    }

    /** Notes a change to keep ([key] in [name]): saved a few seconds later ([FactKeeper]). */
    private fun changed(name: String, key: String) = keeper.changed(name, key)

    // ------------------------------------------------------------ kept in the small database

    override val stores = setOf(ART, LOOK)

    override fun row(store: String, key: String): SavedStore.Change {
        val now = System.currentTimeMillis()
        return when (store) {
            ART -> arts[key].let { a -> SavedStore.Change(store, key, a?.let(::artRow), a?.at ?: now) }
            LOOK -> SavedStore.Change(store, key, looks[key], now)
            else -> SavedStore.Change(store, key, null, now)
        }
    }

    override fun read(db: SavedStore) {
        db.read(LOOK, 3000).forEach { looks.putIfAbsent(it.key, it.value) }
        val now = System.currentTimeMillis()
        db.read(ART, 6000).forEach { r ->
            val (art, version) = artFromRow(r.value, r.at) ?: return@forEach
            // an old one is dropped (looked up again when its card shows)
            if (keptArtFresh(art, version, now)) arts.putIfAbsent(r.key, art) else changed(ART, r.key)
        }
    }

    override fun readOld(): Map<String, Collection<String>> {
        readArts()
        return mapOf(ART to arts.keys)
    }

    override val oldFiles get() = listOf(artFile, oldArtFile)

}

// A card's look as the small database keeps it, and when a kept one is looked up again (tested: CardLooksTest).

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
internal const val ART_VERSION = 9
/** A card's pictures whose lookup failed are asked for again after this long (ms). */
private const val ART_RETRY_MS = 60_000L

/** A saved card look still used: not one an older version's search found no wide picture for, and not old. */
internal fun keptArtFresh(art: CardArt, version: Int, now: Long): Boolean {
    // looked for again: an older version's search found nothing, or no wide picture (it finds more now)
    if ((art.isEmpty || !art.hasWide) && version < ART_VERSION) return false
    // looked up again after a month; a title not found, after a week (the search gets better)
    val keep = if (art.isEmpty) 7L else 30L
    return now - art.at < keep * 24 * 3600_000L
}

/** [art] as the database keeps it: its pictures without TMDB's shared part, its names, the format's [ART_VERSION]. */
internal fun artRow(art: CardArt): String =
    JSONArray(listOf(pack(art.titled), pack(art.titledAr), pack(art.scene), pack(art.logo), pack(art.logoAr), pack(art.poster), art.name, art.nameAr, ART_VERSION)).toString()

/** A kept look read back ([at]: when it was looked up), with the format's version it was kept in; null: unreadable. */
internal fun artFromRow(value: String, at: Long): Pair<CardArt, Int>? {
    val a = runCatching { JSONArray(value) }.getOrNull() ?: return null
    fun s(i: Int) = unpack(a.optString(i))
    return CardArt(s(0), s(1), s(2), s(3), s(4), s(5), a.optString(6), a.optString(7), at = at) to a.optInt(8, 1)
}

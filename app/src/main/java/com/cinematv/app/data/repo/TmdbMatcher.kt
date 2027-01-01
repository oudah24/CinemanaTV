package com.cinematv.app.data.repo

import com.cinematv.app.data.model.Video
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

private val GEKIJOUBAN = Regex("""^gekij(?:ou|oo|o|ō)ban\s+""")
private val MOVIE_AT_END = Regex("""\s+(?:the\s+)?(?:movie|film)$""")

/**
 * Which entry on TMDB a title of Cinemana's is: by its IMDb id; else by its names (English, shorter, Arabic, the
 * people who made it), TVmaze's ids, or as a collection of films; a title filmed twice, in English and in Arabic,
 * as the version with wide pictures. Remembered for the session; what it learns of a title's language on the way goes
 * to [languages]. Everything else that asks TMDB about a title starts here. Until 1.65 part of Backdrops.
 */
internal class TmdbMatcher(private val tmdb: Tmdb, private val tvmaze: EpisodeTitles, private val languages: TitleLanguages) {
    /** Titles found on TMDB this session ("show id:kind" → where), and the ones not found (when). */
    private val foundOn = ConcurrentHashMap<String, Pair<String, Int>>()

    private val notFound = ConcurrentHashMap<String, Long>()

    /**
     * ("movie" | "tv" | "collection", TMDB id): by IMDb id; else by name ([lookUp]). Remembered for the
     * session (the cards, the background, the trailers and the episodes' lengths all ask).
     */
    fun findOnTmdb(video: Video, isShow: Boolean): Pair<String, Int>? {
        val memo = video.showId + ":" + isShow + ":" + (imdbOf(video) ?: "")
        foundOn[memo]?.let { return it }
        notFound[memo]?.let { if (System.currentTimeMillis() - it < 10 * 60_000L) return null }
        val found = lookUp(video, isShow)
        if (found != null) foundOn[memo] = found else notFound[memo] = System.currentTimeMillis()
        return found
    }

    /** (Tests reach it directly: the whole lookup, with nothing remembered.) */
    internal fun lookUp(video: Video, isShow: Boolean): Pair<String, Int>? {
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
        val j = JSONObject(tmdb.get("https://api.themoviedb.org/3/find/$imdb?external_source=imdb_id") ?: return null)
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
     * and in Arabic (The Message), whose cast on Cinemana is Arabic: noted as such ([TitleLanguages.noteTwin]: never DUBBED),
     * and TMDB's Arabic-language one of the same name and year is used instead when it has wide pictures of
     * its own (The Message's has none: the English one's are kept).
     */
    private fun found(video: Video, isShow: Boolean, o: JSONObject): Pair<String, Int>? {
        // (TMDB not answering here fails the whole lookup, asked again later: never taken for "no twin")
        val twin = if (o.optString("original_language") != "en" || !languages.hasArabicCast(video)) null
            else unlessOffline { arabicTitle(video)?.let { byArabicName(it, video.year?.take(4)?.toIntOrNull(), isShow, arabicOnly = true) } }
        // the other way round: Cinemana's copy is the Arabic version, found directly (The Message's has its own IMDb
        // entry), with no wide picture: the English version's pictures (same year, same director)
        val english = if (twin != null || isShow || o.optString("original_language") != "ar" || hasWide("movie", o.optInt("id"))) null
            else unlessOffline { englishTwin(video, o) }
        if (twin != null || english != null) languages.noteTwin(video.showId)
        val pick = english
            ?: twin?.takeIf { it.optString("backdrop_path").startsWith("/") && hasWide(if (isShow) "tv" else "movie", it.optInt("id")) }
            ?: o
        val id = pick.optInt("id").takeIf { it > 0 } ?: return null
        languages.noteLanguage(video, pick)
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
        val crew = JSONObject(tmdb.get("https://api.themoviedb.org/3/movie/$id/credits") ?: return emptySet()).optJSONArray("crew")
            ?: return emptySet()
        (0 until crew.length()).mapNotNull { crew.optJSONObject(it) }.filter { it.optString("job") == "Director" }
            .map { it.optInt("id") }.filter { it > 0 }.toSet()
    } ?: emptySet()

    /** Whether the title has a wide picture sharp enough for a card (as [tmdbArt] takes them). */
    private fun hasWide(kind: String, id: Int): Boolean = id > 0 && unlessOffline {
        val a = JSONObject(tmdb.get("https://api.themoviedb.org/3/$kind/$id/images?include_image_language=en,ar,null,xx") ?: return false)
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
     * Comet"), in the right years, is kept as [ByName.close] (used when nothing surer is found); else the one
     * result with another name that goes on after Cinemana's ([namesSame]: "Kashita Maryoku" is TMDB's "Magic Repo
     * Man", also known as "Kashita Maryoku wa Ribo Barai de Kyousei Choushuu").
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
        // (a show whose other name only begins as Cinemana's does, a shortened Japanese one: kept as close, see [namesSame])
        val begins = ArrayList<JSONObject>()
        for (o in results.filter { yearFits(it, year, isShow) }.take(3)) {
            val others = otherNames(o, isShow)
            if (others.any { plainName(it) == want }) return ByName(o, null)
            if (isShow && others.any { namesSame(name, it, japanese = o.optString("original_language") == "ja") }) begins += o
        }
        // a common name: the first page may be all other titles of that name (the best known first); a film is
        // searched again among that year's titles ([yearsAround])
        if (!isShow && page.more) for (y in yearsAround(year)) {
            val inYear = searchPage(type, name, null, y)?.results ?: continue
            closest(inYear.filter { yearFits(it, year, false) && named(it) })?.let { return ByName(it, null) }
        }
        val close = if (!isShow || want.length < 4) null
            else results.filter { o -> yearFits(o, year, isShow) && NAME_KEYS.any { k -> plainName(o.optString(k)).startsWith("$want ") } }.singleOrNull()
                ?: begins.singleOrNull()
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
        val arabic = languages.hasArabicCast(video)
        fun ar(o: JSONObject) = o.optString("original_language") == "ar"
        for ((name, directed) in people) {
            for (person in search("person", name, null).orEmpty().take(2)) {
                val id = person.optInt("id").takeIf { it > 0 } ?: continue
                val credits = JSONObject(tmdb.get("https://api.themoviedb.org/3/person/$id/movie_credits?language=ar") ?: continue)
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
        val j = JSONObject(tmdb.get(url) ?: return null)
        val arr = j.optJSONArray("results") ?: return null
        val results = (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
        return Page(results, j.optInt("total_results") > results.size)
    }

    /** A title's other names on TMDB (alternative titles). Throws when TMDB can't be reached. */
    private fun otherNames(o: JSONObject, isShow: Boolean): List<String> {
        val id = o.optInt("id").takeIf { it > 0 } ?: return emptyList()
        val type = if (isShow) "tv" else "movie"
        val list = JSONObject(tmdb.get("https://api.themoviedb.org/3/$type/$id/alternative_titles") ?: return emptyList())
            .optJSONArray(if (isShow) "results" else "titles") ?: return emptyList()
        return (0 until list.length()).mapNotNull { list.optJSONObject(it)?.optString("title")?.takeIf { t -> t.isNotBlank() } }
    }

    /**
     * A show TMDB doesn't find by its name on Cinemana: TVmaze's looser search finds it (by its name or
     * one of its other names, in the right years), and says its IMDb or TheTVDB number, which TMDB knows
     * (as a show, or as one of the films of a collection: a show made of films, see [collectionOfMovie]).
     */
    private fun findThroughTvmaze(video: Video): Pair<String, Int>? {
        val ids = runCatching { tvmaze.externalIds(video) }.getOrNull() ?: return null
        fun from(body: String?): Pair<String, Int>? {
            val j = JSONObject(body ?: return null)
            j.optJSONArray("tv_results")?.optJSONObject(0)?.takeIf { it.optInt("id") > 0 }?.let { languages.noteLanguage(video, it); return "tv" to it.optInt("id") }
            val movie = j.optJSONArray("movie_results")?.optJSONObject(0)?.optInt("id")?.takeIf { it > 0 } ?: return null
            return collectionOfMovie(movie)?.let { "collection" to it }
        }
        ids.first?.let { imdb -> from(tmdb.get("https://api.themoviedb.org/3/find/$imdb?external_source=imdb_id"))?.let { return it } }
        ids.second?.let { tvdb -> from(tmdb.get("https://api.themoviedb.org/3/find/$tvdb?external_source=tvdb_id"))?.let { return it } }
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
    fun collection(id: Int): JSONObject? {
        collections[id]?.let { return it }
        val j = JSONObject(tmdb.get("https://api.themoviedb.org/3/collection/$id") ?: return null)
        collections[id] = j
        return j
    }

    /** The collection's films, in the order they came out (the ones without a date last). */
    fun collectionParts(id: Int): List<JSONObject> {
        val parts = collection(id)?.optJSONArray("parts") ?: return emptyList()
        return (0 until parts.length()).mapNotNull { parts.optJSONObject(it) }
            .filter { it.optInt("id") > 0 }
            .sortedWith(compareBy<JSONObject> { it.optString("release_date").ifBlank { "9999" } })
    }

    /**
     * The collection a film belongs to, for a show TMDB knows only as films. Null when it isn't part of
     * one. Throws when TMDB can't be reached.
     */
    private fun collectionOfMovie(movieId: Int): Int? =
        tmdb.get("https://api.themoviedb.org/3/movie/$movieId")?.let { JSONObject(it).optJSONObject("belongs_to_collection")?.optInt("id")?.takeIf { id -> id > 0 } }

    /**
     * A show found as a collection by its name: the collection named like the show ("… Collection"),
     * whose first film came out in the right years.
     */
    private fun findCollection(video: Video): Int? {
        val name = video.enTitle?.trim()?.takeIf { it.isNotBlank() } ?: return null
        val year = video.year?.take(4)?.toIntOrNull()
        val body = tmdb.get("https://api.themoviedb.org/3/search/collection?query=" + java.net.URLEncoder.encode(name, "UTF-8")) ?: return null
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

    /** Forgets where [showId] was found (looked up again next time: its cast turned out Arabic). */
    fun forget(showId: String) {
        foundOn.keys.removeIf { it.startsWith("$showId:") }
    }
}

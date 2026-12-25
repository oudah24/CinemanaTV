package com.cinematv.app.data.model

import com.cinematv.app.attempt

import com.google.gson.JsonElement
import com.google.gson.annotations.SerializedName

/*
 * Models mirror the JSON returned by https://cinemana.shabakaty.cc/api/android/
 * (field names taken from the official app, v5.3.4).
 *
 * Every field is nullable: Gson bypasses Kotlin constructors, and the backend is
 * not always consistent. Fields that are sometimes an object and sometimes an
 * empty array (classic PHP behaviour) are kept as JsonElement and parsed by hand.
 */

data class Video(
    @SerializedName("nb") val nb: String? = null,
    @SerializedName("en_title") val enTitle: String? = null,
    @SerializedName("ar_title") val arTitle: String? = null,
    @SerializedName("custom_en_title") val customEnTitle: String? = null,
    @SerializedName("custom_ar_title") val customArTitle: String? = null,
    @SerializedName("en_content") val enContent: String? = null,
    @SerializedName("ar_content") val arContent: String? = null,
    @SerializedName("stars") val stars: String? = null,
    @SerializedName("year") val year: String? = null,
    @SerializedName("kind") val kind: String? = null,
    @SerializedName("season") val season: String? = null,
    @SerializedName("episodeNummer") val episodeNummer: String? = null,
    @SerializedName("rootSeries") val rootSeries: String? = null,
    @SerializedName("duration") val duration: String? = null,
    @SerializedName("filmRating") val filmRating: String? = null,
    @SerializedName("seriesRating") val seriesRating: String? = null,
    @SerializedName("imgObjUrl") val imgObjUrl: String? = null,
    @SerializedName("imgMediumThumbObjUrl") val imgMediumThumbObjUrl: String? = null,
    @SerializedName("imgThumbObjUrl") val imgThumbObjUrl: String? = null,
    @SerializedName("trailer") val trailer: String? = null,
    @SerializedName("imdbUrlRef") val imdbUrlRef: String? = null,
    @SerializedName("isSpecial") val isSpecial: String? = null,
    @SerializedName("translations") val translations: JsonElement? = null,
    /** Scenes marked as unsuitable for families (official app: ParentalSkipHandler). Not intros. */
    @SerializedName("skippingDurations") val skippingDurations: JsonElement? = null,
    /** Intro / end-credits ranges (official app: the "Skip intro" button). */
    @SerializedName("introSkipping") val introSkipping: JsonElement? = null,
    @SerializedName("categories") val categories: JsonElement? = null,
    @SerializedName("actorsInfo") val actorsInfo: JsonElement? = null,
    @SerializedName("directorsInfo") val directorsInfo: JsonElement? = null,
    @SerializedName("list_id") val listId: String? = null,
    @SerializedName("videoViewsNumber") val views: String? = null,
    /** The audio's language on Cinemana: "7" = English, "9" = Arabic (also a dubbed copy of a foreign title). */
    @SerializedName("language_lighttigerNb") val languageNb: String? = null,
) {
    val id: String get() = nb.orEmpty()
    val isSeries: Boolean get() = kind == "2"
    /** In Arabic: an Arabic film or show, or the Arabic-dubbed copy of a foreign one (listed as a title of its own). */
    val isArabicAudio: Boolean get() = languageNb?.trim() == "9" || saysDubbed
    /**
     * It says it's dubbed: its name ("Steps DUBBED", "… مدبلج": some dubbed copies keep the original's language number),
     * or Cinemana's own category for it ("Arabic dubbed": Gravity Falls' dubbed copy, whose name doesn't say it, 25 Dec).
     */
    val saysDubbed: Boolean get() =
        listOf(enTitle, arTitle).any { t -> t != null && namesDubbed(t) } || dubbedCategory

    private val dubbedCategory: Boolean get() = runCatching {
        categories?.takeIf { it.isJsonArray }?.asJsonArray?.any { el ->
            val o = el.takeIf { it.isJsonObject }?.asJsonObject ?: return@any false
            listOf("en_title", "ar_title").any { k -> o.get(k)?.takeIf { it.isJsonPrimitive }?.asString?.let(::namesDubbed) == true }
        } == true
    }.getOrDefault(false)

    /**
     * The item's own title. "custom_*_title" is NOT used: in collection rows the server puts the
     * collection's name there (the official app only uses it as the heading of a collection page).
     */
    fun title(preferArabic: Boolean = false): String {
        val en = enTitle?.takeIf { it.isNotBlank() } ?: customEnTitle?.takeIf { it.isNotBlank() }
        val ar = arTitle?.takeIf { it.isNotBlank() } ?: customArTitle?.takeIf { it.isNotBlank() }
        return (if (preferArabic) ar ?: en else en ?: ar).orEmpty()
    }

    /** True for an episode of a series (has a root series different from itself). */
    val isEpisode: Boolean get() = rootSeries?.let { it.isNotBlank() && it != "0" && it != nb } == true || episodeNo > 0
    /** The series this belongs to (itself for a series/movie). */
    val showId: String get() = rootSeries?.takeIf { it.isNotBlank() && it != "0" } ?: id

    fun description(preferArabic: Boolean = false): String {
        val en = enContent?.takeIf { it.isNotBlank() }
        val ar = arContent?.takeIf { it.isNotBlank() }
        return (if (preferArabic) ar ?: en else en ?: ar).orEmpty()
    }

    // The API often sends "" instead of null for missing images, so blanks are skipped.
    val poster: String? get() = imgObjUrl.nb() ?: imgMediumThumbObjUrl.nb() ?: imgThumbObjUrl.nb()
    val thumb: String? get() = imgMediumThumbObjUrl.nb() ?: imgObjUrl.nb() ?: imgThumbObjUrl.nb()
    private fun String?.nb(): String? = this?.takeIf { it.isNotBlank() }
    val rating: String? get() = (filmRating ?: seriesRating)?.takeIf { it.isNotBlank() && it != "0" }
    /** The age rating (PG-13, TV-14, R, +13…), when Cinemana's rating field holds one (it may hold a bare "1"). */
    val ageRating: String? get() = rating?.trim()?.takeIf { AGE_RATING.matches(it) }
    val seasonNo: Int get() = season?.toIntOrNull() ?: 0
    val episodeNo: Int get() = episodeNummer?.toIntOrNull() ?: 0

    /** Duration in seconds when the API provides it (as "HH:MM:SS" or seconds). */
    val durationSeconds: Long
        get() {
            val d = duration?.trim().orEmpty()
            if (d.isEmpty()) return 0
            d.toLongOrNull()?.let { return it }
            val parts = d.split(":").mapNotNull { it.toLongOrNull() }
            return parts.fold(0L) { acc, p -> acc * 60 + p }
        }

    /** Genre names in the app's language (Arabic names when the app is in Arabic). */
    /** The genres as the app shows them (in Arabic in the Arabic app), without Cinemana's "uncategorized". */
    val displayGenres: List<String>
        get() = runCatching {
            val ar = com.cinematv.app.ui.Strings.arabic
            categories?.takeIf { it.isJsonArray }?.asJsonArray?.mapNotNull { el ->
                val o = el.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
                val en = o.get("en_title")?.takeIf { !it.isJsonNull }?.asString
                val arT = o.get("ar_title")?.takeIf { !it.isJsonNull }?.asString
                if (isNoGenre(en) || isNoGenre(arT)) return@mapNotNull null
                if (ar) arT?.takeIf { it.isNotBlank() } ?: en else en ?: arT
            }
        }.getOrNull().orEmpty()

    val genres: List<String>
        get() = runCatching {
            categories?.takeIf { it.isJsonArray }?.asJsonArray?.mapNotNull { el ->
                val o = el.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
                (o.get("en_title")?.takeIf { !it.isJsonNull }?.asString
                    ?: o.get("ar_title")?.takeIf { !it.isJsonNull }?.asString)?.takeIf { !isNoGenre(it) }
            }
        }.getOrNull().orEmpty()

    /** Genre ids (category "nb"), used to find similar titles ("uncategorized" says nothing: left out). */
    val genreIds: List<String>
        get() = runCatching {
            categories?.takeIf { it.isJsonArray }?.asJsonArray?.mapNotNull { el ->
                val o = el.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
                fun s(k: String) = o.get(k)?.takeIf { !it.isJsonNull }?.asString
                if (isNoGenre(s("en_title")) || isNoGenre(s("ar_title"))) return@mapNotNull null
                s("nb")?.takeIf { it.isNotBlank() }
            }
        }.getOrNull().orEmpty()

    val actors: List<String> get() = cast.filter { it.role == "Actor" }.map { it.name }.ifEmpty { cast.map { it.name } }
    val directors: List<Person> get() = cast.filter { it.role == "Director" }

    /** Actors then directors, with their ids (used for actor pages). */
    val cast: List<Person> get() = people(actorsInfo, "Actor") + people(directorsInfo, "Director")

    private fun people(el: JsonElement?, defaultRole: String): List<Person> = runCatching {
        el?.takeIf { it.isJsonArray }?.asJsonArray?.mapNotNull { e ->
            val o = e.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
            fun s(k: String) = o.get(k)?.takeIf { !it.isJsonNull }?.asString?.takeIf { it.isNotBlank() }
            val name = s("name")?.takeIf { !NOT_A_PERSON.matches(it.trim()) } ?: return@mapNotNull null
            Person(s("nb"), name, roleLabel(s("role")) ?: defaultRole, s("staff_img_medium_thumb") ?: s("staff_img") ?: s("staff_img_thumb"))
        }
    }.getOrNull().orEmpty().distinctBy { (it.id ?: "") + it.name }

    val subtitles: List<Subtitle>
        get() = runCatching {
            translations?.takeIf { it.isJsonArray }?.asJsonArray?.mapNotNull { el ->
                val o = el.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
                fun s(k: String) = o.get(k)?.takeIf { !it.isJsonNull }?.asString
                val file = s("file") ?: return@mapNotNull null
                Subtitle(
                    name = s("name") ?: s("type") ?: "Subtitle",
                    type = s("type").orEmpty(),
                    extension = (s("extention") ?: file.substringAfterLast('.', "")).lowercase(),
                    url = file,
                )
            }
        }.getOrNull().orEmpty()

    /**
     * Intro (and end-credits) ranges, in seconds, from Cinemana's "introSkipping" list: what the
     * official app's "Skip intro" button uses. (Its "hasIntroSkipping" flag isn't needed: the list
     * is used whenever it has ranges, as this app always did.)
     */
    val introScenes: List<LongRange>
        get() = runCatching {
            introSkipping?.takeIf { it.isJsonArray }?.asJsonArray?.mapNotNull { el ->
                val o = el.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
                val s = o.get("start").seconds() ?: return@mapNotNull null
                val e = o.get("end").seconds() ?: return@mapNotNull null
                if (e > s) s..e else null
            }.orEmpty()
        }.getOrNull().orEmpty()

    /**
     * Scenes Cinemana marks as unsuitable for families ("skippingDurations": start[i] … end[i], in
     * seconds). The official app skips them only when "Skip inappropriate scenes" is on. They are not
     * intros: read as intros, a scene marked in the middle of an episode was skipped as "the intro".
     */
    val markedScenes: List<LongRange>
        get() = runCatching {
            val o = skippingDurations?.takeIf { it.isJsonObject }?.asJsonObject ?: return@runCatching emptyList()
            val st = o.get("start")?.takeIf { it.isJsonArray }?.asJsonArray ?: return@runCatching emptyList()
            val en = o.get("end")?.takeIf { it.isJsonArray }?.asJsonArray ?: return@runCatching emptyList()
            (0 until minOf(st.size(), en.size())).mapNotNull { i ->
                val s = st[i].seconds() ?: return@mapNotNull null
                val e = en[i].seconds() ?: return@mapNotNull null
                if (e > s) s..e else null
            }
        }.getOrNull().orEmpty()
}

/** A time the API sends as a number or a string ("83", "83.5"): whole seconds. */
private fun JsonElement?.seconds(): Long? =
    this?.takeIf { it.isJsonPrimitive }?.asString?.trim()?.toDoubleOrNull()?.takeIf { it >= 0 && !it.isNaN() }?.toLong()

data class Subtitle(val name: String, val type: String, val extension: String, val url: String) {
    val label: String get() = name.trim().ifBlank { "Subtitle" } + if (extension.isNotBlank()) " · ${extension.uppercase()}" else ""
    val isArabic: Boolean get() = name.contains("ar", true) || type.contains("ar", true) || name.contains("عرب")
}

data class TranscodedFile(
    @SerializedName("name") val name: String? = null,
    @SerializedName("resolution") val resolution: String? = null,
    @SerializedName("videoUrl") val videoUrl: String? = null,
    @SerializedName("container") val container: String? = null,
    @SerializedName("transcoddedFileName") val fileName: String? = null,
) {
    val height: Int get() = resolution?.filter { it.isDigit() }?.toIntOrNull() ?: 0
    val label: String get() = resolution?.takeIf { it.isNotBlank() } ?: name.orEmpty()
}

data class HomeGroups(@SerializedName("groups") val groups: List<VideoGroup>? = null)

data class VideoGroup(
    @SerializedName("groupsID") val groupsID: String? = null,
    @SerializedName("title") val title: String? = null,
    @SerializedName("hasPagination") val hasPagination: Int? = null,
    @SerializedName("content") val content: List<Video>? = null,
)

data class UserList(
    @SerializedName("data") val data: List<Video>? = null,
    @SerializedName("status") val status: String? = null,
)

data class Category(
    @SerializedName("nb") val nb: String? = null,
    @SerializedName("en_title") val enTitle: String? = null,
    @SerializedName("ar_title") val arTitle: String? = null,
    @SerializedName("langArray") val langArray: JsonElement? = null,
) {
    /** Parsed leniently: a bad shape just means "no language variants". */
    val langs: List<CategoryLang>
        get() = runCatching {
            langArray?.takeIf { it.isJsonArray }?.asJsonArray?.mapNotNull { el ->
                val o = el.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
                fun s(k: String) = o.get(k)?.takeIf { !it.isJsonNull }?.asString
                CategoryLang(s("catNb"), s("langNb"), s("langFreq"))
            }
        }.getOrNull().orEmpty()
}

/** Per-language variant of a genre (the official app's category page can filter by these). */
data class CategoryLang(
    @SerializedName("catNb") val catNb: String? = null,
    @SerializedName("langNb") val langNb: String? = null,
    @SerializedName("langFreq") val langFreq: String? = null,
)

data class TokenResponse(
    @SerializedName("access_token") val accessToken: String? = null,
    @SerializedName("refresh_token") val refreshToken: String? = null,
    @SerializedName("expires_in") val expiresIn: Long? = null,
    @SerializedName("token_type") val tokenType: String? = null,
    @SerializedName("error") val error: String? = null,
    @SerializedName("error_description") val errorDescription: String? = null,
)

data class UserInfo(
    @SerializedName("sub") val sub: String? = null,
    @SerializedName("name") val name: String? = null,
    @SerializedName("preferred_username") val username: String? = null,
    @SerializedName("email") val email: String? = null,
    @SerializedName("given_name") val firstName: String? = null,
    @SerializedName("picture") val picture: String? = null,
)

/** Server-side user lists ("kind" values used by the official app). */
enum class UserListKind(val code: String) {
    WATCHED("1"),     // watch history
    WATCH_LATER("2"), // "My List"
    FAVORITES("3"),
}

data class Person(val id: String?, val name: String, val role: String, val image: String?)

/** Cinemana's stand-in for a missing genre ("uncategorized", "غير مصنف"): not a genre. */
private val NO_GENRE = Regex("""(?i)\s*(?:un-?categori[sz]ed|no\s+category|غير\s+مصنفة?|بدون\s+تصنيف)\s*""")

private fun isNoGenre(name: String?) = name != null && NO_GENRE.matches(name)

/** A name or a category that says "dubbed" ("Arabic dubbed", "… مدبلج", "دبلجة"). */
private fun namesDubbed(t: String) = t.contains("dubbed", ignoreCase = true) || t.contains("مدبلج") || t.contains("دبلجة")

/** Cinemana's stand-ins for a missing name ("Several Directors", "Unknown"…): not people. */
private val NOT_A_PERSON = Regex(
    """(?i)(?:several|various|multiple|many|other)\s+(?:directors?|writers?|actors?|actress(?:es)?|cast|artists?|producers?|people)""" +
        """|unknown|n/?a|none|-+|no\s*(?:staff|cast|actors?)|عدة\s+(?:مخرجين|ممثلين|كتاب)|غير\s+معروف|مجهول"""
)

/** An age rating as cards and pages show it: PG-13, TV-14, R, +13, 18+… */
private val AGE_RATING = Regex(
    """(?i)G|PG|PG-13|R|NC-17|NR|Not Rated|Unrated|TV-(?:Y|Y7|Y7-FV|G|PG|14|MA)|\+?(?:3|6|7|9|10|12|13|14|15|16|17|18|21)\+?"""
)

/**
 * Cinemana sends staff roles as codes ("1" = director, "2" = actor). Known codes become words,
 * real words are kept, anything else is hidden (null).
 */
fun roleLabel(raw: String?): String? {
    val r = raw?.trim().orEmpty()
    return when {
        r.isEmpty() -> null
        r == "1" -> "Director"
        r == "2" -> "Actor"
        r.equals("director", true) -> "Director"
        r.equals("actor", true) || r.equals("actress", true) -> "Actor"
        r.equals("writer", true) -> "Writer"
        r.any { it.isDigit() } -> null
        else -> r.replaceFirstChar { it.uppercase() }
    }
}

/** staff/actorID/{id}/level/{level} */
data class StaffPage(
    @SerializedName("title") val title: String? = null,
    @SerializedName("role") val role: String? = null,
    @SerializedName("imgObjUrl") val imgObjUrl: String? = null,
    @SerializedName("imgMediumThumbObjUrl") val imgMediumThumbObjUrl: String? = null,
    @SerializedName("items") val items: List<Video>? = null,
)

/** Body for recommend.shabakaty.cc (same request the official app sends). */
data class RecommendationsRequest(
    @SerializedName("MovieId") val movieId: String,
    @SerializedName("MovieName") val movieName: String,
    @SerializedName("ReProcessIfExpired") val reprocessIfExpired: Boolean = false,
)

data class RecommendationsResponse(
    @SerializedName("recommendations") val recommendations: List<Video>? = null,
)

/** getCollection/collectionID/{id} items */
/** A collection (franchise: "Harry Potter", "Marvel"…) with its titles. */
data class CollectionItem(
    @SerializedName("id") val id: String? = null,
    @SerializedName("title") val title: String? = null,
    @SerializedName("display_name") val displayName: String? = null,
    @SerializedName("content") val content: List<Video>? = null,
    @SerializedName("groupsID") val groupsID: String? = null,
    @SerializedName("imgObjUrl") val imgObjUrl: String? = null,
    @SerializedName("imgMediumThumbObjUrl") val imgMediumThumbObjUrl: String? = null,
    @SerializedName("imgThumbObjUrl") val imgThumbObjUrl: String? = null,
) {
    val name: String get() = displayName?.takeIf { it.isNotBlank() } ?: title.orEmpty()
}

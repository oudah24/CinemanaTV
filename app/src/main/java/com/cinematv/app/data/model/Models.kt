package com.cinematv.app.data.model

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
    @SerializedName("skippingDurations") val skippingDurations: JsonElement? = null,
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
    val isArabicAudio: Boolean get() = languageNb?.trim() == "9" ||
        // some dubbed copies keep the original's language number but say so in their name ("Steps DUBBED")
        listOf(enTitle, arTitle).any { t -> t != null && (t.contains("dubbed", ignoreCase = true) || t.contains("مدبلج") || t.contains("دبلجة")) }

    /**
     * The item's own title. "custom_*_title" is NOT used: in collection rows the server puts the
     * collection's name there (the official app only uses it as the heading of a collection page).
     */
    fun title(preferArabic: Boolean = false): String {
        val en = enTitle?.takeIf { it.isNotBlank() } ?: customEnTitle?.takeIf { it.isNotBlank() }
        val ar = arTitle?.takeIf { it.isNotBlank() } ?: customArTitle?.takeIf { it.isNotBlank() }
        return (if (preferArabic) ar ?: en else en ?: ar).orEmpty()
    }

    /** Collection name the server attached to this item (used as a "See all" page title). */
    fun collectionTitle(preferArabic: Boolean = false): String? {
        val en = customEnTitle?.takeIf { it.isNotBlank() }
        val ar = customArTitle?.takeIf { it.isNotBlank() }
        return if (preferArabic) ar ?: en else en ?: ar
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
    val displayGenres: List<String>
        get() = runCatching {
            val ar = com.cinematv.app.ui.Strings.arabic
            categories?.takeIf { it.isJsonArray }?.asJsonArray?.mapNotNull { el ->
                val o = el.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
                val en = o.get("en_title")?.takeIf { !it.isJsonNull }?.asString
                val arT = o.get("ar_title")?.takeIf { !it.isJsonNull }?.asString
                if (ar) arT?.takeIf { it.isNotBlank() } ?: en else en ?: arT
            }
        }.getOrNull().orEmpty()

    val genres: List<String>
        get() = runCatching {
            categories?.takeIf { it.isJsonArray }?.asJsonArray?.mapNotNull { el ->
                val o = el.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
                (o.get("en_title")?.takeIf { !it.isJsonNull }?.asString
                    ?: o.get("ar_title")?.takeIf { !it.isJsonNull }?.asString)
            }
        }.getOrNull().orEmpty()

    /** Genre ids (category "nb"), used to find similar titles. */
    val genreIds: List<String>
        get() = runCatching {
            categories?.takeIf { it.isJsonArray }?.asJsonArray?.mapNotNull { el ->
                el.takeIf { it.isJsonObject }?.asJsonObject?.get("nb")?.takeIf { !it.isJsonNull }?.asString?.takeIf { it.isNotBlank() }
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
            val name = s("name") ?: return@mapNotNull null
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

    /** Intro / recap ranges (seconds) used for the "Skip intro" button. */
    val skipRanges: List<LongRange>
        get() = runCatching {
            val out = mutableListOf<LongRange>()
            skippingDurations?.takeIf { it.isJsonObject }?.asJsonObject?.let { o ->
                val starts = o.get("start")?.takeIf { it.isJsonArray }?.asJsonArray
                val ends = o.get("end")?.takeIf { it.isJsonArray }?.asJsonArray
                if (starts != null && ends != null) {
                    val st = (0 until starts.size()).mapNotNull { starts[it].asString.toDoubleOrNull()?.toLong() }
                    val en = (0 until ends.size()).mapNotNull { ends[it].asString.toDoubleOrNull()?.toLong() }
                    // Read as pairs (start[i] … end[i]) …
                    for (i in 0 until minOf(st.size, en.size)) if (en[i] > st[i]) out += st[i]..en[i]
                    // … and also as two segments ("start" = the opening's start/end, "end" = the closing's),
                    // which some titles use. The player keeps only the readings that make sense.
                    if (st.size == 2 && en.size == 2 && st[1] > st[0] && en[1] > en[0]) { out += st[0]..st[1]; out += en[0]..en[1] }
                }
            }
            introSkipping?.takeIf { it.isJsonArray }?.asJsonArray?.forEach { el ->
                val o = el.takeIf { it.isJsonObject }?.asJsonObject ?: return@forEach
                val s = o.get("start")?.asString?.toDoubleOrNull()?.toLong()
                val e = o.get("end")?.asString?.toDoubleOrNull()?.toLong()
                if (s != null && e != null && e > s) out += s..e
            }
            out.distinct()
        }.getOrNull().orEmpty()
}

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

data class ApiStatus(
    @SerializedName("status") val status: String? = null,
    @SerializedName("message") val message: String? = null,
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
data class CollectionItem(
    @SerializedName("id") val id: String? = null,
    @SerializedName("title") val title: String? = null,
    @SerializedName("display_name") val displayName: String? = null,
    @SerializedName("content") val content: List<Video>? = null,
)

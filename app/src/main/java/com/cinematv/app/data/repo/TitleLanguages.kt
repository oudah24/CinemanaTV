package com.cinematv.app.data.repo

import com.cinematv.app.data.model.Video
import com.cinematv.app.data.repo.Facts.ACAST
import com.cinematv.app.data.repo.Facts.CHECKED
import com.cinematv.app.data.repo.Facts.KCAST
import com.cinematv.app.data.repo.Facts.LANG
import com.cinematv.app.data.repo.Facts.TWIN
import com.cinematv.app.data.repo.Facts.VOTES
import kotlinx.coroutines.flow.update
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * What the TV knows of titles' own languages, learnt as they're found on TMDB and as their casts show on Cinemana, and
 * the rules read from it: an Arabic version, an Arabic original, a DUBBED copy. Kept in the small database. Until 1.65
 * part of Backdrops. [check]: asks for a title's full details when its DUBBED sign isn't sure yet (Backdrops does it,
 * through TMDB, in turn with the lookups made ahead).
 */
internal class TitleLanguages(cacheDir: File?, private val keeper: FactKeeper, private val check: (Video) -> Unit) : Kept {
    // ------------------------------------------------------------ titles' own languages (TMDB)

    /** A title's own language on TMDB ("en", "ar"…), by Cinemana id: learnt when it's found there, kept on the TV. */
    private val languages = ConcurrentHashMap<String, String>()

    /** Goes up when a title's language is learnt (cards showing DUBBED look again). */
    val languagesChanged = kotlinx.coroutines.flow.MutableStateFlow(0)

    fun languageNews() = languagesChanged.update { it + 1 }

    /** Where earlier versions kept the languages: moved into the database once ([FactKeeper.loadSaved]). */
    private val languageFile = cacheDir?.resolve("languages.json")

    private val oldPosterFile = cacheDir?.resolve("posters2.json")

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
     * ([Backdrops.noteCast]) outweighs TMDB only where TMDB may well be wrong: an English title on a little-known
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
        if (id !in checked || id !in castChecked || (castSays && !votes.containsKey(id))) check(v)
        return !castSays || (votes[id] ?: 0) >= LITTLE_KNOWN
    }

    /** Titles whose language was decided from their full details on TMDB (countries, spoken languages). */
    private val checked: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** Titles whose cast Cinemana writes mostly in Arabic. */
    private val arabicCast: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** Titles whose cast was looked at ([castSeen]). */
    private val castChecked: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** Titles filmed twice, in English and in Arabic (The Message): never DUBBED, whichever's pictures they show. */
    private val twins: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** How many votes the title's entry has on TMDB (how well known it is: see [isDubbed]). */
    private val votes = ConcurrentHashMap<String, Int>()

    fun hasArabicCast(video: Video, ownOnly: Boolean = false): Boolean {
        if (!ownOnly && video.showId in arabicCast) return true
        val names = runCatching { video.cast.map { it.name } }.getOrNull().orEmpty()
        return names.size >= 2 && names.count { arabicName(it) } * 10 >= names.size * 6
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
    fun noteLanguage(video: Video, found: JSONObject, full: Boolean = false) {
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

    /** The title's own language as learnt so far ("ar", "en"…); null: not known. */
    fun ownLanguageOf(id: String): String? = languages[id]

    /** A title filmed twice, in English and in Arabic ([twins]). */
    fun isTwin(id: String): Boolean = id in twins

    /** Notes a title filmed twice; false when it was known already. */
    fun noteTwin(id: String): Boolean {
        if (!twins.add(id)) return false
        changed(TWIN, id)
        languageNews()
        return true
    }

    /** The title's cast was looked at ([castChecked]). */
    fun castKnown(id: String): Boolean = id in castChecked

    /** The title's language was decided from its full details on TMDB, and how well known it is there. */
    fun fullyChecked(id: String): Boolean = id in checked && votes.containsKey(id)

    /** The title's cast was looked at: written mostly in Arabic ([arabic]) or not. False when its Arabic cast is as it was. */
    fun castSeen(id: String, arabic: Boolean): Boolean {
        if (castChecked.add(id)) changed(KCAST, id)
        if (!(if (arabic) arabicCast.add(id) else arabicCast.remove(id))) return false
        changed(ACAST, id)
        return true
    }

    /** Notes a change to keep ([key] in [name]): saved a few seconds later ([FactKeeper]). */
    private fun changed(name: String, key: String) = keeper.changed(name, key)

    // ------------------------------------------------------------ kept in the small database

    override val stores = setOf(LANG, VOTES, CHECKED, ACAST, KCAST, TWIN)

    override fun row(store: String, key: String): SavedStore.Change {
        val now = System.currentTimeMillis()
        fun flag(set: Set<String>) = SavedStore.Change(store, key, if (key in set) "1" else null, now)
        return when (store) {
            LANG -> SavedStore.Change(store, key, languages[key], now)
            VOTES -> SavedStore.Change(store, key, votes[key]?.toString(), now)
            CHECKED -> flag(checked)
            ACAST -> flag(arabicCast)
            KCAST -> flag(castChecked)
            TWIN -> flag(twins)
            else -> SavedStore.Change(store, key, null, now)
        }
    }

    override fun read(db: SavedStore) {
        db.read(LANG, 6000).forEach { languages.putIfAbsent(it.key, it.value) }
        db.read(CHECKED, 6000).forEach { checked.add(it.key) }
        db.read(ACAST, 2000).forEach { arabicCast.add(it.key) }
        db.read(KCAST, 6000).forEach { castChecked.add(it.key) }
        db.read(TWIN, 2000).forEach { twins.add(it.key) }
        db.read(VOTES, 6000).forEach { r -> r.value.toIntOrNull()?.let { votes.putIfAbsent(r.key, it) } }
    }

    override fun readOld(): Map<String, Collection<String>> {
        readLanguages()
        return mapOf(LANG to languages.keys, CHECKED to checked, ACAST to arabicCast, KCAST to castChecked)
    }

    override val oldFiles get() = listOf(languageFile, oldPosterFile)

    private companion object {
        /** An entry with fewer votes on TMDB is little known (its details may be sloppy: see [isDubbed]). */
        const val LITTLE_KNOWN = 25
        /** Countries whose films and shows are in Arabic (ISO 3166-1). */
        val ARAB_COUNTRIES = setOf(
            "AE", "BH", "DZ", "EG", "IQ", "JO", "KW", "LB", "LY", "MA", "OM", "PS", "QA", "SA", "SD", "SY", "TN", "YE",
        )
    }
}

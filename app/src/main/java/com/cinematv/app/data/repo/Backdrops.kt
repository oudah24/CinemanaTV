package com.cinematv.app.data.repo

import com.cinematv.app.attempt
import com.cinematv.app.data.model.Video
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * What the app learns about titles from TMDB and TVmaze, and keeps (until 1.65 one class of 1,919 lines; now parts that
 * each own their state, and this, which builds and wires them):
 *  - [backgrounds]: a title page's sharp background pictures, and which one starts a visit;
 *  - [cards]: what the wide cards are made from, the look chosen by hand, where a card's pictures came from;
 *  - [languages]: titles' own languages, and the Arabic version, Arabic original and DUBBED rules read from them;
 *  - [writing]: what the text reader found written on pictures;
 *  - [episodes]: a show's episodes on TMDB (lengths, names, pictures) and how its names are lined up;
 *  - [extras]: a title's story, cast photos and trailers on TMDB.
 * Under them: [TmdbMatcher] (which entry on TMDB a title is), [Tmdb] (the API, in turns) and [FactKeeper] (the small
 * database). Arrows go down only: a part asks the ones below it, never one beside or above it. Kept here: the jobs that
 * span parts (a title's cast noted, a DUBBED sign made sure) and the app's own (the database read and saved, TMDB
 * checked).
 */
class Backdrops(
    http: OkHttpClient,
    cacheDir: File?,
    tvmaze: EpisodeTitles,
    /** The app's own files: the small database is kept there (see [keptFile]). */
    keepDir: File? = null,
    /** TMDB's key (tests: a stand-in). */
    tmdbKey: String = com.cinematv.app.BuildConfig.TMDB_API_KEY,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val tmdb: Tmdb = Tmdb(http, tmdbKey)
    private val keeper: FactKeeper = FactKeeper(keptFile(cacheDir, keepDir, "saved.db"), scope) { listOf(languages, backgrounds, cards, writing, episodes) }
    internal val languages: TitleLanguages = TitleLanguages(cacheDir, keeper) { checkLanguage(it) }
    private val matcher: TmdbMatcher = TmdbMatcher(tmdb, tvmaze, languages)
    internal val backgrounds: TitleBackgrounds = TitleBackgrounds(cacheDir, tmdb, matcher, tvmaze, keeper, scope)
    internal val cards: CardLooks = CardLooks(cacheDir, tmdb, matcher, tvmaze, languages, backgrounds, keeper, scope)
        .also { cards -> backgrounds.found = cards::pageFound }
    internal val writing: PictureWriting = PictureWriting(cacheDir, keeper)
    internal val episodes: EpisodesOnTmdb = EpisodesOnTmdb(cacheDir, tmdb, matcher, keeper)
    internal val extras: TitleExtras = TitleExtras(tmdb, matcher)

    /**
     * Reads what was saved (once, at start) so cards and backgrounds can use it straight away. Everyone
     * who asks waits until it's read (Home shows its cards after this, so no card starts as a plain one
     * just because the list wasn't read yet, then changes).
     */
    suspend fun loadSaved() = keeper.loadSaved()
    val savedReady: Boolean get() = keeper.ready

    /** Saves what changed, now (the app goes to the background, where it may be closed). */
    fun saveNow() = keeper.saveNow()

    /** "ok", "nokey" (none in this build), "badkey" (not accepted), "images" (pictures blocked) or "net:<reason>". */
    suspend fun check(): String = tmdb.check()



    /** Loads a title's full details from Cinemana (its cast: see [noteCast]); set by the repository. */
    @Volatile var details: (suspend (String) -> Unit)? = null

    /**
     * The title's cast, as its full details on Cinemana list it: mostly written in Arabic means an Arabic
     * title (dubbed copies list the original actors in Latin letters), or Arabic voices.
     */
    fun noteCast(video: Video) {
        if (video.actorsInfo == null && video.directorsInfo == null) return
        val id = video.showId
        val arabic = languages.hasArabicCast(video, ownOnly = true)
        if (!languages.castSeen(id, arabic)) return
        // an English title found before its cast was known: looked up again, so a title filmed twice gets its
        // Arabic version's pictures when that has wide ones (TmdbMatcher.found)
        if (arabic && languages.ownLanguageOf(id) == "en" && !languages.isTwin(id)) {
            matcher.forget(id)
            cards.forget(id)
        }
        languages.languageNews()
    }

    private val checking: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /**
     * A title shown as DUBBED before its cast, countries and spoken languages (or how well known it is) were
     * looked at: its full details are asked for once, on Cinemana (its cast) and on TMDB (in turn with the
     * other lookups made ahead), and its DUBBED sign follows.
     */
    private fun checkLanguage(v: Video) {
        if (tmdb.noKey || !checking.add(v.showId)) return
        scope.launch {
            tmdb.aheadGate.withPermit {
                if (!languages.castKnown(v.showId)) attempt { details?.invoke(v.showId) }
                if (languages.fullyChecked(v.showId)) return@withPermit
                withContext(Dispatchers.IO) {
                    attempt {
                        val (kind, id) = matcher.findOnTmdb(v, v.isSeries || v.isEpisode) ?: return@attempt
                        if (kind != "collection") tmdb.get("https://api.themoviedb.org/3/$kind/$id")?.let { languages.noteLanguage(v, JSONObject(it), full = true) }
                    }
                }
            }
        }
    }
}

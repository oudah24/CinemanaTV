package com.cinematv.app.data.repo

import com.cinematv.app.BuildConfig
import com.cinematv.app.attempt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

/**
 * TMDB's API as the app asks it: with the key from the GitHub secret TMDB_API_KEY ([noKey]: none in this build, so
 * everything that needs TMDB is skipped), its answers kept on the TV for a few days (Network.lookupHttp), in turns. Until
 * 1.65 part of Backdrops; [key] is given only by the tests (a stand-in: the real one never leaves the build).
 */
internal class Tmdb(private val http: OkHttpClient, key: String = BuildConfig.TMDB_API_KEY) {
    private val key = key.trim()

    /** No key in this build: TMDB isn't asked. */
    val noKey: Boolean get() = key.isBlank()

    /** Lookups for what's on screen take turns here (four at a time). */
    val gate = Semaphore(4)
    /** Lookups made ahead of time take turns here, so a card on screen never waits behind them. */
    val aheadGate = Semaphore(2)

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

    /**
     * Body of a successful answer; null for "not found". Throws when TMDB can't be reached. Answers are kept
     * on the TV for a few days (Network.lookupHttp); [fresh]: asked again anyway (Settings' check).
     * Works with either kind of TMDB key: the short "API Key" or the long "Read Access Token".
     */
    fun get(url: String, fresh: Boolean = false): String? {
        // The same thing wanted by two at once (a title's card and its background find it on TMDB side by side): the second
        // waits for the first and has the answer kept on the TV. (Series and finds were asked again 28 times in six
        // minutes on the owner's TV; how many of them for this, the next photos tell.)
        val mine = java.util.concurrent.CountDownLatch(1)
        val other = if (fresh) null else asking.putIfAbsent(url, mine)
        if (other != null) { other.await(20, java.util.concurrent.TimeUnit.SECONDS); return ask(url, false) }
        try { return ask(url, fresh) } finally { asking.remove(url, mine); mine.countDown() }
    }
    private val asking = java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.CountDownLatch>()

    private fun ask(url: String, fresh: Boolean): String? {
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

    /** A picture's bytes (TMDB's image server); null when it isn't there. Throws when it can't be reached. */
    fun picture(url: String): ByteArray? =
        http.newCall(Request.Builder().url(url).build()).execute().use { r -> if (r.isSuccessful) r.body?.bytes() else null }
}

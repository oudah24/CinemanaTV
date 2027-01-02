package com.cinematv.app.data.repo

import android.os.Build
import com.cinematv.app.data.api.AccountApi
import com.cinematv.app.data.api.CinemanaApi
import com.cinematv.app.perf.Perf
import kotlinx.coroutines.runBlocking
import okhttp3.Authenticator
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okhttp3.Route
import okio.buffer
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.util.concurrent.TimeUnit

object Endpoints {
    const val CINEMANA = "https://cinemana.shabakaty.cc/api/android/"
    const val ACCOUNT = "https://account.shabakaty.cc/"
    const val RECOMMEND = "https://recommend.shabakaty.cc/api/recommendation/recommend/"

    /** OAuth clients used by Cinemana's own apps (password sign-in). */
    val PASSWORD_CLIENTS = listOf(OAuthClient("Cinemana.Mobile.Id"), OAuthClient("Shabakaty.Mobile"))

    const val SCOPE = "openid email offline_access earthlink.profile"

    /** Same User-Agent shape as the official app so the backend treats us like it. */
    val USER_AGENT: String =
        "Android ${Build.VERSION.RELEASE}; Cinemana 5.3.4; ${Build.MANUFACTURER} ${Build.MODEL}"
}

/**
 * Whether Cinemana can be reached: requests that fail for want of a connection (after their own quick retries)
 * and answers that come back. Lists and pages that couldn't load try again by themselves, at once when the TV
 * says its connection is back ([back]); meanwhile a small note says so (ReconnectingPill).
 */
object Connection {
    /** Since when requests fail (0: the last one was answered). */
    val troubleSince = kotlinx.coroutines.flow.MutableStateFlow(0L)
    @Volatile private var lastFailure = 0L
    private val _back = kotlinx.coroutines.flow.MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    /** The TV's connection came back (Android says so). */
    val back: kotlinx.coroutines.flow.SharedFlow<Unit> = _back

    fun failed() {
        lastFailure = System.currentTimeMillis()
        troubleSince.compareAndSet(0L, lastFailure)
    }
    fun answered() { if (troubleSince.value != 0L) troubleSince.value = 0L }
    fun cameBack() { _back.tryEmit(Unit) }
    /** A request failed in the last 20 seconds. */
    fun failingLately(): Boolean = System.currentTimeMillis() - lastFailure < 20_000
    /** Nothing failed for a while: a later failure counts as new trouble. */
    fun settle(since: Long) { troubleSince.compareAndSet(since, 0L) }
}

/**
 * What the videos' downloads bring in, byte by byte: the player's own reads and the background download of the
 * rest of a title (everything through [Network.videoHttp]). Playback details shows the speed from it. (Before 1.58
 * it showed Media3's own estimate, which sees only the player's reads: once the rest of a title was on the TV it
 * kept its last reading, or its first guess, whatever came in.)
 */
object VideoTraffic {
    private val total = java.util.concurrent.atomic.AtomicLong()
    fun add(bytes: Long) { total.addAndGet(bytes) }
    /** All bytes so far. */
    fun bytes(): Long = total.get()

    /** Counts what a video download's answer brings in, as it's read. */
    internal val counter = Interceptor { chain ->
        val response = chain.proceed(chain.request())
        val body = response.body ?: return@Interceptor response
        response.newBuilder().body(Counted(body)).build()
    }

    private class Counted(private val body: okhttp3.ResponseBody) : okhttp3.ResponseBody() {
        private val counted by lazy {
            object : okio.ForwardingSource(body.source()) {
                override fun read(sink: okio.Buffer, byteCount: Long): Long =
                    super.read(sink, byteCount).also { if (it > 0) add(it) }
            }.buffer()
        }
        override fun contentType() = body.contentType()
        override fun contentLength() = body.contentLength()
        override fun source(): okio.BufferedSource = counted
    }
}

data class OAuthClient(val id: String, val secret: String = "secret") {
    val basic: String
        get() = "Basic " + android.util.Base64.encodeToString("$id:$secret".toByteArray(), android.util.Base64.NO_WRAP)
}

/**
 * A request about one account while another is signed in (or none): not sent, so it can't change or read the other
 * account's things; it waits for its own account (a change for Cinemana stays kept for it).
 */
class AccountChanged : java.io.IOException("another account is signed in")

/** Which account a request went out for (the one signed in when it was sent). */
private class SentFor(val userId: String)

/** The account a request names itself (Cinemana's lists, history and subscriptions name it as "user_id"). */
internal fun accountNamed(req: okhttp3.Request): String? = (req.body as? okhttp3.FormBody)?.let { f ->
    (0 until f.size).firstOrNull { f.name(it) == "user_id" }?.let { f.value(it) }
}

/**
 * Fire TV Wi-Fi drops for a moment now and then: reads (GET, and the history list) are tried twice more, after a short
 * pause, before an error is shown. The whole answer is read here, so one that breaks off midway is tried again as well:
 * until 1.64 only a request that failed before its answer began was, and one cut off while it came reached the page at
 * once ("Can't reach Cinemana" on the way to the next episode, the owner's TV, 24 Dec). Cinemana's and Shabakaty's
 * answers are small (this client carries nothing else). Writes are never repeated; nor is a request the app called
 * off, or one for another account. [pause]: how it waits (the tests don't).
 */
internal class RetryReads(private val pause: (Long) -> Unit = { Thread.sleep(it) }) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val req = chain.request()
        val safeToRepeat = req.method == "GET" || req.url.encodedPath.endsWith("/history/")
        var attempt = 0
        while (true) {
            try {
                val answer = chain.proceed(req)
                return if (safeToRepeat) whole(answer) else answer
            } catch (e: java.io.IOException) {
                if (!safeToRepeat || attempt >= 2 || chain.call().isCanceled() || e is AccountChanged) throw e
                try { pause(if (attempt == 0) 600L else 1_600L) } catch (_: InterruptedException) { throw e }
                attempt++
            }
        }
    }

    /** [answer] with its body read to its end here (a connection that drops midway throws here, inside the retries). */
    private fun whole(answer: Response): Response {
        val body = answer.body ?: return answer
        val bytes = try { body.bytes() } finally { body.close() }
        return answer.newBuilder().body(bytes.toResponseBody(body.contentType())).build()
    }
}

/**
 * Requests to Cinemana that no one waits for right now: "More like this" and "Because you watched" (up to 24 titles'
 * details at a time), a person's titles (up to 80), the watch history read again. Only [AT_ONCE] of them go out together,
 * and the client takes [LEFT_FREE] more: what you open and Play never stand in line behind them. (Until 1.67 all shared
 * the client's 5 places, first come, first served.) Only the request itself goes in [ask], never one within another.
 */
internal object Behind {
    const val AT_ONCE = 5
    const val LEFT_FREE = 3
    private val places = kotlinx.coroutines.sync.Semaphore(AT_ONCE + 3)
    suspend fun <T> ask(request: suspend () -> T): T { places.acquire(); try { return request() } finally { places.release() } }
}

class Network(private val stores: Stores, private val refresher: suspend (failedToken: String?) -> Boolean) {

    private val headers = Interceptor { chain ->
        val req = chain.request()
        val b = req.newBuilder().header("User-Agent", Endpoints.USER_AGENT)
        val host = req.url.host
        if (host.startsWith("cinemana.") || host.startsWith("recommend.")) {
            val s = stores.cachedSession
            // a request for one account never goes out with another one's sign-in (one made before signing out)
            val named = accountNamed(req)
            if (named != null && named != s?.userId) throw AccountChanged()
            // The official app sends the raw access token in "authorization" (no "Bearer").
            s?.let { b.header("authorization", it.accessToken).tag(SentFor::class.java, SentFor(it.userId)) }
        }
        chain.proceed(b.build())
    }

    /**
     * Retries once with a refreshed token when the Cinemana API answers 401: only for the account it went out for
     * (another account signed in meanwhile gets nothing of a request made for the one before).
     */
    private val authenticator = Authenticator { _: Route?, response: Response ->
        if (!response.request.url.host.let { it.startsWith("cinemana.") || it.startsWith("recommend.") }) return@Authenticator null
        if (response.priorResponse != null) return@Authenticator null
        val sentFor = response.request.tag(SentFor::class.java)?.userId
        if (sentFor != null && sentFor != stores.cachedSession?.userId) return@Authenticator null
        // the token this request actually went out with (another request may have refreshed since)
        val before = response.request.header("authorization") ?: stores.cachedSession?.accessToken ?: return@Authenticator null
        val ok = runBlocking { refresher(before) }
        val now = stores.cachedSession
        val after = now?.accessToken
        if (!ok || after == null || after == before || (sentFor != null && now.userId != sentFor)) null
        else response.request.newBuilder().header("authorization", after).build()
    }

    /**
     * Notes whether Cinemana answers (see [Connection]): only Cinemana's own servers count (a slow account server
     * isn't "Cinemana can't be reached"); a call cancelled by the app itself says nothing.
     */
    private val watch = Interceptor { chain ->
        val host = chain.request().url.host
        val cinemana = host.startsWith("cinemana.") || host.startsWith("recommend.")
        try {
            chain.proceed(chain.request()).also { if (cinemana) Connection.answered() }
        } catch (e: java.io.IOException) {
            if (cinemana && !chain.call().isCanceled() && e !is AccountChanged) Connection.failed()
            throw e
        }
    }

    /**
     * Connections are kept open 10 minutes after their last use (instead of 5): moving around the app
     * and pressing Play find Cinemana's servers already connected (no new secure handshake).
     */
    private fun keptOpen() = okhttp3.ConnectionPool(8, 10, TimeUnit.MINUTES)

    // (the clients are made when first used, away from the start: CinemaApp warms them up in the background)
    val okHttp: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectionPool(keptOpen())
            // (more at a time than what no one waits for may take: see [Behind])
            .dispatcher(okhttp3.Dispatcher().apply { maxRequestsPerHost = Behind.AT_ONCE + Behind.LEFT_FREE })
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .addInterceptor(watch)
            .addInterceptor(RetryReads())
            .addInterceptor(headers)
            .authenticator(authenticator)
            .apply { if (Perf.on) eventListenerFactory(Perf.requests("Cinemana")) }
            .build()
    }

    /**
     * Plain client for pictures and subtitles (no auth header, longer timeouts). Pictures load 8 at a
     * time per server (instead of 5), so a row you scroll into fills in sooner.
     */
    val mediaHttp: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectionPool(keptOpen())
            .dispatcher(okhttp3.Dispatcher().apply { maxRequestsPerHost = 8 })
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .addInterceptor { c -> c.proceed(c.request().newBuilder().header("User-Agent", Endpoints.USER_AGENT).build()) }
            .apply { if (Perf.on) eventListenerFactory(Perf.requests("Pictures")) }     // (the clients made from it too, but for these)
            .build()
    }

    /**
     * The same client for the video itself, with a queue of its own: Home's pictures loading in the
     * background never make the video wait for a free connection (it starts and seeks sooner). A
     * connection that stops answering is given up sooner, so the player turns to the part already on
     * the TV instead of waiting.
     */
    val videoHttp: OkHttpClient by lazy {
        mediaHttp.newBuilder().dispatcher(okhttp3.Dispatcher())
            .connectTimeout(15, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS)
            .addInterceptor(VideoTraffic.counter)       // Playback details' download speed
            .apply { if (Perf.on) eventListenerFactory(Perf.requests("Videos", repeated = false)) }
            .build()
    }

    /**
     * Big background pictures (full-size, often 4K files) have a queue of their own, 3 at a time per
     * server: the posters on the cards never wait behind them for a free connection.
     */
    val bigPicturesHttp: OkHttpClient by lazy {
        mediaHttp.newBuilder().dispatcher(okhttp3.Dispatcher().apply { maxRequestsPerHost = 3 }).build()
    }

    /**
     * Pictures fetched ahead of time (cards not on screen yet): a slow lane of their own, 2 at a time,
     * so whatever is on screen always loads first.
     */
    val aheadHttp: OkHttpClient by lazy {
        mediaHttp.newBuilder().dispatcher(okhttp3.Dispatcher().apply { maxRequests = 2; maxRequestsPerHost = 2 }).build()
    }

    /**
     * TMDB's and TVmaze's answers (titles' details and pictures lists, episodes, cast) are kept on the TV for a
     * while (TMDB's 3 days, TVmaze's 12 hours), so a restart doesn't ask them again; pictures aren't kept here
     * (the picture loader keeps its own). [dir]: where (none: nothing kept).
     */
    fun lookupHttp(dir: java.io.File?): OkHttpClient {
        if (dir == null) return mediaHttp
        return mediaHttp.newBuilder()
            .cache(okhttp3.Cache(dir.resolve("lookups"), 24L * 1024 * 1024))
            .apply { if (Perf.on) eventListenerFactory(Perf.requests("TMDB")) }
            .addNetworkInterceptor { chain ->
                val answer = chain.proceed(chain.request())
                val keep = when (chain.request().url.host) {
                    "api.themoviedb.org" -> 3 * 24 * 3600
                    "api.tvmaze.com" -> 12 * 3600
                    else -> 0
                }
                if (keep > 0 && (answer.isSuccessful || answer.code == 404)) {
                    answer.newBuilder().removeHeader("Pragma").removeHeader("Expires").header("Cache-Control", "public, max-age=$keep").build()
                } else answer.newBuilder().header("Cache-Control", "no-store").build()
            }
            .build()
    }

    val cinemana: CinemanaApi by lazy {
        Retrofit.Builder()
            .baseUrl(Endpoints.CINEMANA)
            .client(okHttp)
            .addConverterFactory(GsonConverterFactory.create())
            .build()
            .create(CinemanaApi::class.java)
    }

    val account: AccountApi by lazy {
        Retrofit.Builder()
            .baseUrl(Endpoints.ACCOUNT)
            .client(okHttp)
            .addConverterFactory(GsonConverterFactory.create())
            .build()
            .create(AccountApi::class.java)
    }
}

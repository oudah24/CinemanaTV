package com.cinematv.app.data.repo

import android.os.Build
import com.cinematv.app.data.api.AccountApi
import com.cinematv.app.data.api.CinemanaApi
import kotlinx.coroutines.runBlocking
import okhttp3.Authenticator
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.Route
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

data class OAuthClient(val id: String, val secret: String = "secret") {
    val basic: String
        get() = "Basic " + android.util.Base64.encodeToString("$id:$secret".toByteArray(), android.util.Base64.NO_WRAP)
}

class Network(private val stores: Stores, private val refresher: suspend (failedToken: String?) -> Boolean) {

    private val headers = Interceptor { chain ->
        val b = chain.request().newBuilder().header("User-Agent", Endpoints.USER_AGENT)
        val host = chain.request().url.host
        if (host.startsWith("cinemana.") || host.startsWith("recommend.")) {
            // The official app sends the raw access token in "authorization" (no "Bearer").
            stores.cachedSession?.let { b.header("authorization", it.accessToken) }
        }
        chain.proceed(b.build())
    }

    /** Retries once with a refreshed token when the Cinemana API answers 401. */
    private val authenticator = Authenticator { _: Route?, response: Response ->
        if (!response.request.url.host.let { it.startsWith("cinemana.") || it.startsWith("recommend.") }) return@Authenticator null
        if (response.priorResponse != null) return@Authenticator null
        // the token this request actually went out with (another request may have refreshed since)
        val before = response.request.header("authorization") ?: stores.cachedSession?.accessToken ?: return@Authenticator null
        val ok = runBlocking { refresher(before) }
        val after = stores.cachedSession?.accessToken
        if (!ok || after == null || after == before) null
        else response.request.newBuilder().header("authorization", after).build()
    }

    /**
     * Fire TV Wi-Fi drops for a moment now and then: reads (GET, and the history list) are retried
     * twice with a short pause before an error is shown. Writes are never repeated.
     */
    private val retry = Interceptor { chain ->
        val req = chain.request()
        val safeToRepeat = req.method == "GET" || req.url.encodedPath.endsWith("/history/")
        var attempt = 0
        while (true) {
            try {
                return@Interceptor chain.proceed(req)
            } catch (e: java.io.IOException) {
                if (!safeToRepeat || attempt >= 2 || chain.call().isCanceled()) throw e
                try { Thread.sleep(if (attempt == 0) 600L else 1_600L) } catch (_: InterruptedException) { throw e }
                attempt++
            }
        }
        throw IllegalStateException("unreachable")
    }

    /**
     * Connections are kept open 10 minutes after their last use (instead of 5): moving around the app
     * and pressing Play find Cinemana's servers already connected (no new secure handshake).
     */
    private fun keptOpen() = okhttp3.ConnectionPool(8, 10, TimeUnit.MINUTES)

    val okHttp: OkHttpClient = OkHttpClient.Builder()
        .connectionPool(keptOpen())
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .addInterceptor(retry)
        .addInterceptor(headers)
        .authenticator(authenticator)
        .build()

    /**
     * Plain client for pictures and subtitles (no auth header, longer timeouts). Pictures load 8 at a
     * time per server (instead of 5), so a row you scroll into fills in sooner.
     */
    val mediaHttp: OkHttpClient = OkHttpClient.Builder()
        .connectionPool(keptOpen())
        .dispatcher(okhttp3.Dispatcher().apply { maxRequestsPerHost = 8 })
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .addInterceptor { c -> c.proceed(c.request().newBuilder().header("User-Agent", Endpoints.USER_AGENT).build()) }
        .build()

    /**
     * The same client for the video itself, with a queue of its own: Home's pictures loading in the
     * background never make the video wait for a free connection (it starts and seeks sooner). A
     * connection that stops answering is given up sooner, so the player turns to the part already on
     * the TV instead of waiting.
     */
    val videoHttp: OkHttpClient = mediaHttp.newBuilder().dispatcher(okhttp3.Dispatcher())
        .connectTimeout(15, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).build()

    /**
     * Big background pictures (full-size, often 4K files) have a queue of their own, 3 at a time per
     * server: the posters on the cards never wait behind them for a free connection.
     */
    val bigPicturesHttp: OkHttpClient = mediaHttp.newBuilder()
        .dispatcher(okhttp3.Dispatcher().apply { maxRequestsPerHost = 3 }).build()

    /**
     * Pictures fetched ahead of time (cards not on screen yet): a slow lane of their own, 2 at a time,
     * so whatever is on screen always loads first.
     */
    val aheadHttp: OkHttpClient = mediaHttp.newBuilder()
        .dispatcher(okhttp3.Dispatcher().apply { maxRequests = 2; maxRequestsPerHost = 2 }).build()

    val cinemana: CinemanaApi = Retrofit.Builder()
        .baseUrl(Endpoints.CINEMANA)
        .client(okHttp)
        .addConverterFactory(GsonConverterFactory.create())
        .build()
        .create(CinemanaApi::class.java)

    val account: AccountApi = Retrofit.Builder()
        .baseUrl(Endpoints.ACCOUNT)
        .client(okHttp)
        .addConverterFactory(GsonConverterFactory.create())
        .build()
        .create(AccountApi::class.java)
}

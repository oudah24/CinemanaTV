package com.cinematv.app.data.repo

import android.os.Build
import com.cinematv.app.data.api.AccountApi
import com.cinematv.app.data.api.CinemanaApi
import kotlinx.coroutines.runBlocking
import okhttp3.Authenticator
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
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

    /**
     * Candidates for the TV "QR login" (OAuth device flow). Shabakaty's own TV apps
     * (Cinemana Leanback / shstore.com/CTV) use it; their exact client id isn't public,
     * so these are tried in order until the identity server accepts one.
     */
    val DEVICE_CLIENTS = listOf(
        "Cinemana.Leanback.Id", "Cinemana.Leanback", "Cinemana.TV.Id", "Cinemana.Tv.Id", "Cinemana.TV",
        "Cinemana.CTV.Id", "Cinemana.CTV", "Cinemana.SmartTV.Id", "Cinemana.SmartTv.Id", "Shabakaty.TV",
        "Shabakaty.Tv", "Cinemana.Web.Id", "Cinemana.Mobile.Id", "Shabakaty.Mobile",
    ).map { OAuthClient(it) }
    const val SCOPE = "openid email offline_access earthlink.profile"

    /** Same User-Agent shape as the official app so the backend treats us like it. */
    val USER_AGENT: String =
        "Android ${Build.VERSION.RELEASE}; Cinemana 5.3.4; ${Build.MANUFACTURER} ${Build.MODEL}"
}

data class OAuthClient(val id: String, val secret: String = "secret") {
    val basic: String
        get() = "Basic " + android.util.Base64.encodeToString("$id:$secret".toByteArray(), android.util.Base64.NO_WRAP)
}

class Network(private val stores: Stores, private val refresher: suspend () -> Boolean) {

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
        val before = stores.cachedSession?.accessToken ?: return@Authenticator null
        val ok = runBlocking { refresher() }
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

    val okHttp: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .addInterceptor(retry)
        .addInterceptor(headers)
        .authenticator(authenticator)
        .build()

    /** Plain client for media/subtitle downloads (no auth header, longer timeouts). */
    val mediaHttp: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .addInterceptor { c -> c.proceed(c.request().newBuilder().header("User-Agent", Endpoints.USER_AGENT).build()) }
        .build()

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

@Suppress("unused")
private fun Request.isCinemana() = url.host.startsWith("cinemana.")

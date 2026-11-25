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

    /**
     * OAuth client used by Cinemana's own apps ("Cinemana.Mobile.Id:secret", base64).
     * The second one is the client id used by the newer Shabakaty mobile app; it is
     * tried automatically if the first one is ever rejected.
     */
    val CLIENTS = listOf(
        "Basic Q2luZW1hbmEuTW9iaWxlLklkOnNlY3JldA==",
        "Basic " + android.util.Base64.encodeToString("Shabakaty.Mobile:secret".toByteArray(), android.util.Base64.NO_WRAP),
    )
    const val SCOPE = "openid email offline_access earthlink.profile"

    /** Same User-Agent shape as the official app so the backend treats us like it. */
    val USER_AGENT: String =
        "Android ${Build.VERSION.RELEASE}; Cinemana 5.3.4; ${Build.MANUFACTURER} ${Build.MODEL}"
}

class Network(private val stores: Stores, private val refresher: suspend () -> Boolean) {

    private val headers = Interceptor { chain ->
        val b = chain.request().newBuilder().header("User-Agent", Endpoints.USER_AGENT)
        val host = chain.request().url.host
        if (host.startsWith("cinemana.")) {
            // The official app sends the raw access token in "authorization" (no "Bearer").
            stores.cachedSession?.let { b.header("authorization", it.accessToken) }
        }
        chain.proceed(b.build())
    }

    /** Retries once with a refreshed token when the Cinemana API answers 401. */
    private val authenticator = Authenticator { _: Route?, response: Response ->
        if (response.request.url.host.startsWith("account.")) return@Authenticator null
        if (response.priorResponse != null) return@Authenticator null
        val before = stores.cachedSession?.accessToken ?: return@Authenticator null
        val ok = runBlocking { refresher() }
        val after = stores.cachedSession?.accessToken
        if (!ok || after == null || after == before) null
        else response.request.newBuilder().header("authorization", after).build()
    }

    val okHttp: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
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

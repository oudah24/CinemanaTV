package com.cinematv.app.data.repo

import android.os.Build
import com.cinematv.app.data.model.TokenResponse
import com.google.gson.Gson
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private val SUB_CLAIM = Regex("\"sub\"\\s*:\\s*\"([^\"]+)\"")

class AuthRepository(private val stores: Stores) {
    lateinit var network: Network
    private val mutex = Mutex()

    val session get() = stores.session
    val isLoggedIn: Boolean get() = stores.cachedSession != null

    // ------------------------------------------------------------ username / password
    /**
     * Tries every known app client and scope combination (the server answers a plain
     * HTTP 400 for a scope or client it doesn't like). Stops early on wrong credentials.
     */
    suspend fun login(username: String, password: String): Result<Unit> = runCatching {
        val scopes = listOf(
            Endpoints.SCOPE,
            "openid email offline_access earthlink.profile fileservice songster", // official app's full scope
            "openid offline_access",
            "openid",
        )
        var lastError = com.cinematv.app.ui.t("Login failed")
        for (client in Endpoints.PASSWORD_CLIENTS) {
            for (scope in scopes) {
                val resp = network.account.passwordToken(client.basic, username.trim(), password, scope)
                val body = resp.body()
                if (resp.isSuccessful && body?.accessToken != null) {
                    persist(body, fallbackName = username.trim(), clientId = client.id)
                    registerDevice()
                    return@runCatching
                }
                val raw = resp.errorBody()?.string().orEmpty()
                val parsed = runCatching { Gson().fromJson(raw, TokenResponse::class.java) }.getOrNull()
                val code = parsed?.error ?: ""
                val desc = parsed?.errorDescription?.takeIf { it.isNotBlank() }
                if (code == "invalid_grant") {
                    throw IllegalStateException(
                        com.cinematv.app.ui.t("Wrong email/username or password.") +
                            (desc?.let { " ($it)" } ?: "") + "\n" +
                            com.cinematv.app.ui.t("An account made with Google has no password yet: set one with “Forgot password” on account.shabakaty.cc.")
                    )
                }
                lastError = com.cinematv.app.ui.t("Login failed") + " (HTTP ${resp.code()}${if (code.isNotBlank()) ": $code" else ""})" +
                    (desc?.let { " – $it" } ?: raw.take(120).takeIf { code.isBlank() && it.isNotBlank() }?.let { " – $it" } ?: "")
                if (code == "invalid_client" || code == "unauthorized_client") break  // next client
            }
        }
        throw IllegalStateException(lastError)
    }

    // ------------------------------------------------------------ tokens
    /**
     * Called by the OkHttp authenticator and before requests when the token is close to expiry.
     * [failedToken] is the token a request was refused with: when several requests fail at once,
     * only the first refreshes and the rest reuse its new token.
     */
    suspend fun refresh(failedToken: String? = null): Boolean {
        return mutex.withLock {
            val now = stores.cachedSession
            if (failedToken != null && now != null && now.accessToken != failedToken && !now.isExpired) true
            else refreshLocked()
        }
    }

    private suspend fun refreshLocked(): Boolean {
        val s = stores.cachedSession ?: return false
        if (s.refreshToken.isBlank()) return false
        val client = OAuthClient(s.clientId)
        // Sign-in may have succeeded with a narrower scope than the default one, and asking for more
        // than was granted is refused ("invalid_scope"), so the second try leaves the scope out.
        var lastCode = 0
        for (scope in listOf(Endpoints.SCOPE, null)) {
            val resp = runCatching {
                network.account.refreshToken(client.basic, s.refreshToken, scope)
            }.getOrNull() ?: return false            // no connection: keep the session, try again later
            val body = resp.body()
            if (resp.isSuccessful && body?.accessToken != null) {
                persist(body, fallbackName = s.displayName, keepUserId = s.userId, clientId = s.clientId)
                return true
            }
            lastCode = resp.code()
            val error = runCatching {
                Gson().fromJson(resp.errorBody()?.string().orEmpty(), TokenResponse::class.java)?.error
            }.getOrNull()
            if (error == "invalid_grant") break      // the refresh token itself was revoked
        }
        if (lastCode == 400 || lastCode == 401) stores.saveSession(null)
        return false
    }

    suspend fun ensureFresh() {
        val s = stores.cachedSession ?: return
        if (s.isExpired) refresh(failedToken = s.accessToken)
    }

    suspend fun logout() {
        runCatching { network.cinemana.unregisterDevice(stores.deviceId()) }
        stores.saveSession(null)
    }

    private suspend fun registerDevice() {
        runCatching {
            network.cinemana.registerDevice(stores.deviceId(), "${Build.MANUFACTURER} ${Build.MODEL}", "")
        }
    }

    private suspend fun persist(t: TokenResponse, fallbackName: String, clientId: String, keepUserId: String? = null) {
        val access = t.accessToken!!
        val info = runCatching { network.account.userInfo("Bearer $access") }.getOrNull()
        val userId = info?.sub ?: keepUserId ?: jwtSub(access).orEmpty()
        val name = nameOf(info) ?: fallbackName.trim()
        stores.saveSession(
            Session(
                accessToken = access,
                refreshToken = t.refreshToken ?: stores.cachedSession?.refreshToken.orEmpty(),
                expiresAt = System.currentTimeMillis() + (t.expiresIn ?: 3600) * 1000,
                userId = userId,
                displayName = name,
                clientId = clientId,
            )
        )
    }

    /** The account's name as Shabakaty gives it; else its username (or email). Blank parts are skipped. */
    private fun nameOf(info: com.cinematv.app.data.model.UserInfo?): String? =
        listOf(info?.name, info?.firstName, info?.username, info?.email).firstOrNull { !it.isNullOrBlank() }?.trim()

    /**
     * A session saved without a name (Shabakaty sent an empty one): asked again, so Settings → Account
     * can say who is signed in. Null when it can't be asked now.
     */
    suspend fun ensureName(): String? {
        val s = stores.cachedSession ?: return null
        if (s.displayName.isNotBlank()) return s.displayName
        ensureFresh()
        val token = stores.cachedSession?.accessToken ?: return null
        val name = nameOf(runCatching { network.account.userInfo("Bearer $token") }.getOrNull()) ?: return null
        stores.cachedSession?.let { now -> stores.saveSession(now.copy(displayName = name)) }
        return name
    }

    /** Reads the "sub" claim from a JWT without verifying it (only used as a fallback). */
    private fun jwtSub(jwt: String): String? = runCatching {
        val payload = jwt.split(".")[1]
        val json = String(android.util.Base64.decode(payload, android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP or android.util.Base64.NO_PADDING))
        SUB_CLAIM.find(json)?.groupValues?.get(1)
    }.getOrNull()
}

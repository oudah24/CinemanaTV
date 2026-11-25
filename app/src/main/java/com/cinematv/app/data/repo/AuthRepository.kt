package com.cinematv.app.data.repo

import android.os.Build
import com.cinematv.app.data.model.TokenResponse
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class AuthRepository(private val stores: Stores) {
    lateinit var network: Network
    private val mutex = Mutex()
    private var clientIndex = 0

    val session get() = stores.session
    val isLoggedIn: Boolean get() = stores.cachedSession != null

    suspend fun login(username: String, password: String): Result<Unit> = runCatching {
        var lastError = "Login failed"
        for ((i, client) in Endpoints.CLIENTS.withIndex()) {
            val resp = network.account.passwordToken(client, username.trim(), password, Endpoints.SCOPE)
            val body = resp.body()
            if (resp.isSuccessful && body?.accessToken != null) {
                clientIndex = i
                persist(body, fallbackName = username.trim())
                runCatching {
                    network.cinemana.registerDevice(stores.deviceId(), "${Build.MANUFACTURER} ${Build.MODEL}", "")
                }
                return@runCatching
            }
            val err = resp.errorBody()?.string().orEmpty()
            lastError = when {
                err.contains("invalid_grant") -> "Wrong username or password"
                err.contains("invalid_client") -> "Login service rejected this app (client)"
                else -> "Login failed (HTTP ${resp.code()})"
            }
            if (!err.contains("invalid_client")) break   // only try the next client id for client errors
        }
        throw IllegalStateException(lastError)
    }

    /** Called by the OkHttp authenticator and before requests when the token is close to expiry. */
    suspend fun refresh(): Boolean {
        return mutex.withLock { refreshLocked() }
    }

    private suspend fun refreshLocked(): Boolean {
        val s = stores.cachedSession ?: return false
        if (s.refreshToken.isBlank()) return false
        val resp = runCatching {
            network.account.refreshToken(Endpoints.CLIENTS[clientIndex], s.refreshToken, Endpoints.SCOPE)
        }.getOrNull() ?: return false
        val body = resp.body()
        return if (resp.isSuccessful && body?.accessToken != null) {
            persist(body, fallbackName = s.displayName, keepUserId = s.userId)
            true
        } else {
            if (resp.code() == 400 || resp.code() == 401) stores.saveSession(null) // refresh token revoked
            false
        }
    }

    suspend fun ensureFresh() {
        val s = stores.cachedSession ?: return
        if (s.isExpired) refresh()
    }

    suspend fun logout() {
        runCatching { network.cinemana.unregisterDevice(stores.deviceId()) }
        stores.saveSession(null)
    }

    private suspend fun persist(t: TokenResponse, fallbackName: String, keepUserId: String? = null) {
        val access = t.accessToken!!
        val info = runCatching { network.account.userInfo("Bearer $access") }.getOrNull()
        val userId = info?.sub ?: keepUserId ?: jwtSub(access).orEmpty()
        val name = info?.firstName ?: info?.name ?: info?.username ?: fallbackName
        stores.saveSession(
            Session(
                accessToken = access,
                refreshToken = t.refreshToken ?: stores.cachedSession?.refreshToken.orEmpty(),
                expiresAt = System.currentTimeMillis() + (t.expiresIn ?: 3600) * 1000,
                userId = userId,
                displayName = name,
            )
        )
    }

    /** Reads the "sub" claim from a JWT without verifying it (only used as a fallback). */
    private fun jwtSub(jwt: String): String? = runCatching {
        val payload = jwt.split(".")[1]
        val json = String(android.util.Base64.decode(payload, android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP or android.util.Base64.NO_PADDING))
        Regex("\"sub\"\\s*:\\s*\"([^\"]+)\"").find(json)?.groupValues?.get(1)
    }.getOrNull()
}

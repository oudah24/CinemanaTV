package com.cinematv.app.data.repo

import android.os.Build
import com.cinematv.app.data.model.TokenResponse
import com.google.gson.Gson
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class DeviceCode(
    val client: OAuthClient,
    val deviceCode: String,
    val userCode: String,
    val expiresAt: Long,
    val intervalMs: Long,
)

sealed interface DevicePoll {
    data object Pending : DevicePoll
    data object SlowDown : DevicePoll
    data object Done : DevicePoll
    data class Failed(val message: String) : DevicePoll
}

class DeviceLoginUnsupported : Exception("QR sign-in isn't enabled for this app on Shabakaty's servers")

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
        var lastError = "Login failed"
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
                        "Wrong email/username or password." +
                            (desc?.let { " ($it)" } ?: "") +
                            "\nIf you created your account with Google it has no password yet: use \"Phone / Google\", " +
                            "or set one with \"Forgot password\" on account.shabakaty.cc."
                    )
                }
                lastError = "Login failed (HTTP ${resp.code()}${if (code.isNotBlank()) ": $code" else ""})" +
                    (desc?.let { " – $it" } ?: raw.take(120).takeIf { code.isBlank() && it.isNotBlank() }?.let { " – $it" } ?: "")
                if (code == "invalid_client" || code == "unauthorized_client") break  // next client
            }
        }
        throw IllegalStateException(lastError)
    }

    // ------------------------------------------------------------ QR / phone sign-in (device flow)
    private var workingDeviceClient: OAuthClient? = null

    suspend fun startDeviceLogin(): Result<DeviceCode> = runCatching {
        val scopes = listOf(Endpoints.SCOPE, "openid offline_access earthlink.profile", "openid offline_access")
        val candidates = listOfNotNull(workingDeviceClient) + Endpoints.DEVICE_CLIENTS
        for (client in candidates.distinct()) {
            for (scope in scopes) {
                val r = network.account.deviceAuthorization(client.id, client.secret, scope)
                val b = r.body()
                if (r.isSuccessful && b?.deviceCode != null && b.userCode != null) {
                    workingDeviceClient = client
                    return@runCatching DeviceCode(
                        client = client,
                        deviceCode = b.deviceCode,
                        userCode = b.userCode,
                        expiresAt = System.currentTimeMillis() + (b.expiresIn ?: 300) * 1000,
                        intervalMs = ((b.interval ?: 5).coerceAtLeast(2)) * 1000,
                    )
                }
                val err = r.errorBody()?.string().orEmpty()
                if (!err.contains("invalid_scope")) break   // client unknown / not allowed → try next client
            }
        }
        throw DeviceLoginUnsupported()
    }

    suspend fun pollDevice(dc: DeviceCode): DevicePoll {
        val r = runCatching { network.account.deviceToken(dc.client.id, dc.client.secret, dc.deviceCode) }.getOrNull()
            ?: return DevicePoll.Pending
        val b = r.body()
        if (r.isSuccessful && b?.accessToken != null) {
            persist(b, fallbackName = "Shabakaty user", clientId = dc.client.id)
            registerDevice()
            return DevicePoll.Done
        }
        val err = r.errorBody()?.string().orEmpty()
        return when {
            err.contains("authorization_pending") -> DevicePoll.Pending
            err.contains("slow_down") -> DevicePoll.SlowDown
            err.contains("expired_token") -> DevicePoll.Failed("The code expired. Get a new one.")
            err.contains("access_denied") -> DevicePoll.Failed("Sign-in was declined on the phone.")
            else -> DevicePoll.Failed("Sign-in failed (HTTP ${r.code()})")
        }
    }

    // ------------------------------------------------------------ tokens
    /** Called by the OkHttp authenticator and before requests when the token is close to expiry. */
    suspend fun refresh(): Boolean {
        return mutex.withLock { refreshLocked() }
    }

    private suspend fun refreshLocked(): Boolean {
        val s = stores.cachedSession ?: return false
        if (s.refreshToken.isBlank()) return false
        val client = OAuthClient(s.clientId)
        val resp = runCatching {
            network.account.refreshToken(client.basic, s.refreshToken, Endpoints.SCOPE)
        }.getOrNull() ?: return false
        val body = resp.body()
        return if (resp.isSuccessful && body?.accessToken != null) {
            persist(body, fallbackName = s.displayName, keepUserId = s.userId, clientId = s.clientId)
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

    private suspend fun registerDevice() {
        runCatching {
            network.cinemana.registerDevice(stores.deviceId(), "${Build.MANUFACTURER} ${Build.MODEL}", "")
        }
    }

    private suspend fun persist(t: TokenResponse, fallbackName: String, clientId: String, keepUserId: String? = null) {
        val access = t.accessToken!!
        val info = runCatching { network.account.userInfo("Bearer $access") }.getOrNull()
        val userId = info?.sub ?: keepUserId ?: jwtSub(access).orEmpty()
        val name = info?.firstName ?: info?.name ?: info?.username ?: info?.email ?: fallbackName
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

    /** Reads the "sub" claim from a JWT without verifying it (only used as a fallback). */
    private fun jwtSub(jwt: String): String? = runCatching {
        val payload = jwt.split(".")[1]
        val json = String(android.util.Base64.decode(payload, android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP or android.util.Base64.NO_PADDING))
        Regex("\"sub\"\\s*:\\s*\"([^\"]+)\"").find(json)?.groupValues?.get(1)
    }.getOrNull()
}

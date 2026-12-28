package org.openbanners.app.data

import org.openbanners.app.i18n.t
import org.openbanners.app.i18n.tn
import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * Bannergress sign-in: the same Keycloak client ("openbanners") and OIDC + PKCE flow as the website.
 * Keycloak accepts any https://openbanners.org/... redirect for this client, so the app uses
 * https://openbanners.org/app/signin and catches it with an intent filter (Custom Tab -> app).
 */
class AuthManager(context: Context, private val http: OkHttpClient) {
    data class AuthState(val signedIn: Boolean, val agent: String?)

    private val prefs: SharedPreferences = context.getSharedPreferences("bannergress-auth", Context.MODE_PRIVATE)
    private val refreshLock = Mutex()
    private val _state = MutableStateFlow(AuthState(prefs.getString(KEY_REFRESH, null) != null || prefs.getString(KEY_ACCESS, null) != null, prefs.getString(KEY_AGENT, null)))
    val state: StateFlow<AuthState> = _state

    fun buildAuthorizationUri(): Uri {
        val verifier = randomString(96)
        val state = randomString(48)
        prefs.edit().putString(KEY_PENDING_VERIFIER, verifier).putString(KEY_PENDING_STATE, state)
            .putLong(KEY_PENDING_AT, System.currentTimeMillis()).apply()
        return Uri.parse(AUTH_URL).buildUpon()
            .appendQueryParameter("client_id", CLIENT_ID)
            .appendQueryParameter("response_type", "code")
            .appendQueryParameter("scope", "openid")
            .appendQueryParameter("redirect_uri", REDIRECT_URI)
            .appendQueryParameter("state", state)
            .appendQueryParameter("code_challenge", challenge(verifier))
            .appendQueryParameter("code_challenge_method", "S256")
            .build()
    }

    /** True when [uri] is our sign-in redirect (so the caller shouldn't treat it as a banner link). */
    fun isRedirect(uri: Uri?): Boolean =
        uri != null && uri.scheme == "https" && uri.host in setOf("openbanners.org", "www.openbanners.org") && uri.path?.trimEnd('/') == REDIRECT_PATH

    /** Finishes sign-in from the redirect. Returns null on success, else a message. */
    suspend fun handleRedirect(uri: Uri): String? = withContext(Dispatchers.IO) {
        uri.getQueryParameter("error")?.let { return@withContext t("Bannergress authentication failed.") + " ($it)" }
        val code = uri.getQueryParameter("code") ?: return@withContext t("Bannergress authentication failed.")
        val expectedState = prefs.getString(KEY_PENDING_STATE, null)
        val verifier = prefs.getString(KEY_PENDING_VERIFIER, null)
        if (expectedState == null || verifier == null || uri.getQueryParameter("state") != expectedState) {
            return@withContext t("This sign-in link doesn't belong to the sign-in started in this app. Try again.")
        }
        prefs.edit().remove(KEY_PENDING_STATE).remove(KEY_PENDING_VERIFIER).apply()
        val form = FormBody.Builder()
            .add("grant_type", "authorization_code")
            .add("client_id", CLIENT_ID)
            .add("code", code)
            .add("redirect_uri", REDIRECT_URI)
            .add("code_verifier", verifier)
            .build()
        try {
            http.newCall(Request.Builder().url(TOKEN_URL).post(form).build()).execute().use { response ->
                val text = response.body?.string().orEmpty()
                if (!response.isSuccessful) return@withContext t("Bannergress authentication failed.") + " (${response.code})"
                save(ApiJson.decodeFromString(TokenResponse.serializer(), text))
            }
            null
        } catch (e: Exception) {
            friendlyError(e, t("Couldn't reach Bannergress."))
        }
    }

    /** A fresh access token, refreshing when needed; null when signed out. */
    suspend fun accessToken(): String? = refreshLock.withLock {
        val access = prefs.getString(KEY_ACCESS, null)
        val expires = prefs.getLong(KEY_ACCESS_EXPIRES, 0)
        if (access != null && System.currentTimeMillis() < expires - 60_000) return@withLock access
        val refresh = prefs.getString(KEY_REFRESH, null) ?: return@withLock null
        val refreshExpires = prefs.getLong(KEY_REFRESH_EXPIRES, Long.MAX_VALUE)
        if (System.currentTimeMillis() > refreshExpires) {
            signOut(); return@withLock null
        }
        // Bannergress asked to slow down (429): don't ask again before the back-off ends; the session stays.
        if (System.currentTimeMillis() < refreshBlockedUntil) return@withLock null
        withContext(Dispatchers.IO) {
            val form = FormBody.Builder().add("grant_type", "refresh_token").add("client_id", CLIENT_ID).add("refresh_token", refresh).build()
            try {
                http.newCall(Request.Builder().url(TOKEN_URL).post(form).build()).execute().use { response ->
                    val text = response.body?.string().orEmpty()
                    when (refreshOutcome(response.code)) {
                        RefreshOutcome.SIGN_OUT -> { signOut(); return@withContext null }
                        RefreshOutcome.BACK_OFF -> {
                            refreshBackoffMs = backoffAfter(response.header("Retry-After"), refreshBackoffMs)
                            refreshBlockedUntil = System.currentTimeMillis() + refreshBackoffMs
                            return@withContext null
                        }
                        RefreshOutcome.RETRY_LATER -> return@withContext null
                        RefreshOutcome.OK -> Unit
                    }
                    refreshBackoffMs = 0
                    refreshBlockedUntil = 0
                    save(ApiJson.decodeFromString(TokenResponse.serializer(), text))
                    prefs.getString(KEY_ACCESS, null)
                }
            } catch (e: Exception) {
                null // offline: keep the session, try again later
            }
        }
    }

    fun setAgent(name: String?) {
        prefs.edit().putString(KEY_AGENT, name).apply()
        _state.value = _state.value.copy(agent = name)
    }

    @Volatile private var refreshBlockedUntil = 0L
    @Volatile private var refreshBackoffMs = 0L

    fun signOut() {
        refreshBlockedUntil = 0
        refreshBackoffMs = 0
        prefs.edit().clear().apply()
        _state.value = AuthState(false, null)
    }

    private fun save(t: TokenResponse) {
        val now = System.currentTimeMillis()
        prefs.edit()
            .putString(KEY_ACCESS, t.access_token)
            .putLong(KEY_ACCESS_EXPIRES, now + (t.expires_in ?: 300) * 1000)
            .putString(KEY_REFRESH, t.refresh_token ?: prefs.getString(KEY_REFRESH, null))
            .putLong(KEY_REFRESH_EXPIRES, t.refresh_expires_in?.takeIf { it > 0 }?.let { now + it * 1000 } ?: Long.MAX_VALUE)
            .apply()
        _state.value = _state.value.copy(signedIn = true)
    }

    enum class RefreshOutcome { OK, SIGN_OUT, BACK_OFF, RETRY_LATER }

    companion object {
        /**
         * What a token-refresh answer means. Only 400/401 (Keycloak's invalid_grant: the refresh token expired or was
         * revoked) end the session. 429 (slow down) and 408 back off and keep it, like server errors and being offline.
         */
        fun refreshOutcome(code: Int): RefreshOutcome = when {
            code in 200..299 -> RefreshOutcome.OK
            code == 400 || code == 401 -> RefreshOutcome.SIGN_OUT
            code == 429 || code == 408 -> RefreshOutcome.BACK_OFF
            else -> RefreshOutcome.RETRY_LATER
        }

        /** Retry-After in seconds when given (at most 10 minutes), otherwise 30 s doubling up to 10 minutes. */
        fun backoffAfter(retryAfter: String?, previousMs: Long): Long {
            val max = 10 * 60_000L
            retryAfter?.trim()?.toLongOrNull()?.let { return (it * 1000).coerceIn(1_000, max) }
            return if (previousMs <= 0) 30_000 else (previousMs * 2).coerceAtMost(max)
        }

        const val CLIENT_ID = "openbanners"
        const val AUTH_URL = "https://login.bannergress.com/auth/realms/bannergress/protocol/openid-connect/auth"
        const val TOKEN_URL = "https://login.bannergress.com/auth/realms/bannergress/protocol/openid-connect/token"
        const val REDIRECT_PATH = "/app/signin"
        const val REDIRECT_URI = "https://openbanners.org$REDIRECT_PATH"
        private const val KEY_ACCESS = "access"
        private const val KEY_ACCESS_EXPIRES = "accessExpires"
        private const val KEY_REFRESH = "refresh"
        private const val KEY_REFRESH_EXPIRES = "refreshExpires"
        private const val KEY_AGENT = "agent"
        private const val KEY_PENDING_STATE = "pendingState"
        private const val KEY_PENDING_VERIFIER = "pendingVerifier"
        private const val KEY_PENDING_AT = "pendingAt"

        private val random = SecureRandom()
        private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-._~"

        fun randomString(length: Int): String = buildString { repeat(length) { append(ALPHABET[random.nextInt(ALPHABET.length)]) } }

        /** PKCE S256: base64url(sha256(verifier)) without padding. */
        fun challenge(verifier: String): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII))
            return java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(digest)
        }
    }
}

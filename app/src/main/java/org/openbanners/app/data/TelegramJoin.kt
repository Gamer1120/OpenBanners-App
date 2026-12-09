package org.openbanners.app.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** "Join on Telegram" (website src/telegramJoin.js, server/telegram-join.mjs): a one-time invite via the bot. */
class TelegramJoinApi(private val http: OkHttpClient, private val tokens: suspend () -> String?, private val base: String = BannerLinks.SITE + "/_openbanners/telegram/v1") {
    @Serializable data class Status(val enabled: Boolean = false, val bot: String? = null)
    @Serializable data class Code(val code: String? = null, val bot: String? = null, val url: String? = null, val expiresAt: String? = null)

    suspend fun status(): Status = ApiJson.decodeFromString(Status.serializer(), call("/status", "GET", null))

    suspend fun code(): Code {
        val token = tokens() ?: throw ApiException(401, org.openbanners.app.i18n.t("Log in with Bannergress first."), "login_required")
        return ApiJson.decodeFromString(Code.serializer(), call("/code", "POST", token))
    }

    private suspend fun call(path: String, method: String, token: String?): String = withContext(Dispatchers.IO) {
        val b = Request.Builder().url(base + path).header("Accept", "application/json")
        token?.let { b.header("Authorization", "Bearer $it") }
        b.method(method, if (method == "POST") ByteArray(0).toRequestBody(null) else null)
        http.newCall(b.build()).execute().use { r ->
            val text = r.body?.string().orEmpty()
            if (!r.isSuccessful) throw ApiException(r.code, "Telegram join failed.", runCatching { (ApiJson.parseToJsonElement(text) as kotlinx.serialization.json.JsonObject)["error"]?.toString()?.trim('"') }.getOrNull())
            text
        }
    }
}

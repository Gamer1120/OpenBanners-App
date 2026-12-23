package org.openbanners.app.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/*
 * The rest of the website's calls to the passphrase service (src/passphraseApi.js, accountData.js,
 * translationApi.js, settingsSync.js). Request bodies are built exactly like the website's.
 */

/** One answer to send: kind "number" (the server stores mission index + 1) or "text". */
data class AnswerInput(val missionId: String, val stepIndex: Int, val kind: String, val text: String? = null)

@Serializable
data class SubmitResult(val ids: List<Long> = emptyList())

@Serializable
data class UserSettings(
    val agent: String? = null,
    val askAfterDone: Boolean = true,
    val blockMyBanners: Boolean = false,
    val canBlockMyBanners: Boolean = false,
)

@Serializable
data class AuthorNotices(val agent: String? = null, val blockedAll: Boolean = false, val pending: List<Pending> = emptyList()) {
    @Serializable
    data class Pending(val bannerId: String, val title: String? = null, val count: Int = 0, val visibleAt: String? = null)
}

@Serializable
data class ExportStatus(val nextExportAt: String? = null)

@Serializable
data class OverlayBackupInfo(val backup: Backup? = null) {
    @Serializable
    data class Backup(val appVersion: Int? = null, val createdAt: String? = null)
}

@Serializable
data class OverlayLinkCode(val code: String, val expiresAt: String? = null)

@Serializable
data class TranslationSuggestion(val id: Long = 0, val key: String, val form: String? = null, val text: String, val status: String? = null, val submittedAt: String? = null)

@Serializable
data class MySuggestions(val language: String? = null, val suggestions: List<TranslationSuggestion> = emptyList())

object PassphraseBodies {
    fun answers(list: List<AnswerInput>): String = buildJsonObject {
        put("answers", buildJsonArray {
            list.forEach { a ->
                add(buildJsonObject {
                    put("missionId", a.missionId)
                    put("stepIndex", a.stepIndex)
                    put("kind", a.kind)
                    if (a.kind != "number") put("text", a.text ?: "")
                })
            }
        })
    }.toString()

    fun withdraw(ids: List<Long>): String = buildJsonObject { put("answerIds", JsonArray(ids.map { JsonPrimitive(it) })) }.toString()

    fun approve(answerId: Long) = buildJsonObject { put("action", "approve"); put("answerId", answerId) }.toString()
    fun delete(answerId: Long) = buildJsonObject { put("action", "delete"); put("answerId", answerId) }.toString()
    /** scope: "banner" or "all" (every banner of the author). */
    fun objectTo(scope: String) = buildJsonObject { put("action", "object"); put("scope", scope) }.toString()
    fun unblock(scope: String) = buildJsonObject { put("action", "unblock"); put("scope", scope) }.toString()
    /** "Were these passphrases correct?" Yes: the confirmations.answerSet of the answers the person saw. */
    fun confirm(answerSet: String) = buildJsonObject { put("answerSet", answerSet) }.toString()
}

private fun OpenBannersApi.bannerPath(id: String) = "/banners/" + BannerLinks.encodeSegment(id)

/** Answers for passphrase waypoints; returns the new listing and the ids of the answers made/confirmed. */
suspend fun OpenBannersApi.submitAnswers(bannerId: String, answers: List<AnswerInput>): Pair<PassphraseListing, List<Long>> {
    val text = call(bannerPath(bannerId) + "/answers", "POST", PassphraseBodies.answers(answers))
    return ApiJson.decodeFromString(PassphraseListing.serializer(), text) to ApiJson.decodeFromString(SubmitResult.serializer(), text).ids
}

/** Takes back your own answers (only while nobody else voted on them). */
suspend fun OpenBannersApi.withdrawAnswers(bannerId: String, ids: List<Long>): PassphraseListing =
    ApiJson.decodeFromString(PassphraseListing.serializer(), call(bannerPath(bannerId) + "/withdraw", "POST", PassphraseBodies.withdraw(ids)))

/** Author tools (verified author of the banner only). */
suspend fun OpenBannersApi.authorAction(bannerId: String, body: String): PassphraseListing =
    ApiJson.decodeFromString(PassphraseListing.serializer(), call(bannerPath(bannerId) + "/author", "POST", body))

/** Yes to "Were these passphrases correct?" (database only; 409 answers_changed when the answers changed since). */
suspend fun OpenBannersApi.confirmAnswers(bannerId: String, answerSet: String): PassphraseListing =
    ApiJson.decodeFromString(PassphraseListing.serializer(), call(bannerPath(bannerId) + "/confirmation", "POST", PassphraseBodies.confirm(answerSet)))

/** Undo of confirmAnswers. */
suspend fun OpenBannersApi.unconfirmAnswers(bannerId: String): PassphraseListing =
    ApiJson.decodeFromString(PassphraseListing.serializer(), call(bannerPath(bannerId) + "/confirmation", "DELETE"))

/** Banners of a verified agent with answers waiting for them. */
suspend fun OpenBannersApi.authorNotices(): AuthorNotices = ApiJson.decodeFromString(AuthorNotices.serializer(), call("/me"))

suspend fun OpenBannersApi.userSettings(): UserSettings = ApiJson.decodeFromString(UserSettings.serializer(), call("/settings"))

suspend fun OpenBannersApi.saveUserSettings(askAfterDone: Boolean? = null, blockMyBanners: Boolean? = null): UserSettings {
    val body = buildJsonObject {
        askAfterDone?.let { put("askAfterDone", it) }
        blockMyBanners?.let { put("blockMyBanners", it) }
    }.toString()
    return ApiJson.decodeFromString(UserSettings.serializer(), call("/settings", "POST", body))
}

suspend fun OpenBannersApi.exportStatus(): ExportStatus = ApiJson.decodeFromString(ExportStatus.serializer(), call("/export"))

/** The whole export as JSON text (the website saves it as openbanners-data-<date>.json). Once an hour (429 export_limit). */
suspend fun OpenBannersApi.exportData(): String = call("/export", "POST")

suspend fun OpenBannersApi.overlayBackup(): OverlayBackupInfo = ApiJson.decodeFromString(OverlayBackupInfo.serializer(), call("/overlay/backup"))

suspend fun OpenBannersApi.deleteOverlayBackup(): OverlayBackupInfo = ApiJson.decodeFromString(OverlayBackupInfo.serializer(), call("/overlay/backup", "DELETE"))

/** One-time code for the Overlay app (/overlay/connect). */
suspend fun OpenBannersApi.overlayLink(challenge: String): OverlayLinkCode =
    ApiJson.decodeFromString(OverlayLinkCode.serializer(), call("/overlay/link", "POST", buildJsonObject { put("challenge", challenge) }.toString()))

suspend fun OpenBannersApi.preferences(): JsonObject = ApiJson.parseToJsonElement(call("/preferences")) as JsonObject

suspend fun OpenBannersApi.putPreferences(body: JsonObject): JsonObject = ApiJson.parseToJsonElement(call("/preferences", "PUT", body.toString())) as JsonObject

suspend fun OpenBannersApi.deletePreferences(): JsonObject = ApiJson.parseToJsonElement(call("/preferences", "DELETE")) as JsonObject

private fun translationsPath(language: String) = "/translations/" + BannerLinks.encodeSegment(language)

suspend fun OpenBannersApi.myTranslationSuggestions(language: String): MySuggestions =
    ApiJson.decodeFromString(MySuggestions.serializer(), call(translationsPath(language) + "/mine"))

suspend fun OpenBannersApi.suggestTranslation(language: String, key: String, form: String?, text: String): TranslationSuggestion {
    val body = buildJsonObject {
        put("key", key)
        if (!form.isNullOrEmpty()) put("form", form)
        put("text", text)
    }.toString()
    val out = ApiJson.parseToJsonElement(call(translationsPath(language) + "/suggestions", "POST", body)) as JsonObject
    return ApiJson.decodeFromJsonElement(TranslationSuggestion.serializer(), out["suggestion"] ?: JsonNull)
}

/** blocked is null, "banner" or "author" in the listing. */
val PassphraseListing.blockedScope: String?
    get() = (blocked as? JsonPrimitive)?.takeIf { it.isString }?.content ?: if (isBlocked) "banner" else null

@Suppress("unused")
private fun JsonElement?.str(): String? = (this as? JsonPrimitive)?.takeIf { it.isString }?.content

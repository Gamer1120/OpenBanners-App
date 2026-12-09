package org.openbanners.app.together

import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.openbanners.app.data.BannerLinks
import org.openbanners.app.i18n.t
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class LiveApiException(message: String, code: String, status: Int? = null) : TogetherException(message, code, status)

data class LiveDescription(val type: String, val sdp: String) {
    fun toJson(): Map<String, Any?> = linkedMapOf("type" to type, "sdp" to sdp)
}

data class LiveIceCandidate(val candidate: String, val sdpMid: String?, val sdpMLineIndex: Int?, val usernameFragment: String?) {
    fun toJson(): Map<String, Any?> = linkedMapOf("candidate" to candidate, "sdpMid" to sdpMid, "sdpMLineIndex" to sdpMLineIndex, "usernameFragment" to usernameFragment)
}

data class LiveJoinResponse(val roomId: String, val participantToken: String, val expiresAt: String, val peers: List<String>)

sealed class LiveEvent {
    abstract val id: Long
    data class Presence(override val id: Long, val type: String, val participantId: String) : LiveEvent()
    data class Signal(override val id: Long, val fromParticipantId: String, val description: LiveDescription?, val candidate: LiveIceCandidate?) : LiveEvent()
}

data class LivePollResponse(val events: List<LiveEvent>, val nextEventId: Long, val expiresAt: String, val peers: List<String>)

/** The signalling calls the peer mesh needs (the real service, or a fake in tests). */
interface LiveSignaling {
    suspend fun pollEvents(roomId: String, participantToken: String, after: Long): LivePollResponse
    suspend fun sendDescription(roomId: String, participantToken: String, toParticipantId: String, description: LiveDescription)
    suspend fun sendIceCandidate(roomId: String, participantToken: String, toParticipantId: String, candidate: LiveIceCandidate)
    suspend fun leaveRoom(roomId: String, participantToken: String)
}

/**
 * Port of the website's src/bannerTogetherLiveApi.js: https://openbanners.org/_openbanners/banner-together/v3/rooms.
 * Same requests, bodies and response checks. The service only accepts same-origin browser requests (Origin or
 * Sec-Fetch-Site: same-origin); the app sends Sec-Fetch-Site: same-origin and, like the website, no cookies,
 * no Bannergress token and never the room secret (only its SHA-256 verifier).
 */
class LiveSignalingApi(
    http: OkHttpClient,
    private val base: String = BannerLinks.SITE + BASE_PATH,
) : LiveSignaling {
    // Event polls are long polls (the server holds them up to 15 s).
    private val http = http.newBuilder().readTimeout(30, TimeUnit.SECONDS).callTimeout(45, TimeUnit.SECONDS)
        .followRedirects(false).followSslRedirects(false).build()

    private fun roomPath(roomId: String, suffix: String) = base + "/" + Js.encodeURIComponent(LiveCrypto.validateRoomId(roomId)) + suffix

    private fun identityBody(roomVerifier: String, participantId: String, participantVerifier: String): String {
        val rv = LiveCrypto.validateRoomVerifier(roomVerifier)
        val pv = LiveCrypto.validateParticipantVerifier(participantVerifier)
        if (rv == pv) throw TogetherException("Room and participant verifiers must be independently generated.")
        return Js.stringify(linkedMapOf(
            "version" to LiveCrypto.LIVE_VERSION, "roomVerifier" to rv,
            "participantId" to LiveCrypto.validateParticipantId(participantId), "participantVerifier" to pv,
        ))
    }

    private suspend fun fetch(url: String, method: String = "GET", participantToken: String? = null, body: String? = null): Response {
        val builder = Request.Builder().url(url)
            .header("Accept", "application/json")
            .header("Sec-Fetch-Site", "same-origin")
            .header("Cache-Control", "no-store")
        participantToken?.let { builder.header("Authorization", "Bearer " + LiveCrypto.validateParticipantToken(it)) }
        builder.method(method, body?.toRequestBody(JSON))
        return try {
            http.newCall(builder.build()).await()
        } catch (e: IOException) {
            throw LiveApiException(t("The live room signaling service could not be reached."), "LIVE_ROOM_NETWORK_ERROR")
        }
    }

    private fun errorFor(response: Response): LiveApiException {
        val (fallbackCode, fallbackMessage) = when (response.code) {
            400 -> "LIVE_ROOM_INVALID_REQUEST" to t("The live room request was invalid.")
            401, 403 -> "LIVE_ROOM_ACCESS_DENIED" to t("This browser cannot access that live room.")
            404 -> "LIVE_ROOM_NOT_FOUND" to t("This live room does not exist or has expired.")
            409 -> "LIVE_ROOM_EVENTS_EXPIRED" to t("Live room signaling events expired.")
            410 -> "LIVE_ROOM_GONE" to t("This live room has ended.")
            429 -> "LIVE_ROOM_RATE_LIMITED" to t("Too many live room requests were made.")
            else -> "LIVE_ROOM_REQUEST_FAILED" to t("The live room service request failed.")
        }
        val payload = runCatching { Js.parse(response.body?.string().orEmpty()) as? JsonObject }.getOrNull()
        val detail = (payload?.get("error") as? JsonObject) ?: payload
        val message = Js.string(detail?.get("message"))?.takeIf { it.isNotEmpty() } ?: fallbackMessage
        val code = Js.string(detail?.get("code"))?.takeIf { it.isNotEmpty() } ?: fallbackCode
        return LiveApiException(message, code, response.code)
    }

    private fun invalid(message: String) = LiveApiException(message, "INVALID_LIVE_ROOM_RESPONSE")

    private fun readJson(response: Response, label: String): JsonElement = try {
        Js.parse(response.body?.string().orEmpty())
    } catch (e: Exception) {
        throw invalid("$label was not valid JSON.")
    }

    private fun <T> checked(label: String, block: () -> T): T = try {
        block()
    } catch (e: LiveApiException) {
        throw e
    } catch (e: Exception) {
        throw invalid("$label is invalid.")
    }

    private fun canonicalDate(element: JsonElement?, label: String): String {
        val value = Js.string(element) ?: throw invalid("$label must be an ISO date string.")
        Js.canonicalIsoMillis(value) ?: throw invalid("$label must be a canonical ISO date string.")
        return value
    }

    private fun peers(element: JsonElement?): List<String> {
        val array = element as? JsonArray
        if (array == null || array.size > MAX_PEERS) throw invalid("Live room peers must be a bounded array.")
        val peers = array.map { p -> checked("Live room peer ID") { LiveCrypto.validateParticipantId(Js.string(p)) } }
        if (peers.toSet().size != peers.size) throw invalid("Live room peers must be unique.")
        return peers
    }

    private fun exactKeys(element: JsonElement, keys: List<String>, label: String): JsonObject {
        if (element !is JsonObject) throw invalid("$label must be an object.")
        if (!Js.hasExactKeys(element, keys)) throw invalid("$label contains unexpected fields.")
        return element
    }

    internal fun normalizeJoin(payload: JsonElement, expectedRoomId: String?): LiveJoinResponse {
        val o = exactKeys(payload, listOf("version", "roomId", "participantToken", "expiresAt", "peers"), "Live room join response")
        if (Js.number(o["version"]) != LiveCrypto.LIVE_VERSION.toDouble()) throw invalid("Live room join response has an unsupported version.")
        val roomId = checked("Live room join response roomId") { LiveCrypto.validateRoomId(Js.string(o["roomId"])) }
        if (expectedRoomId != null && roomId != expectedRoomId) throw invalid("Live room response belongs to a different room.")
        return LiveJoinResponse(
            roomId,
            checked("Live room participant token") { LiveCrypto.validateParticipantToken(Js.string(o["participantToken"])) },
            canonicalDate(o["expiresAt"], "Live room expiresAt"),
            peers(o["peers"]),
        )
    }

    private fun eventId(element: JsonElement?, allowZero: Boolean = false): Long {
        val value = Js.safeInteger(element)
        val minimum = if (allowZero) 0L else 1L
        if (value == null || value < minimum) throw TogetherException("Live room event ID must be at least $minimum.")
        return value
    }

    private fun normalizeEvent(element: JsonElement): LiveEvent {
        val o = element as? JsonObject ?: throw invalid("Live room event must be an object.")
        val type = Js.string(o["type"])
        if (type == "signal") {
            val hasDescription = "description" in o
            val hasCandidate = "candidate" in o
            if (hasDescription == hasCandidate) throw invalid("Live room signal event has invalid content.")
            exactKeys(o, listOf("id", "type", "fromParticipantId", if (hasDescription) "description" else "candidate"), "Live room signal event")
            val id = checked("Live room signal event ID") { eventId(o["id"]) }
            val from = checked("Live room signal sender") { LiveCrypto.validateParticipantId(Js.string(o["fromParticipantId"])) }
            return try {
                if (hasDescription) LiveEvent.Signal(id, from, validateDescription(o["description"]), null)
                else LiveEvent.Signal(id, from, null, validateIceCandidate(o["candidate"]))
            } catch (e: Exception) {
                throw invalid("Live room signal event payload is invalid.")
            }
        }
        if (type != "peer-joined" && type != "peer-rejoined" && type != "peer-left") throw invalid("Live room event type is invalid.")
        exactKeys(o, listOf("id", "type", "participantId"), "Live room presence event")
        return LiveEvent.Presence(
            checked("Live room presence event ID") { eventId(o["id"]) },
            type,
            checked("Live room presence participant ID") { LiveCrypto.validateParticipantId(Js.string(o["participantId"])) },
        )
    }

    internal fun normalizePoll(payload: JsonElement, after: Long): LivePollResponse {
        val o = exactKeys(payload, listOf("version", "events", "nextEventId", "expiresAt", "peers"), "Live room event response")
        if (Js.number(o["version"]) != LiveCrypto.LIVE_VERSION.toDouble()) throw invalid("Live room event response has an unsupported version.")
        val array = o["events"] as? JsonArray
        if (array == null || array.size > 256) throw invalid("Live room events must be a bounded array.")
        val events = array.map { normalizeEvent(it) }
        var previous = after
        events.forEach { event ->
            if (event.id <= previous) throw invalid("Live room events are not strictly ordered.")
            previous = event.id
        }
        val next = checked("Live room next event ID") { eventId(o["nextEventId"], allowZero = true) }
        if (next < previous) throw invalid("Live room next event ID precedes its events.")
        return LivePollResponse(events, next, canonicalDate(o["expiresAt"], "Live room expiresAt"), peers(o["peers"]))
    }

    suspend fun createRoom(roomVerifier: String, participantId: String, participantVerifier: String): LiveJoinResponse {
        val body = identityBody(roomVerifier, participantId, participantVerifier)
        fetch(base, "POST", body = body).use { response ->
            if (!response.isSuccessful) throw errorFor(response)
            return normalizeJoin(readJson(response, "Create live room response"), null)
        }
    }

    suspend fun joinRoom(roomId: String, roomVerifier: String, participantId: String, participantVerifier: String, participantToken: String? = null): LiveJoinResponse {
        val normalizedRoomId = LiveCrypto.validateRoomId(roomId)
        val body = identityBody(roomVerifier, participantId, participantVerifier)
        fetch(roomPath(normalizedRoomId, "/join"), "POST", participantToken, body).use { response ->
            if (!response.isSuccessful) throw errorFor(response)
            return normalizeJoin(readJson(response, "Join live room response"), normalizedRoomId)
        }
    }

    override suspend fun pollEvents(roomId: String, participantToken: String, after: Long): LivePollResponse {
        if (after < 0) throw TogetherException("Live room event ID must be at least 0.")
        fetch(roomPath(roomId, "/events") + "?after=" + after, "GET", participantToken).use { response ->
            if (!response.isSuccessful) throw errorFor(response)
            return normalizePoll(readJson(response, "Live room events response"), after)
        }
    }

    private suspend fun sendSignal(roomId: String, participantToken: String, toParticipantId: String, key: String, payload: Map<String, Any?>) {
        val body = Js.stringify(linkedMapOf("version" to LiveCrypto.LIVE_VERSION, "toParticipantId" to LiveCrypto.validateParticipantId(toParticipantId), key to payload))
        fetch(roomPath(roomId, "/signals"), "POST", participantToken, body).use { response ->
            if (!response.isSuccessful) throw errorFor(response)
        }
    }

    override suspend fun sendDescription(roomId: String, participantToken: String, toParticipantId: String, description: LiveDescription) =
        sendSignal(roomId, participantToken, toParticipantId, "description", validateDescription(description).toJson())

    override suspend fun sendIceCandidate(roomId: String, participantToken: String, toParticipantId: String, candidate: LiveIceCandidate) =
        sendSignal(roomId, participantToken, toParticipantId, "candidate", validateIceCandidate(candidate).toJson())

    override suspend fun leaveRoom(roomId: String, participantToken: String) {
        fetch(roomPath(roomId, "/participants/me"), "DELETE", participantToken).use { response ->
            if (!response.isSuccessful) throw errorFor(response)
        }
    }

    companion object {
        const val BASE_PATH = "/_openbanners/banner-together/v3/rooms"
        private const val MAX_PEERS = 7
        private const val MAX_SDP_LENGTH = 16 * 1024
        private const val MAX_CANDIDATE_LENGTH = 4096
        private val JSON = "application/json".toMediaType()
        private val SDP_LINE = Regex("^[a-z]=[^\\u0000\\r\\n]*$")
        private val CANDIDATE = Regex("^candidate:[^\\s]{1,256} \\d{1,10} (?:udp|tcp) \\d{1,10} [^\\s]{1,256} \\d{1,5} typ (?:host|srflx|prflx|relay)(?: .*)?$", RegexOption.IGNORE_CASE)

        private fun hasRequiredSdpLines(sdp: String): Boolean {
            val lines = sdp.split(Regex("\\r?\\n"))
            return !sdp.contains('\u0000') &&
                lines.withIndex().all { (i, line) -> (line.isEmpty() && i == lines.size - 1) || SDP_LINE.matches(line) } &&
                lines[0] == "v=0" && listOf("o=", "s=", "t=", "m=").all { p -> lines.any { it.startsWith(p) } }
        }

        fun validateDescription(d: LiveDescription): LiveDescription {
            if (d.type != "offer" && d.type != "answer") throw TogetherException("Live room description type must be offer or answer.")
            if (d.sdp.isEmpty() || Js.utf8Length(d.sdp) > MAX_SDP_LENGTH || !hasRequiredSdpLines(d.sdp)) throw TogetherException("Live room session description SDP is invalid.")
            return d
        }

        fun validateDescription(element: JsonElement?): LiveDescription {
            if (element !is JsonObject || !Js.hasExactKeys(element, listOf("type", "sdp"))) throw TogetherException("Live room session description contains unexpected fields.")
            return validateDescription(LiveDescription(Js.string(element["type"]) ?: "", Js.string(element["sdp"]) ?: throw TogetherException("Live room session description SDP is invalid.")))
        }

        fun validateIceCandidate(c: LiveIceCandidate): LiveIceCandidate {
            if (Js.utf8Length(c.candidate) > MAX_CANDIDATE_LENGTH || c.candidate.contains('\r') || c.candidate.contains('\n') ||
                (c.candidate.isNotEmpty() && !CANDIDATE.matches(c.candidate))
            ) throw TogetherException("Live room ICE candidate string is invalid.")
            if (c.sdpMid != null && c.sdpMid.length > 256) throw TogetherException("Live room ICE candidate sdpMid is invalid.")
            if (c.sdpMLineIndex != null && (c.sdpMLineIndex < 0 || c.sdpMLineIndex > 65535)) throw TogetherException("Live room ICE candidate m-line index is invalid.")
            if (c.usernameFragment != null && (c.usernameFragment.isEmpty() || c.usernameFragment.length > 256)) throw TogetherException("Live room ICE candidate username fragment is invalid.")
            return c
        }

        fun validateIceCandidate(element: JsonElement?): LiveIceCandidate {
            if (element !is JsonObject || !Js.hasExactKeys(element, listOf("candidate", "sdpMid", "sdpMLineIndex", "usernameFragment"))) {
                throw TogetherException("Live room ICE candidate contains unexpected fields.")
            }
            fun nullableString(key: String): String? {
                val e = element[key]
                if (e is kotlinx.serialization.json.JsonNull) return null
                return Js.string(e) ?: throw TogetherException("Live room ICE candidate $key is invalid.")
            }
            val candidate = Js.string(element["candidate"]) ?: throw TogetherException("Live room ICE candidate string is invalid.")
            val indexElement = element["sdpMLineIndex"]
            val index = if (indexElement is kotlinx.serialization.json.JsonNull) null else {
                val v = Js.safeInteger(indexElement) ?: throw TogetherException("Live room ICE candidate m-line index is invalid.")
                if (v < 0 || v > 65535) throw TogetherException("Live room ICE candidate m-line index is invalid.")
                v.toInt()
            }
            return validateIceCandidate(LiveIceCandidate(candidate, nullableString("sdpMid"), index, nullableString("usernameFragment")))
        }
    }
}

/** Runs an OkHttp call as a cancellable suspend call. */
internal suspend fun Call.await(): Response = suspendCancellableCoroutine { continuation ->
    continuation.invokeOnCancellation { runCatching { cancel() } }
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) {
            if (!continuation.isCancelled) continuation.resumeWithException(e)
        }

        override fun onResponse(call: Call, response: Response) {
            if (continuation.isActive) continuation.resume(response) else response.close()
        }
    })
}

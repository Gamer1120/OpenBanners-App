package org.openbanners.app.together

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import org.openbanners.app.i18n.t
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.Normalizer
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** The three private lists of one participant (Bannergress names: blacklist = Hidden). Sorted, disjoint. */
data class LiveLists(val todo: List<String>, val done: List<String>, val blacklist: List<String>) {
    val size: Int get() = todo.size + done.size + blacklist.size

    fun toJson(): Map<String, Any?> = linkedMapOf("todo" to todo, "done" to done, "blacklist" to blacklist)

    companion object {
        val EMPTY = LiveLists(emptyList(), emptyList(), emptyList())
    }
}

/** A decrypted participant snapshot. */
data class LiveSnapshot(
    val roomId: String,
    val placeId: String,
    val participantId: String,
    val sequence: Int,
    val capturedAt: String,
    val shareWhileOffline: Boolean,
    val lists: LiveLists,
    val agentName: String? = null,
)

/** {version:1, algorithm:"AES-256-GCM", iv, ciphertext} */
data class LiveEnvelope(val iv: String, val ciphertext: String) {
    fun toJson(): Map<String, Any?> = linkedMapOf("version" to 1, "algorithm" to "AES-256-GCM", "iv" to iv, "ciphertext" to ciphertext)
}

data class LiveSecrets(val roomSecret: String, val roomVerifier: String, val participantId: String, val participantVerifier: String)
data class LiveIdentity(val participantId: String, val participantVerifier: String)
data class LiveInvite(val roomId: String, val placeId: String, val roomSecret: String)

/**
 * Port of the website's src/bannerTogetherLiveCrypto.js. WebCrypto → javax.crypto:
 * SHA-256 digest → MessageDigest, HKDF-SHA-256 deriveKey → RFC 5869 with HmacSHA256,
 * AES-GCM (128-bit tag, additionalData) → AES/GCM/NoPadding (ciphertext ‖ tag, same layout as WebCrypto).
 */
object LiveCrypto {
    const val LIVE_VERSION = 3
    const val INVITE_VERSION = 1
    const val HASH_PREFIX = "#banner-together-live="
    const val MAX_AGE_MS = 7L * 24 * 60 * 60 * 1000
    const val MAX_BANNER_IDS = 100000
    const val MAX_JSON_BYTES = 512 * 1024
    const val MAX_CIPHERTEXT_BYTES = MAX_JSON_BYTES + 16

    private const val SECRET_BYTES = 32
    private const val ROOM_ID_BYTES = 16
    private const val PARTICIPANT_ID_BYTES = 16
    private const val PARTICIPANT_TOKEN_BYTES = 32
    private const val IV_BYTES = 12
    internal const val FUTURE_TOLERANCE_MS = 5L * 60 * 1000
    private const val MAX_PLACE_ID_LENGTH = 256
    private const val MAX_BANNER_ID_LENGTH = 256
    const val MAX_SEQUENCE = 2147483647L
    private const val ENVELOPE_VERSION = 1
    private const val SNAPSHOT_VERSION = 1
    private val LIST_KEYS = listOf("todo", "done", "blacklist")
    private val SNAPSHOT_KEYS = listOf("version", "roomId", "placeId", "participantId", "sequence", "capturedAt", "lists")
    private val ENVELOPE_KEYS = listOf("version", "algorithm", "iv", "ciphertext")
    private val AGENT_FORBIDDEN = Regex("[\\u0000-\\u001f\\u007f-\\u009f\\u202a-\\u202e\\u2066-\\u2069]")

    private val random = SecureRandom()

    private fun fixed(value: String?, label: String, bytes: Int): String {
        val decoded = Js.base64UrlDecode(value, label, bytes)
        if (decoded.size != bytes) throw TogetherException("$label must contain exactly $bytes bytes.")
        return value!!
    }

    fun validateRoomId(value: String?) = fixed(value, "Live room ID", ROOM_ID_BYTES)
    fun validateRoomSecret(value: String?) = fixed(value, "Live room secret", SECRET_BYTES)
    fun validateRoomVerifier(value: String?) = fixed(value, "Live room verifier", SECRET_BYTES)
    fun validateParticipantId(value: String?) = fixed(value, "Live room participant ID", PARTICIPANT_ID_BYTES)
    fun validateParticipantToken(value: String?) = fixed(value, "Live room participant token", PARTICIPANT_TOKEN_BYTES)
    fun validateParticipantVerifier(value: String?) = fixed(value, "Live room participant verifier", SECRET_BYTES)
    fun validatePlaceId(value: String?): String {
        if (value == null || value.isEmpty() || Js.hasOuterWhitespace(value) || Js.hasControl(value)) throw TogetherException("Place ID is invalid.")
        if (Js.codePointLength(value) > MAX_PLACE_ID_LENGTH) throw TogetherException("Place ID is too long.")
        return value
    }

    fun validateSequence(value: Long?): Int {
        if (value == null || value < 1 || value > MAX_SEQUENCE) throw TogetherException("Live room sequence must be an integer from 1 to $MAX_SEQUENCE.")
        return value.toInt()
    }

    private fun validateBannerId(value: String?): String {
        if (value == null || value.isEmpty() || Js.hasOuterWhitespace(value) || Js.hasControl(value)) throw TogetherException("Banner ID is invalid.")
        if (Js.codePointLength(value) > MAX_BANNER_ID_LENGTH) throw TogetherException("Banner ID is too long.")
        return value
    }

    fun validateAgentName(agentName: String?): String {
        if (agentName == null) throw TogetherException("Live room agent name must be a string.")
        val n = Normalizer.normalize(agentName, Normalizer.Form.NFC)
        if (n.isEmpty() || Js.hasOuterWhitespace(n) || Js.codePointLength(n) > 64 || AGENT_FORBIDDEN.containsMatchIn(n)) {
            throw TogetherException("Live room agent name is invalid.")
        }
        return n
    }

    fun randomBase64Url(bytes: Int): String = Js.base64UrlEncode(ByteArray(bytes).also { random.nextBytes(it) })

    fun sha256(bytes: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(bytes)

    /** roomVerifier = base64url(SHA-256(roomSecret bytes)): the server only ever sees this. */
    fun hashRoomSecret(roomSecret: String): String =
        Js.base64UrlEncode(sha256(Js.base64UrlDecode(validateRoomSecret(roomSecret), "Live room secret", SECRET_BYTES)))

    fun createParticipantIdentity() = LiveIdentity(randomBase64Url(PARTICIPANT_ID_BYTES), randomBase64Url(SECRET_BYTES))

    fun createSecrets(): LiveSecrets {
        val roomSecret = randomBase64Url(SECRET_BYTES)
        val roomVerifier = hashRoomSecret(roomSecret)
        var identity: LiveIdentity
        do { identity = createParticipantIdentity() } while (identity.participantVerifier == roomVerifier)
        return LiveSecrets(roomSecret, roomVerifier, identity.participantId, identity.participantVerifier)
    }

    /** normalizeLists: exact keys, arrays of valid IDs, each ID in one list only, at most 100000; returns sorted lists. */
    fun normalizeLists(todo: List<String?>, done: List<String?>, blacklist: List<String?>, requireSorted: Boolean = false): LiveLists {
        val all = HashSet<String>()
        var total = 0
        val out = listOf(todo, done, blacklist).map { list ->
            val ids = list.map { validateBannerId(it) }
            ids.forEach { if (!all.add(it)) throw TogetherException("A banner ID can appear in only one live room snapshot list.") }
            total += ids.size
            if (total > MAX_BANNER_IDS) throw TogetherException("A live room snapshot can contain at most $MAX_BANNER_IDS banner IDs.")
            val sorted = ids.sorted()
            if (requireSorted && sorted != ids) throw TogetherException("Live room snapshot banner IDs must be sorted.")
            sorted
        }
        return LiveLists(out[0], out[1], out[2])
    }

    private fun listsFromJson(element: JsonElement?, requireSorted: Boolean): LiveLists {
        val obj = element as? JsonObject ?: throw TogetherException("Live room snapshot lists must be an object.")
        if (!Js.hasExactKeys(obj, LIST_KEYS)) throw TogetherException("Live room snapshot lists contains unexpected fields.")
        val lists = LIST_KEYS.map { key ->
            (obj[key] as? JsonArray)?.map { Js.string(it) } ?: throw TogetherException("Live room $key list must be an array.")
        }
        return normalizeLists(lists[0], lists[1], lists[2], requireSorted)
    }

    private fun validateAge(capturedAt: Long, now: Long) {
        if (capturedAt - now > FUTURE_TOLERANCE_MS) throw TogetherException(t("Live room snapshot timestamp is in the future."))
        if (now - capturedAt > MAX_AGE_MS) throw TogetherException(t("Live room snapshot has expired."))
    }

    /** JSON.stringify(["OpenBanners Banner Together live snapshot", 1, roomId, placeId, participantId, sequence]) */
    internal fun additionalData(roomId: String, placeId: String, participantId: String, sequence: Int): ByteArray =
        Js.utf8(Js.stringify(listOf("OpenBanners Banner Together live snapshot", SNAPSHOT_VERSION, roomId, placeId, participantId, sequence)))

    private fun hmac(key: ByteArray, data: ByteArray): ByteArray =
        Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(key, "HmacSHA256")) }.doFinal(data)

    /** HKDF-SHA-256 (RFC 5869), 32 bytes: salt = room ID bytes, info = "OpenBanners Banner Together live v1/<participantId>". */
    internal fun deriveSnapshotKey(roomSecret: String, roomId: String, participantId: String): ByteArray {
        val ikm = Js.base64UrlDecode(validateRoomSecret(roomSecret), "Live room secret", SECRET_BYTES)
        val salt = Js.base64UrlDecode(validateRoomId(roomId), "Live room ID", ROOM_ID_BYTES)
        val info = Js.utf8("OpenBanners Banner Together live v1/" + validateParticipantId(participantId))
        val prk = hmac(salt, ikm)
        return hmac(prk, info + byteArrayOf(1))
    }

    /** JSON of a normalized snapshot, in the website's key order (agentName last when present). */
    internal fun snapshotJson(s: LiveSnapshot): String {
        val map = linkedMapOf<String, Any?>(
            "version" to SNAPSHOT_VERSION, "roomId" to s.roomId, "placeId" to s.placeId, "participantId" to s.participantId,
            "sequence" to s.sequence, "capturedAt" to s.capturedAt, "shareWhileOffline" to s.shareWhileOffline, "lists" to s.lists.toJson(),
        )
        if (s.agentName != null) map["agentName"] = s.agentName
        return Js.stringify(map)
    }

    fun encryptSnapshot(
        roomSecret: String,
        roomId: String,
        placeId: String,
        participantId: String,
        sequence: Int,
        capturedAt: String,
        lists: LiveLists,
        agentName: String? = null,
        shareWhileOffline: Boolean = false,
        now: Long = System.currentTimeMillis(),
        iv: ByteArray? = null,
    ): LiveEnvelope {
        val snapshot = LiveSnapshot(
            roomId = validateRoomId(roomId),
            placeId = validatePlaceId(placeId),
            participantId = validateParticipantId(participantId),
            sequence = validateSequence(sequence.toLong()),
            capturedAt = capturedAt.also { Js.canonicalIsoMillis(it) ?: throw TogetherException("Snapshot capturedAt must be a canonical ISO date string.") },
            shareWhileOffline = shareWhileOffline,
            lists = normalizeLists(lists.todo, lists.done, lists.blacklist),
            agentName = agentName?.let { validateAgentName(it) },
        )
        validateAge(Js.canonicalIsoMillis(capturedAt)!!, now)
        val plaintext = Js.utf8(snapshotJson(snapshot))
        if (plaintext.size > MAX_JSON_BYTES) throw TogetherException("Live room snapshot JSON is too large.")
        val ivBytes = iv ?: ByteArray(IV_BYTES).also { random.nextBytes(it) }
        require(ivBytes.size == IV_BYTES)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(deriveSnapshotKey(roomSecret, snapshot.roomId, snapshot.participantId), "AES"), GCMParameterSpec(128, ivBytes))
        cipher.updateAAD(additionalData(snapshot.roomId, snapshot.placeId, snapshot.participantId, snapshot.sequence))
        val ciphertext = cipher.doFinal(plaintext)
        return LiveEnvelope(Js.base64UrlEncode(ivBytes), Js.base64UrlEncode(ciphertext))
    }

    /** validateBannerTogetherLiveEncryptedEnvelope */
    fun envelopeFromJson(element: JsonElement?): LiveEnvelope {
        if (element !is JsonObject) throw TogetherException("Encrypted live room snapshot must be an object.")
        if (!Js.hasExactKeys(element, ENVELOPE_KEYS)) throw TogetherException("Encrypted live room snapshot contains unexpected fields.")
        if (Js.number(element["version"]) != ENVELOPE_VERSION.toDouble()) throw TogetherException("Encrypted live room snapshot has an unsupported version.")
        if (Js.string(element["algorithm"]) != "AES-256-GCM") throw TogetherException("Encrypted live room snapshot uses an unsupported algorithm.")
        return validateEnvelope(LiveEnvelope(Js.string(element["iv"]) ?: "", Js.string(element["ciphertext"]) ?: ""))
    }

    fun validateEnvelope(envelope: LiveEnvelope): LiveEnvelope {
        fixed(envelope.iv, "Live room snapshot IV", IV_BYTES)
        val ciphertext = Js.base64UrlDecode(envelope.ciphertext, "Live room snapshot ciphertext", MAX_CIPHERTEXT_BYTES)
        if (ciphertext.size <= 16 || ciphertext.size > MAX_CIPHERTEXT_BYTES) throw TogetherException("Live room snapshot ciphertext has an invalid size.")
        return envelope
    }

    fun decryptSnapshot(
        roomSecret: String,
        roomId: String,
        placeId: String,
        participantId: String,
        sequence: Int,
        envelope: LiveEnvelope,
        now: Long = System.currentTimeMillis(),
    ): LiveSnapshot {
        val ctxRoom = validateRoomId(roomId)
        val ctxPlace = validatePlaceId(placeId)
        val ctxParticipant = validateParticipantId(participantId)
        val ctxSequence = validateSequence(sequence.toLong())
        validateEnvelope(envelope)
        val key = deriveSnapshotKey(roomSecret, ctxRoom, ctxParticipant)
        val plaintext = try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, Js.base64UrlDecode(envelope.iv, "Live room snapshot IV", IV_BYTES)))
            cipher.updateAAD(additionalData(ctxRoom, ctxPlace, ctxParticipant, ctxSequence))
            cipher.doFinal(Js.base64UrlDecode(envelope.ciphertext, "Live room snapshot ciphertext", MAX_CIPHERTEXT_BYTES))
        } catch (e: Exception) {
            throw TogetherException("The encrypted live room snapshot could not be authenticated for this participant.")
        }
        val serialized = Js.decodeUtf8Strict(plaintext) ?: throw TogetherException("Decrypted live room snapshot is not valid UTF-8.")
        val value = try { Js.parse(serialized) } catch (e: Exception) { throw TogetherException("Decrypted live room snapshot is not valid JSON.") }
        return normalizeSnapshot(value, ctxRoom, ctxPlace, ctxParticipant, ctxSequence, now)
    }

    private fun normalizeSnapshot(value: JsonElement, roomId: String, placeId: String, participantId: String, sequence: Int, now: Long): LiveSnapshot {
        val obj = value as? JsonObject ?: throw TogetherException("Live room snapshot must be an object.")
        val expected = SNAPSHOT_KEYS + listOfNotNull(if ("agentName" in obj) "agentName" else null, if ("shareWhileOffline" in obj) "shareWhileOffline" else null)
        if (!Js.hasExactKeys(obj, expected)) throw TogetherException("Live room snapshot contains unexpected fields.")
        if (Js.number(obj["version"]) != SNAPSHOT_VERSION.toDouble()) throw TogetherException("Unsupported live room snapshot version: " + obj["version"].toString().trim('"') + ".")
        val nRoom = validateRoomId(Js.string(obj["roomId"]))
        val nPlace = validatePlaceId(Js.string(obj["placeId"]))
        val nParticipant = validateParticipantId(Js.string(obj["participantId"]))
        val nSequence = validateSequence(Js.safeInteger(obj["sequence"]))
        val capturedAt = Js.string(obj["capturedAt"]) ?: throw TogetherException("Snapshot capturedAt must be an ISO date string.")
        val capturedMillis = Js.canonicalIsoMillis(capturedAt) ?: throw TogetherException("Snapshot capturedAt must be a canonical ISO date string.")
        val share = if ("shareWhileOffline" in obj) Js.boolean(obj["shareWhileOffline"]) else false
        val lists = listsFromJson(obj["lists"], requireSorted = true)
        if (share == null) throw TogetherException("Live room snapshot offline sharing setting must be a boolean.")
        val agentName = if ("agentName" in obj) validateAgentName(Js.string(obj["agentName"])) else null
        if (nRoom != roomId) throw TogetherException("Live room snapshot belongs to a different room.")
        if (nPlace != placeId) throw TogetherException("Live room snapshot belongs to a different place.")
        if (nParticipant != participantId) throw TogetherException("Live room snapshot belongs to a different participant.")
        if (nSequence != sequence) throw TogetherException("Live room snapshot sequence does not match.")
        validateAge(capturedMillis, now)
        return LiveSnapshot(nRoom, nPlace, nParticipant, nSequence, capturedAt, share, lists, agentName)
    }

    fun createInviteHash(roomSecret: String): String = HASH_PREFIX + "v" + INVITE_VERSION + "." + validateRoomSecret(roomSecret)

    /** https://openbanners.org/together/<placeId>/live/<roomId>#banner-together-live=v1.<secret>, exactly like the website. */
    fun createInviteUrl(origin: String, placeId: String, roomId: String, roomSecret: String): String {
        val uri = java.net.URI(origin)
        val scheme = uri.scheme?.lowercase()
        if (scheme != "https" && scheme != "http") throw TogetherException("Live room invite origin must use HTTP or HTTPS.")
        val port = if (uri.port >= 0 && !((scheme == "https" && uri.port == 443) || (scheme == "http" && uri.port == 80))) ":" + uri.port else ""
        return scheme + "://" + uri.host.lowercase() + port + "/together/" + Js.encodeURIComponent(validatePlaceId(placeId)) +
            "/live/" + Js.encodeURIComponent(validateRoomId(roomId)) + createInviteHash(roomSecret)
    }

    fun parseInviteHash(hash: String?, roomId: String, placeId: String): LiveInvite {
        val nRoom = validateRoomId(roomId)
        val nPlace = validatePlaceId(placeId)
        if (hash == null || !hash.startsWith(HASH_PREFIX)) throw TogetherException(t("Live room invite has an invalid fragment prefix."))
        val parts = hash.substring(HASH_PREFIX.length).split(".")
        if (parts.size != 2 || parts[0] != "v$INVITE_VERSION") throw TogetherException(t("Live room invite has an unsupported format."))
        return LiveInvite(nRoom, nPlace, validateRoomSecret(parts[1]))
    }
}

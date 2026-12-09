package org.openbanners.app.together

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import org.openbanners.app.i18n.t
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.CRC32
import java.util.zip.Deflater
import java.util.zip.GZIPInputStream

/** A decoded snapshot invite (#banner-together=...): someone's to-do banner IDs for a place. */
data class SnapshotInvite(val placeId: String, val bannerIds: List<String>, val createdAt: String) {
    val createdAtMillis: Long get() = Js.canonicalIsoMillis(createdAt) ?: 0L
}

/** Port of the website's src/bannerTogether.js (snapshot invites; same format, limits and checks). */
object SnapshotInvites {
    const val HASH_PREFIX = "#banner-together="
    const val MAX_BANNER_IDS = 1000
    const val MAX_HASH_LENGTH = 16 * 1024
    const val MAX_AGE_MS = 7L * 24 * 60 * 60 * 1000

    private const val VERSION = 1
    private const val ROUTE_PREFIX = "/together/"
    private const val FUTURE_TOLERANCE_MS = 5L * 60 * 1000
    private const val MAX_PLACE_ID_LENGTH = 256
    private const val MAX_BANNER_ID_LENGTH = 256
    private const val MAX_SERIALIZED_BYTES = 2 * 1024 * 1024
    private val MAX_ENCODED_LENGTH = Js.maxEncodedLength(MAX_SERIALIZED_BYTES)
    private val PAYLOAD_KEYS = setOf("version", "placeId", "bannerIds", "createdAt")

    internal fun validateIdentifier(value: String?, label: String, maximumLength: Int): String {
        if (value == null) throw TogetherException("$label must be a string.")
        if (value.isEmpty() || Js.hasOuterWhitespace(value) || Js.hasControl(value)) throw TogetherException("$label is invalid.")
        if (Js.codePointLength(value) > maximumLength) throw TogetherException("$label is too long.")
        return value
    }

    private fun normalizeBannerIds(bannerIds: List<String?>, rejectDuplicates: Boolean = false): List<String> {
        if (bannerIds.size > MAX_BANNER_IDS) throw TogetherException("An invite can contain at most $MAX_BANNER_IDS banner IDs.")
        val seen = HashSet<String>()
        val out = ArrayList<String>(bannerIds.size)
        for (id in bannerIds) {
            val normalized = validateIdentifier(id, "Banner ID", MAX_BANNER_ID_LENGTH)
            if (!seen.add(normalized)) {
                if (rejectDuplicates) throw TogetherException("Invite banner IDs must be unique.")
                continue
            }
            out.add(normalized)
        }
        return out
    }

    private fun normalizeCreatedAt(createdAt: String?): String {
        if (createdAt == null) throw TogetherException("createdAt must be an ISO date string.")
        Js.canonicalIsoMillis(createdAt) ?: throw TogetherException("createdAt must be a canonical ISO date string.")
        return createdAt
    }

    /** JSON.stringify({ version, placeId, bannerIds, createdAt }) */
    internal fun serialize(placeId: String, bannerIds: List<String>, createdAt: String): String =
        Js.stringify(linkedMapOf("version" to VERSION, "placeId" to placeId, "bannerIds" to bannerIds, "createdAt" to createdAt))

    /** Gzip like the browser's CompressionStream("gzip") (zlib defaults, OS byte 3). */
    internal fun gzip(bytes: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0x1f, 0x8b.toByte(), 8, 0, 0, 0, 0, 0, 0, 3))
        val deflater = Deflater(Deflater.DEFAULT_COMPRESSION, true)
        deflater.setInput(bytes)
        deflater.finish()
        val buffer = ByteArray(8192)
        while (!deflater.finished()) {
            val n = deflater.deflate(buffer)
            out.write(buffer, 0, n)
        }
        deflater.end()
        val crc = CRC32().apply { update(bytes) }.value
        for (shift in listOf(0, 8, 16, 24)) out.write(((crc shr shift) and 0xff).toInt())
        val size = bytes.size.toLong()
        for (shift in listOf(0, 8, 16, 24)) out.write(((size shr shift) and 0xff).toInt())
        return out.toByteArray()
    }

    internal fun gunzip(bytes: ByteArray): ByteArray {
        try {
            GZIPInputStream(ByteArrayInputStream(bytes)).use { input ->
                val out = ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    out.write(buffer, 0, n)
                    if (out.size() > MAX_SERIALIZED_BYTES) throw TogetherException("Invite payload is too large.")
                }
                return out.toByteArray()
            }
        } catch (e: TogetherException) {
            throw e
        } catch (e: Exception) {
            throw TogetherException("Invite payload contains invalid gzip data.")
        }
    }

    private fun encodePayload(serialized: String): String {
        val bytes = Js.utf8(serialized)
        if (bytes.size > MAX_SERIALIZED_BYTES) throw TogetherException("Invite payload is too large.")
        val raw = "raw." + Js.base64UrlEncode(bytes)
        if (HASH_PREFIX.length + raw.length <= MAX_HASH_LENGTH) return raw
        val compressed = runCatching { gzip(bytes) }.getOrNull()
        if (compressed != null) {
            val payload = "gzip." + Js.base64UrlEncode(compressed)
            if (compressed.size < bytes.size && HASH_PREFIX.length + payload.length <= MAX_HASH_LENGTH) return payload
        }
        throw TogetherException(t("This snapshot invite is too large to share reliably. Choose a more specific place."))
    }

    fun createHash(placeId: String, bannerIds: List<String>, createdAt: String = Js.isoString(System.currentTimeMillis())): String {
        val payload = serialize(
            validateIdentifier(placeId, "Place ID", MAX_PLACE_ID_LENGTH),
            normalizeBannerIds(bannerIds),
            normalizeCreatedAt(createdAt),
        )
        return HASH_PREFIX + encodePayload(payload)
    }

    /** https://openbanners.org/together/<placeId>#banner-together=... (the website still makes /together/ links). */
    fun createUrl(origin: String, placeId: String, bannerIds: List<String>, createdAt: String = Js.isoString(System.currentTimeMillis())): String {
        val parsed = runCatching { java.net.URI(origin) }.getOrNull()
        val scheme = parsed?.scheme?.lowercase()
        if (parsed == null || (scheme != "https" && scheme != "http") || parsed.host.isNullOrEmpty()) {
            throw TogetherException("origin must be a valid HTTP or HTTPS origin.")
        }
        val inviteOrigin = scheme + "://" + parsed.host.lowercase() + (if (parsed.port >= 0 && !((scheme == "https" && parsed.port == 443) || (scheme == "http" && parsed.port == 80))) ":" + parsed.port else "")
        val hash = createHash(placeId, bannerIds, createdAt)
        return inviteOrigin + ROUTE_PREFIX + Js.encodeURIComponent(validateIdentifier(placeId, "Place ID", MAX_PLACE_ID_LENGTH)) + hash
    }

    private fun decodePayload(encodedPayload: String): kotlinx.serialization.json.JsonElement {
        val separator = encodedPayload.indexOf('.')
        if (separator <= 0 || separator == encodedPayload.length - 1) throw TogetherException("Invite hash is missing its encoding prefix.")
        val encoding = encodedPayload.substring(0, separator)
        val encodedBytes = encodedPayload.substring(separator + 1)
        if (encodedBytes.length > MAX_ENCODED_LENGTH) throw TogetherException("Invite payload is not valid base64url data.")
        var bytes = Js.base64UrlDecode(encodedBytes, "Invite payload")
        when (encoding) {
            "gzip" -> bytes = gunzip(bytes)
            "raw" -> Unit
            else -> throw TogetherException("Unsupported invite encoding: $encoding.")
        }
        if (bytes.size > MAX_SERIALIZED_BYTES) throw TogetherException("Invite payload is too large.")
        val serialized = Js.decodeUtf8Strict(bytes) ?: throw TogetherException("Invite payload is not valid UTF-8.")
        return try {
            Js.parse(serialized)
        } catch (e: Exception) {
            throw TogetherException("Invite payload is not valid JSON.")
        }
    }

    fun parseHash(hash: String?, now: Long = System.currentTimeMillis()): SnapshotInvite {
        if (hash == null || !hash.startsWith(HASH_PREFIX)) throw TogetherException("Invite hash has an invalid prefix.")
        if (hash.length > MAX_HASH_LENGTH) throw TogetherException("Invite hash is too large.")
        val payload = decodePayload(hash.substring(HASH_PREFIX.length)) as? JsonObject
            ?: throw TogetherException("Invite payload must be an object.")
        if (payload.size != PAYLOAD_KEYS.size || payload.keys.any { it !in PAYLOAD_KEYS }) {
            throw TogetherException("Invite payload contains unexpected fields.")
        }
        val version = Js.number(payload["version"])
        if (version != VERSION.toDouble()) throw TogetherException("Unsupported invite version: " + (payload["version"]?.toString()?.trim('"') ?: "undefined") + ".")
        val placeId = validateIdentifier(Js.string(payload["placeId"]), "Place ID", MAX_PLACE_ID_LENGTH)
        val idsElement = payload["bannerIds"] as? JsonArray ?: throw TogetherException("bannerIds must be an array.")
        val bannerIds = normalizeBannerIds(idsElement.map { Js.string(it) }, rejectDuplicates = true)
        val createdAtValue = Js.string(payload["createdAt"])
        val createdAt = normalizeCreatedAt(createdAtValue)
        val created = Js.canonicalIsoMillis(createdAt)!!
        if (created - now > FUTURE_TOLERANCE_MS) throw TogetherException(t("Invite snapshot timestamp is in the future."))
        if (now - created > MAX_AGE_MS) throw TogetherException(t("Invite snapshot has expired."))
        return SnapshotInvite(placeId, bannerIds, createdAt)
    }

    /** getSharedTodoBanners: my to-do banners that are in the invite, once each, in my order. */
    fun <T> sharedTodo(ownTodo: List<T>, invitedIds: List<String>, id: (T) -> String): List<T> {
        val invited = invitedIds.toHashSet()
        val included = HashSet<String>()
        return ownTodo.filter { banner -> val bid = id(banner); bid in invited && included.add(bid) }
    }
}

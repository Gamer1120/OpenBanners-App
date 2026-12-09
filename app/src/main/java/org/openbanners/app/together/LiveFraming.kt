package org.openbanners.app.together

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import java.security.SecureRandom

/** An application message between room members: an encrypted snapshot, or its withdrawal (envelope = null). */
data class LiveMessage(val type: String, val participantId: String, val sequence: Int, val envelope: LiveEnvelope?) {
    fun toJson(): Map<String, Any?> {
        val map = linkedMapOf<String, Any?>("version" to 1, "type" to type, "participantId" to participantId, "sequence" to sequence)
        if (type == SNAPSHOT) map["envelope"] = envelope!!.toJson()
        return map
    }

    companion object {
        const val SNAPSHOT = "snapshot"
        const val CLEARED = "snapshot-cleared"
    }
}

/**
 * Data channel framing of the website's src/bannerTogetherPeerMesh.js: a message is JSON, base64url-encoded and
 * cut into chunks of 12 KiB ({version:1,type:"chunk",messageId,index,count,data}); the receiver reassembles with
 * the same per-peer and total limits.
 */
object LiveFraming {
    const val DATA_CHANNEL_LABEL = "openbanners-banner-together-live-v1"
    const val MAX_MESSAGE_BYTES = 768 * 1024
    const val CHUNK_DATA_LENGTH = 12 * 1024
    const val REASSEMBLY_TIMEOUT_MS = 30_000L
    private const val MESSAGE_ID_BYTES = 12
    val MAX_ENCODED_MESSAGE_LENGTH = Js.maxEncodedLength(MAX_MESSAGE_BYTES)
    val MAX_CHUNK_COUNT = (MAX_ENCODED_MESSAGE_LENGTH + CHUNK_DATA_LENGTH - 1) / CHUNK_DATA_LENGTH
    private val BASE64URL = Regex("^[A-Za-z0-9_-]+$")
    private val FRAME_KEYS = listOf("version", "type", "messageId", "index", "count", "data")
    private val random = SecureRandom()

    fun createMessageId(): String = Js.base64UrlEncode(ByteArray(MESSAGE_ID_BYTES).also { random.nextBytes(it) })

    fun validateMessageId(id: String?): String {
        val bytes = Js.base64UrlDecode(id, "Live room message ID", MESSAGE_ID_BYTES)
        if (bytes.size != MESSAGE_ID_BYTES) throw TogetherException("Live room message ID has an invalid length.")
        return id!!
    }

    fun validateMessage(message: LiveMessage): LiveMessage {
        if (message.type != LiveMessage.SNAPSHOT && message.type != LiveMessage.CLEARED) throw TogetherException("Live room application message type is invalid.")
        LiveCrypto.validateParticipantId(message.participantId)
        LiveCrypto.validateSequence(message.sequence.toLong())
        if (message.type == LiveMessage.SNAPSHOT) LiveCrypto.validateEnvelope(message.envelope ?: throw TogetherException("Encrypted live room snapshot must be an object."))
        return if (message.type == LiveMessage.CLEARED) message.copy(envelope = null) else message
    }

    /** validateBannerTogetherLiveApplicationMessage */
    fun messageFromJson(element: JsonElement): LiveMessage {
        val o = element as? JsonObject ?: throw TogetherException("Live room application message must be an object.")
        val type = Js.string(o["type"])
        when (type) {
            LiveMessage.SNAPSHOT -> if (!Js.hasExactKeys(o, listOf("version", "type", "participantId", "sequence", "envelope"))) throw TogetherException("Live room snapshot message contains unexpected fields.")
            LiveMessage.CLEARED -> if (!Js.hasExactKeys(o, listOf("version", "type", "participantId", "sequence"))) throw TogetherException("Live room snapshot withdrawal contains unexpected fields.")
            else -> throw TogetherException("Live room application message type is invalid.")
        }
        if (Js.number(o["version"]) != 1.0) throw TogetherException("Live room application message version is unsupported.")
        val participantId = LiveCrypto.validateParticipantId(Js.string(o["participantId"]))
        val sequence = LiveCrypto.validateSequence(Js.safeInteger(o["sequence"]))
        val envelope = if (type == LiveMessage.SNAPSHOT) LiveCrypto.envelopeFromJson(o["envelope"]) else null
        return LiveMessage(type, participantId, sequence, envelope)
    }

    /** chunkBannerTogetherLiveMessage */
    fun chunk(message: LiveMessage, messageId: String = createMessageId()): List<String> {
        val normalized = validateMessage(message)
        val bytes = Js.utf8(Js.stringify(normalized.toJson()))
        if (bytes.size > MAX_MESSAGE_BYTES) throw TogetherException("Live room application message is too large.")
        val encoded = Js.base64UrlEncode(bytes)
        val count = maxOf(1, (encoded.length + CHUNK_DATA_LENGTH - 1) / CHUNK_DATA_LENGTH)
        if (count > MAX_CHUNK_COUNT) throw TogetherException("Live room application message needs too many chunks.")
        val id = validateMessageId(messageId)
        return List(count) { index ->
            Js.stringify(linkedMapOf(
                "version" to 1, "type" to "chunk", "messageId" to id, "index" to index, "count" to count,
                "data" to encoded.substring(index * CHUNK_DATA_LENGTH, minOf(encoded.length, (index + 1) * CHUNK_DATA_LENGTH)),
            ))
        }
    }

    data class Frame(val messageId: String, val index: Int, val count: Int, val data: String)

    fun parseFrame(serialized: String?): Frame {
        if (serialized == null || serialized.length > CHUNK_DATA_LENGTH + 512) throw TogetherException("Live room chunk frame has an invalid size.")
        val element = try { Js.parse(serialized) } catch (e: Exception) { throw TogetherException("Live room chunk frame is not valid JSON.") }
        val o = element as? JsonObject ?: throw TogetherException("Live room chunk frame must be an object.")
        if (!Js.hasExactKeys(o, FRAME_KEYS)) throw TogetherException("Live room chunk frame contains unexpected fields.")
        if (Js.number(o["version"]) != 1.0 || Js.string(o["type"]) != "chunk") throw TogetherException("Live room chunk frame version or type is invalid.")
        val messageId = validateMessageId(Js.string(o["messageId"]))
        val count = Js.safeInteger(o["count"])
        val index = Js.safeInteger(o["index"])
        if (count == null || count < 1 || count > MAX_CHUNK_COUNT || index == null || index < 0 || index >= count) {
            throw TogetherException("Live room chunk position is invalid.")
        }
        val data = Js.string(o["data"])
        if (data == null || data.isEmpty() || data.length > CHUNK_DATA_LENGTH || !BASE64URL.matches(data)) throw TogetherException("Live room chunk data is invalid.")
        if (index < count - 1 && data.length != CHUNK_DATA_LENGTH) throw TogetherException("A non-final live room chunk has an invalid size.")
        return Frame(messageId, index.toInt(), count.toInt(), data)
    }
}

/** BannerTogetherLiveMessageReassembler: same bounds (2 messages per peer, 32 total, per-peer and total byte quota). */
class LiveReassembler {
    private class Assembly(val participantId: String, val count: Int, val expiresAt: Long) {
        val chunks = HashMap<Int, String>()
        var encodedLength = 0
    }

    private val assemblies = LinkedHashMap<String, Assembly>()
    private var totalEncodedLength = 0

    val size: Int get() = assemblies.size

    private fun delete(key: String) {
        assemblies.remove(key)?.let { totalEncodedLength -= it.encodedLength }
    }

    fun purge(now: Long) {
        assemblies.entries.filter { it.value.expiresAt <= now }.map { it.key }.forEach { delete(it) }
    }

    fun clearParticipant(participantId: String) {
        val id = LiveCrypto.validateParticipantId(participantId)
        assemblies.keys.filter { it.startsWith("$id:") }.forEach { delete(it) }
    }

    fun clear() {
        assemblies.clear()
        totalEncodedLength = 0
    }

    private fun usage(participantId: String): Pair<Int, Int> {
        var count = 0
        var length = 0
        assemblies.values.forEach { if (it.participantId == participantId) { count++; length += it.encodedLength } }
        return count to length
    }

    /** Adds a frame; returns the complete message when this was its last missing chunk. */
    fun push(serializedFrame: String?, participantId: String, now: Long): LiveMessage? {
        val pid = LiveCrypto.validateParticipantId(participantId)
        val frame = LiveFraming.parseFrame(serializedFrame)
        purge(now)
        val key = pid + ":" + frame.messageId
        var assembly = assemblies[key]
        if (assembly == null) {
            if (usage(pid).first >= MAX_PER_PARTICIPANT) throw TogetherException("A live room peer has too many messages being reassembled.")
            if (assemblies.size >= MAX_ACTIVE) throw TogetherException("Too many live room messages are being reassembled.")
            assembly = Assembly(pid, frame.count, now + LiveFraming.REASSEMBLY_TIMEOUT_MS)
            assemblies[key] = assembly
        } else if (assembly.count != frame.count) {
            delete(key)
            throw TogetherException("Live room chunk count changed during reassembly.")
        }
        val existing = assembly.chunks[frame.index]
        if (existing != null && existing != frame.data) {
            delete(key)
            throw TogetherException("Conflicting duplicate live room chunk received.")
        }
        if (existing == null) {
            if (usage(pid).second + frame.data.length > MAX_PER_PARTICIPANT_BYTES) {
                delete(key)
                throw TogetherException("A live room peer exceeded its reassembly quota.")
            }
            if (totalEncodedLength + frame.data.length > MAX_TOTAL_BYTES) {
                delete(key)
                throw TogetherException("Live room reassembly memory limit was reached.")
            }
            assembly.chunks[frame.index] = frame.data
            assembly.encodedLength += frame.data.length
            totalEncodedLength += frame.data.length
        }
        if (assembly.encodedLength > LiveFraming.MAX_ENCODED_MESSAGE_LENGTH) {
            delete(key)
            throw TogetherException("Reassembled live room message is too large.")
        }
        if (assembly.chunks.size != assembly.count) return null
        val encoded = (0 until assembly.count).joinToString("") { assembly.chunks[it]!! }
        delete(key)
        val bytes = Js.base64UrlDecode(encoded, "Live room application message", LiveFraming.MAX_MESSAGE_BYTES)
        val text = Js.decodeUtf8Strict(bytes) ?: throw TogetherException("Live room application message is not valid UTF-8.")
        val element = try { Js.parse(text) } catch (e: Exception) { throw TogetherException("Live room application message is not valid JSON.") }
        val message = LiveFraming.messageFromJson(element)
        if (message.participantId != pid) throw TogetherException("Live room message claimed a different participant.")
        return message
    }

    companion object {
        private const val MAX_ACTIVE = 32
        private const val MAX_PER_PARTICIPANT = 2
        private const val MAX_REMOTE_PEERS = 7
        private val MAX_PER_PARTICIPANT_BYTES = LiveFraming.MAX_ENCODED_MESSAGE_LENGTH
        private val MAX_TOTAL_BYTES = MAX_PER_PARTICIPANT_BYTES * MAX_REMOTE_PEERS
    }
}

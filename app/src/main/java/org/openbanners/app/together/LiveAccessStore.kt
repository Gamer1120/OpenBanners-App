package org.openbanners.app.together

import android.content.Context
import kotlinx.serialization.json.JsonObject
import org.openbanners.app.i18n.t

/** Tiny key-value store (SharedPreferences in the app, a map in tests): the website's localStorage. */
interface KeyValueStore {
    fun get(key: String): String?
    fun put(key: String, value: String)
    fun remove(key: String)
    fun keys(): Set<String>
}

class PrefsStore(context: Context, name: String) : KeyValueStore {
    private val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)
    override fun get(key: String): String? = prefs.getString(key, null)
    override fun put(key: String, value: String) { prefs.edit().putString(key, value).apply() }
    override fun remove(key: String) { prefs.edit().remove(key).apply() }
    override fun keys(): Set<String> = prefs.all.keys
}

class MemoryStore : KeyValueStore {
    val map = LinkedHashMap<String, String>()
    override fun get(key: String) = map[key]
    override fun put(key: String, value: String) { map[key] = value }
    override fun remove(key: String) { map.remove(key) }
    override fun keys(): Set<String> = map.keys.toSet()
}

/** What this device needs to come back to a live room (website: localStorage openbanners-banner-together-live-v1:<roomId>). */
data class LiveAccess(
    val roomId: String,
    val placeId: String,
    val roomSecret: String,
    val participantId: String,
    val participantVerifier: String,
    val participantToken: String,
    val expiresAt: String,
)

/** A join that was sent but not yet confirmed: retried with the same identity (retry-safe join). */
data class LivePendingJoin(
    val roomId: String,
    val placeId: String,
    val roomSecret: String,
    val participantId: String,
    val participantVerifier: String,
    val expiresAt: String,
)

/** Port of the access / pending-join storage in bannerTogetherLiveCrypto.js (same keys, same checks). */
class LiveAccessStore(private val store: KeyValueStore) {
    private fun accessKey(roomId: String) = ACCESS_PREFIX + LiveCrypto.validateRoomId(roomId)
    private fun pendingKey(roomId: String) = PENDING_PREFIX + LiveCrypto.validateRoomId(roomId)

    private fun checkExpiry(expiresAt: String, now: Long, expiredMessage: String, farMessage: String) {
        val millis = Js.canonicalIsoMillis(expiresAt) ?: throw TogetherException("Live room expiresAt must be a canonical ISO date string.")
        if (millis <= now) throw TogetherException(expiredMessage)
        if (millis - now > LiveCrypto.MAX_AGE_MS + LiveCrypto.FUTURE_TOLERANCE_MS) throw TogetherException(farMessage)
    }

    private fun normalize(a: LiveAccess, now: Long): LiveAccess {
        val n = LiveAccess(
            LiveCrypto.validateRoomId(a.roomId), LiveCrypto.validatePlaceId(a.placeId), LiveCrypto.validateRoomSecret(a.roomSecret),
            LiveCrypto.validateParticipantId(a.participantId), LiveCrypto.validateParticipantVerifier(a.participantVerifier),
            LiveCrypto.validateParticipantToken(a.participantToken), a.expiresAt,
        )
        checkExpiry(n.expiresAt, now, t("Live room access has expired."), "Live room access expiry is too far in the future.")
        return n
    }

    private fun normalize(p: LivePendingJoin, now: Long): LivePendingJoin {
        val n = LivePendingJoin(
            LiveCrypto.validateRoomId(p.roomId), LiveCrypto.validatePlaceId(p.placeId), LiveCrypto.validateRoomSecret(p.roomSecret),
            LiveCrypto.validateParticipantId(p.participantId), LiveCrypto.validateParticipantVerifier(p.participantVerifier), p.expiresAt,
        )
        checkExpiry(n.expiresAt, now, t("Pending live room join has expired."), "Pending live room join expiry is too far in the future.")
        return n
    }

    fun saveAccess(access: LiveAccess, now: Long = System.currentTimeMillis()): LiveAccess {
        val n = normalize(access, now)
        store.put(accessKey(n.roomId), Js.stringify(linkedMapOf(
            "version" to LiveCrypto.LIVE_VERSION, "roomId" to n.roomId, "placeId" to n.placeId, "roomSecret" to n.roomSecret,
            "participantId" to n.participantId, "participantVerifier" to n.participantVerifier,
            "participantToken" to n.participantToken, "expiresAt" to n.expiresAt,
        )))
        return n
    }

    fun loadAccess(roomId: String, placeId: String, now: Long = System.currentTimeMillis()): LiveAccess? {
        val key = accessKey(roomId)
        LiveCrypto.validatePlaceId(placeId)
        val stored = store.get(key) ?: return null
        return try {
            val o = Js.parse(stored) as JsonObject
            if (!Js.hasExactKeys(o, ACCESS_KEYS) || Js.number(o["version"]) != LiveCrypto.LIVE_VERSION.toDouble()) throw TogetherException("Live room access is invalid.")
            val n = normalize(LiveAccess(
                Js.string(o["roomId"]) ?: "", Js.string(o["placeId"]) ?: "", Js.string(o["roomSecret"]) ?: "",
                Js.string(o["participantId"]) ?: "", Js.string(o["participantVerifier"]) ?: "",
                Js.string(o["participantToken"]) ?: "", Js.string(o["expiresAt"]) ?: "",
            ), now)
            if (n.roomId != roomId || n.placeId != placeId) throw TogetherException("Stored live room access belongs elsewhere.")
            n
        } catch (e: Exception) {
            store.remove(key)
            null
        }
    }

    fun clearAccess(roomId: String) = store.remove(accessKey(roomId))

    fun savePendingJoin(p: LivePendingJoin, now: Long = System.currentTimeMillis()): LivePendingJoin {
        val n = normalize(p, now)
        store.put(pendingKey(n.roomId), Js.stringify(linkedMapOf(
            "version" to LiveCrypto.LIVE_VERSION, "roomId" to n.roomId, "placeId" to n.placeId, "roomSecret" to n.roomSecret,
            "participantId" to n.participantId, "participantVerifier" to n.participantVerifier, "expiresAt" to n.expiresAt,
        )))
        return n
    }

    fun loadPendingJoin(roomId: String, placeId: String, now: Long = System.currentTimeMillis()): LivePendingJoin? {
        val key = pendingKey(roomId)
        val stored = store.get(key) ?: return null
        return try {
            val o = Js.parse(stored) as JsonObject
            if (!Js.hasExactKeys(o, PENDING_KEYS) || Js.number(o["version"]) != LiveCrypto.LIVE_VERSION.toDouble()) throw TogetherException("Pending live room join is invalid.")
            val n = normalize(LivePendingJoin(
                Js.string(o["roomId"]) ?: "", Js.string(o["placeId"]) ?: "", Js.string(o["roomSecret"]) ?: "",
                Js.string(o["participantId"]) ?: "", Js.string(o["participantVerifier"]) ?: "", Js.string(o["expiresAt"]) ?: "",
            ), now)
            if (n.roomId != roomId || n.placeId != placeId) throw TogetherException("Pending live room join belongs elsewhere.")
            n
        } catch (e: Exception) {
            store.remove(key)
            null
        }
    }

    fun clearPendingJoin(roomId: String) = store.remove(pendingKey(roomId))

    /** Rooms this device can still return to (newest expiry first), for the Banner Together start screen. */
    fun activeRooms(now: Long = System.currentTimeMillis()): List<LiveAccess> =
        store.keys().filter { it.startsWith(ACCESS_PREFIX) }.mapNotNull { key ->
            val roomId = key.removePrefix(ACCESS_PREFIX)
            val placeId = runCatching { Js.string((Js.parse(store.get(key) ?: return@mapNotNull null) as JsonObject)["placeId"]) }.getOrNull()
                ?: return@mapNotNull null.also { store.remove(key) }
            runCatching { loadAccess(roomId, placeId, now) }.getOrNull()
        }.sortedByDescending { it.expiresAt }

    companion object {
        const val ACCESS_PREFIX = "openbanners-banner-together-live-v1:"
        const val PENDING_PREFIX = "openbanners-banner-together-live-pending-v1:"
        private val ACCESS_KEYS = listOf("version", "roomId", "placeId", "roomSecret", "participantId", "participantVerifier", "participantToken", "expiresAt")
        private val PENDING_KEYS = listOf("version", "roomId", "placeId", "roomSecret", "participantId", "participantVerifier", "expiresAt")
    }
}

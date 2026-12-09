package org.openbanners.app.data

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlin.math.max
import kotlin.math.roundToLong

/**
 * Settings sync between devices, the website's src/settingsSync.js ported: the same /preferences endpoint,
 * the same setting names and value formats, so the app and openbanners.org share one set of settings per
 * Bannergress account. Values are JSON (JsonNull = not set). Last change wins per setting; recentPlans merge.
 */
object SettingsMerge {
    val NAMES = listOf("language", "mapFilters", "mapRowFolded", "viewMode", "city", "introDismissed", "recentPlans")
    const val MAX_RECENT_PLANS = 20

    data class Meta(
        var account: String? = null,
        var off: Boolean = false,
        var offset: Long = 0,
        val known: MutableMap<String, String> = mutableMapOf(),
        var changed: MutableMap<String, Long> = mutableMapOf(),
        var synced: MutableMap<String, Long> = mutableMapOf(),
        var lastSync: Long = 0,
    ) {
        fun toJson(): JsonObject = buildJsonObject {
            if (account != null) put("account", account) else put("account", JsonNull)
            put("off", off); put("offset", offset)
            put("known", JsonObject(known.mapValues { JsonPrimitive(it.value) }))
            put("changed", JsonObject(changed.mapValues { JsonPrimitive(it.value) }))
            put("synced", JsonObject(synced.mapValues { JsonPrimitive(it.value) }))
            put("lastSync", lastSync)
        }

        companion object {
            fun parse(text: String?): Meta {
                val o = runCatching { ApiJson.parseToJsonElement(text ?: "") as JsonObject }.getOrNull() ?: return Meta()
                fun nums(k: String) = ((o[k] as? JsonObject) ?: JsonObject(emptyMap())).mapNotNull { (n, v) -> (v as? JsonPrimitive)?.doubleOrNull?.let { n to it.toLong() } }.toMap().toMutableMap()
                return Meta(
                    account = (o["account"] as? JsonPrimitive)?.takeIf { it.isString }?.content,
                    off = (o["off"] as? JsonPrimitive)?.content == "true",
                    offset = (o["offset"] as? JsonPrimitive)?.doubleOrNull?.toLong() ?: 0,
                    known = ((o["known"] as? JsonObject) ?: JsonObject(emptyMap())).mapNotNull { (n, v) -> (v as? JsonPrimitive)?.takeIf { it.isString }?.let { n to it.content } }.toMap().toMutableMap(),
                    changed = nums("changed"), synced = nums("synced"),
                    lastSync = (o["lastSync"] as? JsonPrimitive)?.doubleOrNull?.toLong() ?: 0,
                )
            }
        }
    }

    data class Entry(val value: JsonElement, val changedAt: Long)

    data class Merged(val apply: Map<String, JsonElement>, val push: Map<String, Entry>, val changed: MutableMap<String, Long>, val synced: MutableMap<String, Long>)

    fun json(v: JsonElement?): String = (v ?: JsonNull).toString()
    fun same(a: JsonElement?, b: JsonElement?) = json(a) == json(b)

    fun parseServer(settings: JsonObject?): Map<String, Entry> = settings.orEmpty().mapNotNull { (k, v) ->
        val o = v as? JsonObject ?: return@mapNotNull null
        val at = (o["changedAt"] as? JsonPrimitive)?.doubleOrNull ?: 0.0
        k to Entry(o["value"] ?: JsonNull, at.roundToLong())
    }.toMap()

    /** Like trackLocalValue: remembers what the device has; explicit = the user changed it now. */
    fun track(meta: Meta, name: String, value: JsonElement?, explicit: Boolean = false, at: Long = 0): Boolean {
        val s = json(value)
        if (meta.known[name] == s) return false
        meta.known[name] = s
        if (explicit) meta.changed[name] = at
        return explicit
    }

    fun joinRecentPlans(a: JsonElement?, b: JsonElement?): JsonElement {
        val byId = LinkedHashMap<String, JsonObject>()
        for (e in sanitizeRecentPlans(a) + sanitizeRecentPlans(b)) {
            val id = (e["id"] as JsonPrimitive).content
            val other = byId[id]
            if (other == null || openedAt(e) > openedAt(other)) byId[id] = e
        }
        return JsonArray(byId.values.sortedByDescending { openedAt(it) }.take(MAX_RECENT_PLANS))
    }

    private fun openedAt(o: JsonObject) = (o["openedAt"] as? JsonPrimitive)?.doubleOrNull ?: 0.0

    fun sanitizeRecentPlans(list: JsonElement?): List<JsonObject> {
        val arr = list as? JsonArray ?: return emptyList()
        return arr.mapNotNull { it as? JsonObject }
            .filter { (it["id"] as? JsonPrimitive)?.takeIf { p -> p.isString }?.content?.matches(Regex("^[A-Za-z0-9_-]{8,64}$")) == true }
            .take(MAX_RECENT_PLANS)
            .map { e ->
                buildJsonObject {
                    put("id", e["id"]!!)
                    (e["title"] as? JsonPrimitive)?.takeIf { it.isString }?.let { put("title", it.content.take(120)) }
                    (e["missions"] as? JsonPrimitive)?.longOrNull?.takeIf { it >= 0 }?.let { put("missions", it) }
                    (e["readOnly"] as? JsonPrimitive)?.takeIf { !it.isString && (it.content == "true" || it.content == "false") }?.let { put("readOnly", it.content == "true") }
                    (e["openedAt"] as? JsonPrimitive)?.doubleOrNull?.takeIf { it >= 0 }?.let { put("openedAt", JsonPrimitive(e["openedAt"]!!.let { x -> (x as JsonPrimitive).longOrNull ?: it.toLong() })) }
                }
            }
    }

    /** settingsSync.js mergeSettings. */
    fun merge(local: Map<String, JsonElement?>, meta: Meta, server: Map<String, Entry>, now: Long): Merged {
        val apply = LinkedHashMap<String, JsonElement>()
        val push = LinkedHashMap<String, Entry>()
        val changed = HashMap(meta.changed)
        val synced = HashMap(meta.synced)
        fun take(name: String, e: Entry) { apply[name] = e.value; changed[name] = e.changedAt; synced[name] = e.changedAt }
        for (name in NAMES) {
            val value = local[name] ?: JsonNull
            val localAt = changed[name] ?: 0L
            val base = synced[name]
            val firstSync = base == null
            val dirty = if (firstSync) value != JsonNull else localAt > base!!
            val entry = server[name]
            if (entry == null) {
                if (dirty) push[name] = Entry(value, localAt)
                continue
            }
            if (same(value, entry.value)) { synced[name] = max(entry.changedAt, localAt); continue }
            val serverMoved = firstSync || entry.changedAt > base!!
            when {
                !dirty -> take(name, entry)
                !serverMoved -> push[name] = Entry(value, localAt)
                name == "recentPlans" -> {
                    val joined = joinRecentPlans(value, entry.value)
                    if (!same(joined, value)) apply[name] = joined
                    if (same(joined, entry.value)) { changed[name] = entry.changedAt; synced[name] = entry.changedAt } else {
                        val at = max(now, entry.changedAt)
                        changed[name] = at
                        push[name] = Entry(joined, at)
                    }
                }
                entry.changedAt >= localAt -> take(name, entry)
                else -> push[name] = Entry(value, localAt)
            }
        }
        return Merged(apply, push, changed, synced)
    }

    /** settingsSync.js settlePush: what the server kept after a PUT. */
    fun settle(push: Map<String, Entry>, response: Map<String, Entry>, meta: Meta): Merged {
        val apply = LinkedHashMap<String, JsonElement>()
        val changed = HashMap(meta.changed)
        val synced = HashMap(meta.synced)
        for ((name, sent) in push) {
            val kept = response[name] ?: continue
            if (same(kept.value, sent.value)) synced[name] = max(kept.changedAt, sent.changedAt)
            else { apply[name] = kept.value; changed[name] = kept.changedAt; synced[name] = kept.changedAt }
        }
        return Merged(apply, emptyMap(), changed, synced)
    }

    fun pushBody(push: Map<String, Entry>, enable: Boolean): JsonObject = buildJsonObject {
        if (enable) put("enable", true)
        put("settings", JsonObject(push.mapValues { (_, e) -> buildJsonObject { put("value", e.value); put("changedAt", e.changedAt) } }))
    }
}

/** Reads and writes one synced setting on this device. read() = null when not set. */
interface SyncedSetting {
    fun read(): JsonElement?
    fun write(value: JsonElement?)
}

/** Runs the sync like the website: after sign-in, 2 s after a change, and when the app comes back after a minute. */
class SettingsSync(
    context: Context,
    private val api: OpenBannersApi,
    private val signedIn: () -> Boolean,
    private val scope: CoroutineScope,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    enum class Status { IDLE, SYNCING, READY, OFF, ERROR }

    private val prefs = context.getSharedPreferences("settings-sync", Context.MODE_PRIVATE)
    val adapters = LinkedHashMap<String, SyncedSetting>()
    private val _status = MutableStateFlow(if (SettingsMerge.Meta.parse(prefs.getString("meta", null)).off) Status.OFF else Status.IDLE)
    val status: StateFlow<Status> = _status
    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error
    private val mutex = Mutex()
    private var applying = false
    private var timer: Job? = null

    private fun meta() = SettingsMerge.Meta.parse(prefs.getString("meta", null))
    private fun save(meta: SettingsMerge.Meta) { prefs.edit().putString("meta", meta.toJson().toString()).apply() }

    private fun readLocal(): Map<String, JsonElement?> = SettingsMerge.NAMES.associateWith { n -> runCatching { adapters[n]?.read() }.getOrNull() }

    fun register(name: String, setting: SyncedSetting) { adapters[name] = setting }

    /** Call when the user changed a synced setting on this device. */
    fun changed(name: String) {
        if (applying || name !in adapters) return
        val meta = meta()
        val value = runCatching { adapters[name]?.read() }.getOrNull()
        val explicit = SettingsMerge.track(meta, name, value, explicit = true, at = clock() + meta.offset)
        save(meta)
        if (explicit && !meta.off) schedule(2000)
    }

    fun schedule(delayMs: Long) {
        if (!signedIn()) return
        timer?.cancel()
        timer = scope.launch { delay(delayMs); syncNow() }
    }

    fun onResume() { if (signedIn() && clock() - meta().lastSync > 60_000) schedule(0) }

    fun onSignedOut() { timer?.cancel(); _status.value = Status.IDLE }

    private fun applyValues(values: Map<String, JsonElement>, meta: SettingsMerge.Meta) {
        if (values.isEmpty()) return
        applying = true
        try {
            for ((name, v) in values) {
                meta.known[name] = SettingsMerge.json(v)
                runCatching { adapters[name]?.write(if (v == JsonNull) null else v) }
            }
        } finally { applying = false }
    }

    suspend fun syncNow(enable: Boolean = false) = mutex.withLock {
        if (!signedIn()) { _status.value = if (meta().off) Status.OFF else Status.IDLE; return@withLock }
        val meta = meta()
        readLocal().forEach { (n, v) -> SettingsMerge.track(meta, n, v) }
        _status.value = Status.SYNCING
        try {
            val sentAt = clock()
            val server = api.preferences()
            (server["now"] as? JsonPrimitive)?.doubleOrNull?.let { meta.offset = (it - (sentAt + clock()) / 2.0).roundToLong() }
            val account = (server["account"] as? JsonPrimitive)?.takeIf { it.isString }?.content
            if (account != meta.account || enable) { meta.account = account; meta.synced = mutableMapOf() }
            val enabled = (server["enabled"] as? JsonPrimitive)?.content == "true"
            if (!enabled && !enable) { meta.off = true; save(meta); _status.value = Status.OFF; return@withLock }
            meta.off = false
            val merged = SettingsMerge.merge(readLocal(), meta, if (enabled) SettingsMerge.parseServer(server["settings"] as? JsonObject) else emptyMap(), clock() + meta.offset)
            meta.changed = merged.changed; meta.synced = merged.synced
            applyValues(merged.apply, meta)
            save(meta)
            if (merged.push.isNotEmpty() || (enable && !enabled)) {
                val response = api.putPreferences(SettingsMerge.pushBody(merged.push, enable))
                val settled = SettingsMerge.settle(merged.push, SettingsMerge.parseServer(response["settings"] as? JsonObject), meta)
                meta.changed = settled.changed; meta.synced = settled.synced
                applyValues(settled.apply, meta)
            }
            meta.lastSync = clock()
            save(meta)
            _status.value = Status.READY; _error.value = null
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            save(meta)
            if ((e as? ApiException)?.code == "sync_off") { meta.off = true; save(meta); _status.value = Status.OFF; return@withLock }
            _status.value = Status.ERROR; _error.value = e.message
        }
    }

    suspend fun turnOn() = syncNow(enable = true)

    /** "Remove my synced settings": deletes them on the server and turns syncing off for the account. */
    suspend fun removeFromServer() {
        api.deletePreferences()
        val meta = meta(); meta.off = true; meta.synced = mutableMapOf(); save(meta)
        _status.value = Status.OFF
    }
}

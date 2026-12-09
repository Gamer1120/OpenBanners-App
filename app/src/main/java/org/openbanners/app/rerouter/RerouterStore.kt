package org.openbanners.app.rerouter

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File

/**
 * The rerouter's local workspace (bannerRerouterStore.js): kept only on this device, like the website's
 * localStorage. Routes are stored compactly (portal order) and rebuilt from the portal pool; at most 12 history
 * entries per draft are written.
 */
class RerouterStore(private val file: File?) {
    private val _state = MutableStateFlow(RerouterState())
    val state: StateFlow<RerouterState> = _state.asStateFlow()
    private var loaded = false

    suspend fun load() {
        if (loaded) return
        loaded = true
        val text = withContext(Dispatchers.IO) { runCatching { file?.takeIf { it.exists() }?.readText() }.getOrNull() } ?: return
        val raw = runCatching { json.decodeFromString(RerouterState.serializer(), text) }.getOrNull() ?: return
        _state.value = normalize(raw)
    }

    fun update(transform: (RerouterState) -> RerouterState) {
        _state.value = transform(_state.value)
    }

    suspend fun save() {
        val snapshot = compactForStorage(_state.value)
        val f = file ?: return
        withContext(Dispatchers.IO) {
            runCatching {
                val tmp = File(f.parentFile, f.name + ".tmp")
                tmp.writeText(json.encodeToString(RerouterState.serializer(), snapshot))
                tmp.renameTo(f)
            }
        }
    }

    suspend fun clear() {
        _state.value = RerouterState()
        val f = file ?: return
        withContext(Dispatchers.IO) { runCatching { f.delete() } }
    }

    companion object {
        const val MAX_PERSISTED_HISTORY_ENTRIES_PER_DRAFT = 12
        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; explicitNulls = false }

        fun forContext(context: Context) = RerouterStore(File(context.filesDir, "banner-rerouter.json"))

        /** normalizeRerouterState(): routes are rebuilt from the pool; ones that no longer fit are dropped. */
        fun normalize(raw: RerouterState): RerouterState {
            val drafts = raw.drafts.mapValues { (_, draft) ->
                draft.copy(
                    routeOptions = draft.routeOptions.normalized(),
                    currentGeneratedRoute = draft.currentGeneratedRoute?.inflate(draft.portalPool),
                    routeHistory = draft.routeHistory.map { it.copy(route = it.route?.inflate(draft.portalPool)) },
                )
            }
            val active = raw.activeDraftId?.takeIf { drafts.containsKey(it) } ?: drafts.keys.firstOrNull()
            return RerouterState(1, active, drafts)
        }

        fun compactForStorage(state: RerouterState): RerouterState = state.copy(
            drafts = state.drafts.mapValues { (_, d) -> d.copy(routeHistory = d.routeHistory.takeLast(MAX_PERSISTED_HISTORY_ENTRIES_PER_DRAFT)) },
        )
    }
}

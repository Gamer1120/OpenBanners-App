package org.openbanners.app.ui.rerouter

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.openbanners.app.container
import org.openbanners.app.i18n.t
import org.openbanners.app.rerouter.BannerToUmm
import org.openbanners.app.rerouter.GeneratedRoute
import org.openbanners.app.rerouter.RerouteException
import org.openbanners.app.rerouter.RerouteProgress
import org.openbanners.app.rerouter.RerouteRunner
import org.openbanners.app.rerouter.RerouterDraft
import org.openbanners.app.rerouter.RerouterState
import org.openbanners.app.rerouter.RerouterStore
import org.openbanners.app.rerouter.RerouterWorkspace
import org.openbanners.app.rerouter.RouteGenerator
import org.openbanners.app.rerouter.RouteOptions
import org.openbanners.app.rerouter.UmmImport

/** A running generation (the page's isGeneratingRoute + progress state). */
data class Generation(val startedAt: Long, val routeOptions: RouteOptions, val progress: RerouteProgress?)

class RerouterViewModel(app: Application) : AndroidViewModel(app) {
    private val store = RerouterStore.forContext(app)
    val workspace: StateFlow<RerouterState> = store.state

    private val _loaded = MutableStateFlow(false)
    val loaded: StateFlow<Boolean> = _loaded.asStateFlow()
    private val _importing = MutableStateFlow(false)
    val importing: StateFlow<Boolean> = _importing.asStateFlow()
    private val _generation = MutableStateFlow<Generation?>(null)
    val generation: StateFlow<Generation?> = _generation.asStateFlow()
    private val _importError = MutableStateFlow<String?>(null)
    val importError: StateFlow<String?> = _importError.asStateFlow()
    private val _actionError = MutableStateFlow<String?>(null)
    val actionError: StateFlow<String?> = _actionError.asStateFlow()
    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()
    /** A banner waiting for "Replace the current reroute?": importing it would replace a draft made from something else. */
    private val _pendingBanner = MutableStateFlow<String?>(null)
    val pendingBanner: StateFlow<String?> = _pendingBanner.asStateFlow()

    private var generationJob: Job? = null
    private var saveJob: Job? = null
    private var importedBannerId: String? = null

    init {
        viewModelScope.launch {
            store.load()
            _loaded.value = true
        }
    }

    val draft: RerouterDraft? get() = workspace.value.activeDraft
    val busy: Boolean get() = _importing.value || _generation.value != null

    fun messageShown() { _message.value = null }

    private fun scheduleSave() {
        saveJob?.cancel()
        saveJob = viewModelScope.launch {
            delay(400)
            store.save()
        }
    }

    /** replaceActiveDraft(): applies [transform] to the active draft, finalizes and saves it. */
    fun updateDraft(transform: (RerouterDraft) -> RerouterDraft?) {
        var changed = false
        store.update { state ->
            val current = state.activeDraft ?: return@update state
            val next = transform(current) ?: return@update state
            changed = true
            val finalized = RerouterWorkspace.finalize(next, System.currentTimeMillis())
            state.copy(activeDraftId = finalized.id, drafts = state.drafts + (finalized.id to finalized))
        }
        if (changed) scheduleSave()
    }

    private fun errorText(e: Throwable, fallback: String): String = when (e) {
        is RerouteException -> t(e.text, *e.vars.map { (k, v) -> k to v }.toTypedArray())
        else -> e.message?.takeIf { it.isNotBlank() }?.let { t(it) } ?: t(fallback)
    }

    private suspend fun importText(text: String, fileName: String, bannerId: String? = null) {
        val now = System.currentTimeMillis()
        val imported = withContext(Dispatchers.Default) { UmmImport.parse(text, fileName, now) }
        val fresh = RerouterWorkspace.draftFromImport(imported, now)
        val created = RerouterWorkspace.finalize(fresh.copy(source = fresh.source.copy(bannerId = bannerId)), now)
        store.update { RerouterState(1, created.id, mapOf(created.id to created)) }
        store.save()
    }

    /** Imports a UMM file picked with the document picker. */
    fun importUri(uri: Uri) {
        if (_generation.value != null) return
        _importError.value = null
        _actionError.value = null
        _importing.value = true
        viewModelScope.launch {
            try {
                val resolver = getApplication<Application>().contentResolver
                val (text, name) = withContext(Dispatchers.IO) {
                    val name = runCatching {
                        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                            if (c.moveToFirst()) c.getString(0) else null
                        }
                    }.getOrNull()
                    val body = resolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
                        ?: throw RerouteException("The selected file couldn't be read.")
                    body to (name ?: "imported-banner.json")
                }
                importText(text, name)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _importError.value = errorText(e, "The banner couldn't be imported.")
            } finally {
                _importing.value = false
            }
        }
    }

    /**
     * App extra: imports a Bannergress banner (from the banner page) as the rerouter's portal pool.
     * A draft already made from this banner is kept (also after Android ended the app in the background), and a
     * draft made from anything else is only replaced after "Replace the current reroute?" ([pendingBanner]).
     */
    fun importBanner(bannerId: String) {
        if (importedBannerId == bannerId || _generation.value != null) return
        importedBannerId = bannerId
        val current = workspace.value.activeDraft
        if (current != null) {
            if (current.source.bannerId != bannerId) _pendingBanner.value = bannerId
            return
        }
        runBannerImport(bannerId)
    }

    /** "Replace" in the dialog: imports the waiting banner over the current draft. */
    fun confirmReplace() {
        val bannerId = _pendingBanner.value ?: return
        _pendingBanner.value = null
        cancelGeneration()
        runBannerImport(bannerId)
    }

    /** "Keep the current reroute": the waiting banner isn't imported. */
    fun keepCurrent() { _pendingBanner.value = null }

    private fun runBannerImport(bannerId: String) {
        _importError.value = null
        _actionError.value = null
        _importing.value = true
        viewModelScope.launch {
            try {
                store.load()
                val c = getApplication<Application>().container
                val detail = runCatching { c.repo.fetchDetail(bannerId) }.getOrNull() ?: c.repo.cachedDetail(bannerId)
                    ?: throw IllegalStateException(t("Couldn't load this banner"))
                val text = withContext(Dispatchers.Default) { BannerToUmm.convertToText(detail) }
                importText(text, detail.title ?: bannerId, bannerId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _importError.value = errorText(e, "The banner couldn't be imported.")
            } finally {
                _importing.value = false
            }
        }
    }

    fun clearWorkspace() {
        cancelGeneration()
        _importError.value = null
        _actionError.value = null
        viewModelScope.launch { store.clear() }
    }

    fun setTitle(value: String) = updateDraft { it.copy(metadata = it.metadata.copy(title = value), currentGeneratedRoute = null) }
    fun setDescription(value: String) = updateDraft { it.copy(metadata = it.metadata.copy(description = value), currentGeneratedRoute = null) }
    fun setMissionCount(value: Int) = updateDraft { it.copy(metadata = it.metadata.copy(missionCount = value), currentGeneratedRoute = null) }
    fun setStart(key: String) = updateDraft { it.copy(selectedStartPortalKey = key, currentGeneratedRoute = null) }
    fun setEnd(key: String?) = updateDraft { it.copy(selectedEndPortalKey = key, currentGeneratedRoute = null) }
    fun setLoopClosure(mode: String) = updateDraft { it.copy(routeOptions = it.routeOptions.normalized().copy(loopClosureMode = mode), currentGeneratedRoute = null) }

    fun commitDistances(minText: String, maxText: String, clearCurrentRoute: Boolean = true) = updateDraft {
        it.copy(
            routeOptions = it.routeOptions.normalized().copy(
                minLoopDistanceMeters = RerouterWorkspace.parseKilometers(minText),
                maxLoopDistanceMeters = RerouterWorkspace.parseKilometers(maxText),
            ),
            currentGeneratedRoute = if (clearCurrentRoute) null else it.currentGeneratedRoute,
        )
    }

    fun toggleDisabled(key: String) { updateDraft { RerouterWorkspace.toggleDisabled(it, key) }; _actionError.value = null }
    fun toggleRequired(key: String) { updateDraft { RerouterWorkspace.toggleRequired(it, key) }; _actionError.value = null }
    fun deletePortal(key: String) { updateDraft { RerouterWorkspace.deletePortal(it, key) }; _actionError.value = null }
    fun deleteHistoryEntry(id: String) = updateDraft { RerouterWorkspace.deleteHistoryEntry(it, id) }

    fun restoreHistoryEntry(id: String) {
        updateDraft { d -> d.routeHistory.firstOrNull { it.id == id }?.let { RouteGenerator.restoreFromHistory(d, it, System.currentTimeMillis()) } }
        _actionError.value = null
    }

    fun generate(minText: String, maxText: String) {
        if (draft == null || _generation.value != null) return
        _actionError.value = null
        commitDistances(minText, maxText, clearCurrentRoute = false)
        val snapshot = draft ?: return
        val now = System.currentTimeMillis()
        _generation.value = Generation(now, snapshot.routeOptions, RerouteProgress(0, null, 0, progressRatio = 0.0))
        generationJob = viewModelScope.launch {
            try {
                val route = RerouteRunner.run(snapshot, now) { p ->
                    _generation.value?.let { g -> _generation.value = g.copy(progress = p) }
                }
                val entry = RouteGenerator.buildHistoryEntry(route, snapshot, t("Reroute {number}", "number" to snapshot.routeHistory.size + 1), now)
                updateDraft { d -> if (d.id != snapshot.id) d else d.copy(currentGeneratedRoute = route, routeHistory = d.routeHistory + entry) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                _actionError.value = errorText(e, "The reroute couldn't be generated.")
            } finally {
                _generation.value = null
                generationJob = null
            }
        }
    }

    fun cancelGeneration() {
        generationJob?.cancel()
        generationJob = null
        _generation.value = null
    }

    /** Writes the UMM file to a document the user picked (the website's download). */
    fun export(route: GeneratedRoute, uri: Uri) {
        val snapshot = draft
        viewModelScope.launch {
            try {
                val text = withContext(Dispatchers.Default) { RouteGenerator.serializeUmmMissionSet(route, snapshot) }
                withContext(Dispatchers.IO) {
                    getApplication<Application>().contentResolver.openOutputStream(uri, "wt")?.use { it.write(text.toByteArray(Charsets.UTF_8)) }
                        ?: throw IllegalStateException(t("The reroute couldn't be exported."))
                }
                _message.value = t("Exported {file}", "file" to RouteGenerator.routeFileName(route.metadata.title))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _actionError.value = errorText(e, "The reroute couldn't be exported.")
            }
        }
    }

    override fun onCleared() {
        generationJob?.cancel()
        super.onCleared()
    }
}

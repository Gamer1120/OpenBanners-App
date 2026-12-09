package org.openbanners.app.ui.detail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import org.openbanners.app.AppContainer
import org.openbanners.app.data.ApiException
import org.openbanners.app.data.BannerDetail
import org.openbanners.app.data.BannerSummary
import org.openbanners.app.data.ListType
import org.openbanners.app.data.PassphraseListing

data class DetailState(
    val summary: BannerSummary? = null,
    val detail: BannerDetail? = null,
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val error: String? = null,
    val notFound: Boolean = false,
    val fromCache: Boolean = false,
    val listType: ListType? = null,
    val listBusy: Boolean = false,
    val passphrases: PassphraseListing? = null,
    val passphraseError: String? = null,
    val note: String? = null,
    val noteSaving: Boolean = false,
    val message: String? = null,
)

class BannerDetailViewModel(private val c: AppContainer, private val id: String) : ViewModel() {
    private val _state = MutableStateFlow(DetailState())
    val state: StateFlow<DetailState> = _state

    init {
        viewModelScope.launch {
            val cached = c.repo.cachedDetail(id)
            val summary = cached?.toSummary() ?: c.repo.cachedSummary(id)
            _state.value = _state.value.copy(summary = summary, detail = cached, fromCache = cached != null, loading = cached == null)
            load(refresh = false)
        }
        viewModelScope.launch { c.repo.listTypeOf(id).collectLatest { lt -> _state.value = _state.value.copy(listType = lt) } }
    }

    fun refresh() = viewModelScope.launch { load(refresh = true) }

    private suspend fun load(refresh: Boolean) {
        if (refresh) _state.value = _state.value.copy(refreshing = true)
        try {
            val detail = c.repo.fetchDetail(id)
            _state.value = _state.value.copy(detail = detail, summary = detail.toSummary(), loading = false, refreshing = false, error = null, fromCache = false)
            loadExtras(detail)
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            _state.value = _state.value.copy(
                loading = false, refreshing = false,
                notFound = (e as? ApiException)?.status == 404,
                error = if (_state.value.detail == null) (e.message ?: "Couldn't load this banner.") else null,
                message = if (_state.value.detail != null) "Offline: showing the saved copy." else null,
            )
            _state.value.detail?.let { loadExtras(it) }
        }
    }

    private suspend fun loadExtras(detail: BannerDetail) {
        val signedIn = c.auth.state.value.signedIn
        if (detail.orderedMissions.any { m -> m.steps.any { it.isPassphrase } }) {
            try {
                _state.value = _state.value.copy(passphrases = c.openBanners.passphrases(id), passphraseError = null)
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                _state.value = _state.value.copy(passphraseError = e.message)
            }
        }
        if (signedIn && _state.value.note == null) {
            runCatching { c.openBanners.note(id) }.onSuccess { _state.value = _state.value.copy(note = it.note?.text ?: "") }
        }
    }

    fun setList(target: ListType) {
        val current = _state.value.listType
        val next = if (current == target) ListType.NONE else target
        _state.value = _state.value.copy(listBusy = true)
        viewModelScope.launch {
            try {
                c.repo.setListType(id, next)
                _state.value = _state.value.copy(listBusy = false, message = when (next) {
                    ListType.TODO -> "Added to To do"
                    ListType.DONE -> "Marked as done"
                    ListType.HIDDEN -> "Hidden from lists"
                    ListType.NONE -> "Removed from your lists"
                })
            } catch (e: Exception) {
                _state.value = _state.value.copy(listBusy = false, message = e.message ?: "Couldn't change the list.")
            }
        }
    }

    fun vote(answerId: Long, vote: String?) = viewModelScope.launch {
        try {
            _state.value = _state.value.copy(passphrases = c.openBanners.vote(answerId, vote))
        } catch (e: Exception) {
            _state.value = _state.value.copy(message = e.message)
        }
    }

    fun suggest(missionId: String, stepIndex: Int, text: String) = viewModelScope.launch {
        try {
            c.openBanners.submitAnswer(id, missionId, stepIndex, text)
            _state.value = _state.value.copy(passphrases = c.openBanners.passphrases(id), message = "Thanks! Your answer is in review.")
        } catch (e: Exception) {
            _state.value = _state.value.copy(message = e.message)
        }
    }

    fun saveNote(text: String) = viewModelScope.launch {
        _state.value = _state.value.copy(noteSaving = true)
        try {
            val saved = c.openBanners.saveNote(id, text)
            _state.value = _state.value.copy(note = saved.note?.text ?: text, noteSaving = false, message = "Note saved")
        } catch (e: Exception) {
            _state.value = _state.value.copy(noteSaving = false, message = e.message ?: "Couldn't save the note.")
        }
    }

    fun messageShown() { _state.value = _state.value.copy(message = null) }
}

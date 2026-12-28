package org.openbanners.app.ui.walk

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.openbanners.app.AppContainer
import org.openbanners.app.data.ApiException
import org.openbanners.app.data.BannerDetail
import org.openbanners.app.data.PassphraseListing
import org.openbanners.app.walk.WalkMode

/** The banner (cache first, then Bannergress) and its known passphrase answers, for walk mode and BannerGuider. */
class WalkBannerViewModel(private val c: AppContainer, private val id: String) : ViewModel() {
    enum class Status { LOADING, READY, NOT_FOUND, ERROR }
    /** NONE: the banner has no passphrase to answer. ERROR counts as loaded (answers unknown). */
    enum class Answers { NONE, LOADING, LOADED, ERROR }

    data class State(
        val status: Status = Status.LOADING,
        val detail: BannerDetail? = null,
        val answersStatus: Answers = Answers.LOADING,
        val answers: PassphraseListing? = null,
    ) {
        val answersPending: Boolean get() = answersStatus == Answers.LOADING
    }

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state

    init { load() }

    fun retry() = load()

    private fun load() = viewModelScope.launch {
        val cached = c.repo.cachedDetail(id)
        _state.value = _state.value.copy(status = if (cached != null) Status.READY else Status.LOADING, detail = cached ?: _state.value.detail)
        val detail = try {
            c.repo.fetchDetail(id)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            null.also {
                if (_state.value.detail == null) {
                    _state.value = _state.value.copy(status = if ((e as? ApiException)?.status == 404) Status.NOT_FOUND else Status.ERROR)
                }
            }
        }
        if (detail != null) _state.value = _state.value.copy(status = Status.READY, detail = detail)
        val shown = _state.value.detail ?: return@launch
        val hasPassphrases = shown.missions.values.any { m -> m.steps.any(WalkMode::isRequiredPassphraseStep) }
        if (!hasPassphrases) {
            _state.value = _state.value.copy(answersStatus = Answers.NONE)
            return@launch
        }
        if (_state.value.answers == null) _state.value = _state.value.copy(answersStatus = Answers.LOADING)
        try {
            // Public: no sign-in needed (sent with the sign-in when there is one, like the website).
            val answers = c.openBanners.passphrases(id)
            _state.value = _state.value.copy(answers = answers, answersStatus = Answers.LOADED)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            _state.value = _state.value.copy(answersStatus = if (_state.value.answers != null) Answers.LOADED else Answers.ERROR)
        }
    }

    /** The answers once loaded (or failed), or null after [timeoutMs]. */
    suspend fun awaitAnswers(timeoutMs: Long): State? = withTimeoutOrNull(timeoutMs) { state.first { !it.answersPending } }
}

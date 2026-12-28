package org.openbanners.app.ui.detail

import androidx.lifecycle.ViewModel
import org.openbanners.app.data.friendlyError
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.openbanners.app.AppContainer
import org.openbanners.app.data.AnswerInput
import org.openbanners.app.data.ApiException
import org.openbanners.app.data.BannerDetail
import org.openbanners.app.data.BannerFacts
import org.openbanners.app.data.BannerSummary
import org.openbanners.app.data.ListType
import org.openbanners.app.data.PassphraseBodies
import org.openbanners.app.data.PassphraseListing
import org.openbanners.app.data.authorAction
import org.openbanners.app.data.confirmAnswers
import org.openbanners.app.data.unconfirmAnswers
import org.openbanners.app.data.saveUserSettings
import org.openbanners.app.data.submitAnswers
import org.openbanners.app.data.userSettings
import org.openbanners.app.data.withdrawAnswers
import org.openbanners.app.i18n.t

/** /banner/{id}?markDone=1 (the Overlay's "Close and mark as done"): idle | working | needs-auth | done | error. */
enum class MarkDone { IDLE, WORKING, NEEDS_AUTH, DONE, ERROR }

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
    val passphraseBusy: Boolean = false,
    /** Ids just filled in as mission numbers (Undo). */
    val filledIds: List<Long>? = null,
    /** The saved note; null until it's loaded (no editing then, or Save would replace a note we haven't seen). */
    val note: String? = null,
    /** Loading the note failed: the card offers Try again instead of editing. */
    val noteFailed: Boolean = false,
    /** The text being edited, kept here so it survives switching tabs; null when not editing. */
    val noteDraft: String? = null,
    val noteSaving: Boolean = false,
    val message: String? = null,
    /** The after-Done prompt that's open: FILL (mission numbers?) or CONFIRM (were these correct?); null when closed. */
    val donePrompt: BannerFacts.DonePromptKind? = null,
    /** CONFIRM answered Yes: the prompt shows "Thanks!" with Undo. */
    val answersConfirmed: Boolean = false,
    val donePromptError: String? = null,
    /** Error of the author's "Verify these answers as the author" (or its Undo) on the passphrase card. */
    val verifyError: String? = null,
    val markDone: MarkDone = MarkDone.IDLE,
)

class BannerDetailViewModel(private val c: AppContainer, private val id: String, markDoneLink: Boolean = false) : ViewModel() {
    private val _state = MutableStateFlow(DetailState(markDone = if (markDoneLink) MarkDone.WORKING else MarkDone.IDLE))
    val state: StateFlow<DetailState> = _state

    init {
        viewModelScope.launch {
            val cached = c.repo.cachedDetail(id)
            val summary = cached?.toSummary() ?: c.repo.cachedSummary(id)
            _state.value = _state.value.copy(summary = summary, detail = cached, fromCache = cached != null, loading = cached == null)
            load(refresh = false)
        }
        viewModelScope.launch { c.repo.listTypeOf(id).collectLatest { lt -> _state.value = _state.value.copy(listType = lt) } }
        viewModelScope.launch {
            // A sign-in finishes a pending "mark as done", and reloads answers/notes with the account.
            c.auth.state.map { it.signedIn }.distinctUntilChanged().collect { signedIn ->
                if (_state.value.markDone == MarkDone.WORKING || _state.value.markDone == MarkDone.NEEDS_AUTH) runMarkDone()
                if (signedIn) _state.value.detail?.let { loadExtras(it, force = true) }
            }
        }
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
                error = if (_state.value.detail == null) (friendlyError(e, t("Couldn't load this banner."))) else null,
                message = if (_state.value.detail != null) t("Offline: showing the saved copy.") else null,
            )
            _state.value.detail?.let { loadExtras(it) }
        }
    }

    private suspend fun loadExtras(detail: BannerDetail, force: Boolean = false) {
        val signedIn = c.auth.state.value.signedIn
        if (BannerFacts.hasAnyPassphraseStep(detail.orderedMissions)) {
            try {
                // Fetch first, then copy the state as it is now: copying before the request would write back an older
                // state (e.g. the To do / Done mark that arrived meanwhile) once the answer comes in.
                val listing = c.openBanners.passphrases(id)
                _state.value = _state.value.copy(passphrases = listing, passphraseError = null)
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                _state.value = _state.value.copy(passphraseError = friendlyError(e))
            }
        }
        if (signedIn && (_state.value.note == null || force)) loadNote()
    }

    private suspend fun loadNote() {
        _state.value = _state.value.copy(noteFailed = false)
        try {
            val loaded = c.openBanners.note(id).note?.text ?: ""
            _state.value = _state.value.copy(note = loaded, noteFailed = false)
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            _state.value = _state.value.copy(noteFailed = _state.value.note == null)
        }
    }

    fun retryNote() = viewModelScope.launch { loadNote() }

    /** Starts editing; only once the saved note is known. */
    fun editNote() {
        val note = _state.value.note ?: return
        if (_state.value.noteDraft == null) _state.value = _state.value.copy(noteDraft = note)
    }

    fun setNoteDraft(text: String) { if (_state.value.noteDraft != null && text.length <= 10000) _state.value = _state.value.copy(noteDraft = text) }

    fun cancelNote() { _state.value = _state.value.copy(noteDraft = null) }

    private fun runMarkDone() {
        if (!c.auth.state.value.signedIn) { _state.value = _state.value.copy(markDone = MarkDone.NEEDS_AUTH); return }
        _state.value = _state.value.copy(markDone = MarkDone.WORKING)
        viewModelScope.launch {
            try {
                if (_state.value.listType != ListType.DONE) c.repo.setListType(id, ListType.DONE)
                _state.value = _state.value.copy(markDone = MarkDone.DONE, message = t("Marked as done."))
                maybeAskAfterDone()
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                _state.value = _state.value.copy(markDone = MarkDone.ERROR)
            }
        }
    }

    fun retryMarkDone() = runMarkDone()
    fun cancelMarkDone() { _state.value = _state.value.copy(markDone = MarkDone.IDLE) }

    fun setList(target: ListType) {
        val current = _state.value.listType
        val next = if (current == target) ListType.NONE else target
        _state.value = _state.value.copy(listBusy = true)
        viewModelScope.launch {
            try {
                c.repo.setListType(id, next)
                _state.value = _state.value.copy(listBusy = false, message = when (next) {
                    ListType.TODO -> t("Added to To do")
                    ListType.DONE -> t("Marked as done.")
                    ListType.HIDDEN -> t("Hidden from lists")
                    ListType.NONE -> t("Removed from your lists")
                })
                if (next == ListType.DONE) maybeAskAfterDone()
            } catch (e: Exception) {
                _state.value = _state.value.copy(listBusy = false, message = friendlyError(e, t("Couldn't change the list.")))
            }
        }
    }

    /**
     * PassphraseDonePrompt, right after Done: with live answers known, "Were these passphrases correct?" (not when you
     * already confirmed them); with none known and some missing, whether they were the mission numbers.
     */
    private suspend fun maybeAskAfterDone() {
        val s = _state.value
        val d = s.detail ?: return
        val pass = s.passphrases ?: return
        if (BannerFacts.donePromptKind(d.orderedMissions, pass) == null) return
        val ask = runCatching { c.openBanners.userSettings().askAfterDone }.getOrDefault(true)
        val kind = BannerFacts.donePromptKind(d.orderedMissions, _state.value.passphrases, ask) ?: return
        _state.value = _state.value.copy(donePrompt = kind, answersConfirmed = false, donePromptError = null)
    }

    fun closeDonePrompt() { _state.value = _state.value.copy(donePrompt = null, answersConfirmed = false, donePromptError = null) }

    fun neverAskAfterDone() {
        closeDonePrompt()
        viewModelScope.launch { runCatching { c.openBanners.saveUserSettings(askAfterDone = false) } }
    }

    private fun setConfirmError(fromPrompt: Boolean, error: String?) {
        _state.value = if (fromPrompt) _state.value.copy(donePromptError = error) else _state.value.copy(verifyError = error)
    }

    /**
     * "Yes, they were correct" after Done ([fromPrompt]), or the author's "Verify these answers as the author":
     * confirms exactly the answer set shown, for the whole banner (the server refuses it when they changed since).
     */
    fun confirmAnswers(fromPrompt: Boolean = true) = viewModelScope.launch {
        val answerSet = _state.value.passphrases?.confirmations?.answerSet ?: return@launch
        _state.value = _state.value.copy(passphraseBusy = true)
        setConfirmError(fromPrompt, null)
        try {
            val listing = c.openBanners.confirmAnswers(id, answerSet)
            _state.value = _state.value.copy(passphrases = listing, passphraseBusy = false, answersConfirmed = fromPrompt || _state.value.answersConfirmed)
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            val changed = (e as? ApiException)?.code == "answers_changed"
            _state.value = _state.value.copy(passphraseBusy = false)
            setConfirmError(fromPrompt, if (changed) t("The answers changed in the meantime. Have a look at them again.") else friendlyError(e))
            if (changed) runCatching { c.openBanners.passphrases(id) }.onSuccess { _state.value = _state.value.copy(passphrases = it) }
        }
    }

    /** Undo of [confirmAnswers]; after "Thanks!" it also closes the prompt. */
    fun unconfirmAnswers(fromPrompt: Boolean = true) = viewModelScope.launch {
        _state.value = _state.value.copy(passphraseBusy = true)
        setConfirmError(fromPrompt, null)
        try {
            val listing = c.openBanners.unconfirmAnswers(id)
            _state.value = _state.value.copy(passphrases = listing, passphraseBusy = false)
            if (fromPrompt) closeDonePrompt()
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            _state.value = _state.value.copy(passphraseBusy = false)
            setConfirmError(fromPrompt, friendlyError(e))
        }
    }

    /** The passphrase card's and the after-Done prompt's actions. */
    fun passphraseActions() = PassphraseActions(
        unblock = { unblock(it) },
        fillMissionNumbers = { slots, fromPrompt -> fillMissionNumbers(slots, fromPrompt) },
        takeBack = { takeBack(it) },
        approve = { approve(it) },
        deleteAnswer = { deleteAnswer(it) },
        objectTo = { objectTo(it) },
        confirmAnswers = { confirmAnswers(it) },
        unconfirmAnswers = { unconfirmAnswers(it) },
        closeDonePrompt = { closeDonePrompt() },
        clearFilled = { clearFilled() },
        neverAskAfterDone = { neverAskAfterDone() },
    )

    /** One typed answer; the mission number is sent as kind "number" (live after a moderator's look). */
    fun suggest(missionId: String, missionIndex: Int, stepIndex: Int, text: String, onDone: (isNumber: Boolean) -> Unit = {}) = viewModelScope.launch {
        val isNumber = text.trim() == (missionIndex + 1).toString()
        try {
            val (listing, _) = c.openBanners.submitAnswers(id, listOf(AnswerInput(missionId, stepIndex, if (isNumber) "number" else "text", if (isNumber) null else text.trim())))
            val author = listing.viewer?.isAuthor == true
            _state.value = _state.value.copy(passphrases = listing, message = if (isNumber) null else if (author) t("Thanks! Your answer is visible now.") else t("Thanks! Your answer is in review."))
            onDone(isNumber)
        } catch (e: Exception) {
            _state.value = _state.value.copy(message = friendlyError(e))
        }
    }

    /** "Yes, use the mission numbers" for the given waypoints. */
    fun fillMissionNumbers(slots: List<BannerFacts.Slot>, fromPrompt: Boolean = false) = viewModelScope.launch {
        if (slots.isEmpty()) return@launch
        _state.value = _state.value.copy(passphraseBusy = true)
        try {
            val (listing, ids) = c.openBanners.submitAnswers(id, slots.map { AnswerInput(it.missionId, it.stepIndex, "number") })
            _state.value = _state.value.copy(passphrases = listing, passphraseBusy = false, filledIds = ids, donePrompt = if (fromPrompt) BannerFacts.DonePromptKind.FILL else _state.value.donePrompt)
        } catch (e: Exception) {
            _state.value = _state.value.copy(passphraseBusy = false, message = friendlyError(e))
        }
    }

    /** Take back your own answers (Undo / Take back). */
    fun takeBack(ids: List<Long>) = viewModelScope.launch {
        if (ids.isEmpty()) return@launch
        _state.value = _state.value.copy(passphraseBusy = true)
        try {
            val listing = c.openBanners.withdrawAnswers(id, ids)
            _state.value = _state.value.copy(passphrases = listing, passphraseBusy = false, filledIds = null)
        } catch (e: Exception) {
            _state.value = _state.value.copy(passphraseBusy = false, message = friendlyError(e))
        }
    }

    fun clearFilled() { _state.value = _state.value.copy(filledIds = null) }

    /** Author tools: publish/delete one answer, don't publish (banner/all), allow again. */
    fun author(body: String) = viewModelScope.launch {
        try {
            val listing = c.openBanners.authorAction(id, body)
            _state.value = _state.value.copy(passphrases = listing)
        } catch (e: Exception) {
            _state.value = _state.value.copy(message = friendlyError(e))
        }
    }

    fun approve(answerId: Long) = author(PassphraseBodies.approve(answerId))
    fun deleteAnswer(answerId: Long) = author(PassphraseBodies.delete(answerId))
    fun objectTo(scope: String) = author(PassphraseBodies.objectTo(scope))
    fun unblock(scope: String) = author(PassphraseBodies.unblock(scope))

    /** Saves the draft; on failure the draft stays open so nothing typed is lost. */
    fun saveNote() = viewModelScope.launch {
        val text = _state.value.noteDraft ?: return@launch
        if (_state.value.note == null || _state.value.noteSaving) return@launch
        _state.value = _state.value.copy(noteSaving = true)
        try {
            val saved = c.openBanners.saveNote(id, text)
            _state.value = _state.value.copy(note = saved.note?.text ?: text, noteDraft = null, noteSaving = false, message = t("Note saved"))
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            _state.value = _state.value.copy(noteSaving = false, message = friendlyError(e, t("Couldn't save the note.")))
        }
    }

    fun messageShown() { _state.value = _state.value.copy(message = null) }
}

package org.openbanners.app.ui.together

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.openbanners.app.container
import org.openbanners.app.data.BannerLinks
import org.openbanners.app.data.Place
import org.openbanners.app.i18n.t
import org.openbanners.app.i18n.tn
import org.openbanners.app.together.AndroidRtc
import org.openbanners.app.together.AuthRequiredException
import org.openbanners.app.together.CatalogBanner
import org.openbanners.app.together.GroupClause
import org.openbanners.app.together.GroupComparison
import org.openbanners.app.together.GroupEvaluation
import org.openbanners.app.together.GroupParticipant
import org.openbanners.app.together.GroupResult
import org.openbanners.app.together.Js
import org.openbanners.app.together.LiveAccess
import org.openbanners.app.together.LiveCrypto
import org.openbanners.app.together.LiveDelivery
import org.openbanners.app.together.LiveEnvelope
import org.openbanners.app.together.LiveInvite
import org.openbanners.app.together.LiveJoinResponse
import org.openbanners.app.together.LivePendingJoin
import org.openbanners.app.together.LiveSnapshot
import org.openbanners.app.together.Membership
import org.openbanners.app.together.PeerMeshSession
import org.openbanners.app.together.RtcFactory

data class Feedback(val severity: String, val message: String)

data class LiveRoomState(
    val place: Place? = null,
    val placeStatus: String = "loading",
    val placeError: String? = null,
    val catalog: List<CatalogBanner> = emptyList(),
    val catalogStatus: String = "idle",
    val catalogSource: String? = null,
    val catalogCapturedAt: String? = null,
    val catalogError: String? = null,
    val membership: Membership? = null,
    val membershipStatus: String = "checking-auth",
    val membershipSource: String? = null,
    val membershipProgress: Int = 0,
    val membershipError: String? = null,
    val invite: LiveInvite? = null,
    val access: LiveAccess? = null,
    val initialPeers: List<String> = emptyList(),
    val roomStatus: String = "new",
    val roomError: String? = null,
    val peerStates: Map<String, String> = emptyMap(),
    val remoteSnapshots: Map<String, LiveSnapshot> = emptyMap(),
    val sessionReady: Boolean = false,
    val shareEnabled: Boolean = false,
    val shareWhileOffline: Boolean = false,
    val operation: String? = null,
    val feedback: Feedback? = null,
    val clauses: List<GroupClause> = emptyList(),
    val clauseSignature: String = "",
    val sortOption: String = "A-Z",
    val ascending: Boolean = true,
    val showOffline: Boolean = false,
    val visibleCount: Int = RESULT_PAGE_SIZE,
    val agentName: String? = null,
    val signedIn: Boolean = false,
) {
    companion object {
        const val RESULT_PAGE_SIZE = 24
    }
}

/** What the screen shows below the room card (derived like the website's useMemo values). */
data class LiveComparison(
    val participants: List<GroupParticipant>,
    val evaluation: GroupEvaluation?,
    val error: String?,
    val filtered: List<GroupResult>,
)

/**
 * State and actions of the live room screen: a port of BannerTogetherLivePage.jsx (create / join / rejoin,
 * the peer mesh session, sharing, offline sharing, the group comparison and its results).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class LiveRoomViewModel(
    context: Context,
    val placeId: String,
    val roomId: String?,
    private val hash: String?,
    private val rtcFactory: (Context) -> RtcFactory? = { AndroidRtc.rtcFactory(it) },
) : ViewModel() {
    private val app = context.applicationContext
    private val c = app.container
    private val services = TogetherServices.get(app)
    val state = MutableStateFlow(LiveRoomState(roomStatus = if (roomId != null) "loading" else "new"))

    private val meshDispatcher = Dispatchers.Default.limitedParallelism(1)
    private var session: PeerMeshSession? = null
    private var sessionJob: Job? = null
    private var membershipJob: Job? = null
    private var catalogJob: Job? = null
    private val highestRemoteSequences = HashMap<String, Int>()
    private var localSequence = 0
    private var lastPublishedCapturedAt: String? = null
    private var lastPublishedAgentName: String? = null
    private var pendingCreateSecrets: org.openbanners.app.together.LiveSecrets? = null
    private var active = true

    init {
        services.pendingFeedback?.let { (severity, message) ->
            services.pendingFeedback = null
            state.update { it.copy(feedback = Feedback(severity, message)) }
        }
        loadPlace()
        setupRoom()
        viewModelScope.launch {
            c.auth.state.map { it.signedIn to it.agent }.distinctUntilChanged().collect { (signedIn, agent) ->
                val wasSignedIn = state.value.signedIn
                state.update { it.copy(signedIn = signedIn, agentName = agent) }
                if (state.value.placeStatus == "ready" && (signedIn != wasSignedIn || state.value.membershipStatus == "auth-required")) loadMembership(false)
                maybeRepublish()
            }
        }
    }

    private fun setFeedback(severity: String, message: String) = state.update { it.copy(feedback = Feedback(severity, message)) }

    private fun errorMessage(e: Throwable, fallback: String) = e.message?.let { t(it) } ?: fallback

    // ---- place, catalog, membership ----

    private fun loadPlace() {
        viewModelScope.launch {
            state.update { it.copy(place = null, placeStatus = "loading", placeError = null) }
            try {
                val place = c.bannergress.place(placeId)
                if (place.id != placeId) error("Place not found.")
                state.update { it.copy(place = place, placeStatus = "ready") }
                loadCatalog(false)
                loadMembership(false)
            } catch (e: Exception) {
                state.update { it.copy(placeStatus = "error", placeError = t("This Bannergress place could not be loaded.")) }
            }
        }
    }

    fun loadCatalog(force: Boolean) {
        if (state.value.placeStatus != "ready") return
        catalogJob?.cancel()
        catalogJob = viewModelScope.launch {
            state.update {
                if (force) it.copy(catalogStatus = "refreshing", catalogSource = null, catalogCapturedAt = null, catalogError = null)
                else it.copy(catalog = emptyList(), catalogStatus = "loading", catalogSource = null, catalogCapturedAt = null, catalogError = null)
            }
            try {
                if (!force) {
                    services.cache.loadCatalog(placeId)?.let { (capturedAt, banners) ->
                        state.update { it.copy(catalog = banners, catalogSource = "cache", catalogCapturedAt = capturedAt, catalogStatus = "ready") }
                        syncClauses()
                        return@launch
                    }
                }
                val catalog = services.data.fetchCatalog(placeId) { page -> state.update { it.copy(catalog = page) } }
                val capturedAt = services.cache.saveCatalog(placeId, catalog)
                state.update { it.copy(catalog = catalog, catalogSource = "network", catalogStatus = "ready", catalogCapturedAt = capturedAt) }
                syncClauses()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                state.update { it.copy(catalog = emptyList(), catalogStatus = "error", catalogError = errorMessage(e, t("The place banner catalog could not be loaded."))) }
            }
        }
    }

    fun loadMembership(force: Boolean) {
        if (state.value.placeStatus != "ready") return
        membershipJob?.cancel()
        if (!c.auth.state.value.signedIn) {
            state.update { it.copy(membership = null, membershipStatus = "auth-required", membershipSource = null, membershipError = null) }
            syncClauses()
            return
        }
        membershipJob = viewModelScope.launch {
            state.update {
                if (force) it.copy(membershipStatus = "refreshing", membershipProgress = 0, membershipError = null)
                else it.copy(membership = null, membershipSource = null, membershipStatus = "loading", membershipProgress = 0, membershipError = null)
            }
            val account = c.auth.state.value.agent
            try {
                if (!force && account != null) {
                    services.cache.loadMembership(account, placeId)?.let { cached ->
                        state.update { it.copy(membership = cached, membershipSource = "cache", membershipStatus = "ready") }
                        syncClauses()
                        maybeRepublish()
                        return@launch
                    }
                }
                val membership = services.data.fetchMembership(placeId) { progress -> state.update { it.copy(membershipProgress = progress) } }
                state.update { it.copy(membership = membership, membershipSource = "network", membershipStatus = "ready") }
                if (account != null) services.cache.saveMembership(account, placeId, membership)
                syncClauses()
                maybeRepublish()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: AuthRequiredException) {
                state.update { it.copy(membershipStatus = "auth-required") }
            } catch (e: Exception) {
                state.update { it.copy(membershipStatus = "error", membershipError = errorMessage(e, t("The private banner lists could not be loaded."))) }
            }
        }
    }

    fun refreshLists() {
        loadMembership(true)
        loadCatalog(true)
    }

    // ---- room access ----

    private fun setupRoom() {
        state.update { it.copy(roomError = null, invite = null, peerStates = emptyMap(), remoteSnapshots = emptyMap(), shareEnabled = false, shareWhileOffline = false, sessionReady = false) }
        highestRemoteSequences.clear()
        if (roomId == null) {
            state.update { it.copy(access = null, initialPeers = emptyList(), roomStatus = "new") }
            return
        }
        val stored = try {
            services.access.loadAccess(roomId, placeId)
        } catch (e: Exception) {
            state.update { it.copy(roomStatus = "error", roomError = errorMessage(e, t("This live room link is invalid."))) }
            return
        }
        if (stored == null) {
            try {
                val invite = LiveCrypto.parseInviteHash(hash, roomId, placeId)
                state.update { it.copy(invite = invite, access = null, initialPeers = emptyList(), roomStatus = "invite") }
            } catch (e: Exception) {
                state.update {
                    it.copy(access = null, roomStatus = "error", roomError = if (!hash.isNullOrEmpty()) errorMessage(e, t("This live room invite is invalid."))
                    else t("Room access is not stored on this device. Open the invite link again."))
                }
            }
            return
        }
        services.access.clearPendingJoin(roomId)
        val fresh = services.freshJoin
        if (fresh != null && fresh.roomId == roomId && fresh.participantToken == stored.participantToken) {
            services.freshJoin = null
            state.update { it.copy(access = stored, initialPeers = fresh.peers, roomStatus = "ready") }
            startSession()
            return
        }
        state.update { it.copy(roomStatus = "reconnecting") }
        viewModelScope.launch {
            try {
                val response = services.signaling.joinRoom(roomId, LiveCrypto.hashRoomSecret(stored.roomSecret), stored.participantId, stored.participantVerifier, stored.participantToken)
                val next = services.access.saveAccess(stored.copy(participantToken = response.participantToken, expiresAt = response.expiresAt))
                state.update { it.copy(access = next, initialPeers = response.peers, roomStatus = "ready") }
                startSession()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                state.update { it.copy(roomStatus = "error", roomError = errorMessage(e, t("The live room could not be rejoined."))) }
            }
        }
    }

    private fun persistAccess(response: LiveJoinResponse, roomSecret: String, participantId: String, participantVerifier: String): LiveAccess {
        val access = services.access.saveAccess(LiveAccess(response.roomId, placeId, roomSecret, participantId, participantVerifier, response.participantToken, response.expiresAt))
        services.freshJoin = TogetherServices.FreshJoin(response.roomId, response.participantToken, response.peers)
        return access
    }

    /** "Create and copy invite": returns the new room ID (the screen then opens the room) or null. */
    fun createRoom(onCreated: (roomId: String, inviteUrl: String) -> Unit) {
        if (state.value.operation != null) return
        state.update { it.copy(operation = "create", feedback = null) }
        viewModelScope.launch {
            try {
                val secrets = pendingCreateSecrets ?: LiveCrypto.createSecrets()
                pendingCreateSecrets = secrets
                val response = services.signaling.createRoom(secrets.roomVerifier, secrets.participantId, secrets.participantVerifier)
                persistAccess(response, secrets.roomSecret, secrets.participantId, secrets.participantVerifier)
                pendingCreateSecrets = null
                val url = LiveCrypto.createInviteUrl(BannerLinks.SITE, placeId, response.roomId, secrets.roomSecret)
                onCreated(response.roomId, url)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                setFeedback("error", errorMessage(e, t("The live room could not be created.")))
            } finally {
                state.update { it.copy(operation = null) }
            }
        }
    }

    fun joinRoom() {
        val invite = state.value.invite ?: return
        if (roomId == null || state.value.operation != null) return
        state.update { it.copy(operation = "join", feedback = null) }
        viewModelScope.launch {
            try {
                val stored = services.access.loadPendingJoin(roomId, placeId)
                val matches = stored?.roomSecret == invite.roomSecret
                val identity = if (matches) stored!!.participantId to stored.participantVerifier
                else LiveCrypto.createParticipantIdentity().let { it.participantId to it.participantVerifier }
                val pending = services.access.savePendingJoin(LivePendingJoin(
                    roomId, placeId, invite.roomSecret, identity.first, identity.second,
                    if (matches) stored!!.expiresAt else Js.isoString(System.currentTimeMillis() + ROOM_MAX_AGE_MS),
                ))
                val response = services.signaling.joinRoom(roomId, LiveCrypto.hashRoomSecret(invite.roomSecret), pending.participantId, pending.participantVerifier)
                val access = persistAccess(response, invite.roomSecret, pending.participantId, pending.participantVerifier)
                services.freshJoin = null
                services.access.clearPendingJoin(roomId)
                state.update { it.copy(access = access, initialPeers = response.peers, roomStatus = "ready", feedback = Feedback("success", t("Joined. Your lists are still private."))) }
                startSession()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                setFeedback("error", errorMessage(e, t("The live room could not be joined.")))
            } finally {
                state.update { it.copy(operation = null) }
            }
        }
    }

    fun inviteUrl(): String? = state.value.access?.let { LiveCrypto.createInviteUrl(BannerLinks.SITE, placeId, it.roomId, it.roomSecret) }

    // ---- peer mesh session ----

    private fun nextSequence(): Int {
        val next = maxOf(localSequence + 1L, System.currentTimeMillis() / 1000).coerceAtMost(LiveCrypto.MAX_SEQUENCE).toInt()
        localSequence = next
        return next
    }

    private fun startSession() {
        val access = state.value.access ?: return
        val rid = roomId ?: return
        stopSession()
        val rtc = rtcFactory(app)
        if (rtc == null) {
            state.update { it.copy(roomStatus = "error", roomError = t("This browser does not support WebRTC peer connections.")) }
            return
        }
        val listener = object : PeerMeshSession.Listener {
            override fun onParticipantState(participantId: String, state: String) {
                if (participantId == access.participantId) return
                this@LiveRoomViewModel.state.update { s ->
                    val snapshots = if (state == "left" && s.remoteSnapshots[participantId]?.shareWhileOffline != true) s.remoteSnapshots - participantId else s.remoteSnapshots
                    s.copy(peerStates = s.peerStates + (participantId to state), remoteSnapshots = snapshots)
                }
                if (state == "left") synchronized(highestRemoteSequences) { highestRemoteSequences.remove(participantId) }
                syncClauses()
            }

            override suspend fun onSnapshot(participantId: String, sequence: Int, envelope: LiveEnvelope?) {
                if (participantId == access.participantId) return
                val highest = synchronized(highestRemoteSequences) { highestRemoteSequences[participantId] ?: 0 }
                if (sequence <= highest) return
                if (envelope == null) {
                    synchronized(highestRemoteSequences) { highestRemoteSequences[participantId] = sequence }
                    state.update { it.copy(remoteSnapshots = it.remoteSnapshots - participantId) }
                    syncClauses()
                    return
                }
                try {
                    val snapshot = withContext(Dispatchers.Default) {
                        LiveCrypto.decryptSnapshot(access.roomSecret, rid, placeId, participantId, sequence, envelope)
                    }
                    synchronized(highestRemoteSequences) {
                        if (sequence <= (highestRemoteSequences[participantId] ?: 0)) return
                        highestRemoteSequences[participantId] = sequence
                    }
                    state.update { it.copy(remoteSnapshots = it.remoteSnapshots + (participantId to snapshot)) }
                    syncClauses()
                } catch (e: Exception) {
                    setFeedback("error", errorMessage(e, t("A peer snapshot could not be decrypted.")))
                }
            }

            override fun onSessionState(state: String, error: Throwable?) {
                if (state != "reconnect-required" || !active) return
                this@LiveRoomViewModel.state.update { it.copy(sessionReady = false, roomStatus = "reconnecting", feedback = Feedback("info", t("The live connection expired and is rejoining privately."))) }
                viewModelScope.launch { delay(10); setupRoom() }
            }

            override fun onError(error: Throwable) {
                if (active) setFeedback("warning", errorMessage(error, t("A peer connection encountered an error.")))
            }
        }
        val mesh = try {
            PeerMeshSession(rid, access.participantId, access.participantToken, state.value.initialPeers, viewModelScope.coroutineContext.job, meshDispatcher, rtc, services.signaling, listener)
        } catch (e: Exception) {
            state.update { it.copy(roomStatus = "error", roomError = errorMessage(e, t("The peer room could not be started."))) }
            return
        }
        session = mesh
        sessionJob = viewModelScope.launch {
            try {
                mesh.start(0)
                mesh.clearPublishedSnapshot(nextSequence())
                lastPublishedCapturedAt = null
                state.update { it.copy(sessionReady = true) }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                state.update { it.copy(roomStatus = "error", roomError = errorMessage(e, t("The peer room could not be started."))) }
            }
        }
    }

    private fun stopSession() {
        val old = session ?: return
        session = null
        sessionJob?.cancel()
        state.update { it.copy(sessionReady = false) }
        CoroutineScope(Dispatchers.Default).launch { runCatching { old.close(notifyServer = false) } }
    }

    private suspend fun publishCurrent(shareWhileOffline: Boolean): LiveDelivery {
        val s = state.value
        val access = s.access ?: error("No room access.")
        val membership = s.membership ?: throw IllegalStateException(t("Authenticate before sharing your lists."))
        val sequence = nextSequence()
        val agent = s.agentName?.let { runCatching { LiveCrypto.validateAgentName(it) }.getOrNull() }
        val envelope = withContext(Dispatchers.Default) {
            LiveCrypto.encryptSnapshot(access.roomSecret, access.roomId, placeId, access.participantId, sequence, membership.capturedAt, membership.lists, agent, shareWhileOffline)
        }
        val delivery = session?.publishSnapshot(sequence, envelope) ?: error("Live room session is not running.")
        lastPublishedCapturedAt = membership.capturedAt
        lastPublishedAgentName = agent
        return delivery
    }

    fun setSharing(enabled: Boolean) {
        val s = state.value
        if (session == null || s.access == null || s.operation != null) return
        state.update { it.copy(operation = if (enabled) "share" else "withdraw", feedback = null) }
        viewModelScope.launch {
            try {
                if (enabled) {
                    val delivery = publishCurrent(state.value.shareWhileOffline)
                    state.update { it.copy(shareEnabled = true) }
                    val n = delivery.deferredCount
                    if (n > 0) setFeedback("warning", tn(
                        "Sharing is enabled. {count} peer connection is not ready yet and will receive the snapshot after connecting.",
                        "Sharing is enabled. {count} peer connections are not ready yet and will receive the snapshot after connecting.", n))
                    else setFeedback("success", t("Your lists are now shared with connected room members."))
                } else {
                    val delivery = session!!.clearPublishedSnapshot(nextSequence())
                    lastPublishedCapturedAt = null
                    state.update { it.copy(shareEnabled = false, shareWhileOffline = false) }
                    val n = delivery.deferredCount
                    if (n > 0) setFeedback("warning", tn(
                        "You stopped sharing. {count} disconnected peer will receive the withdrawal if they reconnect.",
                        "You stopped sharing. {count} disconnected peers will receive the withdrawal if they reconnect.", n))
                    else setFeedback("info", t("You stopped sharing your lists."))
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                setFeedback("error", errorMessage(e, t("Your sharing setting could not be changed.")))
            } finally {
                state.update { it.copy(operation = null) }
            }
        }
    }

    fun setOfflineSharing(enabled: Boolean) {
        val s = state.value
        if (!s.shareEnabled || session == null || s.access == null || s.membership == null || s.operation != null) return
        state.update { it.copy(operation = "offline-sharing", feedback = null) }
        viewModelScope.launch {
            try {
                val delivery = publishCurrent(enabled)
                state.update { it.copy(shareWhileOffline = enabled) }
                val n = delivery.deferredCount
                if (enabled) {
                    if (n > 0) setFeedback("warning", tn(
                        "Offline sharing is enabled. {count} peer connection is not ready to receive the retained snapshot yet.",
                        "Offline sharing is enabled. {count} peer connections are not ready to receive the retained snapshot yet.", n))
                    else setFeedback("success", t("Current room members can keep comparing your shared lists if you go offline."))
                } else {
                    setFeedback("info", t("Your shared lists will be removed from comparisons when you go offline."))
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                setFeedback("error", errorMessage(e, t("Your offline sharing setting could not be changed.")))
            } finally {
                state.update { it.copy(operation = null) }
            }
        }
    }

    /** A refreshed list (or the agent name arriving later) is shared again while sharing is on. */
    private fun maybeRepublish() {
        val s = state.value
        val membership = s.membership ?: return
        if (!s.shareEnabled || !s.sessionReady || session == null || s.access == null || s.operation != null) return
        val agent = s.agentName?.let { runCatching { LiveCrypto.validateAgentName(it) }.getOrNull() }
        if (membership.capturedAt == lastPublishedCapturedAt && agent == lastPublishedAgentName) return
        val nameOnly = membership.capturedAt == lastPublishedCapturedAt
        viewModelScope.launch {
            try {
                val delivery = publishCurrent(state.value.shareWhileOffline)
                if (nameOnly) return@launch
                val n = delivery.deferredCount
                if (n > 0) setFeedback("warning", tn(
                    "The refreshed snapshot is retained for {count} peer connection that is not ready yet.",
                    "The refreshed snapshot is retained for {count} peer connections that are not ready yet.", n))
                else setFeedback("success", t("The refreshed list snapshot is now shared."))
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                setFeedback("error", errorMessage(e, t("The refreshed list snapshot could not be shared.")))
            }
        }
    }

    fun leaveRoom(onLeft: () -> Unit) {
        val access = state.value.access ?: return
        state.update { it.copy(operation = "leave", feedback = null) }
        val old = session
        session = null
        sessionJob?.cancel()
        viewModelScope.launch {
            withContext(NonCancellable) { runCatching { old?.close(notifyServer = true) } }
            services.access.clearAccess(access.roomId)
            state.update { it.copy(access = null, operation = null, sessionReady = false) }
            onLeft()
        }
    }

    // ---- comparison ----

    fun participants(s: LiveRoomState = state.value): List<GroupParticipant> {
        val access = s.access ?: return emptyList()
        val membership = s.membership ?: return emptyList()
        if (s.catalogStatus != "ready") return emptyList()
        return listOf(GroupParticipant(access.participantId, t("You"), membership.lists)) +
            s.remoteSnapshots.filter { (id, snap) -> isSnapshotAvailable(snap, s.peerStates[id]) }
                .toSortedMap().map { (id, snap) -> GroupParticipant(id, peerLabel(id, snap), snap.lists) }
    }

    private fun syncClauses() {
        val s = state.value
        val participants = participants(s)
        val signature = participants.joinToString("|") { it.id }
        if (signature == s.clauseSignature) return
        val access = s.access
        val clauses = if (participants.size < 2 || access == null) emptyList()
        else runCatching { GroupComparison.presetClauses(GroupComparison.DEFAULT_PRESET, participants, access.participantId) }.getOrDefault(emptyList())
        state.update { it.copy(clauses = clauses, clauseSignature = signature, visibleCount = LiveRoomState.RESULT_PAGE_SIZE) }
    }

    fun setClauses(clauses: List<GroupClause>) = state.update { it.copy(clauses = clauses, visibleCount = LiveRoomState.RESULT_PAGE_SIZE) }

    fun sortBy(option: String) = state.update {
        val ascending = if (it.sortOption == option) !it.ascending else option == "A-Z"
        it.copy(sortOption = option, ascending = ascending, visibleCount = LiveRoomState.RESULT_PAGE_SIZE)
    }

    fun setShowOffline(show: Boolean) = state.update { it.copy(showOffline = show, visibleCount = LiveRoomState.RESULT_PAGE_SIZE) }
    fun showMore() = state.update { it.copy(visibleCount = it.visibleCount + LiveRoomState.RESULT_PAGE_SIZE) }
    fun dismissFeedback() = state.update { it.copy(feedback = null) }
    fun feedback(severity: String, message: String) = setFeedback(severity, message)

    fun comparison(s: LiveRoomState): LiveComparison {
        val participants = participants(s)
        val access = s.access
        if (access == null || participants.size < 2 || s.catalogStatus != "ready" || s.clauses.isEmpty()) {
            return LiveComparison(participants, null, null, emptyList())
        }
        return try {
            val evaluation = GroupComparison.evaluate(s.catalog, participants, access.participantId, s.clauses)
            LiveComparison(participants, evaluation, null, GroupComparison.sortAndFilter(evaluation.results, s.showOffline, s.sortOption, s.ascending))
        } catch (e: Exception) {
            LiveComparison(participants, null, errorMessage(e, t("This group comparison is invalid.")), emptyList())
        }
    }

    override fun onCleared() {
        active = false
        stopSession()
        super.onCleared()
    }

    companion object {
        const val ROOM_MAX_AGE_MS = 4L * 60 * 60 * 1000
        const val MAX_ROOM_PARTICIPANTS = 8

        fun isSnapshotAvailable(snapshot: LiveSnapshot?, peerState: String?) =
            snapshot != null && (peerState == "connected" || snapshot.shareWhileOffline)

        fun peerLabel(participantId: String, snapshot: LiveSnapshot?) =
            snapshot?.agentName ?: t("Participant {id}", "id" to participantId.take(4))
    }
}

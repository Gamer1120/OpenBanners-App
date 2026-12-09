package org.openbanners.app.together

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

// ---- WebRTC, as far as the mesh needs it (org.webrtc on Android, fakes in tests) ----

data class RtcConfig(val iceServers: List<String>, val iceCandidatePoolSize: Int)

/** Called from any thread. */
interface RtcPeerEvents {
    fun onIceCandidate(candidate: LiveIceCandidate)
    fun onDataChannel(channel: RtcChannel)
    fun onConnectionStateChange()
}

/** Called from any thread. text == null means a binary message of byteSize bytes. */
interface RtcChannelEvents {
    fun onOpen()
    fun onClose()
    fun onError()
    fun onMessage(text: String?, byteSize: Int)
}

interface RtcChannel {
    val label: String
    /** "connecting", "open", "closing" or "closed" (RTCDataChannel.readyState). */
    val readyState: String
    val bufferedAmount: Long
    fun send(text: String)
    fun close()
    fun setEvents(events: RtcChannelEvents?)
}

interface RtcPeer {
    /** RTCPeerConnection.connectionState: new, connecting, connected, disconnected, failed, closed. */
    val connectionState: String
    /** RTCPeerConnection.signalingState: stable, have-local-offer, have-remote-offer, ..., closed. */
    val signalingState: String
    val localDescription: LiveDescription?
    val remoteDescription: LiveDescription?
    fun createDataChannel(label: String): RtcChannel
    suspend fun createOffer(iceRestart: Boolean): LiveDescription
    suspend fun createAnswer(): LiveDescription
    suspend fun setLocalDescription(description: LiveDescription)
    suspend fun rollback()
    suspend fun setRemoteDescription(description: LiveDescription)
    suspend fun addIceCandidate(candidate: LiveIceCandidate)
    fun restartIce()
    fun close()
}

fun interface RtcFactory {
    fun create(config: RtcConfig, events: RtcPeerEvents): RtcPeer
}

data class LiveDelivery(val sentTo: List<String>, val pendingTo: List<String>, val failedTo: List<String>) {
    val deferredCount: Int get() = pendingTo.size + failedTo.size
}

/**
 * Port of BannerTogetherPeerMeshSession (website src/bannerTogetherPeerMesh.js): one WebRTC data channel to every
 * other room member (at most 7), signalled through the room's event long poll. Perfect negotiation with the lower
 * participant ID as the impolite side, ICE restarts, bounded recovery, chunked snapshot delivery and the same
 * receive-rate quarantines. All state lives on [dispatcher], which must run one coroutine at a time.
 */
class PeerMeshSession(
    roomId: String,
    participantId: String,
    participantToken: String,
    initialPeers: List<String>,
    parent: Job?,
    private val dispatcher: CoroutineDispatcher,
    private val factory: RtcFactory,
    private val signaling: LiveSignaling,
    private val listener: Listener,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    interface Listener {
        fun onParticipantState(participantId: String, state: String) {}
        /** envelope == null: the participant withdrew their snapshot. */
        suspend fun onSnapshot(participantId: String, sequence: Int, envelope: LiveEnvelope?) {}
        /** "running", "reconnect-required" or "closed". */
        fun onSessionState(state: String, error: Throwable?) {}
        fun onError(error: Throwable) {}
    }

    val roomId = LiveCrypto.validateRoomId(roomId)
    val participantId = LiveCrypto.validateParticipantId(participantId)
    private val participantToken = LiveCrypto.validateParticipantToken(participantToken)
    private val initialPeers: List<String>
    private val parentJob = parent

    init {
        if (initialPeers.size > MAX_REMOTE_PEERS) throw TogetherException("Initial live room peers must be a bounded array.")
        val normalized = initialPeers.map { LiveCrypto.validateParticipantId(it) }
        if (this.participantId in normalized || normalized.toSet().size != normalized.size) {
            throw TogetherException("Initial live room peers must be unique remote participants.")
        }
        this.initialPeers = normalized
    }

    private inner class Peer(val participantId: String) {
        lateinit var connection: RtcPeer
        var channel: RtcChannel? = null
        var makingOffer = false
        var ignoreOffer = false
        val pendingCandidates = ArrayList<LiveIceCandidate>()
        var pendingCandidateBytes = 0
        var restartAttempts = 0
        var restartJob: Job? = null
        var removed = false
        var quarantined = false
        var receiveWindowStartedAt = clock()
        var receivedFrameCount = 0
        var receivedFrameBytes = 0
        var completedMessageCount = 0
        var invalidFrameCount = 0
        var pendingSnapshotCallbacks = 0
        var snapshotQueue: Job? = null
    }

    private val peers = LinkedHashMap<String, Peer>()
    private val participantStates = LinkedHashMap<String, String>()
    private val receivedSequences = HashMap<String, Int>()
    private val deliveryRecoveryAttempts = HashMap<String, Int>()
    private val reassembler = LiveReassembler()
    private var latestPublishedMessage: LiveMessage? = null
    private var lastPublishedSequence = 0
    var running = false
        private set
    private var closing = false
    private var lifetime: Job? = null
    private lateinit var life: CoroutineScope
    private var pollJob: Job? = null
    var sessionState = "idle"
        private set

    private fun post(block: suspend () -> Unit) {
        if (!::life.isInitialized) return
        life.launch { block() }
    }

    /** Starts polling and connecting (call on any thread). */
    suspend fun start(after: Long = 0) = withContext(dispatcher) {
        if (running) return@withContext
        if (after < 0) throw TogetherException("Live room event cursor must be a non-negative integer.")
        running = true
        closing = false
        val job = SupervisorJob(parentJob)
        lifetime = job
        life = CoroutineScope(job + dispatcher)
        setSessionState("running")
        initialPeers.forEach { ensurePeer(it) }
        pollJob = life.launch { pollLoop(after) }
    }

    fun getParticipantStates(): List<Pair<String, String>> = participantStates.entries.map { it.key to it.value }.sortedBy { it.first }

    suspend fun publishSnapshot(sequence: Int, envelope: LiveEnvelope): LiveDelivery =
        publishMessage(LiveMessage(LiveMessage.SNAPSHOT, participantId, sequence, envelope))

    suspend fun clearPublishedSnapshot(sequence: Int): LiveDelivery =
        publishMessage(LiveMessage(LiveMessage.CLEARED, participantId, sequence, null))

    suspend fun publishMessage(message: LiveMessage): LiveDelivery = withContext(dispatcher) {
        if (!running || closing) throw TogetherException("Live room session is not running.")
        val normalized = LiveFraming.validateMessage(message)
        if (normalized.participantId != participantId) throw TogetherException("A live room session can publish only its own snapshot.")
        if (normalized.sequence <= lastPublishedSequence) throw TogetherException("Live room snapshot sequence must increase.")
        val frames = LiveFraming.chunk(normalized)
        lastPublishedSequence = normalized.sequence
        latestPublishedMessage = normalized
        val results = peers.entries.toList().map { (id, peer) ->
            async {
                val channel = peer.channel
                if (channel == null || channel.readyState != "open") return@async id to "pending"
                try {
                    val sent = sendFrames(channel, frames)
                    if (sent) deliveryRecoveryAttempts[id] = 0
                    id to (if (sent) "sent" else "pending")
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    recoverPeerAfterDeliveryFailure(peer, e)
                    id to "failed"
                }
            }
        }.awaitAll()
        LiveDelivery(
            results.filter { it.second == "sent" }.map { it.first },
            results.filter { it.second == "pending" }.map { it.first },
            results.filter { it.second == "failed" }.map { it.first },
        )
    }

    private suspend fun sendFrames(channel: RtcChannel, frames: List<String>): Boolean {
        if (channel.readyState != "open") return false
        for (frame in frames) {
            waitForChannelBuffer(channel)
            if (channel.readyState != "open") return false
            channel.send(frame)
        }
        return true
    }

    private suspend fun waitForChannelBuffer(channel: RtcChannel) {
        if (channel.bufferedAmount <= MAX_BUFFERED_AMOUNT) return
        withTimeoutOrNull(BUFFER_DRAIN_TIMEOUT_MS) {
            while (channel.bufferedAmount > MAX_BUFFERED_AMOUNT / 2) delay(20)
        } ?: throw TogetherException("Live room data channel stayed congested.")
    }

    private fun reportError(error: Throwable) {
        try { listener.onError(error) } catch (e: Exception) { /* a consumer callback must not stop the mesh */ }
    }

    private fun setSessionState(state: String, error: Throwable? = null) {
        if (sessionState == state && error == null) return
        sessionState = state
        try { listener.onSessionState(state, error) } catch (e: Exception) { reportError(e) }
    }

    private fun setParticipantState(id: String, state: String) {
        if (participantStates[id] == state) return
        participantStates[id] = state
        try { listener.onParticipantState(id, state) } catch (e: Exception) { reportError(e) }
    }

    private fun ensurePeer(id: String, replace: Boolean = false): Peer {
        val pid = LiveCrypto.validateParticipantId(id)
        if (pid == participantId) throw TogetherException("A live room session cannot connect to itself.")
        if (replace) removePeer(pid, "left", clearReceivedSequence = true)
        peers[pid]?.let { return it }
        if (peers.size >= MAX_REMOTE_PEERS) throw TogetherException("A live room cannot connect more than seven remote peers.")
        val peer = Peer(pid)
        peer.connection = factory.create(RTC_CONFIGURATION, object : RtcPeerEvents {
            override fun onIceCandidate(candidate: LiveIceCandidate) = post {
                if (!running || closing) return@post
                try {
                    signaling.sendIceCandidate(roomId, participantToken, pid, candidate)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    reportError(e)
                }
            }

            override fun onDataChannel(channel: RtcChannel) = post {
                if (channel.label != LiveFraming.DATA_CHANNEL_LABEL) {
                    channel.close()
                    reportError(TogetherException("An unexpected live room data channel was rejected."))
                    return@post
                }
                attachDataChannel(peer, channel)
            }

            override fun onConnectionStateChange() = post {
                val state = peer.connection.connectionState
                if (state == "failed" || state == "disconnected") {
                    setParticipantState(pid, "disconnected")
                    schedulePeerRecovery(peer, state == "failed")
                } else if (state == "connected" && peer.channel?.readyState == "open") {
                    markPeerConnected(peer)
                }
            }
        })
        peers[pid] = peer
        setParticipantState(pid, "connecting")
        return peer
    }

    private fun attachDataChannel(peer: Peer, channel: RtcChannel) {
        if (peer.quarantined) {
            channel.close()
            return
        }
        if (peer.channel != null && peer.channel !== channel) peer.channel?.close()
        peer.channel = channel
        val handleOpen: () -> Unit = {
            markPeerConnected(peer)
            latestPublishedMessage?.let { message ->
                life.launch {
                    try {
                        if (sendFrames(channel, LiveFraming.chunk(message))) deliveryRecoveryAttempts[peer.participantId] = 0
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        recoverPeerAfterDeliveryFailure(peer, e)
                    }
                }
            }
        }
        channel.setEvents(object : RtcChannelEvents {
            override fun onOpen() = post { if (peer.channel === channel) handleOpen() }
            override fun onClose() = post {
                if (!closing && peers.containsKey(peer.participantId)) {
                    setParticipantState(peer.participantId, "disconnected")
                    schedulePeerRecovery(peer, false)
                }
            }
            override fun onError() = post { reportError(TogetherException("A live room data channel failed.")) }
            override fun onMessage(text: String?, byteSize: Int) = post { handleIncomingData(peer, text, byteSize) }
        })
        if (channel.readyState == "open") handleOpen()
    }

    private fun markPeerConnected(peer: Peer) {
        if (peer.connection.connectionState != "connected" || peer.channel?.readyState != "open") return
        peer.restartJob?.cancel()
        peer.restartJob = null
        peer.restartAttempts = 0
        setParticipantState(peer.participantId, "connected")
    }

    private fun quarantinePeer(peer: Peer, message: String) {
        if (peer.quarantined) return
        peer.quarantined = true
        peer.restartJob?.cancel()
        peer.restartJob = null
        peer.channel?.close()
        peer.connection.close()
        reassembler.clearParticipant(peer.participantId)
        setParticipantState(peer.participantId, "disconnected")
        reportError(TogetherException(message))
    }

    private fun recoverPeerAfterDeliveryFailure(peer: Peer, error: Throwable) {
        reportError(error)
        if (closing || !running || peer.removed || peers[peer.participantId] !== peer) return
        val attempts = (deliveryRecoveryAttempts[peer.participantId] ?: 0) + 1
        deliveryRecoveryAttempts[peer.participantId] = attempts
        if (attempts > MAX_ICE_RESTART_ATTEMPTS) {
            quarantinePeer(peer, "A live room peer repeatedly rejected snapshot delivery.")
            return
        }
        val id = peer.participantId
        removePeer(id, "disconnected")
        val replacement = ensurePeer(id)
        if (participantId < id) life.launch { sendRecoveryOfferWithRetry(replacement) }
    }

    private fun isRetryable(error: Throwable): Boolean {
        val e = error as? TogetherException ?: return false
        val status = e.status
        return e.code == "LIVE_ROOM_NETWORK_ERROR" || status == 429 || (status != null && status >= 500)
    }

    private suspend fun sendRecoveryOfferWithRetry(peer: Peer) {
        var lastError: Throwable? = null
        for (attempt in 0 until 3) {
            if (closing || !running || peers[peer.participantId] !== peer) return
            try {
                offerPeer(peer.participantId)
                return
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (closing || !running || peers[peer.participantId] !== peer) return
                if ((e as? TogetherException)?.code == "peer_not_found") {
                    removePeerAfterSnapshots(peer.participantId)
                    return
                }
                lastError = e
                if (!isRetryable(e) || attempt == 2) break
                delay(RECONNECT_DELAY_MS)
                if (closing || !running || peers[peer.participantId] !== peer) return
            }
        }
        val error = lastError
        if (error != null && !closing && running && peers[peer.participantId] === peer) {
            reportError(error)
            running = false
            setSessionState("reconnect-required", error)
            lifetime?.cancel()
        }
    }

    private fun handleIncomingData(peer: Peer, text: String?, byteSize: Int) {
        if (peer.quarantined) return
        val now = clock()
        if (now - peer.receiveWindowStartedAt >= RECEIVE_RATE_WINDOW_MS) {
            peer.receiveWindowStartedAt = now
            peer.receivedFrameCount = 0
            peer.receivedFrameBytes = 0
            peer.completedMessageCount = 0
            peer.invalidFrameCount = 0
        }
        val frameBytes = if (text != null) Js.utf8Length(text) else MAX_RECEIVE_BYTES_PER_WINDOW + 1
        peer.receivedFrameCount += 1
        peer.receivedFrameBytes += frameBytes
        if (peer.receivedFrameCount > MAX_RECEIVE_FRAMES_PER_WINDOW || peer.receivedFrameBytes > MAX_RECEIVE_BYTES_PER_WINDOW) {
            quarantinePeer(peer, "A live room peer exceeded the data rate limit.")
            return
        }
        val message = try {
            reassembler.push(text, peer.participantId, now)
        } catch (e: Exception) {
            peer.invalidFrameCount += 1
            if (peer.invalidFrameCount >= MAX_INVALID_FRAMES_PER_WINDOW) {
                quarantinePeer(peer, "A live room peer sent too many invalid data frames.")
            } else if (peer.invalidFrameCount == 1) {
                reportError(e)
            }
            return
        } ?: return
        peer.completedMessageCount += 1
        if (peer.completedMessageCount > MAX_COMPLETE_MESSAGES_PER_WINDOW || peer.pendingSnapshotCallbacks >= MAX_PENDING_SNAPSHOT_CALLBACKS) {
            quarantinePeer(peer, "A live room peer sent snapshots faster than they could be processed.")
            return
        }
        val previous = receivedSequences[peer.participantId] ?: 0
        if (message.sequence <= previous) return
        receivedSequences[peer.participantId] = message.sequence
        peer.pendingSnapshotCallbacks += 1
        val before = peer.snapshotQueue
        peer.snapshotQueue = life.launch {
            try {
                before?.join()
                if (peers[peer.participantId] === peer && !peer.quarantined) {
                    listener.onSnapshot(message.participantId, message.sequence, if (message.type == LiveMessage.SNAPSHOT) message.envelope else null)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                reportError(e)
            } finally {
                peer.pendingSnapshotCallbacks -= 1
            }
        }
    }

    private fun schedulePeerRecovery(peer: Peer, immediate: Boolean) {
        if (closing || !running || peer.removed || peer.quarantined || participantId > peer.participantId || peer.restartJob != null) return
        if (peer.restartAttempts >= MAX_ICE_RESTART_ATTEMPTS) {
            reportError(TogetherException("The live room peer connection could not be restored."))
            return
        }
        peer.restartJob = life.launch {
            delay(if (immediate) 0 else DISCONNECTED_RECOVERY_DELAY_MS)
            peer.restartJob = null
            if (closing || !running || peers[peer.participantId] !== peer) return@launch
            val cs = peer.connection.connectionState
            if (cs != "failed" && cs != "disconnected" && peer.channel?.readyState != "closed") return@launch
            peer.restartAttempts += 1
            try {
                offerPeer(peer.participantId, iceRestart = true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                reportError(e)
            } finally {
                val state = peer.connection.connectionState
                if (peers[peer.participantId] === peer && !peer.quarantined &&
                    (state == "failed" || state == "disconnected" || peer.channel?.readyState == "closed")
                ) schedulePeerRecovery(peer, false)
            }
        }
    }

    private suspend fun offerPeer(id: String, iceRestart: Boolean = false) {
        val peer = ensurePeer(id)
        if (peer.channel == null || peer.channel?.readyState == "closed") {
            attachDataChannel(peer, peer.connection.createDataChannel(LiveFraming.DATA_CHANNEL_LABEL))
        }
        if (iceRestart) peer.connection.restartIce()
        val local = peer.connection.localDescription
        if (peer.connection.signalingState == "have-local-offer" && local?.type == "offer") {
            signaling.sendDescription(roomId, participantToken, id, local)
            return
        }
        peer.makingOffer = true
        try {
            val offer = peer.connection.createOffer(iceRestart)
            if (peer.connection.signalingState != "stable") return
            peer.connection.setLocalDescription(offer)
            signaling.sendDescription(roomId, participantToken, id, peer.connection.localDescription ?: offer)
        } finally {
            peer.makingOffer = false
        }
    }

    private suspend fun handleDescription(id: String, description: LiveDescription) {
        val peer = ensurePeer(id)
        if (peer.quarantined) return
        val offerCollision = description.type == "offer" && (peer.makingOffer || peer.connection.signalingState != "stable")
        val polite = participantId > id
        peer.ignoreOffer = !polite && offerCollision
        if (peer.ignoreOffer) return
        if (offerCollision && peer.connection.signalingState != "stable") peer.connection.rollback()
        peer.connection.setRemoteDescription(description)
        val pending = ArrayList(peer.pendingCandidates)
        peer.pendingCandidates.clear()
        peer.pendingCandidateBytes = 0
        for (candidate in pending) peer.connection.addIceCandidate(candidate)
        if (description.type == "offer") {
            val answer = peer.connection.createAnswer()
            peer.connection.setLocalDescription(answer)
            signaling.sendDescription(roomId, participantToken, id, peer.connection.localDescription ?: answer)
        }
    }

    private suspend fun handleCandidate(id: String, candidate: LiveIceCandidate) {
        val peer = ensurePeer(id)
        if (peer.quarantined || peer.ignoreOffer) return
        if (peer.connection.remoteDescription == null) {
            val bytes = Js.utf8Length(Js.stringify(candidate.toJson()))
            if (peer.pendingCandidates.size >= MAX_PENDING_ICE_CANDIDATES || peer.pendingCandidateBytes + bytes > MAX_PENDING_ICE_BYTES) {
                removePeer(id, "disconnected")
                throw TogetherException("Too many ICE candidates arrived before an offer.")
            }
            peer.pendingCandidates.add(candidate)
            peer.pendingCandidateBytes += bytes
            return
        }
        peer.connection.addIceCandidate(candidate)
    }

    private suspend fun handleEvent(event: LiveEvent) {
        when (event) {
            is LiveEvent.Presence -> {
                if (event.participantId == participantId) return
                if (event.type == "peer-left") {
                    peers[event.participantId]?.snapshotQueue?.join()
                    removePeer(event.participantId, "left")
                } else {
                    if (event.type == "peer-rejoined") peers[event.participantId]?.snapshotQueue?.join()
                    ensurePeer(event.participantId, replace = event.type == "peer-rejoined")
                    offerPeer(event.participantId)
                }
            }
            is LiveEvent.Signal -> {
                if (event.fromParticipantId == participantId) return
                if (event.description != null) handleDescription(event.fromParticipantId, event.description)
                else if (event.candidate != null) handleCandidate(event.fromParticipantId, event.candidate)
            }
        }
    }

    private suspend fun removePeerAfterSnapshots(id: String) {
        val peer = peers[id]
        if (peer == null) {
            removePeer(id, "left")
            return
        }
        peer.snapshotQueue?.join()
        if (peers[id] === peer) removePeer(id, "left")
    }

    private suspend fun reconcilePeers(ids: List<String>) {
        val active = ids.filter { it != participantId }.toSet()
        active.forEach { ensurePeer(it) }
        peers.keys.filter { it !in active }.forEach { removePeerAfterSnapshots(it) }
    }

    private suspend fun pollLoop(after: Long) {
        var cursor = after
        while (running && !closing) {
            val response = try {
                signaling.pollEvents(roomId, participantToken, cursor)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (closing || !running) return
                reportError(e)
                val status = (e as? TogetherException)?.status
                if (status == 401 || status == 403 || status == 404 || status == 409 || status == 410) {
                    running = false
                    setSessionState("reconnect-required", e)
                    return
                }
                delay(RECONNECT_DELAY_MS)
                continue
            }
            for (event in response.events) {
                handleEventWithPolicy(event)
                cursor = maxOf(cursor, event.id)
                if (!running || closing) return
            }
            cursor = response.nextEventId
            try {
                reconcilePeers(response.peers)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                reportError(e)
            }
        }
    }

    private suspend fun handleEventWithPolicy(event: LiveEvent) {
        for (attempt in 0 until 3) {
            try {
                handleEvent(event)
                return
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (closing || !running) return
                val te = e as? TogetherException
                if (te?.code == "peer_not_found") {
                    val id = when (event) {
                        is LiveEvent.Presence -> event.participantId
                        is LiveEvent.Signal -> event.fromParticipantId
                    }
                    if (id != participantId) removePeerAfterSnapshots(id)
                    return
                }
                val status = te?.status
                if (status == 401 || status == 403 || status == 410) {
                    reportError(e)
                    running = false
                    setSessionState("reconnect-required", e)
                    return
                }
                if (isRetryable(e) && attempt < 2) {
                    delay(RECONNECT_DELAY_MS)
                    continue
                }
                reportError(e)
                return
            }
        }
    }

    private fun removePeer(id: String, finalState: String = "disconnected", clearReceivedSequence: Boolean = finalState == "left") {
        peers[id]?.let { peer ->
            peer.restartJob?.cancel()
            peer.removed = true
            peer.channel?.setEvents(null)
            peer.channel?.close()
            peer.connection.close()
            peers.remove(id)
        }
        reassembler.clearParticipant(id)
        if (clearReceivedSequence) receivedSequences.remove(id)
        if (finalState == "left") deliveryRecoveryAttempts.remove(id)
        setParticipantState(id, finalState)
    }

    /** Leaves the mesh; with [notifyServer] also tells the signalling service (the website's "Leave room"). */
    suspend fun close(notifyServer: Boolean = true) {
        val wasRunning = withContext(dispatcher) {
            if (closing) return@withContext null
            val was = running
            closing = true
            running = false
            lifetime?.cancel()
            peers.keys.toList().forEach { removePeer(it, "left") }
            reassembler.clear()
            was
        } ?: return
        pollJob?.join()
        if (notifyServer && wasRunning) {
            try {
                signaling.leaveRoom(roomId, participantToken)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                reportError(e)
            }
        }
        withContext(dispatcher) { setSessionState("closed") }
    }

    companion object {
        val RTC_CONFIGURATION = RtcConfig(listOf("stun:stun.cloudflare.com:3478", "stun:stun.l.google.com:19302"), 2)
        private const val MAX_REMOTE_PEERS = 7
        private const val MAX_PENDING_ICE_CANDIDATES = 64
        private const val MAX_PENDING_ICE_BYTES = 128 * 1024
        private const val RECEIVE_RATE_WINDOW_MS = 10_000L
        private const val MAX_RECEIVE_FRAMES_PER_WINDOW = 256
        private val MAX_RECEIVE_BYTES_PER_WINDOW = 2 * LiveFraming.MAX_ENCODED_MESSAGE_LENGTH
        private const val MAX_COMPLETE_MESSAGES_PER_WINDOW = 16
        private const val MAX_INVALID_FRAMES_PER_WINDOW = 8
        private const val MAX_PENDING_SNAPSHOT_CALLBACKS = 4
        private const val MAX_BUFFERED_AMOUNT = 256 * 1024L
        private const val BUFFER_DRAIN_TIMEOUT_MS = 5000L
        const val RECONNECT_DELAY_MS = 1000L
        private const val DISCONNECTED_RECOVERY_DELAY_MS = 5000L
        private const val MAX_ICE_RESTART_ATTEMPTS = 3
    }
}

package org.openbanners.app.together

import android.content.Context
import kotlinx.coroutines.suspendCancellableCoroutine
import org.webrtc.AddIceObserver
import org.webrtc.DataChannel
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpReceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * org.webrtc (io.getstream:stream-webrtc-android, Google's libwebrtc for Android) behind the mesh's
 * [RtcFactory] interface: the same RTCPeerConnection / RTCDataChannel behaviour the website gets from the browser.
 */
object AndroidRtc {
    @Volatile private var factory: PeerConnectionFactory? = null
    @Volatile private var failure: Throwable? = null

    /** The factory, or null when WebRTC can't load on this device (e.g. no native library for its CPU). */
    fun factory(context: Context): PeerConnectionFactory? {
        factory?.let { return it }
        if (failure != null) return null
        return synchronized(this) {
            factory ?: try {
                PeerConnectionFactory.initialize(
                    PeerConnectionFactory.InitializationOptions.builder(context.applicationContext)
                        .setEnableInternalTracer(false)
                        .createInitializationOptions()
                )
                PeerConnectionFactory.builder().setOptions(PeerConnectionFactory.Options()).createPeerConnectionFactory().also { factory = it }
            } catch (t: Throwable) {
                failure = t
                null
            }
        }
    }

    fun rtcFactory(context: Context): RtcFactory? {
        val pcf = factory(context) ?: return null
        return RtcFactory { config, events -> AndroidPeer(pcf, config, events) }
    }
}

private fun SessionDescription.toLive() = LiveDescription(type.canonicalForm(), description)
private fun LiveDescription.toRtc() = SessionDescription(SessionDescription.Type.fromCanonicalForm(type), sdp)

private class AndroidChannel(val channel: DataChannel) : RtcChannel {
    @Volatile private var events: RtcChannelEvents? = null
    @Volatile private var disposed = false

    init {
        channel.registerObserver(object : DataChannel.Observer {
            override fun onBufferedAmountChange(previousAmount: Long) {}
            override fun onStateChange() {
                val e = events ?: return
                when (readyState) {
                    "open" -> e.onOpen()
                    "closed" -> e.onClose()
                }
            }
            override fun onMessage(buffer: DataChannel.Buffer) {
                val e = events ?: return
                val size = buffer.data.remaining()
                if (buffer.binary) {
                    e.onMessage(null, size)
                } else {
                    val bytes = ByteArray(size).also { buffer.data.get(it) }
                    e.onMessage(String(bytes, StandardCharsets.UTF_8), size)
                }
            }
        })
    }

    override val label: String get() = runCatching { channel.label() }.getOrDefault("")
    override val readyState: String
        get() = if (disposed) "closed" else when (runCatching { channel.state() }.getOrNull()) {
            DataChannel.State.CONNECTING -> "connecting"
            DataChannel.State.OPEN -> "open"
            DataChannel.State.CLOSING -> "closing"
            else -> "closed"
        }
    override val bufferedAmount: Long get() = if (disposed) 0 else runCatching { channel.bufferedAmount() }.getOrDefault(0)

    override fun send(text: String) {
        if (disposed) return
        channel.send(DataChannel.Buffer(ByteBuffer.wrap(text.toByteArray(StandardCharsets.UTF_8)), false))
    }

    override fun close() {
        if (!disposed) runCatching { channel.close() }
    }

    override fun setEvents(events: RtcChannelEvents?) {
        this.events = events
    }

    fun dispose() {
        if (disposed) return
        disposed = true
        runCatching { channel.unregisterObserver() }
        runCatching { channel.dispose() }
    }
}

private class AndroidPeer(factory: PeerConnectionFactory, config: RtcConfig, private val events: RtcPeerEvents) : RtcPeer {
    private val channels = ArrayList<AndroidChannel>()
    @Volatile private var closed = false
    private val connection: PeerConnection

    init {
        val rtcConfig = PeerConnection.RTCConfiguration(listOf(PeerConnection.IceServer.builder(config.iceServers).createIceServer())).apply {
            iceCandidatePoolSize = config.iceCandidatePoolSize
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_ONCE
        }
        connection = factory.createPeerConnection(rtcConfig, object : PeerConnection.Observer {
            override fun onSignalingChange(state: PeerConnection.SignalingState?) {}
            override fun onIceConnectionChange(state: PeerConnection.IceConnectionState?) {}
            override fun onConnectionChange(newState: PeerConnection.PeerConnectionState?) {
                if (!closed) events.onConnectionStateChange()
            }
            override fun onIceConnectionReceivingChange(receiving: Boolean) {}
            override fun onIceGatheringChange(state: PeerConnection.IceGatheringState?) {}
            override fun onIceCandidate(candidate: IceCandidate) {
                if (closed || candidate.sdp.isNullOrEmpty()) return
                // usernameFragment isn't exposed by org.webrtc; the website accepts null.
                events.onIceCandidate(LiveIceCandidate(candidate.sdp, candidate.sdpMid, candidate.sdpMLineIndex, null))
            }
            override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>?) {}
            override fun onAddStream(stream: MediaStream?) {}
            override fun onRemoveStream(stream: MediaStream?) {}
            override fun onDataChannel(channel: DataChannel) {
                if (closed) { runCatching { channel.close(); channel.dispose() }; return }
                val wrapped = AndroidChannel(channel)
                synchronized(channels) { channels.add(wrapped) }
                events.onDataChannel(wrapped)
            }
            override fun onRenegotiationNeeded() {}
            override fun onAddTrack(receiver: RtpReceiver?, streams: Array<out MediaStream>?) {}
        }) ?: throw TogetherException("This browser does not support WebRTC peer connections.")
    }

    override val connectionState: String
        get() = if (closed) "closed" else when (runCatching { connection.connectionState() }.getOrNull()) {
            PeerConnection.PeerConnectionState.NEW -> "new"
            PeerConnection.PeerConnectionState.CONNECTING -> "connecting"
            PeerConnection.PeerConnectionState.CONNECTED -> "connected"
            PeerConnection.PeerConnectionState.DISCONNECTED -> "disconnected"
            PeerConnection.PeerConnectionState.FAILED -> "failed"
            else -> "closed"
        }

    override val signalingState: String
        get() = if (closed) "closed" else when (runCatching { connection.signalingState() }.getOrNull()) {
            PeerConnection.SignalingState.STABLE -> "stable"
            PeerConnection.SignalingState.HAVE_LOCAL_OFFER -> "have-local-offer"
            PeerConnection.SignalingState.HAVE_LOCAL_PRANSWER -> "have-local-pranswer"
            PeerConnection.SignalingState.HAVE_REMOTE_OFFER -> "have-remote-offer"
            PeerConnection.SignalingState.HAVE_REMOTE_PRANSWER -> "have-remote-pranswer"
            else -> "closed"
        }

    override val localDescription: LiveDescription? get() = if (closed) null else connection.localDescription?.toLive()
    override val remoteDescription: LiveDescription? get() = if (closed) null else connection.remoteDescription?.toLive()

    override fun createDataChannel(label: String): RtcChannel {
        val channel = connection.createDataChannel(label, DataChannel.Init().apply { ordered = true })
            ?: throw TogetherException("A live room data channel failed.")
        return AndroidChannel(channel).also { synchronized(channels) { channels.add(it) } }
    }

    private suspend fun create(offer: Boolean, iceRestart: Boolean): LiveDescription = suspendCancellableCoroutine { cont ->
        val constraints = MediaConstraints().apply { if (iceRestart) mandatory.add(MediaConstraints.KeyValuePair("IceRestart", "true")) }
        val observer = object : SdpObserver {
            override fun onCreateSuccess(description: SessionDescription) { if (cont.isActive) cont.resume(description.toLive()) }
            override fun onSetSuccess() {}
            override fun onCreateFailure(error: String?) { if (cont.isActive) cont.resumeWithException(TogetherException(error ?: "WebRTC failed.")) }
            override fun onSetFailure(error: String?) {}
        }
        if (offer) connection.createOffer(observer, constraints) else connection.createAnswer(observer, constraints)
    }

    override suspend fun createOffer(iceRestart: Boolean) = create(true, iceRestart)
    override suspend fun createAnswer() = create(false, false)

    private suspend fun set(local: Boolean, description: SessionDescription) = suspendCancellableCoroutine<Unit> { cont ->
        val observer = object : SdpObserver {
            override fun onCreateSuccess(description: SessionDescription?) {}
            override fun onSetSuccess() { if (cont.isActive) cont.resume(Unit) }
            override fun onCreateFailure(error: String?) {}
            override fun onSetFailure(error: String?) { if (cont.isActive) cont.resumeWithException(TogetherException(error ?: "WebRTC failed.")) }
        }
        if (local) connection.setLocalDescription(observer, description) else connection.setRemoteDescription(observer, description)
    }

    override suspend fun setLocalDescription(description: LiveDescription) = set(true, description.toRtc())
    override suspend fun rollback() = set(true, SessionDescription(SessionDescription.Type.ROLLBACK, ""))
    override suspend fun setRemoteDescription(description: LiveDescription) = set(false, description.toRtc())

    override suspend fun addIceCandidate(candidate: LiveIceCandidate) {
        if (candidate.candidate.isEmpty()) return // end-of-candidates marker
        suspendCancellableCoroutine<Unit> { cont ->
            connection.addIceCandidate(IceCandidate(candidate.sdpMid ?: "0", candidate.sdpMLineIndex ?: 0, candidate.candidate), object : AddIceObserver {
                override fun onAddSuccess() { if (cont.isActive) cont.resume(Unit) }
                override fun onAddFailure(error: String?) { if (cont.isActive) cont.resumeWithException(TogetherException(error ?: "WebRTC failed.")) }
            })
        }
    }

    override fun restartIce() {
        if (!closed) connection.restartIce()
    }

    override fun close() {
        if (closed) return
        closed = true
        val toDispose = synchronized(channels) { channels.toList().also { channels.clear() } }
        toDispose.forEach { it.close() }
        runCatching { connection.close() }
        toDispose.forEach { it.dispose() }
        runCatching { connection.dispose() }
    }
}

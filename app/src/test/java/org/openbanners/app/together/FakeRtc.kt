package org.openbanners.app.together

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * An in-memory stand-in for WebRTC: offers/answers are real-looking SDP that name the fake peer, a connection is
 * "connected" once both sides have exchanged descriptions, and data channels deliver text frames in order on a
 * background thread (like the libwebrtc signalling thread).
 */
class FakeRtcNetwork {
    private val peers = ConcurrentHashMap<String, FakePeer>()
    private val ids = AtomicInteger()
    val deliveries: java.util.concurrent.ExecutorService = Executors.newSingleThreadExecutor()
    val sentFrames = AtomicInteger()

    fun factory(): RtcFactory = RtcFactory { _, events -> FakePeer("fake" + ids.incrementAndGet(), events).also { peers[it.key] = it } }

    fun sdp(key: String) = "v=0\r\no=- " + key.hashCode().toLong().let { if (it < 0) -it else it } + " 2 IN IP4 127.0.0.1\r\ns=-\r\nt=0 0\r\n" +
        "m=application 9 UDP/DTLS/SCTP webrtc-datachannel\r\na=fake:" + key + "\r\n"

    fun keyOf(description: LiveDescription) = Regex("a=fake:(\\S+)").find(description.sdp)!!.groupValues[1]

    inner class FakeChannel(override val label: String) : RtcChannel {
        @Volatile var state = "connecting"
        @Volatile var listener: RtcChannelEvents? = null
        @Volatile var other: FakeChannel? = null
        override val readyState get() = state
        override val bufferedAmount = 0L
        override fun send(text: String) {
            check(state == "open") { "channel not open" }
            sentFrames.incrementAndGet()
            val target = other ?: return
            deliveries.execute { if (target.state == "open") target.listener?.onMessage(text, text.toByteArray().size) }
        }
        override fun close() {
            if (state == "closed") return
            state = "closed"
            deliveries.execute { listener?.onClose() }
            other?.let { o -> if (o.state != "closed") { o.state = "closed"; deliveries.execute { o.listener?.onClose() } } }
        }
        override fun setEvents(events: RtcChannelEvents?) { listener = events }
        fun open() { state = "open"; deliveries.execute { listener?.onOpen() } }
    }

    inner class FakePeer(val key: String, private val events: RtcPeerEvents) : RtcPeer {
        @Volatile override var connectionState = "new"
        @Volatile override var signalingState = "stable"
        @Volatile override var localDescription: LiveDescription? = null
        @Volatile override var remoteDescription: LiveDescription? = null
        @Volatile var remoteKey: String? = null
        val channels = mutableListOf<FakeChannel>()
        @Volatile var closed = false

        override fun createDataChannel(label: String) = FakeChannel(label).also { synchronized(channels) { channels.add(it) } }
        override suspend fun createOffer(iceRestart: Boolean) = LiveDescription("offer", sdp(key))
        override suspend fun createAnswer() = LiveDescription("answer", sdp(key))

        override suspend fun setLocalDescription(description: LiveDescription) {
            localDescription = description
            signalingState = if (description.type == "offer") "have-local-offer" else "stable"
            deliveries.execute { if (!closed) events.onIceCandidate(LiveIceCandidate("candidate:1 1 udp 2122260223 192.168.1.2 54321 typ host", "0", 0, null)) }
            maybeConnect()
        }

        override suspend fun rollback() {
            localDescription = null
            signalingState = "stable"
        }

        override suspend fun setRemoteDescription(description: LiveDescription) {
            remoteDescription = description
            remoteKey = keyOf(description)
            signalingState = if (description.type == "offer") "have-remote-offer" else "stable"
            maybeConnect()
        }

        override suspend fun addIceCandidate(candidate: LiveIceCandidate) {}
        override fun restartIce() {}

        override fun close() {
            if (closed) return
            closed = true
            connectionState = "closed"
            synchronized(channels) { channels.toList() }.forEach { it.close() }
        }

        /** The answerer's side finishes the handshake: pair the offerer's channel with a new one here. */
        private fun maybeConnect() {
            if (signalingState != "stable" || localDescription == null || remoteDescription == null || connectionState == "connected") return
            val remote = peers[remoteKey] ?: return
            if (remote.remoteKey != key || remote.signalingState != "stable") return
            val offerer = if (localDescription!!.type == "offer") this else remote
            val answerer = if (offerer === this) remote else this
            val offered = synchronized(offerer.channels) { offerer.channels.lastOrNull { it.state == "connecting" } } ?: return
            val accepted = FakeChannel(offered.label).also { synchronized(answerer.channels) { answerer.channels.add(it) } }
            offered.other = accepted
            accepted.other = offered
            offerer.connectionState = "connected"
            answerer.connectionState = "connected"
            deliveries.execute {
                offerer.events.onConnectionStateChange()
                answerer.events.onConnectionStateChange()
                answerer.events.onDataChannel(accepted)
            }
            deliveries.execute { accepted.state = "open"; offered.open(); accepted.listener?.onOpen() }
        }
    }
}

package org.openbanners.app.together

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Real WebRTC on the device: two app peer meshes (org.webrtc from stream-webrtc-android) open a data channel to
 * each other and exchange an encrypted, chunked snapshot. Signalling goes through an in-memory copy of the room
 * event service (the real service is covered by the JVM tests against server/banner-together-signal.mjs).
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class AndroidRtcLoopbackTest {
    private class Room {
        private val lock = Any()
        private val events = mutableListOf<Pair<String?, LiveEvent>>()
        private val participants = linkedSetOf<String>()
        private var nextId = 0L
        val version = MutableStateFlow(0L)

        private fun append(to: String?, except: String?, make: (Long) -> LiveEvent) = synchronized(lock) {
            nextId += 1
            events.add((to ?: ("!" + (except ?: ""))) to make(nextId))
            version.value = nextId
        }

        fun join(id: String): List<String> {
            val peers = synchronized(lock) { participants.toList().also { participants.add(id) } }
            append(null, id) { LiveEvent.Presence(it, "peer-joined", id) }
            return peers
        }

        inner class Client(private val me: String) : LiveSignaling {
            private fun mine(after: Long) = synchronized(lock) {
                events.filter { (route, e) -> e.id > after && (route == me || (route!!.startsWith("!") && route != "!" + me)) }.map { it.second }
            }

            override suspend fun pollEvents(roomId: String, participantToken: String, after: Long): LivePollResponse {
                withTimeoutOrNull(2000) { version.first { mine(after).isNotEmpty() } }
                val list = mine(after)
                val peers = synchronized(lock) { participants.filter { it != me } }
                return LivePollResponse(list, maxOf(after, list.lastOrNull()?.id ?: after), Js.isoString(System.currentTimeMillis() + 3_600_000), peers)
            }

            override suspend fun sendDescription(roomId: String, participantToken: String, toParticipantId: String, description: LiveDescription) {
                LiveSignalingApi.validateDescription(description)
                append(toParticipantId, null) { LiveEvent.Signal(it, me, description, null) }
            }

            override suspend fun sendIceCandidate(roomId: String, participantToken: String, toParticipantId: String, candidate: LiveIceCandidate) {
                LiveSignalingApi.validateIceCandidate(candidate)
                append(toParticipantId, null) { LiveEvent.Signal(it, me, null, candidate) }
            }

            override suspend fun leaveRoom(roomId: String, participantToken: String) {
                synchronized(lock) { participants.remove(me) }
                append(null, me) { LiveEvent.Presence(it, "peer-left", me) }
            }
        }
    }

    private class Recorder : PeerMeshSession.Listener {
        val connected = CompletableDeferred<String>()
        var snapshot = CompletableDeferred<Pair<Int, LiveEnvelope?>>()
        override fun onParticipantState(participantId: String, state: String) { if (state == "connected") connected.complete(participantId) }
        override suspend fun onSnapshot(participantId: String, sequence: Int, envelope: LiveEnvelope?) { snapshot.complete(sequence to envelope) }
    }

    @Test fun twoRealWebRtcPeersExchangeAnEncryptedSnapshot() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val rtc = AndroidRtc.rtcFactory(context) ?: error("WebRTC did not load on this device")
        val room = Room()
        val secrets = LiveCrypto.createSecrets()
        val roomId = LiveCrypto.randomBase64Url(16)
        val guest = LiveCrypto.createParticipantIdentity()
        val job = SupervisorJob()
        val hostRec = Recorder()
        val guestRec = Recorder()
        room.join(secrets.participantId)
        val host = PeerMeshSession(roomId, secrets.participantId, LiveCrypto.randomBase64Url(32), emptyList(), job, Dispatchers.Default.limitedParallelism(1), rtc, room.Client(secrets.participantId), hostRec)
        host.start(0)
        val guestPeers = room.join(guest.participantId)
        val guestMesh = PeerMeshSession(roomId, guest.participantId, LiveCrypto.randomBase64Url(32), guestPeers, job, Dispatchers.Default.limitedParallelism(1), rtc, room.Client(guest.participantId), guestRec)
        guestMesh.start(0)

        withTimeout(30_000) {
            assertEquals(guest.participantId, hostRec.connected.await())
            assertEquals(secrets.participantId, guestRec.connected.await())
        }

        val now = System.currentTimeMillis()
        val lists = LiveLists((0 until 4000).map { "banner-" + it.toString().padStart(6, '0') }, listOf("d"), listOf("h"))
        val sequence = (now / 1000).toInt()
        val envelope = LiveCrypto.encryptSnapshot(secrets.roomSecret, roomId, "place", guest.participantId, sequence, Js.isoString(now), lists, "Guest", true, now)
        val delivery = guestMesh.publishSnapshot(sequence, envelope)
        assertEquals(listOf(secrets.participantId), delivery.sentTo)
        val (seq, received) = withTimeout(20_000) { hostRec.snapshot.await() }
        val snap = LiveCrypto.decryptSnapshot(secrets.roomSecret, roomId, "place", guest.participantId, seq, received!!)
        assertEquals(4000, snap.lists.todo.size)
        assertEquals("Guest", snap.agentName)

        hostRec.snapshot = CompletableDeferred()
        guestMesh.clearPublishedSnapshot(sequence + 1)
        assertNull(withTimeout(20_000) { hostRec.snapshot.await() }.second)

        guestMesh.close(notifyServer = true)
        host.close(notifyServer = true)
        job.cancel()
    }
}

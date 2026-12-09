package org.openbanners.app.together

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Collections

/**
 * Two app peer meshes in one JVM, signalling through the website's real signalling server (node) and talking over
 * the fake data channel: room create/join, perfect negotiation, chunked encrypted snapshots, withdrawal and leave.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PeerMeshLocalTest {
    private class Recorder : PeerMeshSession.Listener {
        val states = Collections.synchronizedList(mutableListOf<Pair<String, String>>())
        val snapshots = Collections.synchronizedList(mutableListOf<Triple<String, Int, LiveEnvelope?>>())
        val errors = Collections.synchronizedList(mutableListOf<Throwable>())
        var connected = CompletableDeferred<String>()
        var snapshot = CompletableDeferred<Triple<String, Int, LiveEnvelope?>>()
        var left = CompletableDeferred<String>()
        override fun onParticipantState(participantId: String, state: String) {
            states.add(participantId to state)
            if (state == "connected") connected.complete(participantId)
            if (state == "left") left.complete(participantId)
        }
        override suspend fun onSnapshot(participantId: String, sequence: Int, envelope: LiveEnvelope?) {
            val value = Triple(participantId, sequence, envelope)
            snapshots.add(value)
            snapshot.complete(value)
        }
        override fun onError(error: Throwable) { errors.add(error) }
    }

    @Test fun twoAppPeersShareSnapshotsThroughTheWebsiteSignalServer() = runBlocking {
        NodeInterop.assumeAvailable()
        NodeInterop.SignalServer().use { server ->
            val api = LiveSignalingApi(OkHttpClient(), server.base)
            val network = FakeRtcNetwork()
            val host = LiveCrypto.createSecrets()
            val placeId = "test-place"
            val created = api.createRoom(host.roomVerifier, host.participantId, host.participantVerifier)
            val hostRecorder = Recorder()
            val job = SupervisorJob()
            val hostMesh = PeerMeshSession(created.roomId, host.participantId, created.participantToken, created.peers, job, Dispatchers.Default.limitedParallelism(1), network.factory(), api, hostRecorder)
            hostMesh.start(0)

            val guest = LiveCrypto.createParticipantIdentity()
            val joined = api.joinRoom(created.roomId, LiveCrypto.hashRoomSecret(host.roomSecret), guest.participantId, guest.participantVerifier)
            val guestRecorder = Recorder()
            val guestMesh = PeerMeshSession(created.roomId, guest.participantId, joined.participantToken, joined.peers, job, Dispatchers.Default.limitedParallelism(1), network.factory(), api, guestRecorder)
            guestMesh.start(0)

            withTimeout(20_000) {
                assertEquals(guest.participantId, hostRecorder.connected.await())
                assertEquals(host.participantId, guestRecorder.connected.await())
            }

            // A big list: several chunks over the data channel, encrypted for the room.
            val now = System.currentTimeMillis()
            val lists = LiveLists((0 until 3000).map { "banner-" + it.toString().padStart(6, '0') }, listOf("done-1"), listOf("hidden-1"))
            val sequence = (now / 1000).toInt()
            val envelope = LiveCrypto.encryptSnapshot(host.roomSecret, created.roomId, placeId, host.participantId, sequence, Js.isoString(now), lists, "HostAgent", false, now)
            val delivery = hostMesh.publishSnapshot(sequence, envelope)
            assertEquals(listOf(guest.participantId), delivery.sentTo)
            val received = withTimeout(10_000) { guestRecorder.snapshot.await() }
            assertEquals(host.participantId, received.first)
            val snapshot = LiveCrypto.decryptSnapshot(host.roomSecret, created.roomId, placeId, host.participantId, received.second, received.third!!)
            assertEquals(lists.todo.sorted(), snapshot.lists.todo)
            assertEquals("HostAgent", snapshot.agentName)

            // Withdrawal (snapshot-cleared) arrives as envelope = null.
            guestRecorder.snapshot = CompletableDeferred()
            hostMesh.clearPublishedSnapshot(sequence + 1)
            val cleared = withTimeout(10_000) { guestRecorder.snapshot.await() }
            assertNull(cleared.third)
            assertEquals(sequence + 1, cleared.second)

            // An older sequence is ignored by the receiver (and refused by the sender).
            try { hostMesh.clearPublishedSnapshot(sequence) ; throw AssertionError("expected failure") } catch (e: TogetherException) {}

            // Leaving tells the server; the other side sees "left".
            guestMesh.close(notifyServer = true)
            assertEquals(guest.participantId, withTimeout(20_000) { hostRecorder.left.await() })
            hostMesh.close(notifyServer = true)
            job.cancel()
            network.deliveries.shutdownNow()
            assertEquals(emptyList<Throwable>(), hostRecorder.errors.filter { it !is LiveApiException })
        }
    }
}

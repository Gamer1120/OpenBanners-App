package org.openbanners.app.together

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** The signalling client against MockWebServer: exact requests (same as bannerTogetherLiveApi.js) and strict response checks. */
class LiveSignalingApiTest {
    private val server = MockWebServer().apply { start() }
    private val api = LiveSignalingApi(OkHttpClient(), server.url(LiveSignalingApi.BASE_PATH).toString())
    private val secrets = LiveCrypto.createSecrets()
    private val roomId = "ICEiIyQlJicoKSorLC0uLw"
    private val token = LiveCrypto.randomBase64Url(32)
    private val peer = LiveCrypto.randomBase64Url(16)

    @After fun stop() = server.shutdown()

    private fun json(body: String, code: Int = 200) = MockResponse().setResponseCode(code).setHeader("Content-Type", "application/json").setBody(body)
    private fun joinBody(room: String = roomId, peers: String = "[]") =
        """{"version":3,"roomId":"$room","participantToken":"$token","expiresAt":"2026-12-09T16:00:00.000Z","peers":$peers}"""

    @Test fun createSendsOnlyVerifiersSameOriginAndNoToken() = runBlocking {
        server.enqueue(json(joinBody(peers = "[\"$peer\"]"), 201))
        val response = api.createRoom(secrets.roomVerifier, secrets.participantId, secrets.participantVerifier)
        assertEquals(roomId, response.roomId)
        assertEquals(listOf(peer), response.peers)
        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals(LiveSignalingApi.BASE_PATH, request.path)
        assertEquals("same-origin", request.getHeader("Sec-Fetch-Site"))
        assertEquals("application/json", request.getHeader("Accept"))
        assertTrue(request.getHeader("Content-Type")!!.startsWith("application/json"))
        assertNull(request.getHeader("Authorization"))
        assertNull(request.getHeader("Cookie"))
        val body = request.body.readUtf8()
        assertEquals("{\"version\":3,\"roomVerifier\":\"" + secrets.roomVerifier + "\",\"participantId\":\"" + secrets.participantId + "\",\"participantVerifier\":\"" + secrets.participantVerifier + "\"}", body)
        assertTrue("room secret must never be sent", !body.contains(secrets.roomSecret))
    }

    @Test fun rejoinSendsTheOldTokenAndChecksTheRoom() = runBlocking {
        server.enqueue(json(joinBody()))
        api.joinRoom(roomId, secrets.roomVerifier, secrets.participantId, secrets.participantVerifier, token)
        val request = server.takeRequest()
        assertEquals(LiveSignalingApi.BASE_PATH + "/" + roomId + "/join", request.path)
        assertEquals("Bearer $token", request.getHeader("Authorization"))

        server.enqueue(json(joinBody(room = "AAAAAAAAAAAAAAAAAAAAAA")))
        try {
            api.joinRoom(roomId, secrets.roomVerifier, secrets.participantId, secrets.participantVerifier)
            fail()
        } catch (e: LiveApiException) {
            assertEquals("INVALID_LIVE_ROOM_RESPONSE", e.code)
            assertEquals("Live room response belongs to a different room.", e.message)
        }
        assertNull(server.takeRequest().getHeader("Authorization"))
    }

    @Test fun equalVerifiersAreRejectedBeforeAnyRequest() = runBlocking {
        try {
            api.createRoom(secrets.roomVerifier, secrets.participantId, secrets.roomVerifier)
            fail()
        } catch (e: TogetherException) {
            assertEquals("Room and participant verifiers must be independently generated.", e.message)
        }
        assertEquals(0, server.requestCount)
    }

    private val sdp = "v=0\r\no=- 1 2 IN IP4 127.0.0.1\r\ns=-\r\nt=0 0\r\nm=application 9 UDP/DTLS/SCTP webrtc-datachannel\r\n"

    @Test fun pollParsesEventsAndRejectsDisorder() = runBlocking {
        server.enqueue(json("{\"version\":3,\"events\":[{\"id\":3,\"type\":\"peer-joined\",\"participantId\":\"$peer\"},{\"id\":4,\"type\":\"signal\",\"fromParticipantId\":\"$peer\",\"description\":{\"type\":\"offer\",\"sdp\":" + Js.stringify(sdp) + "}},{\"id\":5,\"type\":\"signal\",\"fromParticipantId\":\"$peer\",\"candidate\":{\"candidate\":\"candidate:1 1 udp 2122260223 192.168.1.2 54321 typ host\",\"sdpMid\":\"0\",\"sdpMLineIndex\":0,\"usernameFragment\":null}}],\"nextEventId\":5,\"expiresAt\":\"2026-12-09T16:00:00.000Z\",\"peers\":[\"$peer\"]}"))
        val poll = api.pollEvents(roomId, token, 2)
        assertEquals(LiveSignalingApi.BASE_PATH + "/" + roomId + "/events?after=2", server.takeRequest().path)
        assertEquals(3, poll.events.size)
        assertEquals("offer", (poll.events[1] as LiveEvent.Signal).description!!.type)
        assertEquals("0", (poll.events[2] as LiveEvent.Signal).candidate!!.sdpMid)
        assertEquals(5L, poll.nextEventId)

        server.enqueue(json("{\"version\":3,\"events\":[{\"id\":3,\"type\":\"peer-left\",\"participantId\":\"$peer\"}],\"nextEventId\":3,\"expiresAt\":\"2026-12-09T16:00:00.000Z\",\"peers\":[]}"))
        try {
            api.pollEvents(roomId, token, 3)
            fail()
        } catch (e: LiveApiException) {
            assertEquals("Live room events are not strictly ordered.", e.message)
        }
    }

    @Test fun signalsHaveTheWebsiteBodies() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(204))
        server.enqueue(MockResponse().setResponseCode(204))
        server.enqueue(MockResponse().setResponseCode(204))
        api.sendDescription(roomId, token, peer, LiveDescription("answer", sdp))
        api.sendIceCandidate(roomId, token, peer, LiveIceCandidate("candidate:1 1 udp 2122260223 192.168.1.2 54321 typ host generation 0", "0", 0, null))
        api.leaveRoom(roomId, token)
        val d = server.takeRequest()
        assertEquals(LiveSignalingApi.BASE_PATH + "/" + roomId + "/signals", d.path)
        assertEquals("{\"version\":3,\"toParticipantId\":\"$peer\",\"description\":{\"type\":\"answer\",\"sdp\":" + Js.stringify(sdp) + "}}", d.body.readUtf8())
        assertEquals("{\"version\":3,\"toParticipantId\":\"$peer\",\"candidate\":{\"candidate\":\"candidate:1 1 udp 2122260223 192.168.1.2 54321 typ host generation 0\",\"sdpMid\":\"0\",\"sdpMLineIndex\":0,\"usernameFragment\":null}}", server.takeRequest().body.readUtf8())
        val leave = server.takeRequest()
        assertEquals("DELETE", leave.method)
        assertEquals(LiveSignalingApi.BASE_PATH + "/" + roomId + "/participants/me", leave.path)
    }

    @Test fun invalidSignalsAreRejectedLocally() {
        try {
            LiveSignalingApi.validateIceCandidate(LiveIceCandidate("candidate:1 1 udp 1 1.2.3.4 5 typ host\nx", null, null, null)); fail()
        } catch (_: TogetherException) {}
        try {
            LiveSignalingApi.validateDescription(LiveDescription("offer", "v=0\r\nbad line\r\n")); fail()
        } catch (_: TogetherException) {}
    }

    @Test fun mapsServiceErrors() = runBlocking {
        server.enqueue(json("{\"error\":{\"code\":\"peer_not_found\",\"message\":\"The destination participant is unavailable.\"}}", 404))
        try {
            api.sendIceCandidate(roomId, token, peer, LiveIceCandidate("", null, null, null)); fail()
        } catch (e: LiveApiException) {
            assertEquals("peer_not_found", e.code)
            assertEquals(404, e.status)
            assertEquals("The destination participant is unavailable.", e.message)
        }
        server.enqueue(MockResponse().setResponseCode(410).setBody("gone"))
        try {
            api.pollEvents(roomId, token, 0); fail()
        } catch (e: LiveApiException) {
            assertEquals("LIVE_ROOM_GONE", e.code)
            assertEquals("This live room has ended.", e.message)
        }
    }
}

/** The app's signalling client against the website's real server/banner-together-signal.mjs, run locally with node. */
class LocalSignalServerTest {
    private val sdp = "v=0\r\no=- 1 2 IN IP4 127.0.0.1\r\ns=-\r\nt=0 0\r\nm=application 9 UDP/DTLS/SCTP webrtc-datachannel\r\n"

    @Test fun twoParticipantsSignalThroughTheWebsiteServer() = runBlocking {
        NodeInterop.assumeAvailable()
        NodeInterop.SignalServer().use { server ->
            val http = OkHttpClient()
            // Without browser same-origin metadata the server refuses the request; the app sends Sec-Fetch-Site.
            val bare = http.newCall(Request.Builder().url(server.base).post("{}".toRequestBody()).build()).execute()
            assertEquals(403, bare.code)
            bare.close()

            val api = LiveSignalingApi(http, server.base)
            val host = LiveCrypto.createSecrets()
            val created = api.createRoom(host.roomVerifier, host.participantId, host.participantVerifier)
            assertTrue(created.peers.isEmpty())

            val guest = LiveCrypto.createParticipantIdentity()
            val joined = api.joinRoom(created.roomId, LiveCrypto.hashRoomSecret(host.roomSecret), guest.participantId, guest.participantVerifier)
            assertEquals(listOf(host.participantId), joined.peers)

            // A wrong room secret looks like a missing room.
            try {
                api.joinRoom(created.roomId, LiveCrypto.hashRoomSecret(LiveCrypto.randomBase64Url(32)), guest.participantId, guest.participantVerifier); fail()
            } catch (e: LiveApiException) {
                assertEquals(404, e.status)
                assertEquals("room_not_found", e.code)
            }

            val hostPoll = api.pollEvents(created.roomId, created.participantToken, 0)
            assertEquals(listOf(LiveEvent.Presence(1, "peer-joined", guest.participantId)), hostPoll.events)
            assertEquals(listOf(guest.participantId), hostPoll.peers)

            api.sendDescription(created.roomId, created.participantToken, guest.participantId, LiveDescription("offer", sdp))
            api.sendIceCandidate(created.roomId, created.participantToken, guest.participantId, LiveIceCandidate("candidate:1 1 udp 2122260223 192.168.1.2 54321 typ host", "0", 0, null))
            val guestPoll = api.pollEvents(created.roomId, joined.participantToken, 0)
            val signals = guestPoll.events.filterIsInstance<LiveEvent.Signal>()
            assertEquals(2, signals.size)
            assertEquals(sdp, signals[0].description!!.sdp)
            assertEquals(host.participantId, signals[0].fromParticipantId)
            assertEquals("candidate:1 1 udp 2122260223 192.168.1.2 54321 typ host", signals[1].candidate!!.candidate)

            try {
                api.sendDescription(created.roomId, created.participantToken, LiveCrypto.randomBase64Url(16), LiveDescription("offer", sdp)); fail()
            } catch (e: LiveApiException) {
                assertEquals("peer_not_found", e.code)
            }

            api.leaveRoom(created.roomId, joined.participantToken)
            val afterLeave = api.pollEvents(created.roomId, created.participantToken, hostPoll.nextEventId)
            assertEquals("peer-left", (afterLeave.events.single() as LiveEvent.Presence).type)
            assertTrue(afterLeave.peers.isEmpty())

            // The creator gets back in with the same identity (website create-retry).
            val again = api.createRoom(host.roomVerifier, host.participantId, host.participantVerifier)
            assertEquals(created.roomId, again.roomId)
        }
    }
}

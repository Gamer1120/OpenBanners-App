package org.openbanners.app.together

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * Vectors made by the WEBSITE's own JavaScript (tools/together-interop/interop.mjs vectors, run with node 24 on
 * the website's src/bannerTogether*.js): the app must decode them and produce the same bytes.
 */
class TogetherJsVectorsTest {
    private val v: JsonObject = Js.parse(javaClass.getResource("/together/js-vectors.json")!!.readText()).jsonObject
    private fun s(key: String) = v[key]!!.jsonPrimitive.content
    private val now = v["now"]!!.jsonPrimitive.long
    private val manyIds = (0 until 1000).map { "place-banner-number-" + it.toString().padStart(4, '0') + "-abcdef" }

    @Test fun decodesRawSnapshotInviteFromWebsite() {
        val invite = SnapshotInvites.parseHash(s("rawHash"), now)
        assertEquals(s("placeId"), invite.placeId)
        assertEquals(v["rawIds"]!!.jsonArray.map { it.jsonPrimitive.content }, invite.bannerIds)
        assertEquals(s("createdAt"), invite.createdAt)
    }

    @Test fun encodesRawSnapshotInviteByteForByte() {
        val ids = v["rawIds"]!!.jsonArray.map { it.jsonPrimitive.content }
        assertEquals(s("rawHash"), SnapshotInvites.createHash(s("placeId"), ids, s("createdAt")))
        assertEquals(s("inviteUrl"), SnapshotInvites.createUrl("https://openbanners.org", s("placeId"), ids, s("createdAt")))
    }

    @Test fun decodesGzipSnapshotInviteFromWebsite() {
        assertTrue(s("gzipHash").startsWith("#banner-together=gzip."))
        val invite = SnapshotInvites.parseHash(s("gzipHash"), now)
        assertEquals("big-place", invite.placeId)
        assertEquals(manyIds, invite.bannerIds)
    }

    @Test fun gzipInviteRoundTripsAndMatchesWebsiteBytes() {
        val hash = SnapshotInvites.createHash("big-place", manyIds, s("createdAt"))
        assertTrue(hash.startsWith("#banner-together=gzip."))
        assertEquals(manyIds, SnapshotInvites.parseHash(hash, now).bannerIds)
        // Same gzip header and zlib level as CompressionStream("gzip"); the deflate bytes themselves depend on the
        // zlib build (Node, Chrome and Java differ), so only the decoded content is compared.
        assertEquals(s("gzipHash").substring(0, 30), hash.substring(0, 30))
    }

    @Test fun roomVerifierIsTheWebsiteSha256() {
        assertEquals(s("roomVerifier"), LiveCrypto.hashRoomSecret(s("roomSecret")))
    }

    private fun envelope(key: String): LiveEnvelope = LiveCrypto.envelopeFromJson(v[key])

    @Test fun decryptsWebsiteSnapshot() {
        val snap = LiveCrypto.decryptSnapshot(s("roomSecret"), s("roomId"), s("placeId"), s("participantId"), 1765281600, envelope("envelope"), now)
        assertEquals(listOf("a-1", "b-2", "ü-3"), snap.lists.todo)
        assertEquals(listOf("d-1"), snap.lists.done)
        assertEquals(listOf("h-0", "h-1"), snap.lists.blacklist)
        assertEquals("Agënt Name", snap.agentName)
        assertTrue(snap.shareWhileOffline)
        assertEquals(s("createdAt"), snap.capturedAt)

        val legacy = LiveCrypto.decryptSnapshot(s("roomSecret"), s("roomId"), s("placeId"), s("participantId"), 7, envelope("envelopeNoAgent"), now)
        assertNull(legacy.agentName)
        assertEquals(false, legacy.shareWhileOffline)
        assertEquals(LiveLists.EMPTY, legacy.lists)
    }

    @Test fun encryptsTheSameCiphertextAsTheWebsiteForTheSameIv() {
        val js = envelope("envelope")
        val iv = Js.base64UrlDecode(js.iv, "iv")
        val lists = LiveLists(listOf("b-2", "a-1", "ü-3"), listOf("d-1"), listOf("h-1", "h-0"))
        val mine = LiveCrypto.encryptSnapshot(s("roomSecret"), s("roomId"), s("placeId"), s("participantId"), 1765281600, s("createdAt"), lists, "Agënt Name", true, now, iv)
        assertEquals(js, mine)
        val jsLegacy = envelope("envelopeNoAgent")
        val mineLegacy = LiveCrypto.encryptSnapshot(s("roomSecret"), s("roomId"), s("placeId"), s("participantId"), 7, s("createdAt"), LiveLists.EMPTY, null, false, now, Js.base64UrlDecode(jsLegacy.iv, "iv"))
        assertEquals(jsLegacy, mineLegacy)
    }

    @Test fun rejectsTamperedOrMisboundSnapshots() {
        val e = envelope("envelope")
        fun expectFail(block: () -> Unit) = try { block(); fail("expected failure") } catch (_: TogetherException) {}
        expectFail { LiveCrypto.decryptSnapshot(s("roomSecret"), s("roomId"), s("placeId"), s("participantId"), 1765281601, e, now) }
        expectFail { LiveCrypto.decryptSnapshot(s("roomSecret"), s("roomId"), "other-place", s("participantId"), 1765281600, e, now) }
        expectFail { LiveCrypto.decryptSnapshot(s("roomSecret"), s("roomId"), s("placeId"), "AAAAAAAAAAAAAAAAAAAAAA", 1765281600, e, now) }
        val flipped = e.ciphertext.replaceRange(10, 11, if (e.ciphertext[10] == 'A') "B" else "A")
        expectFail { LiveCrypto.decryptSnapshot(s("roomSecret"), s("roomId"), s("placeId"), s("participantId"), 1765281600, e.copy(ciphertext = flipped), now) }
        // Expired: more than 7 days later.
        expectFail { LiveCrypto.decryptSnapshot(s("roomSecret"), s("roomId"), s("placeId"), s("participantId"), 1765281600, e, now + 8L * 24 * 3600 * 1000) }
    }

    @Test fun liveInviteUrlMatchesWebsite() {
        assertEquals(s("liveInviteUrl"), LiveCrypto.createInviteUrl("https://openbanners.org", s("placeId"), s("roomId"), s("roomSecret")))
        assertEquals(s("liveInviteHash"), LiveCrypto.createInviteHash(s("roomSecret")))
        val parsed = LiveCrypto.parseInviteHash(s("liveInviteHash"), s("roomId"), s("placeId"))
        assertEquals(s("roomSecret"), parsed.roomSecret)
        val link = TogetherLinks.parse(s("liveInviteUrl"))!!
        assertEquals(s("placeId"), link.placeId)
        assertEquals(s("roomId"), link.roomId)
        assertEquals(s("liveInviteHash"), link.hash)
    }

    @Test fun chunksDataChannelFramesExactlyLikeTheWebsite() {
        val message = LiveMessage(LiveMessage.SNAPSHOT, s("participantId"), 1765281600, envelope("envelope"))
        assertEquals(v["frames"]!!.jsonArray.map { it.jsonPrimitive.content }, LiveFraming.chunk(message, "AAAAAAAAAAAAAAAA"))
        val cleared = LiveMessage(LiveMessage.CLEARED, s("participantId"), 10, null)
        assertEquals(v["clearedFrames"]!!.jsonArray.map { it.jsonPrimitive.content }, LiveFraming.chunk(cleared, "AQIDBAUGBwgJCgsM"))
    }

    @Test fun reassemblesWebsiteFramesOutOfOrder() {
        val frames = v["bigFrames"]!!.jsonArray.map { it.jsonPrimitive.content }
        assertTrue(frames.size > 1)
        val reassembler = LiveReassembler()
        var message: LiveMessage? = null
        frames.reversed().forEach { frame -> reassembler.push(frame, s("participantId"), now)?.let { message = it } }
        val m = message!!
        assertEquals(9, m.sequence)
        val snap = LiveCrypto.decryptSnapshot(s("roomSecret"), s("roomId"), s("placeId"), s("participantId"), 9, m.envelope!!, now)
        assertEquals(900, snap.lists.todo.size)
        // And the app chunks the same message into the same frames.
        assertEquals(frames, LiveFraming.chunk(m, "_____________-__"))
    }

    @Test fun reassemblerRejectsAnotherParticipantsMessage() {
        val frames = v["frames"]!!.jsonArray.map { it.jsonPrimitive.content }
        try {
            LiveReassembler().push(frames.single(), "AAAAAAAAAAAAAAAAAAAAAA", now)
            fail("expected failure")
        } catch (e: TogetherException) {
            assertEquals("Live room message claimed a different participant.", e.message)
        }
    }

    @Test fun groupPresetsMatchWebsite() {
        val participants = listOf(GroupParticipant("me", "You", LiveLists.EMPTY), GroupParticipant("p2", "Alice", LiveLists.EMPTY), GroupParticipant("p3", "Bob", LiveLists.EMPTY))
        v["presets"]!!.jsonArray.forEach { preset ->
            val o = preset.jsonObject
            val id = o["presetId"]!!.jsonPrimitive.content
            val expected = (o["clauses"] as JsonArray).map { c ->
                GroupClause(c.jsonObject["participantStatuses"]!!.jsonObject.mapValues { (_, list) -> list.jsonArray.map { it.jsonPrimitive.content } })
            }
            assertEquals(id, expected, GroupComparison.presetClauses(id, participants, "me"))
            assertEquals(id, GroupComparison.findPresetId(participants, "me", expected))
        }
    }
}

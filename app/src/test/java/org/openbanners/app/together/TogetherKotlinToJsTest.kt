package org.openbanners.app.together

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** App-made values (Kotlin) checked by the website's JavaScript: Kotlin → JS interop. */
class TogetherKotlinToJsTest {
    @Before fun node() = NodeInterop.assumeAvailable()

    private val now = System.currentTimeMillis()
    private val createdAt = Js.isoString(now - 60_000)

    @Test fun websiteReadsEverythingTheAppMakes() {
        val placeId = "united-states-of-america-new-york ü/"
        val smallIds = listOf("a", "b \"c\"", "日本", "emoji-😀", "tab-free\\slash")
        val manyIds = (0 until 1000).map { "banner-" + it + "-" + LiveCrypto.randomBase64Url(6) }
        val rawHash = SnapshotInvites.createHash(placeId, smallIds, createdAt)
        val gzipHash = SnapshotInvites.createHash(placeId, manyIds, createdAt)
        assertTrue(gzipHash.startsWith("#banner-together=gzip."))

        val secrets = LiveCrypto.createSecrets()
        val roomId = LiveCrypto.randomBase64Url(16)
        val lists = LiveLists(listOf("z-1", "a-2"), listOf("m-3"), listOf("é-4"))
        val sequence = (now / 1000).toInt()
        val envelope = LiveCrypto.encryptSnapshot(secrets.roomSecret, roomId, placeId, secrets.participantId, sequence, createdAt, lists, "Agent Ñame", true, now)
        val frames = LiveFraming.chunk(LiveMessage(LiveMessage.SNAPSHOT, secrets.participantId, sequence, envelope))

        val bigLists = LiveLists((0 until 2000).map { "big-banner-" + it.toString().padStart(5, '0') }, emptyList(), emptyList())
        val bigEnvelope = LiveCrypto.encryptSnapshot(secrets.roomSecret, roomId, placeId, secrets.participantId, sequence + 1, createdAt, bigLists, null, false, now)
        val bigFrames = LiveFraming.chunk(LiveMessage(LiveMessage.SNAPSHOT, secrets.participantId, sequence + 1, bigEnvelope))
        assertTrue(bigFrames.size > 2)

        val catalog = listOf(CatalogBanner("b1", "Alpha"), CatalogBanner("b2", "beta", numberOfDisabledMissions = 1), CatalogBanner("b3", "Gamma"), CatalogBanner("b4", null))
        val participants = listOf(
            GroupParticipant("me", "You", LiveLists(listOf("b1", "b2", "b4", "x9"), emptyList(), emptyList())),
            GroupParticipant("p2", "Alice", LiveLists(listOf("b1", "x9"), listOf("b2"), listOf("b3"))),
        )
        val clauses = GroupComparison.presetClauses(GroupComparison.MY_TODO_NOBODY_ELSE_HIDDEN, participants, "me") +
            GroupClause(mapOf("me" to listOf("unlisted"), "p2" to listOf("hidden")))
        val kotlinEvaluation = GroupComparison.evaluate(catalog, participants, "me", clauses)

        val input = Js.stringify(linkedMapOf(
            "now" to now,
            "inviteHashes" to listOf(rawHash, gzipHash),
            "inviteRequests" to listOf(linkedMapOf("placeId" to placeId, "bannerIds" to smallIds, "createdAt" to createdAt), linkedMapOf("placeId" to placeId, "bannerIds" to manyIds, "createdAt" to createdAt)),
            "verifiers" to listOf(secrets.roomSecret),
            "snapshots" to listOf(
                linkedMapOf("roomSecret" to secrets.roomSecret, "roomId" to roomId, "placeId" to placeId, "participantId" to secrets.participantId, "sequence" to sequence, "envelope" to envelope.toJson()),
            ),
            "liveInvites" to listOf(linkedMapOf("placeId" to placeId, "roomId" to roomId, "roomSecret" to secrets.roomSecret, "hash" to LiveCrypto.createInviteHash(secrets.roomSecret))),
            "frameSets" to listOf(
                linkedMapOf("participantId" to secrets.participantId, "frames" to frames),
                linkedMapOf("participantId" to secrets.participantId, "frames" to bigFrames.reversed()),
            ),
            "chunkRequests" to listOf(linkedMapOf("message" to LiveMessage(LiveMessage.SNAPSHOT, secrets.participantId, sequence, envelope).toJson(), "messageId" to "AAECAwQFBgcICQoL")),
            "evaluations" to listOf(linkedMapOf(
                "catalogBanners" to TogetherData.catalogToJson(catalog),
                "participants" to participants.map { linkedMapOf("id" to it.id, "label" to it.label, "lists" to it.lists.toJson()) },
                "localParticipantId" to "me",
                "clauses" to clauses.map { mapOf("participantStatuses" to it.participantStatuses) },
            )),
        ))
        val out = Js.parse(NodeInterop.run("verify", input)).jsonObject

        // Snapshot invites: the website decodes both, and encodes the same input to the same hash.
        val invites = out["invites"]!!.jsonArray.map { it.jsonObject }
        invites.forEach { assertTrue(it.toString(), it["ok"]!!.jsonPrimitive.boolean) }
        assertEquals(smallIds, invites[0]["value"]!!.jsonObject["bannerIds"]!!.jsonArray.map { it.jsonPrimitive.content })
        assertEquals(manyIds, invites[1]["value"]!!.jsonObject["bannerIds"]!!.jsonArray.map { it.jsonPrimitive.content })
        val jsHashes = out["inviteHashesFromJs"]!!.jsonArray.map { it.jsonObject["value"]!!.jsonPrimitive.content }
        assertEquals(rawHash, jsHashes[0])
        // gzip: compressed bytes depend on the zlib build; the app reads the website's and vice versa.
        assertTrue(jsHashes[1].startsWith("#banner-together=gzip."))
        assertEquals(manyIds, SnapshotInvites.parseHash(jsHashes[1], now).bannerIds)
        assertEquals(SnapshotInvites.createUrl("https://openbanners.org", placeId, smallIds, createdAt), out["inviteUrlsFromJs"]!!.jsonArray[0].jsonObject["value"]!!.jsonPrimitive.content)

        assertEquals(secrets.roomVerifier, out["verifiers"]!!.jsonArray[0].jsonObject["value"]!!.jsonPrimitive.content)

        // The website decrypts the app's snapshot.
        val snap = out["snapshots"]!!.jsonArray[0].jsonObject
        assertTrue(snap.toString(), snap["ok"]!!.jsonPrimitive.boolean)
        val value = snap["value"]!!.jsonObject
        assertEquals("Agent Ñame", value["agentName"]!!.jsonPrimitive.content)
        assertEquals(true, value["shareWhileOffline"]!!.jsonPrimitive.boolean)
        assertEquals(listOf("a-2", "z-1"), value["lists"]!!.jsonObject["todo"]!!.jsonArray.map { it.jsonPrimitive.content })

        assertEquals(LiveCrypto.createInviteUrl("https://openbanners.org", placeId, roomId, secrets.roomSecret), out["liveInviteUrls"]!!.jsonArray[0].jsonPrimitive.content)
        assertTrue(out["liveInviteParses"]!!.jsonArray[0].jsonObject["ok"]!!.jsonPrimitive.boolean)

        // The website reassembles the app's data channel frames (also out of order).
        val messages = out["messages"]!!.jsonArray.map { it.jsonObject }
        messages.forEach { assertTrue(it.toString(), it["ok"]!!.jsonPrimitive.boolean) }
        assertEquals(sequence, messages[0]["value"]!!.jsonObject["sequence"]!!.jsonPrimitive.int)
        assertEquals(sequence + 1, messages[1]["value"]!!.jsonObject["sequence"]!!.jsonPrimitive.int)
        assertEquals(
            LiveFraming.chunk(LiveMessage(LiveMessage.SNAPSHOT, secrets.participantId, sequence, envelope), "AAECAwQFBgcICQoL"),
            out["chunks"]!!.jsonArray[0].jsonArray.map { it.jsonPrimitive.content },
        )

        // Same group comparison result.
        val evaluation = out["evaluations"]!!.jsonArray[0].jsonObject
        assertTrue(evaluation.toString(), evaluation["ok"]!!.jsonPrimitive.boolean)
        val ev = evaluation["value"]!!.jsonObject
        assertEquals(kotlinEvaluation.results.map { it.id }, (ev["ids"] as JsonArray).map { it.jsonPrimitive.content })
        assertEquals(kotlinEvaluation.results.map { it.participantStatuses }, (ev["statuses"] as JsonArray).map { s -> (s as JsonObject).mapValues { it.value.jsonPrimitive.content } })
        assertEquals(kotlinEvaluation.missingCatalogCount, ev["missingCatalogCount"]!!.jsonPrimitive.int)
        assertEquals(kotlinEvaluation.missingMatchingCatalogCount, ev["missingMatchingCatalogCount"]!!.jsonPrimitive.int)
    }
}

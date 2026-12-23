package org.openbanners.app

import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.openbanners.app.data.ApiJson
import org.openbanners.app.data.BannerDetail
import org.openbanners.app.data.BannerFacts
import org.openbanners.app.data.OpenBannersApi
import org.openbanners.app.data.PassphraseAnswer
import org.openbanners.app.data.PassphraseListing
import org.openbanners.app.data.PassphraseListing.Confirmations
import org.openbanners.app.data.confirmAnswers
import org.openbanners.app.data.unconfirmAnswers
import org.openbanners.app.i18n.I18n

/** Whole-banner passphrase verification (bronze/silver/gold), website PR #58. All requests go to a mock server. */
class PassphraseLevelsTest {
    private lateinit var server: MockWebServer

    @Before fun setUp() { server = MockWebServer(); server.start(); I18n.setCatalogForTests("en", emptyMap()) }
    @After fun tearDown() { server.shutdown(); I18n.setCatalogForTests("en", emptyMap()) }

    private val detail = ApiJson.decodeFromString(BannerDetail.serializer(), """{"id":"x","numberOfMissions":2,"missions":{
        "0":{"id":"m1","steps":[{"objective":"hack","poi":{"id":"p1","type":"portal"}},{"objective":"enterPassphrase","poi":{"id":"p2","type":"portal"}}]},
        "1":{"id":"m2","steps":[{"objective":"enterPassphrase","poi":{"id":"p3","type":"portal"}}]}}}""")

    private fun live(id: Long, mission: String, index: Int, answer: String, source: String = "user") =
        PassphraseAnswer(id = id, missionId = mission, missionIndex = index, stepIndex = if (mission == "m1") 1 else 0, kind = "text", source = source, status = "live", answer = answer)

    private val set = "abcdefghijklmnopqrstuv"

    // --- level -> text ---

    @Test fun medalTextPerLevel() {
        assertEquals("Bronze: confirmed by 1 agent", BannerFacts.medalText(Confirmations(set, agents = 1, others = 1, level = "bronze")))
        assertEquals("Bronze: confirmed by 2 agents", BannerFacts.medalText(Confirmations(set, agents = 2, others = 2, level = "bronze")))
        assertEquals("Silver: confirmed by 3 agents", BannerFacts.medalText(Confirmations(set, agents = 4, others = 3, level = "silver")))
        assertEquals("Gold: confirmed by the author", BannerFacts.medalText(Confirmations(set, author = true, level = "gold")))
        assertEquals("Gold: confirmed by the author and 1 agent", BannerFacts.medalText(Confirmations(set, agents = 1, others = 1, author = true, level = "gold")))
        assertEquals("Gold: confirmed by the author and 2 agents", BannerFacts.medalText(Confirmations(set, agents = 2, others = 2, author = true, level = "gold")))
        assertEquals("No medal yet: nobody has confirmed these answers", BannerFacts.medalText(Confirmations(set, level = "none")))
        assertEquals("No medal yet: nobody has confirmed these answers", BannerFacts.medalText(null))
        // hideNone (the "Thanks!" right after confirming) drops only the no-medal text.
        assertEquals("", BannerFacts.medalText(Confirmations(set, level = "none"), hideNone = true))
        assertEquals("Bronze: confirmed by 1 agent", BannerFacts.medalText(Confirmations(set, others = 1, level = "bronze"), hideNone = true))
    }

    // --- no medal (website #59): only when answers are known, never in "Thanks!" ---

    @Test fun noMedalOnlyWithKnownAnswers() {
        val known = PassphraseListing(answers = listOf(live(1, "m1", 0, "a")), confirmations = Confirmations(set, level = "none"))
        assertEquals("No medal yet: nobody has confirmed these answers", BannerFacts.visibleMedalText(known))
        // No known answers (none at all, or only pending ones): no badge.
        assertEquals("", BannerFacts.visibleMedalText(PassphraseListing(confirmations = Confirmations(null))))
        assertEquals("", BannerFacts.visibleMedalText(PassphraseListing(answers = listOf(PassphraseAnswer(id = 4, missionId = "m2", missionIndex = 1, status = "pending", answer = "x")))))
        assertEquals("", BannerFacts.visibleMedalText(null))
        // The "Thanks!" state: nothing for none, the medal otherwise.
        assertEquals("", BannerFacts.visibleMedalText(known, hideNone = true))
        assertEquals("Bronze: confirmed by 1 agent", BannerFacts.visibleMedalText(known.copy(confirmations = Confirmations(set, others = 1, level = "bronze", mine = true)), hideNone = true))
    }

    @Test fun noMedalInDutchAndTwents() {
        I18n.setCatalogForTests("nl", I18n.parseCatalog(java.io.File("src/main/assets/i18n/nl.json").readText()))
        assertEquals("Nog geen medaille: niemand heeft deze antwoorden bevestigd", BannerFacts.medalText(Confirmations(set, level = "none")))
        assertEquals("Geen medaille: nog niemand heeft de antwoorden bevestigd.", org.openbanners.app.i18n.t("No medal: nobody has confirmed the answers yet."))
        I18n.setCatalogForTests("twd", I18n.parseCatalog(java.io.File("src/main/assets/i18n/twd.json").readText()))
        assertEquals("Nog gin medaille: gineene hef disse antwoordn bevestigd", BannerFacts.medalText(Confirmations(set, level = "none")))
    }

    @Test fun levelIsTheServersNeverRecomputed() {
        assertEquals("silver", BannerFacts.passphraseLevel(Confirmations(set, agents = 0, others = 0, level = "silver")))
        // Counts that would make bronze/gold don't matter without (or with an unknown) level.
        assertEquals("none", BannerFacts.passphraseLevel(Confirmations(set, agents = 5, others = 5, author = true, level = null)))
        assertEquals("none", BannerFacts.passphraseLevel(Confirmations(set, others = 5, level = "platinum")))
        assertEquals("\uD83E\uDD47", BannerFacts.medalEmoji("gold"))
        assertEquals("\uD83E\uDD48", BannerFacts.medalEmoji("silver"))
        assertEquals("\uD83E\uDD49", BannerFacts.medalEmoji("bronze"))
        assertEquals("\u26AA", BannerFacts.medalEmoji("none"))
    }

    @Test fun medalTextUsesOthersNotAllAgents() {
        // 2 agents confirmed, but one of them added an answer: "others" (what the level counts) is 1.
        assertEquals("Bronze: confirmed by 1 agent", BannerFacts.medalText(Confirmations(set, agents = 2, others = 1, level = "bronze")))
    }

    @Test fun medalTextInDutchAndTwents() {
        I18n.setCatalogForTests("nl", I18n.parseCatalog(java.io.File("src/main/assets/i18n/nl.json").readText()))
        assertEquals("Brons: bevestigd door 1 agent", BannerFacts.medalText(Confirmations(set, others = 1, level = "bronze")))
        assertEquals("Goud: bevestigd door de maker", BannerFacts.medalText(Confirmations(set, author = true, level = "gold")))
        I18n.setCatalogForTests("twd", I18n.parseCatalog(java.io.File("src/main/assets/i18n/twd.json").readText()))
        assertEquals("Zilver: bevestigd duur 3 agents", BannerFacts.medalText(Confirmations(set, others = 3, level = "silver")))
    }

    @Test fun everyLanguageHasTheNewTexts() {
        val keys = listOf("What do the medals mean?", "Were these passphrases correct?", "Yes, they were correct", "No, something was wrong",
            "Verify these answers as the author", "You verified these answers as the author.", "Bronze: confirmed by {count} agents",
            "Silver: confirmed by {count} agents", "Gold: confirmed by the author", "Gold: confirmed by the author and {count} agents",
            "Other agents now see that these answers were confirmed.",
            "Check the answers at the waypoints below. When they are all correct, verify them: the banner gets the gold medal.",
            "Only confirmations of the answers as they are now count. When an answer changes, the medal starts over.",
            "No medal yet: nobody has confirmed these answers", "No medal: nobody has confirmed the answers yet.")
        val files = java.io.File("src/main/assets/i18n").listFiles { f -> f.name.endsWith(".json") && f.name != "keys.json" }!!
        assertEquals(16, files.size)
        for (f in files) {
            val catalog = I18n.parseCatalog(f.readText())
            for (k in keys) assertTrue("${f.name}: $k", catalog[k] != null)
        }
    }

    // --- after-Done popup branches ---

    @Test fun donePromptBranches() {
        val missions = detail.orderedMissions
        // No answers known: the old mission-number question.
        assertEquals(BannerFacts.DonePromptKind.FILL, BannerFacts.donePromptKind(missions, PassphraseListing(confirmations = Confirmations(null))))
        // Answers known, not confirmed by you: "Were these passphrases correct?"
        val known = PassphraseListing(answers = listOf(live(1, "m1", 0, "a")), confirmations = Confirmations(set, level = "none"))
        assertEquals(BannerFacts.DonePromptKind.CONFIRM, BannerFacts.donePromptKind(missions, known))
        // You already confirmed these answers: not asked again.
        assertNull(BannerFacts.donePromptKind(missions, known.copy(confirmations = Confirmations(set, others = 1, level = "bronze", mine = true))))
        // Don't ask again, or the author asked not to publish.
        assertNull(BannerFacts.donePromptKind(missions, known, askAfterDone = false))
        assertNull(BannerFacts.donePromptKind(missions, known.copy(blocked = kotlinx.serialization.json.JsonPrimitive("banner"))))
        // An author with no answers isn't asked about mission numbers.
        assertNull(BannerFacts.donePromptKind(missions, PassphraseListing(viewer = PassphraseListing.Viewer("A", isAuthor = true))))
        // Answers not loaded: nothing.
        assertNull(BannerFacts.donePromptKind(missions, null))
    }

    @Test fun knownAnswersAreGroupedInBannerOrder() {
        val listing = PassphraseListing(answers = listOf(live(2, "m2", 1, "two"), live(1, "m1", 0, "one"), live(3, "m1", 0, "uno"),
            PassphraseAnswer(id = 4, missionId = "m2", missionIndex = 1, status = "pending", answer = "x")))
        val groups = BannerFacts.knownAnswers(listing)
        assertEquals(listOf(listOf("one", "uno"), listOf("two")), groups.map { it.answers })
        assertEquals(listOf(0, 1), groups.map { it.missionIndex })
    }

    // --- author action visibility ---

    @Test fun authorVerifyVisibility() {
        val author = PassphraseListing.Viewer("Abc", isAuthor = true)
        val mixed = PassphraseListing(viewer = author, answers = listOf(live(1, "m1", 0, "a", "author"), live(2, "m2", 1, "b")), confirmations = Confirmations(set, level = "none"))
        assertTrue(BannerFacts.showAuthorVerify(mixed))
        // Verified already: still shown (with "You verified these answers as the author." and Undo).
        assertTrue(BannerFacts.showAuthorVerify(mixed.copy(confirmations = Confirmations(set, author = true, level = "gold", mine = true))))
        // Not an author (or signed out).
        assertFalse(BannerFacts.showAuthorVerify(mixed.copy(viewer = PassphraseListing.Viewer("Xyz", isAuthor = false))))
        assertFalse(BannerFacts.showAuthorVerify(mixed.copy(viewer = null)))
        // Every answer is already the author's: gold without verifying.
        val own = mixed.copy(answers = listOf(live(1, "m1", 0, "a", "author"), live(2, "m2", 1, "b", "author")), confirmations = Confirmations(set, author = true, level = "gold"))
        assertFalse(BannerFacts.showAuthorVerify(own))
        // Nothing to verify.
        assertFalse(BannerFacts.showAuthorVerify(PassphraseListing(viewer = author, confirmations = Confirmations(null))))
    }

    // --- API (mock server only) ---

    private fun api() = OpenBannersApi(OkHttpClient(), { "tok" }, server.url("/v1").toString())

    @Test fun parsesConfirmations() {
        val listing = ApiJson.decodeFromString(PassphraseListing.serializer(),
            """{"bannerId":"b","viewer":{"agent":"Abc","isAuthor":true},"confirmations":{"answerSet":"$set","agents":3,"others":2,"author":false,"level":"bronze","mine":true},"answers":[]}""")
        val c = listing.confirmations!!
        assertEquals(set, c.answerSet); assertEquals(3, c.agents); assertEquals(2, c.others); assertEquals("bronze", c.level); assertTrue(c.mine)
        assertEquals("Bronze: confirmed by 2 agents", BannerFacts.medalText(c))
    }

    @Test fun confirmPostsTheAnswerSetAndUndoDeletes() = runTest {
        server.enqueue(MockResponse().setBody("""{"answers":[],"confirmations":{"answerSet":"$set","agents":1,"others":1,"author":false,"level":"bronze","mine":true}}"""))
        assertEquals("bronze", api().confirmAnswers("jokerface-9e4c", set).confirmations?.level)
        val post = server.takeRequest()
        assertEquals("POST", post.method)
        assertEquals("/v1/banners/jokerface-9e4c/confirmation", post.path)
        assertEquals("""{"answerSet":"$set"}""", post.body.readUtf8())
        assertEquals("Bearer tok", post.getHeader("Authorization"))

        server.enqueue(MockResponse().setBody("""{"answers":[],"confirmations":{"answerSet":"$set","agents":0,"others":0,"author":false,"level":"none","mine":false}}"""))
        assertEquals("none", api().unconfirmAnswers("jokerface-9e4c").confirmations?.level)
        val delete = server.takeRequest()
        assertEquals("DELETE", delete.method)
        assertEquals("/v1/banners/jokerface-9e4c/confirmation", delete.path)
    }

    @Test fun changedAnswersAreReported() = runTest {
        server.enqueue(MockResponse().setResponseCode(409).setBody("""{"error":"answers_changed","message":"The answers changed in the meantime. Have a look at them again."}"""))
        try { api().confirmAnswers("b", set); throw AssertionError("expected") } catch (e: org.openbanners.app.data.ApiException) {
            assertEquals(409, e.status)
            assertEquals("answers_changed", e.code)
        }
    }
}

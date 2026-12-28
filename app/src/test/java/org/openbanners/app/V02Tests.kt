package org.openbanners.app

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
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
import org.openbanners.app.data.AnswerInput
import org.openbanners.app.data.ApiException
import org.openbanners.app.data.ApiJson
import org.openbanners.app.data.AppLinks
import org.openbanners.app.data.BannerDetail
import org.openbanners.app.data.BannerFacts
import org.openbanners.app.data.BannerFilters
import org.openbanners.app.data.BannerQuery
import org.openbanners.app.data.BannerSort
import org.openbanners.app.data.BannerSummary
import org.openbanners.app.data.MapFilters
import org.openbanners.app.data.OpenBannersApi
import org.openbanners.app.data.PassphraseBodies
import org.openbanners.app.data.PassphraseListing
import org.openbanners.app.data.SettingsMerge
import org.openbanners.app.data.authorAction
import org.openbanners.app.data.blockedScope
import org.openbanners.app.data.deletePreferences
import org.openbanners.app.data.exportData
import org.openbanners.app.data.overlayLink
import org.openbanners.app.data.putPreferences
import org.openbanners.app.data.saveUserSettings
import org.openbanners.app.data.submitAnswers
import org.openbanners.app.data.suggestTranslation
import org.openbanners.app.data.withdrawAnswers
import org.openbanners.app.i18n.I18n
import org.openbanners.app.i18n.t
import org.openbanners.app.i18n.tn
import org.openbanners.app.ui.detail.ArtMath

/** v0.2: ports of the website's filters, settings sync, passphrase extras, links and i18n. */
class V02Tests {
    private fun b(id: String, missions: Int = 6, meters: Long? = 3000, listType: String? = null, disabled: Int = 0) =
        BannerSummary(id = id, numberOfMissions = missions, lengthMeters = meters, listType = listType, numberOfDisabledMissions = disabled)

    // --- bannerFilters.js ---
    @Test fun bannerFiltersLikeWebsite() {
        val list = listOf(b("a", 6, 4000), b("b", 18, 12000), b("c", 12, null), b("d", 24, 8000, "done"), b("e", 6, 1000, "blacklist"), b("f", 6, 1000, "todo"), b("g", 6, 1000, disabled = 1))
        assertEquals(listOf("a", "b", "c", "d", "f"), list.filter { BannerFilters().matches(it) }.map { it.id })
        assertEquals(listOf("a", "b", "c", "d", "f", "g"), list.filter { BannerFilters(showOffline = true).matches(it) }.map { it.id })
        assertEquals(listOf("b", "c", "d"), list.filter { BannerFilters(minMissions = 12).matches(it) }.map { it.id })
        // km: unknown length never matches a km filter; max is exclusive.
        assertEquals(listOf("a", "f"), list.filter { BannerFilters(maxKm = "5").matches(it) }.map { it.id })
        assertEquals(listOf("b", "d"), list.filter { BannerFilters(minKm = "5,5").matches(it) }.map { it.id })
        assertEquals(listOf("c"), list.filter { BannerFilters(missionsMode = "custom", customMinMissions = "7", customMaxMissions = "12").matches(it) }.map { it.id })
        assertEquals(listOf("f"), list.filter { BannerFilters(todoOnly = true).matches(it) }.map { it.id })
        assertFalse(BannerFilters(hideDone = true).matches(list[3]))
        assertTrue(BannerFilters(showHidden = true).matches(list[4]))
        assertEquals(2, BannerFilters(minMissions = 6, maxKm = "10").activeCount())
        assertEquals(0, BannerFilters(missionsMode = "custom").activeCount())
        assertTrue(BannerFilters(maxKm = "5").isPastKm(b("x", meters = 5000), ascending = true))
        assertFalse(BannerFilters(maxKm = "5").isPastKm(b("x", meters = 4999), ascending = true))
    }

    // --- mapFilters.js ---
    @Test fun mapFiltersLikeWebsite() {
        val list = listOf(b("a", 6, 4000), b("b", 18, 12000), b("d", 24, 8000, "done"), b("f", 30, 1000, "todo"))
        assertEquals(listOf("a", "b", "f"), MapFilters().apply(list).map { it.id }) // default hides Done
        assertEquals(listOf("b", "d", "f"), MapFilters(missions = "12+", status = "all").apply(list).map { it.id })
        assertEquals(listOf("f"), MapFilters(status = "todo").apply(list).map { it.id })
        assertEquals(listOf("a", "f"), MapFilters(distance = "lt5", status = "all").apply(list).map { it.id })
        assertEquals(listOf("d"), MapFilters(distance = "custom", distMin = 5.0, distMax = 10.0, status = "all").apply(list).map { it.id })
        assertEquals("all", MapFilters().forSignedIn(false).status)
        assertEquals(MapFilters(missions = "6+", status = "todo"), MapFilters.fromJson(MapFilters(missions = "6+", status = "todo").toJson()))
        assertEquals(MapFilters(), MapFilters.fromJson(buildJsonObject { put("missions", "999+"); put("status", "x") }))
        assertEquals(1, MapFilters(status = "all", distance = "custom", distMax = 3.0).activeCount())
    }

    // --- settingsSync.js mergeSettings / settlePush ---
    @Test fun mergeTakesServerWhenNotDirty() {
        val meta = SettingsMerge.Meta(synced = mutableMapOf("language" to 100L), changed = mutableMapOf("language" to 50L))
        val m = SettingsMerge.merge(mapOf("language" to JsonPrimitive("nl")), meta, mapOf("language" to SettingsMerge.Entry(JsonPrimitive("de"), 200)), 1000)
        assertEquals(JsonPrimitive("de"), m.apply["language"])
        assertTrue(m.push.isEmpty())
        assertEquals(200L, m.synced["language"])
    }

    @Test fun mergePushesLocalChangeWhenServerDidNotMove() {
        val meta = SettingsMerge.Meta(synced = mutableMapOf("viewMode" to 100L), changed = mutableMapOf("viewMode" to 150L))
        val m = SettingsMerge.merge(mapOf("viewMode" to JsonPrimitive("compact")), meta, mapOf("viewMode" to SettingsMerge.Entry(JsonPrimitive("visual"), 100)), 1000)
        assertEquals(SettingsMerge.Entry(JsonPrimitive("compact"), 150), m.push["viewMode"])
        assertTrue(m.apply.isEmpty())
    }

    @Test fun mergeConflictLastChangeWins() {
        val meta = SettingsMerge.Meta(synced = mutableMapOf("viewMode" to 100L), changed = mutableMapOf("viewMode" to 300L))
        val server = mapOf("viewMode" to SettingsMerge.Entry(JsonPrimitive("visual"), 200))
        val m = SettingsMerge.merge(mapOf("viewMode" to JsonPrimitive("compact")), meta, server, 1000)
        assertEquals(300L, m.push["viewMode"]!!.changedAt)
        val older = SettingsMerge.merge(mapOf("viewMode" to JsonPrimitive("compact")), meta.copy(changed = mutableMapOf("viewMode" to 150L)), server, 1000)
        assertEquals(JsonPrimitive("visual"), older.apply["viewMode"])
    }

    @Test fun mergeFirstSyncPushesOnlySetValues() {
        val m = SettingsMerge.merge(mapOf("language" to JsonPrimitive("fr"), "city" to null), SettingsMerge.Meta(), emptyMap(), 1000)
        assertEquals(setOf("language"), m.push.keys)
    }

    @Test fun recentPlansAreJoinedOnConflict() {
        fun plan(id: String, at: Long) = buildJsonObject { put("id", id); put("title", id); put("openedAt", at) }
        val local = JsonArray(listOf(plan("aaaaaaaaaa", 5), plan("bbbbbbbbbb", 3)))
        val server = JsonArray(listOf(plan("cccccccccc", 4), plan("aaaaaaaaaa", 1)))
        val meta = SettingsMerge.Meta(synced = mutableMapOf("recentPlans" to 10L), changed = mutableMapOf("recentPlans" to 20L))
        val m = SettingsMerge.merge(mapOf("recentPlans" to local), meta, mapOf("recentPlans" to SettingsMerge.Entry(server, 30)), 1000)
        val joined = m.apply["recentPlans"]!!.jsonArray.map { it.jsonObject["id"]!!.toString().trim('"') }
        assertEquals(listOf("aaaaaaaaaa", "cccccccccc", "bbbbbbbbbb"), joined)
        assertEquals(1000L, m.push["recentPlans"]!!.changedAt)
        // Bad ids are dropped like sanitizeRecentPlans.
        assertEquals(0, SettingsMerge.sanitizeRecentPlans(JsonArray(listOf(buildJsonObject { put("id", "x") }))).size)
    }

    @Test fun settleKeepsServerChoice() {
        val push = mapOf("language" to SettingsMerge.Entry(JsonPrimitive("nl"), 10), "viewMode" to SettingsMerge.Entry(JsonPrimitive("compact"), 10))
        val response = mapOf("language" to SettingsMerge.Entry(JsonPrimitive("nl"), 12), "viewMode" to SettingsMerge.Entry(JsonPrimitive("visual"), 50))
        val s = SettingsMerge.settle(push, response, SettingsMerge.Meta())
        assertEquals(12L, s.synced["language"])
        assertEquals(JsonPrimitive("visual"), s.apply["viewMode"])
        val body = SettingsMerge.pushBody(push, enable = true)
        assertEquals("true", body["enable"].toString())
        assertEquals(JsonPrimitive("nl"), body["settings"]!!.jsonObject["language"]!!.jsonObject["value"])
    }

    @Test fun metaRoundTrips() {
        val m = SettingsMerge.Meta(account = "acc", off = true, offset = -5, known = mutableMapOf("language" to "\"nl\""), changed = mutableMapOf("language" to 7), synced = mutableMapOf("language" to 9), lastSync = 11)
        assertEquals(m, SettingsMerge.Meta.parse(m.toJson().toString()))
        assertEquals(SettingsMerge.Meta(), SettingsMerge.Meta.parse("garbage"))
    }

    // --- passphrase helpers (Passphrases.jsx, bannerFacts.js) ---
    private val detail = ApiJson.decodeFromString(BannerDetail.serializer(), """{"id":"x","numberOfMissions":3,"missions":{
        "0":{"id":"m1","status":"published","averageDurationMilliseconds":60000,"latestUpdateStatus":"2026-11-02T10:00:00Z","author":{"name":"Abc","faction":"enlightened"},
             "steps":[{"objective":"hack","poi":{"id":"p1","type":"portal","latitude":52.0,"longitude":4.0}},{"objective":"enterPassphrase","poi":{"id":"p2","type":"portal","latitude":52.0,"longitude":4.001}}]},
        "1":{"id":"m2","status":"published","averageDurationMilliseconds":60000,"latestUpdateStatus":"2026-10-01T10:00:00Z","author":{"name":"abc","faction":"enlightened"},
             "steps":[{"objective":"enterPassphrase","poi":{"id":"p3","type":"unavailable"}}]},
        "3":{"id":"m3","status":"published","averageDurationMilliseconds":60000,"latestUpdateStatus":"2026-12-01T10:00:00Z","author":{"name":"Other","faction":"resistance"},
             "steps":[{"objective":"enterPassphrase","poi":{"id":"p4","type":"portal","latitude":52.01,"longitude":4.0}}]}}}""")

    @Test fun passphraseSlotsAndSummary() {
        val missions = detail.orderedMissions
        assertEquals(listOf(0 to listOf(1), 2 to listOf(0)), BannerFacts.passphraseMissions(missions)) // deleted portal skipped
        val listing = PassphraseListing(answers = listOf(
            org.openbanners.app.data.PassphraseAnswer(id = 1, missionId = "m1", stepIndex = 1, kind = "number", status = "live", answer = "1"),
            org.openbanners.app.data.PassphraseAnswer(id = 2, missionId = "m3", stepIndex = 0, kind = "number", status = "pending", mine = true, withdrawable = true),
        ))
        val slots = BannerFacts.slots(missions, listing)
        assertEquals(2, slots.size)
        assertTrue(slots[0].live && slots[0].missionNumber)
        assertTrue(!slots[1].live && slots[1].pending)
        assertEquals("1 of 2 answers known · it’s the mission number", BannerFacts.answerSummary(slots))
        assertEquals(listOf(2L), BannerFacts.takeBackable(listing).map { it.id })
        assertEquals(listOf(0, 1, 3), detail.missionSlots)
    }

    @Test fun bannerFactsLikeWebsite() {
        val missions = detail.orderedMissions
        assertEquals("2026-10-01", BannerFacts.lastChecked(missions, 3))
        assertNull(BannerFacts.lastChecked(missions, 4))
        assertEquals(180000L, BannerFacts.totalDurationMs(missions, 3))
        assertNull(BannerFacts.totalDurationMs(missions, 4))
        assertEquals(1112.0, BannerFacts.startToFinishMeters(missions)!!, 5.0)
        assertEquals(3 to false, BannerFacts.uniquePortals(missions))
        assertEquals(listOf("hack" to 1, "enterPassphrase" to 2), BannerFacts.actionCounts(missions))
        assertEquals(listOf("Abc", "Other"), BannerFacts.authors(missions).map { it.name })
    }

    @Test fun blockedScope() {
        assertEquals("author", ApiJson.decodeFromString(PassphraseListing.serializer(), """{"blocked":"author"}""").blockedScope)
        assertNull(ApiJson.decodeFromString(PassphraseListing.serializer(), """{"blocked":null}""").blockedScope)
    }

    @Test fun requestBodiesMatchWebsite() {
        assertEquals("""{"answers":[{"missionId":"m1","stepIndex":1,"kind":"number"},{"missionId":"m2","stepIndex":0,"kind":"text","text":"abc"}]}""",
            PassphraseBodies.answers(listOf(AnswerInput("m1", 1, "number"), AnswerInput("m2", 0, "text", "abc"))))
        assertEquals("""{"answerIds":[4,5]}""", PassphraseBodies.withdraw(listOf(4, 5)))
        assertEquals("""{"action":"object","scope":"all"}""", PassphraseBodies.objectTo("all"))
        assertEquals("""{"action":"approve","answerId":9}""", PassphraseBodies.approve(9))
    }

    // --- links ---
    @Test fun appLinksRouteLikeTheWebsite() {
        assertEquals("banner/abc-1234", AppLinks.route("https://openbanners.org/banner/abc-1234"))
        assertEquals("banner/abc-1234?markDone=1", AppLinks.route("https://openbanners.org/banner/abc-1234?markDone=1"))
        assertEquals("walk/abc-1234?from=3", AppLinks.route("https://openbanners.org/banner/abc-1234/walk?from=3"))
        assertEquals("place/_countries", AppLinks.route("https://openbanners.org/browse"))
        assertEquals("place/netherlands-1a2b", AppLinks.route("https://www.openbanners.org/browse/netherlands-1a2b"))
        assertEquals("agent/Some%20Agent", AppLinks.route("https://openbanners.org/agent/Some%20Agent"))
        assertEquals("search?q=amsterdam%20ri", AppLinks.route("https://openbanners.org/search/amsterdam%20ri"))
        assertEquals("map", AppLinks.route("https://openbanners.org/map"))
        assertEquals("translate", AppLinks.route("https://openbanners.org/translate"))
        assertEquals("overlay-connect?action=backup&challenge=x&state=y", AppLinks.route("https://openbanners.org/overlay/connect?action=backup&challenge=x&state=y"))
        assertEquals("banner/st-paulus-dom-m%C3%BCnster-4d07", AppLinks.route("https://bannergress.com/banner/st-paulus-dom-m%C3%BCnster-4d07"))
        assertNull(AppLinks.route("https://example.com/banner/x"))
    }

    @Test fun efficiencyIsSortedByBannergress() {
        // Bannergress sorts by missions per km itself (orderBy=efficiency), in places and searches, both directions.
        val search = BannerQuery(query = "x", sort = BannerSort.EFFICIENCY_DESC).toUrl()
        assertEquals("efficiency", search.queryParameter("orderBy"))
        assertEquals("DESC", search.queryParameter("orderDirection"))
        val place = BannerQuery(placeId = "p", sort = BannerSort.EFFICIENCY_ASC, limit = 30, offset = 60).toUrl()
        assertEquals("efficiency", place.queryParameter("orderBy"))
        assertEquals("ASC", place.queryParameter("orderDirection"))
        assertEquals("60", place.queryParameter("offset"))
        // Offered for every place now, including the biggest countries.
        assertTrue(BannerSort.EFFICIENCY_DESC in org.openbanners.app.ui.explore.browseSorts(placeId = "united-states-3d4e"))
        assertTrue(BannerSort.EFFICIENCY_ASC in org.openbanners.app.ui.explore.browseSorts(search = true))
    }

    // --- art viewer (artViewer.js / MissionMosaic.jsx) ---
    @Test fun mosaicPutsMissionOneBottomRight() {
        // 8 missions, 6 wide: 2 rows, 4 empty cells first; last cell = mission 1 (index 0).
        val cells = ArtMath.cells((0 until 8).toList(), 6)
        assertEquals(listOf(-1, -1, -1, -1, 7, 6, 5, 4, 3, 2, 1, 0), cells)
        // A filler slot (position 1 without a mission) stays empty.
        assertEquals(listOf(-1, -1, -1, 1, -1, 0), ArtMath.cells(listOf(0, 2), 6))
        assertEquals(158.73f, ArtMath.startTile(1000f, 1000f, 6, 1), 0.01f) // whole banner fits
        assertEquals(120f, ArtMath.startTile(400f, 840f, 3, 40), 0.5f) // tall banner: comfortable rows, full width
    }

    @Test fun artViewerFitNeverClipsBelowTheToolbar() {
        // Phone 393x857 dp (Michael's Samsung): status bar 40 + toolbar 72, gesture bar 24; landscape: 857x393 with side cutout.
        val screens = listOf(
            ArtMath.viewport(393f, 857f, 112f, 24f, 0f, 0f),
            ArtMath.viewport(857f, 393f, 84f, 0f, 40f, 24f),
            ArtMath.viewport(673f, 841f, 112f, 24f, 0f, 0f), // unfolded Fold
        )
        for (area in screens) for ((cols, rows) in listOf(6 to 7, 6 to 1, 6 to 4, 6 to 20, 3 to 40, 1 to 1)) {
            val fit = ArtMath.range(area.width, area.height, cols, rows).start
            assertTrue("$cols x $rows in $area: fit too tall", ArtMath.gridHeight(fit, rows) <= area.height + 0.01f)
            assertTrue("$cols x $rows in $area: fit too wide", ArtMath.gridHeight(fit, cols) <= area.width + 0.01f)
            val start = ArtMath.startTile(area.width, area.height, cols, rows)
            // Banners that fit at full width start whole (the 6x7 Christmas Sushi on a phone).
            if (ArtMath.gridHeight(ArtMath.fitTile(area.width, Float.POSITIVE_INFINITY, cols, rows), rows) <= area.height)
                assertTrue("$cols x $rows in $area: start clips", ArtMath.gridHeight(start, rows) <= area.height + 0.01f)
        }
        // The area really excludes the bars: 857 - 112 - 24 - 16.
        assertEquals(705f, ArtMath.viewport(393f, 857f, 112f, 24f, 0f, 0f).height, 0.01f)
    }

    // --- i18n ---
    @Test fun translationsFillAndPluralise() {
        I18n.setCatalogForTests("nl", mapOf("Agent: {agent}" to "Agent: {agent}!", "{count} missions" to mapOf("one" to "{count} missie", "other" to "{count} missies")))
        assertEquals("Agent: X!", t("Agent: {agent}", "agent" to "X"))
        assertEquals("Untranslated {x}", t("Untranslated {x}"))
        assertEquals("1 missie", tn("{count} mission", "{count} missions", 1))
        assertEquals("3 missies", tn("{count} mission", "{count} missions", 3))
        I18n.setCatalogForTests("en", emptyMap())
        assertEquals("1 mission", tn("{count} mission", "{count} missions", 1))
        val merged = I18n.merge(mapOf("a" to "A", "p" to mapOf("one" to "1", "other" to "n")), mapOf("a" to "B", "p" to mapOf("other" to "N")))
        assertEquals("B", merged["a"]); assertEquals(mapOf("one" to "1", "other" to "N"), merged["p"])
        assertEquals("zh-Hant", I18n.fromLocale(java.util.Locale.forLanguageTag("zh-TW")))
        assertEquals("zh-Hans", I18n.fromLocale(java.util.Locale.forLanguageTag("zh-CN")))
        assertEquals("en", I18n.fromLocale(java.util.Locale.forLanguageTag("sv-SE")))
    }

    @Test fun bundledLocalesParseAndKeepPlaceholders() {
        val dir = java.io.File("src/main/assets/i18n")
        val placeholder = Regex("\\{(\\w+)\\}")
        var checked = 0
        dir.listFiles { f -> f.name.endsWith(".json") && f.name != "keys.json" }!!.forEach { f ->
            val cat = I18n.parseCatalog(f.readText())
            assertTrue(f.name, cat.size > 500)
            for ((k, v) in cat) {
                val want = placeholder.findAll(k).map { it.value }.toSet()
                if (v is String && want.isNotEmpty()) { assertTrue("${f.name}: $k", placeholder.findAll(v).map { it.value }.toSet().containsAll(want.filter { it != "{count}" })); checked++ }
            }
        }
        assertTrue(checked > 100)
    }

    // Twents (Michael 2026-12-20): every website and app text translated, formatted like Dutch.
    @Test fun twentsIsCompleteAndFormatsLikeDutch() {
        assertEquals("Tweants", I18n.LANGUAGES.first { it.code == "twd" }.name)
        assertTrue(I18n.isKnown("twd"))
        assertEquals("nl", I18n.formatCode("twd")); assertEquals("de", I18n.formatCode("de"))
        val keys = ApiJson.parseToJsonElement(java.io.File("src/main/assets/i18n/keys.json").readText()).jsonObject
        val twd = I18n.parseCatalog(java.io.File("src/main/assets/i18n/twd.json").readText())
        val singular = keys["singular"]!!.jsonArray.map { it.jsonPrimitive.content }
        val plural = keys["plural"]!!.jsonArray.map { it.jsonObject["other"]!!.jsonPrimitive.content }
        assertEquals(emptyList<String>(), singular.filter { twd[it] !is String })
        assertEquals(emptyList<String>(), plural.filter { (twd[it] as? Map<*, *>)?.keys?.containsAll(listOf("one", "other")) != true })
        val nlApp = I18n.parseCatalog(java.io.File("src/main/assets/i18n-app/nl.json").readText())
        val twdApp = I18n.parseCatalog(java.io.File("src/main/assets/i18n-app/twd.json").readText())
        assertEquals(nlApp.keys, twdApp.keys)
        I18n.setCatalogForTests("twd", mapOf("{count} missions" to mapOf("one" to "{count} missie", "other" to "{count} missies")))
        assertEquals(java.util.Locale.forLanguageTag("nl"), I18n.locale())
        assertEquals("21 missies", tn("{count} mission", "{count} missions", 21))
        I18n.setCatalogForTests("en", emptyMap())
    }
}

/** The passphrase service calls against a mock server: same paths, methods and bodies as the website. */
class PassphraseServiceTest {
    private lateinit var server: MockWebServer
    @Before fun setUp() { server = MockWebServer(); server.start() }
    @After fun tearDown() { server.shutdown() }
    private fun api() = OpenBannersApi(OkHttpClient(), { "tok" }, server.url("/v1").toString())
    private val listing = """{"bannerId":"b 1","answers":[],"ids":[7,8]}"""

    @Test fun submitWithdrawAuthor() = runTest {
        repeat(3) { server.enqueue(MockResponse().setBody(listing)) }
        val (_, ids) = api().submitAnswers("b 1", listOf(AnswerInput("m1", 0, "number")))
        assertEquals(listOf(7L, 8L), ids)
        var r = server.takeRequest()
        assertEquals("POST", r.method); assertEquals("/v1/banners/b%201/answers", r.path); assertEquals("Bearer tok", r.getHeader("Authorization"))
        assertEquals("""{"answers":[{"missionId":"m1","stepIndex":0,"kind":"number"}]}""", r.body.readUtf8())
        api().withdrawAnswers("b 1", listOf(7))
        r = server.takeRequest(); assertEquals("/v1/banners/b%201/withdraw", r.path); assertEquals("""{"answerIds":[7]}""", r.body.readUtf8())
        api().authorAction("b 1", PassphraseBodies.unblock("banner"))
        r = server.takeRequest(); assertEquals("/v1/banners/b%201/author", r.path); assertEquals("""{"action":"unblock","scope":"banner"}""", r.body.readUtf8())
    }

    @Test fun accountCalls() = runTest {
        server.enqueue(MockResponse().setBody("""{"askAfterDone":false,"blockMyBanners":false,"canBlockMyBanners":true,"agent":"A"}"""))
        assertFalse(api().saveUserSettings(askAfterDone = false).askAfterDone)
        var r = server.takeRequest(); assertEquals("/v1/settings", r.path); assertEquals("""{"askAfterDone":false}""", r.body.readUtf8())
        server.enqueue(MockResponse().setBody("""{"code":"abc","expiresAt":"2026-12-09T10:00:00Z"}"""))
        assertEquals("abc", api().overlayLink("c".repeat(43)).code)
        r = server.takeRequest(); assertEquals("/v1/overlay/link", r.path); assertEquals("{\"challenge\":\"${"c".repeat(43)}\"}", r.body.readUtf8())
        server.enqueue(MockResponse().setBody("""{"account":"x","enabled":true,"settings":{}}"""))
        api().putPreferences(buildJsonObject { put("settings", JsonObject(emptyMap())) })
        r = server.takeRequest(); assertEquals("PUT", r.method); assertEquals("/v1/preferences", r.path)
        server.enqueue(MockResponse().setBody("""{"account":"x","enabled":false,"settings":{}}"""))
        api().deletePreferences()
        assertEquals("DELETE", server.takeRequest().method)
        server.enqueue(MockResponse().setBody("""{"suggestion":{"id":3,"key":"Map","form":null,"text":"Kaart","status":"pending"}}"""))
        assertEquals("Kaart", api().suggestTranslation("nl", "Map", null, "Kaart").text)
        r = server.takeRequest(); assertEquals("/v1/translations/nl/suggestions", r.path); assertEquals("""{"key":"Map","text":"Kaart"}""", r.body.readUtf8())
    }

    @Test fun errorsCarryTheServerCode() = runTest {
        server.enqueue(MockResponse().setResponseCode(429).setBody("""{"error":"export_limit","message":"You can download your data once an hour.","nextExportAt":"2026-12-09T12:00:00.000Z"}"""))
        try { api().exportData(); throw AssertionError("expected failure") } catch (e: ApiException) {
            assertEquals(429, e.status); assertEquals("export_limit", e.code)
            assertEquals("2026-12-09T12:00:00.000Z", (e.data!!["nextExportAt"] as JsonPrimitive).content)
        }
    }
}

@Suppress("unused") private val unusedNull = JsonNull

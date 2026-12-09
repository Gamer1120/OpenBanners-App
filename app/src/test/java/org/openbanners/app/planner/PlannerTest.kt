package org.openbanners.app.planner

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.openbanners.app.data.ApiException
import org.openbanners.app.data.ApiJson
import org.openbanners.app.data.BannerDetail
import org.openbanners.app.data.Mission
import org.openbanners.app.data.OpenBannersApi
import org.openbanners.app.data.Poi
import org.openbanners.app.data.Step

class PlannerTest {
    private lateinit var server: MockWebServer
    private lateinit var api: PlannerApi

    private val planJson = """
        {"id":"AbCdEfGhIjKlMnOpQrStUv","viewId":"ZyXwVuTsRqPoNmLkJiHgFe","readOnly":false,"title":"MD Paris",
         "banners":["b1","b2"],
         "items":[{"bannerId":"b1","missionId":"m1","done":true},{"bannerId":"b2","missionId":"m9","done":false,"reversed":true}],
         "version":7,"updatedAt":"2026-12-09T15:00:00.000Z","somethingNew":1}
    """.trimIndent()

    @Before fun setUp() {
        server = MockWebServer()
        server.start()
        api = PlannerApi(OpenBannersApi(OkHttpClient(), { "token-1" }, base = server.url("/v1").toString()))
    }

    @After fun tearDown() = server.shutdown()

    @Test fun parsesPlan() {
        val plan = Plan.parse(planJson)
        assertEquals("AbCdEfGhIjKlMnOpQrStUv", plan.id)
        assertEquals("ZyXwVuTsRqPoNmLkJiHgFe", plan.viewId)
        assertFalse(plan.readOnly)
        assertEquals("MD Paris", plan.title)
        assertEquals(listOf("b1", "b2"), plan.banners)
        assertEquals(listOf(PlanItem("b1", "m1", done = true), PlanItem("b2", "m9", done = false, reversed = true)), plan.items)
        assertEquals(7L, plan.version)
        val ro = Plan.parse("""{"id":"ZyXwVuTsRqPoNmLkJiHgFe","viewId":"ZyXwVuTsRqPoNmLkJiHgFe","readOnly":true,"title":"T","banners":[],"items":[],"version":1}""")
        assertTrue(ro.readOnly)
        assertTrue(ro.items.isEmpty())
    }

    @Test fun editSendsTheWebsitesOps() = runTest {
        server.enqueue(MockResponse().setBody(planJson))
        val plan = api.edit("AbCdEfGhIjKlMnOpQrStUv", listOf(
            PlanOp.Title("New name"),
            PlanOp.AddBanner("b3"),
            PlanOp.RemoveBanner("b2"),
            PlanOp.Add("b1", "m2"),
            PlanOp.Add("b1", "m3", index = 0),
            PlanOp.Remove("m3"),
            PlanOp.Move("m1", 1),
            PlanOp.Done("m1", true),
            PlanOp.Reverse("m2", false),
        ))
        assertEquals(7L, plan.version)
        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/v1/plans/AbCdEfGhIjKlMnOpQrStUv", request.path)
        // Edits go without the sign-in (authenticate: false on the website).
        assertNull(request.getHeader("Authorization"))
        assertTrue(request.getHeader("Content-Type")!!.startsWith("application/json"))
        assertEquals(
            """{"ops":[{"op":"title","title":"New name"},{"op":"addBanner","bannerId":"b3"},{"op":"removeBanner","bannerId":"b2"},""" +
                """{"op":"add","bannerId":"b1","missionId":"m2"},{"op":"add","bannerId":"b1","missionId":"m3","index":0},""" +
                """{"op":"remove","missionId":"m3"},{"op":"move","missionId":"m1","index":1},{"op":"done","missionId":"m1","done":true},""" +
                """{"op":"reverse","missionId":"m2","reversed":false}]}""",
            request.body.readUtf8(),
        )
    }

    @Test fun createGetDeleteRequests() = runTest {
        server.enqueue(MockResponse().setBody(planJson))
        server.enqueue(MockResponse().setBody(planJson))
        server.enqueue(MockResponse().setBody("""{"deleted":true}"""))
        api.create(listOf("b1"), "MD Paris")
        api.get("AbCdEfGhIjKlMnOpQrStUv")
        api.delete("AbCdEfGhIjKlMnOpQrStUv")

        val create = server.takeRequest()
        assertEquals("POST", create.method)
        assertEquals("/v1/plans", create.path)
        assertEquals("Bearer token-1", create.getHeader("Authorization"))
        assertEquals("""{"banners":["b1"],"title":"MD Paris"}""", create.body.readUtf8())

        val get = server.takeRequest()
        assertEquals("GET", get.method)
        assertEquals("/v1/plans/AbCdEfGhIjKlMnOpQrStUv", get.path)
        assertNull(get.getHeader("Authorization"))

        val delete = server.takeRequest()
        assertEquals("DELETE", delete.method)
        assertEquals("/v1/plans/AbCdEfGhIjKlMnOpQrStUv", delete.path)
        assertEquals("Bearer token-1", delete.getHeader("Authorization"))
        assertEquals(0L, delete.bodySize)
    }

    @Test fun createWithoutTitleLeavesItOut() = runTest {
        server.enqueue(MockResponse().setBody(planJson))
        api.create(listOf("b1"), null)
        assertEquals("""{"banners":["b1"]}""", server.takeRequest().body.readUtf8())
    }

    @Test fun serverErrorsCarryTheServersMessage() = runTest {
        server.enqueue(MockResponse().setResponseCode(403).setBody("""{"error":"read_only","message":"This is a read-only link to the plan."}"""))
        try {
            api.edit("ZyXwVuTsRqPoNmLkJiHgFe", listOf(PlanOp.Done("m1", true)))
            fail("expected an error")
        } catch (e: ApiException) {
            assertEquals(403, e.status)
            assertEquals("This is a read-only link to the plan.", e.message)
        }
    }

    // Same cases as src/missionPlans.test.js.
    @Test fun appliesChangesLocallyLikeTheServer() {
        var plan = Plan(id = "p", title = "MD", banners = listOf("b1"), items = emptyList())
        plan = applyOps(plan, listOf(
            PlanOp.Add("b1", "m1"),
            PlanOp.Add("b1", "m2"),
            PlanOp.Add("b2", "m9", index = 0),
            PlanOp.Add("b1", "m1"),
        ))
        assertEquals(listOf("m9", "m1", "m2"), plan.items.map { it.missionId })
        assertEquals(listOf("b1", "b2"), plan.banners)
        plan = applyOps(plan, listOf(PlanOp.Move("m9", 2), PlanOp.Done("m1", true)))
        assertEquals(listOf("m1!", "m2", "m9"), plan.items.map { it.missionId + if (it.done) "!" else "" })
        plan = applyOps(plan, listOf(PlanOp.RemoveBanner("b2"), PlanOp.Remove("m1"), PlanOp.Title(" ")))
        assertEquals(listOf("m2"), plan.items.map { it.missionId })
        assertEquals("MD", plan.title)
    }

    @Test fun applyOpsEdgeCases() {
        var plan = Plan(id = "p", title = "MD", banners = listOf("b1"), items = listOf(PlanItem("b1", "a"), PlanItem("b1", "b"), PlanItem("b1", "c")))
        // Indexes are clamped; unknown missions are ignored; the title is trimmed.
        plan = applyOps(plan, listOf(PlanOp.Move("a", 99), PlanOp.Move("c", -5), PlanOp.Remove("zz"), PlanOp.Done("zz", true), PlanOp.Title("  New  ")))
        assertEquals(listOf("c", "b", "a"), plan.items.map { it.missionId })
        assertEquals("New", plan.title)
        plan = applyOps(plan, listOf(PlanOp.AddBanner("b1"), PlanOp.AddBanner("b4"), PlanOp.Add("b1", "d", index = 1)))
        assertEquals(listOf("b1", "b4"), plan.banners)
        assertEquals(listOf("c", "d", "b", "a"), plan.items.map { it.missionId })
        assertEquals("version and ids are kept", "p", plan.id)
    }

    private fun poi(latitude: Double) = Step(poi = Poi(latitude = latitude, longitude = 4.0))

    @Test fun numbersMissionsInBannerOrderWithFirstAndLastPortal() {
        val missions = MissionPlans.missionsOf(BannerDetail(id = "x", title = "X", missions = mapOf(
            "1" to Mission(id = "b", title = "Two", steps = listOf(poi(2.0), poi(3.0)), status = "published"),
            "0" to Mission(id = "a", title = "One", steps = listOf(poi(1.0)), status = "disabled"),
        )))
        assertEquals(listOf(Triple("a", 1, true), Triple("b", 2, false)), missions.map { Triple(it.id, it.number, it.offline) })
        assertEquals(2.0, missions[1].start!!.latitude, 0.0)
        assertEquals(3.0, missions[1].end!!.latitude, 0.0)
        assertEquals("X", missions[0].bannerTitle)
    }

    @Test fun turnsOnlyAnyOrderMissionsAround() {
        val (anyOrder, sequential) = MissionPlans.missionsOf(BannerDetail(id = "x", missions = mapOf(
            "0" to Mission(id = "a", title = "A", type = "anyOrder", steps = listOf(poi(1.0), poi(2.0), poi(3.0))),
            "1" to Mission(id = "b", title = "B", type = "sequential", steps = listOf(poi(4.0), poi(5.0))),
        )))
        val turned = MissionPlans.orient(anyOrder, true)
        assertEquals(listOf(3.0, 1.0), listOf(turned.start!!.latitude, turned.end!!.latitude))
        assertTrue(turned.reversed)
        assertEquals(listOf(3.0, 2.0, 1.0), turned.path.map { it.latitude })
        assertSame(anyOrder, MissionPlans.orient(anyOrder, false))
        assertSame(sequential, MissionPlans.orient(sequential, true))
        var plan = Plan(id = "p", title = "MD", banners = listOf("b1"), items = listOf(PlanItem("b1", "a")))
        plan = applyOps(plan, listOf(PlanOp.Reverse("a", true)))
        assertTrue(plan.items[0].reversed)
        plan = applyOps(plan, listOf(PlanOp.Reverse("a", false)))
        assertFalse(plan.items[0].reversed)
    }

    @Test fun leavesOutTheTitlePartAllMissionsShare() {
        assertEquals("MD 2026: Paris,", MissionPlans.sharedTitlePrefix(listOf("MD 2026: Paris, Pont de Sully", "MD 2026: Paris, Pont Neuf")))
        assertEquals("Cats ", MissionPlans.sharedTitlePrefix(listOf("Cats 01", "Cats 02")))
        assertEquals("", MissionPlans.sharedTitlePrefix(listOf("Alone")))
        assertEquals("", MissionPlans.sharedTitlePrefix(listOf("Abc", "Xyz")))
        assertEquals("Walk ", MissionPlans.sharedTitlePrefix(listOf("Walk - North 1", "Walk - North 2")))
        val missions = MissionPlans.missionsOf(BannerDetail(id = "x", missions = mapOf(
            "0" to Mission(id = "a", title = "MD: Rome 1"),
            "1" to Mission(id = "b", title = "MD: Rome 2"),
        )))
        assertEquals(listOf("Rome 1", "Rome 2"), missions.map { it.shortTitle })
        // Nothing left after the shared part: keep the whole title.
        val same = MissionPlans.missionsOf(BannerDetail(id = "x", missions = mapOf(
            "0" to Mission(id = "a", title = "Same: "),
            "1" to Mission(id = "b", title = "Same: "),
        )))
        assertEquals(listOf("Same: ", "Same: "), same.map { it.shortTitle })
    }

    @Test fun recentPlansKeepTheWebsitesFormat() {
        val plan = Plan.parse(planJson)
        var json = RecentPlanList.remember(null, plan, 1000L)
        val first = (ApiJson.parseToJsonElement(json) as JsonArray)[0] as JsonObject
        assertEquals(setOf("id", "title", "missions", "readOnly", "openedAt"), first.keys)
        assertEquals("2", first["missions"]!!.jsonPrimitive.content)
        assertEquals(listOf(RecentPlan("AbCdEfGhIjKlMnOpQrStUv", "MD Paris", 2, false, 1000L)), RecentPlanList.entries(json))

        for (i in 0 until 25) json = RecentPlanList.remember(json, plan.copy(id = "p$i", title = "Plan $i"), 2000L + i)
        var entries = RecentPlanList.entries(json)
        assertEquals(20, entries.size)
        assertEquals("p24", entries.first().id)
        json = RecentPlanList.remember(json, plan.copy(id = "p10", title = "Again"), 9000L)
        entries = RecentPlanList.entries(json)
        assertEquals(listOf("p10", "p24", "p23"), entries.take(3).map { it.id })
        assertEquals(1, entries.count { it.id == "p10" })
        assertEquals("Again", entries[0].title)
        json = RecentPlanList.forget(json, "p24")
        assertFalse(RecentPlanList.entries(json).any { it.id == "p24" })

        // What the website (or settings sync) wrote: entries without a string id are dropped, bad JSON is empty.
        assertEquals(listOf("ok"), RecentPlanList.entries("""[{"id":"ok","title":"T","missions":3,"readOnly":true,"openedAt":1.7e12},{"id":5},null]""").map { it.id })
        assertTrue(RecentPlanList.entries("""[{"id":"ok","readOnly":true}]""")[0].readOnly)
        assertTrue(RecentPlanList.entries("not json").isEmpty())
        assertTrue(RecentPlanList.entries("{}").isEmpty())
    }

    @Test fun planLinks() {
        assertEquals("", PlanLinks.fromUrl("https://openbanners.org/planner"))
        assertEquals("", PlanLinks.fromUrl("https://www.openbanners.org/planner/"))
        assertEquals("AbCdEfGhIjKlMnOpQrStUv", PlanLinks.fromUrl("https://openbanners.org/planner/AbCdEfGhIjKlMnOpQrStUv?overlay=missing"))
        assertNull(PlanLinks.fromUrl("https://openbanners.org/banner/x"))
        assertNull(PlanLinks.fromUrl("https://example.org/planner/abc"))
        assertNull(PlanLinks.fromUrl("https://openbanners.org/planner/a/b"))
        assertEquals("https://openbanners.org/planner/AbCd-_x", PlanLinks.planUrl("AbCd-_x"))
        // overlayLink.js buildOverlayPlanLink(planId, "https://openbanners.org")
        assertEquals(
            "openbanners-overlay://plan/AbCdEfGhIjKlMnOpQrStUv?start=1&origin=https%3A%2F%2Fopenbanners.org",
            PlanLinks.overlayPlanLink("AbCdEfGhIjKlMnOpQrStUv"),
        )
    }

    @Test fun formatsLengthsLikeTheWebsite() {
        assertEquals("850 m", MissionPlans.formatLength(849.6))
        assertEquals("1.2 km", MissionPlans.formatLength(1234.0))
        assertEquals("14 km", MissionPlans.formatLength(13600.0))
        assertEquals("?", MissionPlans.formatLength(null))
    }
}

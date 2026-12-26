package org.openbanners.app

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.builtins.ListSerializer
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
import org.openbanners.app.data.ApiException
import org.openbanners.app.data.ApiJson
import org.openbanners.app.data.AuthManager
import org.openbanners.app.data.BannerDetail
import org.openbanners.app.data.BannerLinks
import org.openbanners.app.data.BannerQuery
import org.openbanners.app.data.BannerSort
import org.openbanners.app.data.BannerSummary
import org.openbanners.app.data.BannergressApi
import org.openbanners.app.data.ListType
import org.openbanners.app.data.OpenBannersApi
import org.openbanners.app.data.PassphraseListing
import org.openbanners.app.data.Place
import org.openbanners.app.data.RateLimiter

class ApiParsingTest {
    private fun resource(name: String) = javaClass.classLoader!!.getResource(name)!!.readText()

    @Test fun parsesBannerList() {
        val list = ApiJson.decodeFromString(ListSerializer(BannerSummary.serializer()), resource("list.json"))
        assertEquals(3, list.size)
        val b = list[0]
        assertEquals("second-sunday-kaunas-december-2026-bb8a", b.id)
        assertEquals(6, b.numberOfMissions)
        assertEquals(1983L, b.lengthMeters)
        assertEquals("https://api.bannergress.com/bnrs/pictures/0f9c1139a9cdbcfb16089afc41184df8", BannerLinks.pictureUrl(b.picture))
    }

    @Test fun parsesBannerDetailWithMissionsInOrder() {
        val d = ApiJson.decodeFromString(BannerDetail.serializer(), resource("detail.json"))
        assertEquals(6, d.orderedMissions.size)
        assertTrue(d.orderedMissions[0].title!!.contains("[1/6]"))
        assertTrue(d.orderedMissions[5].title!!.contains("[6/6]"))
        val step = d.orderedMissions[0].steps[0]
        assertEquals("hack", step.objective)
        assertTrue(step.poi!!.hasLocation)
        assertEquals(d.id, d.toSummary().id)
    }

    @Test fun missionKeysSortNumericallyNotAlphabetically() {
        val json = """{"id":"x","missions":{"10":{"title":"eleven"},"2":{"title":"three"},"0":{"title":"one"},"1":{"title":"two"}}}"""
        val d = ApiJson.decodeFromString(BannerDetail.serializer(), json)
        assertEquals(listOf("one", "two", "three", "eleven"), d.orderedMissions.map { it.title })
    }

    @Test fun toleratesUnknownAndMissingFields() {
        val json = """{"id":"y","someNewField":{"a":1},"missions":{"0":{"steps":[{"objective":"enterPassphrase","poi":null},{"poi":{"type":"unavailable","title":"gone"}}]}}}"""
        val d = ApiJson.decodeFromString(BannerDetail.serializer(), json)
        val steps = d.orderedMissions[0].steps
        assertTrue(steps[0].isPassphrase)
        assertNull(steps[0].poi)
        assertFalse(steps[1].poi!!.hasLocation)
    }

    @Test fun parsesPlaces() {
        val places = ApiJson.decodeFromString(ListSerializer(Place.serializer()), resource("countries.json"))
        assertTrue(places.size > 100)
        assertEquals("country", places[0].type)
        assertTrue(places[0].numberOfBanners > 0)
    }

    @Test fun parsesPassphraseListing() {
        val json = """{"bannerId":"b","blocked":null,"pendingDays":30,"viewer":{"agent":"Me","isAuthor":false},
            "answers":[{"id":7,"missionId":"m1","missionIndex":0,"stepIndex":2,"kind":"text","source":"user","status":"live","answer":"OPEN","confirms":3,"wrongs":0,"myVote":"confirm","mine":false},
                       {"id":8,"missionId":"m1","missionIndex":0,"stepIndex":2,"kind":"text","status":"pending","answer":null}]}"""
        val p = ApiJson.decodeFromString(PassphraseListing.serializer(), json)
        assertFalse(p.isBlocked)
        assertEquals(2, p.answersFor("m1", 2).size)
        assertTrue(p.answers[0].isLive)
        assertEquals("confirm", p.answers[0].myVote)
        val blocked = ApiJson.decodeFromString(PassphraseListing.serializer(), """{"blocked":{"scope":"agent"},"answers":[]}""")
        assertTrue(blocked.isBlocked)
    }

    @Test fun listTypes() {
        assertEquals(ListType.HIDDEN, ListType.fromApi("blacklist"))
        assertEquals(ListType.HIDDEN, ListType.fromApi("hide"))
        assertEquals(ListType.TODO, ListType.fromApi("todo"))
        assertNull(ListType.fromApi("whatever"))
    }

    @Test fun bannerIdsFromLinks() {
        assertEquals("st-paulus-dom-münster-4d07", BannerLinks.bannerIdFromUrl("https://openbanners.org/banner/st-paulus-dom-m%C3%BCnster-4d07"))
        assertEquals("abc-1234", BannerLinks.bannerIdFromUrl("https://bannergress.com/banner/abc-1234?x=1#y"))
        assertEquals("abc-1234", BannerLinks.bannerIdFromUrl("https://www.openbanners.org/banner/abc-1234/"))
        assertNull(BannerLinks.bannerIdFromUrl("https://evil.example/banner/abc"))
        assertNull(BannerLinks.bannerIdFromUrl("https://openbanners.org/browse/x"))
        assertEquals("https://openbanners.org/banner/st-paulus-dom-m%C3%BCnster-4d07", BannerLinks.bannerPage("st-paulus-dom-münster-4d07"))
    }

    @Test fun mapAreaIsRoundedOutwards() {
        // The F-Droid tester's request after "Near me" at 52.370216, 4.895168: the centre of the area was the position.
        val box = BannerQuery.Bounds(52.359597381193886, 52.380828699942086, 4.886332920619424, 4.903989519391729)
        val center = 52.370213 to 4.895161
        val url = BannerQuery(bounds = box, sort = BannerSort.CLOSEST, near = center).toUrl()
        assertEquals("52.358", url.queryParameter("minLatitude"))
        assertEquals("52.382", url.queryParameter("maxLatitude"))
        assertEquals("4.885", url.queryParameter("minLongitude"))
        assertEquals("4.905", url.queryParameter("maxLongitude"))
        // Without a centre each limit is rounded outwards on its own.
        assertEquals(listOf("52.359", "52.381", "4.886", "4.904"), BannerQuery.roundBounds(box))
        assertEquals(listOf("-90.0", "90.0", "-180.0", "180.0"), BannerQuery.roundBounds(BannerQuery.Bounds(-90.0, 90.0, -180.0, 180.0), 0.0 to 0.0))
        assertEquals(listOf("-0.001", "1.0", "-0.002", "0.001"), BannerQuery.roundBounds(BannerQuery.Bounds(-0.0001, 0.9995, -0.0011, 0.0002)))
    }

    @Test fun mapAreaCoversTheScreenAndHidesThePosition() {
        val rnd = java.util.Random(7)
        repeat(2000) {
            val lat = -80 + rnd.nextDouble() * 160
            val lng = -170 + rnd.nextDouble() * 340
            val dLat = 0.002 + rnd.nextDouble() * 0.2
            val dLng = 0.002 + rnd.nextDouble() * 0.3
            val box = BannerQuery.Bounds(lat - dLat, lat + dLat * 1.01, lng - dLng, lng + dLng)
            // Never smaller than what's on screen, never more than ~2 grid steps bigger on a side.
            for (c in listOf(lat to lng, null)) {
                val r = BannerQuery.roundBounds(box, c).map { it.toDouble() }
                assertTrue(r[0] <= box.minLat && r[1] >= box.maxLat && r[2] <= box.minLng && r[3] >= box.maxLng)
                assertTrue(box.minLat - r[0] < 0.0021 && r[1] - box.maxLat < 0.0021 && box.minLng - r[2] < 0.0021 && r[3] - box.maxLng < 0.0021)
            }
            // Another position that rounds to the same 3-decimal point, with the same view around it, gives the same area.
            val lat2 = java.math.BigDecimal(lat).setScale(3, java.math.RoundingMode.HALF_UP).toDouble() + (rnd.nextDouble() - 0.5) * 0.00099
            val lng2 = java.math.BigDecimal(lng).setScale(3, java.math.RoundingMode.HALF_UP).toDouble() + (rnd.nextDouble() - 0.5) * 0.00099
            val box2 = BannerQuery.Bounds(lat2 - dLat, lat2 + dLat * 1.01, lng2 - dLng, lng2 + dLng)
            if (BannerQuery.roundCoordinate(lat2) == BannerQuery.roundCoordinate(lat) && BannerQuery.roundCoordinate(lng2) == BannerQuery.roundCoordinate(lng)) {
                assertEquals(BannerQuery.roundBounds(box, lat to lng), BannerQuery.roundBounds(box2, lat2 to lng2))
            }
        }
    }

    @Test fun queryUrlMatchesWebsite() {
        val url = BannerQuery(placeId = "amsterdam-ae67", sort = BannerSort.CREATED_DESC, online = true, limit = 30).toUrl()
        assertEquals("amsterdam-ae67", url.queryParameter("placeId"))
        assertEquals("created", url.queryParameter("orderBy"))
        assertEquals("DESC", url.queryParameter("orderDirection"))
        assertEquals("true", url.queryParameter("online"))
        val near = BannerQuery(sort = BannerSort.CLOSEST, near = 52.0 to 5.0).toUrl()
        assertEquals("proximityStartPoint", near.queryParameter("orderBy"))
        assertEquals("52.0", near.queryParameter("proximityLatitude"))
        val exact = BannerQuery(sort = BannerSort.CLOSEST, near = 52.2215372 to 6.8936619).toUrl()
        assertEquals("52.222", exact.queryParameter("proximityLatitude"))
        assertEquals("6.894", exact.queryParameter("proximityLongitude"))
        assertEquals("-0.128", BannerQuery.roundCoordinate(-0.12755))
        assertEquals("amsterdam*", BannerQuery.prefixQuery(" amsterdam "))
        assertEquals("東京", BannerQuery.prefixQuery("東京"))
        assertEquals("ring*", BannerQuery.prefixQuery("ring*"))
        val list = BannerQuery(listType = ListType.HIDDEN, sort = BannerSort.ADDED_DESC).toUrl()
        assertEquals("blacklist", list.queryParameter("listTypes"))
        assertEquals("listAdded", list.queryParameter("orderBy"))
    }

    @Test fun pkceChallengeIsS256Base64Url() {
        // RFC 7636 appendix B example
        assertEquals("E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM", AuthManager.challenge("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"))
        val s = AuthManager.randomString(96)
        assertEquals(96, s.length)
    }
}

class ApiClientTest {
    private lateinit var server: MockWebServer

    @Before fun setUp() { server = MockWebServer(); server.start() }
    @After fun tearDown() { server.shutdown() }

    private fun api(token: String? = null) = BannergressApi(OkHttpClient(), { token }, server.url("/").toString().trimEnd('/'), RateLimiter(2, 0))

    @Test fun sendsTokenAndParses() = runTest {
        server.enqueue(MockResponse().setBody("""[{"id":"a","numberOfMissions":3}]"""))
        val result = api("tok").banners(BannerQuery(listType = ListType.TODO))
        assertEquals("a", result.single().id)
        val req = server.takeRequest()
        assertEquals("Bearer tok", req.getHeader("Authorization"))
        assertEquals("todo", req.requestUrl!!.queryParameter("listTypes"))
    }

    @Test fun publicListsGoWithoutToken() = runTest {
        server.enqueue(MockResponse().setBody("[]"))
        api("tok").banners(BannerQuery(placeId = "x"))
        assertNull(server.takeRequest().getHeader("Authorization"))
    }

    @Test fun retriesOnceOnGatewayError() = runTest {
        server.enqueue(MockResponse().setResponseCode(503))
        server.enqueue(MockResponse().setBody("""{"id":"z","missions":{}}"""))
        assertEquals("z", api().banner("z").id)
        assertEquals(2, server.requestCount)
    }

    @Test fun notFoundIsApiException() = runTest {
        server.enqueue(MockResponse().setResponseCode(404))
        try { api().banner("missing"); throw AssertionError("expected") } catch (e: ApiException) { assertEquals(404, e.status) }
    }

    @Test fun unauthorizedWithoutTokenAsksToSignIn() = runTest {
        server.enqueue(MockResponse().setResponseCode(401))
        try { api(null).banners(BannerQuery(author = "x", authenticate = true)); throw AssertionError("expected") } catch (e: ApiException) {
            assertEquals(401, e.status); assertEquals("Authenticate with Bannergress first.", e.message)
        }
        server.enqueue(MockResponse().setResponseCode(401))
        try { api("tok").banners(BannerQuery(author = "x", authenticate = true)); throw AssertionError("expected") } catch (e: ApiException) {
            assertEquals("Your Bannergress sign-in expired. Sign in again.", e.message)
        }
    }

    @Test fun setListTypePostsSettings() = runTest {
        server.enqueue(MockResponse().setBody("{}"))
        api("tok").setListType("id-1", ListType.DONE)
        val req = server.takeRequest()
        assertEquals("POST", req.method)
        assertEquals("/bnrs/id-1/settings", req.path)
        assertEquals("""{"listType":"done"}""", req.body.readUtf8())
    }

    @Test fun passphraseVoteSendsNullToClear() = runTest {
        server.enqueue(MockResponse().setBody("""{"answers":[]}"""))
        OpenBannersApi(OkHttpClient(), { "tok" }, server.url("/v1").toString()).vote(5, null)
        val req = server.takeRequest()
        assertEquals("/v1/answers/5/vote", req.path)
        assertEquals("""{"vote":null}""", req.body.readUtf8())
    }
}

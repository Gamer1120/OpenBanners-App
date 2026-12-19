package org.openbanners.app.together

import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.openbanners.app.data.ApiException

class TogetherLogicTest {
    private fun p(id: String, todo: List<String> = emptyList(), done: List<String> = emptyList(), hidden: List<String> = emptyList()) =
        GroupParticipant(id, id.uppercase(), LiveLists(todo, done, hidden))

    private val catalog = listOf("a", "b", "c", "d", "e").map { CatalogBanner(it, "Banner " + it) }

    @Test fun presetsSelectLikeTheWebsite() {
        val people = listOf(p("me", todo = listOf("a", "b", "c")), p("p2", todo = listOf("a", "d"), hidden = listOf("b")), p("p3", todo = listOf("a", "c"), done = listOf("b")))
        fun ids(preset: String) = GroupComparison.evaluate(catalog, people, "me", GroupComparison.presetClauses(preset, people, "me")).results.map { it.id }
        assertEquals(listOf("a"), ids(GroupComparison.EVERYONE_TODO))
        assertEquals(emptyList<String>(), ids(GroupComparison.MY_TODO_OTHERS_UNLISTED))
        assertEquals(listOf("a", "c"), ids(GroupComparison.MY_TODO_NOBODY_ELSE_HIDDEN))
        assertEquals(listOf("a", "c"), ids(GroupComparison.AT_LEAST_TWO_TODO))
        assertEquals(3, GroupComparison.presetClauses(GroupComparison.AT_LEAST_TWO_TODO, people, "me").size)
    }

    @Test fun catalogIsTheUniverseAndMissingEntriesAreCounted() {
        val people = listOf(p("me", todo = listOf("a", "zz")), p("p2"))
        val result = GroupComparison.evaluate(catalog, people, "me", GroupComparison.presetClauses(GroupComparison.MY_TODO_OTHERS_UNLISTED, people, "me"))
        assertEquals(listOf("a"), result.results.map { it.id })
        assertEquals(1, result.missingCatalogCount)
        assertEquals(1, result.missingMatchingCatalogCount)
        val unlisted = GroupComparison.evaluate(catalog, people, "me", listOf(GroupClause(mapOf("me" to listOf("unlisted"), "p2" to listOf("unlisted")))))
        assertEquals(listOf("b", "c", "d", "e"), unlisted.results.map { it.id })
    }

    @Test fun rejectsInvalidComparisons() {
        val people = listOf(p("me"), p("p2"))
        try { GroupComparison.evaluate(catalog, people, "nobody", GroupComparison.presetClauses(GroupComparison.EVERYONE_TODO, people, "me")); fail() } catch (_: TogetherException) {}
        try { GroupComparison.normalizeClauses(people, listOf(GroupClause(mapOf("me" to listOf("todo"))))); fail() } catch (_: TogetherException) {}
        try { GroupComparison.normalizeClauses(people, listOf(GroupClause(mapOf("me" to emptyList(), "p2" to listOf("todo"))))); fail() } catch (_: TogetherException) {}
        try { GroupComparison.evaluate(catalog, listOf(p("me", todo = listOf("a"), done = listOf("a")), p("p2")), "me", GroupComparison.presetClauses(GroupComparison.EVERYONE_TODO, people, "me")); fail() } catch (_: TogetherException) {}
        assertNull(GroupComparison.findPresetId(people, "me", listOf(GroupClause(mapOf("me" to listOf("done"), "p2" to listOf("done"))))))
    }

    @Test fun sortsResultsLikeTheWebsite() {
        val results = listOf(
            GroupResult("a", CatalogBanner("a", "A", numberOfMissions = 6, lengthMeters = 3000), emptyMap()),
            GroupResult("b", CatalogBanner("b", "B", numberOfMissions = 12, lengthMeters = 1000, numberOfDisabledMissions = 1), emptyMap()),
            GroupResult("c", CatalogBanner("c", "C"), emptyMap()),
        )
        assertEquals(listOf("a", "c"), GroupComparison.sortAndFilter(results, false, "A-Z", true).map { it.id })
        assertEquals(listOf("c", "b", "a"), GroupComparison.sortAndFilter(results, true, "A-Z", false).map { it.id })
        assertEquals(listOf("b", "a", "c"), GroupComparison.sortAndFilter(results, true, "Distance", true).map { it.id })
        assertEquals(listOf("b", "a", "c"), GroupComparison.sortAndFilter(results, true, "Efficiency", false).map { it.id })
    }

    @Test fun parsesTogetherLinks() {
        assertEquals(TogetherLink(null, null, null), TogetherLinks.parse("https://openbanners.org/lists/together"))
        assertEquals(TogetherLink("amsterdam a/b", null, null), TogetherLinks.parse("https://openbanners.org/lists/together/amsterdam%20a%2Fb"))
        assertEquals(TogetherLink("x", null, "#banner-together=raw.eyJ"), TogetherLinks.parse("https://openbanners.org/together/x#banner-together=raw.eyJ"))
        assertEquals(TogetherLink("x", "ICEiIyQlJicoKSorLC0uLw", "#banner-together-live=v1.abc"),
            TogetherLinks.parse("https://www.openbanners.org/lists/together/x/live/ICEiIyQlJicoKSorLC0uLw#banner-together-live=v1.abc"))
        assertNull(TogetherLinks.parse("https://openbanners.org/banner/x"))
        assertNull(TogetherLinks.parse("https://evil.example/lists/together/x"))
        assertNull(TogetherLinks.parse("https://openbanners.org/lists/todo"))
    }

    @Test fun snapshotInviteChecks() {
        val now = System.currentTimeMillis()
        val created = Js.isoString(now)
        val hash = SnapshotInvites.createHash("p", listOf("a", "b", "a"), created)
        assertEquals(listOf("a", "b"), SnapshotInvites.parseHash(hash, now).bannerIds)
        fun bad(h: String, at: Long = now) = try { SnapshotInvites.parseHash(h, at); fail("accepted $h") } catch (_: TogetherException) {}
        bad(hash, now + SnapshotInvites.MAX_AGE_MS + 1)
        bad(hash, now - 6 * 60 * 1000)
        bad("#banner-together=raw." + Js.base64UrlEncode(Js.utf8("{\"version\":1,\"placeId\":\"p\",\"bannerIds\":[],\"createdAt\":\"$created\",\"token\":\"x\"}")))
        bad("#banner-together=raw." + Js.base64UrlEncode(Js.utf8("{\"version\":2,\"placeId\":\"p\",\"bannerIds\":[],\"createdAt\":\"$created\"}")))
        bad("#banner-together=raw." + Js.base64UrlEncode(Js.utf8("{\"version\":1,\"placeId\":\"p\",\"bannerIds\":[\"a\",\"a\"],\"createdAt\":\"$created\"}")))
        bad("#banner-together=zip.AAAA")
        bad(hash + "A")
        assertEquals(listOf("x", "y"), SnapshotInvites.sharedTodo(listOf("x", "q", "y", "x"), listOf("y", "x")) { it })
    }

    @Test fun accessStoreKeepsOnlyValidUnexpiredAccess() {
        val store = MemoryStore()
        val access = LiveAccessStore(store)
        val now = System.currentTimeMillis()
        val secrets = LiveCrypto.createSecrets()
        val roomId = LiveCrypto.randomBase64Url(16)
        val a = LiveAccess(roomId, "p", secrets.roomSecret, secrets.participantId, secrets.participantVerifier, LiveCrypto.randomBase64Url(32), Js.isoString(now + 3_600_000))
        access.saveAccess(a, now)
        assertTrue(store.keys().single().startsWith("openbanners-banner-together-live-v1:"))
        assertEquals(a, access.loadAccess(roomId, "p", now))
        assertNull(access.loadAccess(roomId, "other", now))
        assertTrue("wrong place removes the entry", store.keys().isEmpty())
        access.saveAccess(a, now)
        assertNull(access.loadAccess(roomId, "p", now + 3_600_001))
        try { access.saveAccess(a.copy(expiresAt = Js.isoString(now + 8L * 24 * 3600 * 1000)), now); fail() } catch (_: TogetherException) {}
    }

    @Test fun fetchesCatalogAndMembershipLikeTheWebsite() = runBlocking {
        val server = MockWebServer()
        val catalogPages = (0 until 150).map { "{\"id\":\"c$it\",\"title\":\"T$it\",\"numberOfMissions\":6,\"listType\":\"todo\"}" }
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val url = request.requestUrl!!
                val offset = url.queryParameter("offset")!!.toInt()
                if (url.queryParameter("listTypes") == null) {
                    val page = catalogPages.drop(offset).take(100)
                    return MockResponse().setBody("[" + page.joinToString(",") + "]")
                }
                if (request.getHeader("Authorization") == null) return MockResponse().setResponseCode(401)
                val type = url.queryParameter("listTypes")!!
                val body = when (type) {
                    "todo" -> "[{\"id\":\"c1\",\"listType\":\"todo\"},{\"id\":\"c0\",\"listType\":\"todo\"}]"
                    "blacklist" -> "[{\"id\":\"c2\",\"listType\":\"hide\"}]"
                    else -> "[]"
                }
                return MockResponse().setBody(body)
            }
        }
        server.start()
        val base = server.url("/").toString().trimEnd('/')
        val http = OkHttpClient()
        var token: String? = "tok"
        val get: suspend (HttpUrl, Boolean) -> String = { url, auth ->
            val b = Request.Builder().url(url)
            if (auth && token != null) b.header("Authorization", "Bearer $token")
            http.newCall(b.build()).execute().use { r -> if (!r.isSuccessful) throw ApiException(r.code, "x"); r.body!!.string() }
        }
        val data = TogetherData(get, base)
        val catalog = data.fetchCatalog("place-1")
        assertEquals(150, catalog.size)
        assertTrue(catalog.none { it.id.isEmpty() })
        val first = server.takeRequest().requestUrl!!
        assertEquals("place-1", first.queryParameter("placeId"))
        assertEquals("title", first.queryParameter("orderBy"))
        assertEquals("100", first.queryParameter("limit"))
        assertEquals(TogetherData.CATALOG_ATTRIBUTES, first.queryParameterValues("attributes"))

        val membership = data.fetchMembership("place-1")
        assertEquals(listOf("c0", "c1"), membership.lists.todo)
        assertEquals(listOf("c2"), membership.lists.blacklist)
        assertEquals(emptyList<String>(), membership.lists.done)

        token = null
        try { data.fetchMembership("place-1"); fail() } catch (e: AuthRequiredException) { assertEquals("AUTH_REQUIRED", e.code) }
        server.shutdown()
    }

    /** 2026-12-19: Banner Together takes places up to 100,000 banners; a United States sized catalog (14,181) loads and compares. */
    @Test fun loadsAndComparesAUnitedStatesSizedCatalog() = runBlocking {
        val total = 14181
        var progressCalls = 0
        var lastProgress = 0
        val get: suspend (HttpUrl, Boolean) -> String = { url, _ ->
            val offset = url.queryParameter("offset")!!.toInt()
            val count = maxOf(0, minOf(100, total - offset))
            (0 until count).joinToString(",", "[", "]") { i ->
                val n = (total - 1 - (offset + i)).toString().padStart(5, '0')
                "{\"id\":\"us-$n\",\"title\":\"Banner $n\",\"numberOfMissions\":6}"
            }
        }
        val catalog = TogetherData(get, "https://example.invalid").fetchCatalog("united-states-3d4e") { progressCalls++; lastProgress = it.size }
        assertEquals(total, catalog.size)
        assertEquals(total, lastProgress)
        assertTrue(progressCalls > 100)
        assertEquals("us-00000", catalog.first().id)
        assertEquals("us-14180", catalog.last().id)
        assertTrue(TogetherData.MAX_BANNERS >= 100000 && LiveCrypto.MAX_BANNER_IDS >= 100000)

        val mine = catalog.take(12000).map { it.id }.sorted()
        val people = listOf(p("me", todo = mine), p("p2", todo = catalog.drop(2000).map { it.id }.sorted()))
        val started = System.nanoTime()
        val result = GroupComparison.evaluate(catalog, people, "me", GroupComparison.presetClauses(GroupComparison.EVERYONE_TODO, people, "me"))
        val ms = (System.nanoTime() - started) / 1_000_000
        assertEquals(10000, result.results.size)
        assertEquals("us-02000", result.results.first().id)
        assertTrue("comparison took $ms ms", ms < 3000)
    }
}

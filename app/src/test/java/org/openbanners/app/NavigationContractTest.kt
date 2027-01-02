package org.openbanners.app

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import kotlinx.coroutines.flow.flowOf
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.openbanners.app.data.ApiJson
import org.openbanners.app.ui.AppRoot
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.net.UnknownHostException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * The navigation contract (docs/navigation-contract.json, identical in the website repo): every page type is
 * rendered in every state with a faked API (AppContainer.fakeNetwork), and every link the table requires for
 * it must be on screen (testTag "nav:<key>"). A page or state the table has and this test can't produce fails,
 * so the app and the website can't drift apart silently.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class NavigationContractTest(private val page: String, private val state: String, private val required: List<String>) {
    private val compose = createComposeRule()
    @get:Rule val rules: org.junit.rules.RuleChain = org.junit.rules.RuleChain.outerRule(ComposeActivityRule()).around(compose)

    companion object {
        private val contract: JsonObject by lazy {
            val file = generateSequence(File("").absoluteFile) { it.parentFile }.map { File(it, "docs/navigation-contract.json") }.first { it.exists() }
            ApiJson.parseToJsonElement(file.readText()).jsonObject
        }

        /** What each page opens with (an app route) in the faked world below. */
        val ROUTES = mapOf(
            "banner" to "banner/${NavigationContractTest.BANNER_ID}",
            "place" to "place/${NavigationContractTest.PLACE_ID}",
            "agent" to "agent/TestAgent",
            "search" to "search?q=Kaunas",
            "plan" to "planner/plan-1",
            "map" to "map?bbox=6.7,52.1,7,52.3",
        )
        /** States this test knows how to produce; \"loaded\" checks the page's links. */
        val STATES = setOf("loaded", "loading", "notFound", "offline", "signedOut401", "noResults")

        const val BANNER_ID = "second-sunday-kaunas-december-2026-bb8a"
        const val PLACE_ID = "enschede-1234"

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0} {1}")
        fun cases(): List<Array<Any>> = contract["pages"]!!.jsonObject.flatMap { (page, spec) ->
            val o = spec.jsonObject
            fun list(e: kotlinx.serialization.json.JsonElement?) = (e as JsonArray).map { (it as JsonPrimitive).content }
            listOf(arrayOf<Any>(page, "loaded", list(o["links"]))) +
                o["states"]!!.jsonObject.map { (state, exits) -> arrayOf<Any>(page, state, list(exits)) }
        }
    }

    private val hold = CountDownLatch(1)

    @After fun tearDown() {
        hold.countDown()
        AppContainer.fakeNetwork = null
    }

    @Test fun requiredLinksExist() {
        assertTrue("No app route for page \"$page\" in the contract; add it to ROUTES", page in ROUTES)
        assertTrue("State \"$state\" isn't produced by this test; add it", state in STATES)
        assertTrue("$page/$state: every state needs a way out", required.isNotEmpty())
        AppContainer.fakeNetwork = FakeApi(state, hold)
        compose.setContent { AppRoot(flowOf(ROUTES.getValue(page))) }
        fun missing() = required.filter { key -> compose.onAllNodesWithTag("nav:$key", useUnmergedTree = true).fetchSemanticsNodes().isEmpty() }
        // The rate limiter's delays run on the main looper, whose clock Robolectric only moves when it is idled.
        repeat(80) {
            if (missing().isEmpty()) return@repeat
            org.robolectric.shadows.ShadowLooper.idleMainLooper(250, TimeUnit.MILLISECONDS)
            Thread.sleep(50)
            compose.waitForIdle()
        }
        assertEquals("$page/$state: missing links (testTag nav:<key>)", emptyList<String>(), missing())
    }

    @Test fun tableIsComplete() {
        // Once is enough; the check is the same for every case.
        if (page != "banner" || state != "loaded") return
        val pages = contract["pages"]!!.jsonObject
        assertEquals("pages in the table vs. pages this test renders", ROUTES.keys, pages.keys)
        val links = contract["links"]!!.jsonObject.keys
        val waysOut = contract["waysOut"]!!.jsonObject.keys
        pages.forEach { (name, spec) ->
            spec.jsonObject["links"]!!.jsonArray.forEach { assertTrue("$name: unknown link $it", (it as JsonPrimitive).content in links) }
            spec.jsonObject["states"]!!.jsonObject.forEach { (s, exits) -> exits.jsonArray.forEach { assertTrue("$name/$s: unknown way out $it", (it as JsonPrimitive).content in waysOut) } }
        }
    }

    @Test fun sharedLabels() {
        if (page != "banner" || state != "loaded") return
        // Bottom tabs in this order (the app adds You after them).
        val tabs = contract["tabs"]!!.jsonArray.map { (it as JsonPrimitive).content }
        assertEquals(tabs, org.openbanners.app.ui.Tab.entries.take(tabs.size).map { it.label })
        // The texts both products show, translated in every app language.
        val texts = contract["texts"]!!.jsonObject.values.map { (it as JsonPrimitive).content } + (contract["crumbStart"] as JsonPrimitive).content
        val assets = generateSequence(File("").absoluteFile) { it.parentFile }.map { File(it, "app/src/main/assets") }.firstOrNull { it.exists() }
            ?: generateSequence(File("").absoluteFile) { it.parentFile }.map { File(it, "src/main/assets") }.first { it.exists() }
        File(assets, "i18n-app").listFiles()!!.forEach { f ->
            val app = ApiJson.parseToJsonElement(f.readText()).jsonObject
            val web = ApiJson.parseToJsonElement(File(assets, "i18n/" + f.name).readText()).jsonObject
            texts.forEach { text -> assertTrue("${f.name}: no translation for \"$text\"", app.containsKey(text) || web.containsKey(text)) }
        }
        assertEquals("All banners", org.openbanners.app.data.MapFilters.STATUS_OPTIONS.first().label)
        assertTrue(texts.contains("All banners"))
    }
}

/** Bannergress, the OpenBanners service and the rest, faked per state. */
internal class FakeApi(private val state: String, private val hold: CountDownLatch = CountDownLatch(1)) : Interceptor {
    private fun resource(name: String) = javaClass.classLoader!!.getResource(name)!!.readText()

    private val place = """{"id":"${NavigationContractTest.PLACE_ID}","longName":"Enschede","shortName":"Enschede","formattedAddress":"Enschede, Netherlands","type":"locality","numberOfBanners":94,
        "boundaryMinLatitude":52.1,"boundaryMaxLatitude":52.3,"boundaryMinLongitude":6.7,"boundaryMaxLongitude":7.0,
        "parentPlace":{"id":"overijssel-1","longName":"Overijssel","shortName":"OV","type":"administrative_area_level_1",
        "parentPlace":{"id":"netherlands-1","longName":"Netherlands","shortName":"NL","type":"country"}}}"""

    /** detail.json with a mission author, so the banner page has its agent link. */
    private val detail by lazy {
        val d = ApiJson.parseToJsonElement(resource("detail.json")).jsonObject
        val missions = d["missions"]!!.jsonObject.mapValues { (_, m) ->
            JsonObject(m.jsonObject + ("author" to buildJsonObject { put("name", "TestAgent"); put("faction", "enlightened") }))
        }
        JsonObject(d + ("missions" to JsonObject(missions))).toString()
    }

    override fun intercept(chain: Interceptor.Chain): Response {
        val req = chain.request()
        val url = req.url
        val host = url.host
        val path = url.encodedPath
        fun answer(code: Int, body: String = "") = Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(code).message("fake")
            .body(body.toResponseBody("application/json".toMediaType())).build()

        val bannergress = host == "api.bannergress.com"
        val service = host.endsWith("openbanners.org") && path.startsWith("/_openbanners/")
        // The page's own data: Bannergress, and the plan service for plans.
        val primary = bannergress || (service && path.contains("/plans/"))
        if (primary && state == "loading") { hold.await(60, TimeUnit.SECONDS); throw UnknownHostException("held") }
        if (primary && state == "offline") throw UnknownHostException(host)
        if (service) return when {
            path.contains("/plans/") -> if (state == "notFound") answer(404, """{"error":"not_found","message":"Plan not found."}""")
                else answer(200, """{"id":"plan-1","title":"Test plan","banners":[],"items":[]}""")
            path.contains("/banners/") -> answer(200, """{"answers":[]}""")
            else -> answer(404, "{}")
        }
        if (!bannergress) return answer(if (host.contains("nominatim")) 200 else 404, if (host.contains("nominatim")) "[]" else "")
        return when {
            path.startsWith("/places/") -> if (state == "notFound") answer(404) else answer(200, place)
            path == "/places" -> answer(200, when {
                state == "noResults" -> "[]"
                // Places inside the place (its \"related\" links).
                url.queryParameter("parentPlaceId") != null -> """[{"id":"centrum-1","longName":"Centrum","shortName":"Centrum","type":"sublocality","numberOfBanners":3}]"""
                else -> "[$place]"
            })
            path.startsWith("/bnrs/pictures") -> answer(404)
            path.startsWith("/bnrs/") -> if (state == "notFound") answer(404) else answer(200, detail)
            path == "/bnrs" -> when {
                url.queryParameter("author") != null && state == "signedOut401" -> answer(401)
                state == "noResults" -> answer(200, "[]")
                else -> answer(200, resource("list.json"))
            }
            else -> answer(404)
        }
    }
}

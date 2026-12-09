package org.openbanners.app.rerouter

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.openbanners.app.data.ApiJson
import org.openbanners.app.data.BannerDetail

/**
 * The Kotlin rerouter against the website's JavaScript (expected results made by tools/rerouter-parity with node:
 * build.mjs bundles the website's own umm.js + routeGenerator.js, make-expected.mjs runs them on the fixtures).
 * Routes must match portal for portal, and the summaries number for number.
 */
class RerouterParityTest {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private fun resource(path: String): String =
        javaClass.getResource("/rerouter/" + path)?.readText() ?: error("missing test resource " + path)

    private fun resourceNames(dir: String): List<String> =
        java.io.File(javaClass.getResource("/rerouter/" + dir)!!.toURI()).listFiles()!!.map { it.name }.sorted()

    private fun num(e: JsonElement?): Double = when (e) {
        null, is JsonNull -> Double.NaN
        else -> e.jsonPrimitive.content.toDouble()
    }

    private fun assertSameNumber(message: String, expected: JsonElement?, actual: Double) {
        if (expected == null || expected is JsonNull) {
            assertTrue(message + ": expected non-finite, got " + actual, !actual.isFinite())
            return
        }
        val e = num(expected)
        if (e != actual) fail(message + ": expected " + e + " but was " + actual)
    }

    /** Compares an expected JSON value (from JavaScript) with the Kotlin value encoded as JSON. */
    private fun assertJsonMatches(path: String, expected: JsonElement?, actual: JsonElement?) {
        when (expected) {
            null, is JsonNull -> assertTrue(path + ": expected null, was " + actual, actual == null || actual is JsonNull)
            is JsonObject -> {
                val a = actual as? JsonObject ?: return fail(path + ": expected object, was " + actual)
                expected.forEach { (k, v) -> assertJsonMatches(path + "." + k, v, a[k]) }
            }
            is JsonArray -> {
                val a = actual as? JsonArray ?: return fail(path + ": expected array, was " + actual)
                assertEquals(path + " size", expected.size, a.size)
                expected.forEachIndexed { i, v -> assertJsonMatches(path + "[" + i + "]", v, a[i]) }
            }
            is JsonPrimitive -> {
                val a = actual as? JsonPrimitive ?: return fail(path + ": expected " + expected + ", was " + actual)
                when {
                    expected.isString -> assertEquals(path, expected.content, a.content)
                    expected.booleanOrNull != null -> assertEquals(path, expected.booleanOrNull, a.booleanOrNull)
                    else -> assertSameNumber(path, expected, a.content.toDouble())
                }
            }
        }
    }

    @Test
    fun mathAndSortMatchV8() {
        val ref = ApiJson.parseToJsonElement(resource("expected/math.json")).jsonObject
        val cases = ref["cases"]!!.jsonArray
        val results = ref["results"]!!.jsonArray
        cases.forEachIndexed { i, c ->
            val a = num(c.jsonArray[0])
            val b = num(c.jsonArray[1])
            val r = results[i].jsonArray
            val actual = doubleArrayOf(Js.sin(a), Js.cos(a), Js.atan2(a, b), Js.hypot(a, b), a * a, Js.round(a), a % b, Math.sqrt(Math.abs(a)))
            val names = listOf("sin", "cos", "atan2", "hypot", "square", "round", "mod", "sqrt")
            actual.forEachIndexed { j, v -> assertSameNumber(names[j] + "(" + a + ", " + b + ")", r[j], v) }
        }
        ref["fixed"]!!.jsonArray.forEach { row ->
            val x = num(row.jsonArray[0])
            assertEquals("toFixed(1) of " + x, row.jsonArray[1].jsonPrimitive.content, Js.toFixed(x, 1))
            assertEquals("toFixed(3) of " + x, row.jsonArray[2].jsonPrimitive.content, Js.toFixed(x, 3))
            assertEquals("toFixed(6) of " + x, row.jsonArray[3].jsonPrimitive.content, Js.toFixed(x, 6))
        }
        ref["sorts"]!!.jsonArray.forEach { s ->
            val values = s.jsonObject["values"]!!.jsonArray.map { num(it) }
            val tolerance = Js.sort(values.indices.toMutableList()) { l, r ->
                if (Math.abs(values[l] - values[r]) > 0.25) values[l] - values[r] else (r - l).toDouble()
            }
            assertEquals("tolerance sort of " + values.size, s.jsonObject["tolerance"]!!.jsonArray.map { it.jsonPrimitive.int }, tolerance)
            val nan = Js.sort(values.indices.toMutableList()) { l, r ->
                if (values[l] > 4 && values[r] > 4) Double.NaN else values[l] - values[r]
            }
            assertEquals("NaN sort of " + values.size, s.jsonObject["nan"]!!.jsonArray.map { it.jsonPrimitive.int }, nan)
        }
    }

    @Test
    fun ummImportMatchesWebsite() {
        resourceNames("umm").forEach { file ->
            val imported = UmmImport.parse(resource("umm/" + file), file, now = 0)
            val expected = ApiJson.parseToJsonElement(resource("expected/import-" + file.removeSuffix(".umm.json") + ".json")).jsonObject
            assertJsonMatches(file + ".portalPool", expected["portalPool"], json.encodeToJsonElement(kotlinx.serialization.builtins.ListSerializer(PoolPortal.serializer()), imported.portalPool))
            assertJsonMatches(file + ".importSummary", expected["importSummary"], json.encodeToJsonElement(ImportSummary.serializer(), imported.importSummary))
            assertJsonMatches(file + ".metadata", expected["metadata"], json.encodeToJsonElement(DraftMetadata.serializer(), imported.metadata))
            assertJsonMatches(file + ".importedMissionSet", expected["importedMissionSet"], json.encodeToJsonElement(ImportedMissionSet.serializer(), imported.importedMissionSet))
            assertEquals(file + " start", expected["selectedStartPortalKey"]!!.jsonPrimitive.content, imported.selectedStartPortalKey)
        }
    }

    @Test
    fun bannerConversionMatchesFixtures() {
        listOf("enschede-downtown-46e6", "diversity-of-twente-2266", "james-webb-space-telescope-d323", "rooftop-dreamer-a5c6").forEach { id ->
            val banner = ApiJson.decodeFromString(BannerDetail.serializer(), resource("banners/" + id + ".json"))
            val fromApp = UmmImport.parse(BannerToUmm.convertToText(banner), "x", 0)
            val fromFixture = UmmImport.parse(resource("umm/" + id + ".umm.json"), "x", 0)
            assertEquals(id, fromFixture, fromApp)
        }
    }

    private fun draftFor(scenario: JsonObject): RerouterDraft {
        val file = scenario["umm"]!!.jsonPrimitive.content
        val imported = UmmImport.parse(resource("umm/" + file), file, now = 1)
        val pool = imported.portalPool
        fun keys(name: String) = scenario[name]?.jsonArray?.map { pool[it.jsonPrimitive.int].portalKey } ?: emptyList()
        val o = scenario["routeOptions"]?.jsonObject
        var options = imported.routeOptions.normalized()
        if (o != null) {
            options = options.copy(
                loopClosureMode = o["loopClosureMode"]?.jsonPrimitive?.content ?: options.loopClosureMode,
                minLoopDistanceMeters = o["minLoopDistanceMeters"]?.jsonPrimitive?.doubleOrNull ?: options.minLoopDistanceMeters,
                maxLoopDistanceMeters = o["maxLoopDistanceMeters"]?.jsonPrimitive?.doubleOrNull ?: options.maxLoopDistanceMeters,
                maxSingleHopMeters = o["maxSingleHopMeters"]?.jsonPrimitive?.doubleOrNull ?: options.maxSingleHopMeters,
                nearRouteCaptureMeters = o["nearRouteCaptureMeters"]?.jsonPrimitive?.doubleOrNull ?: options.nearRouteCaptureMeters,
            )
        }
        val historyLength = scenario["historyLength"]?.jsonPrimitive?.intOrNull ?: 0
        val draft = RerouterDraft(
            id = "draft-1", createdAt = 1, updatedAt = 1,
            source = imported.source.copy(importedAt = 1),
            metadata = imported.metadata.copy(missionCount = scenario["missionCount"]?.jsonPrimitive?.intOrNull ?: imported.metadata.missionCount),
            importedMissionSet = imported.importedMissionSet,
            portalPool = pool,
            importSummary = imported.importSummary,
            excludedPortalKeys = keys("excluded"),
            requiredPortalKeys = keys("required"),
            selectedStartPortalKey = scenario["start"]?.let { pool[it.jsonPrimitive.int].portalKey } ?: imported.selectedStartPortalKey,
            selectedEndPortalKey = scenario["end"]?.let { pool[it.jsonPrimitive.int].portalKey },
            routeOptions = options,
            routeHistory = List(historyLength) { RouteHistoryEntry(id = "h" + it, createdAt = 0, label = "") },
        )
        return RerouterWorkspace.finalize(draft, 1)
    }

    @Test
    fun routesMatchWebsite() {
        val files = resourceNames("expected").filter { it.startsWith("route-") }
        assertTrue("no expected routes", files.isNotEmpty())
        files.forEach { file ->
            val expected = ApiJson.parseToJsonElement(resource("expected/" + file)).jsonObject
            val scenario = expected["scenario"]!!.jsonObject
            val result = expected["result"]!!.jsonObject
            val name = scenario["name"]!!.jsonPrimitive.content
            val draft = draftFor(scenario)
            val started = System.currentTimeMillis()
            val outcome = runCatching {
                RouteGenerator.generate(
                    draft,
                    now = scenario["now"]?.jsonPrimitive?.longOrNull ?: 1765300000000L,
                    seedOffset = scenario["seedOffset"]?.jsonPrimitive?.longOrNull ?: 0L,
                    maxContinuousSearchBatches = scenario["maxContinuousSearchBatches"]?.jsonPrimitive?.intOrNull ?: Int.MAX_VALUE,
                )
            }
            println("rerouter parity " + name + ": " + (System.currentTimeMillis() - started) + " ms")
            if (result["ok"]!!.jsonPrimitive.booleanOrNull == true) {
                val route = outcome.getOrElse { fail(name + " threw " + it); return@forEach }
                assertEquals(name + " portal order", result["portalOrder"]!!.jsonArray.map { it.jsonPrimitive.content }, route.portalOrder)
                assertEquals(name + " id", result["id"]!!.jsonPrimitive.content, route.id)
                assertJsonMatches(name + ".metadata", result["metadata"], json.encodeToJsonElement(RouteMetadata.serializer(), route.metadata))
                assertJsonMatches(name + ".summary", result["summary"], json.encodeToJsonElement(RouteSummary.serializer(), route.summary))
                assertJsonMatches(name + ".bounds", result["bounds"], route.bounds?.let { json.encodeToJsonElement(RouteBounds.serializer(), it) })
                assertEquals(name + " mission titles", result["missionTitles"]!!.jsonArray.map { it.jsonPrimitive.content }, route.missions.map { it.title })
                assertEquals(name + " UMM title format", result["ummTitleFormat"]!!.jsonPrimitive.content,
                    RouteGenerator.buildUmmMissionSet(route, draft)["titleFormat"]!!.jsonPrimitive.content)
            } else {
                val error = outcome.exceptionOrNull() ?: fail(name + " should fail with " + result["error"])
                assertEquals(name + " error", result["error"]!!.jsonPrimitive.content, (error as Throwable).message)
            }
        }
    }
}

package org.openbanners.app.rerouter

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

/** Port of umm.js parseUmmMissionSet(): reads an Ultimate Mission Maker export into a portal pool. */
object UmmImport {
    private val json = Json

    private fun isNumber(p: JsonPrimitive) = p !is JsonNull && !p.isString && p.booleanOrNull == null

    /** JS Number(value) for a parsed JSON value; null element = undefined (NaN). */
    internal fun toNumber(element: JsonElement?): Double = when (element) {
        null -> Double.NaN
        is JsonNull -> 0.0
        is JsonPrimitive -> when {
            element.isString -> Js.stringToNumber(element.content)
            element.booleanOrNull != null -> if (element.booleanOrNull == true) 1.0 else 0.0
            else -> element.content.toDoubleOrNull() ?: Double.NaN
        }
        is JsonArray -> Js.stringToNumber(arrayToString(element))
        is JsonObject -> Double.NaN
    }

    private fun arrayToString(array: JsonArray): String = array.joinToString(",") { e ->
        when (e) {
            is JsonNull -> ""
            is JsonPrimitive -> e.content
            is JsonArray -> arrayToString(e)
            is JsonObject -> "[object Object]"
        }
    }

    /** Boolean(value). */
    private fun truthy(element: JsonElement?): Boolean = when (element) {
        null, is JsonNull -> false
        is JsonPrimitive -> when {
            element.isString -> element.content.isNotEmpty()
            element.booleanOrNull != null -> element.booleanOrNull == true
            else -> element.content.toDoubleOrNull().let { it != null && it != 0.0 && !it.isNaN() }
        }
        else -> true
    }

    private fun stringOrNull(element: JsonElement?): String? =
        (element as? JsonPrimitive)?.takeIf { it.isString }?.content

    private fun finiteNumberOrNull(element: JsonElement?): Double? =
        (element as? JsonPrimitive)?.takeIf { isNumber(it) }?.content?.toDoubleOrNull()?.takeIf { it.isFinite() }

    private fun normalizeTitle(value: JsonElement?, fallback: String): String {
        val s = stringOrNull(value) ?: return fallback
        val trimmed = Js.trim(s)
        return if (trimmed.isNotEmpty()) trimmed else fallback
    }

    private fun richness(p: PoolPortal): Int {
        var score = 0
        if (!p.guid.isNullOrEmpty()) score += 4
        if (!p.imageUrl.isNullOrEmpty()) score += 2
        if (p.description.isNotEmpty()) score += 1
        return score
    }

    private fun mergePortals(existing: PoolPortal, next: PoolPortal): PoolPortal {
        val preferred = if (richness(next) > richness(existing)) next else existing
        val secondary = if (preferred === existing) next else existing
        val earliest = if (existing.sourceOrderIndex <= next.sourceOrderIndex) existing else next
        return preferred.copy(
            portalKey = existing.portalKey,
            guid = preferred.guid.takeUnless { it.isNullOrEmpty() } ?: secondary.guid.takeUnless { it.isNullOrEmpty() },
            imageUrl = preferred.imageUrl.takeUnless { it.isNullOrEmpty() } ?: secondary.imageUrl.takeUnless { it.isNullOrEmpty() },
            description = preferred.description.ifEmpty { secondary.description },
            title = preferred.title.ifEmpty { secondary.title.ifEmpty { "Untitled portal" } },
            latitude = preferred.latitude,
            longitude = preferred.longitude,
            isImportedStartPoint = existing.isImportedStartPoint || next.isImportedStartPoint,
            sourceMissionIndex = earliest.sourceMissionIndex,
            sourceMissionTitle = earliest.sourceMissionTitle.takeUnless { it.isNullOrEmpty() } ?: preferred.sourceMissionTitle,
            sourceStepIndex = earliest.sourceStepIndex,
            sourceOrderIndex = earliest.sourceOrderIndex,
        )
    }

    private fun identityKeys(p: PoolPortal): List<String> {
        val lat = Js.toFixed(p.latitude, 6)
        val lng = Js.toFixed(p.longitude, 6)
        val title = Js.trim(p.title).lowercase()
        val keys = ArrayList<String>(3)
        if (!p.guid.isNullOrEmpty()) keys += "guid:" + p.guid
        keys += "coord:" + lat + ":" + lng
        keys += "coord-title:" + lat + ":" + lng + ":" + title
        return keys
    }

    private fun pickInitialMissionCount(rawValue: Double, uniquePortalCount: Int): Int {
        val normalizedMax = Umm.normalizedMissionCountLimit(uniquePortalCount)
        if (normalizedMax < Umm.MINIMUM_MISSION_COUNT) return 0
        if (rawValue.isFinite() && rawValue >= Umm.MINIMUM_MISSION_COUNT && rawValue % Umm.PORTALS_PER_MISSION == 0.0 && rawValue <= normalizedMax) {
            return rawValue.toInt()
        }
        if (Umm.DEFAULT_MISSION_COUNT <= normalizedMax) return Umm.DEFAULT_MISSION_COUNT
        return normalizedMax
    }

    /** Throws [RerouteException] with the website's messages. */
    fun parse(text: String, fileName: String = "imported-banner.json", now: Long = System.currentTimeMillis()): ImportedDraft {
        val parsed: JsonElement = try {
            json.parseToJsonElement(text)
        } catch (e: Exception) {
            throw RerouteException("Invalid JSON: {details}", mapOf("details" to (e.message ?: "")))
        }
        val root = when (parsed) {
            is JsonObject -> parsed
            is JsonArray -> null
            else -> throw RerouteException("The imported file must contain a JSON object.")
        }
        val missions = root?.get("missions") as? JsonArray
        if (missions == null || missions.isEmpty()) throw RerouteException("The imported UMM file does not contain any missions.")

        var importedPortalCount = 0
        var duplicatePortalCount = 0
        var invalidPortalCount = 0
        val uniquePortals = ArrayList<PoolPortal>()
        val aliasToIndex = HashMap<String, Int>()
        var traversalIndex = 0

        missions.forEachIndexed { missionIndex, mission ->
            val missionObj = mission as? JsonObject
            val missionTitle = stringOrNull(missionObj?.get("missionTitle"))?.let { Js.trim(it) } ?: ""
            val missionPortals = missionObj?.get("portals") as? JsonArray ?: JsonArray(emptyList())
            missionPortals.forEachIndexed { stepIndex, portalEl ->
                importedPortalCount += 1
                val portal = portalEl as? JsonObject
                val location = portal?.get("location") as? JsonObject
                val latitude = toNumber(location?.get("latitude"))
                val longitude = toNumber(location?.get("longitude"))
                val title = normalizeTitle(portal?.get("title"), "Portal " + (missionIndex + 1) + "-" + (stepIndex + 1))
                if (!latitude.isFinite() || !longitude.isFinite()) {
                    invalidPortalCount += 1
                    traversalIndex += 1
                    return@forEachIndexed
                }
                val normalized = PoolPortal(
                    portalKey = "portal-" + (traversalIndex + 1),
                    guid = stringOrNull(portal?.get("guid"))?.let { Js.trim(it) }?.ifEmpty { null },
                    title = title,
                    latitude = latitude,
                    longitude = longitude,
                    imageUrl = stringOrNull(portal?.get("imageUrl"))?.let { Js.trim(it) }?.ifEmpty { null },
                    description = stringOrNull(portal?.get("description"))?.let { Js.trim(it) } ?: "",
                    isImportedStartPoint = truthy(portal?.get("isStartPoint")),
                    sourceMissionIndex = missionIndex,
                    sourceStepIndex = stepIndex,
                    sourceMissionTitle = missionTitle.ifEmpty { null },
                    sourceOrderIndex = traversalIndex,
                )
                val keys = identityKeys(normalized)
                val existingIndex = keys.firstNotNullOfOrNull { aliasToIndex[it] }
                if (existingIndex != null) {
                    duplicatePortalCount += 1
                    uniquePortals[existingIndex] = mergePortals(uniquePortals[existingIndex], normalized)
                    identityKeys(uniquePortals[existingIndex]).forEach { aliasToIndex[it] = existingIndex }
                    traversalIndex += 1
                    return@forEachIndexed
                }
                val nextIndex = uniquePortals.size
                uniquePortals += normalized
                keys.forEach { aliasToIndex[it] = nextIndex }
                traversalIndex += 1
            }
        }

        val sortedPortals = Js.sort(uniquePortals) { a, b -> (a.sourceOrderIndex - b.sourceOrderIndex).toDouble() }
        val plannedRaw = root!!["plannedBannerLength"]
        val rawMissionCount = if (plannedRaw == null || plannedRaw is JsonNull) missions.size.toDouble() else toNumber(plannedRaw)
        val initialMissionCount = pickInitialMissionCount(rawMissionCount, sortedPortals.size)
        if (sortedPortals.isEmpty()) throw RerouteException("The imported UMM file does not contain any usable portals.")
        if (initialMissionCount == 0) {
            throw RerouteException("This banner does not contain enough unique portals to build a reroute with 6 missions.")
        }
        val initialStart = sortedPortals.firstOrNull { it.isImportedStartPoint } ?: sortedPortals[0]
        val missionSetName = stringOrNull(root["missionSetName"])
        val missionSetDescription = stringOrNull(root["missionSetDescription"])
        return ImportedDraft(
            source = DraftSource("umm", fileName, finiteNumberOrNull(root["fileFormatVersion"]), now),
            metadata = DraftMetadata(
                title = normalizeTitle(root["missionSetName"], "Rerouted Banner"),
                description = missionSetDescription ?: "",
                missionCount = initialMissionCount,
            ),
            importedMissionSet = ImportedMissionSet(
                missionSetName = missionSetName,
                missionSetDescription = missionSetDescription,
                titleFormat = stringOrNull(root["titleFormat"]),
                plannedBannerLength = finiteNumberOrNull(root["plannedBannerLength"]),
                importedMissionCount = missions.size,
            ),
            portalPool = sortedPortals,
            importSummary = ImportSummary(
                importedMissionCount = missions.size,
                importedPortalCount = importedPortalCount,
                uniquePortalCount = sortedPortals.size,
                activePortalCount = sortedPortals.size,
                duplicatePortalCount = duplicatePortalCount,
                invalidPortalCount = invalidPortalCount,
                excludedPortalCount = 0,
            ),
            selectedStartPortalKey = initialStart.portalKey,
            selectedEndPortalKey = null,
            routeOptions = RouteOptions().normalized(),
        )
    }
}

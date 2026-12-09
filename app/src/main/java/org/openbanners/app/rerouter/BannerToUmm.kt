package org.openbanners.app.rerouter

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.openbanners.app.data.BannerDetail

/**
 * A Bannergress banner as a UMM mission set, so a banner opened in the app can be rerouted without a UMM export
 * (app extra: on the website you import a UMM file). Same conversion as tools/rerouter-parity/banner-to-umm.mjs.
 */
object BannerToUmm {
    fun convert(banner: BannerDetail): JsonObject {
        val missions = banner.orderedMissions
        var first = true
        val missionJson = missions.map { mission ->
            val portals = mission.steps.filter { it.poi != null }.map { step ->
                val poi = step.poi!!
                val located = poi.latitude != null && poi.longitude != null && poi.type != "unavailable"
                val portal = JsonObject(
                    linkedMapOf<String, JsonElement>(
                        "guid" to (poi.id?.let { JsonPrimitive(it) } ?: JsonNull),
                        "title" to JsonPrimitive(poi.title ?: ""),
                        "description" to JsonPrimitive(""),
                        "imageUrl" to (poi.picture?.let { JsonPrimitive(it) } ?: JsonNull),
                        "isOrnamented" to JsonPrimitive(false),
                        "isStartPoint" to JsonPrimitive(first),
                        "location" to if (located) {
                            JsonObject(mapOf("latitude" to JsonPrimitive(poi.latitude!!), "longitude" to JsonPrimitive(poi.longitude!!)))
                        } else JsonNull,
                        "type" to JsonPrimitive("PORTAL"),
                        "objective" to JsonObject(mapOf("type" to JsonPrimitive(if (step.objective == "enterPassphrase") "PASSPHRASE" else "HACK_PORTAL"))),
                    ),
                )
                first = false
                portal
            }
            JsonObject(
                linkedMapOf(
                    "missionTitle" to JsonPrimitive(mission.title ?: ""),
                    "missionDescription" to JsonPrimitive(mission.description ?: ""),
                    "portals" to JsonArray(portals),
                ),
            )
        }
        return JsonObject(
            linkedMapOf(
                "fileFormatVersion" to JsonPrimitive(2),
                "missionSetName" to JsonPrimitive(banner.title ?: ""),
                "missionSetDescription" to JsonPrimitive(banner.description ?: ""),
                "currentMission" to JsonPrimitive(0),
                "plannedBannerLength" to JsonPrimitive(missions.size),
                "missions" to JsonArray(missionJson),
            ),
        )
    }

    fun convertToText(banner: BannerDetail): String = convert(banner).toString()
}

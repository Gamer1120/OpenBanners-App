package org.openbanners.app.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.put
import org.openbanners.app.i18n.tk

/** The website's banner list filters (src/bannerFilters.js): list state, offline, mission count and km. */
@Serializable
data class BannerFilters(
    val showOffline: Boolean = false,
    val showHidden: Boolean = false,
    val todoOnly: Boolean = false,
    val hideDone: Boolean = false,
    /** "preset" (minMissions: 0, 6, 12, 18) or "custom" (customMin/customMax, empty = no limit). */
    val missionsMode: String = "preset",
    val minMissions: Int = 0,
    val customMinMissions: String = "",
    val customMaxMissions: String = "",
    /** Empty = no limit. Presets set only maxKm (5, 10, 15, 20). */
    val minKm: String = "",
    val maxKm: String = "",
) {
    fun missionBounds(): Pair<Int?, Int?> = if (missionsMode == "custom") parseMissions(customMinMissions) to parseMissions(customMaxMissions)
        else (minMissions.takeIf { it > 0 }) to null

    fun kmBounds(): Pair<Double?, Double?> = parseKm(minKm) to parseKm(maxKm)

    val hasMissionFilter: Boolean get() = missionBounds().let { it.first != null || it.second != null }
    val hasKmFilter: Boolean get() = kmBounds().let { (min, max) -> (min != null && min > 0) || max != null }

    /** countActiveBannerFilters with the default "hide" done-filter mode. */
    fun activeCount(includeListState: Boolean = true): Int = listOf(
        showOffline, includeListState && showHidden, includeListState && todoOnly, includeListState && hideDone, hasMissionFilter, hasKmFilter,
    ).count { it }

    fun matchesNumbers(b: BannerSummary): Boolean {
        val (minKm, maxKm) = kmBounds()
        if ((minKm != null && minKm > 0) || maxKm != null) {
            val m = b.lengthMeters ?: return false
            if (minKm != null && m < minKm * 1000) return false
            if (maxKm != null && m >= maxKm * 1000) return false
        }
        val (minM, maxM) = missionBounds()
        if (minM != null && b.numberOfMissions < minM) return false
        if (maxM != null && b.numberOfMissions > maxM) return false
        return true
    }

    /** applyBannerFilters + the number filters, for a banner with its (effective) list type. */
    fun matches(b: BannerSummary, keepHiddenId: String? = null): Boolean {
        val lt = ListType.fromApi(b.listType)
        if (!showOffline && b.numberOfDisabledMissions > 0) return false
        if (!showHidden && lt == ListType.HIDDEN && b.id != keepHiddenId) return false
        if (hideDone && lt == ListType.DONE) return false
        if (todoOnly && lt != ListType.TODO) return false
        return matchesNumbers(b)
    }

    /** isPastKilometerFilter: paging sorted by length can stop once past the km limit. */
    fun isPastKm(last: BannerSummary?, ascending: Boolean): Boolean {
        val m = last?.lengthMeters ?: return false
        val (min, max) = kmBounds()
        return if (ascending) max != null && m >= max * 1000 else min != null && min > 0 && m < min * 1000
    }

    companion object {
        val PRESET_MISSIONS = listOf(0, 6, 12, 18)
        val PRESET_MAX_KM = listOf(5, 10, 15, 20)
        fun parseMissions(v: String?): Int? = v?.trim()?.takeIf { it.isNotEmpty() }?.toDoubleOrNull()?.let { kotlin.math.floor(it).toInt().coerceAtLeast(0) }
        fun parseKm(v: String?): Double? = v?.trim()?.replace(',', '.')?.takeIf { it.isNotEmpty() }?.toDoubleOrNull()?.coerceAtLeast(0.0)
    }
}

/** The discovery map's filters (src/components/discoveryMap/mapFilters.js), same JSON as the synced "mapFilters" setting. */
data class MapFilters(
    val missions: String = "any",
    val status: String = "hideDone",
    val distance: String = "any",
    val distMin: Double? = null,
    val distMax: Double? = null,
) {
    data class Option(val id: String, val label: String, val value: Int? = null)

    fun normalized(): MapFilters = MapFilters(
        missions = MISSION_OPTIONS.find { it.id == missions }?.id ?: "any",
        status = STATUS_OPTIONS.find { it.id == status }?.id ?: "hideDone",
        distance = DISTANCE_OPTIONS.find { it.id == distance }?.id ?: "any",
        distMin = distMin?.takeIf { it.isFinite() && it >= 0 }, distMax = distMax?.takeIf { it.isFinite() && it >= 0 },
    )

    /** signedOutMapFilters: without an account there are no list states to filter. */
    fun forSignedIn(signedIn: Boolean) = normalized().let { if (signedIn || it.status != "hideDone") it else it.copy(status = "all") }

    fun activeCount(): Int {
        val n = normalized()
        val dist = if (n.distance == "custom") n.distMin != null || n.distMax != null else n.distance != "any"
        return listOf(n.missions != "any", n.status != "all", dist).count { it }
    }

    fun apply(banners: List<BannerSummary>): List<BannerSummary> {
        val n = normalized()
        val min = MISSION_OPTIONS.first { it.id == n.missions }.value
        var minM: Double? = null
        var maxM: Double? = null
        if (n.distance == "custom") { minM = n.distMin?.times(1000); maxM = n.distMax?.times(1000) }
        else if (n.distance != "any") maxM = DISTANCE_OPTIONS.first { it.id == n.distance }.value!! * 1000.0
        return banners.filter { b ->
            val lt = ListType.fromApi(b.listType)
            // The map never shows Hidden banners (website discoveryMap/mapStatus.js withStatus).
            if (lt == ListType.HIDDEN) return@filter false
            if (n.status == "todo" && lt != ListType.TODO) return@filter false
            if (n.status == "hideDone" && lt == ListType.DONE) return@filter false
            if (minM != null || maxM != null) {
                val m = b.lengthMeters ?: return@filter false
                if (minM != null && m < minM) return@filter false
                if (maxM != null && m >= maxM) return@filter false
            }
            if (min != null && b.numberOfMissions < min) return@filter false
            true
        }
    }

    /** Website filterSummary: the label each chip on the map shows (translation keys; custom distance is literal). */
    fun statusLabel(): String = STATUS_OPTIONS.first { it.id == normalized().status }.label
    fun missionsLabel(): String = MISSION_OPTIONS.first { it.id == normalized().missions }.label
    fun distanceLabel(): String {
        val n = normalized()
        if (n.distance != "custom") return DISTANCE_OPTIONS.first { it.id == n.distance }.label
        fun km(v: Double) = if (v % 1.0 == 0.0) v.toLong().toString() else v.toString()
        return when {
            n.distMin != null && n.distMax != null -> "${km(n.distMin)}–${km(n.distMax)} km"
            n.distMin != null -> "≥ ${km(n.distMin)} km"
            n.distMax != null -> "< ${km(n.distMax)} km"
            else -> DISTANCE_OPTIONS.first().label
        }
    }
    val statusActive get() = normalized().status != "all"
    val missionsActive get() = normalized().missions != "any"
    val distanceActive get() = normalized().let { if (it.distance == "custom") it.distMin != null || it.distMax != null else it.distance != "any" }

    fun toJson(): JsonObject = buildJsonObject {
        val n = normalized()
        put("missions", n.missions); put("status", n.status); put("distance", n.distance)
        put("distMin", n.distMin?.let { JsonPrimitive(it) } ?: JsonNull)
        put("distMax", n.distMax?.let { JsonPrimitive(it) } ?: JsonNull)
    }

    companion object {
        val MISSION_OPTIONS = listOf(Option("any", tk("Any missions"))) + listOf(6, 12, 18, 24, 30).map { Option("$it+", "$it+", it) }
        val STATUS_OPTIONS = listOf(Option("all", tk("All banners")), Option("todo", tk("To do only")), Option("hideDone", tk("Hide Done")))
        val DISTANCE_OPTIONS = listOf(Option("any", tk("Any distance"))) + listOf(5, 10, 15, 20).map { Option("lt$it", "< $it km", it) } + Option("custom", "Custom")

        fun fromJson(e: JsonElement?): MapFilters {
            val o = e as? JsonObject ?: return MapFilters()
            fun s(k: String) = (o[k] as? JsonPrimitive)?.takeIf { it.isString }?.content
            fun d(k: String) = (o[k] as? JsonPrimitive)?.doubleOrNull
            return MapFilters(s("missions") ?: "any", s("status") ?: "hideDone", s("distance") ?: "any", d("distMin"), d("distMax")).normalized()
        }
    }
}

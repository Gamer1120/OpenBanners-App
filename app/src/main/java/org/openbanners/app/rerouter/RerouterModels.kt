package org.openbanners.app.rerouter

import kotlinx.serialization.Serializable

/** Port of the website's src/bannerRerouter/umm.js constants and route options. */
object Umm {
    const val PORTALS_PER_MISSION = 6
    const val DEFAULT_MISSION_COUNT = 12
    const val MINIMUM_MISSION_COUNT = 6
    const val LOOP_CLOSURE_MODE_STRICT = "strict"
    const val LOOP_CLOSURE_MODE_PREFER = "prefer"
    const val LOOP_CLOSURE_MODE_NO_LOOP = "no-loop"
    const val LOOP_CLOSURE_MODE_ALLOW_OPEN = "allow-open"

    fun normalizeLoopClosureMode(value: String?): String = when (value) {
        LOOP_CLOSURE_MODE_STRICT, LOOP_CLOSURE_MODE_NO_LOOP -> value
        LOOP_CLOSURE_MODE_ALLOW_OPEN -> LOOP_CLOSURE_MODE_NO_LOOP
        else -> LOOP_CLOSURE_MODE_PREFER
    }

    fun normalizeMissionCount(value: Int?, fallback: Int = DEFAULT_MISSION_COUNT): Int =
        if (value != null && value >= MINIMUM_MISSION_COUNT && value % PORTALS_PER_MISSION == 0) value else fallback

    /** Largest mission count (a multiple of 6) that [portalCount] portals allow; the page's mission-count limit. */
    fun normalizedMissionCountLimit(portalCount: Int): Int {
        val maxMissionCount = portalCount / PORTALS_PER_MISSION
        return maxMissionCount - (maxMissionCount % PORTALS_PER_MISSION)
    }
}

private fun positiveOrNull(value: Double?): Double? = if (value == null || !value.isFinite() || value <= 0) null else value

/** Route options as the website stores them (umm.js DEFAULT_ROUTE_OPTIONS). */
@Serializable
data class RouteOptions(
    val targetStyle: String = "similar",
    val optimizeFor: String = "balanced",
    val preferLoopClosure: Boolean = true,
    val loopClosureMode: String = Umm.LOOP_CLOSURE_MODE_PREFER,
    val maxSingleHopMeters: Double = 450.0,
    val nearRouteCaptureMeters: Double = 30.0,
    val preserveImportedShapeBias: Double = 0.5,
    val minLoopDistanceMeters: Double? = null,
    val maxLoopDistanceMeters: Double? = null,
) {
    /** normalizeRouteOptions(). */
    fun normalized(): RouteOptions = copy(
        loopClosureMode = Umm.normalizeLoopClosureMode(loopClosureMode),
        maxSingleHopMeters = positiveOrNull(maxSingleHopMeters) ?: 450.0,
        nearRouteCaptureMeters = positiveOrNull(nearRouteCaptureMeters) ?: 30.0,
        preserveImportedShapeBias = if (preserveImportedShapeBias.isFinite()) preserveImportedShapeBias else 0.5,
        minLoopDistanceMeters = positiveOrNull(minLoopDistanceMeters),
        maxLoopDistanceMeters = positiveOrNull(maxLoopDistanceMeters),
    )
}

/** One unique portal of the imported pool (umm.js normalizedPortal). */
@Serializable
data class PoolPortal(
    val portalKey: String,
    val guid: String? = null,
    val title: String,
    val latitude: Double,
    val longitude: Double,
    val imageUrl: String? = null,
    val description: String = "",
    val isImportedStartPoint: Boolean = false,
    val sourceMissionIndex: Int = 0,
    val sourceStepIndex: Int = 0,
    val sourceMissionTitle: String? = null,
    val sourceOrderIndex: Int = 0,
)

@Serializable
data class DraftSource(
    val importType: String = "umm",
    val fileName: String = "imported-banner.json",
    val fileFormatVersion: Double? = null,
    val importedAt: Long = 0,
    /** App extra: the Bannergress banner this draft was made from (Reroute this banner), so returning to it keeps the draft. */
    val bannerId: String? = null,
)

@Serializable
data class DraftMetadata(
    val title: String = "Rerouted Banner",
    val description: String = "",
    val missionCount: Int = 12,
)

@Serializable
data class ImportedMissionSet(
    val missionSetName: String? = null,
    val missionSetDescription: String? = null,
    val titleFormat: String? = null,
    val plannedBannerLength: Double? = null,
    val importedMissionCount: Int = 0,
)

@Serializable
data class ImportSummary(
    val importedMissionCount: Int = 0,
    val importedPortalCount: Int = 0,
    val uniquePortalCount: Int = 0,
    val activePortalCount: Int = 0,
    val duplicatePortalCount: Int = 0,
    val invalidPortalCount: Int = 0,
    val excludedPortalCount: Int = 0,
)

/** parseUmmMissionSet() result. */
data class ImportedDraft(
    val source: DraftSource,
    val metadata: DraftMetadata,
    val importedMissionSet: ImportedMissionSet,
    val portalPool: List<PoolPortal>,
    val importSummary: ImportSummary,
    val selectedStartPortalKey: String?,
    val selectedEndPortalKey: String?,
    val routeOptions: RouteOptions,
)

/** The rerouter's local workspace for one imported banner (the website's draft object). */
@Serializable
data class RerouterDraft(
    val id: String,
    val createdAt: Long,
    val updatedAt: Long,
    val source: DraftSource = DraftSource(),
    val metadata: DraftMetadata = DraftMetadata(),
    val importedMissionSet: ImportedMissionSet = ImportedMissionSet(),
    val portalPool: List<PoolPortal> = emptyList(),
    val importSummary: ImportSummary = ImportSummary(),
    val excludedPortalKeys: List<String> = emptyList(),
    val requiredPortalKeys: List<String> = emptyList(),
    val selectedStartPortalKey: String? = null,
    val selectedEndPortalKey: String? = null,
    val routeOptions: RouteOptions = RouteOptions(),
    val currentGeneratedRoute: GeneratedRoute? = null,
    val routeHistory: List<RouteHistoryEntry> = emptyList(),
)

/** A portal of a generated route (stripPortal()). */
data class RoutePortal(val portal: PoolPortal, val routeOrderIndex: Int) {
    val portalKey get() = portal.portalKey
    val title get() = portal.title
    val latitude get() = portal.latitude
    val longitude get() = portal.longitude
}

data class RouteMission(val id: String, val missionNumber: Int, val title: String, val portals: List<RoutePortal>)

@Serializable
data class RouteMetadata(val title: String, val description: String, val missionCount: Int, val titleFormat: String)

@Serializable
data class RouteSource(val fileName: String, val importedAt: Long)

@Serializable
data class RouteBounds(val minLatitude: Double, val maxLatitude: Double, val minLongitude: Double, val maxLongitude: Double)

/** buildRouteSummary(). */
@Serializable
data class RouteSummary(
    val missionCount: Int = 0,
    val portalCount: Int = 0,
    val importedPortalCount: Int = 0,
    val activePortalCount: Int = 0,
    val excludedPortalCount: Int = 0,
    val pathDistanceMeters: Double = 0.0,
    val pathDistanceLabel: String = "",
    val loopDistanceMeters: Double = 0.0,
    val loopDistanceLabel: String = "",
    val distanceMeters: Double = 0.0,
    val distanceLabel: String? = null,
    val distanceMode: String = "loop",
    val distanceModeLabel: String? = null,
    val targetWindowTypeLabel: String = "",
    val targetMinMeters: Double = 0.0,
    val targetMaxMeters: Double = 0.0,
    val targetWindowLabel: String = "",
    val averageHopMeters: Double = 0.0,
    val averageHopLabel: String = "",
    val maxHopMeters: Double = 0.0,
    val maxHopLabel: String = "",
    val tailGapMeters: Double = 0.0,
    val tailGapLabel: String = "",
    val targetFitScore: Double = 0.0,
    val targetFitLabel: String = "",
    val isWithinTargetWindow: Boolean = false,
    val loopClosureMode: String = Umm.LOOP_CLOSURE_MODE_PREFER,
    val requiredPortalCount: Int = 0,
    val startPortalKey: String? = null,
    val startPortalTitle: String = "Unavailable",
    val endPortalKey: String? = null,
    val endPortalTitle: String = "Unavailable",
)

/**
 * A generated reroute. Stored compactly like the website (compactRouteSnapshot: portal order + metadata + summary)
 * and rebuilt from the portal pool on load ([inflate]).
 */
@Serializable
data class GeneratedRoute(
    val id: String,
    val createdAt: Long,
    val metadata: RouteMetadata,
    val source: RouteSource? = null,
    val routeOptions: RouteOptions = RouteOptions(),
    val portalOrder: List<String>,
    val summary: RouteSummary = RouteSummary(),
    val bounds: RouteBounds? = null,
) {
    @kotlinx.serialization.Transient
    var orderedPortals: List<RoutePortal> = emptyList()
        private set

    @kotlinx.serialization.Transient
    var missions: List<RouteMission> = emptyList()
        private set

    internal fun attach(ordered: List<RoutePortal>): GeneratedRoute {
        orderedPortals = ordered
        missions = RouteGenerator.buildMissions(id, metadata, ordered)
        return this
    }

    /** inflateStoredRoute(): null if a portal of the route is no longer in the pool. */
    fun inflate(pool: List<PoolPortal>): GeneratedRoute? {
        if (orderedPortals.size == portalOrder.size && portalOrder.isNotEmpty()) return this
        if (portalOrder.isEmpty()) return null
        val lookup = HashMap<String, PoolPortal>()
        pool.forEach { lookup[it.portalKey] = it }
        val ordered = portalOrder.mapIndexed { index, key -> RoutePortal(lookup[key] ?: return null, index) }
        return copy().attach(ordered)
    }
}

@Serializable
data class RouteHistoryEntry(
    val id: String,
    val createdAt: Long,
    val label: String,
    val selectedStartPortalKey: String? = null,
    val selectedEndPortalKey: String? = null,
    val excludedPortalKeys: List<String> = emptyList(),
    val requiredPortalKeys: List<String> = emptyList(),
    val routeOptions: RouteOptions = RouteOptions(),
    val summary: RouteSummary = RouteSummary(),
    val route: GeneratedRoute? = null,
)

/** The whole local rerouter state (bannerRerouterStore.js). */
@Serializable
data class RerouterState(
    val version: Int = 1,
    val activeDraftId: String? = null,
    val drafts: Map<String, RerouterDraft> = emptyMap(),
) {
    val activeDraft: RerouterDraft? get() = activeDraftId?.let { drafts[it] }
}

/** An error with the website's English text and its values, translated where it's shown. */
class RerouteException(val text: String, val vars: Map<String, Any?> = emptyMap()) : RuntimeException(fill(text, vars)) {
    companion object {
        fun fill(text: String, vars: Map<String, Any?>): String =
            Regex("\\{(\\w+)\\}").replace(text) { m -> vars[m.groupValues[1]]?.toString() ?: m.value }
    }
}

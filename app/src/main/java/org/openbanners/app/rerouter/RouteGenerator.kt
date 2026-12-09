package org.openbanners.app.rerouter

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.coroutines.cancellation.CancellationException

/** Generation progress, as the website's worker reports it. */
data class RerouteProgress(
    val consideredCandidateCount: Int = 0,
    val totalCandidateCount: Int? = null,
    val rejectedCandidateCount: Int = 0,
    val uniqueCandidateCount: Int = 0,
    val duplicateCandidateCount: Int = 0,
    val progressRatio: Double? = 0.0,
    val searchPlanCount: Int = 0,
    val restartCount: Int = 0,
    val attemptCount: Int = 0,
    val isContinuingUniqueSearch: Boolean = false,
    val uniqueSearchBatchCount: Int = 0,
    val shardCount: Int = 1,
)

/** Port of routeGenerator.js's exported functions. */
object RouteGenerator {

    /** getActivePortals(): the pool minus disabled portals, in import order. */
    fun activePortals(draft: RerouterDraft?): List<PoolPortal> {
        if (draft == null) return emptyList()
        val excluded = draft.excludedPortalKeys.toHashSet()
        return Js.sorted(draft.portalPool.filter { !excluded.contains(it.portalKey) }) { l, r ->
            (l.sourceOrderIndex - r.sourceOrderIndex).toDouble()
        }
    }

    fun countActivePortals(draft: RerouterDraft?): Int {
        if (draft == null) return 0
        val excluded = draft.excludedPortalKeys.toHashSet()
        return draft.portalPool.count { !excluded.contains(it.portalKey) }
    }

    fun formatMissionTitle(baseTitle: String, missionNumber: Int, missionCount: Int): String {
        val padding = Math.max(2, missionCount.toString().length)
        return baseTitle + " " + missionNumber.toString().padStart(padding, '0')
    }

    fun buildGeneratedTitleFormat(title: String, missionCount: Int): String =
        title + " %0" + Math.max(2, missionCount.toString().length) + "d"

    internal fun buildMissions(routeId: String, metadata: RouteMetadata, ordered: List<RoutePortal>): List<RouteMission> =
        (0 until metadata.missionCount).map { missionIndex ->
            val number = missionIndex + 1
            RouteMission(
                id = routeId + "-mission-" + number,
                missionNumber = number,
                title = formatMissionTitle(metadata.title, number, metadata.missionCount),
                portals = ordered.jsSlice(missionIndex * PPM, missionIndex * PPM + PPM),
            )
        }

    private fun buildBounds(portals: List<RoutePortal>): RouteBounds? {
        if (portals.isEmpty()) return null
        var b = RouteBounds(portals[0].latitude, portals[0].latitude, portals[0].longitude, portals[0].longitude)
        portals.forEach { p ->
            b = RouteBounds(
                Math.min(b.minLatitude, p.latitude), Math.max(b.maxLatitude, p.latitude),
                Math.min(b.minLongitude, p.longitude), Math.max(b.maxLongitude, p.longitude),
            )
        }
        return b
    }

    private fun buildRouteSummary(draft: RerouterDraft, ordered: List<RPortal>, missionCount: Int, targets: Targets, options: RouteOptions): RouteSummary {
        val pathDistanceMeters = pathLength(ordered)
        val loopDistanceMeters = loopLength(ordered)
        val routeDistanceMeters = getRouteDistanceMeters(ordered, options)
        val averageHopMeters = if (ordered.size > 1) pathDistanceMeters / (ordered.size - 1) else 0.0
        var maxHopMeters = Double.NEGATIVE_INFINITY
        for (i in 1 until ordered.size) maxHopMeters = Math.max(maxHopMeters, calculateDistanceMeters(ordered[i - 1], ordered[i]))
        if (ordered.size < 2) maxHopMeters = 0.0
        val startPortal = ordered.firstOrNull()
        val endPortal = ordered.lastOrNull()
        val tailGapMeters = if (startPortal != null && endPortal != null) calculateDistanceMeters(endPortal, startPortal) else 0.0
        val distancePenalty = computeDistanceFromTarget(routeDistanceMeters, targets)
        val targetFitScore = clamp(1 - distancePenalty / Math.max(targets.targetMaxMeters, 1.0), 0.0, 1.0)
        val active = countActivePortals(draft)
        val mode = getRouteDistanceMode(options)
        return RouteSummary(
            missionCount = missionCount,
            portalCount = ordered.size,
            importedPortalCount = draft.portalPool.size,
            activePortalCount = active,
            excludedPortalCount = Math.max(0, draft.portalPool.size - active),
            pathDistanceMeters = pathDistanceMeters,
            pathDistanceLabel = formatDistance(pathDistanceMeters),
            loopDistanceMeters = loopDistanceMeters,
            loopDistanceLabel = formatDistance(loopDistanceMeters),
            distanceMeters = routeDistanceMeters,
            distanceLabel = formatDistance(routeDistanceMeters),
            distanceMode = mode,
            distanceModeLabel = getRouteDistanceModeLabel(options),
            targetWindowTypeLabel = mode + " distance",
            targetMinMeters = targets.targetMinMeters,
            targetMaxMeters = targets.targetMaxMeters,
            targetWindowLabel = formatDistance(targets.targetMinMeters) + "-" + formatDistance(targets.targetMaxMeters),
            averageHopMeters = averageHopMeters,
            averageHopLabel = formatDistance(averageHopMeters),
            maxHopMeters = maxHopMeters,
            maxHopLabel = formatDistance(maxHopMeters),
            tailGapMeters = tailGapMeters,
            tailGapLabel = formatDistance(tailGapMeters),
            targetFitScore = targetFitScore,
            targetFitLabel = Js.intString(Js.round(targetFitScore * 100)) + "%",
            isWithinTargetWindow = routeDistanceMeters >= targets.targetMinMeters && routeDistanceMeters <= targets.targetMaxMeters,
            loopClosureMode = options.normalized().loopClosureMode,
            requiredPortalCount = draft.requiredPortalKeys.size,
            startPortalKey = startPortal?.portalKey,
            startPortalTitle = startPortal?.title ?: "Unavailable",
            endPortalKey = endPortal?.portalKey,
            endPortalTitle = endPortal?.title ?: "Unavailable",
        )
    }

    private fun strictLoopError(hardBounds: Boolean) = RerouteException(
        if (hardBounds) "No reroute could satisfy the strict loop-closure requirement while staying within the hard minimum/maximum distance constraints."
        else "No reroute could satisfy the strict loop-closure requirement.",
    )

    /**
     * generateReroute(): builds a route from the draft. Deterministic for the same draft, [now] and [seedOffset].
     * [checkCancelled] is called between steps and may throw (coroutine cancellation).
     */
    fun generate(
        draft: RerouterDraft,
        now: Long,
        seedOffset: Long = 0,
        onProgress: ((RerouteProgress) -> Unit)? = null,
        progressIntervalMs: Long = 125,
        maxContinuousSearchBatches: Int = Int.MAX_VALUE,
        checkCancelled: (() -> Unit)? = null,
    ): GeneratedRoute {
        val previousHook = cancelHook.get()
        cancelHook.set(checkCancelled)
        try {
            return generateInternal(draft, now, seedOffset, onProgress, progressIntervalMs, maxContinuousSearchBatches)
        } finally {
            cancelHook.set(previousHook)
        }
    }

    private fun generateInternal(
        draft: RerouterDraft,
        now: Long,
        seedOffset: Long,
        onProgress: ((RerouteProgress) -> Unit)?,
        progressIntervalMs: Long,
        maxContinuousSearchBatches: Int,
    ): GeneratedRoute {
        val missionCount = Umm.normalizeMissionCount(draft.metadata.missionCount, draft.metadata.missionCount)
        val allPortals = activePortals(draft)
        val targetPortalCount = missionCount * PPM
        val routeOptions = draft.routeOptions.normalized()
        val requiredKeySet = draft.requiredPortalKeys.toHashSet()
        val requiredPortals = allPortals.filter { requiredKeySet.contains(it.portalKey) }
        if (allPortals.size < targetPortalCount) {
            throw RerouteException(
                "You need at least {portals} imported portals for a {missions}-mission reroute.",
                mapOf("portals" to targetPortalCount, "missions" to missionCount),
            )
        }
        val minD = routeOptions.minLoopDistanceMeters
        val maxD = routeOptions.maxLoopDistanceMeters
        if (minD != null && maxD != null && minD > maxD) {
            throw RerouteException("Minimum route distance must be less than or equal to maximum route distance.")
        }
        val startPortal = allPortals.firstOrNull { it.portalKey == draft.selectedStartPortalKey } ?: allPortals.firstOrNull()
            ?: throw RerouteException("Select a valid start portal before generating a reroute.")
        val endPortal = if (draft.selectedEndPortalKey == null) null else allPortals.firstOrNull { it.portalKey == draft.selectedEndPortalKey }
        if (draft.selectedEndPortalKey != null && endPortal == null) throw RerouteException("Select a valid end portal before generating a reroute.")
        if (endPortal != null && endPortal.portalKey == startPortal.portalKey) throw RerouteException("Start portal and end portal must be different.")
        val reserved = HashSet<String>()
        requiredPortals.forEach { reserved += it.portalKey }
        reserved += startPortal.portalKey
        if (endPortal != null) reserved += endPortal.portalKey
        if (reserved.size > targetPortalCount) {
            throw RerouteException(
                "The start portal, end portal, and required portals need {slots} route slots, but a {missions}-mission reroute only has {portals}.",
                mapOf("slots" to reserved.size, "missions" to missionCount, "portals" to targetPortalCount),
            )
        }
        val normalizedSeedOffset = (seedOffset and 0xffffffffL).toInt()
        val seed = (Js.toInt32(now.toDouble()) xor (missionCount shl 8) xor (draft.routeHistory.size shl 16) xor
            (allPortals.size shl 3) xor normalizedSeedOffset).toLong() and 0xffffffffL
        val rng = JsRng(seed)
        val annotatedPortals = prepareAnnotatedPortals(allPortals, startPortal)
        val candidateAnnotated = if (endPortal != null) annotatedPortals.filter { it.portalKey != endPortal.portalKey } else annotatedPortals
        val annotatedStart = annotatedPortals.firstOrNull { it.portalKey == startPortal.portalKey } ?: annotatedPortals[0]
        val annotatedEnd = if (endPortal != null) annotatedPortals.firstOrNull { it.portalKey == endPortal.portalKey } else null
        val targets = getRouteTargets(missionCount, routeOptions)
        val requiredKeys = requiredPortals.map { it.portalKey }
        val searchPortals = buildDistanceFocusedPortalPool(
            candidateAnnotated, annotatedStart, targetPortalCount - (if (annotatedEnd != null) 1 else 0), targets, routeOptions, requiredKeys, annotatedEnd,
        )

        var bestRoute: List<RPortal>? = null
        var bestScore = Double.POSITIVE_INFINITY
        var bestLoopClosureRoute: List<RPortal>? = null
        var bestLoopClosureScore = Double.POSITIVE_INFINITY
        var bestInRangeRoute: List<RPortal>? = null
        var bestInRangeScore = Double.POSITIVE_INFINITY
        var bestHardDistanceRoute: List<RPortal>? = null
        var bestHardDistanceScore = Double.POSITIVE_INFINITY
        var bestHardBoundRoute: List<RPortal>? = null
        var bestHardBoundScore = Double.POSITIVE_INFINITY
        val requiresHardDistanceBounds = targets.hasHardMinMeters || targets.hasHardMaxMeters
        val requiresExpandedSearch = targets.requiresExpandedSearch
        val strict = routeRequiresStrictLoopClosure(routeOptions)
        val searchPlans = buildSearchPlans(targets, requiresExpandedSearch)
        val restartCount = if (requiresExpandedSearch) HARD_BOUND_RESTARTS else RESTARTS
        val attemptCount = if (requiresExpandedSearch) HARD_BOUND_ATTEMPTS else ATTEMPTS
        var considered = 0
        var rejected = 0
        var unique = 0
        var duplicate = 0
        var total: Int? = searchPlans.size * restartCount * attemptCount
        var lastProgressTimestamp = 0L
        var continuing = false
        var batchCount = 0
        val seenSignatures = HashSet<String>()

        fun emitProgress(force: Boolean = false) {
            val callback = onProgress ?: return
            val nowMs = System.currentTimeMillis()
            val t = total
            if (!force && nowMs - lastProgressTimestamp < progressIntervalMs && considered < (t ?: 0)) return
            lastProgressTimestamp = nowMs
            callback(
                RerouteProgress(
                    considered, t, rejected, unique, duplicate,
                    if (t != null && t > 0) considered.toDouble() / t else null,
                    searchPlans.size, restartCount, attemptCount, continuing, batchCount,
                ),
            )
        }
        emitProgress(true)

        fun evaluate(plan: SearchPlan): Boolean {
            checkCancelled()
            var candidateRoute: List<RPortal>
            try {
                candidateRoute = enforceExactUnique(
                    buildCandidate(searchPortals, annotatedStart, startPortal.portalKey, targets, rng, routeOptions, plan, annotatedEnd),
                    searchPortals, annotatedStart, missionCount, targets, requiredKeys, routeOptions, annotatedEnd,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                considered += 1
                rejected += 1
                emitProgress()
                return false
            }
            if (strict && !routeMatchesLoopClosure(candidateRoute, routeOptions)) {
                candidateRoute = repairLoopClosure(candidateRoute, annotatedPortals, annotatedStart, targets, requiredKeys, routeOptions, annotatedEnd?.portalKey)
            }
            val signature = if (candidateRoute.isEmpty()) null else candidateRoute.joinToString("|") { it.portalKey }
            if (signature != null && seenSignatures.contains(signature)) {
                considered += 1
                duplicate += 1
                emitProgress()
                return false
            }
            if (signature != null) seenSignatures += signature
            unique += 1
            val score = computeRouteScore(candidateRoute, targets, routeOptions)
            val distance = getRouteDistanceMeters(candidateRoute, routeOptions)
            val tailGap = getTailGapMeters(candidateRoute)
            val meetsLoop = routeMatchesLoopClosure(candidateRoute, routeOptions)
            val meetsHard = routeMatchesHardDistanceBounds(distance, targets)
            val config = getLoopClosureConfig(routeOptions)
            val hardMin = targets.hardMinMeters
            val hasRejection = (targets.hasHardMinMeters && hardMin != null && hardMin.isFinite() && distance < hardMin) ||
                (targets.hasHardMaxMeters && targets.hardMaxMeters.isFinite() && distance > targets.hardMaxMeters) ||
                (config.mode == Umm.LOOP_CLOSURE_MODE_STRICT && tailGap > config.acceptableTailGapMeters)
            if (hasRejection) rejected += 1
            considered += 1
            emitProgress()
            if (score < bestScore) { bestRoute = candidateRoute; bestScore = score }
            if (meetsLoop && score < bestLoopClosureScore) { bestLoopClosureRoute = candidateRoute; bestLoopClosureScore = score }
            if (meetsHard && score < bestHardDistanceScore) { bestHardDistanceRoute = candidateRoute; bestHardDistanceScore = score }
            if (meetsHard && (!strict || meetsLoop) && score < bestHardBoundScore) { bestHardBoundRoute = candidateRoute; bestHardBoundScore = score }
            if (routeMatchesPreferredDistanceWindow(distance, targets) && meetsLoop && score < bestInRangeScore) {
                bestInRangeRoute = candidateRoute
                bestInRangeScore = score
            }
            return true
        }

        fun runBatch(): Boolean {
            var discovered = false
            for (plan in searchPlans) {
                for (restartIndex in 0 until restartCount) {
                    for (attemptIndex in 0 until attemptCount) {
                        if (evaluate(plan)) discovered = true
                    }
                }
            }
            return discovered
        }

        fun hasAcceptableRoute(): Boolean = when {
            requiresHardDistanceBounds -> bestHardBoundRoute != null
            strict -> (bestInRangeRoute ?: bestLoopClosureRoute) != null
            else -> (bestInRangeRoute ?: bestRoute) != null
        }

        runBatch()
        if (!hasAcceptableRoute()) {
            total = null
            continuing = true
            var stale = 0
            while (stale < UNIQUE_SEARCH_STALE_BATCH_LIMIT && batchCount < maxContinuousSearchBatches) {
                batchCount += 1
                val discovered = runBatch()
                if (hasAcceptableRoute()) break
                if (discovered) stale = 0 else stale += 1
            }
        }
        val finalRoute = when {
            requiresHardDistanceBounds -> bestHardBoundRoute
            strict -> bestInRangeRoute ?: bestLoopClosureRoute
            else -> bestInRangeRoute ?: bestRoute
        }
        emitProgress(true)
        if (finalRoute == null && requiresHardDistanceBounds) {
            if (strict && bestHardDistanceRoute != null) throw strictLoopError(true)
            throw RerouteException("No reroute could satisfy the hard minimum/maximum distance constraints.")
        }
        if (finalRoute == null && strict) throw strictLoopError(false)
        if (finalRoute == null || finalRoute.size != targetPortalCount) {
            throw RerouteException("The reroute couldn't be generated from this portal pool.")
        }
        val finalDistance = getRouteDistanceMeters(finalRoute, routeOptions)
        if (requiresHardDistanceBounds && !routeMatchesHardDistanceBounds(finalDistance, targets)) {
            throw RerouteException("No reroute could satisfy the hard minimum/maximum distance constraints.")
        }
        if (strict && !routeMatchesLoopClosure(finalRoute, routeOptions)) throw strictLoopError(requiresHardDistanceBounds)

        val routeId = "reroute-" + now
        val ordered = finalRoute.mapIndexed { index, p -> RoutePortal(p.src, index) }
        val title = Js.trim(draft.metadata.title).ifEmpty { "Rerouted Banner" }
        val metadata = RouteMetadata(title, draft.metadata.description, missionCount, buildGeneratedTitleFormat(title, missionCount))
        return GeneratedRoute(
            id = routeId,
            createdAt = now,
            metadata = metadata,
            source = RouteSource(draft.source.fileName, draft.source.importedAt),
            routeOptions = routeOptions,
            portalOrder = ordered.map { it.portalKey },
            summary = buildRouteSummary(draft, finalRoute, missionCount, targets, routeOptions),
            bounds = buildBounds(ordered),
        ).attach(ordered)
    }

    /** buildRouteHistoryEntry(); [label] is the translated "Reroute {number}". */
    fun buildHistoryEntry(route: GeneratedRoute, draft: RerouterDraft, label: String, now: Long): RouteHistoryEntry = RouteHistoryEntry(
        id = "history-" + now,
        createdAt = now,
        label = label,
        selectedStartPortalKey = draft.selectedStartPortalKey,
        selectedEndPortalKey = draft.selectedEndPortalKey,
        excludedPortalKeys = draft.excludedPortalKeys,
        requiredPortalKeys = draft.requiredPortalKeys,
        routeOptions = draft.routeOptions.normalized(),
        summary = route.summary,
        route = route,
    )

    /** restoreDraftFromHistoryEntry(). */
    fun restoreFromHistory(draft: RerouterDraft, entry: RouteHistoryEntry, now: Long): RerouterDraft {
        val route = entry.route ?: return draft
        val available = draft.portalPool.map { it.portalKey }.toHashSet()
        return draft.copy(
            updatedAt = now,
            excludedPortalKeys = entry.excludedPortalKeys.filter { available.contains(it) },
            requiredPortalKeys = entry.requiredPortalKeys.filter { available.contains(it) },
            selectedStartPortalKey = entry.selectedStartPortalKey ?: draft.selectedStartPortalKey,
            selectedEndPortalKey = entry.selectedEndPortalKey ?: draft.selectedEndPortalKey,
            routeOptions = entry.routeOptions.normalized(),
            metadata = draft.metadata.copy(title = route.metadata.title, description = route.metadata.description, missionCount = route.metadata.missionCount),
            currentGeneratedRoute = route,
        )
    }

    private fun isUmmCompatibleTitleFormat(value: String?) = value != null && value.contains("T") && value.contains("N")

    private fun buildUmmTitleFormat(route: GeneratedRoute, draft: RerouterDraft?): String {
        val missionCount = Umm.normalizeMissionCount(route.metadata.missionCount, route.missions.size)
        val padding = Math.max(2, missionCount.toString().length)
        val imported = draft?.importedMissionSet?.titleFormat
        if (isUmmCompatibleTitleFormat(imported)) return imported!!
        if (isUmmCompatibleTitleFormat(route.metadata.titleFormat)) return route.metadata.titleFormat
        return "T " + "N".repeat(padding) + "-M"
    }

    /** buildUmmMissionSet(). */
    fun buildUmmMissionSet(route: GeneratedRoute, draft: RerouterDraft?): JsonObject {
        val missions = route.missions.mapIndexed { missionIndex, mission ->
            JsonObject(
                linkedMapOf(
                    "missionTitle" to JsonPrimitive(mission.title),
                    "missionDescription" to JsonPrimitive(route.metadata.description),
                    "portals" to JsonArray(
                        mission.portals.mapIndexed { portalIndex, rp ->
                            val p = rp.portal
                            JsonObject(
                                linkedMapOf(
                                    "guid" to (p.guid?.let { JsonPrimitive(it) } ?: JsonNull),
                                    "title" to JsonPrimitive(p.title),
                                    "description" to JsonPrimitive(p.description),
                                    "imageUrl" to (p.imageUrl?.let { JsonPrimitive(it) } ?: JsonNull),
                                    "isOrnamented" to JsonPrimitive(false),
                                    "isStartPoint" to JsonPrimitive(missionIndex == 0 && portalIndex == 0),
                                    "location" to JsonObject(linkedMapOf("latitude" to JsonPrimitive(p.latitude), "longitude" to JsonPrimitive(p.longitude))),
                                    "type" to JsonPrimitive("PORTAL"),
                                    "objective" to JsonObject(
                                        linkedMapOf(
                                            "type" to JsonPrimitive("HACK_PORTAL"),
                                            "passphrase_params" to JsonObject(linkedMapOf("question" to JsonPrimitive(""), "_single_passphrase" to JsonPrimitive(""))),
                                        ),
                                    ),
                                ),
                            )
                        },
                    ),
                ),
            )
        }
        return JsonObject(
            linkedMapOf(
                "fileFormatVersion" to JsonPrimitive(2),
                "missionSetName" to JsonPrimitive(route.metadata.title),
                "missionSetDescription" to JsonPrimitive(route.metadata.description),
                "currentMission" to JsonPrimitive(0),
                "plannedBannerLength" to JsonPrimitive(route.metadata.missionCount),
                "titleFormat" to JsonPrimitive(buildUmmTitleFormat(route, draft)),
                "missions" to JsonArray(missions),
            ),
        )
    }

    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    private val prettyJson = Json { prettyPrint = true; prettyPrintIndent = "  " }

    /** serializeUmmMissionSet(): the UMM file text. */
    fun serializeUmmMissionSet(route: GeneratedRoute, draft: RerouterDraft?): String =
        prettyJson.encodeToString(JsonObject.serializer(), buildUmmMissionSet(route, draft))

    /** buildRouteFileName(). */
    fun routeFileName(title: String?): String {
        val slug = if (title != null && Js.trim(title).isNotEmpty()) {
            Js.trim(title).lowercase().replace(Regex("[^a-z0-9]+"), "-").replace(Regex("^-+|-+$"), "")
        } else "rerouted-banner"
        return slug.ifEmpty { "rerouted-banner" } + ".umm.json"
    }
}

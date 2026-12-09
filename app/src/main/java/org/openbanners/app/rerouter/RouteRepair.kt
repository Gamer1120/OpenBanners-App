package org.openbanners.app.rerouter

/*
 * Port of routeGenerator.js, part 3: anchored-route repairs, exact-count enforcement, candidate building and
 * generateReroute(). Same structure and evaluation order as the JavaScript.
 */

private fun directionalSoi(direction: Int, l: RPortal, r: RPortal): Double =
    (if (direction >= 0) l.sourceOrderIndex - r.sourceOrderIndex else r.sourceOrderIndex - l.sourceOrderIndex).toDouble()

internal fun repairAnchoredEndApproach(
    route: List<RPortal>,
    endPortal: RPortal?,
    targets: Targets,
    options: RouteOptions,
    requiredPortalKeys: List<String>,
): List<RPortal> {
    if (endPortal == null || route.size < 4) return route
    val normalizedRoute = withLockedEndPortal(route, endPortal)
    val routeWithoutEnd = normalizedRoute.jsSlice(0, -1)
    val first = routeWithoutEnd[0]
    val protectedPortalKeys = HashSet<String?>()
    protectedPortalKeys += coordKey(first)
    protectedPortalKeys += coordKey(endPortal)
    requiredPortalKeys.filter { it.isNotEmpty() }.forEach { protectedPortalKeys += it }
    val movablePortals = routeWithoutEnd.filterIndexed { index, portal -> index > 0 && !protectedPortalKeys.contains(coordKey(portal)) }
    if (movablePortals.size < 2) return normalizedRoute
    val tailSize = Math.min(6, movablePortals.size)
    val inRange = sortByKey(movablePortals.filter { getImportedOrderRangePenalty(it, first, endPortal) == 0.0 }.toMutableList()) {
        calculateDistanceMeters(it, endPortal)
    }
    val outOfRange = sortByKey(movablePortals.filter { getImportedOrderRangePenalty(it, first, endPortal) > 0 }.toMutableList()) {
        4.5 * getImportedOrderRangePenalty(it, first, endPortal) + calculateDistanceMeters(it, endPortal) +
            1.1 * getEndAnchorOvershootPenalty(it, endPortal)
    }
    val tailPortalKeys = HashSet<String?>()
    (inRange + outOfRange).jsSlice(0, tailSize).forEach { tailPortalKeys += coordKey(it) }
    val direction = if (endPortal.sourceOrderIndex >= first.sourceOrderIndex) 1 else -1
    val prefixRoute = routeWithoutEnd.filter { !tailPortalKeys.contains(coordKey(it)) }
    val reorderedTail = Js.sorted(routeWithoutEnd.filter { tailPortalKeys.contains(coordKey(it)) }) { l, r ->
        val leftPenalty = getImportedOrderRangePenalty(l, first, endPortal)
        val rightPenalty = getImportedOrderRangePenalty(r, first, endPortal)
        val leftOvershoots = leftPenalty > 0 &&
            (if (direction >= 0) l.sourceOrderIndex > endPortal.sourceOrderIndex else l.sourceOrderIndex < endPortal.sourceOrderIndex)
        val rightOvershoots = rightPenalty > 0 &&
            (if (direction >= 0) r.sourceOrderIndex > endPortal.sourceOrderIndex else r.sourceOrderIndex < endPortal.sourceOrderIndex)
        if (leftOvershoots != rightOvershoots) return@sorted if (leftOvershoots) -1.0 else 1.0
        if (leftOvershoots && rightOvershoots) return@sorted directionalSoi(direction, l, r)
        if (Math.abs(leftPenalty - rightPenalty) > 0.5) return@sorted leftPenalty - rightPenalty
        val leftProgress = getEndAnchorProjectionFraction(l, endPortal)
        val rightProgress = getEndAnchorProjectionFraction(r, endPortal)
        if (Math.abs(leftProgress - rightProgress) > 0.01) return@sorted leftProgress - rightProgress
        directionalSoi(direction, l, r)
    }
    val candidateRoute = ArrayList<RPortal>(normalizedRoute.size)
    candidateRoute.addAll(prefixRoute)
    candidateRoute.addAll(reorderedTail)
    candidateRoute += endPortal
    val candidateTailHopMeters = calculateDistanceMeters(candidateRoute[candidateRoute.size - 2], endPortal)
    val normalizedTailHopMeters = calculateDistanceMeters(normalizedRoute[normalizedRoute.size - 2], endPortal)
    if (candidateTailHopMeters + 5 < normalizedTailHopMeters) return candidateRoute
    return if (computeProjectedRouteScore(candidateRoute, targets, options, endPortal) <=
        computeProjectedRouteScore(normalizedRoute, targets, options, endPortal)
    ) candidateRoute else normalizedRoute
}

internal fun resequenceAnchoredNoLoopRoute(route: List<RPortal>, endPortal: RPortal?, requiredPortalKeys: List<String>): List<RPortal> {
    if (endPortal == null || route.size < 4) return route
    val normalizedRoute = withLockedEndPortal(route, endPortal)
    val startPortal = normalizedRoute[0]
    val protectedPortalKeys = HashSet<String?>()
    protectedPortalKeys += coordKey(startPortal)
    protectedPortalKeys += coordKey(endPortal)
    requiredPortalKeys.filter { it.isNotEmpty() }.forEach { protectedPortalKeys += it }
    val lastIndex = normalizedRoute.size - 1
    val movable = normalizedRoute.filterIndexed { i, p -> i > 0 && i < lastIndex && !protectedPortalKeys.contains(coordKey(p)) }
    val protectedMiddle = normalizedRoute.filterIndexed { i, p -> i > 0 && i < lastIndex && protectedPortalKeys.contains(coordKey(p)) }
    val progressByKey = HashMap<String?, Double>()
    normalizedRoute.forEach { progressByKey[coordKey(it)] = getEndAnchorProjectionFraction(it, endPortal) }
    fun progress(p: RPortal) = progressByKey[coordKey(p)] ?: 0.0
    val middle = movable + protectedMiddle
    val prefix = Js.sorted(middle.filter { progress(it) < 0 }) { l, r ->
        val lp = progress(l)
        val rp = progress(r)
        if (Math.abs(lp - rp) > 0.001) return@sorted rp - lp
        calculateDistanceMeters(startPortal, l) - calculateDistanceMeters(startPortal, r)
    }
    val corridor = Js.sorted(middle.filter { val p = progress(it); p >= 0 && p <= 1 }) { l, r ->
        val lp = progress(l)
        val rp = progress(r)
        if (Math.abs(lp - rp) > 0.001) return@sorted lp - rp
        (l.sourceOrderIndex - r.sourceOrderIndex).toDouble()
    }
    val suffix = Js.sorted(middle.filter { progress(it) > 1 }) { l, r ->
        val lp = progress(l)
        val rp = progress(r)
        if (Math.abs(lp - rp) > 0.001) return@sorted rp - lp
        calculateDistanceMeters(endPortal, l) - calculateDistanceMeters(endPortal, r)
    }
    val out = ArrayList<RPortal>(normalizedRoute.size)
    out += startPortal
    out.addAll(prefix)
    out.addAll(corridor)
    out.addAll(suffix)
    out += endPortal
    return out
}

internal fun relocateRoutePortal(route: List<RPortal>, fromIndex: Int, toIndex: Int): List<RPortal> {
    if (fromIndex == toIndex || fromIndex < 0 || toIndex < 0 || fromIndex >= route.size || toIndex > route.size) return route
    val next = ArrayList(route)
    val moved = next.removeAt(fromIndex)
    val insertIndex = if (toIndex > fromIndex) toIndex - 1 else toIndex
    next.add(Math.min(insertIndex, next.size), moved)
    return next
}

internal fun refineAnchoredRouteShape(
    route: List<RPortal>,
    targets: Targets,
    options: RouteOptions,
    requiredPortalKeys: List<String>,
    endPortal: RPortal?,
): List<RPortal> {
    if (endPortal == null || route.size < 5) return route
    var bestRoute = withLockedEndPortal(route, endPortal)
    var bestScore = computeProjectedRouteScore(bestRoute, targets, options, endPortal)
    val protectedPortalKeys = HashSet<String?>()
    protectedPortalKeys += coordKey(bestRoute[0])
    protectedPortalKeys += coordKey(endPortal)
    requiredPortalKeys.filter { it.isNotEmpty() }.forEach { protectedPortalKeys += it }
    for (roundIndex in 0 until 3) {
        var improved = false
        var routeIndex = 1
        while (routeIndex < bestRoute.size - 1 && !improved) {
            checkCancelled()
            val portalKey = coordKey(bestRoute[routeIndex])
            if (protectedPortalKeys.contains(portalKey)) {
                routeIndex += 1
                continue
            }
            val windowStart = Math.max(1, routeIndex - 6)
            val windowEnd = Math.min(bestRoute.size - 1, routeIndex + 7)
            var candidateIndex = windowStart
            while (candidateIndex < windowEnd && !improved) {
                if (candidateIndex == routeIndex) {
                    candidateIndex += 1
                    continue
                }
                val relocated = withLockedEndPortal(relocateRoutePortal(bestRoute, routeIndex, candidateIndex), endPortal)
                val relocatedScore = computeProjectedRouteScore(relocated, targets, options, endPortal)
                if (relocatedScore + 0.5 < bestScore) {
                    bestRoute = relocated
                    bestScore = relocatedScore
                    improved = true
                    break
                }
                if (candidateIndex < bestRoute.size - 2 && !protectedPortalKeys.contains(coordKey(bestRoute[candidateIndex]))) {
                    val swapped = ArrayList(bestRoute)
                    val temp = swapped[routeIndex]
                    swapped[routeIndex] = swapped[candidateIndex]
                    swapped[candidateIndex] = temp
                    val swappedScore = computeProjectedRouteScore(swapped, targets, options, endPortal)
                    if (swappedScore + 0.5 < bestScore) {
                        bestRoute = swapped
                        bestScore = swappedScore
                        improved = true
                        break
                    }
                }
                candidateIndex += 1
            }
            routeIndex += 1
        }
        if (!improved) break
    }
    return bestRoute
}

/** Kept for completeness: the website defines it but generateReroute() never calls it. */
@Suppress("unused")
internal fun rebalanceAnchoredRouteForMissionChunks(
    route: List<RPortal>,
    annotatedPortals: List<RPortal>,
    startPortal: RPortal,
    endPortal: RPortal?,
    targets: Targets,
    options: RouteOptions,
    requiredPortalKeys: List<String>,
): List<RPortal> {
    if (endPortal == null || route.size < PPM * 2) return route
    val normalizedRoute = withLockedEndPortal(route, endPortal)
    val protectedPortalKeys = HashSet<String?>()
    protectedPortalKeys += coordKey(startPortal)
    protectedPortalKeys += coordKey(endPortal)
    requiredPortalKeys.filter { it.isNotEmpty() }.forEach { protectedPortalKeys += it }
    val direction = if (endPortal.sourceOrderIndex >= startPortal.sourceOrderIndex) 1 else -1
    val rangeStart = Math.min(startPortal.sourceOrderIndex, endPortal.sourceOrderIndex)
    val rangeEnd = Math.max(startPortal.sourceOrderIndex, endPortal.sourceOrderIndex)
    fun isInRange(p: RPortal) = p.sourceOrderIndex in rangeStart..rangeEnd
    val currentOutOfRangeCount = normalizedRoute.filterIndexed { i, p -> i > 0 && !isInRange(p) }.size
    if (currentOutOfRangeCount == 0 || currentOutOfRangeCount % PPM == 0) return normalizedRoute
    val neededExtraCount = PPM - (currentOutOfRangeCount % PPM)
    val used = keySet(normalizedRoute)
    val preferred = Js.sorted(annotatedPortals.filter {
        !used.contains(coordKey(it)) && !isInRange(it) &&
            (if (direction >= 0) it.sourceOrderIndex > endPortal.sourceOrderIndex else it.sourceOrderIndex < endPortal.sourceOrderIndex)
    }) { l, r -> directionalSoi(direction, l, r) }
    val fallback = Js.sorted(annotatedPortals.filter {
        !used.contains(coordKey(it)) && !isInRange(it) &&
            (if (direction >= 0) it.sourceOrderIndex < rangeStart else it.sourceOrderIndex > rangeEnd)
    }) { l, r -> directionalSoi(direction, r, l) }
    val extraPortals = (preferred + fallback).jsSlice(0, neededExtraCount)
    if (extraPortals.size != neededExtraCount) return normalizedRoute
    val corridorPortals = normalizedRoute.filter { isInRange(it) }
    val finalApproachCount = Math.min(PPM, corridorPortals.size)
    val protectedFinal = HashSet<String?>()
    corridorPortals.jsSlice(-finalApproachCount).forEach { protectedFinal += coordKey(it) }
    val removable = Js.sorted(corridorPortals.filter { !protectedPortalKeys.contains(coordKey(it)) && !protectedFinal.contains(coordKey(it)) }) { l, r ->
        directionalSoi(direction, r, l)
    }.jsSlice(0, neededExtraCount)
    if (removable.size != neededExtraCount) return normalizedRoute
    val removableKeys = keySet(removable)
    val nextSelected = normalizedRoute.filter { !removableKeys.contains(coordKey(it)) } + extraPortals
    val nextCorridor = Js.sorted(nextSelected.filter { isInRange(it) }) { l, r -> directionalSoi(direction, l, r) }
    val nextExtra = Js.sorted(nextSelected.filter { !isInRange(it) && coordKey(it) != coordKey(startPortal) && coordKey(it) != coordKey(endPortal) }) { l, r ->
        directionalSoi(direction, l, r)
    }
    val nextFinalApproachCount = Math.min(PPM, nextCorridor.size)
    val candidateRoute = nextCorridor.jsSlice(0, nextCorridor.size - nextFinalApproachCount) + nextExtra + nextCorridor.jsSlice(-nextFinalApproachCount)
    val originalScore = computeProjectedRouteScore(normalizedRoute, targets, options, endPortal)
    val candidateScore = computeProjectedRouteScore(candidateRoute, targets, options, endPortal)
    val originalMission = computeMissionChunkPenalty(normalizedRoute)
    val candidateMission = computeMissionChunkPenalty(candidateRoute)
    val originalLine = computeAnchorCorridorPenalty(normalizedRoute, endPortal)
    val candidateLine = computeAnchorCorridorPenalty(candidateRoute, endPortal)
    val originalMaxHop = computeMaxHopMeters(normalizedRoute)
    val candidateMaxHop = computeMaxHopMeters(candidateRoute)
    val originalTailHop = calculateDistanceMeters(normalizedRoute[normalizedRoute.size - 2], endPortal)
    val candidateTailHop = calculateDistanceMeters(candidateRoute.getOrNull(candidateRoute.size - 2), endPortal)
    if (candidateRoute.size == normalizedRoute.size &&
        candidateMission + 1 < originalMission &&
        candidateLine <= Math.max(originalLine * 1.15, originalLine + 220) &&
        candidateTailHop <= Math.max(originalTailHop + 300, originalTailHop * 1.25) &&
        candidateMaxHop <= Math.max(originalMaxHop * 1.8, originalMaxHop + 1200) &&
        candidateScore <= originalScore + Math.max(40.0, originalScore * 0.025)
    ) return candidateRoute
    return normalizedRoute
}

internal fun ensureRequiredPortals(
    route: List<RPortal>,
    annotatedPortals: List<RPortal>,
    requiredPortalKeys: List<String>,
    targets: Targets,
    options: RouteOptions,
    endPortal: RPortal?,
): MutableList<RPortal> {
    if (route.isEmpty() || requiredPortalKeys.isEmpty()) return dedupeKeepFirst(route)
    val nextRoute = dedupeKeepFirst(route)
    val portalByKey = HashMap<String?, RPortal>()
    annotatedPortals.forEach { portalByKey[coordKey(it)] = it }
    val included = keySet(nextRoute)
    requiredPortalKeys.forEach { requiredKey ->
        if (included.contains(requiredKey)) return@forEach
        val requiredPortal = portalByKey[requiredKey] ?: return@forEach
        var bestInsertIndex = nextRoute.size
        var bestInsertScore = Double.POSITIVE_INFINITY
        for (insertIndex in 1..nextRoute.size) {
            checkCancelled()
            val candidate = ArrayList<RPortal>(nextRoute.size + 1)
            candidate.addAll(nextRoute.subList(0, insertIndex))
            candidate += requiredPortal
            candidate.addAll(nextRoute.subList(insertIndex, nextRoute.size))
            val score = computeProjectedRouteScore(candidate, targets, options, endPortal) +
                Math.max(0.0, getProjectedRouteDistanceMeters(candidate, options, endPortal) - targets.generationMaxMeters) * 3
            if (score < bestInsertScore) {
                bestInsertScore = score
                bestInsertIndex = insertIndex
            }
        }
        nextRoute.add(bestInsertIndex, requiredPortal)
        included += requiredKey
    }
    return dedupeKeepFirst(nextRoute)
}

internal fun trimRouteToExactCount(
    route: List<RPortal>,
    exactPortalCount: Int,
    protectedPortalKeys: List<String?>,
    targets: Targets,
    options: RouteOptions,
    endPortal: RPortal?,
): MutableList<RPortal> {
    val nextRoute = dedupeKeepFirst(route)
    val protectedSet = protectedPortalKeys.filter { !it.isNullOrEmpty() }.toHashSet()
    while (nextRoute.size > exactPortalCount) {
        checkCancelled()
        var bestRemovalIndex = -1
        var bestRemovalScore = Double.POSITIVE_INFINITY
        for (routeIndex in nextRoute.indices) {
            if (protectedSet.contains(coordKey(nextRoute[routeIndex]))) continue
            val candidate = ArrayList<RPortal>(nextRoute.size - 1)
            candidate.addAll(nextRoute.subList(0, routeIndex))
            candidate.addAll(nextRoute.subList(routeIndex + 1, nextRoute.size))
            val score = computeProjectedRouteScore(candidate, targets, options, endPortal)
            if (score < bestRemovalScore) {
                bestRemovalScore = score
                bestRemovalIndex = routeIndex
            }
        }
        if (bestRemovalIndex == -1) break
        nextRoute.removeAt(bestRemovalIndex)
    }
    return nextRoute
}

/** A candidate couldn't be completed (the JavaScript throws a plain Error, caught per candidate). */
internal class CandidateException(message: String) : RuntimeException(message)

internal fun enforceExactUnique(
    route: List<RPortal>,
    annotatedPortals: List<RPortal>,
    startPortal: RPortal,
    missionCount: Int,
    targets: Targets,
    requiredPortalKeys: List<String>,
    options: RouteOptions,
    endPortal: RPortal?,
): List<RPortal> {
    val exactPortalCount = missionCount * PPM
    val endPortalKey = coordKey(endPortal)
    val exactWorking = exactPortalCount - (if (endPortalKey != null) 1 else 0)
    val effectiveRequired = requiredPortalKeys.filter { it != endPortalKey }
    val tailTargetPortal = endPortal ?: startPortal
    var nextRoute: MutableList<RPortal> = ensureRequiredPortals(
        dedupeKeepFirst(route.filter { coordKey(it) != endPortalKey }), annotatedPortals, effectiveRequired, targets, options, endPortal,
    )
    val deferNearRouteAugment = targets.prefersExtendedDistance
    val deferTailExtension = targets.prefersExtendedDistance
    val nearSteps = doubleArrayOf(40.0, 55.0, 70.0, 90.0)
    if (!deferNearRouteAugment) {
        nearSteps.forEach { extra ->
            if (nextRoute.size >= exactWorking) return@forEach
            nextRoute = augmentWithUnusedNearRoute(nextRoute, annotatedPortals, extra, exactWorking - nextRoute.size)
        }
    }
    if (nextRoute.size < exactWorking) {
        nextRoute = insertAlongAnchoredCorridor(nextRoute, annotatedPortals, exactWorking, targets, options, endPortal)
    }
    if (!deferTailExtension && nextRoute.size < exactWorking) {
        nextRoute = extendTailTowardsStart(nextRoute, annotatedPortals, startPortal, targets, options, tailTargetPortal, endPortal)
    }
    if (nextRoute.size < exactWorking) {
        nextRoute = fillWithUnusedGreedy(nextRoute, annotatedPortals, startPortal, exactWorking, targets, options, tailTargetPortal, endPortal)
    }
    if (nextRoute.size < exactWorking) {
        nextRoute = detourOutwardFill(nextRoute, annotatedPortals, startPortal, exactWorking - nextRoute.size, targets, options, tailTargetPortal, endPortal)
    }
    if (deferTailExtension && nextRoute.size < exactWorking) {
        nextRoute = extendTailTowardsStart(nextRoute, annotatedPortals, startPortal, targets, options, tailTargetPortal, endPortal)
    }
    if (deferNearRouteAugment && nextRoute.size < exactWorking) {
        nearSteps.forEach { extra ->
            if (nextRoute.size >= exactWorking) return@forEach
            nextRoute = augmentWithUnusedNearRoute(nextRoute, annotatedPortals, extra, exactWorking - nextRoute.size)
        }
    }
    if (nextRoute.size < exactWorking) {
        nextRoute = forceFillRemaining(nextRoute, annotatedPortals, exactWorking, tailTargetPortal)
    }
    if (nextRoute.size > exactWorking) {
        nextRoute = trimRouteToExactCount(nextRoute, exactWorking, listOf(coordKey(startPortal)) + effectiveRequired, targets, options, endPortal)
    }
    if (nextRoute.size != exactWorking) {
        throw CandidateException(
            "The imported banner only produced " + (nextRoute.size + (if (endPortalKey != null) 1 else 0)) +
                " unique route portals, but " + exactPortalCount + " are required.",
        )
    }
    var result: List<RPortal> = nextRoute
    if (endPortal != null) {
        result = repairAnchoredEndApproach(nextRoute + endPortal, endPortal, targets, options, effectiveRequired)
        result = refineAnchoredRouteShape(result, targets, options, effectiveRequired, endPortal)
        result = repairAnchoredEndApproach(result, endPortal, targets, options, effectiveRequired)
        if (routeUsesPathDistance(options)) result = resequenceAnchoredNoLoopRoute(result, endPortal, effectiveRequired)
    }
    val present = keySet(result)
    val missing = effectiveRequired.count { !present.contains(it) }
    if (missing > 0) {
        throw CandidateException(missing.toString() + " required portal" + (if (missing == 1) "" else "s") + " could not be kept in the reroute.")
    }
    return result
}

internal fun buildCandidate(
    annotatedPortals: List<RPortal>,
    startPortal: RPortal,
    startPortalKey: String,
    targets: Targets,
    rng: JsRng,
    routeOptions: RouteOptions,
    searchPlan: SearchPlan?,
    endPortal: RPortal?,
): List<RPortal> {
    val options = routeOptions.normalized()
    val plan = searchPlan ?: DEFAULT_SEARCH_PLAN
    val ringScale = plan.radiusScale * rng.range(0.92, 1.12)
    val ringMinMeters = RING_RADIUS_MIN_M * ringScale
    val ringMaxMeters = RING_RADIUS_MAX_M * ringScale * rng.range(0.94, 1.08)
    val sectorCount = Math.max(10.0, Math.min(28.0, Js.round(SECTORS * plan.sectorScale * rng.range(0.9, 1.12)))).toInt()
    val maxLegMeters = options.maxSingleHopMeters * plan.maxLegScale * rng.range(0.92, 1.12)
    val nearMeters = options.nearRouteCaptureMeters * plan.nearScale * rng.range(0.9, 1.22)
    val turnWeight = plan.turnWeightScale * rng.range(380.0, 500.0)
    val progressWeight = plan.progressWeightScale * rng.range(160.0, 240.0)
    val densityWeight = plan.densityWeightScale * rng.range(30.0, 50.0)
    if (endPortal != null) {
        val corridorWeight = rng.range(0.42, 0.9)
        val aTurn = plan.turnWeightScale * rng.range(180.0, 300.0)
        val aHeading = plan.turnWeightScale * rng.range(170.0, 250.0)
        val aProgress = plan.progressWeightScale * rng.range(1.0, 1.65)
        val aDensity = plan.densityWeightScale * rng.range(20.0, 38.0)
        val importOrderWeight = rng.range(0.1, 0.34)
        val anchoredWeights = AnchoredWeights(TOPK_BACKBONE_PICK, corridorWeight, aTurn, aHeading, aProgress, aDensity, importOrderWeight)
        val backbone = buildBackboneAnchoredGreedy(annotatedPortals, startPortal, startPortalKey, endPortal, rng, anchoredWeights)
        return bridgeAndDensifyAnchored(backbone, annotatedPortals, startPortal, endPortal, maxLegMeters, nearMeters)
    }
    val sectorBackbone = buildBackboneSector(annotatedPortals, startPortal, startPortalKey, ringMinMeters, ringMaxMeters, sectorCount, rng)
    val sectorRoute = bridgeAndDensify(sectorBackbone, annotatedPortals, startPortal, maxLegMeters, nearMeters)
    val sectorLengthMeters = getProjectedRouteDistanceMeters(sectorRoute, routeOptions, endPortal)
    if (routeMatchesPreferredDistanceWindow(sectorLengthMeters, targets)) return sectorRoute
    val greedyBackbone = buildBackboneGreedy(
        annotatedPortals, startPortal, startPortalKey, ringMinMeters, ringMaxMeters, rng,
        GreedyWeights(TOPK_BACKBONE_PICK, turnWeight, progressWeight, densityWeight),
    )
    val greedyRoute = bridgeAndDensify(greedyBackbone, annotatedPortals, startPortal, maxLegMeters, nearMeters)
    return if (computeProjectedRouteScore(sectorRoute, targets, routeOptions, endPortal) <=
        computeProjectedRouteScore(greedyRoute, targets, routeOptions, endPortal)
    ) sectorRoute else greedyRoute
}

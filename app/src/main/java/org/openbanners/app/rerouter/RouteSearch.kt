package org.openbanners.app.rerouter

/*
 * Port of routeGenerator.js, part 2: candidate pools, search plans, backbones, densifying, filling and repairs.
 * Same structure and evaluation order as the JavaScript.
 */

/** createRng(): the website's mulberry32-style generator, with its Number (double) seed counter. */
internal class JsRng(seedValue: Long) {
    private var seed: Double

    init {
        var s = (seedValue and 0xffffffffL).toDouble()
        if (s == 0.0) s = 0x6d2b79f5.toDouble()
        seed = s
    }

    fun next(): Double {
        seed += 0x6d2b79f5.toDouble()
        var t = Js.toInt32(seed)
        t = (t xor (t ushr 15)) * (t or 1)
        t = t xor (t + (t xor (t ushr 7)) * (t or 61))
        return ((t xor (t ushr 14)).toLong() and 0xffffffffL).toDouble() / 4294967296.0
    }

    fun range(minimum: Double, maximum: Double): Double = minimum + next() * (maximum - minimum)

    fun int(maximumExclusive: Int): Int = Math.floor(next() * maximumExclusive).toInt()

    fun <T> choice(values: List<T>): T? = if (values.isEmpty()) null else values[int(values.size)]
}

internal class SearchPlan(
    val radiusScale: Double,
    val maxLegScale: Double,
    val nearScale: Double,
    val sectorScale: Double,
    val turnWeightScale: Double,
    val progressWeightScale: Double,
    val densityWeightScale: Double,
)

internal val DEFAULT_SEARCH_PLAN = SearchPlan(1.0, 1.0, 1.0, 1.0, 1.0, 1.0, 1.0)

internal fun buildDistanceFocusedPortalPool(
    annotatedPortals: List<RPortal>,
    startPortal: RPortal,
    exactPortalCount: Int,
    targets: Targets,
    options: RouteOptions,
    requiredPortalKeys: List<String>,
    endPortal: RPortal?,
): List<RPortal> {
    if (annotatedPortals.isEmpty()) return emptyList()
    if (!targets.prefersExtendedDistance || annotatedPortals.size <= exactPortalCount * 5) return annotatedPortals
    val protectedPortalKeys = HashSet<String>()
    listOfNotNull(coordKey(startPortal), coordKey(endPortal)).forEach { protectedPortalKeys += it }
    requiredPortalKeys.filter { it.isNotEmpty() }.forEach { protectedPortalKeys += it }
    val protectedPortals = annotatedPortals.filter { protectedPortalKeys.contains(coordKey(it)) }
    val targetSubsetCount = Math.min(
        annotatedPortals.size,
        Math.max(exactPortalCount * 5, protectedPortals.size + Math.max(60, exactPortalCount * 2)),
    )
    if (protectedPortals.size >= targetSubsetCount) return protectedPortals
    val exactSegmentCount = Math.max(1, exactPortalCount - (if (routeUsesPathDistance(options)) 1 else 0))
    val desiredHopMeters = clamp(getEffectiveDistanceTargetMinMeters(targets) / exactSegmentCount, 120.0, MAX_LEG_M * 3.6)

    class Ranked(val portal: RPortal, val score: Double)
    val ranked = ArrayList<Ranked>()
    annotatedPortals.forEach { portal ->
        if (protectedPortalKeys.contains(coordKey(portal))) return@forEach
        val distanceFromStart = Js.hypot(portal.x, portal.y)
        val distanceFromEnd = if (endPortal != null) Js.hypot(portal.x - endPortal.x, portal.y - endPortal.y) else distanceFromStart
        val corridorPenalty = if (endPortal != null) segmentDistanceMeters(portal, startPortal, endPortal).distance else 0.0
        val importedRangePenalty = if (endPortal != null) getImportedOrderRangePenalty(portal, startPortal, endPortal) else 0.0
        ranked += Ranked(
            portal,
            distanceFromStart + 0.28 * distanceFromEnd - 16 * portal.density - 0.12 * corridorPenalty - 0.35 * importedRangePenalty,
        )
    }
    Js.sort(ranked) { l, r -> r.score - l.score }
    var cellSize = clamp(desiredHopMeters * 0.42, 90.0, 340.0)
    var reducedCandidates: List<RPortal> = ranked.map { it.portal }
    while (cellSize >= 60) {
        val cellMap = LinkedHashMap<String, MutableList<Ranked>>()
        ranked.forEach { candidate ->
            val portal = candidate.portal
            val cellKey = Js.intString(Js.round(portal.x / cellSize)) + ":" + Js.intString(Js.round(portal.y / cellSize))
            val currentCell = cellMap[cellKey] ?: ArrayList()
            currentCell += candidate
            Js.sort(currentCell) { l, r -> r.score - l.score }
            while (currentCell.size > 2) currentCell.removeAt(currentCell.size - 1)
            cellMap[cellKey] = currentCell
        }
        val flat = ArrayList<Ranked>()
        cellMap.values.forEach { flat.addAll(it) }
        Js.sort(flat) { l, r -> r.score - l.score }
        reducedCandidates = flat.map { it.portal }
        if (protectedPortals.size + reducedCandidates.size >= targetSubsetCount) break
        cellSize *= 0.78
    }
    val selected = dedupeKeepFirst(protectedPortals)
    val selectedKeys = HashSet<String?>()
    selected.forEach { selectedKeys += coordKey(it) }
    val append = { portals: List<RPortal> ->
        portals.forEach { portal ->
            val key = coordKey(portal)
            if (key == null || selectedKeys.contains(key)) return@forEach
            if (selected.size >= targetSubsetCount) return@forEach
            selected += portal
            selectedKeys += key
        }
    }
    append(reducedCandidates)
    if (selected.size < targetSubsetCount) append(ranked.map { it.portal })
    return selected
}

internal fun buildSearchPlans(targets: Targets, requiresHardDistanceBounds: Boolean): List<SearchPlan> {
    if (!requiresHardDistanceBounds) return listOf(DEFAULT_SEARCH_PLAN)
    val ext = targets.prefersExtendedDistance
    val targetCenterMeters = (preferredMin(targets) + preferredMax(targets)) / 2
    val defaultCenterMeters = targets.defaultTargetCenterMeters
    val rawTargetScale = targetCenterMeters / Math.max(defaultCenterMeters, 1.0)
    val centerScale = clamp(if (rawTargetScale >= 1) Math.sqrt(rawTargetScale) else rawTargetScale, 0.72, if (ext) 4.2 else 1.9)
    val scales = arrayListOf(centerScale * 0.82, centerScale * 0.92, centerScale, centerScale * 1.08, centerScale * 1.18)
    if (ext) scales.addAll(listOf(centerScale * 1.32, centerScale * 1.5, centerScale * 1.72))
    val radiusScales = dedupeRoundedNumbers(scales)
    val plans = ArrayList<SearchPlan>()
    radiusScales.forEach { radiusScale ->
        val r = clamp(radiusScale, 0.72, if (ext) 4.5 else 1.7)
        val compactBias = if (r < 1) 1 - r else 0.0
        val expandBias = if (r > 1) r - 1 else 0.0
        val base = SearchPlan(
            radiusScale = r,
            maxLegScale = clamp(Math.sqrt(r), 0.82, if (ext) 2.1 else 1.38),
            nearScale = clamp(1 + (r - 1) * 0.25, if (ext) 0.55 else 0.82, 1.22),
            sectorScale = clamp(1 + (r - 1) * 0.22, 0.88, if (ext) 1.6 else 1.26),
            turnWeightScale = clamp(1 + compactBias * 0.22 - expandBias * 0.08, if (ext) 0.62 else 0.84, 1.24),
            progressWeightScale = clamp(1 + compactBias * 0.18 - expandBias * 0.1, if (ext) 0.62 else 0.84, 1.24),
            densityWeightScale = clamp(1 + compactBias * 0.08 - expandBias * 0.16, if (ext) 0.4 else 0.74, 1.18),
        )
        val up = r >= 1
        val aggressive = SearchPlan(
            radiusScale = clamp(r * (if (up) 1.08 else 0.95), 0.72, if (ext) 4.8 else 1.78),
            maxLegScale = clamp(base.maxLegScale * (if (up) 1.12 else 0.9), 0.8, if (ext) 2.35 else 1.48),
            nearScale = clamp(base.nearScale * (if (up) 0.8 else 1.08), if (ext) 0.45 else 0.8, 1.28),
            sectorScale = clamp(base.sectorScale * (if (up) 1.08 else 0.94), 0.84, if (ext) 1.72 else 1.32),
            turnWeightScale = clamp(base.turnWeightScale * (if (up) 0.72 else 1.08), if (ext) 0.5 else 0.8, 1.32),
            progressWeightScale = clamp(base.progressWeightScale * (if (up) 0.74 else 1.12), if (ext) 0.5 else 0.8, 1.32),
            densityWeightScale = clamp(base.densityWeightScale * (if (up) 0.58 else 1.1), if (ext) 0.28 else 0.68, 1.26),
        )
        plans += base
        plans += aggressive
        if (ext) {
            plans += SearchPlan(
                radiusScale = clamp(r * 1.12, 0.72, 5.1),
                maxLegScale = clamp(base.maxLegScale * 1.18, 0.9, 2.55),
                nearScale = clamp(base.nearScale * 0.66, 0.38, 1.05),
                sectorScale = clamp(base.sectorScale * 1.14, 0.92, 1.9),
                turnWeightScale = clamp(base.turnWeightScale * 0.58, 0.42, 1.18),
                progressWeightScale = clamp(base.progressWeightScale * 0.62, 0.42, 1.18),
                densityWeightScale = clamp(base.densityWeightScale * 0.4, 0.18, 1.1),
            )
        }
    }
    return plans
}

internal fun repairLoopClosure(
    route: List<RPortal>,
    annotatedPortals: List<RPortal>,
    startPortal: RPortal,
    targets: Targets,
    requiredPortalKeys: List<String>,
    options: RouteOptions,
    lockedTailPortalKey: String?,
): List<RPortal> {
    if (route.size < 2) return route
    val config = getLoopClosureConfig(options)
    if (!config.includesReturnToStart) return route
    val initialDistanceMeters = getRouteDistanceMeters(route, options)
    if (routeMatchesHardDistanceBounds(initialDistanceMeters, targets) && routeMatchesLoopClosure(route, options)) return route
    val exactPortalCount = route.size
    val protectedPortalKeys = HashSet<String?>()
    protectedPortalKeys += coordKey(startPortal)
    protectedPortalKeys += lockedTailPortalKey
    requiredPortalKeys.filter { it.isNotEmpty() }.forEach { protectedPortalKeys += it }
    val usedPortalKeys = keySet(route)
    val unusedNearStart = sortByKey(buildUnusedPool(annotatedPortals, usedPortalKeys)) { calculateDistanceMeters(startPortal, it) }
        .jsSlice(0, LOOP_REPAIR_UNUSED_LIMIT)
    val indexes = (1 until route.size).filter { !protectedPortalKeys.contains(coordKey(route[it])) }
    val movableRouteIndexes = sortByKey(indexes.toMutableList()) { calculateDistanceMeters(startPortal, route[it]) }
    val removableRouteIndexes = Js.sorted(indexes) { l, r -> (r - l).toDouble() }.jsSlice(0, LOOP_REPAIR_SWAP_LIMIT)

    var bestClosedRoute: List<RPortal>? = null
    var bestClosedScore = Double.POSITIVE_INFINITY
    var bestImprovedRoute: List<RPortal> = route
    var bestImprovedScore = computeRouteScore(route, targets, options)
    var bestImprovedTailGap = getTailGapMeters(route)

    fun considerCandidate(candidateRoute: List<RPortal>) {
        val normalizedRoute = dedupeKeepFirst(candidateRoute)
        if (normalizedRoute.size != exactPortalCount) return
        if (lockedTailPortalKey != null && coordKey(normalizedRoute[normalizedRoute.size - 1]) != lockedTailPortalKey) return
        val candidateDistanceMeters = getRouteDistanceMeters(normalizedRoute, options)
        if (!routeMatchesHardDistanceBounds(candidateDistanceMeters, targets)) return
        val candidateTailGapMeters = getTailGapMeters(normalizedRoute)
        val candidateScore = computeRouteScore(normalizedRoute, targets, options)
        if (candidateTailGapMeters <= config.acceptableTailGapMeters && candidateScore < bestClosedScore) {
            bestClosedRoute = normalizedRoute
            bestClosedScore = candidateScore
            return
        }
        if (candidateTailGapMeters + 0.5 < bestImprovedTailGap ||
            (Math.abs(candidateTailGapMeters - bestImprovedTailGap) <= 0.5 && candidateScore < bestImprovedScore)
        ) {
            bestImprovedRoute = normalizedRoute
            bestImprovedScore = candidateScore
            bestImprovedTailGap = candidateTailGapMeters
        }
    }

    val last = route[route.size - 1]
    movableRouteIndexes.forEach { routeIndex ->
        val candidate = ArrayList<RPortal>(route.size + 1)
        candidate.addAll(route.jsSlice(0, routeIndex))
        if (lockedTailPortalKey != null) {
            candidate.addAll(route.jsSlice(routeIndex + 1, -1))
            candidate += route[routeIndex]
            candidate += last
        } else {
            candidate.addAll(route.jsSlice(routeIndex + 1))
            candidate += route[routeIndex]
        }
        considerCandidate(candidate)
    }
    unusedNearStart.forEach { portal ->
        checkCancelled()
        removableRouteIndexes.forEach { routeIndex ->
            val candidate = ArrayList<RPortal>(route.size + 1)
            candidate.addAll(route.jsSlice(0, routeIndex))
            if (lockedTailPortalKey != null) {
                candidate.addAll(route.jsSlice(routeIndex + 1, -1))
                candidate += portal
                candidate += last
            } else {
                candidate.addAll(route.jsSlice(routeIndex + 1))
                candidate += portal
            }
            considerCandidate(candidate)
        }
    }
    return bestClosedRoute ?: bestImprovedRoute
}

internal fun <T> shuffle(values: List<T>, rng: JsRng): MutableList<T> {
    val next = ArrayList(values)
    var index = next.size - 1
    while (index > 0) {
        val swapIndex = rng.int(index + 1)
        val temp = next[index]
        next[index] = next[swapIndex]
        next[swapIndex] = temp
        index -= 1
    }
    return next
}

internal fun buildBackboneSector(
    annotatedPortals: List<RPortal>,
    startPortal: RPortal,
    startPortalKey: String,
    ringMinMeters: Double,
    ringMaxMeters: Double,
    sectorCount: Int,
    rng: JsRng,
): List<Int> {
    val adjustedMinMeters = ringMinMeters * rng.range(0.9, 1.1)
    val adjustedMaxMeters = ringMaxMeters * rng.range(0.9, 1.1)
    val sectorBins = List(sectorCount) { ArrayList<Int>() }
    annotatedPortals.forEachIndexed { portalIndex, portal ->
        if (portal.portalKey == startPortalKey) return@forEachIndexed
        val distanceMeters = calculateDistanceMeters(startPortal, portal)
        if (distanceMeters < adjustedMinMeters || distanceMeters > adjustedMaxMeters) return@forEachIndexed
        val angle = bearingRadians(startPortal, portal)
        val sectorIndex = Math.floor((angle / (2 * PI)) * sectorCount).toInt() % sectorCount
        sectorBins[sectorIndex] += portalIndex
    }
    val shuffledBins = sectorBins.map { shuffle(it, rng) }
    val sequence = ArrayList<Int>()
    val seen = HashSet<Int>()
    val startSector = rng.int(sectorCount)
    for (sectorOffset in 0 until sectorCount) {
        val sector = shuffledBins[(startSector + sectorOffset) % sectorCount]
        if (sector.isEmpty()) continue
        val takeCount = if (rng.next() < 0.6) 1 else 2
        sector.jsSlice(0, takeCount).forEach { portalIndex ->
            if (!seen.add(portalIndex)) return@forEach
            sequence += portalIndex
        }
    }
    return sequence
}

internal class GreedyWeights(val kPick: Int = TOPK_BACKBONE_PICK, val turnWeight: Double = 430.0, val progressWeight: Double = 200.0, val densityWeight: Double = 40.0)

internal fun buildBackboneGreedy(
    annotatedPortals: List<RPortal>,
    startPortal: RPortal,
    startPortalKey: String,
    ringMinMeters: Double,
    ringMaxMeters: Double,
    rng: JsRng,
    weights: GreedyWeights,
): List<Int> {
    var candidateIndexes = annotatedPortals.indices.filter { i ->
        val portal = annotatedPortals[i]
        if (portal.portalKey == startPortalKey) return@filter false
        val d = calculateDistanceMeters(startPortal, portal)
        d >= ringMinMeters * 0.8 && d <= ringMaxMeters * 1.1
    }
    if (candidateIndexes.size < 12) {
        candidateIndexes = annotatedPortals.indices.filter { annotatedPortals[it].portalKey != startPortalKey }
    }
    val clockwise = rng.choice(listOf(true, false))!!
    var currentPortal = startPortal
    var currentBearing = rng.range(0.0, 2 * PI)
    val usedIndexes = HashSet<Int>()
    val sequence = ArrayList<Int>()
    val stepCount = Js.round(rng.range(14.0, 18.0)).toInt()
    for (stepIndex in 0 until stepCount) {
        val availableIndexes = candidateIndexes.filter { !usedIndexes.contains(it) }
        if (availableIndexes.isEmpty()) break
        var nearbyIndexes: MutableList<Int> = availableIndexes.filter { i ->
            val d = calculateDistanceMeters(currentPortal, annotatedPortals[i])
            d >= 80 && d <= MAX_LEG_M * 2
        }.toMutableList()
        if (nearbyIndexes.isEmpty()) nearbyIndexes = availableIndexes.toMutableList()
        val cp = currentPortal
        val cb = currentBearing
        val currentAngle = bearingRadians(startPortal, cp)
        sortByKey(nearbyIndexes) { portalIndex ->
            val portal = annotatedPortals[portalIndex]
            val distanceMeters = calculateDistanceMeters(cp, portal)
            if (distanceMeters < 0.001) {
                Double.POSITIVE_INFINITY
            } else {
                val bearing = bearingRadians(cp, portal)
                val turn = Math.abs(((bearing - cb + PI) % (2 * PI)) - PI)
                val nextAngle = bearingRadians(startPortal, portal)
                val angularProgress = if (clockwise) (nextAngle - currentAngle + 2 * PI) % (2 * PI) else (currentAngle - nextAngle + 2 * PI) % (2 * PI)
                val progressPenalty = if (angularProgress >= 0.05) 0 else 1
                0.7 * distanceMeters + weights.turnWeight * turn + weights.progressWeight * progressPenalty - weights.densityWeight * portal.density
            }
        }
        val picks = nearbyIndexes.jsSlice(0, Math.max(1, Math.min(weights.kPick, nearbyIndexes.size)))
        val nextPortalIndex = rng.choice(picks)!!
        usedIndexes += nextPortalIndex
        sequence += nextPortalIndex
        currentBearing = bearingRadians(currentPortal, annotatedPortals[nextPortalIndex])
        currentPortal = annotatedPortals[nextPortalIndex]
    }
    return sequence
}

internal class AnchoredWeights(
    val kPick: Int = TOPK_BACKBONE_PICK,
    val corridorWeight: Double = 0.6,
    val turnWeight: Double = 240.0,
    val headingWeight: Double = 210.0,
    val progressWeight: Double = 1.35,
    val densityWeight: Double = 28.0,
    val importOrderWeight: Double = 0.22,
)

internal fun buildBackboneAnchoredGreedy(
    annotatedPortals: List<RPortal>,
    startPortal: RPortal,
    startPortalKey: String,
    endPortal: RPortal?,
    rng: JsRng,
    weights: AnchoredWeights,
): List<Int> {
    if (endPortal == null) return emptyList()
    val endPortalKey = coordKey(endPortal)
    val pathLengthMeters = Math.max(calculateDistanceMeters(startPortal, endPortal), 1.0)
    val preferredStepCount = Js.round(rng.range(12.0, 18.0)).toInt()
    val candidateIndexes = annotatedPortals.indices.filter { i ->
        val p = annotatedPortals[i]
        p.portalKey != startPortalKey && coordKey(p) != endPortalKey
    }
    val usedIndexes = HashSet<Int>()
    val sequence = ArrayList<Int>()
    var currentPortal = startPortal
    var currentBearing = bearingRadians(startPortal, endPortal)
    for (stepIndex in 0 until preferredStepCount) {
        val remainingDistanceToEndMeters = calculateDistanceMeters(currentPortal, endPortal)
        if (remainingDistanceToEndMeters <= MAX_LEG_M * 1.35 && sequence.size >= 4) break
        val availableIndexes = candidateIndexes.filter { !usedIndexes.contains(it) }
        if (availableIndexes.isEmpty()) break
        val cp = currentPortal
        var nearbyIndexes: MutableList<Int> = availableIndexes.filter { i ->
            val hop = calculateDistanceMeters(cp, annotatedPortals[i])
            hop >= 40 && hop <= MAX_LEG_M * 2.3
        }.toMutableList()
        if (nearbyIndexes.size < Math.max(5, weights.kPick * 2)) {
            nearbyIndexes = availableIndexes.filter { i ->
                val nextRemaining = calculateDistanceMeters(annotatedPortals[i], endPortal)
                nextRemaining < remainingDistanceToEndMeters + Math.min(150.0, pathLengthMeters * 0.04)
            }.toMutableList()
        }
        if (nearbyIndexes.isEmpty()) nearbyIndexes = availableIndexes.toMutableList()
        val headingToEnd = bearingRadians(cp, endPortal)
        val cb = currentBearing
        sortByKey(nearbyIndexes) { portalIndex ->
            val portal = annotatedPortals[portalIndex]
            val hopDistanceMeters = calculateDistanceMeters(cp, portal)
            val nextRemainingDistanceMeters = calculateDistanceMeters(portal, endPortal)
            val progressMeters = remainingDistanceToEndMeters - nextRemainingDistanceMeters
            val corridorDistanceMeters = segmentDistanceMeters(portal, cp, endPortal).distance
            val heading = bearingRadians(cp, portal)
            val turnFromCurrentBearing = Math.abs(((heading - cb + PI) % (2 * PI)) - PI)
            val headingTurn = Math.abs(((heading - headingToEnd + PI) % (2 * PI)) - PI)
            val importOrderDelta = portal.sourceOrderIndex - cp.sourceOrderIndex
            val importOrderPenalty = if (importOrderDelta >= 0) 0 else -importOrderDelta
            val overshootPenalty = getEndAnchorOvershootPenalty(portal, endPortal)
            val importedRangePenalty = getImportedOrderRangePenalty(portal, startPortal, endPortal)
            val backwardPenalty = if (progressMeters >= MIN_PROGRESS_M) 0.0 else Math.abs(progressMeters) * weights.progressWeight * 2.6 + 120
            0.82 * hopDistanceMeters +
                0.38 * nextRemainingDistanceMeters +
                weights.corridorWeight * corridorDistanceMeters +
                weights.turnWeight * turnFromCurrentBearing +
                weights.headingWeight * headingTurn +
                1.4 * overshootPenalty +
                0.9 * importedRangePenalty +
                backwardPenalty +
                weights.importOrderWeight * importOrderPenalty -
                weights.densityWeight * portal.density -
                weights.progressWeight * Math.max(0.0, progressMeters)
        }
        val picks = nearbyIndexes.jsSlice(0, Math.max(1, Math.min(weights.kPick, nearbyIndexes.size)))
        val nextPortalIndex = rng.choice(picks)!!
        usedIndexes += nextPortalIndex
        sequence += nextPortalIndex
        currentBearing = bearingRadians(currentPortal, annotatedPortals[nextPortalIndex])
        currentPortal = annotatedPortals[nextPortalIndex]
    }
    return sequence
}

/** Shared densify step of bridgeAndDensify and bridgeAndDensifyAnchored: portals near each sub-leg. */
private fun densifySublegs(
    sublegs: List<RPortal>,
    pool: MutableList<RPortal>,
    densified: MutableList<RPortal>,
    nearMeters: Double,
    bboxPadding: Double,
    insertions: IntArray,
) {
    for (sublegIndex in 0 until sublegs.size - 1) {
        if (insertions[0] >= MAX_TOTAL_INSERTS) break
        val sublegStart = sublegs[sublegIndex]
        val sublegEnd = sublegs[sublegIndex + 1]
        val minX = Math.min(sublegStart.x, sublegEnd.x) - bboxPadding
        val maxX = Math.max(sublegStart.x, sublegEnd.x) + bboxPadding
        val minY = Math.min(sublegStart.y, sublegEnd.y) - bboxPadding
        val maxY = Math.max(sublegStart.y, sublegEnd.y) + bboxPadding
        val midpointX = (sublegStart.x + sublegEnd.x) / 2
        val midpointY = (sublegStart.y + sublegEnd.y) / 2
        val inBox = pool.filter { it.x >= minX && it.x <= maxX && it.y >= minY && it.y <= maxY }.toMutableList()
        val candidates = sortByKey(inBox) { p ->
            val dx = p.x - midpointX
            val dy = p.y - midpointY
            dx * dx + dy * dy
        }.jsSlice(0, MAX_NEAR_SCAN)
        val nearCandidates = ArrayList<Pair<RPortal, Double>>()
        candidates.forEach { portal ->
            if (nearCandidates.size >= MAX_NEAR_INSERTIONS) return@forEach
            val segment = segmentDistanceMeters(portal, sublegStart, sublegEnd)
            if (segment.distance <= nearMeters) nearCandidates += portal to segment.t
        }
        Js.sort(nearCandidates) { l, r -> l.second - r.second }
        nearCandidates.forEach { (portal, _) ->
            densified += portal
            pool.spliceOut(portal)
            insertions[0] += 1
        }
        densified += sublegEnd
    }
}

internal fun bridgeAndDensify(
    orderIndexes: List<Int>,
    annotatedPortals: List<RPortal>,
    startPortal: RPortal,
    maxLegMeters: Double,
    nearMeters: Double,
): MutableList<RPortal> {
    if (orderIndexes.isEmpty()) return arrayListOf(startPortal)
    val route = ArrayList<RPortal>()
    route += startPortal
    orderIndexes.forEach { route += annotatedPortals[it] }
    route += startPortal
    val pool = buildUnusedPool(annotatedPortals, keySet(route))
    val densified = ArrayList<RPortal>()
    densified += route[0]
    val insertions = intArrayOf(0)
    val bboxPadding = nearMeters * 1.6
    for (legIndex in 0 until route.size - 1) {
        val portalA = route[legIndex]
        val portalB = route[legIndex + 1]
        val bridgePortals = ArrayList<RPortal>()
        var currentX = portalA.x
        var currentY = portalA.y
        var remaining = Js.hypot(portalB.x - currentX, portalB.y - currentY)
        var bridgeSteps = 0
        while (remaining > maxLegMeters && pool.isNotEmpty() && insertions[0] < MAX_TOTAL_INSERTS && bridgeSteps < MAX_BRIDGE_STEPS) {
            bridgeSteps += 1
            val cx = currentX
            val cy = currentY
            val bridgeCandidates = pool.filter { Js.hypot(it.x - cx, it.y - cy) <= MAX_LEG_M * 1.25 }.toMutableList()
            if (bridgeCandidates.isEmpty()) break
            sortByKey(bridgeCandidates) { p -> 0.7 * Js.hypot(p.x - cx, p.y - cy) + 0.3 * Js.hypot(portalB.x - p.x, portalB.y - p.y) }
            val best = bridgeCandidates[0]
            val newRemaining = Js.hypot(portalB.x - best.x, portalB.y - best.y)
            if (remaining - newRemaining < MIN_PROGRESS_M) break
            bridgePortals += best
            pool.spliceOut(best)
            insertions[0] += 1
            currentX = best.x
            currentY = best.y
            remaining = newRemaining
        }
        val sublegs = ArrayList<RPortal>()
        sublegs += portalA
        sublegs.addAll(bridgePortals)
        sublegs += portalB
        densifySublegs(sublegs, pool, densified, nearMeters, bboxPadding, insertions)
    }
    val cleaned = dedupeKeepFirst(densified)
    if (cleaned.size > 1 && coordKey(cleaned[cleaned.size - 1]) == coordKey(startPortal)) cleaned.removeAt(cleaned.size - 1)
    return cleaned
}

internal fun bridgeAndDensifyAnchored(
    orderIndexes: List<Int>,
    annotatedPortals: List<RPortal>,
    startPortal: RPortal,
    endPortal: RPortal?,
    maxLegMeters: Double,
    nearMeters: Double,
): MutableList<RPortal> {
    if (endPortal == null) return bridgeAndDensify(orderIndexes, annotatedPortals, startPortal, maxLegMeters, nearMeters)
    val route = ArrayList<RPortal>()
    route += startPortal
    orderIndexes.forEach { route += annotatedPortals[it] }
    route += endPortal
    val pool = buildUnusedPool(annotatedPortals, keySet(route))
    val densified = ArrayList<RPortal>()
    densified += route[0]
    val insertions = intArrayOf(0)
    val bboxPadding = nearMeters * 1.6
    for (legIndex in 0 until route.size - 1) {
        val portalA = route[legIndex]
        val portalB = route[legIndex + 1]
        val bridgePortals = ArrayList<RPortal>()
        var currentX = portalA.x
        var currentY = portalA.y
        var previousBridgePortal = portalA
        var remaining = Js.hypot(portalB.x - currentX, portalB.y - currentY)
        var bridgeSteps = 0
        while (remaining > maxLegMeters && pool.isNotEmpty() && insertions[0] < MAX_TOTAL_INSERTS && bridgeSteps < MAX_BRIDGE_STEPS) {
            bridgeSteps += 1
            val cx = currentX
            val cy = currentY
            val prev = previousBridgePortal
            val bridgeCandidates = pool.filter { Js.hypot(it.x - cx, it.y - cy) <= MAX_LEG_M * 1.35 }.toMutableList()
            if (bridgeCandidates.isEmpty()) break
            val desiredBearing = bearingRadians(prev, portalB)
            sortByKey(bridgeCandidates) { p ->
                val bearing = bearingRadians(prev, p)
                val turnPenalty = Math.abs(((bearing - desiredBearing + PI) % (2 * PI)) - PI)
                val remainingMeters = Js.hypot(portalB.x - p.x, portalB.y - p.y)
                0.72 * Js.hypot(p.x - cx, p.y - cy) + 0.28 * remainingMeters + 180 * turnPenalty
            }
            val best = bridgeCandidates[0]
            val newRemaining = Js.hypot(portalB.x - best.x, portalB.y - best.y)
            if (remaining - newRemaining < MIN_PROGRESS_M) break
            bridgePortals += best
            pool.spliceOut(best)
            insertions[0] += 1
            currentX = best.x
            currentY = best.y
            previousBridgePortal = best
            remaining = newRemaining
        }
        val sublegs = ArrayList<RPortal>()
        sublegs += portalA
        sublegs.addAll(bridgePortals)
        sublegs += portalB
        densifySublegs(sublegs, pool, densified, nearMeters, bboxPadding, insertions)
    }
    return dedupeKeepFirst(densified)
}

internal fun augmentWithUnusedNearRoute(route: List<RPortal>, annotatedPortals: List<RPortal>, extraNearMeters: Double, addLimit: Int): MutableList<RPortal> {
    if (route.isEmpty() || addLimit <= 0) return route.toMutableList()
    val pool = buildUnusedPool(annotatedPortals, keySet(route))
    val nextRoute = ArrayList<RPortal>()
    nextRoute += route[0]
    val bboxPadding = extraNearMeters * 1.6
    var addedCount = 0
    for (legIndex in 0 until route.size - 1) {
        val portalA = route[legIndex]
        val portalB = route[legIndex + 1]
        val minX = Math.min(portalA.x, portalB.x) - bboxPadding
        val maxX = Math.max(portalA.x, portalB.x) + bboxPadding
        val minY = Math.min(portalA.y, portalB.y) - bboxPadding
        val maxY = Math.max(portalA.y, portalB.y) + bboxPadding
        val midpointX = (portalA.x + portalB.x) / 2
        val midpointY = (portalA.y + portalB.y) / 2
        val inBox = pool.filter { it.x >= minX && it.x <= maxX && it.y >= minY && it.y <= maxY }.toMutableList()
        val candidates = sortByKey(inBox) { p ->
            val dx = p.x - midpointX
            val dy = p.y - midpointY
            dx * dx + dy * dy
        }.jsSlice(0, MAX_NEAR_SCAN)
        val nearby = ArrayList<Pair<RPortal, Double>>()
        candidates.forEach { portal ->
            if (addedCount >= addLimit) return@forEach
            val segment = segmentDistanceMeters(portal, portalA, portalB)
            if (segment.distance <= extraNearMeters) nearby += portal to segment.t
        }
        Js.sort(nearby) { l, r -> l.second - r.second }
        nearby.forEach { (portal, _) ->
            if (addedCount >= addLimit) return@forEach
            nextRoute += portal
            pool.spliceOut(portal)
            addedCount += 1
        }
        nextRoute += portalB
    }
    return dedupeKeepFirst(nextRoute)
}

internal fun extendTailTowardsStart(
    route: MutableList<RPortal>,
    annotatedPortals: List<RPortal>,
    startPortal: RPortal,
    targets: Targets,
    options: RouteOptions,
    tailTargetPortal: RPortal,
    endPortal: RPortal?,
): MutableList<RPortal> {
    if (route.isEmpty()) return route
    val config = getLoopClosureConfig(options)
    if (!config.shouldExtendTail) return route
    val pool = buildUnusedPool(annotatedPortals, keySet(route))
    val maxTotalMeters = Math.min(targets.generationMaxMeters, Math.max(BASE_TARGET_MAX_M + 1500, preferredMax(targets) + 1500))
    while (pool.isNotEmpty()) {
        checkCancelled()
        val lastPortal = route[route.size - 1]
        val tailDistanceMeters = calculateDistanceMeters(lastPortal, tailTargetPortal)
        if (tailDistanceMeters <= Math.min(Math.max(MAX_TAIL_M, config.preferredTailGapMeters), config.acceptableTailGapMeters) ||
            getProjectedRouteDistanceMeters(route, options, endPortal) >= maxTotalMeters
        ) break
        val viable = pool.filter { portal ->
            val step = Js.hypot(portal.x - lastPortal.x, portal.y - lastPortal.y)
            val nextTail = calculateDistanceMeters(portal, tailTargetPortal)
            step <= MAX_LEG_M * 1.6 && tailDistanceMeters - nextTail >= MIN_PROGRESS_M &&
                projectedDistanceWith(route, portal, options, endPortal) <= maxTotalMeters
        }.toMutableList()
        if (viable.isEmpty()) break
        sortByKey(viable) { p ->
            0.8 * Js.hypot(p.x - lastPortal.x, p.y - lastPortal.y) + 0.4 * calculateDistanceMeters(p, tailTargetPortal) +
                1.2 * getEndAnchorOvershootPenalty(p, endPortal)
        }
        val nextPortal = viable[0]
        route += nextPortal
        pool.spliceOut(nextPortal)
    }
    return route
}

internal fun fillWithUnusedGreedy(
    route: MutableList<RPortal>,
    annotatedPortals: List<RPortal>,
    startPortal: RPortal,
    exactCount: Int,
    targets: Targets,
    options: RouteOptions,
    tailTargetPortal: RPortal,
    endPortal: RPortal?,
): MutableList<RPortal> {
    if (route.isEmpty()) return route
    val pool = buildUnusedPool(annotatedPortals, keySet(route))
    val maxTotalMeters = Math.min(targets.generationMaxMeters, Math.max(BASE_TARGET_MAX_M + 2500, preferredMax(targets) + 2500))
    var guardCount = 0
    val ext = targets.prefersExtendedDistance
    val segmentCountForTarget = Math.max(1, exactCount - (if (routeUsesPathDistance(options)) 1 else 0))
    val preferredHopMeters = clamp(preferredMin(targets) / Math.max(segmentCountForTarget, 1), MAX_LEG_M * 0.75, MAX_LEG_M * 2.4)
    while (route.size < exactCount && pool.isNotEmpty() && guardCount < MAX_EXTEND_TRIES) {
        guardCount += 1
        checkCancelled()
        val lastPortal = route[route.size - 1]
        val pressure = computeDistancePressureState(route, exactCount, targets, options, endPortal)
        val targetGainMeters = clamp(Math.max(preferredHopMeters, pressure.targetHopMeters), MAX_LEG_M * 0.75, MAX_LEG_M * (if (ext) 4.4 else 2.4))
        val hopLimitMeters = clamp(
            Math.max(MAX_LEG_M * (if (ext) 1.9 else 1.45), targetGainMeters * 1.9),
            MAX_LEG_M * 1.1,
            MAX_LEG_M * (if (ext) 4.8 else 2.6),
        )
        var candidates: MutableList<RPortal> = pool.filter { Js.hypot(it.x - lastPortal.x, it.y - lastPortal.y) <= hopLimitMeters }.toMutableList()
        if (candidates.isEmpty()) {
            val limit = clamp(
                Math.max(MAX_LEG_M * (if (ext) 2.6 else 2.0), targetGainMeters * 2.4),
                MAX_LEG_M * 1.2,
                MAX_LEG_M * (if (ext) 5.4 else 2.8),
            )
            candidates = pool.filter { Js.hypot(it.x - lastPortal.x, it.y - lastPortal.y) <= limit }.toMutableList()
        }
        if (candidates.isEmpty()) break
        if (ext && pressure.isUnderPressure) {
            val longGain = candidates.filter { estimateAppendDistanceGain(route, it, options, endPortal) >= targetGainMeters * 0.68 }
            if (longGain.isNotEmpty()) candidates = longGain.toMutableList()
        }
        val lastToTail = calculateDistanceMeters(lastPortal, tailTargetPortal)
        sortByKey(candidates) { p ->
            val hop = Js.hypot(p.x - lastPortal.x, p.y - lastPortal.y)
            val tailDistance = calculateDistanceMeters(p, tailTargetPortal)
            val progressGain = Math.max(0.0, lastToTail - tailDistance)
            val appendGain = estimateAppendDistanceGain(route, p, options, endPortal)
            if (ext) {
                0.22 * Math.abs(appendGain - targetGainMeters) +
                    0.34 * Math.max(0.0, targetGainMeters - appendGain) -
                    0.58 * appendGain -
                    0.16 * tailDistance -
                    0.08 * progressGain +
                    1.15 * getEndAnchorOvershootPenalty(p, endPortal) -
                    0.08 * p.density
            } else {
                0.8 * hop + 0.35 * tailDistance - 0.25 * progressGain + 1.15 * getEndAnchorOvershootPenalty(p, endPortal) - 0.05 * p.density
            }
        }
        val nextPortal = candidates.firstOrNull { projectedDistanceWith(route, it, options, endPortal) <= maxTotalMeters } ?: break
        route += nextPortal
        pool.spliceOut(nextPortal)
    }
    return route
}

internal fun insertAlongAnchoredCorridor(
    route: List<RPortal>,
    annotatedPortals: List<RPortal>,
    exactCount: Int,
    targets: Targets,
    options: RouteOptions,
    endPortal: RPortal?,
): MutableList<RPortal> {
    if (endPortal == null || route.isEmpty() || route.size >= exactCount) return route as? MutableList<RPortal> ?: route.toMutableList()
    val endKey = coordKey(endPortal)
    var nextRoute: List<RPortal> = dedupeKeepFirst(route.filter { coordKey(it) != endKey })
    val startPortal = nextRoute[0]
    val anchorLengthMeters = Math.max(calculateDistanceMeters(startPortal, endPortal), 1.0)
    var guardCount = 0
    while (nextRoute.size < exactCount && guardCount < Math.min(MAX_EXTEND_TRIES, exactCount * 20)) {
        guardCount += 1
        checkCancelled()
        val pool = buildUnusedPool(annotatedPortals, keySet(nextRoute)).filter { coordKey(it) != endKey }
        val hasInRangeUnusedPortals = pool.any { getImportedOrderRangePenalty(it, startPortal, endPortal) == 0.0 }
        if (pool.isEmpty()) break
        val routeWithEnd = ArrayList(nextRoute)
        routeWithEnd += endPortal
        var bestCandidateRoute: List<RPortal>? = null
        var bestCandidateScore = Double.POSITIVE_INFINITY
        for (segmentIndex in 0 until routeWithEnd.size - 1) {
            val portalA = routeWithEnd[segmentIndex]
            val portalB = routeWithEnd[segmentIndex + 1]
            val segmentLengthMeters = Math.max(calculateDistanceMeters(portalA, portalB), 1.0)
            val segmentWindowMeters = clamp(segmentLengthMeters * 0.45, 110.0, 260.0)
            val progressA = if (segmentIndex == 0) 0.0 else getEndAnchorProjectionFraction(portalA, endPortal)
            val progressB = if (coordKey(portalB) == endKey) 1.0 else getEndAnchorProjectionFraction(portalB, endPortal)
            val progressMin = Math.min(progressA, progressB) - 0.02
            val progressMax = Math.max(progressA, progressB) + 0.04

            class Local(val portal: RPortal, val legDistanceMeters: Double, val distanceToA: Double, val distanceToB: Double, val localScore: Double)
            val local = ArrayList<Local>()
            pool.forEach { portal ->
                val legDistance = segmentDistanceMeters(portal, portalA, portalB)
                val distanceToA = calculateDistanceMeters(portalA, portal)
                val distanceToB = calculateDistanceMeters(portal, portalB)
                val progress = getEndAnchorProjectionFraction(portal, endPortal)
                val progressOutside = if (progress < progressMin) progressMin - progress else if (progress > progressMax) progress - progressMax else 0.0
                val addedDistanceMeters = distanceToA + distanceToB - segmentLengthMeters
                val localScore = 0.85 * addedDistanceMeters +
                    1.3 * legDistance.distance +
                    480 * progressOutside +
                    2.2 * getEndAnchorOvershootPenalty(portal, endPortal) +
                    1.6 * getImportedOrderRangePenalty(portal, startPortal, endPortal) +
                    0.08 * Math.abs(progress - (progressA + progressB) / 2) * anchorLengthMeters -
                    10 * portal.density
                val c = Local(portal, legDistance.distance, distanceToA, distanceToB, localScore)
                if (c.localScore.isFinite() &&
                    (!hasInRangeUnusedPortals || getImportedOrderRangePenalty(portal, startPortal, endPortal) == 0.0) &&
                    (c.legDistanceMeters <= segmentWindowMeters || (c.distanceToA <= MAX_LEG_M * 1.7 && c.distanceToB <= MAX_LEG_M * 1.7))
                ) local += c
            }
            Js.sort(local) { l, r -> l.localScore - r.localScore }
            local.jsSlice(0, 6).forEach { c ->
                val candidateRoute = ArrayList<RPortal>(nextRoute.size + 1)
                candidateRoute.addAll(nextRoute.jsSlice(0, segmentIndex + 1))
                candidateRoute += c.portal
                candidateRoute.addAll(nextRoute.jsSlice(segmentIndex + 1))
                val candidateDistanceMeters = getProjectedRouteDistanceMeters(candidateRoute, options, endPortal)
                if (candidateDistanceMeters > targets.generationMaxMeters) return@forEach
                val candidateScore = computeProjectedRouteScore(candidateRoute, targets, options, endPortal)
                if (candidateScore < bestCandidateScore) {
                    bestCandidateScore = candidateScore
                    bestCandidateRoute = candidateRoute
                }
            }
        }
        nextRoute = bestCandidateRoute ?: break
    }
    return nextRoute.toMutableList()
}

internal fun detourOutwardFill(
    route: MutableList<RPortal>,
    annotatedPortals: List<RPortal>,
    startPortal: RPortal,
    needCount: Int,
    targets: Targets,
    options: RouteOptions,
    tailTargetPortal: RPortal,
    endPortal: RPortal?,
): MutableList<RPortal> {
    if (route.isEmpty() || needCount <= 0) return route
    val pool = buildUnusedPool(annotatedPortals, keySet(route))
    var remainingCount = needCount
    var guardCount = 0
    val ext = targets.prefersExtendedDistance
    while (remainingCount > 0 && pool.isNotEmpty() && guardCount < MAX_EXTEND_TRIES) {
        guardCount += 1
        checkCancelled()
        val lastPortal = route[route.size - 1]
        val pressure = computeDistancePressureState(route, route.size + remainingCount, targets, options, endPortal)
        val targetGainMeters = clamp(Math.max(pressure.targetHopMeters, MAX_LEG_M * 1.05), MAX_LEG_M * 0.9, MAX_LEG_M * 5)
        var candidatePool: MutableList<RPortal> = pool
        if (ext && pressure.isUnderPressure) {
            val longGain = pool.filter { estimateAppendDistanceGain(route, it, options, endPortal) >= targetGainMeters * 0.7 }
            if (longGain.isNotEmpty()) candidatePool = longGain.toMutableList()
        }
        val lastToTail = calculateDistanceMeters(lastPortal, tailTargetPortal)
        // Sorts the pool itself when no long-gain subset was taken, as the JavaScript does.
        sortByKey(candidatePool) { p ->
            val appendGain = estimateAppendDistanceGain(route, p, options, endPortal)
            if (ext) {
                0.22 * Math.abs(appendGain - targetGainMeters) +
                    0.34 * Math.max(0.0, targetGainMeters - appendGain) -
                    0.54 * appendGain +
                    0.14 * calculateDistanceMeters(p, tailTargetPortal) +
                    1.25 * getEndAnchorOvershootPenalty(p, endPortal) -
                    20 * p.density
            } else {
                Js.hypot(p.x - lastPortal.x, p.y - lastPortal.y) +
                    0.2 * calculateDistanceMeters(p, tailTargetPortal) -
                    0.18 * Math.max(0.0, lastToTail - calculateDistanceMeters(p, tailTargetPortal)) +
                    1.25 * getEndAnchorOvershootPenalty(p, endPortal) -
                    30 * p.density
            }
        }
        val targetPortal = candidatePool[0]
        var currentX = lastPortal.x
        var currentY = lastPortal.y
        var previousRemainingDistance = Js.hypot(targetPortal.x - currentX, targetPortal.y - currentY)
        var bridgeSteps = 0
        while (previousRemainingDistance > MAX_LEG_M && remainingCount > 0 && bridgeSteps < MAX_BRIDGE_STEPS) {
            bridgeSteps += 1
            val cx = currentX
            val cy = currentY
            val candidates = pool.filter { it.portalKey != targetPortal.portalKey && Js.hypot(it.x - cx, it.y - cy) <= MAX_LEG_M * 1.5 }.toMutableList()
            if (candidates.isEmpty()) break
            sortByKey(candidates) { p -> 0.75 * Js.hypot(p.x - cx, p.y - cy) + 0.25 * Js.hypot(targetPortal.x - p.x, targetPortal.y - p.y) }
            val bridgePortal = candidates[0]
            val nextRemainingDistance = Js.hypot(targetPortal.x - bridgePortal.x, targetPortal.y - bridgePortal.y)
            if (previousRemainingDistance - nextRemainingDistance < MIN_PROGRESS_M) break
            if (projectedDistanceWith(route, bridgePortal, options, endPortal) > targets.generationMaxMeters) break
            route += bridgePortal
            pool.spliceOut(bridgePortal)
            remainingCount -= 1
            currentX = bridgePortal.x
            currentY = bridgePortal.y
            previousRemainingDistance = nextRemainingDistance
        }
        if (remainingCount <= 0 || !pool.containsSame(targetPortal)) continue
        if (projectedDistanceWith(route, targetPortal, options, endPortal) > targets.generationMaxMeters) break
        route += targetPortal
        pool.spliceOut(targetPortal)
        remainingCount -= 1
        if (remainingCount <= 0 || (ext && pressure.isUnderPressure)) break
        val targetToTail = calculateDistanceMeters(targetPortal, tailTargetPortal)
        val neighbors = pool.filter { Js.hypot(it.x - targetPortal.x, it.y - targetPortal.y) <= 120 }.toMutableList()
        sortByKey(neighbors) { p ->
            Js.hypot(p.x - targetPortal.x, p.y - targetPortal.y) -
                0.25 * Math.max(0.0, targetToTail - calculateDistanceMeters(p, tailTargetPortal)) +
                1.1 * getEndAnchorOvershootPenalty(p, endPortal) -
                15 * p.density
        }
        neighbors.jsSlice(0, 3).forEach { portal ->
            if (remainingCount <= 0) return@forEach
            if (projectedDistanceWith(route, portal, options, endPortal) > targets.generationMaxMeters) return@forEach
            route += portal
            pool.spliceOut(portal)
            remainingCount -= 1
        }
    }
    return route
}

internal fun forceFillRemaining(route: MutableList<RPortal>, annotatedPortals: List<RPortal>, exactCount: Int, tailTargetPortal: RPortal?): MutableList<RPortal> {
    if (route.isEmpty()) return route
    val pool = buildUnusedPool(annotatedPortals, keySet(route))
    while (route.size < exactCount && pool.isNotEmpty()) {
        checkCancelled()
        val lastPortal = route[route.size - 1]
        sortByKey(pool) { p ->
            calculateDistanceMeters(lastPortal, p) +
                (if (tailTargetPortal != null) 0.2 * calculateDistanceMeters(p, tailTargetPortal) else 0.0) +
                (if (tailTargetPortal != null) 1.1 * getEndAnchorOvershootPenalty(p, tailTargetPortal) else 0.0)
        }
        route += pool.removeAt(0)
    }
    return route
}

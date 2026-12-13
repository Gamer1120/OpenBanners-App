package org.openbanners.app.ui.detail

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max

/**
 * Start markers on the banner page route map (website bannerDetails/startMarkers.js).
 * Missions that begin at the same portal share one marker with every number stacked in it
 * (like Bannergress' cluster pin); markers that would overlap at the current zoom merge into
 * one cluster pill. Positions are (latitude, longitude); indexes are 0-based mission indexes.
 */
object StartMarkers {
    /** Same tolerance as the finish check (~15 m). */
    const val SAME_START_DEGREES = 0.00015

    /** Start markers closer together than this many screen dp share one cluster marker. */
    const val CLUSTER_RADIUS = 26.0

    /** Waypoints of every mission show from this zoom level on (the selected mission's always). */
    const val WAYPOINTS_FROM_ZOOM = 15.0

    data class Group(val position: Pair<Double, Double>, val indexes: List<Int>)
    data class Badge(val label: String, val indexes: List<Int>)
    data class Reach(val x: Double, val y: Double)
    data class Cluster(val position: Pair<Double, Double>, val groups: List<Group>, val indexes: List<Int>)

    private fun sameSpot(a: Pair<Double, Double>, b: Pair<Double, Double>) =
        abs(a.first - b.first) < SAME_START_DEGREES && abs(a.second - b.second) < SAME_START_DEGREES

    /** One group per start portal, in mission order; [missionPositions] holds each mission's step positions. */
    fun groupStartMarkers(missionPositions: List<List<Pair<Double, Double>>>): List<Group> {
        val groups = mutableListOf<Pair<Pair<Double, Double>, MutableList<Int>>>()
        missionPositions.forEachIndexed { index, positions ->
            val start = positions.firstOrNull() ?: return@forEachIndexed
            val group = groups.firstOrNull { sameSpot(it.first, start) }
            if (group != null) group.second.add(index) else groups.add(start to mutableListOf(index))
        }
        return groups.map { Group(it.first, it.second.toList()) }
    }

    /** A badge per mission, except a run of three or more consecutive missions becomes one range badge ("3–5"). */
    fun startBadges(indexes: List<Int>): List<Badge> {
        val runs = mutableListOf<MutableList<Int>>()
        for (index in indexes) {
            val run = runs.lastOrNull()
            if (run != null && index == run.last() + 1) run.add(index) else runs.add(mutableListOf(index))
        }
        return runs.flatMap { run ->
            if (run.size >= 3) listOf(Badge("${run.first() + 1}–${run.last() + 1}", run.toList()))
            else run.map { Badge((it + 1).toString(), listOf(it)) }
        }
    }

    /** A tap on a badge: its mission, or for a range badge the next one after the selected mission (cycling). */
    fun pickBadgeMission(badgeIndexes: List<Int>, selectedMission: Int): Int {
        val at = badgeIndexes.indexOf(selectedMission)
        return if (at < 0) badgeIndexes.first() else badgeIndexes[(at + 1) % badgeIndexes.size]
    }

    /** How close two markers may be (dp, across and up/down): a pill is as wide as its longest label. */
    fun clusterReach(missionCount: Int): Reach {
        val digits = max(1, missionCount).toString().length
        return Reach(max(CLUSTER_RADIUS, 14.0 + (2 * digits + 1) * 7), CLUSTER_RADIUS)
    }

    /**
     * Groups that would overlap on screen become one cluster, greedy in mission order: a group joins the
     * nearest cluster whose first group (where the pill sits) is within [reach]. [project] maps a position
     * to screen dp (null when the map can't project yet); [keepAlone] keeps a group out (the selected mission).
     */
    fun clusterStartGroups(
        groups: List<Group>,
        project: (Pair<Double, Double>) -> Pair<Double, Double>?,
        reach: Reach = Reach(CLUSTER_RADIUS, CLUSTER_RADIUS),
        keepAlone: (Group) -> Boolean = { false },
    ): List<Cluster> {
        class Building(val point: Pair<Double, Double>?, val members: MutableList<Group>)
        val clusters = mutableListOf<Building>()
        val grid = HashMap<Pair<Int, Int>, MutableList<Building>>()
        for (group in groups) {
            val point = project(group.position)
            if (keepAlone(group) || point == null || !point.first.isFinite() || !point.second.isFinite()) {
                clusters.add(Building(null, mutableListOf(group)))
                continue
            }
            val cellX = floor(point.first / reach.x).toInt()
            val cellY = floor(point.second / reach.y).toInt()
            var found: Building? = null
            var foundDistance = Double.POSITIVE_INFINITY
            for (dx in -1..1) for (dy in -1..1) {
                grid[(cellX + dx) to (cellY + dy)]?.forEach { cluster ->
                    val p = cluster.point!!
                    val distance = max(abs(p.first - point.first) / reach.x, abs(p.second - point.second) / reach.y)
                    if (distance < 1 && distance < foundDistance) { found = cluster; foundDistance = distance }
                }
            }
            if (found != null) { found!!.members.add(group); continue }
            val cluster = Building(point, mutableListOf(group))
            clusters.add(cluster)
            grid.getOrPut(cellX to cellY) { mutableListOf() }.add(cluster)
        }
        return clusters.map { c -> Cluster(c.members.first().position, c.members.toList(), c.members.flatMap { it.indexes }.sorted()) }
    }

    /** "12–40" when the missions are consecutive, else the lowest number and how many more ("12 +5"). */
    fun clusterLabel(indexes: List<Int>): String {
        val sorted = indexes.sorted()
        val first = sorted.first()
        val last = sorted.last()
        if (sorted.size == 1) return (first + 1).toString()
        return if (last - first == sorted.size - 1) "${first + 1}–${last + 1}" else "${first + 1} +${sorted.size - 1}"
    }
}

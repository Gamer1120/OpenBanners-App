package org.openbanners.app

import org.junit.Assert.assertEquals
import org.junit.Test
import org.openbanners.app.ui.detail.StartMarkers
import org.openbanners.app.ui.detail.StartMarkers.Group

/** Same cases as the website's bannerDetails/startMarkers.test.js. */
class StartMarkersTest {
    @Test fun missionsStartingAtTheSamePortalShareOneMarker() {
        val groups = StartMarkers.groupStartMarkers(listOf(
            listOf(52.0 to 6.0, 52.001 to 6.0),
            listOf(52.002 to 6.0),
            listOf(52.0 to 6.00001),
            emptyList(),
            listOf(52.002 to 6.0, 52.003 to 6.0),
            listOf(52.0 to 6.0),
        ))
        assertEquals(listOf(Group(52.0 to 6.0, listOf(0, 2, 5)), Group(52.002 to 6.0, listOf(1, 4))), groups)
    }

    @Test fun everyNumberShowsAndRunsOfThreeBecomeARange() {
        fun labels(vararg i: Int) = StartMarkers.startBadges(i.toList()).map { it.label }
        assertEquals(listOf("5"), labels(4))
        assertEquals(listOf("3", "4"), labels(2, 3))
        assertEquals(listOf("3", "7"), labels(2, 6))
        assertEquals(listOf("1", "3–5", "9", "10"), labels(0, 2, 3, 4, 8, 9))
        assertEquals(listOf(2, 3, 4), StartMarkers.startBadges(listOf(2, 3, 4))[0].indexes)
    }

    @Test fun aRangeBadgeCyclesThroughItsMissions() {
        assertEquals(6, StartMarkers.pickBadgeMission(listOf(6), -1))
        assertEquals(2, StartMarkers.pickBadgeMission(listOf(2, 3, 4), -1))
        assertEquals(3, StartMarkers.pickBadgeMission(listOf(2, 3, 4), 2))
        assertEquals(2, StartMarkers.pickBadgeMission(listOf(2, 3, 4), 4))
        assertEquals(2, StartMarkers.pickBadgeMission(listOf(2, 3, 4), 7))
    }

    // 1 unit per 0.001° so distances are easy to read.
    private val project: (Pair<Double, Double>) -> Pair<Double, Double>? = { (lat, lng) -> lng * 1000 to -lat * 1000 }
    private fun group(lat: Double, lng: Double, vararg indexes: Int) = Group(lat to lng, indexes.toList())
    private fun reach(r: Double) = StartMarkers.Reach(r, r)

    @Test fun overlappingMarkersMergeInMissionOrder() {
        val groups = listOf(group(0.0, 0.0, 0), group(0.0, 0.015, 1), group(0.0, 0.03, 2), group(0.0, 0.1, 3), group(0.0, 0.11, 4))
        val clusters = StartMarkers.clusterStartGroups(groups, project, reach(26.0))
        assertEquals(listOf(listOf(0, 1), listOf(2), listOf(3, 4)), clusters.map { it.indexes })
        assertEquals(0.0 to 0.1, clusters[2].position)
    }

    @Test fun theSelectedMissionStaysOnItsOwn() {
        val groups = listOf(group(0.0, 0.0, 0), group(0.0, 0.005, 1), group(0.0, 0.01, 2))
        val clusters = StartMarkers.clusterStartGroups(groups, project, reach(26.0)) { 1 in it.indexes }
        assertEquals(listOf(listOf(0, 2), listOf(1)), clusters.map { it.indexes })
    }

    @Test fun markersStayApartWhenTheMapCantProject() {
        val groups = listOf(group(0.0, 0.0, 0), group(0.0, 0.0, 1))
        assertEquals(listOf(listOf(0), listOf(1)), StartMarkers.clusterStartGroups(groups, { null }).map { it.indexes })
    }

    @Test fun widerPillsReachFurtherAcross() {
        assertEquals(StartMarkers.Reach(35.0, 26.0), StartMarkers.clusterReach(6))
        assertEquals(StartMarkers.Reach(77.0, 26.0), StartMarkers.clusterReach(1152))
        val groups = listOf(group(0.0, 0.0, 0), group(0.0, 0.04, 1))
        assertEquals(2, StartMarkers.clusterStartGroups(groups, project, StartMarkers.clusterReach(6)).size)
        assertEquals(1, StartMarkers.clusterStartGroups(groups, project, StartMarkers.clusterReach(1152)).size)
    }

    @Test fun clusterLabels() {
        assertEquals("12–14", StartMarkers.clusterLabel(listOf(11, 12, 13)))
        assertEquals("1 +1", StartMarkers.clusterLabel(listOf(4, 0)))
        assertEquals("8", StartMarkers.clusterLabel(listOf(7)))
    }
}

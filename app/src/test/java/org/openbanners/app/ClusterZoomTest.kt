package org.openbanners.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.openbanners.app.ui.map.ClusterZoom
import org.openbanners.app.ui.map.ClusterZoom.ShowGroup
import org.openbanners.app.ui.map.ClusterZoom.ZoomTo
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint

/** Tapping a count bubble on the Map (website DiscoveryMap openCluster); bug: at max zoom it flew out to the world map. */
class ClusterZoomTest {
    private val maxZoom = 19.5
    // Amsterdam Centraal: 9 banners start at this very portal (Bannergress, 2026-12-20).
    private val centraal = 52.378231 to 4.899661
    private fun tap(points: List<Pair<Double, Double>>, zoom: Double, offset: Double = 0.0) =
        ClusterZoom.onTap(points, zoom, maxZoom, widthDp = 315.0, heightDp = 650.0, offsetYDp = offset)

    @Test fun bannersAtTheSamePortalAreListedAtMaxZoom() {
        assertEquals(ShowGroup, tap(List(9) { centraal }, maxZoom))
    }

    @Test fun bannersAtTheSamePortalAreListedRightAwayAtAnyZoom() {
        // No zoom can split them, so don't zoom in first (website: the group becomes the list).
        assertEquals(ShowGroup, tap(List(12) { centraal }, 16.0))
    }

    @Test fun bannersAMetreApartAtMaxZoomAreListed() {
        val points = listOf(centraal, centraal.first + 0.00001 to centraal.second, centraal.first to centraal.second + 0.00001)
        assertEquals(ShowGroup, tap(points, maxZoom))
    }

    @Test fun aGroupThatCanSplitZoomsInToFitItCentredOnIt() {
        // Two portals ~80 m apart, seen from zoom 15: the whole group fits and splits.
        val a = 52.378231 to 4.899661
        val b = 52.378719 to 4.900818
        val action = tap(listOf(a, b, a), 15.0)
        assertTrue(action is ZoomTo)
        action as ZoomTo
        assertTrue(action.zoom > 15.0 && action.zoom <= maxZoom)
        assertTrue(ClusterZoom.groupCount(listOf(a, b, a), action.zoom) > 1)
        assertEquals((a.first + b.first) / 2, action.latitude, 1e-6)
        assertEquals((a.second + b.second) / 2, action.longitude, 1e-6)
    }

    @Test fun neverZoomsOutAndNeverPastTheMaximum() {
        val a = 52.378231 to 4.899661
        val spots = listOf(0.00002, 0.0001, 0.0005, 0.002, 0.01)
        for (zoom in listOf(10.0, 13.0, 16.0, 18.5, 19.0, 19.5)) for (d in spots) {
            val points = listOf(a, a.first + d to a.second, a.first to a.second + d)
            // Only real bubbles: points that are one group at the zoom of the tap.
            if (ClusterZoom.groupCount(points, zoom) > 1) continue
            when (val action = tap(points, zoom)) {
                is ZoomTo -> {
                    assertTrue("zoom $zoom, d $d: ${action.zoom}", action.zoom > zoom && action.zoom <= maxZoom)
                    assertTrue(ClusterZoom.groupCount(points, action.zoom) > 1)
                }
                ShowGroup -> assertEquals("zoom $zoom, d $d", 1, ClusterZoom.groupCount(points, maxZoom))
            }
        }
    }

    @Test fun aGroupTooWideToFitZoomsToTheFirstStepWhereItSplits() {
        // Two portals 30 m apart in a narrow pane: they fit only at a lower zoom, where they'd still be one bubble.
        val a = 52.378231 to 4.899661
        val b = 52.378231 to 4.900100
        val action = ClusterZoom.onTap(listOf(a, b), 16.0, maxZoom, widthDp = 10.0, heightDp = 10.0)
        assertTrue(action is ZoomTo)
        action as ZoomTo
        assertTrue(ClusterZoom.groupCount(listOf(a, b), action.zoom) > 1)
        assertEquals(1, ClusterZoom.groupCount(listOf(a, b), action.zoom - 0.5))
    }

    @Test fun theBottomSheetMovesTheGroupUp() {
        val a = 52.378231 to 4.899661
        val b = 52.378719 to 4.900818
        val plain = tap(listOf(a, b), 15.0) as ZoomTo
        val shifted = tap(listOf(a, b), 15.0, offset = 48.0) as ZoomTo
        assertEquals(plain.zoom, shifted.zoom, 1e-9)
        assertTrue("camera centre goes south so the group sits higher", shifted.latitude < plain.latitude)
        assertEquals(plain.longitude, shifted.longitude, 1e-9)
    }

    @Test fun projectionRoundTrips() {
        for (p in listOf(centraal, -33.8688 to 151.2093, 0.0 to 0.0, 64.1466 to -21.9426)) {
            val (x, y) = ClusterZoom.project(p, 17.25)
            val back = ClusterZoom.unproject(x, y, 17.25)
            assertEquals(p.first, back.first, 1e-9)
            assertEquals(p.second, back.second, 1e-9)
        }
    }

    @Test fun pointsOnOneLongitudeGiveATinyBoxNotTheWholeWorld() {
        // osmdroid reads east == west as a box round the world; that was the zoom-out to the world map.
        val same = List(3) { GeoPoint(centraal.first, centraal.second) }
        assertEquals(360.0, BoundingBox.fromGeoPointsSafe(same).longitudeSpanWithDateLine, 1e-9)
        val box = ClusterZoom.safeBox(same)
        assertTrue(box.longitudeSpanWithDateLine < 1e-5)
        assertTrue(box.increaseByScale(1.6f).longitudeSpanWithDateLine < 1e-5)
        val column = listOf(GeoPoint(52.0, 4.9), GeoPoint(52.001, 4.9))
        assertTrue(ClusterZoom.safeBox(column).longitudeSpanWithDateLine < 1e-5)
        assertEquals(0.001, ClusterZoom.safeBox(column).latitudeSpan, 1e-9)
        val wide = listOf(GeoPoint(52.0, 4.9), GeoPoint(52.001, 4.95))
        assertEquals(0.05, ClusterZoom.safeBox(wide).longitudeSpanWithDateLine, 1e-9)
    }
}

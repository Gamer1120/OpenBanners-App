package org.openbanners.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.openbanners.app.data.AppLink
import org.openbanners.app.guider.BannerGuiderGeometry
import org.openbanners.app.guider.BannerGuiderGeometry.Point
import org.openbanners.app.guider.BannerGuiderGeometry.Rect
import org.openbanners.app.guider.GuiderLocation
import org.openbanners.app.guider.GuiderMissions

class BannerGuiderTest {
    private val screen = Rect(0.0, 0.0, 400.0, 800.0)

    @Test fun centresWithoutControls() {
        val g = BannerGuiderGeometry.geometry(screen, screen, null)
        assertTrue(g.canCalculate)
        assertEquals(Point(200.0, 400.0), g.targetPoint)
        assertEquals("no-overlay", g.horizontal!!.reason)
    }

    @Test fun missingContainerCantCalculate() {
        val g = BannerGuiderGeometry.geometry(null, screen, null)
        assertFalse(g.canCalculate)
        assertEquals("missing-map-container-rect", g.reason)
        assertFalse(BannerGuiderGeometry.geometry(Rect(0.0, 0.0, 0.0, 100.0), screen, null).canCalculate)
    }

    @Test fun websiteControlsTopLeftMoveTheDotIntoTheBandRightOfThem() {
        // Controls 10…110 px from the left: the dot sits in the middle of 110…400 (weight 1 on phones).
        val g = BannerGuiderGeometry.geometry(screen, screen, Rect(10.0, 10.0, 110.0, 200.0))
        assertEquals("overlay-adjusted", g.horizontal!!.reason)
        assertEquals(255.0, g.targetPoint!!.x, 0.001)
        assertEquals(400.0, g.targetPoint!!.y, 0.001)
    }

    @Test fun overlayWeightIsOneOnEveryWidth() {
        assertEquals(1.0, BannerGuiderGeometry.overlayOffsetWeight(320.0), 0.0)
        assertEquals(1.0, BannerGuiderGeometry.overlayOffsetWeight(600.0), 0.0)
        assertEquals(1.0, BannerGuiderGeometry.overlayOffsetWeight(1200.0), 0.0)
    }

    @Test fun controlsCoveringTheWholeWidthOrOutsideAreIgnoredHorizontally() {
        val h = BannerGuiderGeometry.preferredHorizontalCenter(screen, Rect(-50.0, 0.0, -10.0, 100.0))!!
        assertEquals("overlay-outside-usable-range", h.reason)
        assertEquals(200.0, h.targetX, 0.0)
        val full = BannerGuiderGeometry.preferredHorizontalCenter(screen, Rect(0.0, 0.0, 400.0, 100.0))!!
        assertEquals("overlay-outside-usable-range", full.reason)
    }

    @Test fun appBottomPanelMovesTheDotIntoTheBandAboveIt() {
        // Panel from y = 560 to the bottom: the dot sits in the middle of 0…560.
        val g = BannerGuiderGeometry.geometry(screen, screen, Rect(12.0, 560.0, 388.0, 800.0))
        assertEquals("overlay-adjusted", g.vertical!!.reason)
        assertEquals("no-overlay", g.horizontal!!.reason)
        assertEquals(Point(200.0, 280.0), g.targetPoint)
    }

    @Test fun usesTheVisiblePartOfTheMapAndContainerCoordinates() {
        // Map container 100 px down the screen, half of it below the viewport.
        val container = Rect(0.0, 100.0, 400.0, 1100.0)
        val viewport = Rect(0.0, 0.0, 400.0, 600.0)
        val g = BannerGuiderGeometry.geometry(container, viewport, null)
        assertEquals(Rect(0.0, 100.0, 400.0, 600.0), g.visibleRect)
        assertEquals(Point(200.0, 250.0), g.targetPoint)
    }

    @Test fun targetIsClampedToTheMap() {
        val g = BannerGuiderGeometry.geometry(Rect(0.0, 0.0, 400.0, 800.0), null, null, Point(100.0, 100.0))
        assertEquals(Point(100.0, 100.0), g.targetPoint)
    }

    @Test fun intersectionAndRounding() {
        assertNull(BannerGuiderGeometry.intersection(Rect(0.0, 0.0, 10.0, 10.0), Rect(20.0, 20.0, 30.0, 30.0)))
        assertEquals(Rect(5.0, 5.0, 10.0, 10.0), BannerGuiderGeometry.intersection(Rect(0.0, 0.0, 10.0, 10.0), Rect(5.0, 5.0, 30.0, 30.0)))
        assertEquals(1.235, BannerGuiderGeometry.round(1.23456), 0.0)
        assertNull(BannerGuiderGeometry.normalizeRect(Rect(Double.NaN, 0.0, 1.0, 1.0)))
    }

    @Test fun centeredMapTargetMovesTheCentreByTheDifference() {
        // User at (300, 500) should be at (200, 280): move the centre (200, 400) by (+100, +220).
        assertEquals(Point(300.0, 620.0), BannerGuiderGeometry.centeredMapTarget(Point(200.0, 280.0), Point(300.0, 500.0), Point(200.0, 400.0)))
        assertNull(BannerGuiderGeometry.centeredMapTarget(null, Point(1.0, 1.0), Point(1.0, 1.0)))
    }

    // --- following (LocationMarker.jsx rules)

    @Test fun acceptsMovementAboveAnAccuracyBasedThreshold() {
        assertTrue(GuiderLocation.shouldAccept(false, 0.0, null, null))
        assertEquals(8.0, GuiderLocation.acceptThreshold(null, null), 0.0)
        assertEquals(24.0, GuiderLocation.acceptThreshold(60.0, null), 0.0)
        assertEquals(16.0, GuiderLocation.acceptThreshold(10.0, 60.0), 0.0)
        assertFalse(GuiderLocation.shouldAccept(true, 7.9, 5.0, 5.0))
        assertTrue(GuiderLocation.shouldAccept(true, 8.0, 5.0, 5.0))
        assertFalse(GuiderLocation.shouldAccept(true, 20.0, 50.0, null))
    }

    @Test fun ignoresFixesWorseThan75m() {
        assertTrue(GuiderLocation.isTrackable(75.0))
        assertFalse(GuiderLocation.isTrackable(75.1))
        assertTrue(GuiderLocation.isTrackable(null))
    }

    @Test fun bearingAndDirection() {
        assertEquals(0.0, GuiderLocation.bearing(52.0, 4.0, 52.001, 4.0), 0.01)
        assertEquals(90.0, GuiderLocation.bearing(0.0, 4.0, 0.0, 4.001), 0.01)
        assertEquals(180.0, GuiderLocation.bearing(52.001, 4.0, 52.0, 4.0), 0.01)
        assertEquals(10.0, GuiderLocation.headingDifference(355.0, 5.0), 0.0)
        assertEquals(350.0, GuiderLocation.normalizeHeading(-10.0)!!, 0.0)
        // Small turns don't move the arrow.
        assertEquals(100.0, GuiderLocation.nextDirection(100.0, 105.0)!!, 0.0)
        assertEquals(110.0, GuiderLocation.nextDirection(100.0, 110.0)!!, 0.0)
        assertEquals(100.0, GuiderLocation.nextDirection(100.0, null)!!, 0.0)
    }

    // --- mission stepping (MapOverlay.jsx / BannerMarkers.jsx)

    @Test fun showsAllMissionsBeforeTheStartAndAtTheEndElseCurrentAndNext() {
        assertEquals((0 until 5).toList(), (0 until 5).filter { GuiderMissions.isShown(it, 0, 5) })
        assertEquals((0 until 5).toList(), (0 until 5).filter { GuiderMissions.isShown(it, 5, 5) })
        assertEquals(listOf(1, 2), (0 until 5).filter { GuiderMissions.isShown(it, 2, 5) })
    }

    @Test fun counterAndStepping() {
        assertEquals("-/18", GuiderMissions.counter(0, 18))
        assertEquals("3/18", GuiderMissions.counter(3, 18))
        assertEquals(0, GuiderMissions.decrement(0))
        assertEquals(18, GuiderMissions.increment(18, 18))
        assertEquals(4, GuiderMissions.increment(3, 18))
        assertEquals(18, GuiderMissions.coerce(40, 18))
        assertEquals(0, GuiderMissions.coerce(null, 18))
        assertEquals(0, GuiderMissions.coerce(-3, 18))
    }

    @Test fun rainbowColoursLikeHsl() {
        val colors = GuiderMissions.rainbowColors(3)
        assertEquals(0xFFFF0000.toInt(), colors[0])
        assertEquals(0xFF00FF00.toInt(), colors[1])
        assertEquals(0xFF0000FF.toInt(), colors[2])
        assertEquals(0xFFFFFF00.toInt(), GuiderMissions.hueToArgb(60.0))
    }

    // --- links

    @Test fun parsesWalkGuiderAndBannerLinks() {
        assertEquals(AppLink.Banner("abc-1"), AppLink.parse("https://openbanners.org/banner/abc-1"))
        assertEquals(AppLink.Banner("st-paulus-dom-münster-4d07"), AppLink.parse("https://openbanners.org/banner/st-paulus-dom-m%C3%BCnster-4d07"))
        assertEquals(AppLink.Walk("abc-1", null), AppLink.parse("https://openbanners.org/banner/abc-1/walk"))
        assertEquals(AppLink.Walk("abc-1", 4), AppLink.parse("https://www.openbanners.org/banner/abc-1/walk?from=4"))
        assertEquals(AppLink.Walk("abc-1", null), AppLink.parse("https://openbanners.org/banner/abc-1/walk?from=x"))
        assertEquals(AppLink.Guider("abc-1", true, null), AppLink.parse("https://openbanners.org/bannerguider/abc-1"))
        assertEquals(AppLink.Guider("abc-1", true, 3), AppLink.parse("https://openbanners.org/bannerguider/abc-1/debug?currentMission=3"))
        assertEquals(AppLink.Guider("abc-1", false, 2), AppLink.parse("https://openbanners.org/bannerguiderwithoutlocation/abc-1?currentMission=2"))
        assertEquals(AppLink.Banner("abc-1"), AppLink.parse("https://bannergress.com/banner/abc-1"))
        assertNull(AppLink.parse("https://example.com/banner/abc-1"))
        assertNull(AppLink.parse("https://openbanners.org/map"))
        assertNull(AppLink.parse("https://openbanners.org/banner/"))
        assertNull(AppLink.parse("openbanners-overlay://banner/abc"))
    }
}

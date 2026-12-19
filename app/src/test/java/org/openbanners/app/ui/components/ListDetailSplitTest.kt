package org.openbanners.app.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

/** The two guards against the v18 crash "width and height must be >= 0" in the list/banner split. */
class ListDetailSplitTest {
    private val minSplit = 1260 // 480 dp at 420 dpi
    private val gap = 63 // the 24 dp gap between the panes at 420 dpi

    @Test
    fun splitOnlyWithRoomForTwoPanes() {
        // Landscape phone (914 dp window, minus the rail): side by side.
        assertEquals(2, splitPartitions(2, availableWidthPx = 2190, minSplitWidthPx = minSplit))
        assertEquals(2, splitPartitions(2, availableWidthPx = minSplit, minSplitWidthPx = minSplit))
        // The window says "expanded" but this screen got less (measured mid-rotation at cold start): one pane.
        assertEquals(1, splitPartitions(2, availableWidthPx = minSplit - 1, minSplitWidthPx = minSplit))
        assertEquals(1, splitPartitions(2, availableWidthPx = 1, minSplitWidthPx = minSplit))
        assertEquals(1, splitPartitions(2, availableWidthPx = 0, minSplitWidthPx = minSplit))
    }

    @Test
    fun aPhoneWindowStaysOnePane() {
        assertEquals(1, splitPartitions(1, availableWidthPx = 2190, minSplitWidthPx = minSplit))
        assertEquals(1, splitPartitions(1, availableWidthPx = 0, minSplitWidthPx = minSplit))
    }

    @Test
    fun unboundedWidthCountsAsRoom() {
        assertEquals(2, splitPartitions(2, availableWidthPx = Int.MAX_VALUE, minSplitWidthPx = minSplit))
    }

    @Test
    fun scaffoldNeverNarrowerThanTheGap() {
        assertEquals(gap, paneScaffoldWidth(0, gap))
        assertEquals(gap, paneScaffoldWidth(1, gap))
        assertEquals(gap, paneScaffoldWidth(gap - 1, gap))
        assertEquals(gap, paneScaffoldWidth(gap, gap))
        assertEquals(1080, paneScaffoldWidth(1080, gap))
        assertEquals(2190, paneScaffoldWidth(2190, gap))
    }

    @Test
    fun theGapLeavesTheTwoPanesZeroOrMoreWidth() {
        // What the library does with two panes: width minus the gap, shared out. Never negative with the floor.
        for (width in listOf(0, 1, 10, 62, 63, 64, 100, 1259, 1260, 2190)) {
            assertEquals(true, paneScaffoldWidth(width, gap) - gap >= 0)
        }
    }
}

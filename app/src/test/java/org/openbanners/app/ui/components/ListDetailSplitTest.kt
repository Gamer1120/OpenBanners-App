package org.openbanners.app.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

/** The two guards against the v18 crash "width and height must be >= 0" in the list/banner split. */
class ListDetailSplitTest {
    private val minSplit = 1575 // 600 dp at 420 dpi
    private val gap = 63 // the 24 dp gap between the panes at 420 dpi

    @Test
    fun splitOnlyWithRoomForTwoPanes() {
        // Landscape phone (914 dp window, minus the rail): side by side.
        assertEquals(2, splitPartitions(true, availableWidthPx = 2190, minSplitWidthPx = minSplit))
        assertEquals(2, splitPartitions(true, availableWidthPx = minSplit, minSplitWidthPx = minSplit))
        // The window is wide but this screen got less (measured mid-rotation at cold start): one pane.
        assertEquals(1, splitPartitions(true, availableWidthPx = minSplit - 1, minSplitWidthPx = minSplit))
        assertEquals(1, splitPartitions(true, availableWidthPx = 1, minSplitWidthPx = minSplit))
        assertEquals(1, splitPartitions(true, availableWidthPx = 0, minSplitWidthPx = minSplit))
    }

    /** The v15–v19 bug: Material 3 calls these windows "medium" (600–839 dp) and gave them one pane. */
    @Test
    fun unfoldedFoldSplits() {
        // Galaxy Z Fold7 inner screen at 420 dpi: 1968 x 2184 px, minus an 80 dp (210 px) rail.
        assertEquals(2, splitPartitions(true, availableWidthPx = 1968 - 210, minSplitWidthPx = minSplit)) // portrait
        assertEquals(2, splitPartitions(true, availableWidthPx = 2184 - 210, minSplitWidthPx = minSplit)) // landscape
    }

    @Test
    fun aPhoneWindowStaysOnePane() {
        assertEquals(1, splitPartitions(false, availableWidthPx = 2190, minSplitWidthPx = minSplit))
        assertEquals(1, splitPartitions(false, availableWidthPx = 0, minSplitWidthPx = minSplit))
        // Portrait phone: 412 dp.
        assertEquals(1, splitPartitions(true, availableWidthPx = 1080, minSplitWidthPx = minSplit))
    }

    @Test
    fun unboundedWidthCountsAsRoom() {
        assertEquals(2, splitPartitions(true, availableWidthPx = Int.MAX_VALUE, minSplitWidthPx = minSplit))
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

    /** v21: the divider stays wherever it's let go (36/64, 80/20, ...); only near an edge does one pane take over. */
    @Test
    fun dividerStaysWhereReleased() {
        for (split in listOf(0.15f, 0.2f, 0.36f, 0.45f, 0.5f, 0.64f, 0.8f, 0.85f)) assertEquals(split, releasedSplit(split), 0f)
        assertEquals(0f, releasedSplit(0.149f), 0f) // banner full screen
        assertEquals(0f, releasedSplit(DRAG_EDGE), 0f)
        assertEquals(1f, releasedSplit(0.851f), 0f) // list full screen
        assertEquals(1f, releasedSplit(1f - DRAG_EDGE), 0f)
    }

    @Test
    fun dividerFollowsTheFinger() {
        val panes = 1758 - 63 // unfolded Fold7 portrait, minus the gap
        assertEquals(0.36f, draggedSplit(0.45f, -0.09f * panes, panes), 0.0001f)
        assertEquals(0.8f, draggedSplit(0.45f, 0.35f * panes, panes), 0.0001f)
        // Never quite to the edge while dragging, and no division by zero at a tiny width.
        assertEquals(DRAG_EDGE, draggedSplit(0.45f, -5000f, panes), 0f)
        assertEquals(1f - DRAG_EDGE, draggedSplit(0.45f, 5000f, panes), 0f)
        assertEquals(0.45f, draggedSplit(0.45f, 100f, 0), 0f)
    }

    @Test
    fun onlyRealSplitsAreKept() {
        assertEquals(true, isSplitRatio(0.36f))
        assertEquals(true, isSplitRatio(0.8f))
        assertEquals(false, isSplitRatio(0f))
        assertEquals(false, isSplitRatio(1f))
        assertEquals(false, isSplitRatio(Float.NaN))
    }
}

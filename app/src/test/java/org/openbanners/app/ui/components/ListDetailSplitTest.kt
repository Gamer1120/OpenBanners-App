package org.openbanners.app.ui.components

import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.layout.PaneScaffoldDirective
import androidx.compose.ui.unit.dp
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

    /**
     * v22: a phone in landscape (914 x 411 dp at 420 dpi: 2400 x 1080 px) is an "expanded" window with a bottom bar,
     * not a rail, so the screens get nearly the whole 2400 px: side by side, like the unfolded Fold. Its height (the
     * short side) never decides it; in portrait the same phone is 1080 px wide and stays one pane.
     */
    @Test
    fun phoneInLandscapeSplits() {
        assertEquals(2, splitPartitions(true, availableWidthPx = 2400, minSplitWidthPx = minSplit))
        // With a display cutout on the long side (about 50 dp taken off).
        assertEquals(2, splitPartitions(true, availableWidthPx = 2400 - 131, minSplitWidthPx = minSplit))
        // Galaxy Z Fold7 cover screen in landscape (1080 x 2520 px at 420 dpi): 960 dp.
        assertEquals(2, splitPartitions(true, availableWidthPx = 2520, minSplitWidthPx = minSplit))
        // The same phones in portrait: one pane.
        assertEquals(1, splitPartitions(false, availableWidthPx = 1080, minSplitWidthPx = minSplit))
    }

    /** The banner has a back arrow whenever it has the screen to itself, and only then. */
    @Test
    fun bannerBackArrowWhenItFillsTheScreen() {
        // One pane: phone portrait, or any window too narrow to split.
        assertEquals(true, showBannerBack(listVisible = false, detailFull = false))
        // Side by side with the list (phone landscape, unfolded Fold): no back arrow, Back closes the banner.
        assertEquals(false, showBannerBack(listVisible = true, detailFull = false))
        // Side by side, divider let go near the list's edge: the banner fills the screen and gets one.
        assertEquals(true, showBannerBack(listVisible = true, detailFull = true))
    }

    /**
     * v22: every directive has the 24 dp gap, also with one pane. Material 3 adaptive 1.1 keeps measuring with the
     * directive the screen was first shown with; a phone first in portrait (Material's gap there: 0) then put list and
     * banner side by side in landscape without a gap, at the wrong ratio.
     */
    @OptIn(ExperimentalMaterial3AdaptiveApi::class)
    @Test
    fun everyDirectiveHasTheGap() {
        fun window(partitions: Int, gap: Int) = PaneScaffoldDirective(partitions, gap.dp, 1, 0.dp, 360.dp, emptyList())
        val phonePortrait = splitDirective(window(1, 0), 1)
        assertEquals(1, phonePortrait.maxHorizontalPartitions)
        assertEquals(PANE_GAP, phonePortrait.horizontalPartitionSpacerSize)
        val phoneLandscape = splitDirective(window(2, 24), 2)
        assertEquals(2, phoneLandscape.maxHorizontalPartitions)
        assertEquals(PANE_GAP, phoneLandscape.horizontalPartitionSpacerSize)
        // Unfolded Fold (medium window: Material says one pane, no gap), and a landscape phone measured mid-rotation.
        assertEquals(PANE_GAP, splitDirective(window(1, 0), 2).horizontalPartitionSpacerSize)
        assertEquals(PANE_GAP, splitDirective(window(2, 24), 1).horizontalPartitionSpacerSize)
        assertEquals(1, splitDirective(window(2, 24), 1).maxHorizontalPartitions)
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

package org.openbanners.app.ui.components

import android.content.Intent
import android.content.pm.ActivityInfo
import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.layout.AnimatedPane
import androidx.compose.material3.adaptive.layout.PaneExpansionAnchor
import androidx.compose.material3.adaptive.layout.PaneScaffoldDirective
import androidx.compose.material3.adaptive.layout.rememberPaneExpansionState
import androidx.compose.material3.adaptive.navigation.NavigableListDetailPaneScaffold
import androidx.compose.material3.adaptive.navigation.rememberListDetailPaneScaffoldNavigator
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.openbanners.app.MainActivity

/**
 * The v18 crash "width and height must be >= 0" (ThreePaneScaffold pane measuring): the split is chosen from the
 * window size class, but at a cold start during a rotation the screen can be laid out at about 0 px wide; two panes
 * then get "width minus the 24 dp gap", which is negative. These run on a device: ./gradlew :app:connectedDebugAndroidTest
 */
@OptIn(ExperimentalMaterial3AdaptiveApi::class)
@RunWith(AndroidJUnit4::class)
class ListDetailSplitUiTest {
    @get:Rule val rule = createComposeRule()

    /** An expanded window (two panes side by side), whatever the test device is. */
    private val expanded = PaneScaffoldDirective(
        maxHorizontalPartitions = 2,
        horizontalPartitionSpacerSize = 24.dp,
        maxVerticalPartitions = 1,
        verticalPartitionSpacerSize = 0.dp,
        defaultPanePreferredWidth = 360.dp,
        excludedBounds = emptyList(),
    )

    /** Every test starts from the default divider (v21 keeps the ratio on the device). */
    @Before
    fun clearKeptRatio() {
        InstrumentationRegistry.getInstrumentation().targetContext
            .getSharedPreferences("split-ratio", Context.MODE_PRIVATE).edit().clear().commit()
    }

    private val widths = listOf(0.dp, 1.dp, 10.dp, 23.dp, 24.dp, 25.dp, 100.dp, 479.dp, 480.dp, 834.dp)

    @androidx.compose.runtime.Composable
    private fun Split(width: Dp) = Box(Modifier.width(width).fillMaxHeight()) {
        ListDetailSplit(
            windowDirective = expanded,
            openPage = {},
            list = { _, _ -> Box(Modifier.fillMaxSize().testTag("list")) { Text("list") } },
            detail = { id, _, _ -> Text("banner $id") },
        )
    }

    /** Drags the divider of a [width] wide split from the list share [from] to [to]. */
    private fun dragDivider(width: Dp, from: Float, to: Float) {
        rule.onRoot().performTouchInput {
            val gap = 24.dp.toPx()
            val panes = width.toPx() - gap
            swipe(Offset(panes * from + gap / 2, centerY), Offset(panes * to + gap / 2, centerY), durationMillis = 400)
        }
        rule.waitForIdle()
    }

    /** The list's share of the room next to the banner, as laid out. */
    private fun listShare(width: Dp): Float {
        val bounds = rule.onNodeWithTag("list", useUnmergedTree = true).getBoundsInRoot()
        return (bounds.right - bounds.left) / (width - 24.dp)
    }

    /** v21: the divider stays where it's let go (36/64, 80/20), with no snapping, and the ratio is kept. */
    @Test
    fun dividerStaysWhereReleasedAndIsKept() {
        // Fits the unfolded Fold7 in portrait (750 dp), the size these tests are run at; 600 dp or more splits.
        val width = 700.dp
        var show by mutableStateOf(true)
        rule.setContent { if (show) Split(width) }
        rule.waitForIdle()
        assertEquals(DEFAULT_SPLIT, listShare(width), 0.01f)
        dragDivider(width, DEFAULT_SPLIT, 0.36f)
        assertEquals(0.36f, listShare(width), 0.01f)
        dragDivider(width, 0.36f, 0.8f)
        assertEquals(0.8f, listShare(width), 0.01f)
        // A new screen of the same kind (another visit, or after an app restart) starts at the kept ratio.
        show = false
        rule.waitForIdle()
        show = true
        rule.waitForIdle()
        assertEquals(0.8f, listShare(width), 0.01f)
        // Let go near the edge: the list gets the whole width; that isn't kept as the ratio.
        dragDivider(width, 0.8f, 0.95f)
        assertTrue(listShare(width) >= 0.99f)
        val kept = InstrumentationRegistry.getInstrumentation().targetContext
            .getSharedPreferences("split-ratio", Context.MODE_PRIVATE).getFloat("browse", 0f)
        assertEquals(0.8f, kept, 0.01f)
    }

    /** The root cause, without the guards: the library crashes when two panes get less room than the gap. */
    @Test
    fun libraryAloneCrashesBelowTheGap() {
        var thrown: Throwable? = null
        try {
            rule.setContent {
                Box(Modifier.width(10.dp).fillMaxHeight()) {
                    val navigator = rememberListDetailPaneScaffoldNavigator<String>(scaffoldDirective = expanded)
                    NavigableListDetailPaneScaffold(
                        navigator = navigator,
                        paneExpansionState = rememberPaneExpansionState(
                            keyProvider = navigator.scaffoldValue,
                            anchors = listOf(PaneExpansionAnchor.Proportion(0f), PaneExpansionAnchor.Proportion(0.45f), PaneExpansionAnchor.Proportion(1f)),
                            initialAnchoredIndex = 1,
                        ),
                        listPane = { AnimatedPane { Text("list") } },
                        detailPane = { AnimatedPane { Text("detail") } },
                    )
                }
            }
            rule.waitForIdle()
        } catch (e: IllegalArgumentException) {
            thrown = e
        }
        assertTrue("expected the Material 3 adaptive crash, got $thrown", thrown?.message?.contains(">= 0") == true)
    }

    @Test
    fun zeroAndVerySmallWidths() {
        var width by mutableStateOf(0.dp)
        rule.setContent { Split(width) }
        for (w in widths + widths.reversed()) {
            width = w
            rule.waitForIdle()
        }
    }

    /**
     * A "medium" window (600–839 dp, e.g. the unfolded Fold7): Material 3 gives it one pane and no gap; the app splits it
     * itself (with a gap) once there are 600 dp, and must not crash at the widths of a cold start during rotation.
     */
    @Test
    fun mediumWindowSplitsWithoutCrashing() {
        val medium = expanded.copy(maxHorizontalPartitions = 1, horizontalPartitionSpacerSize = 0.dp)
        var width by mutableStateOf(0.dp)
        rule.setContent {
            Box(Modifier.width(width).fillMaxHeight()) {
                ListDetailSplit(windowDirective = medium, windowAllowsSplit = true, openPage = {},
                    list = { _, _ -> Text("list") }, detail = { id, _, _ -> Text("banner $id") })
            }
        }
        for (w in widths + listOf(599.dp, 600.dp, 670.dp, 750.dp) + widths.reversed()) {
            width = w
            rule.waitForIdle()
        }
    }

    /** Width flipping frame by frame, like a rotation during a cold start (0 px, landscape, portrait, ...). */
    @Test
    fun rotationDuringColdStart() {
        var width by mutableStateOf(0.dp)
        rule.mainClock.autoAdvance = false
        rule.setContent { Split(width) }
        for (w in listOf(834.dp, 0.dp, 331.dp, 834.dp, 1.dp, 600.dp, 0.dp, 834.dp, 23.dp, 834.dp)) {
            width = w
            rule.mainClock.advanceTimeByFrame()
        }
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
    }

    /** Divider dragged on a wide screen, then the saved position restored into a narrower layout and back. */
    @Test
    fun savedDividerFromAnotherOrientation() {
        val restore = StateRestorationTester(rule)
        var width by mutableStateOf(700.dp)
        restore.setContent { Split(width) }
        rule.waitForIdle()
        // Drag the divider (at 45 %) all the way right: the list gets the whole width.
        dragDivider(700.dp, DEFAULT_SPLIT, 1f)
        assertTrue(listShare(700.dp) >= 0.99f)
        for (w in listOf(0.dp, 10.dp, 24.dp, 480.dp)) {
            width = w
            restore.emulateSavedInstanceStateRestore()
            rule.waitForIdle()
        }
        width = 700.dp
        restore.emulateSavedInstanceStateRestore()
        rule.waitForIdle()
        assertTrue(listShare(700.dp) >= 0.99f)
    }

    /** The real app: a banner link opens it cold, while the screen turns to landscape and back. */
    @Test
    fun deepLinkColdStartInLandscape() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val link = Intent(Intent.ACTION_VIEW, Uri.parse("https://openbanners.org/banner/st-paulus-dom-m"), context, MainActivity::class.java)
        ActivityScenario.launch<MainActivity>(link).use { scenario ->
            for (orientation in listOf(
                ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE, ActivityInfo.SCREEN_ORIENTATION_PORTRAIT,
                ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE, ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE,
            )) {
                scenario.onActivity { it.requestedOrientation = orientation }
                Thread.sleep(400)
            }
            Thread.sleep(1500)
            scenario.onActivity { it.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }
        }
    }
}

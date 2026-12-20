package org.openbanners.app.ui.components

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.layout.PaneScaffoldDirective
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * v22: a phone turned with a banner open. Portrait (411 dp) is one pane with a back arrow on the banner; landscape
 * (914 dp) puts list and banner side by side. Up to v21 the panes kept the layout they had before turning: the banner
 * stayed full width in landscape without a back arrow, and the list stayed squeezed beside it in portrait.
 * The phone's widths are forced with requiredWidth, so these run on any test device.
 */
@OptIn(ExperimentalMaterial3AdaptiveApi::class)
@RunWith(AndroidJUnit4::class)
class PhoneRotationSplitUiTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val expanded = PaneScaffoldDirective(
        maxHorizontalPartitions = 2,
        horizontalPartitionSpacerSize = 24.dp,
        maxVerticalPartitions = 1,
        verticalPartitionSpacerSize = 0.dp,
        defaultPanePreferredWidth = 360.dp,
        excludedBounds = emptyList(),
    )
    private val compact = expanded.copy(maxHorizontalPartitions = 1, horizontalPartitionSpacerSize = 0.dp)
    private val portraitWidth = 411.dp
    private val landscapeWidth = 914.dp
    private var landscape by mutableStateOf(false)

    @Before
    fun clearKeptRatio() {
        InstrumentationRegistry.getInstrumentation().targetContext
            .getSharedPreferences("split-ratio", Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun setContent(hideEmptyDetail: Boolean) = rule.setContent {
        Box(Modifier.requiredWidth(if (landscape) landscapeWidth else portraitWidth).fillMaxHeight()) {
            ListDetailSplit(
                windowDirective = if (landscape) expanded else compact,
                windowAllowsSplit = landscape,
                hideEmptyDetail = hideEmptyDetail,
                openPage = {},
                list = { open, _ -> Box(Modifier.fillMaxSize().testTag("list")) { Button(onClick = { open("b1") }) { Text("open") } } },
                detail = { id, showBack, onBack ->
                    Box(Modifier.fillMaxSize().testTag("detail")) {
                        Column {
                            Text("banner $id")
                            if (showBack) Button(onClick = onBack) { Text("back") }
                        }
                    }
                },
            )
        }
    }

    private fun turn(toLandscape: Boolean) {
        landscape = toLandscape
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(3000)
        rule.waitForIdle()
    }

    private fun click(text: String) {
        rule.onNodeWithText(text).performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
    }

    private fun systemBack() {
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
    }

    /** The widest placed node with [tag] (0 when there is none, e.g. a hidden pane). */
    private fun width(tag: String): Dp = with(rule.density) {
        rule.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes()
            .filter { it.layoutInfo.isPlaced }
            .maxOfOrNull { it.boundsInRoot.width }?.toDp() ?: 0.dp
    }

    private fun describe(): String = listOf("list", "detail").joinToString("; ") { tag ->
        tag + ": " + rule.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes()
            .joinToString { "${it.boundsInRoot} placed=${it.layoutInfo.isPlaced}" }
    }

    private fun exists(text: String) = rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()

    private fun assertOnePaneBanner() {
        assertEquals(describe(), portraitWidth.value, width("detail").value, 2f)
        assertEquals(describe(), 0f, width("list").value, 2f)
        assertTrue("one pane: the banner needs its back arrow", exists("back"))
    }

    private fun assertSideBySide() {
        val panes = landscapeWidth - 24.dp
        assertEquals(describe(), panes.value * DEFAULT_SPLIT, width("list").value, 3f)
        assertEquals(describe(), panes.value * (1 - DEFAULT_SPLIT), width("detail").value, 3f)
        assertFalse("side by side: no back arrow", exists("back"))
    }

    /** Browse / Search / Lists: open in portrait, turn to landscape and back; the back arrow returns to the list. */
    @Test
    fun bannerOpenWhileTurningThePhone() {
        setContent(hideEmptyDetail = false)
        click("open")
        assertOnePaneBanner()
        turn(toLandscape = true)
        assertSideBySide()
        turn(toLandscape = false)
        assertOnePaneBanner()
        turn(toLandscape = true)
        assertSideBySide()
        turn(toLandscape = false)
        click("back")
        assertFalse(exists("banner b1"))
        assertEquals(portraitWidth.value, width("list").value, 2f)
    }

    /** Opened in landscape, turned to portrait: one pane with a back arrow; system Back returns to the list. */
    @Test
    fun openedInLandscapeThenPortraitAndSystemBack() {
        landscape = true
        setContent(hideEmptyDetail = false)
        click("open")
        assertSideBySide()
        turn(toLandscape = false)
        assertOnePaneBanner()
        systemBack()
        assertFalse(exists("banner b1"))
        assertEquals(portraitWidth.value, width("list").value, 2f)
        // Back in landscape the list has its place beside the empty banner pane again.
        turn(toLandscape = true)
        assertEquals((landscapeWidth - 24.dp).value * DEFAULT_SPLIT, width("list").value, 3f)
    }

    /** Side by side in landscape, system Back closes the banner instead of leaving the screen. */
    @Test
    fun systemBackSideBySide() {
        setContent(hideEmptyDetail = false)
        click("open")
        turn(toLandscape = true)
        assertSideBySide()
        systemBack()
        assertFalse(exists("banner b1"))
    }

    /** Map / Banner Together: the list has the whole width until a banner opens, in either orientation. */
    @Test
    fun mapStyleTurningWithBannerOpen() {
        landscape = true
        setContent(hideEmptyDetail = true)
        assertEquals(landscapeWidth.value, width("list").value, 2f)
        click("open")
        assertSideBySide()
        turn(toLandscape = false)
        assertOnePaneBanner()
        turn(toLandscape = true)
        assertSideBySide()
        systemBack()
        assertFalse(exists("banner b1"))
        assertEquals(landscapeWidth.value, width("list").value, 2f)
        turn(toLandscape = false)
        assertEquals(portraitWidth.value, width("list").value, 2f)
    }
}

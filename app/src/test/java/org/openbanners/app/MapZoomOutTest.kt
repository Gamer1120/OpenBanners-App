package org.openbanners.app

import android.graphics.Bitmap
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.flowOf
import okhttp3.Interceptor
import okhttp3.Response
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.openbanners.app.data.BannerQuery
import org.openbanners.app.ui.AppRoot
import org.openbanners.app.ui.map.MapLoadLevel
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit

/**
 * 2027-01-02, Michael: the Map only loaded banners from zoom 9.5 on, and its filters belong in one button bottom right
 * (website PRs #73/#74). Zoomed out past a country it now shows the banners with the most missions and says so; the
 * Filters button sits in the bottom-right corner under the other map buttons, 48 dp like them.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MapZoomOutTest {
    private val compose = createComposeRule()
    @get:Rule val rules: org.junit.rules.RuleChain = org.junit.rules.RuleChain.outerRule(ComposeActivityRule()).around(compose)

    private val urls = CopyOnWriteArrayList<okhttp3.HttpUrl>()

    @After fun tearDown() { AppContainer.fakeNetwork = null }

    private fun open(route: String, until: () -> Boolean) {
        val api = FakeApi("loaded")
        AppContainer.fakeNetwork = Interceptor { chain -> urls += chain.request().url; api.intercept(chain) }
        compose.setContent { AppRoot(flowOf(route)) }
        repeat(80) {
            if (until()) return
            org.robolectric.shadows.ShadowLooper.idleMainLooper(250, TimeUnit.MILLISECONDS)
            Thread.sleep(50)
            compose.waitForIdle()
        }
    }

    private fun bnrs() = urls.filter { it.host == "api.bannergress.com" && it.encodedPath == "/bnrs" }
    private val note = "Only the biggest banners – zoom in to see all"
    private fun noteShown() = compose.onAllNodesWithText(note, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun screenshot(name: String) {
        val dir = File(System.getProperty("user.dir"), "build/screens").apply { mkdirs() }
        // captureToImage waits for a frame Robolectric never signals; draw the window ourselves.
        compose.runOnUiThread {
            val activity = androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry.getInstance()
                .getActivitiesInStage(androidx.test.runner.lifecycle.Stage.RESUMED).first()
            val v = activity.window.decorView
            val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
            v.draw(android.graphics.Canvas(bmp))
            File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    @Test fun tileLevelMatchesTheWebsite() {
        // A phone at zoom 6 over the Netherlands (~9° x 11°) still loads everything; a view of Western Europe doesn't.
        assertEquals(false, MapLoadLevel.tooFarOut(BannerQuery.Bounds(48.0, 59.0, 0.0, 9.0)))
        assertEquals(true, MapLoadLevel.tooFarOut(BannerQuery.Bounds(35.0, 60.0, -10.0, 30.0)))
        assertEquals(false, MapLoadLevel.tooFarOut(BannerQuery.Bounds(52.1, 52.3, 6.7, 7.0)))
        // Across the date line the span wraps, and the query asks for the whole width of the world.
        val pacific = BannerQuery.Bounds(-30.0, 10.0, 170.0, -170.0)
        assertEquals(true, MapLoadLevel.tooFarOut(pacific))
        assertEquals(-180.0, MapLoadLevel.queryBounds(pacific).minLng, 0.0)
        assertEquals(180.0, MapLoadLevel.queryBounds(pacific).maxLng, 0.0)
    }

    @Test fun zoomedOutShowsTheBiggestBannersAndSaysSo() {
        open("map?bbox=-10,35,30,60") { noteShown() && bnrs().isNotEmpty() }
        assertTrue("zoomed-out note", noteShown())
        val q = bnrs().last()
        assertEquals("numberOfMissions", q.queryParameter("orderBy"))
        assertEquals("DESC", q.queryParameter("orderDirection"))
        screenshot("map-zoomed-out")
    }

    @Test fun cityViewLoadsTheClosestBanners() {
        open("map?bbox=6.7,52.1,7,52.3") { bnrs().isNotEmpty() }
        assertEquals("proximityStartPoint", bnrs().last().queryParameter("orderBy"))
        assertTrue("no zoomed-out note", !noteShown())
    }

    @Test fun filtersIsOneButtonInTheBottomRightCorner() {
        open("map?bbox=6.7,52.1,7,52.3") { compose.onAllNodesWithTag("map:filters", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() && bnrs().isNotEmpty() }
        val filters = compose.onNodeWithTag("map:filters", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val share = compose.onNodeWithTag("nav:share", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertEquals(48.dp, filters.right - filters.left)
        assertEquals(48.dp, filters.bottom - filters.top)
        assertEquals(48.dp, share.bottom - share.top)
        // Under every other map button, same right edge.
        assertTrue("Filters is the lowest button", filters.top >= share.bottom)
        assertEquals(share.right, filters.right)
        // Its content description is translated; no filter chips at the top any more.
        assertEquals(1, compose.onAllNodesWithContentDescription("Filters", useUnmergedTree = true).fetchSemanticsNodes().size)
        screenshot("map-filter-fab")
    }
}

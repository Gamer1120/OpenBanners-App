package org.openbanners.app.ui.components

import android.content.pm.ActivityInfo
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.openbanners.app.ui.AppNav

/**
 * The app's list/banner split on a landscape phone (914 dp) or an unfolded Fold (750–832 dp): list and banner side by side
 * when the screen is laid out at almost no width, as at a cold start from a banner link during a rotation.
 * v18 crashed here with "width and height must be >= 0".
 */
@RunWith(AndroidJUnit4::class)
class BannerListDetailUiTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun landscapeSplitLaidOutAtAlmostNoWidth() {
        rule.activityRule.scenario.onActivity { it.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
        Thread.sleep(1500)
        rule.waitForIdle()
        var wide = false
        rule.activityRule.scenario.onActivity { wide = it.resources.configuration.screenWidthDp >= 600 }
        assumeTrue("needs a window of 600 dp or more (landscape phone, unfolded Fold, tablet)", wide)

        var width by mutableStateOf(0.dp)
        rule.setContent {
            val controller = rememberNavController()
            val context = LocalContext.current
            val nav = remember { AppNav(controller, context) }
            Box(Modifier.width(width).fillMaxHeight()) {
                BannerListDetail(nav) { _, _ -> Text("list") }
            }
        }
        for (w in listOf(1.dp, 10.dp, 23.dp, 24.dp, 400.dp, 834.dp, 0.dp, 834.dp)) {
            width = w
            rule.waitForIdle()
        }
        rule.activityRule.scenario.onActivity { it.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }
    }
}

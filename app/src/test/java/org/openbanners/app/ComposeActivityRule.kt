package org.openbanners.app

import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import androidx.activity.ComponentActivity
import org.junit.rules.TestWatcher
import org.junit.runner.Description
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

/**
 * createComposeRule() starts androidx.activity.ComponentActivity, which only ui-test-manifest declares, and that is a
 * debug dependency: CI's testReleaseUnitTest couldn't start it. Registering it with Robolectric works in both variants.
 * Use as RuleChain.outerRule(ComposeActivityRule()).around(compose).
 */
class ComposeActivityRule : TestWatcher() {
    override fun starting(description: Description) {
        val app = RuntimeEnvironment.getApplication()
        val pm = shadowOf(app.packageManager)
        val component = ComponentName(app.packageName, ComponentActivity::class.java.name)
        pm.addOrUpdateActivity(ActivityInfo().apply { name = component.className; packageName = component.packageName })
        pm.addIntentFilterForActivity(component, IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) })
    }
}

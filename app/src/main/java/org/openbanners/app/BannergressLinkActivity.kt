package org.openbanners.app

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.verify.domain.DomainVerificationManager
import android.content.pm.verify.domain.DomainVerificationUserState
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import org.openbanners.app.data.BannergressLink
import org.openbanners.app.data.LinkSource
import org.openbanners.app.i18n.t

/**
 * Settings → Links → "Open Bannergress links on OpenBanners" (off by default, like OpenBanners Overlay):
 * bannergress.com/banner/<id> links from other apps open the same banner in this app. Links tapped in a browser stay
 * on Bannergress. No UI: it hands the link on and finishes. Disabled in the manifest and only enabled while the
 * setting is on, so nothing changes for people who don't turn it on.
 */
class BannergressLinkActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            val link = intent?.dataString
            val browser = sourceBrowser(this)
            if (link != null) {
                val target = BannergressLink.toOpenBanners(link)
                when {
                    // Tapped in a browser (e.g. "View on Bannergress" on openbanners.org): leave it on Bannergress.
                    browser != null -> openInBrowser(this, Uri.parse(link), browser)
                    target != null -> startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(target), this, MainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    // Not a banner page: open the original link, just not in this app.
                    else -> openInBrowser(this, Uri.parse(link), null)
                }
            }
        } catch (e: RuntimeException) {
            // Never crash on a link someone tapped.
            Toast.makeText(applicationContext, t("No browser found to open the link"), Toast.LENGTH_LONG).show()
        }
        finish()
    }

    companion object {
        /** The browser the link was tapped in (see [LinkSource]), or null when it came from another app. */
        fun sourceBrowser(activity: Activity): String? {
            val appId = runCatching { activity.intent?.getStringExtra(LinkSource.EXTRA_APPLICATION_ID) }.getOrNull()
            val referrer = runCatching { activity.referrer }.getOrNull()
            return LinkSource.browserPackage(referrer?.toString(), appId, activity.packageName) { isBrowser(activity, it) }
        }

        /** Whether [pkg] opens ordinary https web pages (a browser). */
        private fun isBrowser(context: Context, pkg: String): Boolean {
            val probe = Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com/")).addCategory(Intent.CATEGORY_BROWSABLE).setPackage(pkg)
            return context.packageManager.queryIntentActivities(probe, 0).isNotEmpty()
        }

        /**
         * Opens [uri] in [browser] if it can, else in the default browser, else Android's pick among the browsers;
         * never in this app (that would loop).
         */
        fun openInBrowser(context: Context, uri: Uri, browser: String?) {
            val view = Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            for (pkg in listOfNotNull(browser?.takeIf { it.isNotEmpty() && it != context.packageName }, defaultBrowser(context))) {
                try {
                    context.startActivity(Intent(view).setPackage(pkg))
                    return
                } catch (e: ActivityNotFoundException) {
                } catch (e: SecurityException) {
                }
            }
            try {
                context.startActivity(Intent(view).apply { selector = Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_BROWSER) })
            } catch (e: RuntimeException) {
                Toast.makeText(context.applicationContext, t("No browser found to open the link"), Toast.LENGTH_LONG).show()
            }
        }

        /** Package of the default browser, or null if none is set. */
        private fun defaultBrowser(context: Context): String? = runCatching {
            val probe = Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com/")).addCategory(Intent.CATEGORY_BROWSABLE)
            val pkg = context.packageManager.resolveActivity(probe, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
            // "android" is the chooser (no default yet); never ourselves.
            pkg?.takeIf { it != "android" && it != context.packageName }
        }.getOrNull()

        private fun component(context: Context) = ComponentName(context, BannergressLinkActivity::class.java)

        /** Whether the link handler is switched on (it's disabled in the manifest). */
        fun isEnabled(context: Context): Boolean =
            context.packageManager.getComponentEnabledSetting(component(context)) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED

        fun setEnabled(context: Context, enabled: Boolean) {
            if (isEnabled(context) == enabled) return
            context.packageManager.setComponentEnabledSetting(component(context),
                if (enabled) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DEFAULT,
                PackageManager.DONT_KILL_APP)
        }

        /**
         * Android 12+: whether the user allowed this app to open bannergress.com links (Settings → Apps → Open by
         * default). Always true before Android 12, where Android asks on the first tap instead.
         */
        fun isLinkHandlingApproved(context: Context): Boolean {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
            return try {
                val state = context.getSystemService(DomainVerificationManager::class.java)?.getDomainVerificationUserState(context.packageName)
                    ?: return false
                if (!state.isLinkHandlingAllowed) return false
                val host = state.hostToStateMap["bannergress.com"]
                host == DomainVerificationUserState.DOMAIN_STATE_SELECTED || host == DomainVerificationUserState.DOMAIN_STATE_VERIFIED
            } catch (e: Exception) {
                false
            }
        }

        /** Android 12+ "Open by default" screen for this app, or its app info screen if that one doesn't open. */
        fun openLinkSettings(context: Context) {
            val pkg = Uri.parse("package:" + context.packageName)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                try {
                    context.startActivity(Intent(Settings.ACTION_APP_OPEN_BY_DEFAULT_SETTINGS, pkg))
                    return
                } catch (e: RuntimeException) {
                }
            }
            try {
                context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg))
            } catch (e: RuntimeException) {
                Toast.makeText(context, t("Couldn't open Android settings"), Toast.LENGTH_LONG).show()
            }
        }
    }
}

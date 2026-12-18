package org.openbanners.app

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.widget.Toast
import org.openbanners.app.i18n.t

/** Opening web pages in the user's browser, never in this app (which handles openbanners.org and bannergress.com links). */
object Browsers {
    private val PROBE: Uri = Uri.parse("https://example.com/")

    /**
     * Opens [uri] in [browser] if it can, else in the default browser, else Android's pick among the browsers;
     * never in this app (that would loop).
     */
    fun open(context: Context, uri: Uri, browser: String? = null) {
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

    /** Package of the default browser, or null if none is set. A neutral https page resolves to it, not to this app. */
    fun defaultBrowser(context: Context): String? = runCatching {
        val probe = Intent(Intent.ACTION_VIEW, PROBE).addCategory(Intent.CATEGORY_BROWSABLE)
        val pkg = context.packageManager.resolveActivity(probe, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
        // "android" is the chooser (no default yet); never ourselves.
        pkg?.takeIf { it != "android" && it != context.packageName }
    }.getOrNull()

    /** The default browser, else any installed browser; null when there is none. For Custom Tabs, which need one package. */
    fun anyBrowser(context: Context): String? = defaultBrowser(context) ?: runCatching {
        val probe = Intent(Intent.ACTION_VIEW, PROBE).addCategory(Intent.CATEGORY_BROWSABLE)
        context.packageManager.queryIntentActivities(probe, PackageManager.MATCH_ALL)
            .map { it.activityInfo.packageName }
            .firstOrNull { it != "android" && it != context.packageName }
    }.getOrNull()
}

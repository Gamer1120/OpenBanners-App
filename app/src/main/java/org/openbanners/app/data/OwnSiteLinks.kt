package org.openbanners.app.data

import java.net.URI
import java.util.Locale

/**
 * Web links this app itself may catch: openbanners.org (MainActivity's autoVerify filter) and bannergress.com
 * (BannergressLinkActivity, when Settings → Links is on). "Open on openbanners.org" / "Open on Bannergress" and
 * other web pages opened from inside the app must go to a browser explicitly, or Android hands them straight back
 * to this app. login.bannergress.com (sign-in) isn't one of them.
 */
object OwnSiteLinks {
    private val HOSTS = setOf("openbanners.org", "www.openbanners.org", "test.openbanners.org", "bannergress.com", "www.bannergress.com")

    fun isOwnSite(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        val uri = try { URI(url.trim()) } catch (e: Exception) { return false }
        val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return false
        if (scheme != "https" && scheme != "http") return false
        return uri.host?.lowercase(Locale.ROOT)?.trimEnd('.') in HOSTS
    }
}

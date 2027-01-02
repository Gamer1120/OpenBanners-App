package org.openbanners.app.data

import java.net.URI
import java.net.URLDecoder
import java.util.Locale

/**
 * openbanners.org (and bannergress.com banner) links → app navigation routes. Every website page the app
 * has natively is listed here; anything else isn't claimed by the manifest and stays in the browser.
 */
object AppLinks {
    private val HOSTS = setOf("openbanners.org", "www.openbanners.org", "test.openbanners.org")

    private fun dec(s: String) = runCatching { URLDecoder.decode(s.replace("+", "%2B"), "UTF-8") }.getOrNull()

    fun route(url: String?): String? {
        if (url.isNullOrBlank()) return null
        val uri = runCatching { URI(url.trim()) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return null
        if (scheme != "https" && scheme != "http") return null
        val host = uri.host?.lowercase(Locale.ROOT) ?: return null
        if (host == "bannergress.com" || host == "www.bannergress.com") return BannerLinks.bannerIdFromUrl(url)?.let { "banner/" + enc(it) }
        if (host !in HOSTS) return null
        val seg = (uri.rawPath ?: "").trim('/').split('/').filter { it.isNotEmpty() }
        val query = uri.rawQuery.orEmpty().split('&').filter { it.isNotEmpty() }.associate { p -> p.substringBefore('=') to (dec(p.substringAfter('=', "")) ?: "") }
        return when (seg.firstOrNull()) {
            null -> "explore"
            "banner" -> {
                val id = seg.getOrNull(1)?.let { dec(it) }?.takeIf { it.isNotBlank() && it.length <= 300 } ?: return null
                when {
                    seg.getOrNull(2) == "walk" -> "walk/" + enc(id) + (query["from"]?.toIntOrNull()?.let { "?from=$it" } ?: "")
                    query["markDone"] == "1" -> "banner/" + enc(id) + "?markDone=1"
                    else -> "banner/" + enc(id)
                }
            }
            "browse" -> seg.getOrNull(1)?.let { dec(it) }?.let { "place/" + enc(it) } ?: "place/_countries"
            "agent" -> seg.getOrNull(1)?.let { dec(it) }?.takeIf { it.isNotBlank() }?.let { "agent/" + enc(it) }
            "search" -> seg.getOrNull(1)?.let { dec(it) }?.let { "search?q=" + enc(it) } ?: "search"
            "near" -> "explore"
            // A shared map view (website /map?bbox=west,south,east,north) opens fitted to that area.
            "map" -> query["bbox"]?.takeIf { MapBbox.parse(it) != null }?.let { "map?bbox=" + enc(it) } ?: "map"
            "lists" -> if (seg.getOrNull(1) == "together") null else "lists"
            "planner" -> seg.getOrNull(1)?.let { dec(it) }?.takeIf { it.isNotBlank() }?.let { "planner/" + enc(it) } ?: "planner"
            "bannerguider", "bannerguiderwithoutlocation" -> seg.getOrNull(1)?.let { dec(it) }?.takeIf { it.isNotBlank() }?.let { id ->
                "guider/" + enc(id) + "?location=" + (seg[0] == "bannerguider") + (query["currentMission"]?.trim()?.toIntOrNull()?.let { "&mission=$it" } ?: "")
            }
            "rerouter" -> "rerouter"
            "translate" -> "translate"
            "privacy" -> "privacy"
            "overlay" -> if (seg.getOrNull(1) == "connect") "overlay-connect?" + (uri.rawQuery ?: "") else null
            else -> null
        }
    }

    private fun enc(s: String) = android.net.Uri.encode(s) ?: java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20")
}

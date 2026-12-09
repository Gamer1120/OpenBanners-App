package org.openbanners.app.data

import java.net.URI
import java.net.URLDecoder
import java.util.Locale

/**
 * What an openbanners.org link opens in the app: the banner page, walk mode (/banner/<id>/walk?from=N) or
 * BannerGuider (/bannerguider/<id>, /bannerguiderwithoutlocation/<id>, ?currentMission=N). Bannergress links
 * (bannergress.com/banner/<id>) open the banner page.
 */
sealed class AppLink {
    data class Banner(val id: String) : AppLink()
    data class Walk(val id: String, val from: Int? = null) : AppLink()
    data class Guider(val id: String, val withLocation: Boolean, val currentMission: Int? = null) : AppLink()

    companion object {
        private val OPENBANNERS = setOf("openbanners.org", "www.openbanners.org", "test.openbanners.org")
        private val BANNERGRESS = setOf("bannergress.com", "www.bannergress.com")

        fun parse(url: String?): AppLink? {
            if (url.isNullOrBlank()) return null
            val uri = try { URI(url.trim()) } catch (e: Exception) { return null }
            val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return null
            if (scheme != "https" && scheme != "http") return null
            val host = uri.host?.lowercase(Locale.ROOT) ?: return null
            if (host !in OPENBANNERS && host !in BANNERGRESS) return null
            val segments = (uri.rawPath ?: return null).trim('/').split('/')
            if (segments.size < 2 || segments[1].isEmpty()) return null
            val id = decode(segments[1]) ?: return null
            val query = query(uri.rawQuery)
            return when (segments[0]) {
                "banner" ->
                    if (host in OPENBANNERS && segments.getOrNull(2) == "walk") Walk(id, org.openbanners.app.walk.WalkMode.parseFromMission(query["from"]))
                    else Banner(id)
                "bannerguider" -> if (host in OPENBANNERS) Guider(id, true, query["currentMission"]?.trim()?.toIntOrNull()) else null
                "bannerguiderwithoutlocation" -> if (host in OPENBANNERS) Guider(id, false, query["currentMission"]?.trim()?.toIntOrNull()) else null
                else -> null
            }
        }

        private fun decode(segment: String): String? {
            val id = try { URLDecoder.decode(segment.replace("+", "%2B"), "UTF-8") } catch (e: Exception) { return null }
            return id.takeIf { it.isNotBlank() && it.length <= 300 }
        }

        private fun query(raw: String?): Map<String, String> = raw.orEmpty().split('&').filter { it.isNotEmpty() }.associate { part ->
            val key = part.substringBefore('=')
            val value = part.substringAfter('=', "")
            (runCatching { URLDecoder.decode(key, "UTF-8") }.getOrDefault(key)) to (runCatching { URLDecoder.decode(value, "UTF-8") }.getOrDefault(value))
        }
    }
}

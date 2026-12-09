package org.openbanners.app.together

import java.net.URI
import java.net.URLDecoder
import java.util.Locale

/**
 * Banner Together links: https://openbanners.org/lists/together[/<placeId>[/live/<roomId>]] and the older
 * /together/... form (the website redirects those and keeps the hash). The invite secret is the URL fragment:
 * #banner-together=... (snapshot invite) or #banner-together-live=v1.<secret> (live room).
 */
data class TogetherLink(val placeId: String?, val roomId: String?, val hash: String?)

object TogetherLinks {
    private val HOSTS = setOf("openbanners.org", "www.openbanners.org", "test.openbanners.org")

    fun parse(url: String?): TogetherLink? {
        if (url.isNullOrBlank()) return null
        val uri = try { URI(url.trim()) } catch (e: Exception) { return null }
        val scheme = uri.scheme?.lowercase(Locale.ROOT)
        if (scheme != "https" && scheme != "http") return null
        if (uri.host?.lowercase(Locale.ROOT) !in HOSTS) return null
        var segments = (uri.rawPath ?: return null).trim('/').split('/').filter { it.isNotEmpty() }
        if (segments.firstOrNull() == "lists") segments = segments.drop(1)
        if (segments.firstOrNull() != "together") return null
        segments = segments.drop(1)
        fun decode(s: String) = try { URLDecoder.decode(s.replace("+", "%2B"), "UTF-8") } catch (e: Exception) { null }
        val hash = uri.rawFragment?.let { "#$it" }?.takeIf { it.length > 1 }
        return when {
            segments.isEmpty() -> TogetherLink(null, null, null)
            segments.size == 1 -> TogetherLink(decode(segments[0]) ?: return null, null, hash)
            segments.size == 3 && segments[1] == "live" -> TogetherLink(decode(segments[0]) ?: return null, decode(segments[2]) ?: return null, hash)
            else -> null
        }
    }
}

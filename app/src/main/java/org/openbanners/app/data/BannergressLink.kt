package org.openbanners.app.data

import java.io.ByteArrayOutputStream
import java.net.URI
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.util.Locale

/**
 * Settings → Links → "Open Bannergress links on OpenBanners" (opt-in, like OpenBanners Overlay): a bannergress.com
 * banner link from another app opens the same banner in this app. Both sites use the same banner ids:
 * `https://bannergress.com/banner/st-paulus-dom-m%C3%BCnster-4d07?x=1#y` →
 * `https://openbanners.org/banner/st-paulus-dom-m%C3%BCnster-4d07` (handled by MainActivity like any openbanners.org link).
 */
object BannergressLink {
    private val HOSTS = setOf("bannergress.com", "www.bannergress.com")

    /** The openbanners.org page for a bannergress.com banner link, or null when it isn't one. */
    fun toOpenBanners(link: String?): String? {
        if (link.isNullOrBlank()) return null
        val uri = runCatching { URI(link.trim()) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return null
        if (scheme != "https" && scheme != "http") return null
        if (uri.host?.lowercase(Locale.ROOT) !in HOSTS) return null
        if (uri.rawUserInfo != null) return null
        if (uri.port != -1 && uri.port != 80 && uri.port != 443) return null
        var path = uri.rawPath ?: return null
        if (!path.startsWith("/")) return null
        if (path.length > 1 && path.endsWith("/")) path = path.dropLast(1)
        val segments = path.substring(1).split('/')
        if (segments.size != 2 || segments[0] != "banner") return null
        val id = decodePathSegment(segments[1]) ?: return null
        if (id.isBlank() || id.length > 300 || id.any { it == '/' || it.isISOControl() }) return null
        return "https://openbanners.org/banner/" + BannerLinks.encodeSegment(id)
    }

    /** Strict percent-decoding (a '+' stays a '+'); null for broken escapes or bytes that aren't UTF-8. */
    fun decodePathSegment(raw: String): String? {
        val bytes = ByteArrayOutputStream()
        val utf8 = raw.toByteArray(Charsets.UTF_8)
        var i = 0
        while (i < utf8.size) {
            val b = utf8[i]
            if (b == '%'.code.toByte()) {
                if (i + 2 >= utf8.size) return null
                val high = Character.digit(utf8[i + 1].toInt(), 16)
                val low = Character.digit(utf8[i + 2].toInt(), 16)
                if (high < 0 || low < 0) return null
                bytes.write(high * 16 + low)
                i += 3
            } else {
                bytes.write(b.toInt())
                i++
            }
        }
        return try {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes.toByteArray()))
                .toString()
        } catch (e: CharacterCodingException) {
            null
        }
    }
}

/**
 * Whether a tapped bannergress.com link came from a browser (same rules as OpenBanners Overlay's LinkSource).
 * Links tapped in a browser stay on Bannergress; only links from other apps (Telegram, Discord, mail, ...) open here.
 *
 * What Chrome sends (checked for the Overlay on Android 16): `Activity.getReferrer()` is
 * `android-app://com.android.chrome` or the page's URL, and the extra `com.android.browser.application_id` is
 * `com.android.chrome`. Another app gets `android-app://<its package>`; `adb shell am start` gets
 * `android-app://com.android.shell`. Apps like Telegram also put their own package in the application_id extra, so
 * that extra alone doesn't prove a browser: the package has to be one.
 */
object LinkSource {
    /** android.provider.Browser.EXTRA_APPLICATION_ID. */
    const val EXTRA_APPLICATION_ID = "com.android.browser.application_id"

    /** The source is a browser, but which one isn't known: use the default browser. */
    const val UNKNOWN_BROWSER = ""

    private const val ANDROID_APP = "android-app://"

    /**
     * The package of the browser the link was tapped in, [UNKNOWN_BROWSER] when it came from a web page but the
     * browser can't be named, or null when it came from another app or an unknown source (then it opens in this app).
     */
    fun browserPackage(referrer: String?, appIdExtra: String?, ownPackage: String, isBrowser: (String) -> Boolean): String? {
        var referrerPackage: String? = null
        var fromWebPage = false
        if (referrer != null) {
            val r = referrer.trim()
            val lower = r.lowercase(Locale.ROOT)
            if (lower.startsWith("http://") || lower.startsWith("https://")) {
                fromWebPage = true // the page the link was on: only browsers send that
            } else if (lower.startsWith(ANDROID_APP)) {
                val rest = r.substring(ANDROID_APP.length)
                val slash = rest.indexOf('/')
                referrerPackage = if (slash < 0) rest else rest.substring(0, slash)
                // android-app://<pkg>/https/<host>/...: a web page shown in that app (e.g. a search result)
                val path = if (slash < 0) "" else rest.substring(slash + 1).lowercase(Locale.ROOT)
                if (path.startsWith("http/") || path.startsWith("https/")) fromWebPage = true
            }
        }
        if (usable(referrerPackage, ownPackage, isBrowser)) return referrerPackage
        if (usable(appIdExtra, ownPackage, isBrowser)) return appIdExtra
        return if (fromWebPage) UNKNOWN_BROWSER else null
    }

    private fun usable(pkg: String?, ownPackage: String, isBrowser: (String) -> Boolean): Boolean {
        if (pkg.isNullOrEmpty() || pkg == ownPackage) return false
        return try { isBrowser(pkg) } catch (e: RuntimeException) { false }
    }
}

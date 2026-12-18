package org.openbanners.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.openbanners.app.data.AppLinks
import org.openbanners.app.data.BannergressLink
import org.openbanners.app.data.LinkSource

/** Settings → Links → "Open Bannergress links on OpenBanners" (same rules as OpenBanners Overlay). */
class BannergressLinkTest {
    private fun ob(link: String?) = BannergressLink.toOpenBanners(link)

    @Test fun plainBanner() {
        assertEquals("https://openbanners.org/banner/abc-1234", ob("https://bannergress.com/banner/abc-1234"))
        assertEquals("https://openbanners.org/banner/abc-1234", ob("https://www.bannergress.com/banner/abc-1234/"))
        assertEquals("https://openbanners.org/banner/abc-1234", ob("http://bannergress.com/banner/abc-1234?x=1#y"))
        assertEquals("https://openbanners.org/banner/abc-1234", ob("HTTPS://BannerGress.com:443/banner/abc-1234"))
    }

    @Test fun nonAsciiIds() {
        val expected = "https://openbanners.org/banner/st-paulus-dom-m%C3%BCnster-4d07"
        assertEquals(expected, ob("https://bannergress.com/banner/st-paulus-dom-m%C3%BCnster-4d07"))
        assertEquals(expected, ob("https://bannergress.com/banner/st-paulus-dom-münster-4d07"))
        assertEquals(expected, ob("https://bannergress.com/banner/st-paulus-dom-m%c3%bcnster-4d07"))
    }

    @Test fun plusStaysPlus() {
        assertEquals("https://openbanners.org/banner/a%2Bb", ob("https://bannergress.com/banner/a+b"))
    }

    @Test fun opensInTheApp() {
        // MainActivity routes the openbanners.org link to the banner screen.
        assertEquals("banner/abc-1234", AppLinks.route(ob("https://bannergress.com/banner/abc-1234")))
    }

    @Test fun notABannerPage() {
        assertNull(ob(null))
        assertNull(ob(""))
        assertNull(ob("https://bannergress.com/"))
        assertNull(ob("https://bannergress.com/banner/"))
        assertNull(ob("https://bannergress.com/banner"))
        assertNull(ob("https://bannergress.com/banner/abc/edit"))
        assertNull(ob("https://bannergress.com/browse/netherlands"))
        assertNull(ob("https://bannergress.com/agent/x"))
        assertNull(ob("https://evil.example/banner/abc"))
        assertNull(ob("https://bannergress.com.evil.example/banner/abc"))
        assertNull(ob("https://user@bannergress.com/banner/abc"))
        assertNull(ob("https://bannergress.com:8080/banner/abc"))
        assertNull(ob("ftp://bannergress.com/banner/abc"))
        assertNull(ob("https://bannergress.com/banner/%zz"))
        assertNull(ob("https://bannergress.com/banner/%C3"))
        assertNull(ob("https://bannergress.com/banner/a%2Fb"))
        assertNull(ob("https://bannergress.com/banner/%20"))
    }

    private val own = "org.openbanners.app"
    private val browsers = setOf("com.android.chrome", "com.vivaldi.browser", "org.mozilla.firefox", "com.sec.android.app.sbrowser")
    private fun source(referrer: String?, appId: String?) = LinkSource.browserPackage(referrer, appId, own) { it in browsers }

    @Test fun browsersKeepTheirLinks() {
        assertEquals("com.android.chrome", source("android-app://com.android.chrome", "com.android.chrome"))
        assertEquals("com.android.chrome", source("https://example.com/", "com.android.chrome"))
        assertEquals("com.vivaldi.browser", source("android-app://com.vivaldi.browser", null))
        assertEquals("com.sec.android.app.sbrowser", source(null, "com.sec.android.app.sbrowser"))
        assertEquals(LinkSource.UNKNOWN_BROWSER, source("https://www.google.com/", null))
        assertEquals(LinkSource.UNKNOWN_BROWSER, source("android-app://com.google.android.googlequicksearchbox/https/www.google.com", null))
    }

    @Test fun otherAppsOpenHere() {
        assertNull(source("android-app://org.telegram.messenger", "org.telegram.messenger"))
        assertNull(source("android-app://com.discord", null))
        assertNull(source("android-app://com.android.shell", null)) // adb shell am start
        assertNull(source(null, null))
        assertNull(source("garbage", null))
    }

    @Test fun neverItselfAndBrokenChecks() {
        assertNull(LinkSource.browserPackage("android-app://$own", own, own) { true })
        assertNull(LinkSource.browserPackage("android-app://com.android.chrome", null, own) { throw SecurityException("no") })
    }
}

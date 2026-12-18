package org.openbanners.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.openbanners.app.data.BannerLinks
import org.openbanners.app.data.OwnSiteLinks

/** Web pages opened from inside the app that this app would catch itself, so they must go to the browser (v10 fix). */
class OwnSiteLinksTest {
    @Test fun openOnButtonsGoToTheBrowser() {
        assertTrue(OwnSiteLinks.isOwnSite(BannerLinks.bannerPage("st-paulus-dom-münster-4d07")))
        assertTrue(OwnSiteLinks.isOwnSite(BannerLinks.bannergressPage("st-paulus-dom-münster-4d07")))
        assertTrue(OwnSiteLinks.isOwnSite("https://www.bannergress.com/banner/abc-1234"))
        assertTrue(OwnSiteLinks.isOwnSite("https://bannergress.com/account"))
        assertTrue(OwnSiteLinks.isOwnSite("https://openbanners.org/overlay/privacy"))
        assertTrue(OwnSiteLinks.isOwnSite("http://www.openbanners.org/"))
        assertTrue(OwnSiteLinks.isOwnSite("HTTPS://OpenBanners.org/banner/x"))
        assertTrue(OwnSiteLinks.isOwnSite("https://test.openbanners.org/banner/x"))
    }

    @Test fun otherLinksUnchanged() {
        // Sign-in, Ingress, maps, Overlay: open as before.
        assertFalse(OwnSiteLinks.isOwnSite("https://login.bannergress.com/auth/realms/bannergress/protocol/openid-connect/auth?x=1"))
        assertFalse(OwnSiteLinks.isOwnSite("https://api.bannergress.com/bnrs"))
        assertFalse(OwnSiteLinks.isOwnSite(BannerLinks.ingressMission("abc.1c")))
        assertFalse(OwnSiteLinks.isOwnSite(BannerLinks.geo(52.1, 5.3, "Start")))
        assertFalse(OwnSiteLinks.isOwnSite(BannerLinks.walkingDirections(52.1, 5.3)))
        assertFalse(OwnSiteLinks.isOwnSite(BannerLinks.webDirections(52.1, 5.3)))
        assertFalse(OwnSiteLinks.isOwnSite(BannerLinks.overlayStart("abc-1234")))
        assertFalse(OwnSiteLinks.isOwnSite("https://openbanners.org.evil.example/banner/x"))
        assertFalse(OwnSiteLinks.isOwnSite(null))
        assertFalse(OwnSiteLinks.isOwnSite(""))
        assertFalse(OwnSiteLinks.isOwnSite("not a url"))
    }
}

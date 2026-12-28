package org.openbanners.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.openbanners.app.data.AuthManager
import org.openbanners.app.data.BannerRepository
import org.openbanners.app.rerouter.DraftSource
import org.openbanners.app.rerouter.RerouterState
import kotlinx.serialization.json.Json

/** F-Droid tester review of v33 (fdroiddata!62115). */
class ReviewFixesV34Test {
    private fun after(fetched: String?, stored: String?, signedIn: Boolean = true, changedMeanwhile: Boolean = false) =
        BannerRepository.listTypeAfterFetch(fetched, stored, signedIn, changedMeanwhile)

    @Test fun signedInFetchWithoutListTypeClearsTheOldMark() {
        // Bannergress leaves listType out for a banner on no list (website: bannergressSync.js).
        assertNull(after(null, "todo"))
        assertNull(after("none", "done"))
        assertEquals("done", after("done", "todo"))
    }

    @Test fun signedOutFetchKeepsTheStoredMark() {
        assertEquals("todo", after(null, "todo", signedIn = false))
    }

    @Test fun aListChangeDuringTheFetchWins() {
        assertEquals("done", after("todo", "done", changedMeanwhile = true))
        assertEquals("done", after(null, "done", changedMeanwhile = true))
    }

    @Test fun onlyARefusedRefreshTokenSignsOut() {
        assertEquals(AuthManager.RefreshOutcome.SIGN_OUT, AuthManager.refreshOutcome(400))
        assertEquals(AuthManager.RefreshOutcome.SIGN_OUT, AuthManager.refreshOutcome(401))
        assertEquals(AuthManager.RefreshOutcome.BACK_OFF, AuthManager.refreshOutcome(429))
        assertEquals(AuthManager.RefreshOutcome.RETRY_LATER, AuthManager.refreshOutcome(503))
        assertEquals(AuthManager.RefreshOutcome.OK, AuthManager.refreshOutcome(200))
    }

    @Test fun backoffFollowsRetryAfterOrDoubles() {
        assertEquals(120_000L, AuthManager.backoffAfter("120", 0))
        assertEquals(600_000L, AuthManager.backoffAfter("99999", 0))
        assertEquals(30_000L, AuthManager.backoffAfter(null, 0))
        assertEquals(60_000L, AuthManager.backoffAfter(null, 30_000))
        assertEquals(600_000L, AuthManager.backoffAfter(null, 500_000))
    }

    @Test fun rerouterDraftKeepsItsBannerAndOldFilesStillLoad() {
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; explicitNulls = false }
        val src = json.decodeFromString(DraftSource.serializer(), json.encodeToString(DraftSource.serializer(), DraftSource(bannerId = "b-1")))
        assertEquals("b-1", src.bannerId)
        assertNull(json.decodeFromString(DraftSource.serializer(), """{"importType":"umm"}""").bannerId)
        // A v33 workspace file (no bannerId) still loads.
        json.decodeFromString(RerouterState.serializer(), """{"version":1,"activeDraftId":null,"drafts":{}}""")
    }
}

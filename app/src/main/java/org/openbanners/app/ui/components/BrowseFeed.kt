package org.openbanners.app.ui.components

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.openbanners.app.AppContainer
import org.openbanners.app.data.BannerFilters
import org.openbanners.app.data.BannerQuery
import org.openbanners.app.data.BannerSort

/**
 * A banner list with the website's sort + filters (BrowseBannerList): place, agent, search, near.
 * The filters are one device setting shared by these lists; signed in, requests carry the sign-in so
 * To do / Done markers show (not with "Show hidden banners", like the website).
 */
class BrowseFeed(
    private val scope: CoroutineScope,
    private val c: AppContainer,
    defaultSort: BannerSort,
    pageSize: Int = 24,
    private val base: () -> BannerQuery?,
) {
    val feed = PagedFeed(scope, c.repo, pageSize)
    val sort = MutableStateFlow(defaultSort)

    init {
        scope.launch { c.settings.filters.drop(1).collect { reload() } }
        scope.launch { c.auth.state.map { it.signedIn }.distinctUntilChanged().drop(1).collect { reload() } }
    }

    fun reload(refresh: Boolean = false) {
        val q = base() ?: return
        val f = c.settings.filters.value
        val signedIn = c.auth.state.value.signedIn
        val effective = if (signedIn) f else f.copy(showHidden = false, todoOnly = false, hideDone = false)
        feed.load(
            // An agent's banners need the sign-in (Bannergress answers 401 without it), also with "Show hidden banners".
            q.copy(sort = sort.value, online = if (f.showOffline) null else true, authenticate = signedIn && (!f.showHidden || q.author != null)),
            refresh, effective,
        )
    }

    fun setSort(s: BannerSort) { sort.value = s; reload() }
    fun setFilters(f: BannerFilters) = c.settings.setFilters(f)
}

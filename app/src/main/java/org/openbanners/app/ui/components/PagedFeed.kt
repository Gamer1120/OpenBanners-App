package org.openbanners.app.ui.components

import kotlinx.coroutines.CoroutineScope
import org.openbanners.app.data.friendlyError
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.openbanners.app.data.BannerFilters
import org.openbanners.app.data.BannerQuery
import org.openbanners.app.data.BannerRepository
import org.openbanners.app.data.BannerSort
import org.openbanners.app.data.BannerSummary
import org.openbanners.app.i18n.t

data class FeedState(
    val items: List<BannerSummary> = emptyList(),
    val loading: Boolean = false,
    val refreshing: Boolean = false,
    val loadingMore: Boolean = false,
    val endReached: Boolean = false,
    val error: String? = null,
    val fromCache: Boolean = false,
    val loaded: Boolean = false,
    /** Fetched before filtering (the filters hide the rest). */
    val fetched: Int = 0,
    /** Bannergress needs a sign-in for this list (401 without one, e.g. banners by an agent). */
    val signInRequired: Boolean = false,
)

/**
 * A paged /bnrs list: shows the cached first page at once, then the network result; "load more" pages on.
 * Filters work like the website's BrowseBannerList: applied to the fetched pages, fetching on while too few match.
 * Efficiency is sorted by Bannergress and pages like every other sort.
 */
class PagedFeed(
    private val scope: CoroutineScope,
    private val repo: BannerRepository,
    private val pageSize: Int = 30,
) {
    private val _state = MutableStateFlow(FeedState())
    val state: StateFlow<FeedState> = _state
    private var query: BannerQuery? = null
    private var filters: BannerFilters? = null
    private var raw: List<BannerSummary> = emptyList()
    private var job: Job? = null

    private fun shown(list: List<BannerSummary>) = filters?.let { f -> list.filter { f.matches(it) } } ?: list

    fun load(q: BannerQuery, refresh: Boolean = false, filters: BannerFilters? = this.filters) {
        val first = q.copy(limit = pageSize, offset = 0)
        if (!refresh && first == query && filters == this.filters && _state.value.loaded && _state.value.error == null) return
        val onlyFiltersChanged = !refresh && first == query && filters != this.filters && _state.value.loaded
        this.filters = filters
        if (onlyFiltersChanged) {
            _state.value = _state.value.copy(items = shown(raw))
            topUp()
            return
        }
        query = first
        job?.cancel()
        job = scope.launch {
            if (refresh) {
                _state.value = _state.value.copy(refreshing = true, error = null)
            } else {
                val cached = repo.cachedPage(first)
                raw = cached.orEmpty()
                _state.value = FeedState(items = shown(raw), loading = cached == null, fromCache = cached != null, loaded = cached != null, fetched = raw.size)
            }
            try {
                val page = repo.fetchPage(first)
                raw = page
                _state.value = FeedState(items = shown(page), endReached = page.size < pageSize || pastKm(page), loaded = true, fetched = page.size)
                topUp()
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                _state.value = _state.value.copy(loading = false, refreshing = false, error = friendlyError(e, t("Couldn't load banners.")), loaded = true, fromCache = _state.value.items.isNotEmpty(),
                    signInRequired = (e as? org.openbanners.app.data.ApiException)?.code == org.openbanners.app.data.BannergressApi.LOGIN_REQUIRED)
            }
        }
    }

    private fun pastKm(page: List<BannerSummary>): Boolean {
        val q = query ?: return false
        if (q.sort != BannerSort.LENGTH_ASC && q.sort != BannerSort.LENGTH_DESC) return false
        return filters?.isPastKm(page.lastOrNull(), q.sort == BannerSort.LENGTH_ASC) ?: false
    }

    /** Like FILTERED_BROWSE_PREFETCH_TARGET: with filters on, fetch on until a couple of pages' worth match. */
    private fun topUp() {
        val s = _state.value
        if (!s.endReached && s.items.size < pageSize && (filters?.activeCount() ?: 0) > 0) loadMore()
    }

    fun refresh() { query?.let { load(it, refresh = true) } }

    fun loadMore() {
        val q = query ?: return
        val s = _state.value
        if (s.loadingMore || s.endReached || s.loading || s.refreshing || raw.isEmpty()) return
        _state.value = s.copy(loadingMore = true)
        job = scope.launch {
            try {
                var pages = 0
                var added = 0
                var end = false
                // Up to 5 pages per call while the filters hide everything fetched.
                while (pages < 5 && added == 0 && !end) {
                    val page = repo.fetchPage(q.copy(offset = raw.size))
                    val seen = raw.map { it.id }.toHashSet()
                    val fresh = page.filter { it.id !in seen }
                    raw = raw + fresh
                    added += shown(fresh).size
                    end = page.size < pageSize || fresh.isEmpty() || pastKm(page)
                    pages++
                    if ((filters?.activeCount() ?: 0) == 0) break
                }
                _state.value = _state.value.copy(items = shown(raw), loadingMore = false, endReached = end, fetched = raw.size)
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                _state.value = _state.value.copy(loadingMore = false, error = friendlyError(e))
            }
        }
    }
}

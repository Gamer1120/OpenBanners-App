package org.openbanners.app.ui.components

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.openbanners.app.data.BannerQuery
import org.openbanners.app.data.BannerRepository
import org.openbanners.app.data.BannerSummary

data class FeedState(
    val items: List<BannerSummary> = emptyList(),
    val loading: Boolean = false,
    val refreshing: Boolean = false,
    val loadingMore: Boolean = false,
    val endReached: Boolean = false,
    val error: String? = null,
    val fromCache: Boolean = false,
    val loaded: Boolean = false,
)

/** A paged /bnrs list: shows the cached first page at once, then the network result; "load more" pages on. */
class PagedFeed(
    private val scope: CoroutineScope,
    private val repo: BannerRepository,
    private val pageSize: Int = 30,
) {
    private val _state = MutableStateFlow(FeedState())
    val state: StateFlow<FeedState> = _state
    private var query: BannerQuery? = null
    private var job: Job? = null

    fun load(q: BannerQuery, refresh: Boolean = false) {
        val first = q.copy(limit = pageSize, offset = 0)
        if (!refresh && first == query && _state.value.loaded && _state.value.error == null) return
        query = first
        job?.cancel()
        job = scope.launch {
            if (refresh) {
                _state.value = _state.value.copy(refreshing = true, error = null)
            } else {
                val cached = repo.cachedPage(first)
                _state.value = FeedState(items = cached.orEmpty(), loading = cached == null, fromCache = cached != null, loaded = cached != null)
            }
            try {
                val page = repo.fetchPage(first)
                _state.value = FeedState(items = page, endReached = page.size < pageSize, loaded = true)
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                _state.value = _state.value.copy(loading = false, refreshing = false, error = e.message ?: "Couldn't load banners.", loaded = true, fromCache = _state.value.items.isNotEmpty())
            }
        }
    }

    fun refresh() { query?.let { load(it, refresh = true) } }

    fun loadMore() {
        val q = query ?: return
        val s = _state.value
        if (s.loadingMore || s.endReached || s.loading || s.refreshing || s.items.isEmpty()) return
        _state.value = s.copy(loadingMore = true)
        job = scope.launch {
            try {
                val page = repo.fetchPage(q.copy(offset = s.items.size))
                val seen = s.items.map { it.id }.toHashSet()
                val fresh = page.filter { it.id !in seen }
                _state.value = _state.value.copy(items = s.items + fresh, loadingMore = false, endReached = page.size < pageSize || fresh.isEmpty())
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                _state.value = _state.value.copy(loadingMore = false, error = e.message)
            }
        }
    }
}

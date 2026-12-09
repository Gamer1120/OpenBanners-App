package org.openbanners.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridScope
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.openbanners.app.data.Format
import org.openbanners.app.container
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import org.openbanners.app.i18n.t

/** A full-width item in a banner grid (headers, chips, notes). */
fun LazyStaggeredGridScope.fullItem(key: Any, content: @Composable () -> Unit) =
    item(key = key, span = StaggeredGridItemSpan.FullLine) { content() }

/**
 * Banner list with pull-to-refresh, infinite scroll, offline note and empty/error states.
 * [viewMode] "visual": picture cards (the website's Wall: more columns on wide screens); "compact": rows (its List).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FeedList(
    state: FeedState,
    onRefresh: () -> Unit,
    onLoadMore: () -> Unit,
    onOpen: (String) -> Unit,
    selectedId: String?,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = ListContentPadding,
    emptyTitle: String = t("No banners found."),
    emptyBody: String? = null,
    here: Pair<Double, Double>? = null,
    viewMode: String = "visual",
    header: (LazyStaggeredGridScope.() -> Unit)? = null,
) {
    val gridState = rememberLazyStaggeredGridState()
    val nearEnd by remember { derivedStateOf { gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index?.let { it >= gridState.layoutInfo.totalItemsCount - 4 } ?: false } }
    LaunchedEffect(nearEnd, state.items.size) { if (nearEnd) onLoadMore() }
    val compact = viewMode == "compact"
    val c = androidx.compose.ui.platform.LocalContext.current.container
    val auth by c.auth.state.collectAsStateWithLifecycle()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val marks = androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateMapOf<String, String?>() }
    val snack = androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<String?>(null) }
    PullToRefreshBox(isRefreshing = state.refreshing, onRefresh = onRefresh, modifier = modifier.fillMaxSize()) {
        LazyVerticalStaggeredGrid(
            columns = StaggeredGridCells.Adaptive(if (compact) 420.dp else 300.dp),
            state = gridState,
            contentPadding = contentPadding,
            verticalItemSpacing = if (compact) 8.dp else 12.dp,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            header?.invoke(this)
            state.efficiencyProgress?.let { n ->
                if (state.loading || state.refreshing) fullItem("eff") {
                    androidx.compose.foundation.layout.Column(Modifier.padding(4.dp)) {
                        Text(t("Loading all banners to sort by missions per km… {count}", "count" to n), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 6.dp))
                    }
                }
            }
            if (state.error != null && state.items.isNotEmpty()) {
                fullItem("offline") {
                    Text(
                        t("Offline: showing saved results. Pull down to try again."),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                }
            }
            if (state.loading && state.items.isEmpty() && state.efficiencyProgress == null) {
                items(3, key = { "sk$it" }) { SkeletonCard() }
            }
            items(state.items, key = { it.id }) { item ->
                val banner = if (marks.containsKey(item.id)) item.copy(listType = marks[item.id]) else item
                val distance = here?.let { h -> if (banner.startLatitude != null && banner.startLongitude != null) Format.haversine(h.first, h.second, banner.startLatitude, banner.startLongitude) else null }
                if (compact) BannerRow(banner, onClick = { onOpen(banner.id) }, selected = banner.id == selectedId, distanceMeters = distance, modifier = Modifier.animateItem(),
                    onListType = if (auth.signedIn) { lt -> scope.launch {
                        runCatching { c.repo.setListType(banner.id, lt) }
                            .onSuccess { marks[banner.id] = if (lt == org.openbanners.app.data.ListType.NONE) null else lt.api }
                            .onFailure { snack.value = it.message }
                    } } else null)
                else BannerCard(banner, onClick = { onOpen(banner.id) }, selected = banner.id == selectedId, distanceMeters = distance, modifier = Modifier.animateItem())
            }
            if (!state.loading && state.items.isEmpty() && state.loaded) {
                fullItem("empty") {
                    if (state.error != null) EmptyState(t("Couldn't load banners"), state.error, Icons.Outlined.CloudOff, t("Retry"), onRefresh)
                    else EmptyState(emptyTitle, emptyBody ?: if (state.fetched > 0) t("The filters hide all {count} banners found.", "count" to state.fetched) else null, Icons.Outlined.SearchOff)
                }
            }
            if (state.loadingMore) {
                fullItem("more") {
                    Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                }
            }
        }
    }
}

package org.openbanners.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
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

/** Banner list with pull-to-refresh, infinite scroll, offline note and empty/error states. */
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
    emptyTitle: String = "No banners here",
    emptyBody: String? = null,
    here: Pair<Double, Double>? = null,
    header: (LazyListScope.() -> Unit)? = null,
) {
    val listState = rememberLazyListState()
    val nearEnd by remember { derivedStateOf { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index?.let { it >= listState.layoutInfo.totalItemsCount - 4 } ?: false } }
    LaunchedEffect(nearEnd, state.items.size) { if (nearEnd) onLoadMore() }
    PullToRefreshBox(isRefreshing = state.refreshing, onRefresh = onRefresh, modifier = modifier.fillMaxSize()) {
        LazyColumn(state = listState, contentPadding = contentPadding, verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxSize()) {
            header?.invoke(this)
            if (state.error != null && state.items.isNotEmpty()) {
                item(key = "offline") {
                    Text(
                        "Offline: showing saved results. Pull down to try again.",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                }
            }
            if (state.loading && state.items.isEmpty()) {
                items(3, key = { "sk$it" }) { SkeletonCard() }
            }
            items(state.items, key = { it.id }) { banner ->
                val distance = here?.let { h -> if (banner.startLatitude != null && banner.startLongitude != null) Format.haversine(h.first, h.second, banner.startLatitude, banner.startLongitude) else null }
                BannerCard(banner, onClick = { onOpen(banner.id) }, selected = banner.id == selectedId, distanceMeters = distance, modifier = Modifier.animateItem())
            }
            if (!state.loading && state.items.isEmpty() && state.loaded) {
                item(key = "empty") {
                    if (state.error != null) EmptyState("Couldn't load banners", state.error, Icons.Outlined.CloudOff, "Retry", onRefresh)
                    else EmptyState(emptyTitle, emptyBody, Icons.Outlined.SearchOff)
                }
            }
            if (state.loadingMore) {
                item(key = "more") {
                    Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                }
            }
        }
    }
}

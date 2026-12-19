package org.openbanners.app.ui.lists

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.ui.Alignment
import org.openbanners.app.ui.components.SwitchRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.outlined.Bookmarks
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.flow.MutableStateFlow
import org.openbanners.app.AppContainer
import org.openbanners.app.container
import org.openbanners.app.data.BannerQuery
import org.openbanners.app.data.BannerSort
import org.openbanners.app.data.ListType
import org.openbanners.app.i18n.t
import org.openbanners.app.i18n.tk
import org.openbanners.app.ui.AppNav
import org.openbanners.app.ui.components.BannerListDetail
import org.openbanners.app.ui.components.EmptyState
import org.openbanners.app.ui.components.FeedList
import org.openbanners.app.ui.components.PagedFeed
import org.openbanners.app.ui.components.fullItem
import org.openbanners.app.ui.together.TogetherAction

enum class ListTab(val label: String, val listType: ListType?) { TODO(tk("To do"), ListType.TODO), DONE(tk("Done"), ListType.DONE), HIDDEN(tk("Hidden"), ListType.HIDDEN), YOURS(tk("Yours"), null) }

class ListsViewModel(private val c: AppContainer) : ViewModel() {
    val feed = PagedFeed(viewModelScope, c.repo)
    val tab = MutableStateFlow(ListTab.TODO)
    val sort = MutableStateFlow(BannerSort.ADDED_DESC)
    /** Offline banners are hidden unless turned on in Filters. */
    val showOffline = MutableStateFlow(false)
    /** "Search this list": sent to Bannergress with the list (website ListsPage), so it covers the whole list, not just the loaded page. */
    val query = MutableStateFlow("")
    var here: Pair<Double, Double>? = c.settings.lastLocation

    fun load(refresh: Boolean = false) {
        if (!c.auth.state.value.signedIn) return
        val t = tab.value
        val effectiveSort = if (t == ListTab.YOURS && sort.value.listsOnly) BannerSort.CREATED_DESC else sort.value
        val agent = c.auth.state.value.agent
        if (t == ListTab.YOURS && agent == null) return
        feed.load(BannerQuery(
            listType = t.listType,
            query = query.value.ifBlank { null },
            author = if (t == ListTab.YOURS) agent else null,
            sort = effectiveSort,
            online = if (showOffline.value) null else true,
            near = if (effectiveSort.needsLocation) here else null,
            authenticate = true,
        ), refresh)
    }

    fun select(t: ListTab) { tab.value = t; load() }
    fun setSort(s: BannerSort) { sort.value = s; load() }
    fun setShowOffline(on: Boolean) { showOffline.value = on; load() }
    fun setQuery(q: String) { if (q != query.value) { query.value = q; load() } }
}

/** Website Lists: To do / Done / Hidden / Yours from your Bannergress account (plus Banner Together, see the planner of rooms). */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ListsScreen(nav: AppNav) {
    val context = LocalContext.current
    val c = context.container
    val auth by c.auth.state.collectAsStateWithLifecycle()
    val vm: ListsViewModel = viewModel { ListsViewModel(c) }
    val feed by vm.feed.state.collectAsStateWithLifecycle()
    val tab by vm.tab.collectAsStateWithLifecycle()
    val sort by vm.sort.collectAsStateWithLifecycle()
    val showOffline by vm.showOffline.collectAsStateWithLifecycle()
    var filterSheet by remember { mutableStateOf(false) }
    var sortMenu by remember { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf(vm.query.value) }
    LaunchedEffect(auth.signedIn, auth.agent) { vm.load() }
    // Website ListsPage: searches 300 ms after the last key.
    LaunchedEffect(query) {
        val q = query.trim()
        if (q.isNotEmpty()) kotlinx.coroutines.delay(org.openbanners.app.ui.search.SEARCH_DEBOUNCE_MS)
        vm.setQuery(q)
    }

    if (!auth.signedIn) {
        Scaffold(topBar = { TopAppBar(title = { Text(t("Your lists"), fontWeight = FontWeight.SemiBold) }, actions = { TogetherAction(nav) }) }) { p ->
            Box(Modifier.fillMaxSize().padding(p)) {
                EmptyState(
                    t("Sign in to see your lists"),
                    t("To do, Done and Hidden come from your Bannergress account."),
                    Icons.Outlined.Bookmarks, t("Sign in with Bannergress"), { nav.signIn() },
                )
            }
        }
        return
    }

    BannerListDetail(nav) { open, selected ->
        Scaffold(topBar = {
            // fillMaxWidth: the top bar slot doesn't stretch its content, and a scrollable tab row is only as wide as its
            // tabs, which left a see-through gap right of "Yours" with the list scrolling under it. Its own divider is
            // still only as wide as the tabs, so the divider is drawn below the row instead, across the whole width.
            Column(Modifier.fillMaxWidth()) {
                TopAppBar(title = { Text(t("Your lists"), fontWeight = FontWeight.SemiBold) }, actions = { TogetherAction(nav) })
                PrimaryScrollableTabRow(selectedTabIndex = tab.ordinal, modifier = Modifier.fillMaxWidth(), edgePadding = 8.dp, divider = {}) {
                    ListTab.entries.forEach { lt -> Tab(selected = lt == tab, onClick = { vm.select(lt) }, text = { Text(t(lt.label)) }) }
                }
                HorizontalDivider()
            }
        }) { padding ->
            val q = query.trim()
            val shown = feed
            FeedList(
                state = shown,
                onRefresh = { vm.load(refresh = true) },
                onLoadMore = { vm.feed.loadMore() },
                onOpen = open,
                selectedId = selected,
                here = vm.here,
                emptyTitle = when {
                    q.isNotEmpty() -> t("No banners on this list match your search or filter.")
                    tab == ListTab.YOURS && auth.agent == null -> t("Link your Ingress agent first")
                    tab == ListTab.YOURS -> t("You haven’t created any banners yet")
                    else -> t("Nothing on this list yet.")
                },
                emptyBody = if (tab == ListTab.YOURS && auth.agent == null) t("Verify your agent name on Bannergress to use this.") else null,
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding() + 8.dp, bottom = 24.dp),
                header = {
                    fullItem("search") {
                        OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true, placeholder = { Text(t("Search this list")) },
                            leadingIcon = { Icon(Icons.Outlined.Search, null) }, trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Outlined.Close, t("Clear")) } })
                    }
                    fullItem("filters") {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box {
                                AssistChip(onClick = { sortMenu = true }, label = { Text(t(sort.label)) }, leadingIcon = { Icon(Icons.AutoMirrored.Outlined.Sort, null) })
                                DropdownMenu(sortMenu, onDismissRequest = { sortMenu = false }) {
                                    BannerSort.entries.filter { !it.searchOnly && !it.efficiency && !(tab == ListTab.YOURS && it.listsOnly) && !(it.needsLocation && vm.here == null) }.forEach { s ->
                                        DropdownMenuItem(text = { Text(t(s.label)) }, onClick = { sortMenu = false; vm.setSort(s) },
                                            trailingIcon = { if (s == sort) Icon(Icons.Outlined.Check, null, tint = MaterialTheme.colorScheme.primary) })
                                    }
                                }
                            }
                            FilterChip(
                                selected = showOffline,
                                onClick = { filterSheet = true },
                                label = { Text(if (showOffline) t("Filters ({count})", "count" to 1) else t("Filters")) },
                                leadingIcon = { Icon(Icons.Outlined.FilterList, null, Modifier.size(18.dp)) },
                            )
                        }
                    }
                },
            )
        }
    }
    if (filterSheet) ListFilterSheet(showOffline, onShowOffline = { vm.setShowOffline(it) }, onDismiss = { filterSheet = false })
}

/** Filters for your lists: only offline banners for now (hidden by default). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ListFilterSheet(showOffline: Boolean, onShowOffline: (Boolean) -> Unit, onDismiss: () -> Unit) {
    androidx.compose.material3.ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 24.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(t("Banner Filters"), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                androidx.compose.material3.TextButton(onClick = { onShowOffline(false) }) { Text(t("Reset")) }
            }
            SwitchRow(t("Show offline banners"), null, showOffline) { onShowOffline(it) }
        }
    }
}

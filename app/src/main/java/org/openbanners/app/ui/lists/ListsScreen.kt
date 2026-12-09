package org.openbanners.app.ui.lists

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.outlined.Bookmarks
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import org.openbanners.app.ui.AppNav
import org.openbanners.app.ui.components.BannerListDetail
import org.openbanners.app.ui.components.DeviceLocation
import org.openbanners.app.ui.components.EmptyState
import org.openbanners.app.ui.components.FeedList
import org.openbanners.app.ui.components.PagedFeed
import org.openbanners.app.ui.together.TogetherAction

enum class ListTab(val label: String, val listType: ListType?) { TODO("To do", ListType.TODO), DONE("Done", ListType.DONE), HIDDEN("Hidden", ListType.HIDDEN), YOURS("Yours", null) }
enum class StatusFilter(val label: String, val online: Boolean?) { ALL("All", null), ONLINE("Online", true), OFFLINE("Offline", false) }

class ListsViewModel(private val c: AppContainer) : ViewModel() {
    val feed = PagedFeed(viewModelScope, c.repo)
    val tab = MutableStateFlow(ListTab.TODO)
    val sort = MutableStateFlow(BannerSort.ADDED_DESC)
    val status = MutableStateFlow(StatusFilter.ALL)
    var here: Pair<Double, Double>? = c.settings.lastLocation

    fun load(refresh: Boolean = false) {
        if (!c.auth.state.value.signedIn) return
        val t = tab.value
        val effectiveSort = if (t == ListTab.YOURS && sort.value.listsOnly) BannerSort.CREATED_DESC else sort.value
        val agent = c.auth.state.value.agent
        if (t == ListTab.YOURS && agent == null) return
        feed.load(BannerQuery(
            listType = t.listType,
            author = if (t == ListTab.YOURS) agent else null,
            sort = effectiveSort,
            online = status.value.online,
            near = if (effectiveSort.needsLocation) here else null,
        ), refresh)
    }

    fun select(t: ListTab) { tab.value = t; load() }
    fun setSort(s: BannerSort) { sort.value = s; load() }
    fun setStatus(s: StatusFilter) { status.value = s; load() }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ListsScreen(nav: AppNav) {
    val context = LocalContext.current
    val c = context.container
    val auth by c.auth.state.collectAsStateWithLifecycle()
    val vm: ListsViewModel = viewModel { ListsViewModel(c) }
    val feed by vm.feed.state.collectAsStateWithLifecycle()
    val tab by vm.tab.collectAsStateWithLifecycle()
    val sort by vm.sort.collectAsStateWithLifecycle()
    val status by vm.status.collectAsStateWithLifecycle()
    var sortMenu by remember { mutableStateOf(false) }
    LaunchedEffect(auth.signedIn, auth.agent) { vm.load() }

    if (!auth.signedIn) {
        Scaffold(topBar = { TopAppBar(title = { Text("Lists", fontWeight = FontWeight.SemiBold) }, actions = { TogetherAction(nav) }) }) { p ->
            Box(Modifier.fillMaxSize().padding(p)) {
                EmptyState(
                    "Your banner lists",
                    "Sign in with Bannergress to see your To do, Done and Hidden banners and the banners you made. Same account and lists as on openbanners.org and bannergress.com.",
                    Icons.Outlined.Bookmarks, "Sign in with Bannergress", { nav.signIn() },
                )
            }
        }
        return
    }

    BannerListDetail(nav) { open, selected ->
        Scaffold(topBar = {
            Column {
                TopAppBar(title = { Text("Lists", fontWeight = FontWeight.SemiBold) }, actions = { TogetherAction(nav) })
                PrimaryTabRow(selectedTabIndex = tab.ordinal) {
                    ListTab.entries.forEach { t -> Tab(selected = t == tab, onClick = { vm.select(t) }, text = { Text(t.label) }) }
                }
            }
        }) { padding ->
            FeedList(
                state = feed,
                onRefresh = { vm.load(refresh = true) },
                onLoadMore = { vm.feed.loadMore() },
                onOpen = open,
                selectedId = selected,
                here = vm.here,
                emptyTitle = when (tab) {
                    ListTab.TODO -> "Nothing to do yet"
                    ListTab.DONE -> "No banners done yet"
                    ListTab.HIDDEN -> "No hidden banners"
                    ListTab.YOURS -> if (auth.agent == null) "No verified agent name" else "No banners by ${auth.agent}"
                },
                emptyBody = if (tab == ListTab.YOURS && auth.agent == null) "Bannergress hasn't linked an agent name to this account." else "Open a banner and tap To do or Done.",
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding() + 8.dp, bottom = 24.dp),
                header = {
                    item(key = "filters") {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            StatusFilter.entries.forEach { f -> FilterChip(selected = f == status, onClick = { vm.setStatus(f) }, label = { Text(f.label) }) }
                            Box {
                                AssistChip(onClick = { sortMenu = true }, label = { Text(sort.label) }, leadingIcon = { Icon(Icons.AutoMirrored.Outlined.Sort, null) })
                                DropdownMenu(sortMenu, onDismissRequest = { sortMenu = false }) {
                                    BannerSort.entries.filter { !it.searchOnly && !(tab == ListTab.YOURS && it.listsOnly) && !(it.needsLocation && vm.here == null) }.forEach { s ->
                                        DropdownMenuItem(text = { Text(s.label) }, onClick = { sortMenu = false; vm.setSort(s) })
                                    }
                                }
                            }
                        }
                    }
                },
            )
        }
    }
}

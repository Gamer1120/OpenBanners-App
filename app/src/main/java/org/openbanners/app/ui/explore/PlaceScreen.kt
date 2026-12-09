package org.openbanners.app.ui.explore

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import org.openbanners.app.AppContainer
import org.openbanners.app.container
import org.openbanners.app.data.BannerQuery
import org.openbanners.app.data.BannerSort
import org.openbanners.app.data.Place
import org.openbanners.app.ui.AppNav
import org.openbanners.app.ui.components.BannerListDetail
import org.openbanners.app.ui.components.FeedList
import org.openbanners.app.ui.components.PagedFeed
import java.text.NumberFormat

class PlaceViewModel(private val c: AppContainer, val placeId: String) : ViewModel() {
    val feed = PagedFeed(viewModelScope, c.repo)
    val place = MutableStateFlow<Place?>(null)
    val children = MutableStateFlow<List<Place>>(emptyList())
    val sort = MutableStateFlow(BannerSort.CREATED_DESC)
    val onlineOnly = MutableStateFlow(c.settings.onlineOnly.value)

    init {
        viewModelScope.launch {
            if (placeId == ALL_COUNTRIES) {
                c.places.cached("countries")?.let { children.value = it }
                runCatching { c.places.countries() }.onSuccess { children.value = it }
                return@launch
            }
            c.places.cached("children-$placeId")?.let { children.value = it }
            runCatching { c.places.place(placeId) }.onSuccess { place.value = it }
            runCatching { c.places.children(placeId) }.onSuccess { children.value = it.filter { p -> p.id != placeId } }
        }
        reload()
    }

    fun reload(refresh: Boolean = false) {
        if (placeId == ALL_COUNTRIES) return
        feed.load(BannerQuery(placeId = placeId, sort = sort.value, online = if (onlineOnly.value) true else null), refresh)
    }

    fun setSort(s: BannerSort) { sort.value = s; reload() }
    fun setOnline(on: Boolean) { onlineOnly.value = on; c.settings.setOnlineOnly(on); reload() }
}

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun PlaceScreen(placeId: String, nav: AppNav) {
    val context = LocalContext.current
    val vm: PlaceViewModel = viewModel(key = "place:$placeId") { PlaceViewModel(context.container, placeId) }
    val feed by vm.feed.state.collectAsStateWithLifecycle()
    val place by vm.place.collectAsStateWithLifecycle()
    val children by vm.children.collectAsStateWithLifecycle()
    val sort by vm.sort.collectAsStateWithLifecycle()
    val online by vm.onlineOnly.collectAsStateWithLifecycle()
    var sortMenu by remember { mutableStateOf(false) }
    val nf = remember { NumberFormat.getIntegerInstance() }

    BannerListDetail(nav) { open, selected ->
        val scroll = TopAppBarDefaults.enterAlwaysScrollBehavior()
        Scaffold(
            modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
            topBar = {
                TopAppBar(
                    title = {
                        Text(if (placeId == ALL_COUNTRIES) "All countries" else place?.name ?: "", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    },
                    navigationIcon = { IconButton(onClick = { nav.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                    actions = {
                        if (placeId != ALL_COUNTRIES) Box {
                            IconButton(onClick = { sortMenu = true }) { Icon(Icons.AutoMirrored.Outlined.Sort, "Sort") }
                            DropdownMenu(sortMenu, onDismissRequest = { sortMenu = false }) {
                                BannerSort.entries.filter { !it.listsOnly && !it.needsLocation && !it.searchOnly }.forEach { s ->
                                    DropdownMenuItem(text = { Text(s.label) }, onClick = { sortMenu = false; vm.setSort(s) },
                                        trailingIcon = { if (s == sort) Text("✓", color = MaterialTheme.colorScheme.primary) })
                                }
                            }
                        }
                    },
                    scrollBehavior = scroll,
                )
            },
        ) { padding ->
            FeedList(
                state = feed,
                onRefresh = { vm.reload(refresh = true) },
                onLoadMore = { vm.feed.loadMore() },
                onOpen = open,
                selectedId = selected,
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding() + 4.dp, bottom = 24.dp),
                header = {
                    if (placeId == ALL_COUNTRIES) item(key = "all") {
                        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            children.forEach { p -> AssistChip(onClick = { nav.openPlace(p.id) }, label = { Text("${flag(p.shortName)} ${p.name} · ${nf.format(p.numberOfBanners)}") }) }
                        }
                    } else if (children.isNotEmpty()) item(key = "children") {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(vertical = 4.dp)) {
                            items(children, key = { it.id }) { p ->
                                AssistChip(onClick = { nav.openPlace(p.id) }, label = { Text("${flag(p.shortName).takeIf { p.type == "country" } ?: ""} ${p.name} · ${nf.format(p.numberOfBanners)}".trim()) })
                            }
                        }
                    }
                    if (placeId != ALL_COUNTRIES) item(key = "filters") {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 4.dp)) {
                            FilterChip(selected = online, onClick = { vm.setOnline(!online) }, label = { Text("Online only") })
                            AssistChip(onClick = { sortMenu = true }, label = { Text(sort.label) })
                            place?.let { Text("${nf.format(it.numberOfBanners)} banners", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 14.dp)) }
                        }
                    }
                },
            )
        }
    }
}

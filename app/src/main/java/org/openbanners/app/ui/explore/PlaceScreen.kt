package org.openbanners.app.ui.explore

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.outlined.Search
import androidx.compose.runtime.remember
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
import org.openbanners.app.data.BannerLinks
import org.openbanners.app.data.BannerQuery
import org.openbanners.app.data.BannerSort
import org.openbanners.app.data.Place
import org.openbanners.app.i18n.t
import org.openbanners.app.i18n.tn
import org.openbanners.app.ui.AppNav
import org.openbanners.app.ui.components.BannerListDetail
import org.openbanners.app.ui.components.BrowseFeed
import org.openbanners.app.ui.components.FeedList
import org.openbanners.app.ui.components.ListControls
import org.openbanners.app.ui.components.fullItem
import java.text.NumberFormat

class PlaceViewModel(private val c: AppContainer, val placeId: String) : ViewModel() {
    val browse = BrowseFeed(viewModelScope, c, BannerSort.CREATED_DESC) { if (placeId == ALL_COUNTRIES) null else BannerQuery(placeId = placeId) }
    val place = MutableStateFlow<Place?>(null)
    val children = MutableStateFlow<List<Place>>(emptyList())

    init {
        viewModelScope.launch {
            if (placeId == ALL_COUNTRIES) {
                c.places.cached("countries")?.let { children.value = it }
                runCatching { c.places.countries() }.onSuccess { children.value = it }
                return@launch
            }
            c.places.cached("children-$placeId")?.let { children.value = it }
            runCatching { c.places.place(placeId) }.onSuccess {
                place.value = it
                // The website remembers the city you browse last for its start page.
                if (it?.type == "locality") c.settings.setCity(it)
            }
            runCatching { c.places.children(placeId) }.onSuccess { children.value = it.filter { p -> p.id != placeId } }
        }
        browse.reload()
    }
}

/** Sort options of a place (Efficiency except for the biggest countries) and of a search / agent. */
fun browseSorts(placeId: String? = null, search: Boolean = false): List<BannerSort> = buildList {
    if (search) add(BannerSort.RELEVANCE)
    addAll(listOf(BannerSort.CREATED_DESC, BannerSort.CREATED_ASC, BannerSort.TITLE_ASC, BannerSort.TITLE_DESC, BannerSort.LENGTH_ASC, BannerSort.LENGTH_DESC, BannerSort.MISSIONS_DESC, BannerSort.MISSIONS_ASC))
    if (search || (placeId != null && placeId !in BannerSort.EFFICIENCY_EXCLUDED_PLACES)) { add(BannerSort.EFFICIENCY_DESC); add(BannerSort.EFFICIENCY_ASC) }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PlaceScreen(placeId: String, nav: AppNav) {
    val context = LocalContext.current
    val c = context.container
    val vm: PlaceViewModel = viewModel(key = "place:$placeId") { PlaceViewModel(c, placeId) }
    val feed by vm.browse.feed.state.collectAsStateWithLifecycle()
    val sort by vm.browse.sort.collectAsStateWithLifecycle()
    val place by vm.place.collectAsStateWithLifecycle()
    val children by vm.children.collectAsStateWithLifecycle()
    val filters by c.settings.filters.collectAsStateWithLifecycle()
    val viewMode by c.settings.viewMode.collectAsStateWithLifecycle()
    val auth by c.auth.state.collectAsStateWithLifecycle()
    val nf = remember { NumberFormat.getIntegerInstance() }
    var placeFilter by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf("") }
    val shownChildren = children.filter { placeFilter.isBlank() || it.name.contains(placeFilter.trim(), ignoreCase = true) }

    BannerListDetail(nav) { open, selected ->
        val scroll = TopAppBarDefaults.enterAlwaysScrollBehavior()
        Scaffold(
            modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
            topBar = {
                TopAppBar(
                    title = { Text(if (placeId == ALL_COUNTRIES) t("All countries") else place?.name ?: "", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    navigationIcon = { IconButton(onClick = { nav.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, t("Back")) } },
                    actions = {
                        if (placeId != ALL_COUNTRIES) IconButton(onClick = { nav.share(place?.name ?: placeId, BannerLinks.SITE + "/browse/" + BannerLinks.encodeSegment(placeId)) }) { Icon(Icons.Outlined.Share, t("Share")) }
                    },
                    scrollBehavior = scroll,
                )
            },
        ) { padding ->
            FeedList(
                state = feed,
                onRefresh = { vm.browse.reload(refresh = true) },
                onLoadMore = { vm.browse.feed.loadMore() },
                onOpen = open,
                selectedId = selected,
                viewMode = viewMode,
                emptyTitle = t("No banners found."),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding() + 4.dp, bottom = 24.dp),
                header = {
                    if (placeId == ALL_COUNTRIES || children.size > 12) fullItem("placeFilter") {
                        androidx.compose.material3.OutlinedTextField(placeFilter, { placeFilter = it }, Modifier.fillMaxWidth(), singleLine = true,
                            placeholder = { Text(if (placeId == ALL_COUNTRIES) t("Find a country") else t("Find a place")) },
                            leadingIcon = { Icon(androidx.compose.material.icons.Icons.Outlined.Search, null) })
                    }
                    if (placeId == ALL_COUNTRIES) fullItem("all") {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (shownChildren.isEmpty() && placeFilter.isNotBlank()) Text(t("No countries match “{filter}”.", "filter" to placeFilter))
                            shownChildren.forEach { p -> AssistChip(onClick = { nav.openPlace(p.id) }, label = { Text("${flag(p.shortName)} ${p.name} · ${nf.format(p.numberOfBanners)}") }) }
                        }
                    } else if (children.isNotEmpty()) fullItem("children") {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(vertical = 4.dp)) {
                            items(shownChildren, key = { it.id }) { p ->
                                AssistChip(onClick = { nav.openPlace(p.id) }, label = { Text("${flag(p.shortName).takeIf { p.type == "country" } ?: ""} ${p.name} · ${nf.format(p.numberOfBanners)}".trim()) })
                            }
                        }
                    }
                    if (placeId != ALL_COUNTRIES) fullItem("filters") {
                        ListControls(
                            sort = sort, sorts = browseSorts(placeId), onSort = vm.browse::setSort,
                            filters = filters, onFilters = vm.browse::setFilters, signedIn = auth.signedIn,
                            viewMode = viewMode, onViewMode = { c.settings.setViewMode(it) },
                            modifier = Modifier.padding(bottom = 4.dp),
                            trailing = {
                                place?.let { Text(tn("{count} banner", "{count} banners", it.numberOfBanners, "count" to nf.format(it.numberOfBanners)), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 14.dp)) }
                            },
                        )
                    }
                },
            )
        }
    }
}

class AgentViewModel(c: AppContainer, val agent: String) : ViewModel() {
    val browse = BrowseFeed(viewModelScope, c, BannerSort.CREATED_DESC) { BannerQuery(author = agent) }
    init { browse.reload() }
}

/** /agent/:agentName: the banners an agent made. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AgentScreen(agent: String, nav: AppNav) {
    val context = LocalContext.current
    val c = context.container
    val vm: AgentViewModel = viewModel(key = "agent:$agent") { AgentViewModel(c, agent) }
    val feed by vm.browse.feed.state.collectAsStateWithLifecycle()
    val sort by vm.browse.sort.collectAsStateWithLifecycle()
    val filters by c.settings.filters.collectAsStateWithLifecycle()
    val viewMode by c.settings.viewMode.collectAsStateWithLifecycle()
    val auth by c.auth.state.collectAsStateWithLifecycle()
    BannerListDetail(nav) { open, selected ->
        val scroll = TopAppBarDefaults.enterAlwaysScrollBehavior()
        Scaffold(
            modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
            topBar = {
                TopAppBar(
                    title = { Text(t("Agent: {agent}", "agent" to agent), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    navigationIcon = { IconButton(onClick = { nav.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, t("Back")) } },
                    actions = { IconButton(onClick = { nav.share(agent, BannerLinks.SITE + "/agent/" + BannerLinks.encodeSegment(agent)) }) { Icon(Icons.Outlined.Share, t("Share")) } },
                    scrollBehavior = scroll,
                )
            },
        ) { padding ->
            FeedList(
                state = feed,
                onRefresh = { vm.browse.reload(refresh = true) },
                onLoadMore = { vm.browse.feed.loadMore() },
                onOpen = open, selectedId = selected, viewMode = viewMode,
                emptyTitle = t("No banners found."),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding() + 4.dp, bottom = 24.dp),
                header = {
                    fullItem("about") { Text(t("Banners created by {agent}.", "agent" to agent), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    fullItem("filters") {
                        ListControls(
                            sort = sort, sorts = browseSorts(search = false), onSort = vm.browse::setSort,
                            filters = filters, onFilters = vm.browse::setFilters, signedIn = auth.signedIn,
                            viewMode = viewMode, onViewMode = { c.settings.setViewMode(it) },
                        )
                    }
                },
            )
        }
    }
}

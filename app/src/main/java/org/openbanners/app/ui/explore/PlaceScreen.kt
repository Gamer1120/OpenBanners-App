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
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.outlined.LocationCity
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import org.openbanners.app.data.ancestors
import org.openbanners.app.data.crumbLabels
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
    val browse = BrowseFeed(viewModelScope, c, BannerSort.CREATED_DESC) { if (placeId == ALL_COUNTRIES) BannerQuery() else BannerQuery(placeId = placeId) }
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
            // With its parents, so the breadcrumb can offer every higher level.
            runCatching { c.places.withParents(placeId) }.onSuccess {
                place.value = it
                // The website remembers the city you browse last for its start page.
                if (it?.type == "locality") c.settings.setCity(it)
            }
            runCatching { c.places.children(placeId) }.onSuccess { children.value = it.filter { p -> p.id != placeId } }
        }
        browse.reload()
    }
}

/** Sort options of a place and of a search / agent (Efficiency: places and searches). */
fun browseSorts(placeId: String? = null, search: Boolean = false): List<BannerSort> = buildList {
    if (search) add(BannerSort.RELEVANCE)
    addAll(listOf(BannerSort.CREATED_DESC, BannerSort.CREATED_ASC, BannerSort.TITLE_ASC, BannerSort.TITLE_DESC, BannerSort.LENGTH_ASC, BannerSort.LENGTH_DESC, BannerSort.MISSIONS_DESC, BannerSort.MISSIONS_ASC))
    if (search || placeId != null) { add(BannerSort.EFFICIENCY_DESC); add(BannerSort.EFFICIENCY_ASC) }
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
    val auth by c.auth.state.collectAsStateWithLifecycle()
    val nf = remember { NumberFormat.getIntegerInstance() }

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
                emptyTitle = t("No banners found."),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding() + 4.dp, bottom = 24.dp),
                header = {
                    if (placeId != ALL_COUNTRIES) fullItem("crumbs") { PlaceCrumbs(place, nav, Modifier.padding(bottom = 4.dp)) }
                    // Website BrowsingPage: "123,180 banners in 159 countries" / "N banners · address" under the title.
                    fullItem("summary") {
                        val text = if (placeId == ALL_COUNTRIES) {
                            if (children.isEmpty()) "" else tn("{banners} banners in {count} country", "{banners} banners in {count} countries", children.size,
                                "banners" to nf.format(children.sumOf { it.numberOfBanners.toLong() }))
                        } else place?.let { p ->
                            tn("{count} banner", "{count} banners", p.numberOfBanners, "count" to nf.format(p.numberOfBanners)) +
                                (p.formattedAddress?.takeIf { it.isNotBlank() && it != p.name }?.let { " · $it" } ?: "")
                        } ?: ""
                        if (text.isNotEmpty()) Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 12.dp))
                    }
                    if (children.isNotEmpty()) fullItem("cloud") {
                        PlaceCloud(
                            places = children,
                            countries = placeId == ALL_COUNTRIES,
                            heading = when { placeId == ALL_COUNTRIES -> t("Countries"); place?.type == "country" -> t("Regions and cities"); else -> t("Places") },
                            onOpen = { nav.openPlace(it.id) },
                            modifier = Modifier.padding(bottom = 16.dp),
                        )
                    }
                    fullItem("filters") {
                        ListControls(
                            sort = sort, sorts = browseSorts(placeId), onSort = vm.browse::setSort,
                            filters = filters, onFilters = vm.browse::setFilters, signedIn = auth.signedIn,
                           
                            modifier = Modifier.padding(bottom = 4.dp),
                        )
                    }
                },
            )
        }
    }
}

/** Kind shown after a place name when two levels share it (website BrowsingPage PLACE_KIND_LABELS). */
@Composable
private fun placeKind(p: Place): String? = when (p.type) {
    "country" -> t("Country")
    "administrative_area_level_1" -> t("Province")
    "administrative_area_level_2" -> t("Municipality")
    "locality" -> t("City")
    else -> null
}

/**
 * All countries › country › province › … › this place (website BrowsingPage "crumbs scope"): every higher level is
 * one tap away, whichever way the place was opened (banner page, search, Explore, links).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlaceCrumbs(place: Place?, nav: AppNav, modifier: Modifier = Modifier) {
    val trail = place?.ancestors().orEmpty()
    val kinds = (trail + listOfNotNull(place)).associate { it.id to placeKind(it) }
    val labels = crumbLabels(trail, place) { kinds[it.id] }
    val link = MaterialTheme.colorScheme.primary
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    @Composable fun sep() = Text("›", color = muted, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 2.dp, vertical = 8.dp))
    @Composable fun crumb(label: String, onClick: () -> Unit) = Text(
        label, color = link, style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable(onClick = onClick).padding(horizontal = 4.dp, vertical = 8.dp),
    )
    FlowRow(modifier.semantics { contentDescription = t("Scope") }) {
        crumb(t("All countries")) { nav.openPlace(ALL_COUNTRIES) }
        trail.forEachIndexed { i, p -> sep(); crumb(labels[i]) { nav.openPlace(p.id) } }
        if (place != null) {
            sep()
            Text(labels.last(), color = muted, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp))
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
                onOpen = open, selectedId = selected,
                emptyTitle = t("No banners found."),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding() + 4.dp, bottom = 24.dp),
                header = {
                    fullItem("about") { Text(t("Banners created by {agent}.", "agent" to agent), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    fullItem("filters") {
                        ListControls(
                            sort = sort, sorts = browseSorts(search = false), onSort = vm.browse::setSort,
                            filters = filters, onFilters = vm.browse::setFilters, signedIn = auth.signedIn,
                           
                        )
                    }
                },
            )
        }
    }
}

/**
 * Website PlaceCloud: heading with the count, a filter field when there are more than 8 places, the places as chips
 * (biggest first) folded to 5 rows with a fade, and "Show all N" / "Show fewer".
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlaceCloud(places: List<Place>, countries: Boolean, heading: String, onOpen: (Place) -> Unit, modifier: Modifier = Modifier) {
    val nf = remember { NumberFormat.getIntegerInstance() }
    var filter by androidx.compose.runtime.saveable.rememberSaveable(places.size) { androidx.compose.runtime.mutableStateOf("") }
    var expanded by androidx.compose.runtime.saveable.rememberSaveable(places.size) { androidx.compose.runtime.mutableStateOf(false) }
    var overflows by remember { androidx.compose.runtime.mutableStateOf(false) }
    val sorted = remember(places) { places.sortedByDescending { it.numberOfBanners } }
    val needle = filter.trim()
    val shown = if (needle.isEmpty()) sorted else sorted.filter { p ->
        listOfNotNull(p.formattedAddress, p.name, p.shortName).joinToString(" ").contains(needle, ignoreCase = true)
    }
    val folded = needle.isEmpty() && !expanded
    val density = androidx.compose.ui.platform.LocalDensity.current
    val capPx = with(density) { (5 * 32 + 4 * 8).dp.roundToPx() }
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text(heading, style = MaterialTheme.typography.titleMedium)
            Text(" " + places.size, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        }
        if (places.size > 8) {
            androidx.compose.material3.OutlinedTextField(
                filter, { filter = it }, Modifier.fillMaxWidth().padding(bottom = 12.dp), singleLine = true,
                placeholder = { Text(if (countries) t("Find a country") else t("Find a place")) },
                leadingIcon = { Icon(Icons.Outlined.Search, null) },
                shape = androidx.compose.foundation.shape.RoundedCornerShape(24.dp),
            )
        }
        Box {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .clipToBounds()
                    .layout { measurable, constraints ->
                        // Measure every row, show at most 5 while folded.
                        val p = measurable.measure(constraints.copy(maxHeight = androidx.compose.ui.unit.Constraints.Infinity))
                        val over = p.height > capPx
                        if (folded && over != overflows) overflows = over
                        val h = if (folded) minOf(p.height, capPx) else p.height
                        layout(p.width, h) { p.place(0, 0) }
                    },
            ) {
                shown.forEach { p -> PlaceChip(p, countries, nf, onOpen) }
            }
            if (folded && overflows) Box(
                Modifier.matchParentSize().background(
                    androidx.compose.ui.graphics.Brush.verticalGradient(
                        0f to Color.Transparent, 0.8f to Color.Transparent, 1f to MaterialTheme.colorScheme.surface,
                    ),
                ),
            )
        }
        if (needle.isNotEmpty() && shown.isEmpty()) {
            Text(if (countries) t("No countries match “{filter}”.", "filter" to needle) else t("No places match “{filter}”.", "filter" to needle),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (needle.isEmpty() && (expanded || overflows)) {
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.Center) {
                TextButton(onClick = { expanded = !expanded }) {
                    Text(when {
                        expanded -> t("Show fewer")
                        countries -> tn("Show all {count} country", "Show all {count} countries", sorted.size)
                        else -> tn("Show all {count} place", "Show all {count} places", sorted.size)
                    })
                }
            }
        }
    }
}

/** A place chip: flag (countries), city or pin icon, [label] and banner count. Also Search's Places (label = shortName, like the website). */
@Composable
internal fun PlaceChip(p: Place, countries: Boolean, nf: NumberFormat, onOpen: (Place) -> Unit, label: String = p.name) {
    Surface(
        onClick = { onOpen(p) },
        shape = androidx.compose.foundation.shape.RoundedCornerShape(8.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        color = Color.Transparent,
        modifier = Modifier.height(32.dp).semantics(mergeDescendants = true) {},
    ) {
        Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            val f = if (countries || p.type == "country") flag(p.shortName) else ""
            when {
                f.isNotEmpty() -> Text(f)
                p.type == "locality" -> Icon(Icons.Outlined.LocationCity, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                else -> Icon(Icons.Outlined.Place, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1)
            Text(nf.format(p.numberOfBanners), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

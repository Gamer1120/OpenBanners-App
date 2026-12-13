package org.openbanners.app.ui.explore

import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.outlined.LocationCity
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material3.Surface
import org.openbanners.app.i18n.tn
import org.openbanners.app.data.BannerSummary
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.openbanners.app.AppContainer
import org.openbanners.app.container
import org.openbanners.app.data.BannerQuery
import org.openbanners.app.data.BannerSort
import org.openbanners.app.data.Place
import org.openbanners.app.i18n.t
import org.openbanners.app.ui.AppNav
import org.openbanners.app.ui.components.BannerListDetail
import org.openbanners.app.ui.components.BannerPicture
import org.openbanners.app.ui.components.BrowseFeed
import org.openbanners.app.ui.components.DeviceLocation
import org.openbanners.app.ui.components.FeedList
import org.openbanners.app.ui.components.ListControls
import org.openbanners.app.ui.components.fullItem
import java.text.NumberFormat

/** Centre of a place's boundary (the website's "Around {city}, your last city"). */
fun Place.center(): Pair<Double, Double>? {
    val a = boundaryMinLatitude ?: return null
    val b = boundaryMaxLatitude ?: return null
    val c = boundaryMinLongitude ?: return null
    val d = boundaryMaxLongitude ?: return null
    return (a + b) / 2 to (c + d) / 2
}

class ExploreViewModel(private val c: AppContainer) : ViewModel() {
    val location = MutableStateFlow(c.settings.lastLocation)
    val locating = MutableStateFlow(false)
    /** Your country / province / city for the buttons on top (website start page). */
    val places = MutableStateFlow<org.openbanners.app.data.PlaceChain?>(null)
    private var placesFor: Any? = null
    val recent = c.repo.recent(15).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    /** Where "near" is measured from: your location, else the city you browsed last. */
    private fun origin(): Pair<Double, Double>? = location.value ?: c.settings.city.value?.center()
    val near = BrowseFeed(viewModelScope, c, BannerSort.CLOSEST, pageSize = 20) { origin()?.let { BannerQuery(near = it) } }

    init {
        near.reload()
    }

    /** With a location: from the nearest banners' start places; without: the city you browsed last. */
    fun loadPlaces(nearest: List<BannerSummary>) {
        val here = location.value
        val city = c.settings.city.value
        val key: Any = here ?: city?.id ?: return
        if (key == placesFor || (here != null && nearest.isEmpty())) return
        placesFor = key
        viewModelScope.launch {
            places.value = runCatching {
                if (here != null) c.places.chainAt(here.first, here.second, nearest.map { it.startPlaceId })
                else c.places.withParents(city!!.id)?.let { org.openbanners.app.data.PlaceChain.of(it) }
            }.getOrNull() ?: org.openbanners.app.data.PlaceChain.EMPTY
        }
    }

    fun locate(context: android.content.Context) = viewModelScope.launch {
        locating.value = true
        val here = DeviceLocation.current(context)
        locating.value = false
        if (here != null) {
            c.settings.lastLocation = here
            location.value = here
            near.reload(refresh = true)
        }
    }

    fun refresh(context: android.content.Context) {
        if (DeviceLocation.granted(context)) locate(context) else near.reload(refresh = true)
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ExploreScreen(nav: AppNav) {
    val context = LocalContext.current
    val c = context.container
    val vm: ExploreViewModel = viewModel { ExploreViewModel(c) }
    val feed by vm.near.feed.state.collectAsStateWithLifecycle()
    val here by vm.location.collectAsStateWithLifecycle()
    val locating by vm.locating.collectAsStateWithLifecycle()
    val places by vm.places.collectAsStateWithLifecycle()
    val recent by vm.recent.collectAsStateWithLifecycle()
    val city by c.settings.city.collectAsStateWithLifecycle()
    val introDismissed by c.settings.introDismissed.collectAsStateWithLifecycle()
    val filters by c.settings.filters.collectAsStateWithLifecycle()
    val auth by c.auth.state.collectAsStateWithLifecycle()
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        if (result.values.any { it }) vm.locate(context)
    }
    LaunchedEffect(Unit) { if (DeviceLocation.granted(context)) vm.locate(context) }
    LaunchedEffect(here, city, feed.items.isNotEmpty()) { vm.loadPlaces(feed.items.take(5)) }

    BannerListDetail(nav) { open, selected ->
        val scroll = TopAppBarDefaults.enterAlwaysScrollBehavior()
        Scaffold(
            modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
            topBar = { TopAppBar(title = { Text("OpenBanners", fontWeight = FontWeight.SemiBold) }, scrollBehavior = scroll) },
        ) { padding ->
            FeedList(
                state = feed,
                onRefresh = { vm.refresh(context) },
                onLoadMore = { vm.near.feed.loadMore() },
                onOpen = open,
                selectedId = selected,
                here = here ?: city?.center(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding() + 4.dp, bottom = 24.dp),
                emptyTitle = if (here == null && city == null) t("Banners near you") else t("No banners found near you."),
                header = {
                    if (!introDismissed) fullItem("intro") {
                        Card(shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                            Row(Modifier.padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 4.dp)) {
                                Column(Modifier.weight(1f)) {
                                    Text(t("New to OpenBanners?"), style = MaterialTheme.typography.titleMedium)
                                    Text(t("Find, plan and walk Ingress mission banners, using the banner data from Bannergress. Sign in with your Bannergress account to keep your To do and Done lists."), style = MaterialTheme.typography.bodyMedium)
                                    var overlayDownload by remember { mutableStateOf(false) }
                                    if (overlayDownload) org.openbanners.app.ui.detail.OverlayDownloadDialog(onOpen = { nav.openExternal(it) }, onDismiss = { overlayDownload = false })
                                    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        TextButton(onClick = { nav.openTab(org.openbanners.app.ui.Tab.MAP) }) { Text(t("Banner map")) }
                                        TextButton(onClick = { nav.open("planner") }) { Text(t("Mission Day planner")) }
                                        TextButton(onClick = { overlayDownload = true }) { Text(t("Overlay app for Android")) }
                                    }
                                }
                                IconButton(onClick = { c.settings.dismissIntro() }) { Icon(Icons.Outlined.Close, t("Close")) }
                            }
                        }
                    }
                    // Website start page "Where to look": all countries, then your country / province / city.
                    fullItem("places") { WhereToLook(places, hasOrigin = here != null || city != null, nav = nav) }
                    if (recent.isNotEmpty()) {
                        fullItem("recentTitle") { SectionTitle(t("Recently viewed")) }
                        fullItem("recent") {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                items(recent, key = { it.id }) { b ->
                                    // Compact, so the banners near you start right below (one picture row, one title line).
                                    Card(onClick = { open(b.id) }, modifier = Modifier.width(132.dp), shape = RoundedCornerShape(14.dp),
                                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                                        Column(Modifier.padding(6.dp)) {
                                            BannerPicture(b, maxRowsShown = 1)
                                            Text(b.title ?: b.id, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp, start = 2.dp, end = 2.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }
                    fullItem("nearTitle") {
                        Column {
                            SectionTitle(if (here != null) t("Near you") else t("Banners"))
                            Text(
                                when {
                                    here != null -> t("The closest start points.")
                                    city != null -> t("Around {city}, your last city.", "city" to (city?.longName ?: city?.name ?: ""))
                                    locating -> t("Finding your location…")
                                    else -> t("Share your location to see the banners closest to you.")
                                }, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (here == null) {
                        fullItem("locate") {
                            Card(shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                                Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Outlined.MyLocation, null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                                    Spacer(Modifier.width(12.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(if (locating) t("Finding you…") else t("Use my location"), color = MaterialTheme.colorScheme.onPrimaryContainer, style = MaterialTheme.typography.titleSmall)
                                        Text(t("Show the banners closest to you"), color = MaterialTheme.colorScheme.onPrimaryContainer, style = MaterialTheme.typography.bodySmall)
                                    }
                                    FilledTonalButton(onClick = {
                                        if (DeviceLocation.granted(context)) vm.locate(context) else permission.launch(DeviceLocation.permissions)
                                    }, enabled = !locating) { Text(t("Use my location")) }
                                }
                            }
                        }
                    }
                    if (here != null || city != null) fullItem("controls") {
                        ListControls(
                            sort = BannerSort.CLOSEST, sorts = listOf(BannerSort.CLOSEST), onSort = {},
                            filters = filters, onFilters = vm.near::setFilters, signedIn = auth.signedIn,
                           
                        )
                    }
                },
            )
        }
    }
}

const val ALL_COUNTRIES = "_countries"

/** All countries plus your country / province / city as tiles, two per row (website start-acts PlaceButtons). */
@Composable
private fun WhereToLook(places: org.openbanners.app.data.PlaceChain?, hasOrigin: Boolean, nav: AppNav) {
    val nf = NumberFormat.getIntegerInstance()
    data class Tile(val title: String, val sub: String, val lead: String?, val icon: androidx.compose.ui.graphics.vector.ImageVector, val onClick: () -> Unit)
    val tiles = buildList {
        add(Tile(t("All countries"), t("Every banner, by country"), null, Icons.Outlined.Public) { nav.openPlace(ALL_COUNTRIES) })
        places?.let { p ->
            fun sub(kind: String, place: Place) = t(kind) + (if (place.numberOfBanners > 0) " · " + tn("{count} banner", "{count} banners", place.numberOfBanners, "count" to nf.format(place.numberOfBanners)) else "")
            p.country?.let { add(Tile(it.name, sub("Country", it), flag(it.shortName).ifEmpty { null }, Icons.Outlined.Public) { nav.openPlace(it.id) }) }
            p.region?.let { add(Tile(it.name, sub("Province", it), null, Icons.Outlined.Place) { nav.openPlace(it.id) }) }
            p.city?.let { add(Tile(it.name, sub("City", it), null, Icons.Outlined.LocationCity) { nav.openPlace(it.id) }) }
        }
    }
    val loading = places == null && hasOrigin
    Column(Modifier.padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        (tiles.map<Tile, Tile?> { it } + List(if (loading) 3 else 0) { null }).chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                row.forEach { tile ->
                    if (tile == null) Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.weight(1f).height(64.dp)) {}
                    else Surface(onClick = tile.onClick, shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.weight(1f).fillMaxHeight()) {
                        Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (tile.lead != null) Text(tile.lead, style = MaterialTheme.typography.titleLarge)
                            else Icon(tile.icon, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(tile.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text(tile.sub, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 12.dp, bottom = 2.dp))
}

/** Country flag emoji from a two-letter code (Bannergress' shortName for countries). */
fun flag(code: String?): String {
    if (code == null || code.length != 2 || !code.all { it in 'A'..'Z' }) return ""
    return String(Character.toChars(0x1F1E6 + (code[0] - 'A'))) + String(Character.toChars(0x1F1E6 + (code[1] - 'A')))
}

package org.openbanners.app.ui.explore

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
import androidx.compose.material3.AssistChip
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
    val countries = MutableStateFlow<List<Place>>(emptyList())
    val recent = c.repo.recent(15).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    /** Where "near" is measured from: your location, else the city you browsed last. */
    private fun origin(): Pair<Double, Double>? = location.value ?: c.settings.city.value?.center()
    val near = BrowseFeed(viewModelScope, c, BannerSort.CLOSEST, pageSize = 20) { origin()?.let { BannerQuery(near = it) } }

    init {
        viewModelScope.launch {
            c.places.cached("countries")?.let { countries.value = it }
            runCatching { c.places.countries() }.onSuccess { countries.value = it }
        }
        near.reload()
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
        viewModelScope.launch { runCatching { c.places.countries() }.onSuccess { countries.value = it } }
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
    val countries by vm.countries.collectAsStateWithLifecycle()
    val recent by vm.recent.collectAsStateWithLifecycle()
    val city by c.settings.city.collectAsStateWithLifecycle()
    val introDismissed by c.settings.introDismissed.collectAsStateWithLifecycle()
    val filters by c.settings.filters.collectAsStateWithLifecycle()
    val viewMode by c.settings.viewMode.collectAsStateWithLifecycle()
    val auth by c.auth.state.collectAsStateWithLifecycle()
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        if (result.values.any { it }) vm.locate(context)
    }
    LaunchedEffect(Unit) { if (DeviceLocation.granted(context)) vm.locate(context) }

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
                viewMode = viewMode,
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding() + 4.dp, bottom = 24.dp),
                emptyTitle = if (here == null && city == null) t("Banners near you") else t("No banners found near you."),
                header = {
                    if (!introDismissed) fullItem("intro") {
                        Card(shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                            Row(Modifier.padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 4.dp)) {
                                Column(Modifier.weight(1f)) {
                                    Text(t("New to OpenBanners?"), style = MaterialTheme.typography.titleMedium)
                                    Text(t("Find, plan and walk Ingress mission banners, using the banner data from Bannergress. Sign in with your Bannergress account to keep your To do and Done lists."), style = MaterialTheme.typography.bodyMedium)
                                    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        TextButton(onClick = { nav.openTab(org.openbanners.app.ui.Tab.MAP) }) { Text(t("Banner map")) }
                                        TextButton(onClick = { nav.open("planner") }) { Text(t("Mission Day planner")) }
                                        TextButton(onClick = { nav.openExternal("https://play.google.com/store/apps/details?id=org.openbanners.overlay") }) { Text(t("Overlay app for Android")) }
                                    }
                                }
                                IconButton(onClick = { c.settings.dismissIntro() }) { Icon(Icons.Outlined.Close, t("Close")) }
                            }
                        }
                    }
                    if (recent.isNotEmpty()) {
                        fullItem("recentTitle") { SectionTitle(t("Recently viewed")) }
                        fullItem("recent") {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                items(recent, key = { it.id }) { b ->
                                    Card(onClick = { open(b.id) }, modifier = Modifier.width(180.dp), shape = RoundedCornerShape(16.dp),
                                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                                        Column(Modifier.padding(8.dp)) {
                                            BannerPicture(b, maxRowsShown = 2)
                                            Text(b.title ?: b.id, style = MaterialTheme.typography.labelLarge, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }
                    fullItem("countriesTitle") { SectionTitle(t("Countries")) }
                    fullItem("countries") {
                        val nf = NumberFormat.getIntegerInstance()
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (countries.isNotEmpty()) item(key = "all") {
                                AssistChip(onClick = { nav.openPlace(ALL_COUNTRIES) }, label = { Text(t("All countries")) }, leadingIcon = { Icon(Icons.Outlined.Public, null) })
                            }
                            items(countries.take(30), key = { it.id }) { p ->
                                AssistChip(onClick = { nav.openPlace(p.id) }, label = { Text("${flag(p.shortName)} ${p.name} · ${nf.format(p.numberOfBanners)}") })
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
                            viewMode = viewMode, onViewMode = { c.settings.setViewMode(it) },
                        )
                    }
                },
            )
        }
    }
}

const val ALL_COUNTRIES = "_countries"

@Composable
fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 12.dp, bottom = 2.dp))
}

/** Country flag emoji from a two-letter code (Bannergress' shortName for countries). */
fun flag(code: String?): String {
    if (code == null || code.length != 2 || !code.all { it in 'A'..'Z' }) return ""
    return String(Character.toChars(0x1F1E6 + (code[0] - 'A'))) + String(Character.toChars(0x1F1E6 + (code[1] - 'A')))
}

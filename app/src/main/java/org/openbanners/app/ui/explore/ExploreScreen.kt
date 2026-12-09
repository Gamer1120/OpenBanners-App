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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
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
import org.openbanners.app.ui.AppNav
import org.openbanners.app.ui.components.BannerListDetail
import org.openbanners.app.ui.components.BannerPicture
import org.openbanners.app.ui.components.DeviceLocation
import org.openbanners.app.ui.components.FeedList
import org.openbanners.app.ui.components.PagedFeed
import java.text.NumberFormat

class ExploreViewModel(private val c: AppContainer) : ViewModel() {
    val near = PagedFeed(viewModelScope, c.repo, pageSize = 20)
    val location = MutableStateFlow(c.settings.lastLocation)
    val locating = MutableStateFlow(false)
    val countries = MutableStateFlow<List<Place>>(emptyList())
    val recent = c.repo.recent(15).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    init {
        viewModelScope.launch {
            c.places.cached("countries")?.let { countries.value = it }
            runCatching { c.places.countries() }.onSuccess { countries.value = it }
        }
        location.value?.let { loadNear(it) }
    }

    fun locate(context: android.content.Context) = viewModelScope.launch {
        locating.value = true
        val here = DeviceLocation.current(context)
        locating.value = false
        if (here != null) {
            c.settings.lastLocation = here
            location.value = here
            loadNear(here, refresh = true)
        }
    }

    private fun loadNear(here: Pair<Double, Double>, refresh: Boolean = false) =
        near.load(BannerQuery(sort = BannerSort.CLOSEST, near = here, online = true), refresh)

    fun refresh(context: android.content.Context) {
        if (DeviceLocation.granted(context)) locate(context) else near.refresh()
        viewModelScope.launch { runCatching { c.places.countries() }.onSuccess { countries.value = it } }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ExploreScreen(nav: AppNav) {
    val context = LocalContext.current
    val vm: ExploreViewModel = viewModel { ExploreViewModel(context.container) }
    val feed by vm.near.state.collectAsStateWithLifecycle()
    val here by vm.location.collectAsStateWithLifecycle()
    val locating by vm.locating.collectAsStateWithLifecycle()
    val countries by vm.countries.collectAsStateWithLifecycle()
    val recent by vm.recent.collectAsStateWithLifecycle()
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        if (result.values.any { it }) vm.locate(context)
    }
    LaunchedEffect(Unit) { if (DeviceLocation.granted(context)) vm.locate(context) }

    BannerListDetail(nav) { open, selected ->
        val scroll = TopAppBarDefaults.enterAlwaysScrollBehavior()
        Scaffold(
            modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
            topBar = {
                TopAppBar(title = { Text("OpenBanners", fontWeight = FontWeight.SemiBold) }, scrollBehavior = scroll)
            },
        ) { padding ->
            FeedList(
                state = feed,
                onRefresh = { vm.refresh(context) },
                onLoadMore = { vm.near.loadMore() },
                onOpen = open,
                selectedId = selected,
                here = here,
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding() + 4.dp, bottom = 24.dp),
                emptyTitle = if (here == null) "Banners near you" else "No banners found near you",
                emptyBody = null,
                header = {
                    if (recent.isNotEmpty()) {
                        item(key = "recentTitle") { SectionTitle("Recently viewed") }
                        item(key = "recent") {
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
                    item(key = "countriesTitle") { SectionTitle("Browse by country") }
                    item(key = "countries") {
                        val nf = NumberFormat.getIntegerInstance()
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (countries.isNotEmpty()) item(key = "all") {
                                AssistChip(onClick = { nav.openPlace(ALL_COUNTRIES) }, label = { Text("All ${countries.size}") }, leadingIcon = { Icon(Icons.Outlined.Public, null) })
                            }
                            items(countries.take(30), key = { it.id }) { p ->
                                AssistChip(onClick = { nav.openPlace(p.id) }, label = { Text("${flag(p.shortName)} ${p.name} · ${nf.format(p.numberOfBanners)}") })
                            }
                        }
                    }
                    item(key = "nearTitle") { SectionTitle(if (here != null) "Near you" else "Banners near you") }
                    if (here == null) {
                        item(key = "locate") {
                            Card(shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                                Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Outlined.MyLocation, null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                                    Spacer(Modifier.width(12.dp))
                                    Text(if (locating) "Finding your location…" else "Share your location to see the banners closest to you.", Modifier.weight(1f), color = MaterialTheme.colorScheme.onPrimaryContainer)
                                    FilledTonalButton(onClick = {
                                        if (DeviceLocation.granted(context)) vm.locate(context) else permission.launch(DeviceLocation.permissions)
                                    }, enabled = !locating) { Text(if (locating) "Finding…" else "Use location") }
                                }
                            }
                        }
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

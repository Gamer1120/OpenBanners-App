package org.openbanners.app.ui.map

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material3.BottomSheetScaffold
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetScaffoldState
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.window.core.layout.WindowWidthSizeClass
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import org.openbanners.app.AppContainer
import org.openbanners.app.container
import org.openbanners.app.data.BannerQuery
import org.openbanners.app.data.BannerSort
import org.openbanners.app.data.BannerSummary
import org.openbanners.app.data.ListType
import org.openbanners.app.data.Format
import org.openbanners.app.ui.AppNav
import org.openbanners.app.ui.components.BannerCard
import org.openbanners.app.ui.components.BannerRow
import org.openbanners.app.ui.components.DeviceLocation
import org.openbanners.app.ui.theme.isDarkTheme
import org.openbanners.app.i18n.t
import org.openbanners.app.i18n.tn
import org.openbanners.app.data.MapFilters
import org.openbanners.app.data.MapLayer
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.runtime.setValue
import org.osmdroid.events.MapListener
import org.osmdroid.events.ScrollEvent
import org.osmdroid.events.ZoomEvent
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.FolderOverlay
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.mylocation.GpsMyLocationProvider
import org.osmdroid.views.overlay.mylocation.MyLocationNewOverlay

class MapViewModel(private val c: AppContainer) : ViewModel() {
    val banners = MutableStateFlow<List<BannerSummary>>(emptyList())
    val loading = MutableStateFlow(false)
    val error = MutableStateFlow<String?>(null)
    val tooFar = MutableStateFlow(false)
    val selected = MutableStateFlow<String?>(null)
    val onlineOnly = MutableStateFlow(c.settings.onlineOnly.value)
    val center = MutableStateFlow<Pair<Double, Double>?>(null)
    private var area: BannerQuery.Bounds? = null
    private var job: Job? = null

    fun startCamera(): Triple<Double, Double, Double> =
        c.settings.mapCamera ?: c.settings.lastLocation?.let { Triple(it.first, it.second, 14.0) } ?: Triple(52.3676, 4.9041, 13.0)

    fun saveCamera(lat: Double, lng: Double, zoom: Double) { c.settings.mapCamera = Triple(lat, lng, zoom) }

    /** The visible area changed; fetch after the map has been still for a moment (debounced, rate-friendly). */
    fun onArea(bounds: BannerQuery.Bounds, lat: Double, lng: Double, zoom: Double) {
        center.value = lat to lng
        if (zoom < 9.5) { tooFar.value = true; job?.cancel(); return }
        tooFar.value = false
        area = bounds
        job?.cancel()
        job = viewModelScope.launch {
            delay(450)
            loading.value = true
            try {
                val list = c.repo.fetchArea(BannerQuery(bounds = bounds, sort = BannerSort.CLOSEST, near = lat to lng, online = if (onlineOnly.value) true else null, limit = 100, authenticate = c.auth.state.value.signedIn))
                banners.value = list
                error.value = null
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                error.value = e.message
            } finally {
                loading.value = false
            }
        }
    }

    fun setOnline(on: Boolean) {
        onlineOnly.value = on
        c.settings.setOnlineOnly(on)
        val b = area ?: return
        val ctr = center.value ?: return
        onArea(b, ctr.first, ctr.second, 12.0)
    }

    fun rememberLocation(here: Pair<Double, Double>) { c.settings.lastLocation = here }

    /** The selected banner's walking route (website discoveryMap/bannerRoute.js): mission-by-mission positions. */
    val route = MutableStateFlow<Pair<String, List<List<Pair<Double, Double>>>>?>(null)
    private var routeJob: Job? = null
    fun loadRoute(id: String?) {
        routeJob?.cancel()
        if (id == null) { route.value = null; return }
        if (route.value?.first == id) return
        routeJob = viewModelScope.launch {
            val d = c.repo.cachedDetail(id) ?: runCatching { c.repo.fetchDetail(id) }.getOrNull() ?: return@launch
            // Missions without a located portal stay as empty lists, so numbers and colours match the mission order.
            route.value = id to d.orderedMissions.map { m -> m.steps.mapNotNull { s -> s.poi?.takeIf { it.hasLocation }?.let { it.latitude!! to it.longitude!! } } }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MapScreen(nav: AppNav) {
    val context = LocalContext.current
    val vm: MapViewModel = viewModel { MapViewModel(context.container) }
    val allBanners by vm.banners.collectAsStateWithLifecycle()
    val mapFilters by context.container.settings.mapFilters.collectAsStateWithLifecycle()
    val auth by context.container.auth.state.collectAsStateWithLifecycle()
    val layer by context.container.settings.mapLayer.collectAsStateWithLifecycle()
    val effectiveFilters = mapFilters.forSignedIn(auth.signedIn)
    val banners = remember(allBanners, effectiveFilters) { effectiveFilters.apply(allBanners) }
    var filterSheet by remember { mutableStateOf(false) }
    var layerMenu by remember { mutableStateOf(false) }
    val loading by vm.loading.collectAsStateWithLifecycle()
    val tooFar by vm.tooFar.collectAsStateWithLifecycle()
    val selectedId by vm.selected.collectAsStateWithLifecycle()
    val online by vm.onlineOnly.collectAsStateWithLifecycle()
    val center by vm.center.collectAsStateWithLifecycle()
    val error by vm.error.collectAsStateWithLifecycle()
    val theme by context.container.settings.theme.collectAsStateWithLifecycle()
    val dark = isDarkTheme(theme)
    val scope = rememberCoroutineScope()
    val wide = currentWindowAdaptiveInfo().windowSizeClass.windowWidthSizeClass == WindowWidthSizeClass.EXPANDED
    val mapRef = remember { mutableStateOf<MapView?>(null) }
    // One pair of layers per MapView: osmdroid empties a FolderOverlay when its map is detached,
    // so reusing it on a recreated map (leaving and reopening the tab) crashed on items.clear().
    val layers = remember { mutableStateOf(FolderOverlay() to FolderOverlay()) }
    val route by vm.route.collectAsStateWithLifecycle()
    LaunchedEffect(selectedId) { vm.loadRoute(selectedId) }
    val myLocation = remember { mutableStateOf<MyLocationNewOverlay?>(null) }
    val sheet = rememberBottomSheetScaffoldState()
    val listState = rememberLazyListState()

    // Clusters depend on the zoom; half-level steps are enough to regroup (and keep pinches cheap).
    var zoomStep by remember { mutableStateOf(0.0) }

    fun focus(b: BannerSummary) {
        vm.selected.value = b.id
        val lat = b.startLatitude ?: return
        val lng = b.startLongitude ?: return
        mapRef.value?.controller?.animateTo(GeoPoint(lat, lng))
    }

    val locate: () -> Unit = {
        scope.launch {
            val here = DeviceLocation.current(context) ?: return@launch
            vm.rememberLocation(here)
            val mv = mapRef.value ?: return@launch
            if (myLocation.value == null) {
                val overlay = MyLocationNewOverlay(GpsMyLocationProvider(context), mv).apply { enableMyLocation() }
                mv.overlays.add(overlay); myLocation.value = overlay
            }
            mv.controller.animateTo(GeoPoint(here.first, here.second), 15.0, 600L)
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r -> if (r.values.any { it }) locate() }

    DisposableEffect(Unit) {
        onDispose {
            myLocation.value?.disableMyLocation()
            mapRef.value?.let { mv -> vm.saveCamera(mv.mapCenter.latitude, mv.mapCenter.longitude, mv.zoomLevelDouble) }
        }
    }

    val map: @Composable (Modifier) -> Unit = { modifier ->
        Box(modifier) {
            OsmMap(
                modifier = Modifier.fillMaxSize(),
                dark = dark,
                onCreated = { mv ->
                    mapRef.value = mv
                    val (lat, lng, zoom) = vm.startCamera()
                    mv.controller.setZoom(zoom)
                    mv.controller.setCenter(GeoPoint(lat, lng))
                    layers.value = FolderOverlay() to FolderOverlay()
                    mv.overlays.add(layers.value.first)
                    mv.overlays.add(layers.value.second)
                    mv.addMapListener(object : MapListener {
                        override fun onScroll(event: ScrollEvent?): Boolean { report(mv, vm); return false }
                        override fun onZoom(event: ZoomEvent?): Boolean { zoomStep = kotlin.math.round(mv.zoomLevelDouble * 2) / 2; report(mv, vm); return false }
                    })
                    mv.addOnFirstLayoutListener { _, _, _, _, _ -> report(mv, vm) }
                    if (DeviceLocation.granted(context)) {
                        val overlay = MyLocationNewOverlay(GpsMyLocationProvider(context), mv).apply { enableMyLocation() }
                        mv.overlays.add(overlay); myLocation.value = overlay
                    }
                },
                update = { mv ->
                    val (routeOverlay, markers) = layers.value
                    routeOverlay.items.clear()
                    // Website DiscoveryMap RouteLayer: dark casing under the whole walk, each mission in its
                    // rainbow colour (missionColors: hsl(i*300/n, 80%, 42%)), dashed white hops between missions.
                    val density = context.resources.displayMetrics.density
                    val missionsRoute = route?.takeIf { it.first == selectedId }?.second.orEmpty()
                    val colors = missionColors(missionsRoute.size)
                    fun line(pts: List<Pair<Double, Double>>, color: Int, widthDp: Float, dashed: Boolean = false) =
                        routeOverlay.add(org.osmdroid.views.overlay.Polyline(mv).apply {
                            setPoints(pts.map { GeoPoint(it.first, it.second) })
                            outlinePaint.color = color
                            outlinePaint.strokeWidth = widthDp * density
                            outlinePaint.strokeCap = android.graphics.Paint.Cap.ROUND
                            outlinePaint.strokeJoin = android.graphics.Paint.Join.ROUND
                            if (dashed) outlinePaint.pathEffect = android.graphics.DashPathEffect(floatArrayOf(3 * density, 6 * density), 0f)
                            setOnClickListener { _, _, _ -> false }
                        })
                    val walk = missionsRoute.flatten()
                    if (walk.size > 1) line(walk, 0x8C0B0F12.toInt(), 8f)
                    missionsRoute.forEachIndexed { i, pts -> if (pts.size > 1) line(pts, (colors[i] and 0x00FFFFFF) or 0xF2000000.toInt(), 4f) }
                    missionsRoute.forEachIndexed { i, pts ->
                        val next = missionsRoute.getOrNull(i + 1)?.firstOrNull()
                        val last = pts.lastOrNull()
                        if (next != null && last != null) line(listOf(last, next), 0x99FFFFFF.toInt(), 2f, dashed = true)
                    }
                    markers.items.clear()
                    // Website DiscoveryMap: status dots, nearby dots merged into a count bubble
                    // (34 px, greedy in list order); the selected banner is drawn on top separately.
                    if (zoomStep < 0) return@OsmMap // reading zoomStep re-runs this on zoom changes
                    val placed = banners.mapNotNull { b ->
                        val lat = b.startLatitude ?: return@mapNotNull null
                        val lng = b.startLongitude ?: return@mapNotNull null
                        b to GeoPoint(lat, lng)
                    }
                    val radius = 34f * context.resources.displayMetrics.density
                    val groups = mutableListOf<Pair<android.graphics.Point, MutableList<Pair<BannerSummary, GeoPoint>>>>()
                    for (item in placed) {
                        val px = if (mv.width > 0) mv.projection.toPixels(item.second, null) else null
                        val group = px?.let { p -> groups.firstOrNull { (a, _) -> (a.x - p.x).toFloat().let { it * it } + (a.y - p.y).toFloat().let { it * it } <= radius * radius } }
                        if (group != null) group.second.add(item) else groups.add((px ?: android.graphics.Point(0, 0)) to mutableListOf(item))
                    }
                    for ((_, members) in groups) {
                        if (members.size == 1) {
                            val (b, at) = members[0]
                            markers.add(Marker(mv).apply {
                                position = at
                                icon = statusDotMarker(context, MapStatusColors.of(b.listType))
                                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                                setOnMarkerClickListener { _, _ ->
                                    vm.selected.value = if (vm.selected.value == b.id) null else b.id
                                    scope.launch {
                                        if (!wide) sheet.bottomSheetState.partialExpand()
                                        val idx = banners.indexOfFirst { it.id == b.id }
                                        if (idx >= 0) listState.animateScrollToItem(idx)
                                    }
                                    true
                                }
                            })
                        } else {
                            val todo = members.count { ListType.fromApi(it.first.listType) == ListType.TODO }
                            val done = members.count { ListType.fromApi(it.first.listType) == ListType.DONE }
                            markers.add(Marker(mv).apply {
                                position = GeoPoint(members.sumOf { it.second.latitude } / members.size, members.sumOf { it.second.longitude } / members.size)
                                icon = clusterMarker(context, todo, done, members.size - todo - done)
                                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                                setOnMarkerClickListener { _, _ ->
                                    // Zoom in on the group so it splits (website openCluster).
                                    val box = org.osmdroid.util.BoundingBox.fromGeoPointsSafe(members.map { it.second })
                                    if (box.latitudeSpan > 1e-5 || box.longitudeSpanWithDateLine > 1e-5) mv.zoomToBoundingBox(box.increaseByScale(1.6f), true, (48 * context.resources.displayMetrics.density).toInt())
                                    else mv.controller.animateTo(position, mv.zoomLevelDouble + 2, 500L)
                                    true
                                }
                            })
                        }
                    }
                    placed.firstOrNull { it.first.id == selectedId }?.let { (b, at) ->
                        markers.add(Marker(mv).apply {
                            position = at
                            icon = statusDotMarker(context, MapStatusColors.of(b.listType), selected = true)
                            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                            setOnMarkerClickListener { _, _ -> vm.selected.value = null; true }
                        })
                    }
                    // Numbered mission starts (mission 1 green) and the checkered finish, above the dots.
                    missionsRoute.indices.reversed().forEach { i ->
                        val start = missionsRoute[i].firstOrNull() ?: return@forEach
                        markers.add(Marker(mv).apply {
                            position = GeoPoint(start.first, start.second)
                            icon = missionStartMarker(context, i, colors[i])
                            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                            infoWindow = null
                            setOnMarkerClickListener { _, _ -> false }
                        })
                    }
                    walk.lastOrNull()?.let { end ->
                        // Beside the marker when the last portal is also a mission start (website isOnStartMarker).
                        val shifted = missionsRoute.any { m -> m.firstOrNull()?.let { sameSpot(it, end) } == true }
                        markers.add(Marker(mv).apply {
                            position = GeoPoint(end.first, end.second)
                            icon = finishMarker(context)
                            if (shifted) setAnchor(-3f / 22f, 25f / 22f) else setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                            infoWindow = null
                            setOnMarkerClickListener { _, _ -> false }
                        })
                    }
                },
            )
            // Website filter bar: "Filters" (with the number on), then status, distance and missions; each opens the sheet.
            Column(Modifier.statusBarsPadding().padding(top = 12.dp).align(Alignment.TopStart).fillMaxWidth().padding(end = 64.dp)) {
                val active = effectiveFilters.activeCount() + (if (online) 0 else 1)
                val chipColors = FilterChipDefaults.filterChipColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)
                Row(
                    Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
                ) {
                    FilterChip(
                        selected = active > 0, onClick = { filterSheet = true },
                        label = { Text(if (active > 0) active.toString() else t("Filters")) },
                        leadingIcon = { Icon(Icons.Outlined.FilterList, null, Modifier.size(18.dp)) },
                        colors = chipColors,
                    )
                    listOf(
                        effectiveFilters.statusLabel() to effectiveFilters.statusActive,
                        effectiveFilters.distanceLabel() to effectiveFilters.distanceActive,
                        effectiveFilters.missionsLabel() to effectiveFilters.missionsActive,
                    ).forEach { (label, on) ->
                        FilterChip(
                            selected = on, onClick = { filterSheet = true }, label = { Text(t(label)) },
                            trailingIcon = { Icon(Icons.Outlined.ArrowDropDown, null, Modifier.size(18.dp)) },
                            colors = chipColors,
                        )
                    }
                }
                if (tooFar) Surface(shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.padding(start = 12.dp, top = 4.dp)) {
                    Text(t("Zoom in to see banners"), Modifier.padding(horizontal = 10.dp, vertical = 6.dp), style = MaterialTheme.typography.labelLarge)
                }
            }
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth().statusBarsPadding().align(Alignment.TopCenter))
            Column(Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SmallFloatingActionButton(
                    onClick = { if (DeviceLocation.granted(context)) locate() else permission.launch(DeviceLocation.permissions) },
                ) { Icon(Icons.Outlined.MyLocation, t("Near me")) }
                Box {
                    SmallFloatingActionButton(onClick = { layerMenu = true }) { Icon(Icons.Outlined.Layers, t("Map layers")) }
                    DropdownMenu(layerMenu, onDismissRequest = { layerMenu = false }) {
                        MapLayer.entries.forEach { l ->
                            DropdownMenuItem(text = { Text(t(l.label)) }, onClick = { layerMenu = false; context.container.settings.setMapLayer(l) },
                                trailingIcon = { if (l == layer) Icon(Icons.Outlined.Check, null, tint = MaterialTheme.colorScheme.primary) })
                        }
                    }
                }
            }
        }
    }

    val sheetContent: @Composable () -> Unit = {
        val selected = banners.firstOrNull { it.id == selectedId }
        Column(Modifier.fillMaxWidth()) {
            AnimatedContent(selected, label = "selected") { sel ->
                if (sel != null) {
                    Column(Modifier.padding(horizontal = 16.dp)) {
                        BannerRow(sel, onClick = { nav.openBanner(sel.id) }, selected = true,
                            walkTime = true)
                        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.End) {
                            Button(onClick = { nav.openBanner(sel.id) }) {
                                Text(t("Banner page")); Spacer(Modifier.width(6.dp)); Icon(Icons.AutoMirrored.Outlined.ArrowForward, null, Modifier.size(18.dp))
                            }
                        }
                    }
                } else {
                    Text(
                        when {
                            tooFar -> t("Zoom in to see banners")
                            error != null && banners.isEmpty() -> error ?: ""
                            loading && banners.isEmpty() -> t("Loading banners…")
                            banners.isEmpty() && allBanners.isNotEmpty() -> t("No nearby banners match.")
                            banners.isEmpty() -> t("No banners in this area")
                            allBanners.size >= 100 -> t("100+ banners here, closest first")
                            else -> tn("{count} banner in this area", "{count} banners in this area", banners.size)
                        },
                        style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                    )
                }
            }
            LazyColumn(state = listState, contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp, top = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth().let { if (wide) it.fillMaxHeight() else it.height(520.dp) }) {
                items(banners, key = { it.id }) { b ->
                    BannerRow(b, onClick = { focus(b) }, selected = b.id == selectedId,
                        walkTime = true,
                        modifier = Modifier.animateItem())
                }
            }
        }
    }

    if (wide) {
        Row(Modifier.fillMaxSize()) {
            Surface(Modifier.width(400.dp).fillMaxHeight(), color = MaterialTheme.colorScheme.surface) {
                Column(Modifier.statusBarsPadding().padding(top = 8.dp)) { sheetContent() }
            }
            map(Modifier.weight(1f).fillMaxHeight())
        }
    } else {
        BottomSheetScaffold(
            scaffoldState = sheet,
            sheetPeekHeight = if (selectedId != null) 210.dp else 96.dp,
            sheetContent = { sheetContent() },
            sheetContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ) { map(Modifier.fillMaxSize()) }
    }
    LaunchedEffect(selectedId, banners) { if (selectedId != null && banners.none { it.id == selectedId }) vm.selected.value = null }
    if (filterSheet) MapFilterSheet(mapFilters, auth.signedIn, showOffline = !online, onShowOffline = { vm.setOnline(!it) }, onDismiss = { filterSheet = false }) { context.container.settings.setMapFilters(it) }
}

private fun report(mv: MapView, vm: MapViewModel) {
    val box = mv.boundingBox ?: return
    if (mv.width == 0) return
    vm.onArea(
        BannerQuery.Bounds(minLat = box.latSouth, maxLat = box.latNorth, minLng = box.lonWest, maxLng = box.lonEast),
        mv.mapCenter.latitude, mv.mapCenter.longitude, mv.zoomLevelDouble,
    )
}


/** The discovery map's filters (website mapFilters.js): missions, To do / Done (signed in) and length; plus offline banners (hidden by default). */
@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun MapFilterSheet(initial: MapFilters, signedIn: Boolean, showOffline: Boolean, onShowOffline: (Boolean) -> Unit, onDismiss: () -> Unit, onChange: (MapFilters) -> Unit) {
    var f by remember { mutableStateOf(initial.normalized()) }
    fun set(n: MapFilters) { f = n.normalized(); onChange(f) }
    androidx.compose.material3.ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(t("Map filters"), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                androidx.compose.material3.TextButton(onClick = { set(MapFilters(status = if (signedIn) "hideDone" else "all")); if (showOffline) onShowOffline(false) }) { Text(t("Reset")) }
            }
            org.openbanners.app.ui.components.SwitchRow(t("Show offline banners"), null, showOffline) { onShowOffline(it) }
            Text(t("Missions"), style = MaterialTheme.typography.titleSmall)
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MapFilters.MISSION_OPTIONS.forEach { o -> FilterChip(selected = f.missions == o.id, onClick = { set(f.copy(missions = o.id)) }, label = { Text(t(o.label)) }) }
            }
            if (signedIn) {
                Text(t("Status"), style = MaterialTheme.typography.titleSmall)
                androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MapFilters.STATUS_OPTIONS.forEach { o -> FilterChip(selected = f.status == o.id, onClick = { set(f.copy(status = o.id)) }, label = { Text(t(o.label)) }) }
                }
            }
            Text(t("Distance"), style = MaterialTheme.typography.titleSmall)
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MapFilters.DISTANCE_OPTIONS.forEach { o -> FilterChip(selected = f.distance == o.id, onClick = { set(f.copy(distance = o.id)) }, label = { Text(t(o.label)) }) }
            }
            if (f.distance == "custom") Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                var min by remember { mutableStateOf(f.distMin?.toString() ?: "") }
                var max by remember { mutableStateOf(f.distMax?.toString() ?: "") }
                androidx.compose.material3.OutlinedTextField(min, { v -> min = v; set(f.copy(distMin = org.openbanners.app.data.BannerFilters.parseKm(v))) }, Modifier.weight(1f), label = { Text(t("Minimum distance (km)")) }, singleLine = true)
                androidx.compose.material3.OutlinedTextField(max, { v -> max = v; set(f.copy(distMax = org.openbanners.app.data.BannerFilters.parseKm(v))) }, Modifier.weight(1f), label = { Text(t("Maximum distance (km)")) }, singleLine = true)
            }
        }
    }
}

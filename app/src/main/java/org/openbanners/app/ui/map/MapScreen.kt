package org.openbanners.app.ui.map

import org.openbanners.app.data.friendlyError
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.material3.SheetValue
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.BottomSheetScaffold
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.ui.platform.testTag
import org.openbanners.app.data.BannerLinks
import org.openbanners.app.data.MapBbox
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.window.core.layout.WindowHeightSizeClass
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
import org.openbanners.app.ui.components.BannerListDetail
import org.openbanners.app.ui.components.BannerRow
import org.openbanners.app.ui.theme.isDarkTheme
import org.openbanners.app.i18n.t
import org.openbanners.app.i18n.tn
import org.openbanners.app.data.MapFilters
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.runtime.setValue
import org.osmdroid.events.MapEventsReceiver
import org.osmdroid.events.MapListener
import org.osmdroid.events.ScrollEvent
import org.osmdroid.events.ZoomEvent
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.FolderOverlay
import org.osmdroid.views.overlay.MapEventsOverlay
import org.osmdroid.views.overlay.Marker

class MapViewModel(private val c: AppContainer) : ViewModel() {
    val banners = MutableStateFlow<List<BannerSummary>>(emptyList())
    val loading = MutableStateFlow(false)
    val error = MutableStateFlow<String?>(null)
    val tooFar = MutableStateFlow(false)
    val selected = MutableStateFlow<String?>(null)
    /** A tapped count bubble that zooming can't split (website DiscoveryMap pinned): its banners are the list. */
    val group = MutableStateFlow<List<String>?>(null)
    val onlineOnly = MutableStateFlow(c.settings.onlineOnly.value)
    val center = MutableStateFlow<Pair<Double, Double>?>(null)
    private var area: BannerQuery.Bounds? = null
    private var job: Job? = null

    /** The camera of the map on screen, kept when the map view is rebuilt (e.g. the banner opens beside it). */
    var liveCamera: Triple<Double, Double, Double>? = null
    /** A map opened for an area (place page's Map button, openbanners.org/map?bbox=…) fits it once. */
    var bboxApplied = false

    fun startCamera(): Triple<Double, Double, Double> =
        liveCamera ?: c.settings.mapCamera ?: c.settings.lastLocation?.let { Triple(it.first, it.second, 14.0) } ?: Triple(52.3676, 4.9041, 13.0)

    fun saveCamera(lat: Double, lng: Double, zoom: Double) { c.settings.mapCamera = Triple(lat, lng, zoom) }

    /**
     * The visible area changed; fetch after the map has been still for a moment (debounced, rate-friendly). Zoomed out
     * past [MapLoadLevel] (about a country) it loads the 100 banners with the most missions instead of the 100
     * closest, and [tooFar] says so: never an empty map.
     */
    fun onArea(bounds: BannerQuery.Bounds, lat: Double, lng: Double) {
        center.value = lat to lng
        val overview = MapLoadLevel.tooFarOut(bounds)
        tooFar.value = overview
        area = bounds
        job?.cancel()
        job = viewModelScope.launch {
            delay(450)
            loading.value = true
            try {
                val query = if (overview) BannerQuery(bounds = MapLoadLevel.queryBounds(bounds), sort = BannerSort.MISSIONS_DESC, online = if (onlineOnly.value) true else null, limit = 100, authenticate = c.auth.state.value.signedIn)
                    else BannerQuery(bounds = bounds, sort = BannerSort.CLOSEST, near = lat to lng, online = if (onlineOnly.value) true else null, limit = 100, authenticate = c.auth.state.value.signedIn)
                val list = c.repo.fetchArea(query)
                banners.value = list
                error.value = null
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                error.value = friendlyError(e)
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
        onArea(b, ctr.first, ctr.second)
    }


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
fun MapScreen(nav: AppNav, bbox: String? = null) {
    val context = LocalContext.current
    val vm: MapViewModel = viewModel { MapViewModel(context.container) }
    // Without an area the map opens where it was left (saved camera), like the website's discoveryMapState.
    val startBox = remember(bbox) { MapBbox.parse(bbox) }
    val allBanners by vm.banners.collectAsStateWithLifecycle()
    val mapFilters by context.container.settings.mapFilters.collectAsStateWithLifecycle()
    val auth by context.container.auth.state.collectAsStateWithLifecycle()
    val effectiveFilters = mapFilters.forSignedIn(auth.signedIn)
    val banners = remember(allBanners, effectiveFilters) { effectiveFilters.apply(allBanners) }
    var filterSheet by remember { mutableStateOf(false) }
    val loading by vm.loading.collectAsStateWithLifecycle()
    val tooFar by vm.tooFar.collectAsStateWithLifecycle()
    val selectedId by vm.selected.collectAsStateWithLifecycle()
    val groupIds by vm.group.collectAsStateWithLifecycle()
    // The group's banners still on the map (it ends once none are left, like the website's).
    val groupList = remember(groupIds, banners) { groupIds?.let { ids -> banners.filter { it.id in ids } }?.takeIf { it.isNotEmpty() } }
    val shown = groupList ?: banners
    val online by vm.onlineOnly.collectAsStateWithLifecycle()
    val error by vm.error.collectAsStateWithLifecycle()
    val theme by context.container.settings.theme.collectAsStateWithLifecycle()
    val dark = isDarkTheme(theme)
    val scope = rememberCoroutineScope()
    val windowSize = currentWindowAdaptiveInfo().windowSizeClass
    val wideWindow = windowSize.windowWidthSizeClass == WindowWidthSizeClass.EXPANDED
    // Little height (phone landscape: the map pane beside an open banner; short split-screen windows): a slimmer
    // handle, header and selected row, so the peek leaves about half of the map visible instead of ~70 dp.
    val shortWindow = windowSize.windowHeightSizeClass == WindowHeightSizeClass.COMPACT
    val mapRef = remember { mutableStateOf<MapView?>(null) }
    // One pair of layers per MapView: osmdroid empties a FolderOverlay when its map is detached,
    // so reusing it on a recreated map (leaving and reopening the tab) crashed on items.clear().
    val layers = remember { mutableStateOf(FolderOverlay() to FolderOverlay()) }
    val route by vm.route.collectAsStateWithLifecycle()
    LaunchedEffect(selectedId) { vm.loadRoute(selectedId) }
    val myLocation = rememberMapLocation()
    val sheet = rememberBottomSheetScaffoldState()
    val listState = rememberLazyListState()
    // The sheet's peek with a banner selected shows the handle, the list's header and the selected row (with its
    // "Banner page" button) at the top of the list: the selected banner is shown once, in the list itself.
    val density = LocalDensity.current
    var headerHeight by remember { mutableStateOf(40.dp) }
    var selectedHeight by remember { mutableStateOf(0.dp) }
    // The gesture bar under the sheet when no bottom bar covers it (the rail on an unfolded Fold); 0 on phones.
    var navBottom by remember { mutableStateOf(0.dp) }
    val peek: Dp = navBottom + if (selectedId == null) 96.dp
        else if (selectedHeight > 0.dp) (if (shortWindow) SHEET_HANDLE_SHORT else SHEET_HANDLE) + headerHeight + 4.dp + selectedHeight + (if (shortWindow) 6.dp else 12.dp)
        else 250.dp
    // Read by marker taps (their listeners outlive a composition).
    val peekNow = remember { mutableStateOf(96.dp) }
    peekNow.value = peek

    // Clusters depend on the zoom; half-level steps are enough to regroup. Only regrouped once the zoom settles
    // (like Leaflet's zoomend on the website): rebuilding every marker mid-pinch or mid-animation made zooming stutter.
    var zoomStep by remember { mutableStateOf(0.0) }
    // Marker bitmaps, drawn once per look instead of once per marker on every rebuild.
    val icons = remember(context) { MarkerIcons(context) }
    // The route lines are rebuilt only when the route itself changes, not on every marker rebuild.
    // A plain holder, not state: the update block below writes it, and state would make that block run again.
    val drawnRoute = remember { arrayOf<Any?>(Unit) }
    // Bumped once the map has a size: clusters need screen positions (coming back to the map they were
    // computed before layout, so every banner showed as its own dot).
    var laidOut by remember { mutableStateOf(0) }
    // Markers drawn for these inputs (a plain holder like drawnRoute); new banners that arrive mid-gesture wait for
    // the map to settle ([rebuildTick]), so a pinch is never interrupted by regrouping 100 markers.
    val drawnMarkers = remember { arrayOf<Any?>(Unit, false) }
    var rebuildTick by remember { mutableStateOf(0) }

    fun focus(b: BannerSummary) {
        vm.selected.value = b.id
        val lat = b.startLatitude ?: return
        val lng = b.startLongitude ?: return
        mapRef.value?.controller?.animateTo(GeoPoint(lat, lng))
    }

    // A bubble that zooming can't split: list its banners (website showGroup), open on phones.
    fun showGroup(ids: List<String>, wide: Boolean) {
        vm.group.value = ids
        if (vm.selected.value !in ids) vm.selected.value = null
        scope.launch {
            listState.scrollToItem(0)
            if (!wide) sheet.bottomSheetState.expand()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            mapRef.value?.let { mv -> vm.saveCamera(mv.mapCenter.latitude, mv.mapCenter.longitude, mv.zoomLevelDouble) }
        }
    }

    // wide: banner list beside the map; otherwise the list is a bottom sheet (phones, or the map pane next to a banner).
    val map: @Composable (Modifier, Boolean) -> Unit = { modifier, wide ->
        Box(modifier) {
            OsmMap(
                modifier = Modifier.fillMaxSize(),
                dark = dark,
                onCreated = { mv ->
                    mapRef.value = mv
                    val (lat, lng, zoom) = vm.startCamera()
                    mv.controller.setZoom(zoom)
                    mv.controller.setCenter(GeoPoint(lat, lng))
                    val fit = startBox?.takeIf { !vm.bboxApplied }
                    if (fit != null) mv.controller.setCenter(GeoPoint(fit.centerLat, fit.centerLng))
                    layers.value = FolderOverlay() to FolderOverlay()
                    // Under everything else: a tap that no marker took (the empty map, a route line) deselects the
                    // banner, like the website's map click (DiscoveryMap onMapClick).
                    mv.overlays.add(0, MapEventsOverlay(object : MapEventsReceiver {
                        override fun singleTapConfirmedHelper(p: GeoPoint?): Boolean {
                            if (vm.selected.value == null) return false
                            vm.selected.value = null
                            return true
                        }
                        override fun longPressHelper(p: GeoPoint?) = false
                    }))
                    mv.overlays.add(layers.value.first)
                    mv.overlays.add(layers.value.second)
                    // Camera moves fire for every frame of a pinch, fling or animation. Do the work once the camera has
                    // been still for a moment and no finger is on the map, so the gesture itself only redraws the map.
                    // (Settling 150 ms after the last move regrouped the markers between two quick pinches, while the
                    // fingers were already coming down for the next one.)
                    val settled = object : Runnable {
                        override fun run() {
                            if ((mv as? SmoothMapView)?.idle == false) { mv.postDelayed(this, SETTLE_MS); return }
                            MapPerf.settles++; MapPerf.log("settle")
                            vm.liveCamera = Triple(mv.mapCenter.latitude, mv.mapCenter.longitude, mv.zoomLevelDouble)
                            zoomStep = kotlin.math.round(mv.zoomLevelDouble * 2) / 2
                            if (drawnMarkers[1] == true) rebuildTick++
                            report(mv, vm)
                        }
                    }
                    mv.addMapListener(object : MapListener {
                        override fun onScroll(event: ScrollEvent?): Boolean { mv.removeCallbacks(settled); mv.postDelayed(settled, SETTLE_MS); return false }
                        override fun onZoom(event: ZoomEvent?): Boolean { mv.removeCallbacks(settled); mv.postDelayed(settled, SETTLE_MS); return false }
                    })
                    mv.addOnFirstLayoutListener { _, _, _, _, _ ->
                        if (fit != null && !vm.bboxApplied) {
                            vm.bboxApplied = true
                            mv.zoomToBoundingBox(org.osmdroid.util.BoundingBox(fit.north, fit.east, fit.south, fit.west), false, (16 * density.density).toInt())
                        }
                        zoomStep = kotlin.math.round(mv.zoomLevelDouble * 2) / 2; laidOut++; report(mv, vm)
                    }
                    myLocation.attach(mv)
                },
                update = { mv ->
                    val (routeOverlay, markers) = layers.value
                    // Website DiscoveryMap RouteLayer: dark casing under the whole walk, each mission in its
                    // rainbow colour (missionColors: hsl(i*300/n, 80%, 42%)), dashed white hops between missions.
                    val density = context.resources.displayMetrics.density
                    val missionsRoute = route?.takeIf { it.first == selectedId }?.second.orEmpty()
                    val colors = missionColors(missionsRoute.size)
                    val routeKey = routeOverlay to missionsRoute
                    val redrawRoute = drawnRoute[0] != routeKey
                    if (redrawRoute) { routeOverlay.items.clear(); drawnRoute[0] = routeKey }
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
                    if (redrawRoute) {
                        if (walk.size > 1) line(walk, 0x8C0B0F12.toInt(), 8f)
                        missionsRoute.forEachIndexed { i, pts -> if (pts.size > 1) line(pts, (colors[i] and 0x00FFFFFF) or 0xF2000000.toInt(), 4f) }
                        missionsRoute.forEachIndexed { i, pts ->
                            val next = missionsRoute.getOrNull(i + 1)?.firstOrNull()
                            val last = pts.lastOrNull()
                            if (next != null && last != null) line(listOf(last, next), 0x99FFFFFF.toInt(), 2f, dashed = true)
                        }
                    }
                    // Website DiscoveryMap: status dots, nearby dots merged into a count bubble
                    // (34 px, greedy in list order); the selected banner is drawn on top separately.
                    if (zoomStep < 0 || laidOut < 0 || rebuildTick < 0) return@OsmMap // reading these re-runs this on zoom changes and after layout
                    // Only when something they show changed: this also runs for every other change on the screen
                    // (loading bar, messages), and rebuilding then cost a full regroup each time.
                    val markerKey = listOf(markers, banners, selectedId, zoomStep, laidOut, missionsRoute)
                    if (drawnMarkers[0] == markerKey) return@OsmMap
                    if ((mv as? SmoothMapView)?.touching == true && drawnMarkers[0] != Unit) { drawnMarkers[1] = true; return@OsmMap }
                    drawnMarkers[0] = markerKey; drawnMarkers[1] = false
                    val rebuildStart = android.os.SystemClock.elapsedRealtimeNanos()
                    MapPerf.rebuilds++
                    markers.items.clear()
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
                                icon = icons.statusDot(MapStatusColors.of(b.listType))
                                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                                setOnMarkerClickListener { _, _ ->
                                    vm.selected.value = if (vm.selected.value == b.id) null else b.id
                                    // A banner outside the listed group ends the group (website selectBanner).
                                    if (vm.group.value?.contains(b.id) == false) vm.group.value = null
                                    // The list scrolls the row into view itself (see sheetContent).
                                    if (!wide) scope.launch { sheet.bottomSheetState.partialExpand() }
                                    true
                                }
                            })
                        } else {
                            val todo = members.count { ListType.fromApi(it.first.listType) == ListType.TODO }
                            val done = members.count { ListType.fromApi(it.first.listType) == ListType.DONE }
                            markers.add(Marker(mv).apply {
                                position = GeoPoint(members.sumOf { it.second.latitude } / members.size, members.sumOf { it.second.longitude } / members.size)
                                icon = icons.cluster(todo, done, members.size - todo - done)
                                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                                setOnMarkerClickListener { _, _ ->
                                    // Zoom in until the group splits; if no zoom can split it (same start portal), list
                                    // its banners (website openCluster). Never zooms out: osmdroid's own box fit took
                                    // banners on one longitude for a box round the whole world.
                                    val dp = context.resources.displayMetrics.density.toDouble()
                                    val sheetDp = if (wide) 0.0 else peekNow.value.value.toDouble()
                                    val action = ClusterZoom.onTap(
                                        members.map { it.second.latitude to it.second.longitude },
                                        zoom = mv.zoomLevelDouble, maxZoom = mv.maxZoomLevel,
                                        widthDp = mv.width / dp - 2 * 48, heightDp = mv.height / dp - 2 * 48 - sheetDp, offsetYDp = sheetDp / 2,
                                    )
                                    when (action) {
                                        is ClusterZoom.ZoomTo -> mv.controller.animateTo(GeoPoint(action.latitude, action.longitude), action.zoom, 500L)
                                        ClusterZoom.ShowGroup -> showGroup(members.map { it.first.id }, wide)
                                    }
                                    true
                                }
                            })
                        }
                    }
                    placed.firstOrNull { it.first.id == selectedId }?.let { (b, at) ->
                        markers.add(Marker(mv).apply {
                            position = at
                            icon = icons.statusDot(MapStatusColors.of(b.listType), selected = true)
                            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                            setOnMarkerClickListener { _, _ -> vm.selected.value = null; true }
                        })
                    }
                    // Numbered mission starts (mission 1 green) and the checkered finish, above the dots.
                    missionsRoute.indices.reversed().forEach { i ->
                        val start = missionsRoute[i].firstOrNull() ?: return@forEach
                        markers.add(Marker(mv).apply {
                            position = GeoPoint(start.first, start.second)
                            icon = icons.missionStart(i, colors[i])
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
                            icon = icons.finish()
                            if (shifted) setAnchor(-3f / 22f, 25f / 22f) else setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                            infoWindow = null
                            setOnMarkerClickListener { _, _ -> false }
                        })
                    }
                    MapPerf.rebuildNs += android.os.SystemClock.elapsedRealtimeNanos() - rebuildStart
                },
            )
            // The zoomed-out note stays on top; Filters lives with the other map buttons at the bottom right.
            Column(Modifier.statusBarsPadding().padding(top = 12.dp).align(Alignment.TopStart).padding(horizontal = 12.dp)) {
                // Opened on top of a page (place → Map): the way back to it.
                if (bbox != null) SmallFloatingActionButton(onClick = { nav.up() }, modifier = Modifier.testTag("nav:back")) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, t("Back"))
                }
                if (tooFar) Surface(shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.padding(top = 4.dp)) {
                    Text(t("Only the biggest banners – zoom in to see all"), Modifier.padding(horizontal = 10.dp, vertical = 6.dp), style = MaterialTheme.typography.labelLarge)
                }
            }
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth().statusBarsPadding().align(Alignment.TopCenter))
            // Location and layers at the bottom, within thumb reach, just above the banner sheet wherever its top edge is
            // (peek, a listed group, dragged or opened); side by side when the map pane is too short to stack them.
            val navBars = WindowInsets.navigationBars
            MapButtons(
                coveredBottom = { h ->
                    if (wide) navBars.getBottom(density)
                    else runCatching { h - sheet.bottomSheetState.requireOffset().toInt() }.getOrElse { with(density) { peekNow.value.roundToPx() } }
                },
                modifier = Modifier.fillMaxSize(),
            ) {
                // Top to bottom, as on the website (2027-01-02): share, map layers, my location, Filters in the
                // corner. 48 dp round buttons (website .mv-fab).
                // This view as an openbanners.org/map?bbox=… link.
                SmallFloatingActionButton(onClick = {
                    val box = mapRef.value?.boundingBox
                    val link = if (box != null) MapBbox.siteUrl(MapBbox.format(box.lonWest, box.latSouth, box.lonEast, box.latNorth)) else BannerLinks.SITE + "/map"
                    nav.share(t("Map"), link)
                }, modifier = Modifier.size(MAP_FAB).testTag("nav:share")) { Icon(Icons.Outlined.Share, t("Share")) }
                MapLayerFab(fabSize = MAP_FAB)
                MyLocationFab(myLocation, fabSize = MAP_FAB)
                // The map's only filter control (website FilterButton): the number of active filters as a badge.
                val active = effectiveFilters.activeCount() + (if (online) 0 else 1)
                BadgedBox(badge = { if (active > 0) Badge { Text(active.toString()) } }) {
                    SmallFloatingActionButton(
                        onClick = { filterSheet = true },
                        modifier = Modifier.size(MAP_FAB).testTag("map:filters"),
                        containerColor = if (active > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.primaryContainer,
                        contentColor = if (active > 0) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onPrimaryContainer,
                    ) { Icon(Icons.Outlined.Tune, if (active > 0) t("Filters ({count} on)", "count" to active) else t("Filters")) }
                }
            }
        }
    }

    // open: the banner page (beside the map on wide screens); detailId: the banner open beside the map.
    val sheetContent: @Composable (Boolean, (String) -> Unit, String?) -> Unit = { wide, open, detailId ->
        Column(Modifier.fillMaxWidth()) {
            // The list's header stays while a banner is selected: the selected banner is its own row below, not a
            // copy above the list.
            Box(Modifier.fillMaxWidth().onSizeChanged { headerHeight = with(density) { it.height.toDp() } }) {
                if (groupList != null) {
                    // A listed group (website RowHead): its count and the way back to everything in view.
                    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            tn("{count} banner here", "{count} banners here", groupList.size),
                            style = if (shortWindow && !wide) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f).padding(vertical = if (shortWindow && !wide) 4.dp else 8.dp),
                        )
                        // Short windows: a 36 dp button (the header row is the slimmer peek's tallest part otherwise).
                        androidx.compose.material3.TextButton(onClick = { vm.group.value = null },
                            modifier = if (shortWindow && !wide) Modifier.height(36.dp) else Modifier) { Text(t("Show all in view")) }
                    }
                } else {
                    Text(
                        when {
                            tooFar && error == null -> t("Only the biggest banners – zoom in to see all")
                            error != null && banners.isEmpty() -> error ?: ""
                            loading && banners.isEmpty() -> t("Loading banners…")
                            banners.isEmpty() && allBanners.isNotEmpty() -> t("No nearby banners match.")
                            banners.isEmpty() -> t("No banners in this area")
                            allBanners.size >= 100 -> t("100+ banners here, closest first")
                            else -> tn("{count} banner in this area", "{count} banners in this area", banners.size)
                        },
                        style = if (shortWindow && !wide) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                        maxLines = if (shortWindow && !wide) 1 else Int.MAX_VALUE, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = if (shortWindow && !wide) 4.dp else 8.dp),
                    )
                }
            }
            // On a phone a tapped dot scrolls its row to the top of the list, under the sheet's peek. Near the end
            // of the list there is room below, so the last rows can get there too.
            val selectedIndex = shown.indexOfFirst { it.id == selectedId }
            // Keep the selected row in view when it is selected and whenever the list changes (a moved map reloads and
            // re-sorts it): at the top under the peek, else just enough to show all of it (open sheet, side panel).
            LaunchedEffect(selectedId, shown, if (wide) null else sheet.bottomSheetState.targetValue) {
                val id = selectedId ?: return@LaunchedEffect
                val index = shown.indexOfFirst { it.id == id }
                if (index < 0) return@LaunchedEffect
                delay(150) // the row has grown by its button
                val peeking = !wide && sheet.bottomSheetState.targetValue != SheetValue.Expanded
                val info = listState.layoutInfo
                val item = info.visibleItemsInfo.firstOrNull { it.key == id }
                val margin = with(density) { 8.dp.roundToPx() }
                when {
                    peeking -> if (listState.firstVisibleItemIndex != index || listState.firstVisibleItemScrollOffset != 0) listState.animateScrollToItem(index)
                    item == null || item.offset < info.viewportStartOffset -> listState.animateScrollToItem(index)
                    item.offset + item.size > info.viewportEndOffset - margin -> listState.animateScrollBy((item.offset + item.size - info.viewportEndOffset + margin).toFloat())
                }
            }
            val bottomRoom = if (!wide && selectedIndex >= 0 && selectedIndex >= shown.size - 6) maxOf(24.dp, LIST_HEIGHT - selectedHeight - 12.dp) else 24.dp
            LazyColumn(state = listState, contentPadding = PaddingValues(start = if (shortWindow && !wide) 12.dp else 16.dp, end = if (shortWindow && !wide) 12.dp else 16.dp, bottom = bottomRoom, top = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth().let { if (wide) it.fillMaxHeight() else it.height(LIST_HEIGHT) }) {
                items(shown, key = { it.id }) { b ->
                    val isSelected = b.id == selectedId
                    BannerRow(b,
                        onClick = {
                            when {
                                // With a banner open beside the map, the next one tapped opens there too.
                                detailId != null -> { focus(b); open(b.id) }
                                // The selected row is the banner's card: tapping it opens the banner page.
                                isSelected -> open(b.id)
                                else -> focus(b)
                            }
                        },
                        selected = isSelected,
                        walkTime = true,
                        short = shortWindow && !wide,
                        action = if (isSelected) {
                            {
                                Button(onClick = { open(b.id) }, contentPadding = if (shortWindow && !wide) PaddingValues(horizontal = 14.dp) else ButtonDefaults.ContentPadding) {
                                    Text(t("Banner page")); Spacer(Modifier.width(6.dp)); Icon(Icons.AutoMirrored.Outlined.ArrowForward, null, Modifier.size(18.dp))
                                }
                            }
                        } else null,
                        modifier = Modifier.animateItem()
                            .let { m -> if (isSelected) m.onSizeChanged { selectedHeight = with(density) { it.height.toDp() } } else m },
                    )
                }
            }
            if (!wide) Spacer(Modifier.fillMaxWidth().windowInsetsBottomHeight(WindowInsets.navigationBars).onSizeChanged { navBottom = with(density) { it.height.toDp() } })
        }
    }

    // Back first deselects the banner, then leaves the Map. Composed before the list/banner split, so a banner open
    // beside the map closes first (later Back handlers go first).
    // Back: the selected banner first, then a listed group, then leave the Map.
    BackHandler(enabled = groupList != null) { vm.group.value = null }
    BackHandler(enabled = selectedId != null) { vm.selected.value = null }

    // Unfolded Fold / tablet: "Banner page" opens the banner beside the map, with the draggable divider of the
    // other lists. Phones keep opening it as its own page.
    BannerListDetail(nav, hideEmptyDetail = true, phoneOpensPage = true, splitKey = "map") { open, detailId ->
        BoxWithConstraints(Modifier.fillMaxSize()) {
            if (wideWindow && maxWidth >= 600.dp) {
                Row(Modifier.fillMaxSize()) {
                    Surface(Modifier.width(400.dp).fillMaxHeight(), color = MaterialTheme.colorScheme.surface) {
                        Column(Modifier.statusBarsPadding().padding(top = 8.dp)) { sheetContent(true, open, detailId) }
                    }
                    map(Modifier.weight(1f).fillMaxHeight(), true)
                }
            } else {
                BottomSheetScaffold(
                    scaffoldState = sheet,
                    sheetPeekHeight = peek,
                    sheetDragHandle = if (shortWindow) { { ShortDragHandle() } } else { { BottomSheetDefaults.DragHandle() } },
                    sheetContent = { sheetContent(false, open, detailId) },
                    sheetContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                ) { map(Modifier.fillMaxSize(), false) }
            }
        }
    }
    LaunchedEffect(selectedId, banners) { if (selectedId != null && banners.none { it.id == selectedId }) vm.selected.value = null }
    LaunchedEffect(groupIds, groupList) { if (groupIds != null && groupList == null) vm.group.value = null }
    if (filterSheet) MapFilterSheet(mapFilters, auth.signedIn, showOffline = !online, onShowOffline = { vm.setOnline(!it) }, onDismiss = { filterSheet = false }) { context.container.settings.setMapFilters(it) }
}

/** The sheet's drag handle (Material 3 BottomSheetDefaults.DragHandle: 4 dp bar with 22 dp above and below). */
private val SHEET_HANDLE = 48.dp

/** A slimmer drag handle for windows with little height: the same 32x4 dp bar with 8 dp above and below. */
private val SHEET_HANDLE_SHORT = 20.dp

@Composable
private fun ShortDragHandle() {
    Surface(
        Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
        shape = MaterialTheme.shapes.extraLarge,
    ) { Box(Modifier.size(width = 32.dp, height = 4.dp)) }
}

/** The Map tab's round buttons (website .mv-fab: 48 px). */
private val MAP_FAB = 48.dp

/** The banner list's height in the phone sheet. */
private val LIST_HEIGHT = 520.dp

/** How long the camera must be still (and no finger on the map) before markers regroup and banners load. */
private const val SETTLE_MS = 250L

private fun report(mv: MapView, vm: MapViewModel) {
    val box = mv.boundingBox ?: return
    if (mv.width == 0) return
    vm.onArea(
        BannerQuery.Bounds(minLat = box.latSouth, maxLat = box.latNorth, minLng = box.lonWest, maxLng = box.lonEast),
        mv.mapCenter.latitude, mv.mapCenter.longitude,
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
                androidx.compose.material3.TextButton(onClick = { set(MapFilters(status = "all")); if (showOffline) onShowOffline(false) }) { Text(t("Reset")) }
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

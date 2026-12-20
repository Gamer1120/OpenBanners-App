package org.openbanners.app.ui.detail

import android.view.MotionEvent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import org.openbanners.app.data.BannerDetail
import org.openbanners.app.ui.map.OsmMap
import org.openbanners.app.ui.map.StackBadge
import org.openbanners.app.ui.map.StackLayout
import org.openbanners.app.ui.map.clusterPillWidthDp
import org.openbanners.app.ui.map.finishMarker
import org.openbanners.app.ui.map.missionColors
import org.openbanners.app.ui.map.missionStartMarker
import org.openbanners.app.ui.map.sameSpot
import org.openbanners.app.ui.map.stackMarker
import org.openbanners.app.ui.map.startClusterMarker
import org.openbanners.app.ui.map.waypointMarker
import org.osmdroid.events.MapListener
import org.osmdroid.events.ScrollEvent
import org.osmdroid.events.ZoomEvent
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.FolderOverlay
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline

/**
 * The banner route like the website's banner page (bannerDetails/RouteMap.jsx): each mission in its rainbow
 * colour, grey dashed links between missions, numbered starts (mission 1 green) and a checkered finish flag.
 * Missions starting at one portal share a stacked marker; starts that would overlap at this zoom merge into a
 * pill that zooms in when tapped; every mission's waypoints show from zoom 15 near the view. With a
 * [selectedMission] its line is wider, the others fade, its waypoints and start always show.
 * Any-order missions keep a dashed line (app addition).
 */
@Composable
fun RouteMap(
    detail: BannerDetail,
    dark: Boolean,
    modifier: Modifier = Modifier,
    interactive: Boolean = true,
    selectedMission: Int = -1,
    onMissionClick: (Int) -> Unit = {},
    onPortalClick: ((RoutePortal) -> Unit)? = null,
    onMapCreated: (MapView) -> Unit = {},
) {
    val context = LocalContext.current
    val missions = remember(detail) { detail.orderedMissions }
    val positions = remember(missions) {
        missions.map { m -> m.steps.mapNotNull { s -> s.poi?.takeIf { it.hasLocation }?.let { it.latitude!! to it.longitude!! } } }
    }
    val colors = remember(missions) { missionColors(missions.size) }
    // Titles in the same order as positions (steps with a location only).
    val portalTitles = remember(missions) { missions.map { m -> m.steps.mapNotNull { s -> s.poi?.takeIf { it.hasLocation }?.title } } }
    val groups = remember(positions) { StartMarkers.groupStartMarkers(positions) }
    // Bumped (debounced) after zooming or panning, so clusters and waypoints follow the view.
    val viewTick = remember { mutableIntStateOf(0) }
    val bump = remember { Runnable { viewTick.intValue++ } }
    val layers = remember { mutableStateOf<Pair<FolderOverlay, FolderOverlay>?>(null) }
    val shownSelection = remember { mutableIntStateOf(-1) }
    OsmMap(
        modifier = modifier,
        dark = dark,
        onCreated = { mv ->
            if (!interactive) {
                mv.setMultiTouchControls(false)
                mv.isFlingEnabled = false
            }
            layers.value = FolderOverlay() to FolderOverlay()
            mv.overlays.add(layers.value!!.first)
            mv.overlays.add(layers.value!!.second)
            onMapCreated(mv)
            mv.addMapListener(object : MapListener {
                override fun onScroll(event: ScrollEvent?): Boolean { mv.removeCallbacks(bump); mv.postDelayed(bump, 150); return false }
                override fun onZoom(event: ZoomEvent?): Boolean { mv.removeCallbacks(bump); mv.postDelayed(bump, 150); return false }
            })
            val all = positions.flatten().map { GeoPoint(it.first, it.second) }
            if (all.isNotEmpty()) {
                // Fit the route once the map has a size: osmdroid's zoomToBoundingBox never returns on a 0x0 view,
                // and in the banner page's list the first layout can come before the map is measured.
                fun fit(): Boolean {
                    if (mv.width <= 0 || mv.height <= 0) return false
                    if (all.size == 1) {
                        mv.controller.setZoom(16.0); mv.controller.setCenter(all[0])
                    } else {
                        mv.zoomToBoundingBox(org.openbanners.app.ui.map.ClusterZoom.safeBox(all).increaseByScale(1.25f), false, 48)
                    }
                    viewTick.intValue++
                    return true
                }
                mv.addOnLayoutChangeListener(object : android.view.View.OnLayoutChangeListener {
                    override fun onLayoutChange(v: android.view.View, l: Int, t: Int, r: Int, b: Int, ol: Int, ot: Int, or: Int, ob: Int) {
                        if (fit()) v.removeOnLayoutChangeListener(this)
                    }
                })
            } else {
                detail.startLatitude?.let { lat -> mv.controller.setZoom(15.0); mv.controller.setCenter(GeoPoint(lat, detail.startLongitude ?: 0.0)) }
            }
        },
        update = { mv ->
            viewTick.intValue // read: redraw after zooming or panning
            val (lines, marks) = layers.value ?: return@OsmMap
            // A mission picked that isn't fully in view: show it (website, once per selection).
            if (selectedMission != shownSelection.intValue) {
                shownSelection.intValue = selectedMission
                val pts = positions.getOrNull(selectedMission).orEmpty()
                val box = mv.boundingBox
                if (pts.size > 1 && mv.width > 0 && !pts.all { box.contains(it.first, it.second) }) {
                    mv.zoomToBoundingBox(org.openbanners.app.ui.map.ClusterZoom.safeBox(pts.map { GeoPoint(it.first, it.second) }).increaseByScale(1.3f), true, 48)
                }
            }
            drawRoute(mv, context, lines, marks, missions.map { it.type == "anyOrder" }, missions.map { it.title }, positions, colors, groups, selectedMission, onMissionClick,
                portalTitles, onPortalClick)
            mv.invalidate()
        },
    )
}

private fun drawRoute(
    mv: MapView,
    context: android.content.Context,
    lines: FolderOverlay,
    marks: FolderOverlay,
    anyOrder: List<Boolean>,
    titles: List<String?>,
    positions: List<List<Pair<Double, Double>>>,
    colors: List<Int>,
    groups: List<StartMarkers.Group>,
    selected: Int,
    onMissionClick: (Int) -> Unit,
    portalTitles: List<List<String?>>,
    onPortalClick: ((RoutePortal) -> Unit)?,
) {
    lines.items.clear()
    marks.items.clear()
    val density = context.resources.displayMetrics.density
    val zoom = mv.zoomLevelDouble
    val laidOut = mv.width > 0
    // The view plus half its size on every side (website bounds.pad(0.5)).
    val area = if (laidOut) mv.boundingBox.increaseByScale(2f) else null
    fun inView(p: Pair<Double, Double>) = area == null || area.contains(p.first, p.second)
    fun geo(p: Pair<Double, Double>) = GeoPoint(p.first, p.second)

    // Links from one mission's last portal to the next mission's start.
    positions.forEachIndexed { index, pts ->
        val next = positions.getOrNull(index + 1)?.firstOrNull() ?: return@forEachIndexed
        val last = pts.lastOrNull() ?: return@forEachIndexed
        lines.add(Polyline(mv).apply {
            setPoints(listOf(geo(last), geo(next)))
            outlinePaint.color = 0xB3666666.toInt()
            outlinePaint.strokeWidth = 2f * density
            outlinePaint.pathEffect = android.graphics.DashPathEffect(floatArrayOf(4 * density, 6 * density), 0f)
            setOnClickListener { _, _, _ -> false }
        })
    }
    val lineDp = if (zoom < 12) 3f else 4f
    positions.forEachIndexed { index, pts ->
        if (pts.size < 2) return@forEachIndexed
        val faded = selected >= 0 && selected != index
        lines.add(Polyline(mv).apply {
            setPoints(pts.map(::geo))
            outlinePaint.color = (colors[index] and 0x00FFFFFF) or (if (faded) 0x73000000 else 0xE6000000.toInt())
            outlinePaint.strokeWidth = (if (selected == index) 6f else lineDp) * density
            outlinePaint.strokeCap = android.graphics.Paint.Cap.ROUND
            outlinePaint.strokeJoin = android.graphics.Paint.Join.ROUND
            if (anyOrder[index]) outlinePaint.pathEffect = android.graphics.DashPathEffect(floatArrayOf(18f, 14f), 0f)
            setOnClickListener { _, _, _ -> onMissionClick(index); true }
        })
    }

    // Waypoints (not the start, which has its own marker): every mission's from zoom 15 near the view,
    // the selected mission's always.
    fun portal(mission: Int, step: Int, p: Pair<Double, Double>, finish: Boolean = false) =
        RoutePortal(mission, step, portalTitles.getOrNull(mission)?.getOrNull(step), p.first, p.second, finish)
    fun waypoint(mission: Int, step: Int, p: Pair<Double, Double>, color: Int, big: Boolean, icons: MutableMap<Int, android.graphics.drawable.Drawable>) =
        marks.add(Marker(mv).apply {
            position = geo(p)
            icon = icons.getOrPut(color) { waypointMarker(context, color, big) }
            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
            infoWindow = null
            // Tap: the portal with ways to get there (website popup "Open in maps app").
            setOnMarkerClickListener { _, _ -> onPortalClick?.let { it(portal(mission, step, p)); true } ?: false }
        })
    if (selected < 0 && zoom >= StartMarkers.WAYPOINTS_FROM_ZOOM) {
        val icons = HashMap<Int, android.graphics.drawable.Drawable>()
        positions.forEachIndexed { index, pts -> pts.forEachIndexed { step, p -> if (step > 0 && inView(p)) waypoint(index, step, p, colors[index], false, icons) } }
    }
    positions.getOrNull(selected)?.let { pts ->
        val icons = HashMap<Int, android.graphics.drawable.Drawable>()
        pts.forEachIndexed { step, p -> if (step > 0) waypoint(selected, step, p, colors[selected], true, icons) }
    }

    // Start markers: stacked per portal, merged into a pill where they'd overlap; the selected one stays alone.
    val clusters = StartMarkers.clusterStartGroups(
        groups,
        project = { p -> if (!laidOut) null else mv.projection.toPixels(geo(p), null).let { it.x / density.toDouble() to it.y / density.toDouble() } },
        reach = StartMarkers.clusterReach(positions.size),
        keepAlone = { selected in it.indexes },
    )
    data class Placed(val z: Int, val marker: Marker)
    val placed = mutableListOf<Placed>()
    // Every start marker drawn: where it sits and how wide it is (dp), so the finish flag can step aside.
    val startBoxes = mutableListOf<Pair<Pair<Double, Double>, Float>>()
    val finish = positions.lastOrNull { it.isNotEmpty() }?.last()
    for (cluster in clusters) {
        val first = cluster.indexes.first()
        val z = if (first == 0) 1000 else 500 - first
        if (cluster.groups.size > 1) {
            if (!inView(cluster.position)) continue
            val label = StartMarkers.clusterLabel(cluster.indexes)
            startBoxes += cluster.position to clusterPillWidthDp(label)
            placed += Placed(z, Marker(mv).apply {
                position = geo(cluster.position)
                icon = startClusterMarker(context, label, colors[first], first == 0)
                setAnchor(0.5f, 12f / 26f)
                infoWindow = null
                setOnMarkerClickListener { _, map ->
                    // Zoom in until the starts separate (website fitBounds, padding 56, max zoom 18).
                    val starts = cluster.indexes.mapNotNull { positions[it].firstOrNull() }.map(::geo)
                    if (starts.size > 1) map.zoomToBoundingBox(org.openbanners.app.ui.map.ClusterZoom.safeBox(starts).increaseByScale(1.4f), true, (56 * density).toInt(), 18.0, 500L)
                    else map.controller.animateTo(starts.first(), minOf(18.0, map.zoomLevelDouble + 2), 500L)
                    true
                }
            })
            continue
        }
        val group = cluster.groups.single()
        if (!inView(group.position) && selected !in group.indexes) continue
        val isSelected = selected in group.indexes
        val marker = if (group.indexes.size == 1) {
            val index = group.indexes.single()
            Marker(mv).apply {
                icon = missionStartMarker(context, index, colors[index], index == selected)
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                title = titles[index]
                infoWindow = null
                setOnMarkerClickListener { _, _ -> onMissionClick(index); true }
            }
        } else {
            val badges = StartMarkers.startBadges(group.indexes)
            val hasRange = badges.any { it.indexes.size > 1 }
            startBoxes += group.position to StackLayout.widthDp(hasRange)
            StackStartMarker(mv, badges.size, density) { badgeIndex ->
                onMissionClick(StartMarkers.pickBadgeMission(badges[badgeIndex].indexes, selected))
            }.apply {
                icon = stackMarker(context, badges.map { b ->
                    val sel = selected in b.indexes
                    StackBadge(b.label, colors[if (sel) selected else b.indexes.first()], b.indexes.first() == 0, sel, b.indexes.size > 1)
                })
                setAnchor(0.5f, StackLayout.TOP_ANCHOR_DP / StackLayout.heightDp(badges.size))
                infoWindow = null
            }
        }
        marker.position = geo(group.position)
        if (group.indexes.size == 1) startBoxes += group.position to (if (isSelected) 30f else 22f)
        placed += Placed(if (isSelected) 1200 else z, marker)
    }
    placed.sortedBy { it.z }.forEach { marks.add(it.marker) }

    finish?.let { end ->
        // A start marker the flag would cover: on the same portal (website), or here also one it overlaps on screen.
        val endPx = if (laidOut) mv.projection.toPixels(geo(end), null) else null
        val under = startBoxes.firstOrNull { (pos, _) -> sameSpot(pos, end) } ?: startBoxes.firstOrNull { (pos, width) ->
            if (endPx == null) return@firstOrNull false
            val p = mv.projection.toPixels(geo(pos), null)
            kotlin.math.abs(p.x - endPx.x) / density < width / 2 + 11 && kotlin.math.abs(p.y - endPx.y) / density < 22
        }
        marks.add(Marker(mv).apply {
            position = geo(under?.first ?: end)
            icon = finishMarker(context)
            // Up-right of that start marker, past its right edge when it is a wider stack or pill.
            if (under != null) setAnchor((-3f - (under.second - 22f) / 2f) / 22f, 25f / 22f) else setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
            infoWindow = null
            val lastMission = positions.indexOfLast { it.isNotEmpty() }
            setOnMarkerClickListener { _, _ ->
                onPortalClick?.let { it(portal(lastMission, positions[lastMission].lastIndex, end, finish = true)); true } ?: false
            }
        })
    }
}

/** A portal tapped on the route map: [step] counts steps that have a location. */
data class RoutePortal(val mission: Int, val step: Int, val title: String?, val latitude: Double, val longitude: Double, val finish: Boolean)

/** A stacked start marker: a tap picks the badge under the finger (badges are 18 dp apart from the top). */
private class StackStartMarker(mv: MapView, private val badgeCount: Int, private val density: Float, private val onBadge: (Int) -> Unit) : Marker(mv) {
    override fun onSingleTapConfirmed(event: MotionEvent, mapView: MapView): Boolean {
        if (!hitTest(event, mapView)) return false
        val anchor = mapView.projection.toPixels(position, null)
        val top = anchor.y - StackLayout.TOP_ANCHOR_DP * density
        val index = ((event.y - top) / (StackLayout.STEP_DP * density)).toInt().coerceIn(0, badgeCount - 1)
        onBadge(index)
        return true
    }
}


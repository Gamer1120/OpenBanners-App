package org.openbanners.app.ui.detail

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import org.openbanners.app.data.BannerDetail
import org.openbanners.app.ui.map.OsmMap
import org.openbanners.app.ui.map.finishMarker
import org.openbanners.app.ui.map.missionColors
import org.openbanners.app.ui.map.missionStartMarker
import org.openbanners.app.ui.map.sameSpot
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline

/**
 * The banner route like the website's banner page (bannerDetails/RouteMap.jsx): each mission in its rainbow
 * colour, grey dashed links between missions, numbered starts (mission 1 green) and a checkered finish flag.
 * Any-order missions keep a dashed line (app addition).
 */
@Composable
fun RouteMap(detail: BannerDetail, dark: Boolean, modifier: Modifier = Modifier, interactive: Boolean = true, onMissionClick: (Int) -> Unit = {}) {
    val context = LocalContext.current
    val missions = remember(detail) { detail.orderedMissions }
    OsmMap(
        modifier = modifier,
        dark = dark,
        onCreated = { mv ->
            if (!interactive) {
                mv.setMultiTouchControls(false)
                mv.isFlingEnabled = false
            }
            val density = context.resources.displayMetrics.density
            val colors = missionColors(missions.size)
            val positions = missions.map { m -> m.steps.mapNotNull { s -> s.poi?.takeIf { it.hasLocation }?.let { GeoPoint(it.latitude!!, it.longitude!!) } } }
            val all = positions.flatten()
            // Links from one mission's last portal to the next mission's start (website connectors).
            positions.forEachIndexed { index, pts ->
                val next = positions.getOrNull(index + 1)?.firstOrNull() ?: return@forEachIndexed
                val last = pts.lastOrNull() ?: return@forEachIndexed
                mv.overlays.add(Polyline(mv).apply {
                    setPoints(listOf(last, next))
                    outlinePaint.color = 0xB3666666.toInt()
                    outlinePaint.strokeWidth = 2f * density
                    outlinePaint.pathEffect = android.graphics.DashPathEffect(floatArrayOf(4 * density, 6 * density), 0f)
                    setOnClickListener { _, _, _ -> false }
                })
            }
            positions.forEachIndexed { index, pts ->
                if (pts.size < 2) return@forEachIndexed
                mv.overlays.add(Polyline(mv).apply {
                    setPoints(pts)
                    outlinePaint.color = (colors[index] and 0x00FFFFFF) or 0xE6000000.toInt()
                    outlinePaint.strokeWidth = 4f * density
                    outlinePaint.strokeCap = android.graphics.Paint.Cap.ROUND
                    outlinePaint.strokeJoin = android.graphics.Paint.Join.ROUND
                    if (missions[index].type == "anyOrder") outlinePaint.pathEffect = android.graphics.DashPathEffect(floatArrayOf(18f, 14f), 0f)
                    setOnClickListener { _, _, _ -> onMissionClick(index); true }
                })
            }
            // Later markers draw on top: highest numbers first, mission 1 last.
            positions.indices.reversed().forEach { index ->
                val start = positions[index].firstOrNull() ?: return@forEach
                mv.overlays.add(Marker(mv).apply {
                    position = start
                    icon = missionStartMarker(context, index, colors[index])
                    setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                    title = missions[index].title
                    setOnMarkerClickListener { _, _ -> onMissionClick(index); true }
                })
            }
            all.lastOrNull()?.let { end ->
                val shifted = positions.any { p -> p.firstOrNull()?.let { sameSpot(it.latitude to it.longitude, end.latitude to end.longitude) } == true }
                mv.overlays.add(Marker(mv).apply {
                    position = end
                    icon = finishMarker(context)
                    if (shifted) setAnchor(-3f / 22f, 25f / 22f) else setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                    infoWindow = null
                    setOnMarkerClickListener { _, _ -> false }
                })
            }
            if (all.isNotEmpty()) {
                mv.addOnFirstLayoutListener { _, _, _, _, _ ->
                    if (all.size == 1) {
                        mv.controller.setZoom(16.0); mv.controller.setCenter(all[0])
                    } else {
                        mv.zoomToBoundingBox(BoundingBox.fromGeoPointsSafe(all).increaseByScale(1.25f), false, 48)
                    }
                }
            } else {
                detail.startLatitude?.let { lat -> mv.controller.setZoom(15.0); mv.controller.setCenter(GeoPoint(lat, detail.startLongitude ?: 0.0)) }
            }
        },
    )
}

package org.openbanners.app.ui.detail

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import org.openbanners.app.data.BannerDetail
import org.openbanners.app.ui.map.OsmMap
import org.openbanners.app.ui.map.labelMarker
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline

/** The banner route: one line per mission (alternating colours), numbered mission starts. */
@Composable
fun RouteMap(detail: BannerDetail, dark: Boolean, modifier: Modifier = Modifier, interactive: Boolean = true, onMissionClick: (Int) -> Unit = {}) {
    val context = LocalContext.current
    val primary = MaterialTheme.colorScheme.primary.toArgb()
    val onPrimary = MaterialTheme.colorScheme.onPrimary.toArgb()
    val secondary = MaterialTheme.colorScheme.secondary.toArgb()
    val tertiary = MaterialTheme.colorScheme.tertiary.toArgb()
    val missions = remember(detail) { detail.orderedMissions }
    OsmMap(
        modifier = modifier,
        dark = dark,
        onCreated = { mv ->
            if (!interactive) {
                mv.setMultiTouchControls(false)
                mv.isFlingEnabled = false
            }
            val all = mutableListOf<GeoPoint>()
            missions.forEachIndexed { index, mission ->
                val pts = mission.steps.mapNotNull { s -> s.poi?.takeIf { it.hasLocation }?.let { GeoPoint(it.latitude!!, it.longitude!!) } }
                if (pts.isEmpty()) return@forEachIndexed
                all += pts
                val line = Polyline(mv).apply {
                    setPoints(pts)
                    outlinePaint.color = if (index % 2 == 0) secondary else tertiary
                    outlinePaint.strokeWidth = 5f * context.resources.displayMetrics.density
                    outlinePaint.strokeCap = android.graphics.Paint.Cap.ROUND
                    if (mission.type == "anyOrder") outlinePaint.pathEffect = android.graphics.DashPathEffect(floatArrayOf(18f, 14f), 0f)
                    setOnClickListener { _, _, _ -> onMissionClick(index); true }
                }
                mv.overlays.add(line)
            }
            missions.forEachIndexed { index, mission ->
                val start = mission.steps.firstNotNullOfOrNull { s -> s.poi?.takeIf { it.hasLocation } } ?: return@forEachIndexed
                val marker = Marker(mv).apply {
                    position = GeoPoint(start.latitude!!, start.longitude!!)
                    icon = labelMarker(context, (index + 1).toString(), primary, onPrimary, 24f)
                    setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                    title = mission.title
                    setOnMarkerClickListener { _, _ -> onMissionClick(index); true }
                }
                mv.overlays.add(marker)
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

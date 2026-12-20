package org.openbanners.app.ui.rerouter

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import org.openbanners.app.rerouter.GeneratedRoute
import org.openbanners.app.ui.map.OsmMap
import org.openbanners.app.ui.map.labelMarker
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline

/** Preview map of a reroute: one line per mission, a dot per portal, numbered mission starts (BannerMarkers). */
@Composable
fun RerouteMap(route: GeneratedRoute?, dark: Boolean, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val primary = MaterialTheme.colorScheme.primary.toArgb()
    val onPrimary = MaterialTheme.colorScheme.onPrimary.toArgb()
    val secondary = MaterialTheme.colorScheme.secondary.toArgb()
    val tertiary = MaterialTheme.colorScheme.tertiary.toArgb()
    val surface = MaterialTheme.colorScheme.surface.toArgb()
    val drawn = remember { arrayOfNulls<String>(1) }
    val density = context.resources.displayMetrics.density

    fun draw(mv: MapView) {
        val key = route?.let { it.id + ":" + it.portalOrder.joinToString(",") } ?: "none"
        if (drawn[0] == key) return
        drawn[0] = key
        mv.overlays.clear()
        if (route == null || route.missions.isEmpty()) {
            mv.controller.setZoom(3.0)
            mv.controller.setCenter(GeoPoint(30.0, 0.0))
            return
        }
        val all = ArrayList<GeoPoint>()
        var previousEnd: GeoPoint? = null
        route.missions.forEachIndexed { index, mission ->
            val points = mission.portals.map { GeoPoint(it.latitude, it.longitude) }
            if (points.isEmpty()) return@forEachIndexed
            all += points
            val line = Polyline(mv).apply {
                setPoints(listOfNotNull(previousEnd) + points)
                outlinePaint.color = if (index % 2 == 0) secondary else tertiary
                outlinePaint.strokeWidth = 4f * density
                outlinePaint.strokeCap = android.graphics.Paint.Cap.ROUND
            }
            mv.overlays.add(line)
            previousEnd = points.last()
        }
        route.missions.forEach { mission ->
            mission.portals.drop(1).forEach { portal ->
                mv.overlays.add(Marker(mv).apply {
                    position = GeoPoint(portal.latitude, portal.longitude)
                    icon = labelMarker(context, "", surface, surface, 10f, stroke = secondary)
                    setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                    title = portal.title
                })
            }
        }
        route.missions.forEach { mission ->
            val start = mission.portals.firstOrNull() ?: return@forEach
            mv.overlays.add(Marker(mv).apply {
                position = GeoPoint(start.latitude, start.longitude)
                icon = labelMarker(context, mission.missionNumber.toString(), primary, onPrimary, 24f)
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                title = mission.title
                snippet = start.title
            })
        }
        val zoom = {
            if (all.size == 1) {
                mv.controller.setZoom(16.0)
                mv.controller.setCenter(all[0])
            } else {
                mv.zoomToBoundingBox(org.openbanners.app.ui.map.ClusterZoom.safeBox(all).increaseByScale(1.15f), false, (32 * density).toInt())
            }
        }
        if (mv.width > 0 && mv.height > 0) zoom() else mv.addOnFirstLayoutListener { _, _, _, _, _ -> zoom() }
    }

    OsmMap(
        modifier = modifier,
        dark = dark,
        interceptParentScroll = true,
        onCreated = { mv -> draw(mv) },
        update = { mv -> draw(mv) },
    )
}

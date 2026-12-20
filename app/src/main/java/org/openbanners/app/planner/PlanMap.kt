package org.openbanners.app.planner

import android.graphics.DashPathEffect
import android.graphics.Paint
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import org.openbanners.app.ui.map.OsmMap
import org.openbanners.app.ui.map.labelMarker
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline

private const val OUT = 0xFF9AA0A6.toInt()
private const val WALK = 0xFF666666.toInt()
private const val HERE = 0xFF1A73E8.toInt()
private const val WHITE = 0xFFFFFFFF.toInt()

private class PlanMapHolder {
    var drawn: Any? = null
    var fitKey: String? = null
    var fly = 0
}

/** Colour of a mission in the plan: the banner page's rainbow by mission number (missionColors). */
internal fun missionColor(mission: PlanMission, count: Int): Int =
    Color.hsl(MissionPlans.missionHue(mission.number, count), 0.8f, 0.42f).toArgb()

private fun GeoPointOf(p: LatLng) = GeoPoint(p.latitude, p.longitude)

/**
 * Map of a Mission Day plan (PlanMap.jsx): planned missions in their rainbow colour with a white edge and a start
 * numbered by your order, the others a quiet grey layer with their banner number, dashed walks between planned
 * missions in plan order. Tap a start to pick the mission ([onSelect]).
 */
@Composable
fun PlanMap(
    missions: List<PlanMission>,
    items: List<PlanItem>,
    here: LatLng?,
    flyRequest: Int,
    dark: Boolean,
    onSelect: (PlanMission) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val select by rememberUpdatedState(onSelect)
    val holder = remember { PlanMapHolder() }
    val density = context.resources.displayMetrics.density
    OsmMap(modifier = modifier, dark = dark, interceptParentScroll = true, update = { mv ->
        val key = Triple(missions, items, here)
        if (holder.drawn != key) {
            holder.drawn = key
            draw(mv, missions, items, here, density) { select(it) }
        }
        val points = missions.flatMap { it.path }
        val fitKey = missions.map { it.bannerId }.distinct().joinToString("|")
        if (points.isNotEmpty() && holder.fitKey != fitKey) {
            holder.fitKey = fitKey
            fit(mv, points.map(::GeoPointOf), density)
        }
        if (flyRequest != holder.fly) {
            holder.fly = flyRequest
            if (here != null) mv.controller.animateTo(GeoPointOf(here), maxOf(mv.zoomLevelDouble, 16.0), 600L)
        }
    })
}

private fun fit(mv: MapView, points: List<GeoPoint>, density: Float) {
    val go = {
        if (points.size == 1) {
            mv.controller.setZoom(16.0)
            mv.controller.setCenter(points[0])
        } else {
            mv.zoomToBoundingBox(org.openbanners.app.ui.map.ClusterZoom.safeBox(points), false, (24 * density).toInt(), 16.0, null)
        }
    }
    if (mv.width > 0 && mv.height > 0) go() else mv.addOnFirstLayoutListener { _, _, _, _, _ -> go() }
}

private fun draw(mv: MapView, missions: List<PlanMission>, items: List<PlanItem>, here: LatLng?, density: Float, onSelect: (PlanMission) -> Unit) {
    val context = mv.context
    mv.overlays.clear()
    val order = HashMap<String, Pair<Int, Boolean>>()
    items.forEachIndexed { index, item -> order[item.missionId] = index to item.done }
    val counts = missions.groupBy { it.bannerId }.mapValues { (_, list) -> list.maxOf { it.number } }
    fun colorOf(m: PlanMission) = missionColor(m, counts[m.bannerId] ?: 1)
    fun line(points: List<LatLng>, color: Int, widthDp: Float, alpha: Float, dashed: Boolean = false) = Polyline(mv).apply {
        setPoints(points.map(::GeoPointOf))
        outlinePaint.color = color
        outlinePaint.alpha = (alpha * 255).toInt().coerceIn(0, 255)
        outlinePaint.strokeWidth = widthDp * density
        outlinePaint.strokeCap = Paint.Cap.ROUND
        outlinePaint.strokeJoin = Paint.Join.ROUND
        if (dashed) outlinePaint.pathEffect = DashPathEffect(floatArrayOf(4 * density, 6 * density), 0f)
        infoWindow = null
        setOnClickListener { _, _, _ -> false }
    }
    // Not added: thin grey lines underneath. Added: rainbow on top with a white edge; done ones dimmed.
    val sorted = missions.sortedBy { if (order.containsKey(it.id)) 1 else 0 }
    for (m in sorted) {
        if (m.path.size < 2) continue
        val planned = order[m.id]
        if (planned == null) {
            mv.overlays.add(line(m.path, OUT, 2.5f, 0.75f))
        } else {
            val opacity = if (planned.second) 0.4f else 1f
            mv.overlays.add(line(m.path, WHITE, 8f, opacity * 0.85f))
            mv.overlays.add(line(m.path, colorOf(m), 5f, opacity))
        }
    }
    // The walks between planned missions, in your order.
    val byId = missions.associateBy { it.id }
    for (index in 0 until items.size - 1) {
        val from = byId[items[index].missionId]?.end
        val to = byId[items[index + 1].missionId]?.start
        if (from != null && to != null) mv.overlays.add(line(listOf(from, to), WALK, 2f, 0.8f, dashed = true))
    }
    for (m in sorted) {
        val start = m.start ?: continue
        val planned = order[m.id]
        val marker = Marker(mv).apply {
            position = GeoPointOf(start)
            icon = if (planned != null) labelMarker(context, (planned.first + 1).toString(), colorOf(m), WHITE, 26f)
            else labelMarker(context, m.number.toString(), OUT, WHITE, 18f)
            if (planned?.second == true) alpha = 0.55f
            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
            infoWindow = null
            setOnMarkerClickListener { _, _ -> onSelect(m); true }
        }
        mv.overlays.add(marker)
    }
    if (here != null) {
        mv.overlays.add(Marker(mv).apply {
            position = GeoPointOf(here)
            icon = labelMarker(context, "", HERE, WHITE, 18f)
            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
            infoWindow = null
            setOnMarkerClickListener { _, _ -> true }
        })
    }
    mv.invalidate()
}

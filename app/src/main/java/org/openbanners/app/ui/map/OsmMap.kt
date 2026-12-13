package org.openbanners.app.ui.map

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.view.MotionEvent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.graphics.toArgb
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase
import org.osmdroid.tileprovider.tilesource.ITileSource
import org.osmdroid.util.MapTileIndex
import org.openbanners.app.data.MapLayer
import org.openbanners.app.container
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView

/** Darkens OSM tiles for dark mode (like the website's dark tile filter). */
fun darkTilesFilter(): ColorMatrixColorFilter {
    val m = ColorMatrix().apply { setSaturation(0.35f) }
    val invert = ColorMatrix(floatArrayOf(
        -0.85f, 0f, 0f, 0f, 235f,
        0f, -0.85f, 0f, 0f, 235f,
        0f, 0f, -0.85f, 0f, 245f,
        0f, 0f, 0f, 1f, 0f,
    ))
    m.postConcat(invert)
    return ColorMatrixColorFilter(m)
}

/**
 * osmdroid MapView with lifecycle handling. [interceptParentScroll]: when the map sits inside a scrolling list,
 * keep touch gestures for the map.
 */
/** Esri tiles use {z}/{y}/{x}, like the website's Streets and Satellite layers (src/mapLayers.js). */
private class EsriTiles(name: String, service: String) : OnlineTileSourceBase(name, 0, 19, 256, "", arrayOf("https://server.arcgisonline.com/ArcGIS/rest/services/$service/MapServer/tile/")) {
    override fun getTileURLString(index: Long): String = baseUrl + MapTileIndex.getZoom(index) + "/" + MapTileIndex.getY(index) + "/" + MapTileIndex.getX(index)
}

private val ESRI_STREETS: ITileSource = EsriTiles("EsriWorldStreetMap", "World_Street_Map")
private val ESRI_IMAGERY: ITileSource = EsriTiles("EsriWorldImagery", "World_Imagery")

fun tileSourceFor(layer: MapLayer): ITileSource = when (layer) {
    MapLayer.STREETS -> ESRI_STREETS
    MapLayer.SATELLITE -> ESRI_IMAGERY
    else -> TileSourceFactory.MAPNIK
}

/** Dark tiles: the "Dark" layer, or "Automatic" in dark theme. */
fun darkTiles(layer: MapLayer, darkTheme: Boolean) = layer == MapLayer.DARK || (layer == MapLayer.AUTO && darkTheme)

@Composable
fun OsmMap(
    modifier: Modifier = Modifier,
    dark: Boolean,
    layer: MapLayer? = null,
    interceptParentScroll: Boolean = false,
    onCreated: (MapView) -> Unit = {},
    update: (MapView) -> Unit = {},
) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val mapView = remember {
        MapView(context).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
            isTilesScaledToDpi = true
            minZoomLevel = 3.0
            maxZoomLevel = 19.5
            isVerticalMapRepetitionEnabled = false
            setScrollableAreaLimitLatitude(MapView.getTileSystem().maxLatitude, MapView.getTileSystem().minLatitude, 0)
            if (interceptParentScroll) {
                setOnTouchListener { v, event ->
                    if (event.action == MotionEvent.ACTION_DOWN || event.action == MotionEvent.ACTION_MOVE) v.parent?.requestDisallowInterceptTouchEvent(true)
                    false
                }
            }
            onCreated(this)
        }
    }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) mapView.onResume()
        onDispose {
            lifecycle.removeObserver(observer)
            mapView.onPause()
            mapView.onDetach()
        }
    }
    // clipToBounds: osmdroid draws tiles outside its own bounds (seen over the side panel on the unfolded Fold).
    val chosen = layer ?: LocalContext.current.container.settings.mapLayer.collectAsStateWithLifecycle().value
    AndroidView(factory = { mapView }, modifier = modifier.clipToBounds(), update = { mv ->
        val source = tileSourceFor(chosen)
        if (mv.tileProvider.tileSource.name() != source.name()) mv.setTileSource(source)
        mv.overlayManager.tilesOverlay.setColorFilter(if (darkTiles(chosen, dark)) darkTilesFilter() else null)
        update(mv)
        mv.invalidate()
    })
}

/** Round marker with a label (mission number or count), drawn as a bitmap for osmdroid. */
fun labelMarker(context: Context, label: String, fill: Int, text: Int, sizeDp: Float = 26f, stroke: Int = 0xFFFFFFFF.toInt()): BitmapDrawable {
    val density = context.resources.displayMetrics.density
    val size = (sizeDp * density).toInt().coerceAtLeast(8)
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    p.color = stroke
    c.drawCircle(size / 2f, size / 2f, size / 2f, p)
    p.color = fill
    c.drawCircle(size / 2f, size / 2f, size / 2f - 2 * density, p)
    if (label.isNotEmpty()) {
        p.color = text
        p.typeface = Typeface.DEFAULT_BOLD
        p.textAlign = Paint.Align.CENTER
        p.textSize = size * (if (label.length > 2) 0.34f else 0.44f)
        val y = size / 2f - (p.descent() + p.ascent()) / 2
        c.drawText(label, size / 2f, y, p)
    }
    return BitmapDrawable(context.resources, bmp)
}

/** Map status colours (website discoveryMap/mapStatus.js): To do amber, Done green, everything else blue. */
object MapStatusColors {
    const val TODO = 0xFFF2B63D.toInt()
    const val DONE = 0xFF35A853.toInt()
    const val NONE = 0xFF4D9FFF.toInt()
    fun of(listType: String?): Int = when (org.openbanners.app.data.ListType.fromApi(listType)) {
        org.openbanners.app.data.ListType.TODO -> TODO
        org.openbanners.app.data.ListType.DONE -> DONE
        else -> NONE
    }
}

/** A banner on the map: a plain status dot with a dark border and a thin white ring (website .mv-dot; 16 px, 26 px selected). */
fun statusDotMarker(context: Context, color: Int, selected: Boolean = false): BitmapDrawable {
    val density = context.resources.displayMetrics.density
    val dotDp = if (selected) 26f else 16f
    val ringDp = if (selected) 3f else 1.5f
    val size = ((dotDp + 2 * ringDp) * density).toInt()
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    val mid = size / 2f
    p.color = 0xD9FFFFFF.toInt()
    c.drawCircle(mid, mid, mid, p)
    p.color = 0xFF0E1216.toInt()
    c.drawCircle(mid, mid, mid - ringDp * density, p)
    p.color = color
    c.drawCircle(mid, mid, mid - (ringDp + if (selected) 4f else 2.5f) * density, p)
    return BitmapDrawable(context.resources, bmp)
}

/**
 * Nearby banners merged into one bubble: the count on a dark disc, ringed by a pie of their
 * statuses (website .mv-cluster: 30 / 36 / 42 px for under 10 / under 100 / more).
 */
fun clusterMarker(context: Context, todo: Int, done: Int, none: Int): BitmapDrawable {
    val density = context.resources.displayMetrics.density
    val count = todo + done + none
    val dotDp = if (count < 10) 30f else if (count < 100) 36f else 42f
    val ringDp = 1.5f
    val size = ((dotDp + 2 * ringDp) * density).toInt()
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    val mid = size / 2f
    p.color = 0xD9FFFFFF.toInt()
    c.drawCircle(mid, mid, mid, p)
    val inset = ringDp * density
    val oval = RectF(inset, inset, size - inset, size - inset)
    var start = -90f
    for ((n, color) in listOf(todo to MapStatusColors.TODO, done to MapStatusColors.DONE, none to MapStatusColors.NONE)) {
        if (n == 0) continue
        val sweep = 360f * n / count
        p.color = color
        c.drawArc(oval, start, sweep, true, p)
        start += sweep
    }
    p.color = 0xFF1D2329.toInt()
    c.drawCircle(mid, mid, mid - inset - 4 * density, p)
    p.color = 0xFFFFFFFF.toInt()
    p.typeface = Typeface.DEFAULT_BOLD
    p.textAlign = Paint.Align.CENTER
    p.textSize = 13 * density
    c.drawText(count.toString(), mid, mid - (p.descent() + p.ascent()) / 2, p)
    return BitmapDrawable(context.resources, bmp)
}

/** Checkered flag (Material "sports_score", the website's FINISH_FLAG_SVG) on a black disc with a white border, 22 dp. */
fun finishMarker(context: Context): BitmapDrawable {
    val density = context.resources.displayMetrics.density
    val size = (22 * density).toInt()
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    val mid = size / 2f
    p.color = 0xFFFFFFFF.toInt()
    c.drawCircle(mid, mid, mid, p)
    p.color = 0xFF111111.toInt()
    c.drawCircle(mid, mid, mid - 2.5f * density, p)
    val flag = androidx.core.graphics.PathParser.createPathFromPathData(
        "M11 6H9V4h2v2zm4-2h-2v2h2V4zM9 14h2v-2H9v2zm10-4V8h-2v2h2zm0 4v-2h-2v2h2zm-6 0h2v-2h-2v2zm6-10h-2v2h2V4zm-6 4V6h-2v2h2zM7 10V8h2V6H7V4H5v16h2v-8h2v-2H7zm8 2h2v-2h-2v2zm-4-2v2h2v-2h-2zM9 8v2h2V8H9zm4 2h2V8h-2v2zm2-4v2h2V6h-2z"
    )
    val scale = 13 * density / 24f
    c.translate(mid - 12 * scale, mid - 12 * scale)
    c.scale(scale, scale)
    p.color = 0xFFFFFFFF.toInt()
    c.drawPath(flag, p)
    return BitmapDrawable(context.resources, bmp)
}

/** The banner page's mission rainbow (website missionColors): hsl(i * 300 / count, 80%, 42%), as ARGB. */
fun missionColors(count: Int): List<Int> = List(count) { i ->
    androidx.compose.ui.graphics.Color.hsl(Math.round(i * 300.0 / maxOf(1, count)).toFloat(), 0.8f, 0.42f).toArgb()
}

/** Numbered mission start (website .mk-num, 22 dp): white with a border in the mission's colour; mission 1 green. */
fun missionStartMarker(context: Context, index: Int, color: Int): BitmapDrawable =
    if (index == 0) labelMarker(context, "1", 0xFF1E8E4E.toInt(), 0xFFFFFFFF.toInt(), 22f)
    else labelMarker(context, (index + 1).toString(), 0xFFFFFFFF.toInt(), 0xFF1B1B1F.toInt(), 22f, stroke = color)

/** Within ~15 m counts as the same portal (website SAME_SPOT_DEGREES), e.g. a finish on a start marker. */
fun sameSpot(a: Pair<Double, Double>, b: Pair<Double, Double>): Boolean =
    kotlin.math.abs(a.first - b.first) < 0.00015 && kotlin.math.abs(a.second - b.second) < 0.00015

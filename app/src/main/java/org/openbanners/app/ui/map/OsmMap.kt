package org.openbanners.app.ui.map

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Rect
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
import org.osmdroid.tileprovider.MapTileProviderBase
import org.osmdroid.tileprovider.MapTileProviderBasic
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.Projection
import org.metalev.multitouch.controller.MultiTouchController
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

/**
 * How much finer than the map zoom the tiles are (see [SharpTilesOverlay]): the nearest level for maps with labels,
 * one level finer for satellite photos, which have no text to shrink.
 */
fun extraDetailFor(layer: MapLayer) = if (layer == MapLayer.SATELLITE) 1.0 else 0.5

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
        MapPerf.refresh()
        SmoothMapView(context, NoRescaleTileProvider(context)).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
            isTilesScaledToDpi = true
            minZoomLevel = 3.0
            maxZoomLevel = 19.5
            isVerticalMapRepetitionEnabled = false
            setScrollableAreaLimitLatitude(MapView.getTileSystem().maxLatitude, MapView.getTileSystem().minLatitude, 0)
            // Tiles from the nearest zoom level rather than the one below (sharper on high-density screens).
            overlayManager.tilesOverlay = SharpTilesOverlay(tileProvider, context, isHorizontalMapRepetitionEnabled, isVerticalMapRepetitionEnabled)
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
        onDispose { lifecycle.removeObserver(observer) }
    }
    // Detach only when the map really leaves the screen. Tying it to the lifecycle owner above detached a map
    // that stayed on screen whenever the owner changed (e.g. back on the Map tab from a banner), leaving a
    // grey grid with no tiles or markers: osmdroid can't come back from onDetach().
    DisposableEffect(Unit) {
        onDispose {
            mapView.onPause()
            mapView.onDetach()
        }
    }
    // clipToBounds: osmdroid draws tiles outside its own bounds (seen over the side panel on the unfolded Fold).
    val chosen = layer ?: LocalContext.current.container.settings.mapLayer.collectAsStateWithLifecycle().value
    AndroidView(factory = { mapView }, modifier = modifier.clipToBounds(), update = { mv ->
        val source = tileSourceFor(chosen)
        if (mv.tileProvider.tileSource.name() != source.name()) mv.setTileSource(source)
        mv.overlayManager.tilesOverlay.setColorFilter(if (darkTiles(chosen, dark)) DARK_TILES else null)
        (mv.overlayManager.tilesOverlay as? SharpTilesOverlay)?.extraDetail = extraDetailFor(chosen)
        update(mv)
        mv.invalidate()
    })
}

private val DARK_TILES by lazy { darkTilesFilter() }

/**
 * osmdroid's tile provider without its synchronous cache rescaling. Each time a pinch crossed a whole zoom level,
 * osmdroid redrew every visible tile from the level before into new bitmaps, on the main thread with a software
 * canvas, mid-gesture (up to 16 bitmap draws per tile when zooming out), and requested tiles of a level
 * [SharpTilesOverlay] mostly doesn't draw. The overlay already fills gaps with cached tiles of the levels around
 * (scaled on the GPU while drawing), so this extra work only cost frames and pushed real tiles out of the cache.
 */
class NoRescaleTileProvider(context: Context) : MapTileProviderBasic(context.applicationContext) {
    override fun rescaleCache(pProjection: Projection, pNewZoomLevel: Double, pOldZoomLevel: Double, pViewPort: Rect) = Unit
}

/** The map view: knows when a finger is on it, and skips the layout pass osmdroid asks for on every zoom step. */
class SmoothMapView(context: Context, provider: MapTileProviderBase) : TimedMapView(context, provider) {
    /** A finger is on the map: a gesture is going on, so heavy work (regrouping markers, new banners) waits. */
    var touching = false
        private set
    private var zooming = false

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        touching = event.actionMasked != MotionEvent.ACTION_UP && event.actionMasked != MotionEvent.ACTION_CANCEL
        return super.dispatchTouchEvent(event)
    }

    /** The camera is still: no finger down and no zoom animation running. */
    val idle: Boolean get() = !touching && !isAnimating

    override fun setZoomLevel(aZoomLevel: Double): Double {
        zooming = true
        try { return super.setZoomLevel(aZoomLevel) } finally { zooming = false }
    }

    override fun setPositionAndScale(obj: Any?, aNewObjPosAndScale: MultiTouchController.PositionAndScale?, aTouchPoint: MultiTouchController.PointInfo?): Boolean {
        zooming = true
        try { return super.setPositionAndScale(obj, aNewObjPosAndScale, aTouchPoint) } finally { zooming = false }
    }

    // osmdroid requests a layout on every zoom step so views pinned to map positions follow. This map has none
    // (no child views), and in Compose each request re-measured the map's node, every frame of a pinch.
    override fun requestLayout() {
        if (zooming && childCount == 0 && isLaidOut) return
        super.requestLayout()
    }
}

/**
 * Marker bitmaps by look, made once and shared by every marker that looks the same. Drawing a fresh bitmap for each
 * marker on every rebuild (100 banners, several times per zoom) kept the main thread and the GC busy while zooming.
 */
class MarkerIcons(private val context: Context) {
    private val cache = HashMap<Any, BitmapDrawable>()
    private fun get(key: Any, make: () -> BitmapDrawable) = cache.getOrPut(key, make)
    fun statusDot(color: Int, selected: Boolean = false) = get(Triple("dot", color, selected)) { statusDotMarker(context, color, selected) }
    fun cluster(todo: Int, done: Int, none: Int) = get(listOf("cluster", todo, done, none)) { clusterMarker(context, todo, done, none) }
    fun missionStart(index: Int, color: Int) = get(Triple("start", index, color)) { missionStartMarker(context, index, color) }
    fun finish() = get("finish") { finishMarker(context) }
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
fun missionStartMarker(context: Context, index: Int, color: Int, selected: Boolean = false): BitmapDrawable = when {
    // Selected (.sel): 1.35x, filled with the mission's colour.
    selected -> labelMarker(context, (index + 1).toString(), color, 0xFFFFFFFF.toInt(), 30f)
    index == 0 -> labelMarker(context, "1", 0xFF1E8E4E.toInt(), 0xFFFFFFFF.toInt(), 22f)
    else -> labelMarker(context, (index + 1).toString(), 0xFFFFFFFF.toInt(), 0xFF1B1B1F.toInt(), 22f, stroke = color)
}

/** A waypoint dot: the mission's colour with a white ring (website CircleMarker radius 4; .mk-wp 9 px when selected). */
fun waypointMarker(context: Context, color: Int, selected: Boolean = false): BitmapDrawable {
    val density = context.resources.displayMetrics.density
    val dotDp = if (selected) 9f else 8f
    val size = ((dotDp + 3f) * density).toInt()
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    p.color = 0xFFFFFFFF.toInt()
    c.drawCircle(size / 2f, size / 2f, size / 2f, p)
    p.color = color
    c.drawCircle(size / 2f, size / 2f, dotDp / 2f * density, p)
    return BitmapDrawable(context.resources, bmp)
}

private fun badgeShape(c: Canvas, p: Paint, rect: RectF, density: Float, fill: Int, border: Int, text: Int, label: String, textSp: Float) {
    val r = rect.height() / 2
    p.style = Paint.Style.FILL
    p.color = border
    c.drawRoundRect(rect, r, r, p)
    val inset = 2.5f * density
    val inner = RectF(rect.left + inset, rect.top + inset, rect.right - inset, rect.bottom - inset)
    p.color = fill
    c.drawRoundRect(inner, r - inset, r - inset, p)
    p.color = text
    p.typeface = Typeface.DEFAULT_BOLD
    p.textAlign = Paint.Align.CENTER
    p.textSize = textSp * density
    c.drawText(label, rect.centerX(), rect.centerY() - (p.descent() + p.ascent()) / 2, p)
}

/** Badge layout of a stacked start marker: 20 dp badges, 18 dp apart; 44 dp wide when it has a range badge. */
object StackLayout {
    const val BADGE_DP = 20f
    const val STEP_DP = 18f
    const val TOP_ANCHOR_DP = 10f
    fun widthDp(hasRange: Boolean) = if (hasRange) 44f else 22f
    fun heightDp(badges: Int) = 22f + (badges - 1) * STEP_DP
}

/**
 * Several missions start at this portal: every number stacked in one marker, mission order downwards
 * (website .mk-stack); a run of 3+ is one range badge. [badges]: label, colour, first mission?, selected?
 */
fun stackMarker(context: Context, badges: List<StackBadge>): BitmapDrawable {
    val density = context.resources.displayMetrics.density
    val hasRange = badges.any { it.range }
    val w = (StackLayout.widthDp(hasRange) * density).toInt()
    val h = (StackLayout.heightDp(badges.size) * density).toInt()
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    fun draw(i: Int, b: StackBadge) {
        val bw = (if (b.range) w / density - 2 else StackLayout.BADGE_DP) * density
        val top = (1 + i * StackLayout.STEP_DP) * density
        val rect = RectF(w / 2f - bw / 2, top, w / 2f + bw / 2, top + StackLayout.BADGE_DP * density)
        when {
            b.selected -> badgeShape(c, p, rect, density, b.color, b.color, 0xFFFFFFFF.toInt(), b.label, 10f)
            b.first -> badgeShape(c, p, rect, density, 0xFF1E8E4E.toInt(), 0xFFFFFFFF.toInt(), 0xFFFFFFFF.toInt(), b.label, 10f)
            else -> badgeShape(c, p, rect, density, 0xFFFFFFFF.toInt(), b.color, 0xFF1B1B1F.toInt(), b.label, 10f)
        }
    }
    badges.forEachIndexed { i, b -> if (!b.selected) draw(i, b) }
    badges.forEachIndexed { i, b -> if (b.selected) draw(i, b) }
    return BitmapDrawable(context.resources, bmp)
}

data class StackBadge(val label: String, val color: Int, val first: Boolean, val selected: Boolean, val range: Boolean)

/** Width in dp of a start cluster pill for [label] (website createClusterIcon). */
fun clusterPillWidthDp(label: String) = maxOf(30f, 12f + label.length * 7f)

/** Start markers that would overlap at this zoom: one pill with their numbers ("12–40"), drawn as a little stack. */
fun startClusterMarker(context: Context, label: String, color: Int, hasFirst: Boolean): BitmapDrawable {
    val density = context.resources.displayMetrics.density
    val w = (clusterPillWidthDp(label) * density).toInt()
    val h = (26 * density).toInt()
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    val border = if (hasFirst) 0xFFFFFFFF.toInt() else color
    // The pill "underneath": an outline 3 dp lower.
    val under = RectF(1 * density, 4 * density, w - 1 * density, 25 * density)
    p.color = if (hasFirst) 0xFF1E8E4E.toInt() else color
    c.drawRoundRect(under, under.height() / 2, under.height() / 2, p)
    p.color = 0xD9FFFFFF.toInt()
    val underIn = RectF(under.left + density, under.top + density, under.right - density, under.bottom - density)
    c.drawRoundRect(underIn, underIn.height() / 2, underIn.height() / 2, p)
    val top = RectF(0f, 0f, w.toFloat(), 22 * density)
    if (hasFirst) badgeShape(c, p, top, density, 0xFF1E8E4E.toInt(), border, 0xFFFFFFFF.toInt(), label, 11f)
    else badgeShape(c, p, top, density, 0xFFFFFFFF.toInt(), border, 0xFF1B1B1F.toInt(), label, 11f)
    return BitmapDrawable(context.resources, bmp)
}

/** Within ~15 m counts as the same portal (website SAME_SPOT_DEGREES), e.g. a finish on a start marker. */
fun sameSpot(a: Pair<Double, Double>, b: Pair<Double, Double>): Boolean =
    kotlin.math.abs(a.first - b.first) < 0.00015 && kotlin.math.abs(a.second - b.second) < 0.00015

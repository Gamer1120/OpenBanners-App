package org.openbanners.app.ui.map

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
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
@Composable
fun OsmMap(
    modifier: Modifier = Modifier,
    dark: Boolean,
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
    AndroidView(factory = { mapView }, modifier = modifier.clipToBounds(), update = { mv ->
        mv.overlayManager.tilesOverlay.setColorFilter(if (dark) darkTilesFilter() else null)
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

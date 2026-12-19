package org.openbanners.app.ui.map

import android.content.Context
import android.graphics.Canvas
import android.os.SystemClock
import android.os.Trace
import android.util.Log
import org.osmdroid.tileprovider.MapTileProviderBase
import org.osmdroid.views.MapView

/**
 * Main-thread cost of the map, for profiling zoom smoothness on a device (the emulator renders in software, so frame
 * times there say little). Off unless enabled with `adb shell setprop log.tag.ObMapPerf DEBUG`; then each time the
 * map settles it logs the totals since the app started (tools/measure-zoom.sh prints the difference over its
 * gestures). Trace sections show up in Perfetto / systrace either way.
 */
object MapPerf {
    const val TAG = "ObMapPerf"
    @Volatile var enabled = false
        private set

    fun refresh() { enabled = Log.isLoggable(TAG, Log.DEBUG) }

    /** Map frames drawn, and time spent drawing them (tiles + overlays) on the main thread. */
    var frames = 0; var drawNs = 0L; var maxDrawNs = 0L
    /** Frames that took over 8 ms of map drawing alone (half a 60 Hz frame). */
    var slowFrames = 0
    /** Zoom changes (every pinch step) and their cost, including osmdroid's tile cache rescaling. */
    var zooms = 0; var zoomNs = 0L; var maxZoomNs = 0L
    /** Layout passes of the map view (osmdroid asks for one on every zoom step). */
    var layouts = 0
    /** Tile cache maintenance runs (each may start a background thread). */
    var maintenance = 0
    /** Marker rebuilds (clustering + new markers) and their cost. */
    var rebuilds = 0; var rebuildNs = 0L
    /** Times the camera was considered settled (clusters regrouped, banners fetched). */
    var settles = 0

    inline fun <T> trace(name: String, block: () -> T): T {
        Trace.beginSection(name)
        try { return block() } finally { Trace.endSection() }
    }

    fun log(reason: String) {
        if (!enabled) return
        Log.d(TAG, "$reason frames=$frames drawMs=${drawNs / 1_000_000} maxDrawMs=${maxDrawNs / 1_000_000} slowFrames=$slowFrames " +
            "zooms=$zooms zoomMs=${zoomNs / 1_000_000} maxZoomMs=${maxZoomNs / 1_000_000} layouts=$layouts maintenance=$maintenance " +
            "rebuilds=$rebuilds rebuildMs=${rebuildNs / 1_000_000} settles=$settles")
    }
}

/** osmdroid's MapView with [MapPerf] timing. */
open class TimedMapView(context: Context, provider: MapTileProviderBase?) : MapView(context, provider) {
    override fun dispatchDraw(c: Canvas) {
        val t0 = SystemClock.elapsedRealtimeNanos()
        MapPerf.trace("map.draw") { super.dispatchDraw(c) }
        val dt = SystemClock.elapsedRealtimeNanos() - t0
        MapPerf.frames++; MapPerf.drawNs += dt
        if (dt > MapPerf.maxDrawNs) MapPerf.maxDrawNs = dt
        if (dt > 8_000_000) MapPerf.slowFrames++
    }

    override fun setZoomLevel(aZoomLevel: Double): Double {
        val t0 = SystemClock.elapsedRealtimeNanos()
        val z = MapPerf.trace("map.zoom") { super.setZoomLevel(aZoomLevel) }
        val dt = SystemClock.elapsedRealtimeNanos() - t0
        MapPerf.zooms++; MapPerf.zoomNs += dt
        if (dt > MapPerf.maxZoomNs) MapPerf.maxZoomNs = dt
        return z
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        MapPerf.layouts++
        super.onLayout(changed, l, t, r, b)
    }
}

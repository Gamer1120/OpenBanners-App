package org.openbanners.app.ui.map

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Point
import android.location.Location
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.Projection
import org.osmdroid.views.overlay.mylocation.GpsMyLocationProvider
import org.osmdroid.views.overlay.mylocation.MyLocationNewOverlay

/**
 * Your position on the Map tab, drawn like the website's discovery map (.mv-me in discoveryMap.css): an 18 px
 * light-blue dot (#7ec8ff) with a 3 px white border, a soft 8 px halo and a drop shadow. No accuracy circle and no
 * heading, as on the website (osmdroid's default is a standing person plus an accuracy circle).
 */
class WebsiteLocationOverlay(context: Context, map: MapView) :
    MyLocationNewOverlay(GpsMyLocationProvider(context), map) {
    private val dot = websiteLocationDot(context)
    private val pixel = Point()

    init { isDrawAccuracyEnabled = false }

    override fun drawMyLocation(canvas: Canvas, pj: Projection, lastFix: Location) {
        pj.toPixels(GeoPoint(lastFix.latitude, lastFix.longitude), pixel)
        canvas.save()
        // Keep the dot (and its shadow) upright if the map is rotated.
        canvas.rotate(-pj.orientation, pixel.x.toFloat(), pixel.y.toFloat())
        canvas.drawBitmap(dot, pixel.x - dot.width / 2f, pixel.y - dot.height / 2f, null)
        canvas.restore()
    }
}

/** The website's .mv-me marker as a bitmap, centred on the position. */
fun websiteLocationDot(context: Context): Bitmap {
    val d = context.resources.displayMetrics.density
    val radius = 9f * d          // 18 px dot
    val border = 3f * d          // 3 px white border
    val halo = 8f * d            // box-shadow 0 0 0 8px rgba(126,200,255,.2)
    val shadowY = 3f * d         // box-shadow 0 3px 8px rgba(0,0,0,.4)
    val shadowBlur = 4f * d
    val size = (2 * (radius + shadowY + 2 * shadowBlur)).toInt()
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    val mid = size / 2f
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    p.color = 0xFFFFFFFF.toInt()
    p.setShadowLayer(shadowBlur, 0f, shadowY, 0x66000000)
    c.drawCircle(mid, mid, radius, p)
    p.clearShadowLayer()
    p.color = 0x337EC8FF
    c.drawCircle(mid, mid, radius + halo, p)
    p.color = 0xFFFFFFFF.toInt()
    c.drawCircle(mid, mid, radius, p)
    p.color = 0xFF7EC8FF.toInt()
    c.drawCircle(mid, mid, radius - border, p)
    return bmp
}

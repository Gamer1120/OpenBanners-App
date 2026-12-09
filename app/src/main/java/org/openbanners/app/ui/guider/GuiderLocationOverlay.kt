package org.openbanners.app.ui.guider

import android.content.Context
import android.location.Location
import org.openbanners.app.guider.GuiderLocation
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.mylocation.GpsMyLocationProvider
import org.osmdroid.views.overlay.mylocation.IMyLocationProvider
import org.osmdroid.views.overlay.mylocation.MyLocationNewOverlay

/**
 * Your position on the BannerGuider map (LocationMarker.jsx), on osmdroid's MyLocationNewOverlay: fixes worse than
 * 75 m are ignored, the dot only moves when you really moved (a threshold from both fixes' accuracy, against GPS
 * jitter), and the arrow points where you are heading: the GPS course when moving, else the direction of your
 * last movement (changing by 8° or more). [onFix] gets every shown position, for following it with the map.
 */
class GuiderLocationOverlay(
    context: Context,
    map: MapView,
    private val onFix: (GeoPoint, Double?) -> Unit,
) : MyLocationNewOverlay(GpsMyLocationProvider(context).apply { locationUpdateMinTime = 2000; locationUpdateMinDistance = 0f }, map) {
    private var accepted: Location? = null
    private var acceptedAccuracy: Double? = null
    private var direction: Double? = null
    private val mapView = map

    override fun onLocationChanged(location: Location?, source: IMyLocationProvider?) {
        location ?: return
        val accuracy = if (location.hasAccuracy()) location.accuracy.toDouble() else null
        if (!GuiderLocation.isTrackable(accuracy)) return
        val previous = accepted
        val distance = previous?.distanceTo(location)?.toDouble() ?: 0.0
        if (GuiderLocation.shouldAccept(previous != null, distance, accuracy, acceptedAccuracy)) {
            val course = if (location.hasBearing() && location.hasSpeed() && location.speed > 0.7f) location.bearing.toDouble() else null
            val moved = if (previous != null && distance >= GuiderLocation.MIN_DIRECTION_DISTANCE_METERS)
                GuiderLocation.bearing(previous.latitude, previous.longitude, location.latitude, location.longitude) else null
            direction = GuiderLocation.nextDirection(direction, GuiderLocation.normalizeHeading(course ?: moved))
            accepted = Location(location)
            acceptedAccuracy = accuracy ?: acceptedAccuracy
        }
        val shown = Location(accepted ?: location)
        direction?.let { shown.bearing = it.toFloat() } ?: shown.removeBearing()
        super.onLocationChanged(shown, source)
        val point = GeoPoint(shown.latitude, shown.longitude)
        mapView.post { onFix(point, acceptedAccuracy) }
    }
}

package org.openbanners.app.data

import java.net.URI
import org.openbanners.app.i18n.t
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

object BannerLinks {
    const val API = "https://api.bannergress.com"
    const val SITE = "https://openbanners.org"

    fun pictureUrl(picture: String?): String? = when {
        picture.isNullOrBlank() -> null
        picture.startsWith("http") -> picture
        else -> API + picture
    }

    fun bannerPage(id: String) = "$SITE/banner/" + encodeSegment(id)
    fun bannergressPage(id: String) = "https://bannergress.com/banner/" + encodeSegment(id)

    /** Opens the mission in Ingress (falls back to Intel in a browser), same link as the website. */
    fun ingressMission(missionId: String): String {
        val intel = "https://intel.ingress.com/mission/$missionId"
        return "https://link.ingress.com/?link=" + enc(intel) +
            "&apn=com.nianticproject.ingress&isi=576505181&ibi=com.google.ingress&ifl=" + enc(intel) + "&ofl=" + enc(intel)
    }

    fun geo(lat: Double, lng: Double, label: String?): String =
        "geo:$lat,$lng?q=$lat,$lng(" + enc(label ?: "") + ")"

    /** Directions in the user's own maps app (Google Maps, OsmAnd, Organic Maps, ...). */
    fun walkingDirections(lat: Double, lng: Double) = "geo:$lat,$lng?q=$lat,$lng"

    /** Web fallback for [walkingDirections], when no app handles geo: links. */
    fun webDirections(lat: Double, lng: Double) =
        "https://www.google.com/maps/dir/?api=1&destination=$lat,$lng&travelmode=walking"

    /** Same link as the website's buildOverlayStartLink: origin is where "Close and mark as done" comes back to (/banner/<id>?markDone=1). */
    /** "Start with Overlay from here" (Overlay v49+): openbanners-overlay://mission/{bannerId}/{n}?start=1&origin=… */
    fun overlayMission(id: String, missionNumber: Int) = "openbanners-overlay://mission/" + encodeSegment(id) + "/" + missionNumber + "?start=1&origin=" + enc(SITE)

    fun overlayStart(id: String) = "openbanners-overlay://banner/" + encodeSegment(id) + "?start=1&origin=" + enc(SITE)

    /**
     * Banner id from an openbanners.org or bannergress.com banner link:
     * https://openbanners.org/banner/st-paulus-dom-m%C3%BCnster-4d07 -> st-paulus-dom-münster-4d07.
     */
    fun bannerIdFromUrl(url: String?): String? {
        if (url.isNullOrBlank()) return null
        val uri = try { URI(url.trim()) } catch (e: Exception) { return null }
        val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return null
        if (scheme != "https" && scheme != "http") return null
        val host = uri.host?.lowercase(Locale.ROOT) ?: return null
        if (host !in setOf("openbanners.org", "www.openbanners.org", "test.openbanners.org", "bannergress.com", "www.bannergress.com")) return null
        val segments = (uri.rawPath ?: return null).trim('/').split('/')
        if (segments.size < 2 || segments[0] != "banner" || segments[1].isEmpty()) return null
        val id = try { URLDecoder.decode(segments[1].replace("+", "%2B"), "UTF-8") } catch (e: Exception) { return null }
        return id.takeIf { it.isNotBlank() && it.length <= 300 }
    }

    fun encodeSegment(s: String): String = enc(s).replace("+", "%20")
    private fun enc(s: String) = URLEncoder.encode(s, StandardCharsets.UTF_8.name())
}

object Format {
    /** Website mapMath walkingMinutes + formatMinutes: 4.5 km/h, rounded to 5 min ("40 min", "1 h 5", "2 h"). */
    fun walkMinutes(meters: Long): String {
        val minutes = meters / 1000.0 / 4.5 * 60
        val five = Math.round(minutes / 5) * 5
        val rounded = maxOf(1L, if (five != 0L) five else Math.round(minutes))
        if (rounded < 60) return "$rounded min"
        val h = rounded / 60; val rest = rounded % 60
        return if (rest != 0L) "$h h $rest" else "$h h"
    }

    fun distance(meters: Long?): String {
        if (meters == null) return "–"
        return if (meters < 1000) "$meters m" else String.format(Locale.getDefault(), "%.1f km", meters / 1000.0)
    }

    fun distanceAway(meters: Double): String =
        if (meters < 1000) "${meters.roundToInt()} m" else String.format(Locale.getDefault(), "%.1f km", meters / 1000.0)

    /** Same estimate idea as the website when Bannergress has no average: ~4.5 km/h walking plus 1 min per waypoint. */
    fun duration(millis: Long?): String? {
        if (millis == null || millis <= 0) return null
        val minutes = (millis / 60000.0).roundToInt().coerceAtLeast(1)
        return if (minutes < 60) "$minutes min" else "${minutes / 60} h ${minutes % 60} min"
    }

    fun missionsPerKm(missions: Int, meters: Long?): String? {
        if (meters == null || meters <= 0 || missions <= 0) return null
        return String.format(Locale.getDefault(), "%.1f", missions / (meters / 1000.0))
    }

    fun haversine(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6371000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2) * sin(dLat / 2) + cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2) * sin(dLon / 2)
        return 2 * r * atan2(sqrt(a), sqrt(1 - a))
    }

    fun objective(objective: String?): String = when (objective) {
        "hack" -> t("Hack")
        "captureOrUpgrade" -> t("Capture or upgrade")
        "createLink" -> t("Create link")
        "createField" -> t("Create field")
        "installMod" -> t("Install mod")
        "takePhoto" -> t("Take photo")
        "viewWaypoint" -> t("View waypoint")
        "enterPassphrase" -> t("Enter passphrase")
        "hidden", null -> t("Hidden")
        else -> objective
    }

    fun missionOrder(type: String?): String = when (type) {
        "sequential" -> t("In sequence")
        "anyOrder" -> t("Any order")
        "hidden" -> t("Hidden")
        null -> "–"
        else -> type
    }
}

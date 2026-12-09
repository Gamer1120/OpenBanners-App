package org.openbanners.app.ui.components

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import android.os.Looper
import androidx.core.content.ContextCompat
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

object DeviceLocation {
    fun granted(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    val permissions = arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)

    /** Current position (or a recent last known one), without Google Play services. Null after ~20 s without a fix. */
    @SuppressLint("MissingPermission")
    suspend fun current(context: Context): Pair<Double, Double>? {
        if (!granted(context)) return null
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        val providers = lm.getProviders(true)
        val last = providers.mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }.maxByOrNull { it.time }
        if (last != null && System.currentTimeMillis() - last.time < 5 * 60_000) return last.latitude to last.longitude
        // Ask every enabled provider at once; the first fix wins.
        val fresh: Location? = withTimeoutOrNull(20_000) {
            suspendCancellableCoroutine { cont ->
                val listeners = mutableListOf<LocationListener>()
                val signals = mutableListOf<CancellationSignal>()
                fun done(loc: Location?) {
                    if (loc == null || !cont.isActive) return
                    listeners.forEach { runCatching { lm.removeUpdates(it) } }
                    signals.forEach { it.cancel() }
                    cont.resume(loc)
                }
                cont.invokeOnCancellation {
                    listeners.forEach { runCatching { lm.removeUpdates(it) } }
                    signals.forEach { it.cancel() }
                }
                for (p in providers.filter { it != LocationManager.PASSIVE_PROVIDER }) {
                    if (Build.VERSION.SDK_INT >= 30) {
                        val signal = CancellationSignal(); signals += signal
                        runCatching { lm.getCurrentLocation(p, signal, ContextCompat.getMainExecutor(context)) { done(it) } }
                    } else {
                        val l = LocationListener { done(it) }; listeners += l
                        @Suppress("DEPRECATION")
                        runCatching { lm.requestSingleUpdate(p, l, Looper.getMainLooper()) }
                    }
                }
            }
        }
        return (fresh ?: last)?.let { it.latitude to it.longitude }
    }
}

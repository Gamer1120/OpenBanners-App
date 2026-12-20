package org.openbanners.app.ui.map

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import org.openbanners.app.container
import org.openbanners.app.data.MapLayer
import org.openbanners.app.i18n.t
import org.openbanners.app.ui.components.DeviceLocation
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.mylocation.MyLocationNewOverlay

/**
 * Your position on an osmdroid map (the website's blue .mv-me dot), shared by the Map tab and the banner route maps.
 * Call [attach] from OsmMap's onCreated; the dot shows right away when location is already allowed.
 */
class MapLocation(private val context: Context) {
    var map: MapView? = null
        private set
    private var overlay: MyLocationNewOverlay? = null

    fun attach(mv: MapView) {
        if (map !== mv) { overlay?.disableMyLocation(); overlay = null }
        map = mv
        if (DeviceLocation.granted(context)) showDot(mv)
    }

    /** Under the markers, as on the website (zIndexOffset -100). */
    fun showDot(mv: MapView) {
        if (overlay != null) return
        val o = WebsiteLocationOverlay(context, mv).apply { enableMyLocation() }
        mv.overlays.add(0, o); overlay = o
    }

    fun stop() { overlay?.disableMyLocation() }
}

/** A [MapLocation] that stops listening when it leaves the screen. */
@Composable
fun rememberMapLocation(): MapLocation {
    val context = LocalContext.current
    val location = remember { MapLocation(context) }
    DisposableEffect(location) { onDispose { location.stop() } }
    return location
}

/**
 * The Map tab's "Near me" button: asks for location if needed, then shows the blue dot and centres the map on you
 * (zoom 15). The position is remembered for the next map start.
 */
@Composable
fun MyLocationFab(location: MapLocation, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val locate: () -> Unit = {
        scope.launch {
            val here = DeviceLocation.current(context) ?: return@launch
            context.container.settings.lastLocation = here
            val mv = location.map ?: return@launch
            location.showDot(mv)
            mv.controller.animateTo(GeoPoint(here.first, here.second), 15.0, 600L)
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r -> if (r.values.any { it }) locate() }
    SmallFloatingActionButton(
        onClick = { if (DeviceLocation.granted(context)) locate() else permission.launch(DeviceLocation.permissions) },
        modifier = modifier,
    ) { Icon(Icons.Outlined.MyLocation, t("Near me")) }
}

/** The map layer picker (website MapLayerButton). One saved choice for every map in the app. */
@Composable
fun MapLayerFab(modifier: Modifier = Modifier) {
    val settings = LocalContext.current.container.settings
    val layer by settings.mapLayer.collectAsStateWithLifecycle()
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        SmallFloatingActionButton(onClick = { open = true }) { Icon(Icons.Outlined.Layers, t("Map layers")) }
        DropdownMenu(open, onDismissRequest = { open = false }) {
            MapLayer.entries.forEach { l ->
                DropdownMenuItem(text = { Text(t(l.label)) }, onClick = { open = false; settings.setMapLayer(l) },
                    trailingIcon = { if (l == layer) Icon(Icons.Outlined.Check, null, tint = MaterialTheme.colorScheme.primary) })
            }
        }
    }
}

/**
 * The map buttons (filters, location, layers) in the map's bottom-right corner, always fully visible above whatever
 * covers the bottom of the map: the banner sheet at its current height, a route card, the gesture bar.
 * [coveredBottom] gets the map's height in px and returns how many px at the bottom are covered; it is read while
 * laying out, so the buttons follow a dragged sheet without recomposing the map. They stack (12 dp from the edges,
 * 8 dp apart) while they fit between the status bar and the cover, else they go side by side (a phone in landscape:
 * the map pane beside a banner has room for one row only), never above the status bar.
 */
@Composable
fun MapButtons(coveredBottom: (Int) -> Int, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val statusBars = WindowInsets.statusBars
    Layout(content, modifier) { measurables, constraints ->
        val buttons = measurables.map { it.measure(constraints.copy(minWidth = 0, minHeight = 0)) }
        val w = constraints.maxWidth
        val h = constraints.maxHeight
        val margin = 12.dp.roundToPx()
        val gap = 8.dp.roundToPx()
        val top = statusBars.getTop(this) + margin
        val bottom = h - coveredBottom(h).coerceAtLeast(0) - margin
        val stacked = buttons.sumOf { it.height } + gap * (buttons.size - 1)
        layout(w, h) {
            if (bottom - top >= stacked) {
                var y = bottom - stacked
                buttons.forEach { it.place(w - margin - it.width, y); y += it.height + gap }
            } else {
                val rowHeight = buttons.maxOf { it.height }
                // When even one row doesn't fit (the sheet pulled up over the whole map), it stays under the sheet.
                val y = maxOf(top, bottom - rowHeight)
                var x = w - margin - buttons.sumOf { it.width } - gap * (buttons.size - 1)
                buttons.forEach { it.place(x, y + (rowHeight - it.height) / 2); x += it.width + gap }
            }
        }
    }
}

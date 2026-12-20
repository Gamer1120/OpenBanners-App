package org.openbanners.app.ui.guider

import android.net.Uri
import android.view.MotionEvent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Directions
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import org.openbanners.app.container
import org.openbanners.app.data.BannerLinks
import org.openbanners.app.data.Mission
import org.openbanners.app.data.PassphraseListing
import org.openbanners.app.guider.BannerGuiderGeometry
import org.openbanners.app.guider.GuiderMissions
import org.openbanners.app.i18n.t
import org.openbanners.app.i18n.tn
import org.openbanners.app.ui.AppNav
import org.openbanners.app.ui.components.DeviceLocation
import org.openbanners.app.ui.components.EmptyState
import org.openbanners.app.ui.map.OsmMap
import org.openbanners.app.ui.theme.isDarkTheme
import org.openbanners.app.ui.walk.WalkBannerViewModel
import org.openbanners.app.walk.WalkMode
import org.openbanners.app.walk.WalkStore
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Overlay
import org.osmdroid.views.overlay.Polyline

/** A tapped waypoint (the website's marker popup). */
private data class PickedStep(val title: String, val latitude: Double, val longitude: Double, val missionNumber: Int, val isFirst: Boolean)

/** Following your location: paused while you move the map yourself, back on when you walk on or tap My location. */
private class Follow {
    var suspended = false
    var anchor: GeoPoint? = null
    var last: GeoPoint? = null
    var lastAccuracy: Double? = null
    var mapRect: BannerGuiderGeometry.Rect? = null
    var controlsRect: BannerGuiderGeometry.Rect? = null
}

/**
 * BannerGuider (/bannerguider/:id and /bannerguiderwithoutlocation/:id): a full-screen map of the banner showing
 * the mission in progress and the next one with their steps and route, a − n/N + stepper and NEXT, which opens the
 * next mission in Ingress (OPEN BG at the end opens the banner on Bannergress). [withLocation]: the map follows you.
 * Port of BannerGuider.jsx, BannerGuiderWithoutLocation.jsx, MapOverlay.jsx, BannerMarkers.jsx and Mission.jsx.
 */
@Composable
fun BannerGuiderScreen(bannerId: String, withLocation: Boolean, linkMission: Int?, nav: AppNav) {
    val context = LocalContext.current
    val c = context.container
    val vm: WalkBannerViewModel = viewModel(key = "guider:" + bannerId) { WalkBannerViewModel(c, bannerId) }
    val s by vm.state.collectAsStateWithLifecycle()
    val theme by c.settings.theme.collectAsStateWithLifecycle()
    val dark = isDarkTheme(theme)
    val detail = s.detail
    val onBack: () -> Unit = { if (!nav.back()) nav.openBanner(bannerId) }

    Box(Modifier.fillMaxSize()) {
        if (detail == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                when (s.status) {
                    WalkBannerViewModel.Status.NOT_FOUND -> EmptyState(t("Banner not found."))
                    WalkBannerViewModel.Status.ERROR -> EmptyState(t("Couldn't load this banner."), action = t("Try again"), onAction = { vm.retry() })
                    else -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(); Spacer(Modifier.height(12.dp)); Text(t("Loading..."))
                    }
                }
            }
        } else {
            GuiderMap(bannerId, detail.missions, s.answers, withLocation, linkMission, dark, nav)
        }
        FilledTonalIconButton(onClick = onBack, modifier = Modifier.statusBarsPadding().padding(12.dp)) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, t("Banner page"))
        }
    }
}

@Composable
private fun GuiderMap(
    bannerId: String,
    missionsByPosition: Map<String, Mission>,
    answers: PassphraseListing?,
    withLocation: Boolean,
    linkMission: Int?,
    dark: Boolean,
    nav: AppNav,
) {
    val context = LocalContext.current
    val density = context.resources.displayMetrics.density
    val store = remember { WalkStore(context) }
    val missions = remember(missionsByPosition) { WalkMode.missionList(missionsByPosition) }
    val count = missions.size
    // Missions opened so far (0…n): from the link, else as left on this device for this banner.
    var currentMission by rememberSaveable(bannerId) {
        mutableIntStateOf(GuiderMissions.coerce(linkMission ?: store.guiderMission(bannerId), count))
    }
    fun setMission(value: Int) {
        currentMission = GuiderMissions.coerce(value, count)
        store.saveGuiderMission(bannerId, currentMission)
    }
    var picked by remember { mutableStateOf<PickedStep?>(null) }
    var mapView by remember { mutableStateOf<MapView?>(null) }
    val follow = remember { Follow() }
    val colors = remember(count) { GuiderMissions.rainbowColors(count) }

    // Location: only with permission, which is asked from a tap (My location).
    var locationOn by remember { mutableStateOf(withLocation && DeviceLocation.granted(context)) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        if (result.values.any { it }) { follow.suspended = false; locationOn = true }
    }

    fun recenter(point: GeoPoint) {
        val mv = mapView ?: return
        if (mv.width <= 0 || mv.height <= 0) return
        val map = follow.mapRect
        val geometry = BannerGuiderGeometry.geometry(map, map, follow.controlsRect, BannerGuiderGeometry.Point(mv.width.toDouble(), mv.height.toDouble()))
        val user = mv.projection.toPixels(point, null)
        val desired = BannerGuiderGeometry.centeredMapTarget(
            geometry.targetPoint,
            BannerGuiderGeometry.Point(user.x.toDouble(), user.y.toDouble()),
            BannerGuiderGeometry.Point(mv.width / 2.0, mv.height / 2.0),
        )
        val center = desired?.let { mv.projection.fromPixels(it.x.toInt(), it.y.toInt()) } ?: point
        mv.controller.setCenter(center)
    }

    fun onFix(point: GeoPoint, accuracy: Double?) {
        val anchor = follow.anchor
        if (follow.suspended && anchor != null &&
            org.openbanners.app.guider.GuiderLocation.shouldAccept(true, anchor.distanceToAsDouble(point), accuracy, follow.lastAccuracy)
        ) {
            follow.suspended = false
            follow.anchor = null
        }
        follow.last = point
        follow.lastAccuracy = accuracy
        if (!follow.suspended) recenter(point)
    }

    Box(Modifier.fillMaxSize()) {
        OsmMap(
            modifier = Modifier.fillMaxSize().onGloballyPositioned { coords ->
                val r = coords.boundsInRoot()
                follow.mapRect = BannerGuiderGeometry.Rect(r.left.toDouble(), r.top.toDouble(), r.right.toDouble(), r.bottom.toDouble())
            },
            dark = dark,
            onCreated = { mv ->
                mapView = mv
                mv.setOnTouchListener { _, event ->
                    // Moving the map yourself pauses following until you walk on (or tap My location).
                    if (event.action == MotionEvent.ACTION_MOVE && follow.last != null) {
                        follow.suspended = true
                        follow.anchor = follow.last
                    }
                    false
                }
                val starts = missions.mapNotNull { m ->
                    val poi = m.steps.firstOrNull()?.poi ?: return@mapNotNull null
                    val lat = poi.latitude ?: return@mapNotNull null
                    val lng = poi.longitude ?: return@mapNotNull null
                    if (lat.isFinite() && lng.isFinite()) GeoPoint(lat, lng) else null
                }
                if (starts.isNotEmpty()) {
                    mv.addOnFirstLayoutListener { _, _, _, _, _ ->
                        if (starts.size == 1) {
                            mv.controller.setZoom(17.0); mv.controller.setCenter(starts[0])
                        } else {
                            mv.zoomToBoundingBox(org.openbanners.app.ui.map.ClusterZoom.safeBox(starts), false, (50 * density).toInt())
                        }
                        follow.last?.let { if (!follow.suspended) recenter(it) }
                    }
                }
            },
        )

        // Map layers top right, across from the back button (website BannerGuider MapLayerControl).
        org.openbanners.app.ui.map.MapLayerFab(Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(12.dp))

        // Routes and steps: all missions before the start and at the end, else the one in progress and the next.
        val routeOverlays = remember { mutableListOf<Overlay>() }
        LaunchedEffect(mapView, currentMission, missions) {
            val mv = mapView ?: return@LaunchedEffect
            mv.overlays.removeAll(routeOverlays)
            routeOverlays.clear()
            val stepMarkers = mutableListOf<Marker>()
            missions.forEachIndexed { index, mission ->
                if (!GuiderMissions.isShown(index, currentMission, count)) return@forEachIndexed
                val color = colors[index]
                val number = index + 1
                val steps = mission.steps.mapIndexedNotNull { stepIndex, step ->
                    val poi = step.poi ?: return@mapIndexedNotNull null
                    val lat = poi.latitude
                    val lng = poi.longitude
                    if (poi.type == "unavailable" || lat == null || lng == null || !lat.isFinite() || !lng.isFinite()) return@mapIndexedNotNull null
                    Triple(stepIndex, GeoPoint(lat, lng), poi.title?.takeIf { it.isNotEmpty() }
                        ?: t("Mission {mission} step {step}", "mission" to number, "step" to stepIndex + 1))
                }
                if (steps.size > 1) {
                    routeOverlays += Polyline(mv).apply {
                        setPoints(steps.map { it.second })
                        outlinePaint.color = color
                        outlinePaint.strokeWidth = 4f * density
                        outlinePaint.strokeCap = android.graphics.Paint.Cap.ROUND
                        // No bubble on the line.
                        setOnClickListener { _, _, _ -> false }
                    }
                }
                steps.forEachIndexed { order, (_, point, title) ->
                    val first = order == 0
                    stepMarkers += Marker(mv).apply {
                        position = point
                        icon = missionStepIcon(context, color, first, number)
                        setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                        setOnMarkerClickListener { _, _ -> picked = PickedStep(title, point.latitude, point.longitude, number, first); true }
                    }
                }
            }
            // First steps on top of the small dots.
            routeOverlays += stepMarkers.sortedBy { it.icon?.intrinsicWidth ?: 0 }
            // Under the location dot.
            val at = mv.overlays.indexOfFirst { it is GuiderLocationOverlay }.let { if (it < 0) mv.overlays.size else it }
            mv.overlays.addAll(at, routeOverlays)
            mv.invalidate()
        }

        if (locationOn) {
            val mv = mapView
            if (mv != null) {
                DisposableEffect(mv) {
                    val overlay = GuiderLocationOverlay(context, mv, ::onFix)
                    mv.overlays.add(overlay)
                    overlay.enableMyLocation()
                    onDispose {
                        overlay.disableMyLocation()
                        mv.overlays.remove(overlay)
                        overlay.onDetach(mv)
                    }
                }
            }
        }

        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(12.dp),
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (withLocation) {
                if (locationOn) {
                    FloatingActionButton(onClick = {
                        follow.suspended = false; follow.anchor = null
                        follow.last?.let { recenter(it) }
                    }) { Icon(Icons.Outlined.MyLocation, t("My location")) }
                } else {
                    ExtendedFloatingActionButton(
                        onClick = { if (DeviceLocation.granted(context)) locationOn = true else permission.launch(DeviceLocation.permissions) },
                        icon = { Icon(Icons.Outlined.MyLocation, null) },
                        text = { Text(t("Show my location")) },
                    )
                }
            }
            MissionControls(
                missions = missions,
                answers = answers,
                currentMission = currentMission,
                onMission = ::setMission,
                onStart = {
                    if (currentMission >= count) {
                        nav.openCustomTab(Uri.parse("https://www.bannergress.com/banner/" + BannerLinks.encodeSegment(bannerId)))
                    } else {
                        missions[currentMission].id?.let { nav.openExternal(BannerLinks.ingressMission(it)) }
                    }
                    setMission(GuiderMissions.increment(currentMission, count))
                },
                modifier = Modifier.align(Alignment.CenterHorizontally).widthIn(max = 520.dp).fillMaxWidth().onGloballyPositioned { coords ->
                    val r = coords.boundsInRoot()
                    follow.controlsRect = BannerGuiderGeometry.Rect(r.left.toDouble(), r.top.toDouble(), r.right.toDouble(), r.bottom.toDouble())
                },
            )
        }

        AnimatedVisibility(picked != null, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 64.dp, start = 12.dp, end = 12.dp)) {
            val step = picked
            if (step != null) {
                Card(
                    shape = RoundedCornerShape(20.dp), modifier = Modifier.widthIn(max = 420.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                ) {
                    Row(Modifier.padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f, fill = false)) {
                            if (step.isFirst) {
                                Text(t("Mission Number: {number}", "number" to step.missionNumber), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                            }
                            Text(step.title, style = MaterialTheme.typography.titleSmall)
                            TextButton(onClick = {
                                nav.openDirections(step.latitude, step.longitude)
                            }, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
                                Icon(Icons.Outlined.Directions, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)); Text(t("Navigate to portal"))
                            }
                        }
                        IconButton(onClick = { picked = null }) { Icon(Icons.Outlined.Close, t("Close")) }
                    }
                }
            }
        }
    }
}

/** MapOverlay.jsx: − n/N +, NEXT / OPEN BG, and the passphrase note for the mission NEXT opens. */
@Composable
private fun MissionControls(
    missions: List<Mission>,
    answers: PassphraseListing?,
    currentMission: Int,
    onMission: (Int) -> Unit,
    onStart: () -> Unit,
    modifier: Modifier,
) {
    val count = missions.size
    val next = missions.getOrNull(currentMission)
    // Passphrases on deleted portals: Ingress skips them, so no note for them.
    val passphraseSteps = next?.steps.orEmpty().mapIndexedNotNull { i, step -> i.takeIf { WalkMode.isRequiredPassphraseStep(step) } }
    // Best live answer per passphrase waypoint (the server sends the best first).
    val known = passphraseSteps.map { stepIndex ->
        answers?.answers?.firstOrNull { it.missionId == next?.id && it.stepIndex == stepIndex && it.status == "live" && it.answer != null }?.answer
    }
    val allKnown = passphraseSteps.isNotEmpty() && known.all { it != null }
    Card(
        modifier.semantics { contentDescription = t("Mission controls") },
        shape = RoundedCornerShape(28.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp),
    ) {
        Column(Modifier.padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                FilledTonalIconButton(onClick = { onMission(GuiderMissions.decrement(currentMission)) }, enabled = currentMission > 0, modifier = Modifier.size(52.dp)) {
                    Icon(Icons.Filled.Remove, t("Previous mission"))
                }
                Text(
                    GuiderMissions.counter(currentMission, count),
                    style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                )
                FilledTonalIconButton(onClick = { onMission(GuiderMissions.increment(currentMission, count)) }, enabled = currentMission < count, modifier = Modifier.size(52.dp)) {
                    Icon(Icons.Filled.Add, t("Next mission"))
                }
            }
            val end = currentMission >= count
            Button(
                onClick = onStart,
                modifier = Modifier.fillMaxWidth().height(56.dp).semantics {
                    contentDescription = if (end) t("Open Bannergress banner page") else t("Open next mission in Ingress")
                },
            ) {
                if (end) { Icon(Icons.AutoMirrored.Outlined.OpenInNew, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)) }
                Text(if (end) t("OPEN BG") else t("NEXT"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
            if (passphraseSteps.isNotEmpty()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Key, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.secondary)
                    Spacer(Modifier.width(6.dp))
                    Text(
                        if (allKnown) buildAnnotatedString {
                            append(tn("Passphrase:", "Passphrases:", known.size) + " ")
                            withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(known.joinToString(" · ")) }
                        } else buildAnnotatedString { append(t("Mission {number} has a passphrase", "number" to currentMission + 1)) },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }
    }
}

package org.openbanners.app.ui.detail

import org.openbanners.app.i18n.t
import org.openbanners.app.i18n.tn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material.icons.outlined.Directions
import androidx.compose.material.icons.outlined.Place
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import org.openbanners.app.container
import org.openbanners.app.data.BannerLinks
import org.openbanners.app.data.Format
import org.openbanners.app.ui.AppNav
import org.openbanners.app.ui.theme.isDarkTheme
import org.openbanners.app.ui.map.MapButtons
import org.openbanners.app.ui.map.MapLayerFab
import org.openbanners.app.ui.map.MyLocationFab
import org.openbanners.app.ui.map.rememberMapLocation
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity

/** Full-screen, interactive route map of one banner. Tap a numbered start to see that mission. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RouteScreen(bannerId: String, nav: AppNav) {
    val context = LocalContext.current
    val c = context.container
    val vm: BannerDetailViewModel = viewModel(key = "banner:$bannerId") { BannerDetailViewModel(c, bannerId) }
    val s by vm.state.collectAsStateWithLifecycle()
    val theme by c.settings.theme.collectAsStateWithLifecycle()
    val detail = s.detail
    Box(Modifier.fillMaxSize()) {
        if (detail == null) {
            CircularProgressIndicator(Modifier.align(Alignment.Center))
        } else {
            RouteMapPanel(detail, isDarkTheme(theme), nav, Modifier.fillMaxSize(), bottomInset = true)
        }
        FilledTonalIconButton(onClick = { nav.back() }, modifier = Modifier.statusBarsPadding().padding(12.dp)) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, t("Back"))
        }
    }
}

/**
 * The interactive route map with its cards: tap a start for the mission (Navigate, Open in Ingress), a waypoint or
 * the finish for the portal (Navigate, Open in maps app). Used full screen and on the banner page's Map tab.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RouteMapPanel(detail: org.openbanners.app.data.BannerDetail, dark: Boolean, nav: AppNav, modifier: Modifier = Modifier, bottomInset: Boolean = false) {
    var picked by remember(detail.id) { mutableStateOf<Int?>(null) }
    var portal by remember(detail.id) { mutableStateOf<RoutePortal?>(null) }
    // At most 560 dp wide, so on wide or landscape screens the map buttons stay beside the card.
    val cardModifier = Modifier.widthIn(max = 560.dp).fillMaxWidth().let { if (bottomInset) it.navigationBarsPadding() else it }.padding(12.dp)
    val location = rememberMapLocation()
    // Size of the mission or portal card at the bottom: the map buttons move above it when it would cover them.
    var missionCard by remember { mutableStateOf(IntSize.Zero) }
    var portalCard by remember { mutableStateOf(IntSize.Zero) }
    BoxWithConstraints(modifier) {
        val density = LocalDensity.current
        val card = if (missionCard.height >= portalCard.height) missionCard else portalCard
        // The button column (40 dp + 12 dp margin) sits in the right edge; the card is centred.
        val covers = with(density) { card.height > 0 && (maxWidth - card.width.toDp()) / 2 < 64.dp }
        val cardHeight by animateDpAsState(if (covers) with(density) { card.height.toDp() } else 0.dp, label = "cardHeight")
        RouteMap(detail, dark, Modifier.fillMaxSize(), selectedMission = picked ?: -1,
            onMissionClick = { picked = it; portal = null }, onPortalClick = { portal = it }, onMapCreated = location::attach)
        // Location and layers like the Map tab: bottom right (website banner page .bp-mapctl).
        // Side by side when a short map (landscape) has no room to stack them above the card.
        val navBars = WindowInsets.navigationBars
        MapButtons(
            coveredBottom = { if (cardHeight > 0.dp) with(density) { cardHeight.roundToPx() } else if (bottomInset) navBars.getBottom(density) else 0 },
            modifier = Modifier.fillMaxSize(),
        ) {
            MyLocationFab(location)
            MapLayerFab()
        }
        val missions = detail?.orderedMissions.orEmpty()
        AnimatedVisibility(
            visible = picked != null && portal == null, enter = slideInVertically { it } + fadeIn(), exit = slideOutVertically { it } + fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter).onSizeChanged { missionCard = it },
        ) {
            val index = picked ?: 0
            val m = missions.getOrNull(index)
            if (m != null) Card(
                cardModifier, shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
            ) {
                Column(Modifier.padding(16.dp)) {
                    Text(t("Mission {number}", "number" to index + 1) + " / ${missions.size}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    Text(m.title ?: "", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        listOfNotNull(tn("{count} waypoint", "{count} waypoints", m.steps.size), m.lengthMeters?.let { Format.distance(it) },
                            m.steps.count { it.isPassphrase }.takeIf { it > 0 }?.let { t("Passphrase") }).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = { picked = null }) { Text(t("Close")) }
                        // To this mission's first portal (website: the mission's "Open in maps app").
                        m.steps.firstNotNullOfOrNull { s -> s.poi?.takeIf { it.hasLocation } }?.let { start ->
                            TextButton(onClick = { nav.openDirections(start.latitude!!, start.longitude!!) }) {
                                Icon(Icons.Outlined.Directions, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)); Text(t("Navigate"))
                            }
                        }
                        m.id?.let { id ->
                            TextButton(onClick = { nav.openExternal(BannerLinks.ingressMission(id)) }) {
                                Icon(Icons.AutoMirrored.Outlined.OpenInNew, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)); Text(t("Open in Ingress"))
                            }
                        }
                    }
                }
            }
        }
        // A tapped waypoint or the finish: navigate there or open it in a maps app (website map popup).
        AnimatedVisibility(
            visible = portal != null, enter = slideInVertically { it } + fadeIn(), exit = slideOutVertically { it } + fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter).onSizeChanged { portalCard = it },
        ) {
            val p = portal
            if (p != null) Card(
                cardModifier, shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
            ) {
                Column(Modifier.padding(16.dp)) {
                    Text(
                        (if (p.finish) t("Finish") + " · " else "") + t("Mission {number}", "number" to p.mission + 1),
                        style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
                    )
                    Text("${p.step + 1}. " + (p.title ?: t("Waypoint")), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = { portal = null }) { Text(t("Close")) }
                        TextButton(onClick = { nav.openExternal(BannerLinks.geo(p.latitude, p.longitude, p.title)) }) {
                            Icon(Icons.Outlined.Place, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)); Text(t("Open in maps app"))
                        }
                    }
                }
            }
        }
    }
}

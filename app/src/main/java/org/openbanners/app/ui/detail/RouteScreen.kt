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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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

/** Full-screen, interactive route map of one banner. Tap a numbered start to see that mission. */
@Composable
fun RouteScreen(bannerId: String, nav: AppNav) {
    val context = LocalContext.current
    val c = context.container
    val vm: BannerDetailViewModel = viewModel(key = "banner:$bannerId") { BannerDetailViewModel(c, bannerId) }
    val s by vm.state.collectAsStateWithLifecycle()
    val theme by c.settings.theme.collectAsStateWithLifecycle()
    var picked by remember { mutableStateOf<Int?>(null) }
    val detail = s.detail
    Box(Modifier.fillMaxSize()) {
        if (detail == null) {
            CircularProgressIndicator(Modifier.align(Alignment.Center))
        } else {
            RouteMap(detail, isDarkTheme(theme), Modifier.fillMaxSize(), selectedMission = picked ?: -1, onMissionClick = { picked = it })
        }
        FilledTonalIconButton(onClick = { nav.back() }, modifier = Modifier.statusBarsPadding().padding(12.dp)) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, t("Back"))
        }
        val missions = detail?.orderedMissions.orEmpty()
        AnimatedVisibility(
            visible = picked != null, enter = slideInVertically { it } + fadeIn(), exit = slideOutVertically { it } + fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            val index = picked ?: 0
            val m = missions.getOrNull(index)
            if (m != null) Card(
                Modifier.fillMaxWidth().navigationBarsPadding().padding(12.dp), shape = RoundedCornerShape(24.dp),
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
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = { picked = null }) { Text(t("Close")) }
                        m.id?.let { id ->
                            TextButton(onClick = { nav.openExternal(BannerLinks.ingressMission(id)) }) {
                                Icon(Icons.AutoMirrored.Outlined.OpenInNew, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)); Text(t("Open in Ingress"))
                            }
                        }
                    }
                }
            }
        }
    }
}

package org.openbanners.app.ui.profile

import android.content.Context
import android.content.Intent
import android.content.pm.verify.domain.DomainVerificationManager
import android.content.pm.verify.domain.DomainVerificationUserState
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material.icons.automirrored.outlined.AltRoute
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import org.openbanners.app.BuildConfig
import org.openbanners.app.container
import org.openbanners.app.data.ThemeMode
import org.openbanners.app.ui.AppNav

/** Whether Android opens openbanners.org links in this app (verified, or approved by the user). */
fun linksApproved(context: Context): Boolean? {
    if (Build.VERSION.SDK_INT < 31) return null
    val m = context.getSystemService(DomainVerificationManager::class.java) ?: return null
    val state = runCatching { m.getDomainVerificationUserState(context.packageName) }.getOrNull() ?: return null
    val host = state.hostToStateMap["openbanners.org"] ?: return null
    return host != DomainVerificationUserState.DOMAIN_STATE_NONE && state.isLinkHandlingAllowed
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileScreen(nav: AppNav) {
    val context = LocalContext.current
    val c = context.container
    val auth by c.auth.state.collectAsStateWithLifecycle()
    val theme by c.settings.theme.collectAsStateWithLifecycle()
    val dynamic by c.settings.dynamicColor.collectAsStateWithLifecycle()
    val saved by c.db.cache().savedDetailCount().collectAsStateWithLifecycle(0)
    var approved by remember { mutableStateOf(linksApproved(context)) }
    val scope = rememberCoroutineScope()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { approved = linksApproved(context) }
    LaunchedEffect(auth.signedIn) {
        if (auth.signedIn && auth.agent == null) runCatching { c.bannergress.agentName() }.onSuccess { c.auth.setAgent(it) }
    }

    Scaffold(topBar = { TopAppBar(title = { Text("You", fontWeight = FontWeight.SemiBold) }) }) { padding ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding() + 8.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Card(shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                    Column(Modifier.fillMaxWidth().padding(20.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primary, modifier = Modifier.size(52.dp)) {
                                Icon(Icons.Outlined.AccountCircle, null, Modifier.padding(10.dp), tint = MaterialTheme.colorScheme.onPrimary)
                            }
                            Spacer(Modifier.width(14.dp))
                            Column {
                                Text(
                                    if (auth.signedIn) auth.agent ?: "Signed in" else "Not signed in",
                                    style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                                Text(
                                    if (auth.signedIn) "Bannergress account" else "Sign in for To do / Done lists, passphrase votes and notes.",
                                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                            }
                        }
                        Spacer(Modifier.size(14.dp))
                        if (auth.signedIn) {
                            OutlinedButton(onClick = { c.auth.signOut(); scope.launch { c.repo.clearAccountData() } }) { Text("Sign out") }
                        } else {
                            Button(onClick = { nav.signIn() }) { Text("Sign in with Bannergress") }
                        }
                    }
                }
            }
            item {
                SettingCard(Icons.Outlined.Link, "Open openbanners.org links here") {
                    Text(
                        when (approved) {
                            true -> "On: banner links and the Bannergress sign-in come back to this app."
                            false -> "Off. Needed for sign-in: Android only hands the sign-in back to this app when openbanners.org links are allowed. Tap below, then Add link → openbanners.org."
                            null -> "Banner links from openbanners.org open in this app."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    if (approved == false && Build.VERSION.SDK_INT >= 31) {
                        FilledTonalButton(onClick = {
                            context.startActivity(Intent(Settings.ACTION_APP_OPEN_BY_DEFAULT_SETTINGS, Uri.parse("package:" + context.packageName)))
                        }, modifier = Modifier.padding(top = 8.dp)) { Text("Open link settings") }
                    }
                    if (approved == true) Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
                        Icon(Icons.Outlined.CheckCircle, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp)); Text("Links allowed", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
            item {
                SettingCard(Icons.Outlined.Palette, "Appearance") {
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        ThemeMode.entries.forEachIndexed { i, mode ->
                            SegmentedButton(selected = theme == mode, onClick = { c.settings.setTheme(mode) }, shape = SegmentedButtonDefaults.itemShape(i, ThemeMode.entries.size)) {
                                Text(if (mode == ThemeMode.SYSTEM) "System" else mode.label)
                            }
                        }
                    }
                    if (Build.VERSION.SDK_INT >= 31) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                            Column(Modifier.weight(1f)) {
                                Text("Dynamic colour", style = MaterialTheme.typography.bodyLarge)
                                Text("Use the colours of your wallpaper", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Switch(checked = dynamic, onCheckedChange = { c.settings.setDynamicColor(it) })
                        }
                    }
                }
            }
            item {
                ListItem(
                    headlineContent = { Text(org.openbanners.app.i18n.t("Reroute Banner")) },
                    supportingContent = { Text(org.openbanners.app.i18n.t("Build rerouted banners from imported UMM data.")) },
                    leadingContent = { Icon(Icons.AutoMirrored.Outlined.AltRoute, null) },
                    colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable { nav.openRerouter() },
                )
            }
            item {
                Text("On the website", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
                Text("These tools aren't in the app yet; they open openbanners.org.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            val web = listOf(
                "Mission Day planner" to "/planner",
                "Banner Together (plan with friends)" to "/lists/together",
                "Settings sync, data download, passphrase settings" to "/",
                "Translation editor" to "/translate",
                "Privacy" to "/privacy",
            )
            web.forEach { (label, path) ->
                item {
                    ListItem(
                        headlineContent = { Text(label) },
                        trailingContent = { Icon(Icons.AutoMirrored.Outlined.OpenInNew, null) },
                        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable { nav.openCustomTab(Uri.parse("https://openbanners.org$path")) },
                    )
                }
            }
            item {
                Text(
                    "OpenBanners ${BuildConfig.VERSION_NAME} (test build) · $saved banners saved for offline · Banner data from Bannergress · Map © OpenStreetMap contributors",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 12.dp),
                )
            }
        }
    }
}


@Composable
private fun SettingCard(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, content: @Composable () -> Unit) {
    Card(shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(10.dp))
                Text(title, style = MaterialTheme.typography.titleMedium)
            }
            Spacer(Modifier.size(8.dp))
            content()
        }
    }
}

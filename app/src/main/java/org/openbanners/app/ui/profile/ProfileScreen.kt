package org.openbanners.app.ui.profile

import org.openbanners.app.ui.together.openTogether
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
import androidx.compose.material.icons.automirrored.outlined.EventNote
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
import org.openbanners.app.i18n.t
import org.openbanners.app.ui.AppNav
import org.openbanners.app.i18n.t
import org.openbanners.app.i18n.tn
import org.openbanners.app.data.AuthorNotices
import org.openbanners.app.data.authorNotices
import org.openbanners.app.data.BannerFacts
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material.icons.outlined.PrivacyTip
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.AltRoute
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.ui.graphics.vector.ImageVector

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
    val saved by c.db.cache().savedDetailCount().collectAsStateWithLifecycle(0)
    var approved by remember { mutableStateOf(linksApproved(context)) }
    var notices by remember { mutableStateOf<AuthorNotices?>(null) }
    var telegram by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val overlayInstalled = remember { runCatching { context.packageManager.getPackageInfo("org.openbanners.overlay", 0); true }.getOrDefault(false) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { approved = linksApproved(context) }
    LaunchedEffect(auth.signedIn) {
        if (auth.signedIn && auth.agent == null) runCatching { c.bannergress.agentName() }.onSuccess { c.auth.setAgent(it) }
        notices = if (auth.signedIn) runCatching { c.openBanners.authorNotices() }.getOrNull() else null
    }

    Scaffold(topBar = { TopAppBar(title = { Text(t("You"), fontWeight = FontWeight.SemiBold) }, actions = {
        androidx.compose.material3.IconButton(onClick = { nav.open("settings") }) { Icon(Icons.Outlined.Settings, t("Settings")) }
    }) }) { padding ->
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
                                    if (auth.signedIn) auth.agent ?: t("Signed in with Bannergress") else t("Not signed in"),
                                    style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                                Text(
                                    if (auth.signedIn) t("Bannergress account") else t("Find, plan and walk Ingress mission banners, using the banner data from Bannergress. Sign in with your Bannergress account to keep your To do and Done lists."),
                                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                            }
                        }
                        Spacer(Modifier.size(14.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (auth.signedIn) {
                                auth.agent?.let { a -> FilledTonalButton(onClick = { nav.openAgent(a) }) { Text(t("Your banners")) } }
                                var confirmSignOut by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
                                OutlinedButton(onClick = { confirmSignOut = true }) { Text(t("Sign out")) }
                                if (confirmSignOut) androidx.compose.material3.AlertDialog(
                                    onDismissRequest = { confirmSignOut = false },
                                    title = { Text(t("Sign out?")) },
                                    text = { Text(t("Your To do and Done lists stay with your Bannergress account. This device forgets them until you sign in again.")) },
                                    confirmButton = { androidx.compose.material3.TextButton(onClick = { confirmSignOut = false; c.auth.signOut(); scope.launch { c.repo.clearAccountData() } }) { Text(t("Sign out")) } },
                                    dismissButton = { androidx.compose.material3.TextButton(onClick = { confirmSignOut = false }) { Text(t("Cancel")) } },
                                )
                            } else {
                                Button(onClick = { nav.signIn() }) { Text(t("Sign in with Bannergress")) }
                            }
                        }
                    }
                }
            }
            notices?.pending?.takeIf { it.isNotEmpty() }?.let { pending ->
                item {
                    SettingCard(Icons.Outlined.Key, tn("Passphrase answers were suggested for one of your banners", "Passphrase answers were suggested for {count} of your banners", pending.size)) {
                        Text(t("They show after 30 days unless you object. Open the banner’s Missions tab to publish or stop them."), style = MaterialTheme.typography.bodySmall)
                        pending.forEach { p ->
                            Text(
                                (p.title ?: p.bannerId) + " · " + tn("{count} answer, from {date}", "{count} answers, from {date}", p.count, "date" to BannerFacts.longDate(p.visibleAt)),
                                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { nav.openBanner(p.bannerId) }.padding(vertical = 6.dp),
                            )
                        }
                    }
                }
            }
            if (approved == false) item {
                SettingCard(Icons.Outlined.Link, t("Open openbanners.org links here")) {
                    Text(t("Off. Needed for sign-in: Android only hands the sign-in back to this app when openbanners.org links are allowed. Tap below, then Add link → openbanners.org."), style = MaterialTheme.typography.bodyMedium)
                    if (Build.VERSION.SDK_INT >= 31) FilledTonalButton(onClick = {
                        context.startActivity(Intent(Settings.ACTION_APP_OPEN_BY_DEFAULT_SETTINGS, Uri.parse("package:" + context.packageName)))
                    }, modifier = Modifier.padding(top = 8.dp)) { Text(t("Open link settings")) }
                }
            }
            item { SectionLabel(t("Tools")) }
            item { NavRow(Icons.Outlined.CalendarMonth, t("Mission Day planner"), t("Pick missions from one or more banners and put them in your own order.")) { nav.openPlanner() } }
            item { NavRow(Icons.Outlined.AltRoute, t("Reroute Banner"), null) { nav.openRerouter() } }
            item { NavRow(Icons.Outlined.Groups, t("Banner Together"), null) { nav.openTogether() } }
            item { SectionLabel(t("OpenBanners")) }
            item { NavRow(Icons.Outlined.Settings, t("Settings"), t("Language, sync between devices, your data, passphrases")) { nav.open("settings") } }
            item { NavRow(Icons.Outlined.Translate, t("Translation editor"), t("Suggest better translations for OpenBanners. A moderator checks every suggestion before everyone sees it.")) { nav.open("translate") } }
            item { NavRow(Icons.Outlined.PrivacyTip, t("Privacy"), null) { nav.open("privacy") } }
            if (!overlayInstalled) item {
                var overlayDownload by remember { mutableStateOf(false) }
                if (overlayDownload) org.openbanners.app.ui.detail.OverlayDownloadDialog(onOpen = { nav.openExternal(it) }, onDismiss = { overlayDownload = false })
                NavRow(Icons.Outlined.Layers, t("Download OpenBanners Overlay"), t("Overlay app for Android")) { overlayDownload = true }
            }
            item { NavRow(Icons.Outlined.Forum, t("Join on Telegram"), null) { telegram = true } }
            item { NavRow(Icons.Outlined.Code, t("Source code"), "github.com/Gamer1120/OpenBanners-App") { nav.openExternal("https://github.com/Gamer1120/OpenBanners-App") } }
            item {
                if (telegram) TelegramJoinDialog(nav) { telegram = false }
                Text(t("This app is not associated with Bannergress, Ingress and/or Niantic. It is an alternative, open-source front-end for Bannergress's back-end."),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 12.dp))
                Text(
                    "OpenBanners v${BuildConfig.VERSION_NAME} · " + tn("{count} banner saved for offline", "{count} banners saved for offline", saved) + " · " + t("Banner data from Bannergress") + " · " + t("© {osm} contributors", "osm" to "OpenStreetMap"),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 12.dp),
                )
            }
        }
    }
}

@Composable
fun SectionLabel(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
}

@Composable
fun NavRow(icon: ImageVector, title: String, body: String?, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = body?.let { { Text(it, maxLines = 2) } },
        leadingContent = { Icon(icon, null, tint = MaterialTheme.colorScheme.primary) },
        trailingContent = { Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null) },
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick),
    )
}

@Composable
fun SettingCard(icon: ImageVector, title: String, content: @Composable () -> Unit) {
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

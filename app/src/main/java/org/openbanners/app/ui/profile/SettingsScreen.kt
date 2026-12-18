package org.openbanners.app.ui.profile

import android.os.Build
import org.openbanners.app.data.friendlyError
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.CloudSync
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.openbanners.app.BannergressLinkActivity
import org.openbanners.app.container
import org.openbanners.app.data.ApiException
import org.openbanners.app.data.BannerFacts
import org.openbanners.app.data.MapLayer
import org.openbanners.app.data.OverlayBackupInfo
import org.openbanners.app.data.SettingsSync
import org.openbanners.app.data.ThemeMode
import org.openbanners.app.data.UserSettings
import org.openbanners.app.data.deleteOverlayBackup
import org.openbanners.app.data.exportData
import org.openbanners.app.data.exportStatus
import org.openbanners.app.data.overlayBackup
import org.openbanners.app.data.saveUserSettings
import org.openbanners.app.data.userSettings
import org.openbanners.app.i18n.I18n
import org.openbanners.app.i18n.t
import org.openbanners.app.ui.AppNav
import org.openbanners.app.ui.components.Segmented
import org.openbanners.app.ui.components.SwitchRow
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

private fun localTime(iso: String?): String {
    val at = runCatching { Instant.parse(iso) }.getOrNull() ?: return ""
    val z = at.atZone(ZoneId.systemDefault())
    val sameDay = z.toLocalDate() == java.time.LocalDate.now()
    val f = if (sameDay) DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT) else DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
    return z.format(f.withLocale(org.openbanners.app.i18n.I18n.locale()))
}

/** The website's ⋮ → Settings dialog, plus the app's appearance and map settings. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(nav: AppNav) {
    val context = LocalContext.current
    val c = context.container
    val auth by c.auth.state.collectAsStateWithLifecycle()
    val theme by c.settings.theme.collectAsStateWithLifecycle()
    val dynamic by c.settings.dynamicColor.collectAsStateWithLifecycle()
    val layer by c.settings.mapLayer.collectAsStateWithLifecycle()
    val syncStatus by c.sync.status.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var langMenu by remember { mutableStateOf(false) }

    var userSettings by remember { mutableStateOf<UserSettings?>(null) }
    var userError by remember { mutableStateOf<String?>(null) }
    var confirmBlock by remember { mutableStateOf(false) }
    var nextExport by remember { mutableStateOf<String?>(null) }
    var backup by remember { mutableStateOf<OverlayBackupInfo?>(null) }
    var backupError by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var dataMessage by remember { mutableStateOf<String?>(null) }
    var syncError by remember { mutableStateOf<String?>(null) }
    var now by remember { mutableStateOf(System.currentTimeMillis()) }

    LaunchedEffect(auth.signedIn) {
        if (!auth.signedIn) return@LaunchedEffect
        launch { runCatching { c.openBanners.userSettings() }.onSuccess { userSettings = it }.onFailure { userError = friendlyError(it) } }
        launch { runCatching { c.openBanners.exportStatus() }.onSuccess { nextExport = it.nextExportAt } }
        launch { runCatching { c.openBanners.overlayBackup() }.onSuccess { backup = it }.onFailure { backupError = true } }
    }
    val nextAt = nextExport?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() }
    val tooSoon = nextAt != null && nextAt > now
    LaunchedEffect(tooSoon, nextAt) { while (tooSoon) { delay(15_000); now = System.currentTimeMillis() } }

    // Download my data: pick where to save first, then fetch (the server allows one download an hour).
    val saveExport = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true; dataMessage = null
        scope.launch {
            try {
                val text = c.openBanners.exportData()
                withContext(Dispatchers.IO) { context.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray()) } }
                val next = runCatching { (org.openbanners.app.data.ApiJson.parseToJsonElement(text) as kotlinx.serialization.json.JsonObject)["dataExports"]
                    ?.let { (it as kotlinx.serialization.json.JsonObject)["nextExportAt"] }?.let { (it as kotlinx.serialization.json.JsonPrimitive).content } }.getOrNull()
                nextExport = next; now = System.currentTimeMillis()
                dataMessage = t("Your data was downloaded.")
            } catch (e: Exception) {
                val ae = e as? ApiException
                if (ae?.code == "export_limit") {
                    nextExport = (ae.data?.get("nextExportAt") as? kotlinx.serialization.json.JsonPrimitive)?.content; now = System.currentTimeMillis()
                } else dataMessage = t("Couldn't download your data. Try again later.")
            } finally { busy = false }
        }
    }

    Scaffold(topBar = {
        TopAppBar(title = { Text(t("Settings")) }, navigationIcon = { IconButton(onClick = { nav.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, t("Back")) } })
    }) { padding ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding() + 8.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                SettingCard(Icons.Outlined.Language, t("Language")) {
                    Box {
                        OutlinedButton(onClick = { langMenu = true }) {
                            Text(if (I18n.choice == I18n.AUTO) t("Automatic (phone language)") else I18n.LANGUAGES.first { it.code == I18n.choice }.name)
                        }
                        DropdownMenu(langMenu, onDismissRequest = { langMenu = false }) {
                            DropdownMenuItem(text = { Text(t("Automatic (phone language)")) }, onClick = { langMenu = false; c.setLanguage(I18n.AUTO) })
                            I18n.LANGUAGES.forEach { l -> DropdownMenuItem(text = { Text(l.name) }, onClick = { langMenu = false; c.setLanguage(l.code) }) }
                        }
                    }
                    Text(if (auth.signedIn && syncStatus != SettingsSync.Status.OFF) t("Saved on this device and synced with your account.") else t("Saved on this device."),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
                }
            }
            item {
                SettingCard(Icons.Outlined.Palette, t("Appearance")) {
                    Segmented(ThemeMode.entries, theme, { t(if (it == ThemeMode.SYSTEM) "System" else it.label) }, { c.settings.setTheme(it) })
                    if (Build.VERSION.SDK_INT >= 31) SwitchRow(t("Dynamic colour"), t("Use the colours of your wallpaper"), dynamic) { c.settings.setDynamicColor(it) }
                }
            }
            item {
                SettingCard(Icons.Outlined.Layers, t("Map layers")) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MapLayer.entries.forEach { l -> FilterChip(selected = l == layer, onClick = { c.settings.setMapLayer(l) }, label = { Text(t(l.label)) }) }
                    }
                    if (layer == MapLayer.STREETS || layer == MapLayer.SATELLITE) Text(t("If you pick the Streets or Satellite map layer, its map tiles come from Esri."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            item { LinksCard() }
            item {
                SettingCard(Icons.Outlined.CloudSync, t("Sync between devices")) {
                    if (!auth.signedIn) {
                        Text(t("Sign in with Bannergress to take your language, map filters, view, city and recent plans to your other devices."), style = MaterialTheme.typography.bodyMedium)
                    } else {
                        val off = syncStatus == SettingsSync.Status.OFF
                        Text(if (off) t("Syncing is off. Your settings stay on this device only.") else t("Your language, map filters, view, city and recent plans are saved with your Bannergress account, so they follow you to other devices where you sign in."), style = MaterialTheme.typography.bodyMedium)
                        if (syncError != null || syncStatus == SettingsSync.Status.ERROR) Text(t("Couldn't sync your settings right now. They're still saved on this device."), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                        var confirmRemove by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
                        val run = {
                            syncError = null
                            scope.launch { runCatching { if (off) c.sync.turnOn() else c.sync.removeFromServer() }.onFailure { syncError = friendlyError(it) } }
                        }
                        FilledTonalButton(onClick = { if (off) run() else confirmRemove = true }, enabled = syncStatus != SettingsSync.Status.SYNCING, modifier = Modifier.padding(top = 8.dp)) { Text(if (off) t("Turn syncing on") else t("Remove my synced settings")) }
                        if (confirmRemove) androidx.compose.material3.AlertDialog(
                            onDismissRequest = { confirmRemove = false },
                            title = { Text(t("Remove your synced settings?")) },
                            text = { Text(t("This deletes them from your Bannergress account and turns syncing off. They stay on this device.")) },
                            confirmButton = { TextButton(onClick = { confirmRemove = false; run() }) { Text(t("Remove")) } },
                            dismissButton = { TextButton(onClick = { confirmRemove = false }) { Text(t("Cancel")) } },
                        )
                    }
                }
            }
            item {
                SettingCard(Icons.Outlined.Download, t("Your data")) {
                    if (!auth.signedIn) {
                        Text(t("Sign in with Bannergress to download your data or manage your Overlay backup."), style = MaterialTheme.typography.bodyMedium)
                        return@SettingCard
                    }
                    Text(t("Download my data"), style = MaterialTheme.typography.titleSmall)
                    Text(if (tooSoon) t("You can download your data once an hour. Next possible at {time}.", "time" to localTime(nextExport)) else t("One JSON file with everything OpenBanners stores for your account. Once an hour."),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    dataMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                    FilledTonalButton(onClick = { saveExport.launch("openbanners-data-" + java.time.LocalDate.now() + ".json") }, enabled = !busy && !tooSoon, modifier = Modifier.padding(top = 6.dp, bottom = 12.dp)) { Text(t("Download my data")) }
                    Text(t("OpenBanners Overlay backup"), style = MaterialTheme.typography.titleSmall)
                    val b = backup?.backup
                    Text(when {
                        backup == null && !backupError -> t("Loading…")
                        b != null -> t("Last backup: {date} (app version {version}).", "date" to localTime(b.createdAt), "version" to (b.appVersion?.toString() ?: "?"))
                        backupError -> t("Couldn’t load your settings.")
                        else -> t("No backup yet. In the Overlay app: Settings → Back up to OpenBanners.")
                    }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (b != null) {
                        if (confirmDelete) {
                            Text(t("Delete the Overlay backup?"), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 6.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = {
                                    busy = true
                                    scope.launch {
                                        runCatching { c.openBanners.deleteOverlayBackup() }.onSuccess { backup = it; confirmDelete = false }.onFailure { dataMessage = t("Couldn't delete the Overlay backup. Try again later.") }
                                        busy = false
                                    }
                                }, enabled = !busy, colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError)) { Text(t("Delete")) }
                                TextButton(onClick = { confirmDelete = false }) { Text(t("Cancel")) }
                            }
                        } else FilledTonalButton(onClick = { confirmDelete = true }, enabled = !busy, modifier = Modifier.padding(top = 6.dp)) { Text(t("Delete")) }
                    }
                }
            }
            item {
                SettingCard(Icons.Outlined.Key, t("Passphrases")) {
                    val us = userSettings
                    when {
                        !auth.signedIn -> Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(t("These settings belong to your Bannergress account."), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                            FilledTonalButton(onClick = { nav.signIn() }) { Text(t("Log in")) }
                        }
                        us == null -> Text(userError ?: t("Loading…"), style = MaterialTheme.typography.bodySmall)
                        else -> Column {
                            fun change(ask: Boolean? = null, block: Boolean? = null) = scope.launch {
                                userError = null
                                try { userSettings = c.openBanners.saveUserSettings(ask, block) } catch (e: Exception) {
                                    userError = if ((e as? ApiException)?.code == "not_verified") t("Verify your agent name on Bannergress to use this.") else friendlyError(e)
                                }
                            }
                            SwitchRow(t("Ask after I mark a banner done"), t("Whether its passphrases were the mission numbers."), us.askAfterDone) { change(ask = it) }
                            SwitchRow(t("Never allow passphrases for my banners"),
                                if (us.canBlockMyBanners) t("For every banner by {agent}. Turning this on deletes their answers for good.", "agent" to (us.agent ?: "")) else t("Verify your agent name on Bannergress to use this."),
                                us.blockMyBanners, enabled = us.canBlockMyBanners) { on -> if (on) confirmBlock = true else change(block = false) }
                            if (!us.canBlockMyBanners) TextButton(onClick = { nav.openCustomTab(android.net.Uri.parse("https://bannergress.com/account")) }) { Text(t("Bannergress account page")) }
                            if (confirmBlock) {
                                Text(t("This deletes all passphrase answers on your banners for good, and nobody can add new ones."), style = MaterialTheme.typography.bodySmall)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(onClick = { change(block = true); confirmBlock = false }, colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError)) { Text(t("Delete and block")) }
                                    TextButton(onClick = { confirmBlock = false }) { Text(t("Cancel")) }
                                }
                            }
                            userError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Links → "Open Bannergress links on OpenBanners" (off by default, like OpenBanners Overlay): switches
 * BannergressLinkActivity on or off. Android 12+ also needs the user's OK under "Open by default" (bannergress.com
 * isn't ours, so no verified link): a dialog leads there, and the status line shows whether it's done.
 */
@Composable
private fun LinksCard() {
    val context = LocalContext.current
    var on by remember { mutableStateOf(runCatching { BannergressLinkActivity.isEnabled(context) }.getOrDefault(false)) }
    var approved by remember { mutableStateOf(BannergressLinkActivity.isLinkHandlingApproved(context)) }
    var setup by remember { mutableStateOf(false) }
    // Back from Android settings: the OK may have changed there.
    LifecycleResumeEffect(Unit) {
        on = runCatching { BannergressLinkActivity.isEnabled(context) }.getOrDefault(false)
        approved = BannergressLinkActivity.isLinkHandlingApproved(context)
        onPauseOrDispose { }
    }
    SettingCard(Icons.Outlined.Link, t("Links")) {
        SwitchRow(t("Open Bannergress links on OpenBanners"),
            t("Banner links to bannergress.com from other apps open the same banner in this app. Links in your browser stay on Bannergress."), on) { next ->
            if (runCatching { BannergressLinkActivity.setEnabled(context, next) }.isSuccess) {
                on = next
                approved = BannergressLinkActivity.isLinkHandlingApproved(context)
                if (next && !approved) setup = true
            }
        }
        if (on && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Column(Modifier.fillMaxWidth().clickable { BannergressLinkActivity.openLinkSettings(context) }.padding(vertical = 6.dp)) {
                Text(t("Status"), style = MaterialTheme.typography.bodyLarge)
                Text(if (approved) t("Active") else t("Not set up yet: tap to finish in Android settings"), style = MaterialTheme.typography.bodySmall,
                    color = if (approved) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error)
            }
        }
    }
    if (setup) androidx.compose.material3.AlertDialog(
        onDismissRequest = { setup = false },
        title = { Text(t("One more step")) },
        text = { Text(t("Android needs your OK once before this app may open bannergress.com links. On the next screen, tap “Add link”, tick bannergress.com and www.bannergress.com, and tap “Add”.")) },
        confirmButton = { TextButton(onClick = { setup = false; BannergressLinkActivity.openLinkSettings(context) }) { Text(t("Open settings")) } },
        dismissButton = { TextButton(onClick = { setup = false }) { Text(t("Later")) } },
    )
}

@Suppress("unused") private val keepImport = BannerFacts

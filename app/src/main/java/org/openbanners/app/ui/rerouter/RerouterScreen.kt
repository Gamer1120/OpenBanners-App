package org.openbanners.app.ui.rerouter

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.AltRoute
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.delay
import org.openbanners.app.i18n.t
import org.openbanners.app.i18n.tn
import org.openbanners.app.rerouter.GeneratedRoute
import org.openbanners.app.rerouter.PoolPortal
import org.openbanners.app.rerouter.RerouterDraft
import org.openbanners.app.rerouter.RerouterWorkspace
import org.openbanners.app.rerouter.RouteGenerator
import org.openbanners.app.rerouter.Umm
import org.openbanners.app.ui.AppNav

private const val PORTAL_LIST_LIMIT = 120
private val LOOP_CLOSURE_OPTIONS = listOf(
    Umm.LOOP_CLOSURE_MODE_STRICT to "Strict loop",
    Umm.LOOP_CLOSURE_MODE_PREFER to "Prefer loop",
    Umm.LOOP_CLOSURE_MODE_NO_LOOP to "No loop",
)

/**
 * Native port of the website's Banner Rerouter (/rerouter): import a UMM export (or, in the app, a banner),
 * pick start/end portal, mission count, distance limits and loop closure, generate a reroute on the device,
 * preview it on the map and export it back to UMM.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun RerouterScreen(nav: AppNav, bannerId: String? = null, vm: RerouterViewModel = viewModel()) {
    val loaded by vm.loaded.collectAsStateWithLifecycle()
    val state by vm.workspace.collectAsStateWithLifecycle()
    val importing by vm.importing.collectAsStateWithLifecycle()
    val generation by vm.generation.collectAsStateWithLifecycle()
    val importError by vm.importError.collectAsStateWithLifecycle()
    val actionError by vm.actionError.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val pendingBanner by vm.pendingBanner.collectAsStateWithLifecycle()
    val draft = state.activeDraft
    val generating = generation != null
    val busy = importing || generating
    val dark = isSystemInDarkTheme()
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(bannerId, loaded) { if (bannerId != null && loaded) vm.importBanner(bannerId) }
    LaunchedEffect(message) { message?.let { snackbar.showSnackbar(it); vm.messageShown() } }
    // Errors are the list's first items: scroll up to them (a refused import would otherwise appear above the view).
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    LaunchedEffect(importError, actionError) { if (importError != null || actionError != null) listState.animateScrollToItem(0) }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) vm.importUri(uri) }
    var exportRoute by remember { mutableStateOf<GeneratedRoute?>(null) }
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val route = exportRoute
        if (uri != null && route != null) vm.export(route, uri)
        exportRoute = null
    }
    val startExport = { route: GeneratedRoute ->
        exportRoute = route
        exportLauncher.launch(RouteGenerator.routeFileName(route.metadata.title))
    }
    val openImport = { if (!busy) importLauncher.launch(arrayOf("*/*")) }

    var confirmClear by remember { mutableStateOf(false) }
    var portalQuery by rememberSaveable(draft?.id) { mutableStateOf("") }
    var minText by rememberSaveable(draft?.id) { mutableStateOf(RerouterWorkspace.kilometersText(draft?.routeOptions?.minLoopDistanceMeters)) }
    var maxText by rememberSaveable(draft?.id) { mutableStateOf(RerouterWorkspace.kilometersText(draft?.routeOptions?.maxLoopDistanceMeters)) }
    var picker by remember { mutableStateOf<String?>(null) }
    var historyOpen by rememberSaveable { mutableStateOf(false) }
    var poolOpen by rememberSaveable { mutableStateOf(false) }
    var currentOpen by rememberSaveable { mutableStateOf(true) }

    val committedMin = draft?.routeOptions?.minLoopDistanceMeters
    val committedMax = draft?.routeOptions?.maxLoopDistanceMeters
    LaunchedEffect(committedMin) { if (RerouterWorkspace.parseKilometers(minText) != committedMin) minText = RerouterWorkspace.kilometersText(committedMin) }
    LaunchedEffect(committedMax) { if (RerouterWorkspace.parseKilometers(maxText) != committedMax) maxText = RerouterWorkspace.kilometersText(committedMax) }
    LaunchedEffect(minText, maxText) {
        delay(250)
        if (draft != null && !generating &&
            (RerouterWorkspace.parseKilometers(minText) != committedMin || RerouterWorkspace.parseKilometers(maxText) != committedMax)
        ) vm.commitDistances(minText, maxText)
    }
    val currentRoute = draft?.currentGeneratedRoute
    LaunchedEffect(currentRoute?.id) { if (currentRoute != null) currentOpen = true }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(t("Banner Rerouter"), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { IconButton(onClick = { nav.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, t("Back")) } },
                actions = {
                    if (draft != null) {
                        IconButton(onClick = openImport, enabled = !busy) { Icon(Icons.Outlined.UploadFile, t("Import another banner")) }
                        IconButton(onClick = { confirmClear = true }, enabled = !busy) { Icon(Icons.Outlined.DeleteOutline, t("Clear workspace")) }
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        if (!loaded) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            return@Scaffold
        }
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
            LazyColumn(
                Modifier.widthIn(max = 920.dp).fillMaxSize(),
                state = listState,
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (draft == null) {
                    item(key = "intro") {
                        SectionCard {
                            Text(t("Banner Rerouter"), style = MaterialTheme.typography.headlineSmall)
                            Text(
                                t("Import an existing banner from an Ultimate Mission Maker (UMM) export, choose a start portal, optional end portal, and mission count, generate a reroute, and export the result back to UMM. All data you import stays on your machine and is not sent to OpenBanners and will never be. This tool works best when you import a very large banner or multiple banners, and then make a smaller banner out of it, since the tool uses portals from the imported banner(s) for rerouting."),
                                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                t("You can also open a banner in the app and choose Reroute this banner in its menu."),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Button(onClick = openImport, enabled = !busy) {
                                if (importing) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Icon(Icons.Outlined.UploadFile, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(t("Import banner UMM"))
                            }
                        }
                    }
                }
                importError?.let { item(key = "importError") { ErrorCard(it) } }
                actionError?.let { item(key = "actionError") { ErrorCard(it) } }
                generation?.let { g ->
                    item(key = "generation") { GenerationCard(g, onCancel = { vm.cancelGeneration() }) }
                }
                if (draft != null) {
                    item(key = "header") { DraftHeader(draft) }
                    item(key = "settings") {
                        SettingsCard(
                            draft = draft, generating = generating, busy = busy, minText = minText, maxText = maxText,
                            onMinText = { minText = it }, onMaxText = { maxText = it },
                            onPick = { picker = it }, vm = vm,
                            onGenerate = { vm.generate(minText, maxText) },
                            onExport = { draft.currentGeneratedRoute?.let(startExport) },
                        )
                    }
                    item(key = "map") {
                        SectionCard(padding = 0.dp) {
                            Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp)) {
                                Text(t("Preview map"), style = MaterialTheme.typography.titleMedium)
                                Text(
                                    if (currentRoute != null) t("The current reroute preview is rendered locally.") else t("Generate a reroute to preview the updated mission flow."),
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Spacer(Modifier.height(10.dp))
                            RerouteMap(currentRoute, dark, Modifier.fillMaxWidth().height(380.dp))
                        }
                    }
                    item(key = "current") {
                        CollapsibleCard(
                            title = t("Current reroute"),
                            expanded = currentOpen,
                            onToggle = { currentOpen = !currentOpen },
                            badges = {
                                if (currentRoute != null) {
                                    val s = currentRoute.summary
                                    InfoChip(tn("{count} portal", "{count} portals", s.portalCount))
                                    InfoChip(tn("{count} mission", "{count} missions", s.missionCount))
                                    InfoChip(RerouterText.summaryDistance(s))
                                    InfoChip(t("Tail {gap}", "gap" to t(s.tailGapLabel)))
                                    InfoChip(t("Target fit {fit}", "fit" to s.targetFitLabel))
                                } else {
                                    Text(t("No active reroute"), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                                }
                            },
                        ) {
                            if (currentRoute == null) {
                                Text(t("No reroute is active yet. Import a banner and generate a reroute."), color = MaterialTheme.colorScheme.onSurfaceVariant)
                            } else {
                                Text(RerouterText.summaryDescription(currentRoute.summary), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                                currentRoute.missions.forEach { mission ->
                                    Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
                                        Column(Modifier.padding(12.dp)) {
                                            Text(mission.title, fontWeight = FontWeight.SemiBold)
                                            Text(mission.portals.joinToString(" → ") { it.title }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                    }
                                }
                            }
                        }
                    }
                    item(key = "history") {
                        val entries = draft.routeHistory.sortedByDescending { it.createdAt }
                        CollapsibleCard(
                            title = t("Route history"),
                            expanded = historyOpen,
                            onToggle = { historyOpen = !historyOpen },
                            badges = { InfoChip(tn("{count} saved reroute", "{count} saved reroutes", entries.size), icon = true) },
                        ) {
                            if (entries.isEmpty()) Text(t("No reroutes have been generated yet."), color = MaterialTheme.colorScheme.onSurfaceVariant)
                            entries.forEach { entry ->
                                Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
                                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text(entry.label, fontWeight = FontWeight.SemiBold)
                                        Text(RerouterText.timestamp(entry.createdAt), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                            InfoChip(tn("{count} portal", "{count} portals", entry.summary.portalCount))
                                            InfoChip(tn("{count} mission", "{count} missions", entry.summary.missionCount))
                                            InfoChip(RerouterText.summaryDistance(entry.summary))
                                            InfoChip(t("Target fit {fit}", "fit" to RerouterText.percentage(entry.summary.targetFitScore)))
                                        }
                                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            OutlinedButton(onClick = { vm.restoreHistoryEntry(entry.id) }, enabled = !generating && entry.route != null) {
                                                Icon(Icons.Outlined.Restore, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(t("Restore"))
                                            }
                                            OutlinedButton(onClick = { entry.route?.let(startExport) }, enabled = !generating && entry.route != null) {
                                                Icon(Icons.Outlined.Download, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(t("Export"))
                                            }
                                            OutlinedButton(onClick = { vm.deleteHistoryEntry(entry.id) }, enabled = !generating) {
                                                Icon(Icons.Outlined.DeleteOutline, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(t("Delete"))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    item(key = "pool") {
                        val filtered = remember(draft.portalPool, portalQuery) {
                            val q = portalQuery.trim().lowercase()
                            draft.portalPool.filter { q.isEmpty() || RerouterText.portalSearchText(it).contains(q) }
                        }
                        CollapsibleCard(
                            title = t("Imported portal pool"),
                            expanded = poolOpen,
                            onToggle = { poolOpen = !poolOpen },
                            badges = { InfoChip(tn("{count} matching portal", "{count} matching portals", filtered.size)) },
                        ) {
                            Text(
                                t("Require a portal to force it into the reroute. Disable keeps it visible but excludes it from routing, and delete removes it from this local workspace."),
                                color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium,
                            )
                            OutlinedTextField(
                                value = portalQuery, onValueChange = { portalQuery = it }, enabled = !generating, singleLine = true,
                                label = { Text(t("Search portals")) }, placeholder = { Text(t("Search by portal title or imported mission")) },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            val excluded = draft.excludedPortalKeys.toHashSet()
                            val required = draft.requiredPortalKeys.toHashSet()
                            filtered.take(PORTAL_LIST_LIMIT).forEach { portal ->
                                PortalRow(
                                    portal, disabled = excluded.contains(portal.portalKey), required = required.contains(portal.portalKey), enabled = !generating,
                                    onRequire = { vm.toggleRequired(portal.portalKey) }, onDisable = { vm.toggleDisabled(portal.portalKey) },
                                    onDelete = { vm.deletePortal(portal.portalKey) },
                                )
                            }
                            if (filtered.size > PORTAL_LIST_LIMIT) {
                                Text(
                                    t("Showing the first {count} matching portals. Narrow the search to inspect a smaller subset.", "count" to PORTAL_LIST_LIMIT),
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (filtered.isEmpty()) Text(t("No portals match the current filter."), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }

    if (pendingBanner != null) {
        AlertDialog(
            onDismissRequest = { vm.keepCurrent() },
            title = { Text(t("Replace the current reroute?")) },
            text = { Text(t("Rerouting this banner replaces the banner in the workspace, its current reroute and the saved route history. Export a reroute first if you want to keep it.")) },
            confirmButton = {
                Button(onClick = { vm.confirmReplace() }, colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError)) {
                    Text(t("Replace"))
                }
            },
            dismissButton = { TextButton(onClick = { vm.keepCurrent() }) { Text(t("Keep the current reroute")) } },
        )
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text(t("Clear workspace?")) },
            text = { Text(t("This removes the imported banner, the current reroute, and the saved route history from this local workspace.")) },
            confirmButton = {
                Button(onClick = { confirmClear = false; vm.clearWorkspace() }, colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError)) {
                    Icon(Icons.Outlined.DeleteOutline, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(t("Clear workspace"))
                }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text(t("Cancel")) } },
        )
    }

    val which = picker
    if (which != null && draft != null) {
        PortalPickerDialog(
            title = if (which == "start") t("Start portal") else t("End portal"),
            portals = remember(draft) {
                RouteGenerator.activePortals(draft).filter { which == "start" || it.portalKey != draft.selectedStartPortalKey }.sortedWith(RerouterText.byTitle)
            },
            selectedKey = if (which == "start") draft.selectedStartPortalKey else draft.selectedEndPortalKey,
            allowNone = which == "end",
            onPick = { key ->
                if (which == "start") key?.let(vm::setStart) else vm.setEnd(key)
                picker = null
            },
            onDismiss = { picker = null },
        )
    }
}

@Composable
private fun SectionCard(padding: androidx.compose.ui.unit.Dp = 16.dp, content: @Composable () -> Unit) {
    Card(
        Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(Modifier.padding(padding), verticalArrangement = Arrangement.spacedBy(10.dp)) { content() }
        if (padding == 0.dp) Spacer(Modifier.height(0.dp))
    }
}

@Composable
private fun ErrorCard(text: String) {
    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.errorContainer, modifier = Modifier.fillMaxWidth()) {
        Text(text, color = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.padding(14.dp))
    }
}

@Composable
private fun WarningCard(text: String) {
    Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.tertiaryContainer, modifier = Modifier.fillMaxWidth()) {
        Text(text, color = MaterialTheme.colorScheme.onTertiaryContainer, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(12.dp))
    }
}

@Composable
private fun InfoChip(text: String, highlighted: Boolean = false, icon: Boolean = false) {
    Surface(
        shape = RoundedCornerShape(50),
        color = if (highlighted) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = if (highlighted) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
    ) {
        Row(Modifier.padding(horizontal = 10.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
            if (icon) { Icon(Icons.Outlined.History, null, Modifier.size(14.dp)); Spacer(Modifier.width(4.dp)) }
            Text(text, style = MaterialTheme.typography.labelMedium)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CollapsibleCard(
    title: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    badges: @Composable () -> Unit,
    content: @Composable () -> Unit,
) {
    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Row(Modifier.fillMaxWidth().clickable(onClick = onToggle).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { badges() }
            }
            Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null)
        }
        AnimatedVisibility(expanded) {
            Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { content() }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DraftHeader(draft: RerouterDraft) {
    val active = RouteGenerator.countActivePortals(draft)
    val disabled = Math.max(0, draft.portalPool.size - active)
    SectionCard {
        Text(draft.metadata.title.ifEmpty { "Rerouted Banner" }, style = MaterialTheme.typography.titleLarge)
        Text(
            t("Imported from {file} on {date}", "file" to draft.source.fileName.ifEmpty { t("UMM file") }, "date" to RerouterText.timestamp(draft.source.importedAt)),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            InfoChip(tn("{count} imported mission", "{count} imported missions", draft.importSummary.importedMissionCount))
            InfoChip(tn("{count} unique portal", "{count} unique portals", draft.importSummary.uniquePortalCount))
            InfoChip(tn("{count} active portal", "{count} active portals", active), highlighted = true)
            if (disabled > 0) InfoChip(t("{count} disabled", "count" to disabled))
            if (draft.requiredPortalKeys.isNotEmpty()) InfoChip(t("{count} required", "count" to draft.requiredPortalKeys.size))
        }
        draft.importedMissionSet.missionSetDescription?.trim()?.takeIf { it.isNotEmpty() }?.let {
            Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsCard(
    draft: RerouterDraft,
    generating: Boolean,
    busy: Boolean,
    minText: String,
    maxText: String,
    onMinText: (String) -> Unit,
    onMaxText: (String) -> Unit,
    onPick: (String) -> Unit,
    vm: RerouterViewModel,
    onGenerate: () -> Unit,
    onExport: () -> Unit,
) {
    val active = RouteGenerator.countActivePortals(draft)
    val requiredPortalCount = draft.metadata.missionCount * Umm.PORTALS_PER_MISSION
    val reserved = RerouterWorkspace.reservedPortalCount(draft)
    val minM = RerouterWorkspace.parseKilometers(minText)
    val maxM = RerouterWorkspace.parseKilometers(maxText)
    val invalidWindow = minM != null && maxM != null && minM > maxM
    val tooManyRequired = reserved > requiredPortalCount
    val enoughPortals = active >= requiredPortalCount
    val canGenerate = !busy && enoughPortals && !invalidWindow && !tooManyRequired
    val portalTitle = { key: String? -> draft.portalPool.firstOrNull { it.portalKey == key }?.title }
    SectionCard {
        Text(t("Reroute settings"), style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(draft.metadata.title, vm::setTitle, label = { Text(t("Banner title")) }, enabled = !generating, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(draft.metadata.description, vm::setDescription, label = { Text(t("Banner description")) }, enabled = !generating, minLines = 3, modifier = Modifier.fillMaxWidth())
        SelectField(
            label = t("Banner length"),
            value = tn("{count} mission", "{count} missions", draft.metadata.missionCount),
            options = RerouterWorkspace.missionCountOptions(draft).map { it to tn("{count} mission", "{count} missions", it) },
            enabled = !generating,
            helper = t("Mission counts stay in Ingress banner increments of six."),
            onSelect = vm::setMissionCount,
        )
        PickerField(t("Start portal"), portalTitle(draft.selectedStartPortalKey) ?: "", t("The reroute is anchored to this portal."), !generating) { onPick("start") }
        PickerField(t("End portal"), portalTitle(draft.selectedEndPortalKey) ?: "-", t("Optional. If set, this portal must be the final portal in the reroute."), !generating) { onPick("end") }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(
                minText, onMinText, label = { Text(t("Minimum distance (km)")) }, enabled = !generating, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), supportingText = { Text(t("Optional hard route-distance floor.")) },
                modifier = Modifier.weight(1f),
            )
            OutlinedTextField(
                maxText, onMaxText, label = { Text(t("Maximum distance (km)")) }, enabled = !generating, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), supportingText = { Text(t("Optional hard route-distance ceiling.")) },
                modifier = Modifier.weight(1f),
            )
        }
        val mode = draft.routeOptions.normalized().loopClosureMode
        SelectField(
            label = t("Loop closure"),
            value = t(LOOP_CLOSURE_OPTIONS.firstOrNull { it.first == mode }?.second ?: "Prefer loop"),
            options = LOOP_CLOSURE_OPTIONS.map { it.first to t(it.second) },
            enabled = !generating,
            helper = t("Choose whether the reroute should close back near the start or stay open."),
            onSelect = vm::setLoopClosure,
        )
        if (invalidWindow) WarningCard(t("Maximum distance must be greater than or equal to minimum distance."))
        if (tooManyRequired) {
            WarningCard(
                t("The current start portal, end portal, and required portals need {slots} route slots, but a {missions}-mission reroute only has {portals}.",
                    "slots" to reserved, "missions" to draft.metadata.missionCount, "portals" to requiredPortalCount),
            )
        }
        if (!enoughPortals) {
            WarningCard(
                t("This reroute needs {portals} imported portals for {missions} missions, but only {available} are currently available.",
                    "portals" to requiredPortalCount, "missions" to draft.metadata.missionCount, "available" to active),
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = onGenerate, enabled = canGenerate) {
                if (generating) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                else Icon(Icons.AutoMirrored.Outlined.AltRoute, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(if (generating) t("Generating reroute...") else t("Generate reroute"))
            }
            OutlinedButton(onClick = onExport, enabled = draft.currentGeneratedRoute != null && !generating) {
                Icon(Icons.Outlined.Download, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(t("Export current UMM"))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> SelectField(label: String, value: String, options: List<Pair<T, String>>, enabled: Boolean, helper: String, onSelect: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = open && enabled, onExpandedChange = { if (enabled) open = it }) {
        OutlinedTextField(
            value = value, onValueChange = {}, readOnly = true, enabled = enabled, label = { Text(label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = open) }, supportingText = { Text(helper) },
            modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable, enabled).fillMaxWidth(),
        )
        ExposedDropdownMenu(expanded = open && enabled, onDismissRequest = { open = false }) {
            options.forEach { (option, text) ->
                DropdownMenuItem(text = { Text(text) }, onClick = { open = false; onSelect(option) })
            }
        }
    }
}

@Composable
private fun PickerField(label: String, value: String, helper: String, enabled: Boolean, onClick: () -> Unit) {
    Box {
        OutlinedTextField(
            value = value, onValueChange = {}, readOnly = true, enabled = enabled, label = { Text(label) }, singleLine = true,
            trailingIcon = { Icon(Icons.Outlined.ExpandMore, null) }, supportingText = { Text(helper) }, modifier = Modifier.fillMaxWidth(),
        )
        Box(Modifier.matchParentSize().padding(bottom = 22.dp).clickable(enabled = enabled, onClick = onClick))
    }
}

@Composable
private fun PortalPickerDialog(title: String, portals: List<PoolPortal>, selectedKey: String?, allowNone: Boolean, onPick: (String?) -> Unit, onDismiss: () -> Unit) {
    var query by remember { mutableStateOf("") }
    val filtered = remember(portals, query) {
        val q = query.trim().lowercase()
        portals.filter { q.isEmpty() || RerouterText.portalSearchText(it).contains(q) }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(query, { query = it }, singleLine = true, label = { Text(t("Search portals")) }, modifier = Modifier.fillMaxWidth())
                LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    if (allowNone) item { PickRow("-", null, selectedKey == null) { onPick(null) } }
                    items(filtered, key = { it.portalKey }) { p ->
                        PickRow(p.title, p.sourceMissionTitle, p.portalKey == selectedKey) { onPick(p.portalKey) }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(t("Cancel")) } },
    )
}

@Composable
private fun PickRow(title: String, subtitle: String?, selected: Boolean, onClick: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp, horizontal = 4.dp),
    ) {
        Text(title, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal, color = if (selected) MaterialTheme.colorScheme.primary else Color.Unspecified)
        subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }
    }
    HorizontalDivider()
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PortalRow(
    portal: PoolPortal,
    disabled: Boolean,
    required: Boolean,
    enabled: Boolean,
    onRequire: () -> Unit,
    onDisable: () -> Unit,
    onDelete: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(portal.title, fontWeight = FontWeight.SemiBold, color = if (disabled) MaterialTheme.colorScheme.onSurfaceVariant else Color.Unspecified)
                    Text(
                        t("Imported mission {number}", "number" to portal.sourceMissionIndex + 1) + (portal.sourceMissionTitle?.let { " • " + it } ?: ""),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                InfoChip(if (required) t("Required") else if (disabled) t("Disabled") else t("Active"), highlighted = required)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (required) {
                    FilledTonalButton(onClick = onRequire, enabled = enabled) { Text(t("Required")) }
                } else {
                    OutlinedButton(onClick = onRequire, enabled = enabled) { Text(t("Require")) }
                }
                if (disabled) {
                    Button(
                        onClick = onDisable, enabled = enabled,
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.errorContainer, contentColor = MaterialTheme.colorScheme.onErrorContainer),
                    ) { Text(t("Disabled")) }
                } else {
                    OutlinedButton(onClick = onDisable, enabled = enabled) { Text(t("Disable")) }
                }
                OutlinedButton(onClick = onDelete, enabled = enabled, colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text(t("Delete")) }
            }
        }
    }
}

@Composable
private fun GenerationCard(g: Generation, onCancel: () -> Unit) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(g.startedAt) {
        while (true) {
            now = System.currentTimeMillis()
            delay(1000)
        }
    }
    val elapsed = now - g.startedAt
    val p = g.progress
    Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(10.dp))
                Text(t("Generating reroute locally..."), fontWeight = FontWeight.Bold)
            }
            RerouterText.workers(p)?.let { Text(it, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center) }
            RerouterText.statusLines(g.routeOptions, elapsed).forEach { Text(it, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center) }
            RerouterText.candidateProgress(p)?.let { Text(it, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center) }
            if (p != null) {
                Text(
                    tn("Rejected {count} candidate so far.", "Rejected {count} candidates so far.", p.rejectedCandidateCount, "count" to RerouterText.number(p.rejectedCandidateCount)),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            val total = p?.totalCandidateCount
            if (total != null && total > 0) {
                LinearProgressIndicator(progress = { ((p.progressRatio ?: 0.0).coerceIn(0.0, 1.0)).toFloat() }, modifier = Modifier.fillMaxWidth())
            } else if (p?.isContinuingUniqueSearch == true) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            Text(
                t("Elapsed {time}. You can keep this page open or cancel generation to change the draft.", "time" to RerouterText.elapsed(elapsed)),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
            )
            OutlinedButton(onClick = onCancel) { Text(t("Cancel generation")) }
        }
    }
}

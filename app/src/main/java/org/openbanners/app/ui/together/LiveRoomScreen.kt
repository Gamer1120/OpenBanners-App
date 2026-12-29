package org.openbanners.app.ui.together

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ExitToApp
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.GroupAdd
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Scaffold
import org.openbanners.app.ui.components.BannerListDetail
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import org.openbanners.app.data.BannerSummary
import org.openbanners.app.i18n.t
import org.openbanners.app.i18n.tn
import org.openbanners.app.together.CatalogBanner
import org.openbanners.app.together.GroupClause
import org.openbanners.app.together.GroupComparison
import org.openbanners.app.together.GroupParticipant
import org.openbanners.app.ui.AppNav
import org.openbanners.app.ui.components.BannerCard

// Strong status colours from the shared palette (ui/theme/StatusColors.kt).
private val STATUS_COLORS = mapOf(
    "todo" to Color(org.openbanners.app.ui.theme.StatusColors.DarkTodo.strong),
    "done" to Color(org.openbanners.app.ui.theme.StatusColors.DarkDone.strong),
    "hidden" to Color(org.openbanners.app.ui.theme.StatusColors.DarkHidden.strong),
    "unlisted" to Color(0xFF8FA3B5),
)

private fun CatalogBanner.toSummary(myStatus: String?) = BannerSummary(
    id = id, title = title, formattedAddress = formattedAddress, lengthMeters = lengthMeters,
    numberOfMissions = numberOfMissions ?: 0, numberOfDisabledMissions = numberOfDisabledMissions ?: 0, picture = picture,
    listType = when (myStatus) { "hidden" -> "blacklist"; "todo", "done" -> myStatus; else -> null },
)

/** /lists/together/<placeId>[/live/<roomId>]: a native port of the website's BannerTogetherLivePage. */
@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun LiveRoomScreen(placeId: String, roomId: String?, hash: String?, nav: AppNav) {
    val context = LocalContext.current
    val vm: LiveRoomViewModel = viewModel(key = "together-live:$placeId:$roomId:$hash") { LiveRoomViewModel(context, placeId, roomId, hash) }
    val s by vm.state.collectAsStateWithLifecycle()
    // Off the main thread: a big country's catalog (~14,000 banners) takes a moment to compare and sort.
    val comparison by produceState(
        initialValue = LiveComparison(emptyList(), null, null, emptyList()),
        s.access, s.membership, s.catalog, s.catalogStatus, s.clauses, s.peerStates, s.remoteSnapshots, s.sortOption, s.ascending, s.showOffline,
    ) { value = withContext(Dispatchers.Default) { vm.comparison(s) } }
    val placeLabel = s.place?.let { it.formattedAddress ?: it.longName ?: it.shortName } ?: placeId
    val access = s.access
    val busy = s.operation != null

    // Unfolded Fold / tablet: a matching banner opens beside the room (draggable divider); phones open its page.
    BannerListDetail(nav, hideEmptyDetail = true, phoneOpensPage = true, splitKey = "together") { openBanner, openId ->
    Scaffold(topBar = { TogetherTopBar(nav, placeLabel, if (roomId != null) t("Live peer room") else t("Start a live peer room")) }) { padding ->
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding() + 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            s.placeError?.let { item { Notice("error", it) } }
            s.roomError?.let { item { Notice("error", it, action = t("Start new"), onAction = { nav.openTogetherPlace(placeId) }) } }
            s.feedback?.let { f -> item { Notice(f.severity, f.message, action = "✕", onAction = { vm.dismissFeedback() }) } }
            if (s.membershipStatus == "auth-required" && s.placeStatus == "ready") item {
                Notice("info", t("Authenticate with Bannergress when you want to compare or share your Todo, Done, and Hide lists."), action = t("Authenticate"), onAction = { nav.signIn() })
            }
            if (s.membershipStatus == "error") item { Notice("error", s.membershipError.orEmpty(), action = t("Retry"), onAction = { vm.loadMembership(true) }) }
            if (s.catalogStatus == "error") item { Notice("error", s.catalogError.orEmpty(), action = t("Retry"), onAction = { vm.loadCatalog(true) }) }

            val loading = s.placeStatus == "loading" || s.membershipStatus in setOf("loading", "refreshing") || s.catalogStatus in setOf("loading", "refreshing") || s.roomStatus == "reconnecting"
            if (loading && s.roomStatus != "error") item {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                    Text(
                        when {
                            s.roomStatus == "reconnecting" -> t("Rejoining live room...")
                            s.membershipStatus in setOf("loading", "refreshing") ->
                                if (s.membershipProgress > 0) t("Loading private lists ({count})...", "count" to s.membershipProgress) else t("Loading private lists...")
                            s.catalogStatus in setOf("loading", "refreshing") ->
                                if (s.catalog.isNotEmpty()) t("Loading place catalog ({count})...", "count" to s.catalog.size) else t("Loading place catalog...")
                            else -> t("Loading place...")
                        },
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            val cachedAt = listOfNotNull(
                s.membership?.capturedAt?.takeIf { s.membershipSource == "cache" },
                s.catalogCapturedAt?.takeIf { s.catalogSource == "cache" },
            ).minOrNull()
            if (cachedAt != null) item {
                Notice(
                    "info",
                    t("Using browser-cached comparison data from {date} ({age}).", "date" to formatDateTime(cachedAt), "age" to formatAge(cachedAt)),
                    action = t("Refresh lists"),
                    onAction = { if (s.membershipStatus != "refreshing" && s.catalogStatus != "refreshing") vm.refreshLists() },
                )
            }

            if (roomId == null && s.placeStatus == "ready") item {
                SectionCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.Groups, null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(t("New peer room"), style = MaterialTheme.typography.titleMedium)
                            Text(t("Up to {count} people", "count" to LiveRoomViewModel.MAX_ROOM_PARTICIPANTS), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Button(
                        onClick = {
                            vm.createRoom { newRoomId, url ->
                                val services = TogetherServices.get(context)
                                services.pendingFeedback = if (copyToClipboard(context, url)) "success" to t("Live room invite copied.")
                                else "warning" to t("The room was created, but the invite could not be copied.")
                                nav.openTogetherRoom(placeId, newRoomId, replace = true)
                            }
                        },
                        enabled = !busy && s.placeStatus == "ready",
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        if (s.operation == "create") CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Icon(Icons.Outlined.GroupAdd, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(t("Create and copy invite"))
                    }
                    Notice("info", t("Creating a room does not share your lists. Keep this screen open while other people join."))
                }
            }

            if (roomId != null && s.invite != null && access == null && s.roomStatus != "error") item {
                SectionCard {
                    Text(t("Join live room"), style = MaterialTheme.typography.titleMedium)
                    Text(t("Your Bannergress lists remain private after joining."), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Button(onClick = { vm.joinRoom() }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                        if (s.operation == "join") CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Icon(Icons.Outlined.GroupAdd, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(t("Join room"))
                    }
                    Notice("warning", t("Anyone holding the invite can join and decrypt data that room members explicitly share while connected."))
                }
            }

            if (roomId != null && access != null) item {
                RoomCard(vm, s, nav)
            }

            if (access != null && s.membershipStatus == "ready" && comparison.participants.size < 2) item {
                Notice("info", t("A connected participant needs to enable list sharing before comparisons appear."))
            }

            if (comparison.participants.size >= 2 && access != null) item {
                SectionCard {
                    Text(t("Compare shared list states"), style = MaterialTheme.typography.titleMedium)
                    ComparisonBuilder(comparison.participants, access.participantId, s.clauses, comparison.evaluation?.results?.size ?: 0) { vm.setClauses(it) }
                    comparison.error?.let { Notice("warning", it) }
                }
            }

            val evaluation = comparison.evaluation
            if (comparison.participants.size >= 2 && s.catalogStatus == "ready" && comparison.error == null && evaluation != null && access != null) {
                item { Text(t("Matching banners"), style = MaterialTheme.typography.titleMedium) }
                if (evaluation.results.isNotEmpty()) item {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GroupComparison.SORT_OPTIONS.forEach { option ->
                            FilterChip(
                                selected = s.sortOption == option,
                                onClick = { vm.sortBy(option) },
                                label = { Text(t(option) + if (s.sortOption == option) (if (s.ascending) " ↑" else " ↓") else "") },
                            )
                        }
                        FilterChip(selected = s.showOffline, onClick = { vm.setShowOffline(!s.showOffline) }, label = { Text(t("Show offline banners")) })
                    }
                }
                if (evaluation.missingMatchingCatalogCount > 0) item {
                    Notice("warning", tn(
                        "{count} shared list entry matches this comparison but cannot be shown because it is missing from the current place catalog.",
                        "{count} shared list entries match this comparison but cannot be shown because they are missing from the current place catalog.",
                        evaluation.missingMatchingCatalogCount,
                    ))
                } else if (evaluation.missingCatalogCount > 0) item {
                    Notice("info", tn(
                        "{count} shared list entry is no longer available in this place catalog.",
                        "{count} shared list entries are no longer available in this place catalog.",
                        evaluation.missingCatalogCount,
                    ))
                }
                if (evaluation.results.isEmpty()) item {
                    Notice("info", if (evaluation.missingMatchingCatalogCount > 0) t("No matching catalog cards are available.") else t("No banners match this comparison."))
                } else if (comparison.filtered.isEmpty()) item {
                    Notice("info", t("No banners matched this selection."), action = t("Show offline banners"), onAction = { vm.setShowOffline(true) })
                }
                items(comparison.filtered.take(s.visibleCount), key = { "result-" + it.id }) { result ->
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            comparison.participants.forEach { p ->
                                val status = result.participantStatuses[p.id] ?: "unlisted"
                                StatusChip(p.label + ": " + t(GroupComparison.STATUS_LABELS.getValue(status)), status)
                            }
                        }
                        val banner = result.banner ?: CatalogBanner(result.id)
                        BannerCard(banner.toSummary(result.participantStatuses[access.participantId]), onClick = { openBanner(result.id) }, selected = result.id == openId)
                    }
                }
                if (s.visibleCount < comparison.filtered.size) item { OutlinedButton(onClick = { vm.showMore() }) { Text(t("Show more")) } }
            }
        }
    }
    }
}

@Composable
private fun SectionCard(content: @Composable () -> Unit) {
    Card(shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { content() }
    }
}

@Composable
private fun StatusChip(label: String, status: String) {
    Surface(shape = RoundedCornerShape(8.dp), color = STATUS_COLORS.getValue(status).copy(alpha = 0.22f)) {
        Row(Modifier.padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).background(STATUS_COLORS.getValue(status), CircleShape))
            Spacer(Modifier.width(6.dp))
            Text(label, style = MaterialTheme.typography.labelMedium)
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun RoomCard(vm: LiveRoomViewModel, s: LiveRoomState, nav: AppNav) {
    val context = LocalContext.current
    val access = s.access ?: return
    val busy = s.operation != null
    val membership = s.membership
    val connected = s.peerStates.values.count { it == "connected" }
    val knownPeers = (s.initialPeers + s.peerStates.keys + s.remoteSnapshots.keys).toSet()
        .filter { it != access.participantId && (s.peerStates[it] != "left" || s.remoteSnapshots[it]?.shareWhileOffline == true) }
        .sorted()
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Security, null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(t("Live peer room"), style = MaterialTheme.typography.titleMedium)
                Text(
                    t("{count} connected", "count" to connected + 1) + " · " + t("Expires {date}", "date" to formatDateTime(access.expiresAt)),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = { vm.leaveRoom { nav.back() } }, enabled = !busy) {
                Icon(Icons.AutoMirrored.Outlined.ExitToApp, t("Leave live room"), tint = MaterialTheme.colorScheme.error)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = {
                val url = vm.inviteUrl() ?: return@OutlinedButton
                if (copyToClipboard(context, url)) vm.feedback("success", t("Live room invite copied.")) else vm.feedback("error", t("The invite could not be copied."))
            }, enabled = !busy) {
                Icon(Icons.Outlined.ContentCopy, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text(t("Copy invite"))
            }
            OutlinedButton(onClick = { vm.inviteUrl()?.let { nav.share("Banner Together", it) } }, enabled = !busy) {
                Icon(Icons.Outlined.Share, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text(t("Share invite"))
            }
        }
        HorizontalDivider()
        SwitchRow(t("Share my lists"), s.shareEnabled, enabled = s.sessionReady && s.membershipStatus == "ready" && !busy) { vm.setSharing(it) }
        SwitchRow(t("Continue sharing while offline"), s.shareWhileOffline, enabled = s.shareEnabled && s.sessionReady && s.membershipStatus == "ready" && !busy) { vm.setOfflineSharing(it) }
        if (membership != null) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            StatusChip(t("{count} to do", "count" to membership.lists.todo.size), "todo")
            StatusChip(t("{count} done", "count" to membership.lists.done.size), "done")
            StatusChip(t("{count} hidden", "count" to membership.lists.blacklist.size), "hidden")
        }
        Text(
            if (s.shareEnabled) {
                if (s.shareWhileOffline) tn("{count} list entry shared peer to peer; current peers can keep it if you go offline", "{count} list entries shared peer to peer; current peers can keep them if you go offline", membership?.lists?.size ?: 0)
                else tn("{count} list entry shared peer to peer", "{count} list entries shared peer to peer", membership?.lists?.size ?: 0)
            } else t("Your list snapshot is not being sent"),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        HorizontalDivider()
        Text(t("Participants"), style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val me = (s.agentName?.let { t("You ({agent})", "agent" to it) } ?: t("You")) + " - " +
                (if (s.shareEnabled) (if (s.shareWhileOffline) t("sharing, including offline") else t("sharing")) else t("private"))
            PeerChip(me, s.shareEnabled)
            knownPeers.forEach { id ->
                val peerState = s.peerStates[id] ?: "connecting"
                val snapshot = s.remoteSnapshots[id]
                val sharing = LiveRoomViewModel.isSnapshotAvailable(snapshot, peerState)
                val stateLabel = if (sharing) (if (peerState == "connected") t("sharing") else t("sharing offline")) else t(peerState)
                PeerChip(LiveRoomViewModel.peerLabel(id, snapshot) + " - " + stateLabel, sharing)
            }
        }
        knownPeers.forEach { id ->
            val snapshot = s.remoteSnapshots[id] ?: return@forEach
            val peerState = s.peerStates[id]
            if (!LiveRoomViewModel.isSnapshotAvailable(snapshot, peerState)) return@forEach
            Text(
                t(
                    if (peerState == "connected") "{agent}: {todo} to do, {done} done, {hidden} hidden"
                    else "{agent}: {todo} to do, {done} done, {hidden} hidden (offline snapshot from {date})",
                    "agent" to LiveRoomViewModel.peerLabel(id, snapshot), "todo" to snapshot.lists.todo.size, "done" to snapshot.lists.done.size,
                    "hidden" to snapshot.lists.blacklist.size, "date" to formatDateTime(snapshot.capturedAt),
                ),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (knownPeers.isEmpty()) Notice("info", t("Waiting for other people. Keep this screen open and send the invite."))
    }
}

@Composable
private fun PeerChip(label: String, sharing: Boolean) {
    AssistChip(
        onClick = {},
        label = { Text(label) },
        colors = if (sharing) AssistChipDefaults.assistChipColors(containerColor = MaterialTheme.colorScheme.secondaryContainer) else AssistChipDefaults.assistChipColors(),
    )
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled)
    }
}

/** Port of BannerTogetherGroupComparisonBuilder: preset menu, OR-ed alternatives of AND-ed per-person statuses. */
@Composable
private fun ComparisonBuilder(participants: List<GroupParticipant>, localId: String, clauses: List<GroupClause>, resultCount: Int, onChange: (List<GroupClause>) -> Unit) {
    val presetId = GroupComparison.findPresetId(participants, localId, clauses)
    var presetMenu by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.weight(1f)) {
            OutlinedButton(onClick = { presetMenu = true }, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.weight(1f)) {
                    Text(t("Comparison"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(presetId?.let { t(GroupComparison.PRESET_LABELS.getValue(it)) } ?: t("Custom"))
                }
                Icon(Icons.Outlined.ArrowDropDown, null)
            }
            DropdownMenu(presetMenu, onDismissRequest = { presetMenu = false }) {
                GroupComparison.PRESET_IDS.forEach { id ->
                    DropdownMenuItem(
                        text = { Text(t(GroupComparison.PRESET_LABELS.getValue(id))) },
                        onClick = { presetMenu = false; onChange(GroupComparison.presetClauses(id, participants, localId)) },
                        trailingIcon = { if (id == presetId) Text("✓", color = MaterialTheme.colorScheme.primary) },
                    )
                }
                DropdownMenuItem(text = { Text(t("Custom")) }, onClick = {}, enabled = false)
            }
        }
        AssistChip(onClick = {}, label = { Text(tn("{count} banner", "{count} banners", resultCount), fontWeight = FontWeight.SemiBold) })
    }
    if (clauses.isEmpty()) Text(t("Choose at least one comparison alternative."), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
    clauses.forEachIndexed { index, clause ->
        if (index > 0) Text(t("OR"), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedCard(shape = RoundedCornerShape(16.dp)) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(t("Alternative {number}", "number" to index + 1), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                    IconButton(onClick = { onChange(clauses.filterIndexed { i, _ -> i != index }) }, enabled = clauses.size > 1) {
                        Icon(Icons.Outlined.DeleteOutline, t("Remove comparison alternative {number}", "number" to index + 1))
                    }
                }
                participants.forEachIndexed { pIndex, p ->
                    if (pIndex > 0) Text(t("AND"), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    StatusSelect(
                        label = if (p.id == localId) t("{name} (you)", "name" to p.label) else p.label,
                        value = clause.participantStatuses[p.id].orEmpty(),
                    ) { statuses ->
                        onChange(clauses.mapIndexed { i, c -> if (i == index) GroupClause(LinkedHashMap(c.participantStatuses).apply { put(p.id, statuses) }) else c })
                    }
                }
            }
        }
    }
    TextButton(onClick = {
        onChange(clauses + GroupComparison.presetClauses(GroupComparison.MY_TODO_OTHERS_UNLISTED, participants, localId).first())
    }) {
        Icon(Icons.Outlined.Add, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(t("Add alternative"))
    }
}

@Composable
private fun StatusSelect(label: String, value: List<String>, onChange: (List<String>) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    if (value.isEmpty()) t("Choose at least one status.") else GroupComparison.STATUSES.filter { it in value }.joinToString(", ") { t(GroupComparison.STATUS_LABELS.getValue(it)) },
                    color = if (value.isEmpty()) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                )
            }
            Icon(Icons.Outlined.ArrowDropDown, null)
        }
        DropdownMenu(open, onDismissRequest = { open = false }) {
            GroupComparison.STATUSES.forEach { status ->
                val checked = status in value
                DropdownMenuItem(
                    text = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(10.dp).background(STATUS_COLORS.getValue(status), CircleShape))
                            Spacer(Modifier.width(10.dp))
                            Text(t(GroupComparison.STATUS_LABELS.getValue(status)))
                        }
                    },
                    leadingIcon = { Checkbox(checked = checked, onCheckedChange = null) },
                    onClick = {
                        val next = if (checked) value - status else value + status
                        onChange(GroupComparison.STATUSES.filter { it in next })
                    },
                )
            }
        }
    }
}

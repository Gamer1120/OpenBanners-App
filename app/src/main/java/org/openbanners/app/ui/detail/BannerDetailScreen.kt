package org.openbanners.app.ui.detail

import android.content.pm.PackageManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.DirectionsWalk
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.BookmarkAdded
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Directions
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.Login
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.ThumbDown
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Event
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.launch
import org.openbanners.app.container
import org.openbanners.app.data.BannerDetail
import org.openbanners.app.data.BannerLinks
import org.openbanners.app.data.Format
import org.openbanners.app.data.ListType
import org.openbanners.app.data.Mission
import org.openbanners.app.data.PassphraseAnswer
import org.openbanners.app.data.PassphraseListing
import org.openbanners.app.i18n.t
import org.openbanners.app.ui.AppNav
import org.openbanners.app.ui.components.BannerPicture
import org.openbanners.app.ui.components.EmptyState
import org.openbanners.app.ui.theme.isDarkTheme

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun BannerDetailScreen(bannerId: String, nav: AppNav, showBack: Boolean, onBack: () -> Unit) {
    val context = LocalContext.current
    val c = context.container
    val vm: BannerDetailViewModel = viewModel(key = "banner:$bannerId") { BannerDetailViewModel(c, bannerId) }
    val s by vm.state.collectAsStateWithLifecycle()
    val auth by c.auth.state.collectAsStateWithLifecycle()
    val theme by c.settings.theme.collectAsStateWithLifecycle()
    val dark = isDarkTheme(theme)
    val snackbar = remember { SnackbarHostState() }
    val listState = rememberLazyListState()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val expanded = remember { mutableStateOf(setOf<Int>()) }
    var menu by remember { mutableStateOf(false) }
    val overlayInstalled = remember {
        runCatching { context.packageManager.getPackageInfo("org.openbanners.overlay", 0); true }.getOrDefault(false)
    }

    LaunchedEffect(s.message) {
        s.message?.let { snackbar.showSnackbar(it); vm.messageShown() }
    }
    val scrolled by remember { derivedStateOf { listState.firstVisibleItemIndex > 1 } }
    val title = s.summary?.title ?: s.detail?.title ?: ""

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    androidx.compose.animation.AnimatedVisibility(scrolled, enter = fadeIn(), exit = fadeOut()) {
                        Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                },
                navigationIcon = {
                    if (showBack) IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                },
                actions = {
                    IconButton(onClick = { nav.share(title, BannerLinks.bannerPage(bannerId)) }) { Icon(Icons.Outlined.Share, "Share") }
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, "More") }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(text = { Text("Open on openbanners.org") }, leadingIcon = { Icon(Icons.AutoMirrored.Outlined.OpenInNew, null) },
                                onClick = { menu = false; nav.openCustomTab(android.net.Uri.parse(BannerLinks.bannerPage(bannerId))) })
                            DropdownMenuItem(text = { Text("View on Bannergress") }, leadingIcon = { Icon(Icons.AutoMirrored.Outlined.OpenInNew, null) },
                                onClick = { menu = false; nav.openCustomTab(android.net.Uri.parse(BannerLinks.bannergressPage(bannerId))) })
                            // The website only links the guider without location; the location variant (/bannerguider/<id>) lives here.
                            DropdownMenuItem(text = { Text(t("BannerGuider with location")) }, leadingIcon = { Icon(Icons.Outlined.MyLocation, null) },
                                onClick = { menu = false; nav.openGuider(bannerId, withLocation = true) })
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = if (scrolled) MaterialTheme.colorScheme.surfaceContainer else MaterialTheme.colorScheme.surface,
                ),
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        val detail = s.detail
        val summary = s.summary
        if (detail == null && summary == null) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                when {
                    s.loading -> CircularProgressIndicator()
                    s.notFound -> EmptyState("Banner not found", "The link may be mistyped, or the banner was removed from Bannergress.", Icons.Outlined.ErrorOutline)
                    else -> EmptyState("Couldn't load this banner", s.error, action = "Retry", onAction = { vm.refresh() })
                }
            }
            return@Scaffold
        }
        PullToRefreshBox(isRefreshing = s.refreshing, onRefresh = { vm.refresh() }, modifier = Modifier.fillMaxSize().padding(padding)) {
            LazyColumn(state = listState, contentPadding = PaddingValues(bottom = 32.dp), modifier = Modifier.fillMaxSize()) {
                item(key = "hero") {
                    Column(Modifier.padding(horizontal = 16.dp)) {
                        summary?.let { BannerPicture(it) }
                        Spacer(Modifier.height(14.dp))
                        Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                        val address = summary?.formattedAddress
                        if (address != null) {
                            Row(
                                Modifier.clip(RoundedCornerShape(8.dp)).clickable(enabled = summary.startPlaceId != null) { summary.startPlaceId?.let(nav::openPlace) }.padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(Icons.Outlined.Place, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                                Spacer(Modifier.width(4.dp))
                                Text(address, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
                item(key = "stats") { StatsGrid(s, Modifier.padding(16.dp)) }
                item(key = "warnings") { Warnings(s, Modifier.padding(horizontal = 16.dp)) }
                item(key = "actions") {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (auth.signedIn) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                ListChip("To do", Icons.Outlined.BookmarkAdd, s.listType == ListType.TODO, s.listBusy) { vm.setList(ListType.TODO) }
                                ListChip("Done", Icons.Outlined.CheckCircle, s.listType == ListType.DONE, s.listBusy) { vm.setList(ListType.DONE) }
                                ListChip("Hide", Icons.Outlined.VisibilityOff, s.listType == ListType.HIDDEN, s.listBusy) { vm.setList(ListType.HIDDEN) }
                            }
                        } else {
                            Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text("Sign in with Bannergress to keep To do and Done lists.", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                                    TextButton(onClick = { nav.signIn() }) { Text("Sign in") }
                                }
                            }
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            val lat = summary?.startLatitude
                            val lng = summary?.startLongitude
                            if (lat != null && lng != null) {
                                FilledTonalButton(onClick = { nav.openExternal(BannerLinks.walkingDirections(lat, lng)) }) {
                                    Icon(Icons.Outlined.Directions, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Directions to start")
                                }
                            }
                            if (overlayInstalled) {
                                OutlinedButton(onClick = { nav.openExternal(BannerLinks.overlayStart(bannerId)) }) {
                                    Icon(Icons.Outlined.Layers, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Start with Overlay")
                                }
                            }
                            // Walk mode for everyone in the app (the website offers it on iPhone instead of the Overlay).
                            OutlinedButton(onClick = { nav.openWalk(bannerId) }) {
                                Icon(Icons.AutoMirrored.Outlined.DirectionsWalk, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(t("Start walk mode"))
                            }
                            OutlinedButton(onClick = { nav.openGuider(bannerId) }) {
                                Icon(Icons.Outlined.Explore, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("BannerGuider")
                            }
                        }
                    }
                }
                if (detail != null && detail.orderedMissions.isNotEmpty()) {
                    item(key = "map") {
                        // Inline preview only (so it never steals the page scroll); tap opens the full-screen route.
                        Card(Modifier.padding(16.dp).fillMaxWidth().height(280.dp), shape = RoundedCornerShape(24.dp)) {
                            Box(Modifier.fillMaxSize()) {
                                RouteMap(detail, dark, Modifier.fillMaxSize(), interactive = false)
                                Box(Modifier.fillMaxSize().clickable { nav.openRoute(bannerId) })
                                Surface(
                                    onClick = { nav.openRoute(bannerId) },
                                    shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    modifier = Modifier.align(Alignment.BottomEnd).padding(12.dp),
                                ) {
                                    Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Outlined.Map, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp))
                                        Text("Open route map", style = MaterialTheme.typography.labelLarge)
                                    }
                                }
                            }
                        }
                    }
                }
                detail?.description?.takeIf { it.isNotBlank() }?.let { text ->
                    item(key = "about") { About(text, Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }
                }
                if (auth.signedIn && detail != null) {
                    item(key = "note") { NoteCard(s.note, s.noteSaving, onSave = vm::saveNote, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }
                }
                if (detail != null) {
                    val ppCount = detail.orderedMissions.sumOf { m -> m.steps.count { it.isPassphrase } }
                    if (ppCount > 0) item(key = "pp") { PassphraseSummary(ppCount, s.passphrases, s.passphraseError, Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }
                    item(key = "missionsHeader") {
                        Text("Missions", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 8.dp))
                    }
                    itemsIndexed(detail.orderedMissions, key = { i, m -> "m$i" + (m.id ?: "") }) { index, mission ->
                        MissionCard(
                            index = index,
                            mission = mission,
                            expanded = index in expanded.value,
                            onToggle = { expanded.value = if (index in expanded.value) expanded.value - index else expanded.value + index },
                            passphrases = s.passphrases,
                            signedIn = auth.signedIn,
                            nav = nav,
                            onVote = vm::vote,
                            onSuggest = { step, text -> mission.id?.let { vm.suggest(it, step, text) } },
                            onWalkFrom = { nav.openWalk(bannerId, index + 1) },
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 5.dp),
                        )
                    }
                } else if (s.loading) {
                    item(key = "loadingMissions") { Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() } }
                }
            }
        }
    }
}

/** LazyColumn index of the first mission card (for "tap a marker -> show that mission"). */
private fun missionItemOffset(s: DetailState, signedIn: Boolean): Int {
    val d = s.detail ?: return 0
    var n = 5 // hero, stats, warnings, actions, map
    if (!d.description.isNullOrBlank()) n++
    if (signedIn) n++
    if (d.orderedMissions.any { m -> m.steps.any { it.isPassphrase } }) n++
    return n + 1 // missions header
}

@Composable
private fun ListChip(label: String, icon: ImageVector, selected: Boolean, busy: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        enabled = !busy,
        label = { Text(label) },
        leadingIcon = { Icon(if (selected && label == "To do") Icons.Outlined.BookmarkAdded else icon, null, Modifier.size(FilterChipDefaults.IconSize)) },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StatsGrid(s: DetailState, modifier: Modifier) {
    val d = s.detail
    val sum = s.summary ?: return
    val missions = d?.orderedMissions.orEmpty()
    val stats = buildList {
        add("Missions" to sum.numberOfMissions.toString())
        add("Distance" to Format.distance(sum.lengthMeters))
        Format.missionsPerKm(sum.numberOfMissions, sum.lengthMeters)?.let { add("Per km" to it) }
        if (d != null) {
            val total = missions.mapNotNull { it.averageDurationMilliseconds?.takeIf { ms -> ms > 0 } }
            if (total.size == missions.size && total.isNotEmpty()) Format.duration(total.sum())?.let { add("Est. time" to it) }
            val types = missions.mapNotNull { it.type }.distinct()
            add("Order" to if (types.size > 1) "Mixed" else Format.missionOrder(types.firstOrNull() ?: d.type))
            add("Waypoints" to missions.sumOf { it.steps.size }.toString())
            add("Unique portals" to missions.flatMap { m -> m.steps.mapNotNull { it.poi?.id } }.distinct().size.toString())
        }
        if (sum.numberOfDisabledMissions > 0) add("Offline" to sum.numberOfDisabledMissions.toString())
    }
    FlowRow(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), maxItemsInEachRow = 4) {
        stats.forEach { (label, value) ->
            Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.weight(1f).widthIn(min = 76.dp)) {
                Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                    Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun Warnings(s: DetailState, modifier: Modifier) {
    val sum = s.summary ?: return
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (s.fromCache && s.detail != null && s.refreshing.not() && s.loading.not() && s.message == null) Unit
        if (sum.numberOfDisabledMissions > 0) Notice(Icons.Outlined.WarningAmber, "${sum.numberOfDisabledMissions} missions are offline",
            "The banner can't be fully completed until these missions are back.")
        sum.warning?.takeIf { it.isNotBlank() }?.let { Notice(Icons.Outlined.WarningAmber, "Bannergress warning", it) }
        sum.plannedOfflineDate?.let { Notice(Icons.Outlined.Event, "Goes offline on ${it.take(10)}", "The author has planned to take this banner down.") }
        if (sum.eventStartDate != null) Notice(Icons.Outlined.Event, "Event banner", "This banner was made for an event (${sum.eventStartDate.take(10)}${sum.eventEndDate?.let { " – " + it.take(10) } ?: ""}).")
        if (sum.numberOfSubmittedMissions > 0) Notice(Icons.Outlined.Event, "Not live yet", "Submitted, but not live in Ingress yet.")
    }
}

@Composable
private fun Notice(icon: ImageVector, title: String, body: String) {
    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.tertiaryContainer, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(12.dp)) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.onTertiaryContainer)
            Spacer(Modifier.width(10.dp))
            Column {
                Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onTertiaryContainer)
                Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onTertiaryContainer)
            }
        }
    }
}

@Composable
private fun About(text: String, modifier: Modifier) {
    var open by rememberSaveable { mutableStateOf(false) }
    Column(modifier.animateContentSize()) {
        Text("About", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(4.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, maxLines = if (open) Int.MAX_VALUE else 4, overflow = TextOverflow.Ellipsis)
        if (text.length > 180 || text.count { it == '\n' } > 3) TextButton(onClick = { open = !open }, contentPadding = PaddingValues(0.dp)) { Text(if (open) "Show less" else "Read more") }
    }
}

@Composable
private fun NoteCard(note: String?, saving: Boolean, onSave: (String) -> Unit, modifier: Modifier) {
    var editing by remember { mutableStateOf(false) }
    var text by remember(note) { mutableStateOf(note.orEmpty()) }
    Card(modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(Modifier.padding(14.dp).animateContentSize()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Your note", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                if (!editing) IconButton(onClick = { editing = true }) { Icon(Icons.Outlined.Edit, "Edit note") }
            }
            if (editing) {
                OutlinedTextField(value = text, onValueChange = { if (it.length <= 10000) text = it }, modifier = Modifier.fillMaxWidth(), minLines = 3, placeholder = { Text("Only you can see this") })
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = { editing = false; text = note.orEmpty() }) { Text("Cancel") }
                    Button(onClick = { onSave(text); editing = false }, enabled = !saving) { Text("Save") }
                }
            } else {
                Text(
                    when { note == null -> "Loading…"; note.isBlank() -> "No note yet. Only you can see your notes."; else -> note },
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (note.isNullOrBlank()) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
}

@Composable
private fun PassphraseSummary(count: Int, listing: PassphraseListing?, error: String?, modifier: Modifier) {
    val known = listing?.answers?.filter { it.isLive && it.answer != null }?.map { it.missionId to it.stepIndex }?.distinct()?.size ?: 0
    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.secondaryContainer, modifier = modifier.fillMaxWidth()) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Key, null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
            Spacer(Modifier.width(10.dp))
            Column {
                Text(if (count == 1) "1 passphrase" else "$count passphrases", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSecondaryContainer)
                Text(
                    when {
                        listing?.isBlocked == true -> "The author asked not to publish passphrases for this banner."
                        error != null -> error
                        listing == null -> "Loading answers…"
                        known == 0 -> "No answers known yet. Look around on site."
                        else -> "$known of $count known. Open a mission to see them."
                    },
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MissionCard(
    index: Int,
    mission: Mission,
    expanded: Boolean,
    onToggle: () -> Unit,
    passphrases: PassphraseListing?,
    signedIn: Boolean,
    nav: AppNav,
    onVote: (Long, String?) -> Unit,
    onSuggest: (Int, String) -> Unit,
    onWalkFrom: () -> Unit,
    modifier: Modifier,
) {
    val rotation by animateFloatAsState(if (expanded) 180f else 0f, label = "chevron")
    val ppSteps = mission.steps.count { it.isPassphrase }
    Card(modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Row(Modifier.fillMaxWidth().clickable(onClick = onToggle).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Surface(shape = CircleShape, color = if (mission.isOffline) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.size(36.dp)) {
                Box(contentAlignment = Alignment.Center) {
                    Text("${index + 1}", style = MaterialTheme.typography.titleSmall, color = if (mission.isOffline) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onPrimaryContainer)
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(mission.title ?: "Mission ${index + 1}", style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val bits = buildList {
                    add("${mission.steps.size} waypoints")
                    mission.lengthMeters?.let { add(Format.distance(it)) }
                    if (mission.type == "anyOrder") add("any order")
                    if (ppSteps > 0) add(if (ppSteps == 1) "passphrase" else "$ppSteps passphrases")
                    if (mission.isOffline) add("offline")
                }
                Text(bits.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(Icons.Outlined.ExpandMore, if (expanded) "Collapse" else "Expand", Modifier.rotate(rotation))
        }
        AnimatedVisibility(expanded, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            Column(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp)) {
                HorizontalDivider()
                mission.steps.forEachIndexed { stepIndex, step ->
                    val poi = step.poi
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                            .clickable(enabled = poi?.hasLocation == true) { poi?.let { nav.openExternal(BannerLinks.geo(it.latitude!!, it.longitude!!, it.title)) } }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("${stepIndex + 1}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(26.dp))
                        Column(Modifier.weight(1f)) {
                            Text(poi?.title ?: "Hidden waypoint", style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(
                                Format.objective(step.objective) + if (poi?.type == "unavailable") " · no longer in Ingress" else "",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (step.isPassphrase) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (poi?.hasLocation == true) Icon(Icons.Outlined.Place, "Open in maps", Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (step.isPassphrase) {
                        PassphraseStep(
                            answers = passphrases?.answersFor(mission.id, stepIndex).orEmpty(),
                            blocked = passphrases?.isBlocked == true,
                            signedIn = signedIn,
                            onVote = onVote,
                            onSuggest = { text -> onSuggest(stepIndex, text) },
                            onSignIn = { nav.signIn() },
                        )
                    }
                }
                mission.id?.let { id ->
                    FlowRow(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = onWalkFrom) {
                            Icon(Icons.AutoMirrored.Outlined.DirectionsWalk, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)); Text(t("Start walk mode from here"))
                        }
                        TextButton(onClick = { nav.openExternal(BannerLinks.ingressMission(id)) }) {
                            Icon(Icons.AutoMirrored.Outlined.OpenInNew, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)); Text("Open in Ingress")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PassphraseStep(
    answers: List<PassphraseAnswer>,
    blocked: Boolean,
    signedIn: Boolean,
    onVote: (Long, String?) -> Unit,
    onSuggest: (String) -> Unit,
    onSignIn: () -> Unit,
) {
    var suggesting by remember { mutableStateOf(false) }
    var text by remember { mutableStateOf("") }
    Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.fillMaxWidth().padding(start = 26.dp, bottom = 6.dp)) {
        Column(Modifier.padding(10.dp).animateContentSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (blocked) {
                Text("The author asked not to publish passphrases.", style = MaterialTheme.typography.bodySmall)
                return@Column
            }
            val visible = answers.filter { it.answer != null }
            if (visible.isEmpty()) Text("No answer known yet", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            visible.forEach { a ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(a.answer!!, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        val meta = buildList {
                            add(when { a.source == "author" -> "From the author"; a.kind == "number" -> "Mission number"; else -> "Suggested" })
                            if (!a.isLive) add("in review")
                            if (a.confirms > 0) add("${a.confirms} confirmed")
                            if (a.wrongs > 0) add("${a.wrongs} say it's wrong")
                        }
                        Text(meta.joinToString(" · "), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (signedIn && a.isLive && !a.mine) {
                        IconToggleButton(checked = a.myVote == "confirm", onCheckedChange = { onVote(a.id, if (it) "confirm" else null) }) {
                            Icon(Icons.Outlined.ThumbUp, "It's right", tint = if (a.myVote == "confirm") MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        IconToggleButton(checked = a.myVote == "wrong", onCheckedChange = { onVote(a.id, if (it) "wrong" else null); if (it) suggesting = true }) {
                            Icon(Icons.Outlined.ThumbDown, "It's wrong", tint = if (a.myVote == "wrong") MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
            if (signedIn) {
                if (suggesting) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(value = text, onValueChange = { text = it.take(200) }, singleLine = true, placeholder = { Text(if (visible.isEmpty()) "The answer" else "The right answer") }, modifier = Modifier.weight(1f))
                        TextButton(onClick = { if (text.isNotBlank()) { onSuggest(text.trim()); text = ""; suggesting = false } }) { Text("Save") }
                    }
                } else {
                    TextButton(onClick = { suggesting = true }, contentPadding = PaddingValues(horizontal = 0.dp)) { Text(if (visible.isEmpty()) "Add answer" else "Suggest a different answer") }
                }
            } else if (visible.isEmpty()) {
                TextButton(onClick = onSignIn, contentPadding = PaddingValues(horizontal = 0.dp)) {
                    Icon(Icons.Outlined.Login, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)); Text("Sign in to add the answer")
                }
            }
        }
    }
}

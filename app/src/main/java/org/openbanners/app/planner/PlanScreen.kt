package org.openbanners.app.planner

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.scrollBy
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
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DragIndicator
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.ui.platform.testTag
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.openbanners.app.container
import org.openbanners.app.data.BannerLinks
import org.openbanners.app.i18n.t
import org.openbanners.app.i18n.tn
import org.openbanners.app.ui.AppNav
import org.openbanners.app.ui.components.DeviceLocation
import org.openbanners.app.ui.theme.isDarkTheme

private const val POLL_MS = 10_000L
private const val ROW = "row:"

private fun rowKey(missionId: String) = ROW + missionId

/** /planner/<id>: one Mission Day plan (MissionDayPlanner.jsx PlanEditor). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlanScreen(planId: String, nav: AppNav) {
    val context = LocalContext.current
    val c = context.container
    val vm: PlanViewModel = viewModel(key = "plan:$planId") { PlanViewModel(c, context.applicationContext, planId) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current

    // Follows other people's edits every 10 s while the plan is on screen (the website: while the tab is visible).
    LaunchedEffect(vm) {
        var first = true
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            if (!first) vm.refresh()
            first = false
            while (true) {
                delay(POLL_MS)
                vm.refresh()
            }
        }
    }

    val plan = ui.plan
    if (plan == null) {
        Scaffold(topBar = {
            TopAppBar(
                title = { Text(t("Mission Day planner"), fontWeight = FontWeight.SemiBold) },
                navigationIcon = { org.openbanners.app.ui.components.BackArrow { nav.up("planner") } },
            )
        }) { padding ->
            Column(Modifier.padding(padding).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (ui.status == PlanViewModel.Status.ERROR) {
                    Notice(ui.error ?: "", error = true)
                    androidx.compose.foundation.layout.Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        androidx.compose.material3.OutlinedButton(onClick = { vm.refresh() }, modifier = Modifier.testTag("nav:retry")) { Text(t("Retry")) }
                        FilledTonalButton(onClick = { nav.openPlanner() }, modifier = Modifier.testTag("nav:newPlan")) { Text(t("Start a new plan")) }
                    }
                } else {
                    Muted(t("Loading the plan…"))
                }
            }
        }
        return
    }
    PlanEditor(vm, plan, nav)
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun PlanEditor(vm: PlanViewModel, plan: Plan, nav: AppNav) {
    val context = LocalContext.current
    val c = context.container
    val banners by vm.banners.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val deleting by vm.deleting.collectAsStateWithLifecycle()
    val auth by c.auth.state.collectAsStateWithLifecycle()
    val theme by c.settings.theme.collectAsStateWithLifecycle()
    val dark = isDarkTheme(theme)
    val scope = rememberCoroutineScope()
    val ro = plan.readOnly
    val run: (List<PlanOp>) -> Unit = { vm.run(it) }

    var overlayInstalled by remember { mutableStateOf(isOverlayInstalled(context)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { overlayInstalled = isOverlayInstalled(context) }

    // Missions as walked in this plan (reversed ones turned around).
    val missionById = remember(banners, plan.items, plan.banners) {
        val reversed = plan.items.filter { it.reversed }.map { it.missionId }.toSet()
        val map = LinkedHashMap<String, PlanMission>()
        for (bannerId in plan.banners) {
            for (m in banners[bannerId]?.missions.orEmpty()) map[m.id] = MissionPlans.orient(m, m.id in reversed)
        }
        map
    }
    val mapMissions = remember(missionById) { missionById.values.toList() }
    val planned = remember(plan.items) { plan.items.map { it.missionId }.toSet() }

    // Location ("Near me"): sorts each banner's missions by distance and shows you on the map.
    var here by remember { mutableStateOf<LatLng?>(null) }
    var locState by remember { mutableStateOf("off") }
    var flyRequest by remember { mutableIntStateOf(0) }
    fun locate(fly: Boolean) {
        locState = "finding"
        scope.launch {
            val p = DeviceLocation.current(context)
            if (p != null) {
                here = LatLng(p.first, p.second)
                c.settings.lastLocation = p
                locState = "on"
                if (fly) flyRequest++
            } else {
                locState = "denied"
            }
        }
    }
    val requestLocation = org.openbanners.app.ui.components.rememberLocationRequest(onDenied = { locState = "denied" }) { locate(true) }
    LaunchedEffect(Unit) { if (DeviceLocation.granted(context)) locate(false) }

    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    var shareMenu by remember { mutableStateOf(false) }
    var moreMenu by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    var addingBanner by rememberSaveable { mutableStateOf(false) }
    var addQuery by rememberSaveable { mutableStateOf("") }
    val addSearch = rememberBannerSearch(if (addingBanner) addQuery else "")

    fun share(readOnly: Boolean) {
        shareMenu = false
        val url = PlanLinks.planUrl(if (readOnly) plan.viewId ?: plan.id else plan.id)
        val text = if (readOnly) t("{title} – Mission Day plan (view only)", "title" to plan.title) else t("{title} – Mission Day plan", "title" to plan.title)
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, plan.title).putExtra(Intent.EXTRA_TEXT, text + "\n" + url)
        context.startActivity(Intent.createChooser(send, plan.title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    val listState = rememberLazyListState()
    val currentItems by rememberUpdatedState(plan.items)
    val drag = remember(listState) { DragSort(listState) { missionId, to -> run(listOf(PlanOp.Move(missionId, to))) } }
    val density = LocalDensity.current
    LaunchedEffect(drag.draggingId != null) {
        if (drag.draggingId != null) drag.autoScroll(with(density) { 70.dp.toPx() }, with(density) { 12.dp.toPx() })
    }
    val rows = drag.order?.let { order ->
        val byId = plan.items.associateBy { it.missionId }
        order.mapNotNull { byId[it] } + plan.items.filter { it.missionId !in order }
    } ?: plan.items

    val steps = plan.items.map { missionById[it.missionId] }
    val gaps = steps.mapIndexed { i, m -> MissionPlans.distanceMeters(m?.end, steps.getOrNull(i + 1)?.start) }
    val walk = steps.sumOf { (it?.lengthMeters ?: 0L).toDouble() } + gaps.sumOf { it ?: 0.0 }
    val doneCount = plan.items.count { it.done }
    // A change that wasn't saved (offline): a snackbar at the bottom, in view of the mission list, with Try again.
    val failedEdit by vm.failedEdit.collectAsStateWithLifecycle()
    val snackbar = remember { androidx.compose.material3.SnackbarHostState() }
    LaunchedEffect(failedEdit) {
        val edit = failedEdit ?: return@LaunchedEffect
        val result = snackbar.showSnackbar(edit.message, actionLabel = t("Try again"), withDismissAction = true, duration = androidx.compose.material3.SnackbarDuration.Indefinite)
        if (result == androidx.compose.material3.SnackbarResult.ActionPerformed) vm.retryEdit(edit) else vm.failedEditShown(edit)
    }

    Scaffold(snackbarHost = { androidx.compose.material3.SnackbarHost(snackbar) }, topBar = {
        TopAppBar(
            title = { Text(plan.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold) },
            navigationIcon = { org.openbanners.app.ui.components.BackArrow { nav.up("planner") } },
            actions = {
                Box {
                    IconButton(onClick = { if (ro) share(true) else shareMenu = true }, Modifier.testTag("nav:share")) { Icon(Icons.Outlined.Share, t("Share")) }
                    DropdownMenu(expanded = shareMenu, onDismissRequest = { shareMenu = false }) {
                        DropdownMenuItem(
                            text = { TwoLines(t("Edit link"), t("Everyone with it can change the plan")) },
                            onClick = { share(false) },
                        )
                        DropdownMenuItem(
                            text = { TwoLines(t("Read-only link"), t("People with it can look at the plan, not change it")) },
                            onClick = { share(true) },
                        )
                    }
                }
                if (!ro) Box {
                    IconButton(onClick = { moreMenu = true }) { Icon(Icons.Outlined.MoreVert, t("More options")) }
                    DropdownMenu(expanded = moreMenu, onDismissRequest = { moreMenu = false }) {
                        DropdownMenuItem(
                            text = { Text(t("Rename")) },
                            leadingIcon = { Icon(Icons.Outlined.Edit, null) },
                            onClick = { moreMenu = false; renaming = plan.title },
                        )
                        if (auth.signedIn) DropdownMenuItem(
                            text = { Text(t("Delete plan")) },
                            leadingIcon = { Icon(Icons.Outlined.DeleteOutline, null) },
                            onClick = { moreMenu = false; confirmDelete = true },
                        )
                    }
                }
            },
        )
    }) { padding ->
        LazyColumn(
            Modifier.fillMaxSize(),
            state = listState,
            userScrollEnabled = drag.draggingId == null,
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding() + 4.dp, bottom = padding.calculateBottomPadding() + 32.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item(key = "summary") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Muted(
                        tn("{count} mission planned", "{count} missions planned", plan.items.size) +
                            (if (doneCount > 0) " · " + t("{count} done", "count" to doneCount) else "") +
                            (if (walk > 0) " · " + t("about {length} including the walks between missions", "length" to MissionPlans.formatLength(walk)) else "") +
                            ". " + if (ro) t("You’re looking at a read-only link, so you can’t change this plan.") else t("Everyone with the edit link can change this plan."),
                    )
                    message?.let { Notice(it, error = true) }
                }
            }
            if (plan.items.isNotEmpty() && overlayInstalled) item(key = "overlay") {
                // The plan in the OpenBanners Overlay: one route through the missions that aren't done yet.
                val count = plan.items.count { !it.done }.takeIf { it > 0 } ?: plan.items.size
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Button(onClick = { startOverlay(context, plan.id) }) {
                        Icon(Icons.Outlined.Layers, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text(t("Start in OpenBanners Overlay"))
                    }
                    Text(
                        if (ro) tn("Follows the {count} mission still to do as one route.", "Follows the {count} missions still to do as one route.", count)
                        else tn(
                            "Follows the {count} mission still to do as one route and ticks it off here as you go.",
                            "Follows the {count} missions still to do as one route and ticks them off here as you go.",
                            count,
                        ),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            item(key = "map") {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Card(Modifier.fillMaxWidth().height(320.dp).semantics { contentDescription = t("Map of the missions") }, shape = RoundedCornerShape(24.dp)) {
                        PlanMap(mapMissions, plan.items, here, flyRequest, dark, onSelect = { selectedId = it.id }, modifier = Modifier.fillMaxSize())
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                            LegendDot(MaterialTheme.colorScheme.primary)
                            Text(" " + t("in the plan") + "   ", style = MaterialTheme.typography.bodySmall)
                            LegendDot(Color(0xFF9AA0A6))
                            Text(" " + if (ro) t("not") else t("not yet · tap a start to add it"), style = MaterialTheme.typography.bodySmall, maxLines = 2)
                        }
                        FilledTonalButton(onClick = {
                            if (DeviceLocation.granted(context)) locate(true) else requestLocation()
                        }) {
                            Icon(Icons.Outlined.MyLocation, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                            Text(if (locState == "finding") t("Finding you…") else t("Near me"))
                        }
                    }
                    if (locState == "denied") Muted(t("Couldn't determine your location."))
                    selectedId?.let { id -> missionById[id] }?.let { m ->
                        SelectedMission(m, plan, here, ro, onClose = { selectedId = null }, onToggle = {
                            run(listOf(if (m.id in planned) PlanOp.Remove(m.id) else PlanOp.Add(m.bannerId, m.id)))
                        }, onIngress = { nav.openExternal(BannerLinks.ingressMission(m.id)) })
                    }
                }
            }
            item(key = "order-h") { SectionTitle(if (ro) t("Order") else t("Your order")) }
            if (plan.items.isEmpty()) item(key = "order-empty") {
                Muted(if (ro) t("No missions planned yet.") else t("Add missions from the banners below. They show up here in the order you add them."))
            }
            itemsIndexed(rows, key = { _, item -> rowKey(item.missionId) }) { index, item ->
                val dragging = drag.draggingId == item.missionId
                val mission = missionById[item.missionId]
                PlanRow(
                    index = index,
                    count = rows.size,
                    item = item,
                    mission = mission,
                    gap = if (drag.draggingId == null && index < plan.items.size - 1) gaps.getOrNull(index) else null,
                    ro = ro,
                    handle = Modifier.pointerInput(item.missionId) {
                        detectDragGestures(
                            onDragStart = { drag.start(item.missionId, currentItems.map { it.missionId }) },
                            onDragEnd = { drag.end() },
                            onDragCancel = { drag.cancel() },
                            onDrag = { change, amount -> change.consume(); drag.drag(amount.y) },
                        )
                    },
                    run = run,
                    onIngress = { nav.openExternal(BannerLinks.ingressMission(item.missionId)) },
                    modifier = if (dragging) {
                        Modifier.zIndex(1f).graphicsLayer {
                            translationY = drag.offsetOf(item.missionId)
                            shadowElevation = 8.dp.toPx()
                            shape = RoundedCornerShape(16.dp)
                            clip = true
                        }
                    } else {
                        Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null)
                    },
                )
            }
            for (bannerId in plan.banners) {
                item(key = "banner:$bannerId") {
                    BannerSection(bannerId, banners[bannerId], planned, here, ro, run, onOpen = { nav.openBanner(bannerId) })
                }
            }
            if (!ro) {
                if (addingBanner) {
                    item(key = "add-h") {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            SectionTitle(t("Add a banner"), Modifier.weight(1f))
                            TextButton(onClick = { addingBanner = false; addQuery = "" }) { Text(t("Done")) }
                        }
                    }
                    item(key = "add-field") { BannerSearchField(addQuery, { addQuery = it }) }
                    bannerSearchResults(addSearch, keyPrefix = "add", enabled = true) { banner ->
                        run(listOf(PlanOp.AddBanner(banner.id)))
                        addingBanner = false
                        addQuery = ""
                    }
                } else {
                    item(key = "add-btn") {
                        FilledTonalButton(onClick = { addingBanner = true }, modifier = Modifier.padding(top = 8.dp)) {
                            Icon(Icons.Outlined.Add, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(t("Add another banner"))
                        }
                    }
                }
            }
        }
    }

    renaming?.let { name ->
        AlertDialog(
            onDismissRequest = { renaming = null },
            title = { Text(t("Plan name")) },
            text = {
                OutlinedTextField(value = name, onValueChange = { if (it.length <= 120) renaming = it }, singleLine = true, modifier = Modifier.fillMaxWidth())
            },
            confirmButton = {
                TextButton(onClick = {
                    if (name.trim().isNotEmpty() && name.trim() != plan.title) run(listOf(PlanOp.Title(name)))
                    renaming = null
                }) { Text(t("Save")) }
            },
            dismissButton = { TextButton(onClick = { renaming = null }) { Text(t("Cancel")) } },
        )
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { if (!deleting) confirmDelete = false },
            title = { Text(t("Delete plan")) },
            text = { Text(t("Delete “{title}” for everyone? People with a link can't open it any more. This can't be undone.", "title" to plan.title)) },
            confirmButton = {
                TextButton(enabled = !deleting, onClick = {
                    vm.delete { title ->
                        confirmDelete = false
                        PlannerEvents.deletedTitle.value = title
                        nav.closePlan()
                    }
                }) { Text(t("Delete plan"), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(enabled = !deleting, onClick = { confirmDelete = false }) { Text(t("Cancel")) } },
        )
        LaunchedEffect(message) { if (message != null) confirmDelete = false }
    }
}

private fun isOverlayInstalled(context: android.content.Context): Boolean =
    runCatching { context.packageManager.getPackageInfo(PlanLinks.OVERLAY_PACKAGE, 0); true }.getOrDefault(false)

private fun startOverlay(context: android.content.Context, planId: String) {
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(PlanLinks.overlayPlanLink(planId)))
        .setPackage(PlanLinks.OVERLAY_PACKAGE)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        context.startActivity(intent)
    } catch (e: ActivityNotFoundException) {
        Toast.makeText(context, t("OpenBanners Overlay isn’t installed on this phone, or it’s too old for this link. Install or update it, then try again."), Toast.LENGTH_LONG).show()
    }
}

@Composable
private fun TwoLines(title: String, subtitle: String) {
    Column {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun LegendDot(color: Color) {
    Box(Modifier.size(10.dp).clip(CircleShape).background(color))
}

@Composable
private fun MissionPicture(url: String?, size: Int) {
    Box(Modifier.size(size.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHighest)) {
        if (!url.isNullOrEmpty()) AsyncImage(model = url, contentDescription = null, modifier = Modifier.fillMaxSize())
    }
}

@Composable
private fun SelectedMission(m: PlanMission, plan: Plan, here: LatLng?, ro: Boolean, onClose: () -> Unit, onToggle: () -> Unit, onIngress: () -> Unit) {
    val index = plan.items.indexOfFirst { it.missionId == m.id }
    val item = plan.items.getOrNull(index)
    val distance = MissionPlans.distanceMeters(here, m.start)
    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(start = 12.dp, top = 4.dp, bottom = 8.dp, end = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                MissionPicture(m.picture, 32)
                Spacer(Modifier.width(10.dp))
                Text(m.shortTitle, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                IconButton(onClick = onClose) { Icon(Icons.Outlined.Close, t("Close")) }
            }
            Text(
                t("#{number} of {banner}", "number" to m.number, "banner" to m.bannerTitle) +
                    (m.lengthMeters?.takeIf { it > 0 }?.let { " · " + MissionPlans.formatLength(it.toDouble()) } ?: "") +
                    (distance?.let { " · " + t("{length} from you", "length" to MissionPlans.formatLength(it)) } ?: ""),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                when {
                    item == null -> t("Not in the plan")
                    item.done -> t("Number {number} in the order · done", "number" to index + 1)
                    else -> t("Number {number} in the order", "number" to index + 1)
                },
                style = MaterialTheme.typography.bodySmall,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                if (!ro) {
                    if (item == null) Button(onClick = onToggle) { Text(t("Add to the plan")) }
                    else TextButton(onClick = onToggle) { Text(t("Take out of the plan")) }
                }
                TextButton(onClick = onIngress) { Text(t("Open in Ingress")) }
            }
        }
    }
}

@Composable
private fun PlanRow(
    index: Int,
    count: Int,
    item: PlanItem,
    mission: PlanMission?,
    gap: Double?,
    ro: Boolean,
    handle: Modifier,
    run: (List<PlanOp>) -> Unit,
    onIngress: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var menu by remember { mutableStateOf(false) }
    Column(modifier) {
        Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
            Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                if (!ro) {
                    Box(handle.size(40.dp, 48.dp), contentAlignment = Alignment.Center) {
                        Icon(Icons.Outlined.DragIndicator, t("Drag to move"), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                } else {
                    Spacer(Modifier.width(12.dp))
                }
                Text(
                    (index + 1).toString(), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary, modifier = Modifier.widthIn(min = 22.dp),
                )
                Spacer(Modifier.width(6.dp))
                Box(Modifier.alpha(if (item.done) 0.5f else 1f)) { MissionPicture(mission?.picture, 36) }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f).alpha(if (item.done) 0.6f else 1f)) {
                    Text(mission?.shortTitle ?: t("Loading…"), style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (mission != null) {
                        Text(
                            t("#{number} of {banner}", "number" to mission.number, "banner" to mission.bannerTitle) +
                                (if (mission.offline) " · " + t("offline") else "") +
                                (if (mission.reversed) " · " + t("reversed") else ""),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                val doneLabel = mission?.title?.let { t("Mark {mission} done", "mission" to it) } ?: t("Mark mission done")
                Checkbox(
                    checked = item.done,
                    enabled = !ro,
                    onCheckedChange = { run(listOf(PlanOp.Done(item.missionId, it))) },
                    modifier = Modifier.semantics { contentDescription = doneLabel },
                )
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, t("More options")) }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(
                            text = { Text(t("Open in Ingress")) },
                            leadingIcon = { Icon(Icons.AutoMirrored.Outlined.OpenInNew, null) },
                            onClick = { menu = false; onIngress() },
                        )
                        if (!ro && mission?.anyOrder == true) DropdownMenuItem(
                            text = { Text(if (item.reversed) t("Walk in the normal order") else t("Walk in reverse order")) },
                            leadingIcon = { Icon(Icons.Outlined.SwapVert, null) },
                            onClick = { menu = false; run(listOf(PlanOp.Reverse(item.missionId, !item.reversed))) },
                        )
                        if (!ro) {
                            DropdownMenuItem(
                                text = { Text(t("Move up")) },
                                leadingIcon = { Icon(Icons.Outlined.ArrowUpward, null) },
                                enabled = index > 0,
                                onClick = { menu = false; run(listOf(PlanOp.Move(item.missionId, index - 1))) },
                            )
                            DropdownMenuItem(
                                text = { Text(t("Move down")) },
                                leadingIcon = { Icon(Icons.Outlined.ArrowDownward, null) },
                                enabled = index < count - 1,
                                onClick = { menu = false; run(listOf(PlanOp.Move(item.missionId, index + 1))) },
                            )
                            DropdownMenuItem(
                                text = { Text(t("Take out of the plan")) },
                                leadingIcon = { Icon(Icons.Outlined.Close, null) },
                                onClick = { menu = false; run(listOf(PlanOp.Remove(item.missionId))) },
                            )
                        }
                    }
                }
            }
        }
        if (gap != null) {
            Text(
                t("↓ {length} to the next start", "length" to MissionPlans.formatLength(gap)),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 52.dp, top = 4.dp),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun BannerSection(
    bannerId: String,
    entry: PlanViewModel.BannerEntry?,
    planned: Set<String>,
    here: LatLng?,
    ro: Boolean,
    run: (List<PlanOp>) -> Unit,
    onOpen: () -> Unit,
) {
    val missions = entry?.missions.orEmpty()
    val open = missions.filter { it.id !in planned }
    fun distanceTo(m: PlanMission) = MissionPlans.distanceMeters(here, m.start)
    val shown = if (here != null) missions.sortedBy { distanceTo(it) ?: Double.MAX_VALUE } else missions
    Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                entry?.detail?.title ?: if (entry?.error != null) bannerId else t("Loading…"),
                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary, maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).clickable(onClick = onOpen),
            )
            if (!ro) {
                FilledTonalButton(enabled = open.isNotEmpty(), onClick = { run(open.map { PlanOp.Add(bannerId, it.id) }) }) { Text(t("Add all")) }
                TextButton(onClick = { run(listOf(PlanOp.RemoveBanner(bannerId))) }) { Text(t("Remove")) }
            }
        }
        entry?.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (m in shown) {
                val inPlan = m.id in planned
                FilterChip(
                    selected = inPlan,
                    enabled = !ro,
                    onClick = { run(listOf(if (inPlan) PlanOp.Remove(m.id) else PlanOp.Add(bannerId, m.id))) },
                    leadingIcon = { MissionPicture(m.picture, 20) },
                    label = {
                        Text(
                            m.number.toString() + "  " + m.shortTitle + (distanceTo(m)?.let { "  · " + MissionPlans.formatLength(it) } ?: ""),
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    },
                    modifier = Modifier.widthIn(max = 300.dp),
                )
            }
        }
    }
}

/**
 * Drag to reorder by the handle (useDragSort on the website): the row follows the finger, the others make room,
 * the list scrolls near the edges, and dropping sends one move to the row's new place.
 */
private class DragSort(private val listState: LazyListState, private val onDrop: (String, Int) -> Unit) {
    var order by mutableStateOf<List<String>?>(null)
        private set
    var draggingId by mutableStateOf<String?>(null)
        private set
    private var startOffset = 0f
    private var dy by mutableFloatStateOf(0f)
    private var fromIndex = -1
    private var expectIndex = -1

    private fun info(id: String) = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == rowKey(id) }

    fun start(id: String, ids: List<String>) {
        val i = info(id) ?: return
        order = ids
        draggingId = id
        startOffset = i.offset.toFloat()
        dy = 0f
        fromIndex = ids.indexOf(id)
        expectIndex = i.index
    }

    fun drag(delta: Float) {
        dy += delta
        swap()
    }

    /** How far the dragged row is drawn from where the list puts it. */
    fun offsetOf(id: String): Float {
        if (id != draggingId) return 0f
        val i = info(id) ?: return 0f
        return startOffset + dy - i.offset
    }

    private fun swap() {
        val id = draggingId ?: return
        val cur = info(id) ?: return
        if (cur.index != expectIndex) return // the last move isn't laid out yet
        val mid = startOffset + dy + cur.size / 2f
        val rows = listState.layoutInfo.visibleItemsInfo.filter { (it.key as? String)?.startsWith(ROW) == true && it.key != cur.key }
        val target = rows.filter { it.index > cur.index && mid > it.offset + it.size / 2f }.maxByOrNull { it.index }
            ?: rows.filter { it.index < cur.index && mid < it.offset + it.size / 2f }.minByOrNull { it.index }
            ?: return
        val list = order?.toMutableList() ?: return
        val to = list.indexOf((target.key as String).removePrefix(ROW))
        if (to < 0) return
        list.remove(id)
        list.add(to, id)
        order = list
        expectIndex = target.index
    }

    fun end() {
        val id = draggingId
        val list = order
        val from = fromIndex
        cancel()
        if (id != null && list != null) {
            val to = list.indexOf(id)
            if (to >= 0 && to != from) onDrop(id, to)
        }
    }

    fun cancel() {
        draggingId = null
        order = null
        dy = 0f
        fromIndex = -1
        expectIndex = -1
    }

    suspend fun autoScroll(edgePx: Float, stepPx: Float) {
        while (true) {
            val id = draggingId ?: return
            val cur = info(id)
            if (cur != null) {
                val top = startOffset + dy
                val bottom = top + cur.size
                val li = listState.layoutInfo
                val step = when {
                    top < edgePx -> -stepPx
                    bottom > li.viewportStartOffset + li.viewportSize.height - edgePx -> stepPx
                    else -> 0f
                }
                if (step != 0f) {
                    listState.scrollBy(step)
                    swap()
                }
            }
            delay(16)
        }
    }
}

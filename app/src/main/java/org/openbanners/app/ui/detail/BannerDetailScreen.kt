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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import org.openbanners.app.ui.map.missionColors
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.MyLocation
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
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Event
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material.icons.automirrored.outlined.AltRoute
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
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
import org.openbanners.app.ui.components.MAX_WALK_METERS
import org.openbanners.app.ui.components.EmptyState
import org.openbanners.app.ui.theme.isDarkTheme
import org.openbanners.app.data.BannerFacts
import org.openbanners.app.data.Step
import org.openbanners.app.i18n.t
import org.openbanners.app.i18n.tn
import androidx.compose.material.icons.outlined.ZoomOutMap
import androidx.compose.material.icons.automirrored.outlined.DirectionsWalk
import androidx.compose.ui.platform.testTag
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxHeight

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun BannerDetailScreen(bannerId: String, nav: AppNav, showBack: Boolean, onBack: () -> Unit, markDone: Boolean = false) {
    val context = LocalContext.current
    val c = context.container
    val vm: BannerDetailViewModel = viewModel(key = "banner:$bannerId") { BannerDetailViewModel(c, bannerId, markDone) }
    val s by vm.state.collectAsStateWithLifecycle()
    val auth by c.auth.state.collectAsStateWithLifecycle()
    val theme by c.settings.theme.collectAsStateWithLifecycle()
    val dark = isDarkTheme(theme)
    val snackbar = remember { SnackbarHostState() }
    val listState = rememberLazyListState()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val expanded = remember { mutableStateOf(setOf<Int>()) }
    var openAdding by remember { mutableStateOf(false) }
    var revealAnswers by remember { mutableStateOf(false) }
    val passphraseActions = remember(vm) { vm.passphraseActions() }
    var menu by remember { mutableStateOf(false) }
    var art by remember { mutableStateOf(false) }
    // Website (phone): Overview · Missions · Map tabs under the hero.
    var tab by rememberSaveable { mutableStateOf(0) }
    val overlayInstalled = remember { isOverlayInstalled(context) }
    val overlayDownload = remember { mutableStateOf(false) }
    if (overlayDownload.value) OverlayDownloadDialog(onOpen = { nav.openExternal(it) }, onDismiss = { overlayDownload.value = false })

    LaunchedEffect(s.message) {
        s.message?.let { snackbar.showSnackbar(it); vm.messageShown() }
    }
    val scrolled by remember { derivedStateOf { listState.firstVisibleItemIndex > 1 } }
    val title = s.summary?.title ?: s.detail?.title ?: ""

    // "No, enter them one by one": open every mission with a waypoint still without an answer.
    val showOpen: () -> Unit = {
        s.detail?.let { d ->
            val open = BannerFacts.slots(d.orderedMissions, s.passphrases).filter { !it.live && !it.pending }.map { it.missionIndex }.toSet()
            expanded.value = expanded.value + open
            openAdding = true
            tab = 1
            val firstOffset = missionItemOffset(s, auth.signedIn)
            open.minOrNull()?.let { scope.launch { listState.animateScrollToItem(firstOffset + it) } }
        }
    }

    // "No, something was wrong": open the passphrase waypoints with their answers shown, where "Suggest a different answer" is.
    val showAnswers: () -> Unit = {
        s.detail?.let { d ->
            val withPassphrases = BannerFacts.passphraseMissions(d.orderedMissions).map { it.first }.toSet()
            expanded.value = expanded.value + withPassphrases
            revealAnswers = true
            tab = 1
            val firstOffset = missionItemOffset(s, auth.signedIn)
            withPassphrases.minOrNull()?.let { scope.launch { listState.animateScrollToItem(firstOffset + it) } }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    androidx.compose.animation.AnimatedVisibility(scrolled, enter = fadeIn(), exit = fadeOut()) {
                        Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                },
                navigationIcon = {
                    if (showBack) org.openbanners.app.ui.components.BackArrow(onBack)
                },
                actions = {
                    // Nothing to share or open for a banner that doesn't exist (no dead controls).
                    val missing = s.notFound && s.detail == null && s.summary == null
                    if (!missing) IconButton(onClick = { nav.share(title, BannerLinks.bannerPage(bannerId)) }, Modifier.testTag("nav:share")) { Icon(Icons.Outlined.Share, t("Share")) }
                    if (!missing) Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, t("More options")) }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            if (s.detail != null) DropdownMenuItem(text = { Text(t("Enlarge banner artwork")) }, leadingIcon = { Icon(Icons.Outlined.ZoomOutMap, null) },
                                onClick = { menu = false; art = true })
                            // Walk mode: always here; also the start tile when the Overlay isn't installed.
                            DropdownMenuItem(text = { Text(t("Walk mode")) }, leadingIcon = { Icon(Icons.AutoMirrored.Outlined.DirectionsWalk, null) },
                                onClick = { menu = false; nav.openWalk(bannerId) }, modifier = Modifier.testTag("nav:walk"))
                            if (!overlayInstalled) DropdownMenuItem(text = { Text(t("Download OpenBanners Overlay")) }, leadingIcon = { Icon(Icons.Outlined.Layers, null) },
                                onClick = { menu = false; overlayDownload.value = true })
                            DropdownMenuItem(text = { Text(t("Open on openbanners.org")) }, leadingIcon = { Icon(Icons.AutoMirrored.Outlined.OpenInNew, null) },
                                onClick = { menu = false; nav.openCustomTab(android.net.Uri.parse(BannerLinks.bannerPage(bannerId))) })
                            DropdownMenuItem(text = { Text(t("Open Bannergress banner page")) }, leadingIcon = { Icon(Icons.AutoMirrored.Outlined.OpenInNew, null) },
                                onClick = { menu = false; nav.openCustomTab(android.net.Uri.parse(BannerLinks.bannergressPage(bannerId))) })
                            // The website only links the guider without location; the location variant (/bannerguider/<id>) lives here.
                            DropdownMenuItem(text = { Text(t("BannerGuider with location")) }, leadingIcon = { Icon(Icons.Outlined.MyLocation, null) },
                                onClick = { menu = false; nav.openGuider(bannerId, withLocation = true) })
                            DropdownMenuItem(text = { Text(org.openbanners.app.i18n.t("Reroute this banner")) }, leadingIcon = { Icon(Icons.AutoMirrored.Outlined.AltRoute, null) },
                                onClick = { menu = false; nav.openRerouter(bannerId) })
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
                    s.notFound -> EmptyState(t("Banner not found"), t("The link may be mistyped, or the banner was removed from Bannergress."), Icons.Outlined.ErrorOutline,
                        more = listOf(
                            Triple(t("Search"), "nav:search") { nav.openTab(org.openbanners.app.ui.Tab.SEARCH) },
                            Triple(t("Map"), "nav:map") { nav.openTab(org.openbanners.app.ui.Tab.MAP) },
                        ))
                    else -> EmptyState(t("Couldn't load this banner."), s.error, action = t("Retry"), onAction = { vm.refresh() }, actionTag = "nav:retry")
                }
            }
            return@Scaffold
        }
        if (tab == 2 && detail != null) {
            // Map tab: the tabs above a full map, like the website (the hero makes room for the map).
            Column(Modifier.fillMaxSize().padding(padding)) {
                DetailTabs(tab) { tab = it }
                RouteMapPanel(detail, dark, nav, Modifier.fillMaxSize())
            }
            return@Scaffold
        }
        PullToRefreshBox(isRefreshing = s.refreshing, onRefresh = { vm.refresh() }, modifier = Modifier.fillMaxSize().padding(padding)) {
            LazyColumn(state = listState, contentPadding = PaddingValues(bottom = 32.dp), modifier = Modifier.fillMaxSize()) {
                item(key = "hero") {
                    Column(Modifier.padding(horizontal = 16.dp)) {
                        summary?.let {
                            Box(Modifier.clip(RoundedCornerShape(12.dp)).clickable(enabled = detail != null) { art = true }) {
                                BannerPicture(it)
                                if (detail != null) Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.85f), modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp)) {
                                    Icon(Icons.Outlined.ZoomOutMap, t("Enlarge banner artwork"), Modifier.padding(6.dp).size(18.dp))
                                }
                            }
                        }
                        Spacer(Modifier.height(14.dp))
                        Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                        org.openbanners.app.ui.components.statusLook(s.listType)?.let { look ->
                            org.openbanners.app.ui.components.StatusChip(look, Modifier.padding(top = 4.dp))
                        }
                        detail?.let { d ->
                            val authors = BannerFacts.authors(d.orderedMissions)
                            if (authors.isNotEmpty()) FlowRow(verticalArrangement = Arrangement.Center, horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(top = 2.dp)) {
                                Icon(Icons.Outlined.Person, null, Modifier.size(16.dp).align(Alignment.CenterVertically), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                authors.forEach { a ->
                                    val color = when (a.faction.lowercase()) { "enlightened" -> androidx.compose.ui.graphics.Color(0xFF2EBD59); "resistance" -> androidx.compose.ui.graphics.Color(0xFF2D8EF5); else -> MaterialTheme.colorScheme.primary }
                                    Text(a.name, style = MaterialTheme.typography.bodyMedium, color = color, fontWeight = FontWeight.Medium,
                                        modifier = Modifier.testTag("nav:related").clip(RoundedCornerShape(6.dp)).clickable { nav.openAgent(a.name) }.padding(horizontal = 2.dp, vertical = 2.dp))
                                }
                            }
                        }
                        val address = summary?.formattedAddress
                        if (address != null) {
                            Row(
                                Modifier.then(if (summary.startPlaceId != null) Modifier.testTag("nav:up") else Modifier)
                                    .clip(RoundedCornerShape(8.dp)).clickable(enabled = summary.startPlaceId != null) { summary.startPlaceId?.let(nav::openPlace) }.padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(Icons.Outlined.Place, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                                Spacer(Modifier.width(4.dp))
                                Text(address, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
                stickyHeader(key = "tabs") { DetailTabs(tab) { tab = it } }
                if (tab == 0) {
                    // Overview, in the website's order: about, notices, lists, notes, start actions, key numbers, details.
                    detail?.description?.takeIf { it.isNotBlank() }?.let { text ->
                        item(key = "about") { About(text, Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp)) }
                    }
                    if (s.markDone != MarkDone.IDLE) item(key = "markDone") { MarkDoneCard(s.markDone, vm, nav, Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }
                    item(key = "warnings") { Warnings(s, Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }
                    item(key = "lists") {
                        Box(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                            if (auth.signedIn) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    for (type in listOf(ListType.TODO, ListType.DONE, ListType.HIDDEN)) {
                                        ListButton(type, s.listType == type, s.listBusy, Modifier.weight(1f)) { vm.setList(type) }
                                    }
                                }
                            } else {
                                Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Text(t("Sign in with Bannergress to keep To do and Done lists."), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                                        TextButton(onClick = { nav.signIn() }) { Text(t("Sign in")) }
                                    }
                                }
                            }
                        }
                    }
                    if (auth.signedIn && detail != null) {
                        item(key = "note") { NoteCard(s, vm, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }
                    }
                    item(key = "start") {
                        // Website BannerInfo "row": three equal tiles.
                        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            val lat = summary?.startLatitude
                            val lng = summary?.startLongitude
                            ActionTile(Icons.Outlined.Directions, t("Navigate to Start Point"), Modifier.weight(1f), enabled = lat != null && lng != null) {
                                if (lat != null && lng != null) nav.openDirections(lat, lng)
                            }
                            // Always offered, as on the website on Android; without the Overlay app it offers the download.
                            // With the Overlay installed: start it. Without: walk mode (the Overlay download is in the ⋮ menu).
                            if (overlayInstalled) ActionTile(Icons.Outlined.Layers, t("Start with Overlay"), Modifier.weight(1f)) {
                                nav.openExternal(BannerLinks.overlayStart(bannerId))
                            } else ActionTile(Icons.AutoMirrored.Outlined.DirectionsWalk, t("Walk mode"), Modifier.weight(1f)) { nav.openWalk(bannerId) }
                            ActionTile(Icons.Outlined.Share, t("Share"), Modifier.weight(1f)) { nav.share(title, BannerLinks.bannerPage(bannerId)) }
                        }
                    }
                    item(key = "stats") { StatsGrid(s, Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }
                    item(key = "details") { DetailsList(s, Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }
                    item(key = "links") {
                        OutlinedButton(onClick = { nav.openCustomTab(android.net.Uri.parse(BannerLinks.bannergressPage(bannerId))) }, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                            Icon(Icons.AutoMirrored.Outlined.OpenInNew, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(t("View on Bannergress"))
                        }
                    }
                    item(key = "aboutSite") {
                        Text(t("This app is not associated with Bannergress, Ingress and/or Niantic. It is an alternative, open-source front-end for Bannergress's back-end."),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp))
                    }
                } else if (detail != null) {
                    // Missions: summary, passphrases, the missions.
                    item(key = "missionsHeader") {
                        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 8.dp)) {
                            Text(tn("{count} mission", "{count} missions", detail.orderedMissions.size), style = MaterialTheme.typography.titleLarge)
                            val types = BannerFacts.missionTypes(detail.orderedMissions)
                            val order = if (types.size > 1) t("Mixed") else Format.missionOrder(types.firstOrNull()?.first ?: detail.type).lowercase()
                            Text(tn("{count} waypoint", "{count} waypoints", detail.orderedMissions.sumOf { it.steps.size }) + " · " + order,
                                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    if (BannerFacts.hasAnyPassphraseStep(detail.orderedMissions)) item(key = "pp") {
                        PassphrasePanel(detail, s.passphrases, s.passphraseError, s.passphraseBusy, auth.signedIn, passphraseActions, onSignIn = { nav.signIn() }, onShowOpen = showOpen,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verifyError = s.verifyError)
                    }
                    val colors = missionColors(detail.orderedMissions.size)
                    itemsIndexed(detail.orderedMissions, key = { i, m -> "m$i" + (m.id ?: "") }) { index, mission ->
                        MissionCard(
                            index = index,
                            color = colors[index],
                            mission = mission,
                            expanded = index in expanded.value,
                            onToggle = { expanded.value = if (index in expanded.value) expanded.value - index else expanded.value + index },
                            nav = nav,
                            overlayLink = if (overlayInstalled) BannerLinks.overlayMission(bannerId, index + 1) else null,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 5.dp),
                        ) { stepIndex, step ->
                            if (step.isPassphrase && mission.id != null) WaypointAnswer(
                                missionId = mission.id, missionIndex = index, stepIndex = stepIndex, deleted = BannerFacts.isDeletedPassphraseStep(step),
                                listing = s.passphrases, signedIn = auth.signedIn, busy = s.passphraseBusy, filledIds = s.filledIds, vm = vm, detail = detail,
                                onSignIn = { nav.signIn() }, startOpen = openAdding, startShown = revealAnswers,
                            )
                        }
                    }
                } else if (s.loading) {
                    item(key = "loadingMissions") { Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() } }
                }
            }
        }
    }
    if (art && s.detail != null) ArtViewer(s.detail!!) { art = false }
    if (s.donePrompt != null && s.detail != null) DonePrompt(s.detail!!, s, passphraseActions, onOneByOne = showOpen, onShowAnswers = showAnswers, onSignIn = { nav.signIn() }, signedIn = auth.signedIn)
}

/** LazyColumn index of the first mission card. */
private fun missionItemOffset(s: DetailState, signedIn: Boolean): Int {
    val d = s.detail ?: return 0
    // Missions tab: hero, tabs, missions header, passphrases.
    var n = 3
    if (BannerFacts.hasAnyPassphraseStep(d.orderedMissions)) n++
    return n
}

@Composable
private fun MarkDoneCard(state: MarkDone, vm: BannerDetailViewModel, nav: AppNav, modifier: Modifier) {
    Surface(shape = RoundedCornerShape(16.dp), color = if (state == MarkDone.ERROR) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primaryContainer, modifier = modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Text(
                when (state) {
                    MarkDone.WORKING -> t("Marking this banner as done…")
                    MarkDone.NEEDS_AUTH -> t("Sign in with Bannergress to mark this banner as done.")
                    MarkDone.DONE -> t("Marked as done.")
                    MarkDone.ERROR -> t("Couldn't mark this banner as done.")
                    MarkDone.IDLE -> ""
                }, style = MaterialTheme.typography.bodyMedium,
            )
            if (state == MarkDone.WORKING) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                when (state) {
                    MarkDone.NEEDS_AUTH -> { TextButton(onClick = { nav.signIn() }) { Text(t("Sign in")) }; TextButton(onClick = { vm.cancelMarkDone() }) { Text(t("Cancel")) } }
                    MarkDone.ERROR -> { TextButton(onClick = { vm.retryMarkDone() }) { Text(t("Retry")) }; TextButton(onClick = { vm.cancelMarkDone() }) { Text(t("Cancel")) } }
                    MarkDone.DONE -> TextButton(onClick = { vm.cancelMarkDone() }) { Text(t("Close")) }
                    else -> Unit
                }
            }
        }
    }
}

@Composable
private fun ListButton(type: ListType, active: Boolean, busy: Boolean, modifier: Modifier, onClick: () -> Unit) {
    // Website BannergressListActions (horizontal): three equal buttons, no icons, bold labels. Dark: each tinted in its
    // list's colour, solid when on that list. Light: neutral outlines (pill-shaped), the list's colour when on it.
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    data class Look(val text: Long, val bg: Long, val border: Long)
    val (activeLook, idleLook) = when (type) {
        ListType.TODO -> Look(0xFF2F2200, 0xFFF2B63D, 0x80FFD67A) to Look(0xFFF6D48A, 0x704A320A, 0x47FFD67A)
        ListType.DONE -> Look(0xFFEFFFE7, 0xFF2F6A38, 0x66A7FFAA) to Look(0xFFD5F6D5, 0x6B162818, 0x3DA7FFAA)
        else -> Look(0xFFFFF1F1, 0xFF7A2B2B, 0x6BFFAAAA) to Look(0xFFFFD6D6, 0x6B2E1616, 0x3DFFAAAA)
    }
    val label = when (type) { ListType.TODO -> t("To do"); ListType.DONE -> t("Done"); else -> t("Hide") }
    val text: Color; val bg: Color; val border: Color
    // Active: filled with the list's strong colour and a dark label (shared status palette, website 2026-12-29).
    val look = org.openbanners.app.ui.components.statusLook(type)
    if (active && look != null) { text = look.onStrong; bg = look.strong; border = look.strong }
    else if (active) { text = Color(activeLook.text); bg = Color(activeLook.bg); border = Color(activeLook.border) }
    else if (dark) { text = Color(idleLook.text); bg = Color(idleLook.bg); border = Color(idleLook.border) }
    else { text = MaterialTheme.colorScheme.onSurface; bg = Color.Transparent; border = MaterialTheme.colorScheme.outline }
    val shape = if (dark) RoundedCornerShape(14.dp) else RoundedCornerShape(40.dp)
    Surface(
        onClick = onClick,
        enabled = !busy,
        shape = shape,
        color = bg,
        contentColor = text,
        border = androidx.compose.foundation.BorderStroke(1.dp, border),
        modifier = modifier.heightIn(min = 44.dp).alpha(if (busy) 0.8f else 1f).semantics { selected = active },
    ) {
        Row(Modifier.padding(horizontal = 8.dp, vertical = 10.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            if (active && look != null) { Icon(look.icon, null, Modifier.size(17.dp)); Spacer(Modifier.width(6.dp)) }
            Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = if (dark) FontWeight.ExtraBold else FontWeight.SemiBold, maxLines = 1)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StatsGrid(s: DetailState, modifier: Modifier) {
    val d = s.detail
    val sum = s.summary ?: return
    val missions = d?.orderedMissions.orEmpty()
    // Website KeyNumbers: distance, missions, time, unique portals, missions per km, order.
    val captions = mutableMapOf<String, String?>()
    val stats = buildList<Pair<String, String>> {
        add(t("Distance") to Format.distance(sum.lengthMeters))
        add(t("Missions") to sum.numberOfMissions.toString())
        // Players' average times when every mission has one, else the walk at 4.5 km/h (as on map cards).
        val avg = d?.let { BannerFacts.totalDurationMs(missions, sum.numberOfMissions) }
        val walkM = sum.lengthMeters?.takeIf { it in 1..MAX_WALK_METERS }
        add(t("Est. time") to when {
            avg != null -> Format.duration(avg) ?: "?"
            walkM != null -> "~" + Format.walkMinutes(walkM)
            else -> "?"
        })
        captions[t("Est. time")] = when {
            avg != null -> t("Players' average")
            walkM != null -> t("Walking at 4.5 km/h")
            else -> null
        }
        if (d != null) {
            val (portals, hidden) = BannerFacts.uniquePortals(missions)
            add(t("Unique portals") to (portals.toString() + if (hidden) "+" else ""))
        }
        Format.missionsPerKm(sum.numberOfMissions, sum.lengthMeters)?.let { add(t("Missions / km") to it) }
        if (d != null) {
            val types = BannerFacts.missionTypes(missions)
            add(t("Order") to if (types.size > 1) t("Mixed") else Format.missionOrder(types.firstOrNull()?.first ?: d.type))
        }
    }
    FlowRow(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), maxItemsInEachRow = 3) {
        stats.forEach { (label, value) ->
            Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.weight(1f)) {
                Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                    Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(value, style = MaterialTheme.typography.titleLarge, maxLines = 2)
                    captions[label]?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2) }
                }
            }
        }
    }
}

/** Website BannerDetailsList: waypoints, start to finish, last checked, offline, the actions to do. */
@Composable
private fun DetailsList(s: DetailState, modifier: Modifier) {
    val d = s.detail ?: return
    val sum = s.summary
    val missions = d.orderedMissions
    val rows = buildList {
        add(t("Waypoints") to missions.sumOf { it.steps.size }.toString())
        BannerFacts.startToFinishMeters(missions)?.let { add(t("Start to finish") to Format.distanceAway(it)) }
        BannerFacts.lastChecked(missions, sum?.numberOfMissions ?: missions.size)?.let { add(t("Last checked") to BannerFacts.longDate(it)) }
        if ((sum?.numberOfDisabledMissions ?: 0) > 0) add(t("Offline") to sum!!.numberOfDisabledMissions.toString())
        val actions = BannerFacts.actionCounts(missions)
        if (actions.isNotEmpty()) add(t("Actions") to actions.joinToString(" · ") { (k, n) -> Format.objective(if (k == "hidden") "hidden" else k) + " " + n })
    }
    Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 4.dp)) {
            rows.forEachIndexed { i, (label, value) ->
                if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                Row(Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
                    Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                    Text(value, style = MaterialTheme.typography.bodyMedium, textAlign = androidx.compose.ui.text.style.TextAlign.End, modifier = Modifier.weight(1.4f))
                }
            }
        }
    }
}

/** Overview · Missions · Map, as on the website's banner page on a phone. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DetailTabs(tab: Int, onTab: (Int) -> Unit) {
    androidx.compose.material3.PrimaryTabRow(selectedTabIndex = tab, containerColor = MaterialTheme.colorScheme.surface) {
        listOf(t("Overview"), t("Missions"), t("Map")).forEachIndexed { i, label ->
            androidx.compose.material3.Tab(selected = tab == i, onClick = { onTab(i) }, text = { Text(label) }, modifier = if (i == 2) Modifier.testTag("nav:map") else Modifier)
        }
    }
}

/** A start action as a tile: icon above a short label (website BannerInfo row). */
@Composable
private fun ActionTile(icon: ImageVector, label: String, modifier: Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    Surface(onClick = onClick, enabled = enabled, shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = modifier.fillMaxHeight()) {
        Column(Modifier.padding(horizontal = 8.dp, vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Icon(icon, null, Modifier.size(22.dp))
            Spacer(Modifier.height(6.dp))
            Text(label, style = MaterialTheme.typography.labelLarge, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        }
    }
}

@Composable
private fun Warnings(s: DetailState, modifier: Modifier) {
    val sum = s.summary ?: return
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (sum.numberOfDisabledMissions > 0) Notice(Icons.Outlined.WarningAmber, tn("{count} mission is offline", "{count} missions are offline", sum.numberOfDisabledMissions),
            t("The banner can't be fully completed until these missions are back."))
        sum.warning?.takeIf { it.isNotBlank() }?.let { Notice(Icons.Outlined.WarningAmber, t("Bannergress warning"), it) }
        sum.plannedOfflineDate?.let { date ->
            val tone = BannerFacts.plannedOfflineTone(date)
            Notice(Icons.Outlined.Event, t("Goes offline on {date}", "date" to BannerFacts.longDate(date)), if (tone == "bad") t("This date has passed.") else t("The author has planned to take this banner down."), error = tone == "bad")
        }
        if (sum.eventStartDate != null) Notice(Icons.Outlined.Event, t("Event banner"), BannerFacts.formatEvent(sum.eventStartDate, sum.eventEndDate))
        if (sum.numberOfSubmittedMissions > 0) Notice(Icons.Outlined.Event, t("Not live yet"), t("Submitted, but not live in Ingress yet."))
    }
}

@Composable
private fun Notice(icon: ImageVector, title: String, body: String, error: Boolean = false) {
    val bg = if (error) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.tertiaryContainer
    val fg = if (error) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onTertiaryContainer
    Surface(shape = RoundedCornerShape(16.dp), color = bg, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(12.dp)) {
            Icon(icon, null, tint = fg)
            Spacer(Modifier.width(10.dp))
            Column {
                Text(title, style = MaterialTheme.typography.titleSmall, color = fg)
                Text(body, style = MaterialTheme.typography.bodySmall, color = fg)
            }
        }
    }
}

@Composable
private fun About(text: String, modifier: Modifier) {
    var open by rememberSaveable { mutableStateOf(false) }
    Column(modifier.animateContentSize()) {
        val long = text.length > 240 || org.openbanners.app.ui.components.SimpleMarkdown.parse(text).size > 2
        org.openbanners.app.ui.components.MarkdownText(if (open || text.length <= 240) text else text.take(240).substringBeforeLast(' ') + " …", maxBlocks = if (open) Int.MAX_VALUE else 2)
        if (long) TextButton(onClick = { open = !open }, contentPadding = PaddingValues(0.dp)) { Text(if (open) t("Show less") else t("Read more")) }
    }
}

@Composable
private fun NoteCard(s: DetailState, vm: BannerDetailViewModel, modifier: Modifier) {
    val note = s.note
    val draft = s.noteDraft
    val editing = draft != null
    // Editing only once the saved note is known: an empty field saved over a note that failed to load would replace it.
    val canEdit = note != null
    Card(modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(Modifier.padding(14.dp).animateContentSize()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(t("My notes"), style = MaterialTheme.typography.titleSmall)
                    Text(t("Only you can see these."), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (!editing && canEdit) IconButton(onClick = vm::editNote) { Icon(Icons.Outlined.Edit, t("Edit")) }
            }
            if (editing) {
                OutlinedTextField(value = draft.orEmpty(), onValueChange = vm::setNoteDraft, modifier = Modifier.fillMaxWidth(), minLines = 3, placeholder = { Text(t("Add a private note")) })
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = vm::cancelNote, enabled = !s.noteSaving) { Text(t("Cancel")) }
                    Button(onClick = { vm.saveNote() }, enabled = !s.noteSaving && canEdit) { Text(if (s.noteSaving) t("Saving…") else t("Save")) }
                }
            } else if (note == null && s.noteFailed) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(t("Couldn't load your note."), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error, modifier = Modifier.weight(1f))
                    TextButton(onClick = { vm.retryNote() }) { Text(t("Try again")) }
                }
            } else {
                Text(
                    when { note == null -> t("Loading…"); note.isBlank() -> t("Add a private note"); else -> note },
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (note.isNullOrBlank()) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                    modifier = if (canEdit) Modifier.clickable(onClick = vm::editNote) else Modifier,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MissionCard(
    index: Int,
    color: Int,
    mission: Mission,
    expanded: Boolean,
    onToggle: () -> Unit,
    nav: AppNav,
    overlayLink: String?,
    modifier: Modifier,
    stepExtra: @Composable (Int, Step) -> Unit,
) {
    val rotation by animateFloatAsState(if (expanded) 180f else 0f, label = "chevron")
    val ppSteps = mission.steps.count { it.isPassphrase }
    Card(modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Row(Modifier.fillMaxWidth().clickable(onClick = onToggle).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            // Website: the mission picture with its number in the mission's rainbow colour (offline stays red).
            Box(Modifier.size(52.dp)) {
                coil3.compose.AsyncImage(
                    model = mission.picture, contentDescription = null, contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                    modifier = Modifier.padding(start = 6.dp, top = 6.dp).size(46.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHighest),
                )
                Surface(shape = CircleShape, color = if (mission.isOffline) MaterialTheme.colorScheme.errorContainer else androidx.compose.ui.graphics.Color(color),
                    border = androidx.compose.foundation.BorderStroke(1.5.dp, MaterialTheme.colorScheme.surfaceContainerLow), modifier = Modifier.size(22.dp)) {
                    Box(contentAlignment = Alignment.Center) {
                        Text("${index + 1}", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold,
                            color = if (mission.isOffline) MaterialTheme.colorScheme.onErrorContainer else androidx.compose.ui.graphics.Color.White)
                    }
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(mission.title ?: t("Mission {number}", "number" to index + 1), style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val bits = buildList {
                    mission.lengthMeters?.let { add(Format.distance(it)) }
                    mission.averageDurationMilliseconds?.takeIf { it > 0 }?.let { add(Format.duration(it)) }
                    add(tn("{count} waypoint", "{count} waypoints", mission.steps.size))
                    if (mission.type == "anyOrder") add(t("Any order"))
                    if (ppSteps > 0) add(if (ppSteps == 1) t("Passphrase") else t("Passphrases") + " ($ppSteps)")
                    if (mission.isOffline) add(t("Offline"))
                }
                Text(bits.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(Icons.Outlined.ExpandMore, if (expanded) t("Collapse") else t("Expand"), Modifier.rotate(rotation))
            // Website row buttons: open the mission in Ingress, open its start in a maps app.
            mission.id?.let { id ->
                IconButton(onClick = { nav.openExternal(BannerLinks.ingressMission(id)) }) {
                    Icon(Icons.AutoMirrored.Outlined.OpenInNew, t("Open mission {number} in Ingress", "number" to index + 1))
                }
            }
            mission.steps.firstNotNullOfOrNull { st -> st.poi?.takeIf { it.hasLocation } }?.let { start ->
                IconButton(onClick = { nav.openExternal(BannerLinks.geo(start.latitude!!, start.longitude!!, start.title)) }) {
                    Icon(Icons.Outlined.Place, t("Open the start of mission {number} in your maps app", "number" to index + 1))
                }
            }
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
                            Text(poi?.title ?: t("Hidden waypoint"), style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                textDecoration = if (poi?.type == "unavailable") androidx.compose.ui.text.style.TextDecoration.LineThrough else null)
                            Text(
                                Format.objective(step.objective) + if (poi?.type == "unavailable") " " + t("(no longer in Ingress)") else "",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (step.isPassphrase) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (poi?.hasLocation == true) Icon(Icons.Outlined.Place, t("Open in maps app"), Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    stepExtra(stepIndex, step)
                }
                mission.id?.let { id ->
                    FlowRow(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.End) {
                        overlayLink?.let { link ->
                            TextButton(onClick = { nav.openExternal(link) }) {
                                Icon(Icons.Outlined.Layers, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)); Text(t("Start with Overlay from here"))
                            }
                        }
                        TextButton(onClick = { nav.openExternal(BannerLinks.ingressMission(id)) }) {
                            Icon(Icons.AutoMirrored.Outlined.OpenInNew, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)); Text(t("Open in Ingress"))
                        }
                    }
                }
            }
        }
    }
}

private fun isOverlayInstalled(context: android.content.Context) =
    runCatching { context.packageManager.getPackageInfo("org.openbanners.overlay", 0); true }.getOrDefault(false)

/** Where to get the OpenBanners Overlay (website OverlayDownloadDialog). */
@Composable
internal fun OverlayDownloadDialog(onOpen: (String) -> Unit, onDismiss: () -> Unit) {
    val options = listOf(
        Triple(t("Install it from Google Play like any other app. Updates arrive automatically."), t("Open in Google Play"), "https://play.google.com/store/apps/details?id=org.openbanners.overlay"),
        Triple(t("Updates can reach F-Droid a few days later."), t("Open in F-Droid"), "https://f-droid.org/packages/org.openbanners.overlay/"),
        Triple(t("The newest version as an APK file, to install yourself."), t("Download the latest release"), "https://github.com/Gamer1120/OpenBanners-overlay/releases/latest"),
    )
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Outlined.Layers, null) },
        title = { Text(t("Download OpenBanners Overlay")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                options.forEachIndexed { i, (body, label, url) ->
                    Column {
                        Text(body, style = MaterialTheme.typography.bodyMedium)
                        Spacer(Modifier.height(6.dp))
                        val go = { onOpen(url); onDismiss() }
                        if (i == 0) FilledTonalButton(onClick = go) { Text(label) } else OutlinedButton(onClick = go) { Text(label) }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(t("Close")) } },
    )
}

package org.openbanners.app.planner

import androidx.compose.foundation.clickable
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.automirrored.outlined.EventNote
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import org.openbanners.app.container
import org.openbanners.app.data.BannerQuery
import org.openbanners.app.data.BannerSort
import org.openbanners.app.data.BannerSummary
import org.openbanners.app.ui.components.statusStripe
import org.openbanners.app.i18n.t
import org.openbanners.app.i18n.tn
import org.openbanners.app.ui.AppNav
import org.openbanners.app.ui.components.BannerPicture

private const val MIN_QUERY = 2

/** /planner: your recent plans, active Mission Days and a banner search; picking a banner starts a plan (signed in). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlannerStartScreen(nav: AppNav) {
    val context = LocalContext.current
    val c = context.container
    val vm: PlannerStartViewModel = viewModel(key = "planner-start") { PlannerStartViewModel(c) }
    val auth by c.auth.state.collectAsStateWithLifecycle()
    val active by vm.active.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val error by vm.error.collectAsStateWithLifecycle()
    val recentVersion by RecentPlans.changes.collectAsState()
    val recent = remember(recentVersion) { RecentPlans.entries(context) }
    val deletedTitle by PlannerEvents.deletedTitle.collectAsState()
    DisposableEffect(Unit) { onDispose { PlannerEvents.deletedTitle.value = null } }
    var query by rememberSaveable { mutableStateOf("") }
    val search = rememberBannerSearch(query)

    val start: (BannerSummary) -> Unit = { banner ->
        if (!auth.signedIn) nav.signIn() else vm.create(banner) { id -> nav.openPlan(id) }
    }

    val snackbar = androidx.compose.runtime.remember { androidx.compose.material3.SnackbarHostState() }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    Scaffold(snackbarHost = { androidx.compose.material3.SnackbarHost(snackbar) }, topBar = {
        TopAppBar(
            title = { Text(t("Mission Day planner"), fontWeight = FontWeight.SemiBold) },
            navigationIcon = { IconButton(onClick = { nav.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, t("Back")) } },
        )
    }) { padding ->
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding() + 4.dp, bottom = padding.calculateBottomPadding() + 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item(key = "intro") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(
                        t("Pick the missions you want to do, put them in your order and share the plan. Everyone with the link can change it.") +
                            if (auth.signedIn) "" else " " + t("Log in with Bannergress to start a plan."),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
                    deletedTitle?.let { Notice(t("“{title}” was deleted.", "title" to it)) }
                }
            }
            if (recent.isNotEmpty()) {
                item(key = "recent-h") { SectionTitle(t("Your plans")) }
                items(recent, key = { "recent:" + it.id }) { entry ->
                    ListItem(
                        leadingContent = { Icon(Icons.AutoMirrored.Outlined.EventNote, null) },
                        headlineContent = { Text(entry.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                        supportingContent = {
                            Text(tn("{count} mission planned", "{count} missions planned", entry.missions) + if (entry.readOnly) " · " + t("view only") else "")
                        },
                        trailingContent = {
                            IconButton(onClick = {
                                // Only the link brings a plan back, so offer Undo.
                                val before = RecentPlans.read(context)
                                RecentPlans.forget(context, entry.id)
                                snackbar.currentSnackbarData?.dismiss()
                                scope.launch {
                                    val r = snackbar.showSnackbar(t("Removed “{title}” from your plans.", "title" to entry.title), t("Undo"), duration = androidx.compose.material3.SnackbarDuration.Long)
                                    if (r == androidx.compose.material3.SnackbarResult.ActionPerformed) RecentPlans.restore(context, before)
                                }
                            }) {
                                Icon(Icons.Outlined.Close, t("Remove {plan} from this list", "plan" to entry.title))
                            }
                        },
                        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                        modifier = Modifier.clip(RoundedCornerShape(16.dp)).clickable { nav.openPlan(entry.id) },
                    )
                }
            }
            item(key = "active-h") { SectionTitle(t("Active Mission Days")) }
            when (val a = active) {
                PlannerStartViewModel.Active.Loading -> item(key = "active-loading") { Muted(t("Loading…")) }
                PlannerStartViewModel.Active.Error -> item(key = "active-error") { Muted(t("Couldn’t load the Mission Days from Bannergress.")) }
                is PlannerStartViewModel.Active.Ready ->
                    if (a.banners.isEmpty()) item(key = "active-none") { Muted(t("No Mission Day is on right now. Search for its banner instead.")) }
                    else items(a.banners, key = { "active:" + it.id }) { banner -> BannerPickRow(banner, enabled = !busy) { start(banner) } }
            }
            item(key = "find-h") { SectionTitle(t("Find a banner")) }
            item(key = "find-field") { BannerSearchField(query, { query = it }) }
            bannerSearchResults(search, keyPrefix = "find", enabled = !busy, onPick = start)
        }
    }
}

@Composable
internal fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = modifier.padding(top = 12.dp, bottom = 2.dp))
}

@Composable
internal fun Muted(text: String, modifier: Modifier = Modifier) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = modifier)
}

@Composable
internal fun Notice(text: String, error: Boolean = false) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (error) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(12.dp),
            color = if (error) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSecondaryContainer,
        )
    }
}


/** A banner to pick (MissionDayPlanner.jsx BannerPickRow): picture, title, "{count} missions · address". */
@Composable
internal fun BannerPickRow(banner: BannerSummary, enabled: Boolean = true, onPick: () -> Unit) {
    val look = org.openbanners.app.ui.components.statusLook(banner.listType)
    Surface(
        onClick = onPick,
        enabled = enabled,
        shape = RoundedCornerShape(16.dp),
        color = look?.background ?: MaterialTheme.colorScheme.surfaceContainerLow,
        border = look?.border,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.statusStripe(look).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(96.dp)) { BannerPicture(banner, maxRowsShown = 2) }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    (banner.title ?: t("Untitled")).trim(), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                Text(
                    tn("{count} mission", "{count} missions", banner.numberOfMissions) +
                        (banner.formattedAddress?.takeIf { it.isNotEmpty() }?.let { " · $it" } ?: ""),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                look?.let { org.openbanners.app.ui.components.StatusChip(it, Modifier.padding(top = 4.dp)) }
            }
        }
    }
}

internal sealed interface SearchState {
    data object Idle : SearchState
    data class Loading(val previous: List<BannerSummary>) : SearchState
    data class Ready(val banners: List<BannerSummary>) : SearchState
    data object Error : SearchState
}

/** Bannergress search as the planner does it: best match, 20 results, 250 ms after typing stops, from 2 letters. */
@Composable
internal fun rememberBannerSearch(query: String): SearchState {
    val c = LocalContext.current.container
    var state by remember { mutableStateOf<SearchState>(SearchState.Idle) }
    LaunchedEffect(query) {
        if (query.trim().length < MIN_QUERY) {
            state = SearchState.Idle
            return@LaunchedEffect
        }
        state = SearchState.Loading((state as? SearchState.Ready)?.banners ?: (state as? SearchState.Loading)?.previous ?: emptyList())
        delay(250)
        state = try {
            SearchState.Ready(c.bannergress.banners(BannerQuery(query = query, sort = BannerSort.RELEVANCE, online = null, limit = 20), authenticated = false))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            SearchState.Error
        }
    }
    return state
}

@Composable
internal fun BannerSearchField(query: String, onQuery: (String) -> Unit, focus: FocusRequester? = null) {
    OutlinedTextField(
        value = query,
        onValueChange = onQuery,
        singleLine = true,
        leadingIcon = { Icon(Icons.Outlined.Search, null) },
        placeholder = { Text(t("Search for a banner")) },
        shape = RoundedCornerShape(28.dp),
        modifier = Modifier.fillMaxWidth().let { if (focus != null) it.focusRequester(focus) else it },
    )
}

internal fun LazyListScope.bannerSearchResults(state: SearchState, keyPrefix: String, enabled: Boolean, onPick: (BannerSummary) -> Unit) {
    val banners = when (state) {
        is SearchState.Ready -> state.banners
        is SearchState.Loading -> state.previous
        else -> emptyList()
    }
    when {
        state is SearchState.Loading && banners.isEmpty() -> item(key = "$keyPrefix-searching") { Muted(t("Searching…")) }
        state is SearchState.Error -> item(key = "$keyPrefix-error") { Text(t("Search didn’t work. Try again."), color = MaterialTheme.colorScheme.error) }
        state is SearchState.Ready && banners.isEmpty() -> item(key = "$keyPrefix-none") { Muted(t("No banners found.")) }
    }
    items(banners, key = { "$keyPrefix:" + it.id }) { banner -> BannerPickRow(banner, enabled) { onPick(banner) } }
}

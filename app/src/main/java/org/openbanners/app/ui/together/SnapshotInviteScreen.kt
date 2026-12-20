package org.openbanners.app.ui.together

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import org.openbanners.app.ui.components.BannerListDetail
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.openbanners.app.container
import org.openbanners.app.data.ApiException
import org.openbanners.app.data.BannerLinks
import org.openbanners.app.data.BannerQuery
import org.openbanners.app.data.BannerSort
import org.openbanners.app.data.BannerSummary
import org.openbanners.app.data.ListType
import org.openbanners.app.data.Place
import org.openbanners.app.i18n.t
import org.openbanners.app.together.SnapshotInvite
import org.openbanners.app.together.SnapshotInvites
import org.openbanners.app.ui.AppNav
import org.openbanners.app.ui.components.BannerCard

data class SnapshotState(
    val place: Place? = null,
    val placeStatus: String = "loading",
    val placeError: String? = null,
    val inviteStatus: String = "parsing",
    val invite: SnapshotInvite? = null,
    val inviteError: String? = null,
    val todo: List<BannerSummary> = emptyList(),
    val loadStatus: String = "checking-auth",
    val loadError: String? = null,
    val visibleCount: Int = 24,
    val copyStatus: Feedback? = null,
    val copying: Boolean = false,
)

/** Port of the website's LegacyBannerTogetherPage, guest side: a #banner-together= snapshot invite. */
class SnapshotInviteViewModel(context: Context, val placeId: String, private val hash: String) : ViewModel() {
    private val c = context.applicationContext.container
    val state = MutableStateFlow(SnapshotState())
    private var loadJob: Job? = null

    init {
        try {
            val invite = SnapshotInvites.parseHash(hash)
            if (invite.placeId != placeId) throw IllegalStateException(t("This invite belongs to a different place."))
            state.update { it.copy(inviteStatus = "guest", invite = invite) }
        } catch (e: Exception) {
            state.update { it.copy(inviteStatus = "invalid", inviteError = e.message?.let { m -> t(m) } ?: t("This Banner Together invite is not valid.")) }
        }
        viewModelScope.launch {
            try {
                val place = c.bannergress.place(placeId)
                state.update { it.copy(place = place, placeStatus = "ready") }
                c.auth.state.map { it.signedIn }.distinctUntilChanged().collect { reload() }
            } catch (e: Exception) {
                state.update { it.copy(placeStatus = "error", placeError = t("This Bannergress place could not be loaded.")) }
            }
        }
    }

    fun reload() {
        val s = state.value
        if (s.inviteStatus != "guest" || s.placeStatus != "ready") return
        if (!c.auth.state.value.signedIn) {
            state.update { it.copy(todo = emptyList(), loadStatus = "auth-required", loadError = null) }
            return
        }
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            state.update { it.copy(todo = emptyList(), loadStatus = "loading", loadError = null, visibleCount = 24) }
            try {
                val byId = LinkedHashMap<String, BannerSummary>()
                var offset = 0
                var done = false
                for (page in 0 until MAX_TODO_PAGES) {
                    val list = c.bannergress.banners(BannerQuery(placeId = placeId, listType = ListType.TODO, sort = BannerSort.TITLE_ASC, online = null, limit = 100, offset = offset), authenticated = true)
                    list.forEach { byId[it.id] = it }
                    val collator = java.text.Collator.getInstance()
                    state.update { it.copy(todo = byId.values.sortedWith { a, b -> collator.compare(a.title.orEmpty(), b.title.orEmpty()) }) }
                    if (list.size < 100) { done = true; break }
                    offset += list.size
                }
                if (!done) throw IllegalStateException(t("The Bannergress to-do list exceeded the safe page limit."))
                state.update { it.copy(loadStatus = "ready") }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: ApiException) {
                if (e.status == 401 || e.status == 403) state.update { it.copy(todo = emptyList(), loadStatus = "auth-required") }
                else state.update { it.copy(todo = emptyList(), loadStatus = "error", loadError = t("Bannergress could not load this to-do list.")) }
            } catch (e: Exception) {
                state.update { it.copy(todo = emptyList(), loadStatus = "error", loadError = e.message ?: t("The to-do list could not be loaded.")) }
            }
        }
    }

    fun shared(s: SnapshotState): List<BannerSummary> = SnapshotInvites.sharedTodo(s.todo, s.invite?.bannerIds.orEmpty()) { it.id }

    fun copyResultLink(context: Context) {
        val ids = shared(state.value).map { it.id }
        state.update { it.copy(copying = true, copyStatus = null) }
        try {
            val url = SnapshotInvites.createUrl(BannerLinks.SITE, placeId, ids)
            if (!copyToClipboard(context, url)) throw IllegalStateException(t("The result link could not be copied."))
            state.update { it.copy(copyStatus = Feedback("success", t("Shared result link copied."))) }
        } catch (e: Exception) {
            state.update { it.copy(copyStatus = Feedback("error", e.message ?: t("The result link could not be copied."))) }
        } finally {
            state.update { it.copy(copying = false) }
        }
    }

    fun showMore() = state.update { it.copy(visibleCount = it.visibleCount + 24) }

    companion object {
        private const val MAX_TODO_PAGES = 50
    }
}

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun SnapshotInviteScreen(placeId: String, hash: String, nav: AppNav) {
    val context = LocalContext.current
    val vm: SnapshotInviteViewModel = viewModel(key = "together-snapshot:$placeId:$hash") { SnapshotInviteViewModel(context, placeId, hash) }
    val s by vm.state.collectAsStateWithLifecycle()
    val shared = vm.shared(s)
    val placeLabel = s.place?.let { it.formattedAddress ?: it.longName ?: it.shortName } ?: placeId

    // Unfolded Fold / tablet: a banner opens beside the list (draggable divider); phones open its page.
    BannerListDetail(nav, hideEmptyDetail = true, phoneOpensPage = true, splitKey = "together") { openBanner, openId ->
    Scaffold(topBar = { TogetherTopBar(nav, placeLabel, t("Shared to-do banners")) }) { padding ->
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding() + 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            s.placeError?.let { item { Notice("error", it) } }
            if (s.inviteStatus == "invalid") item {
                Notice("error", s.inviteError ?: t("This Banner Together invite is not valid."), action = t("Start new"), onAction = { nav.openTogetherPlace(placeId) })
            }
            val invite = s.invite
            if (s.inviteStatus == "guest" && invite != null && s.placeStatus == "ready") item {
                Card(shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.Groups, null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(10.dp))
                            Text(t("Comparison"), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                            IconButton(onClick = { vm.reload() }, enabled = s.loadStatus != "loading") { Icon(Icons.Outlined.Refresh, t("Refresh my to-do list")) }
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            AssistChip(onClick = {}, label = { Text(t("{count} in invite", "count" to invite.bannerIds.size)) })
                            AssistChip(onClick = {}, label = { Text(t("Snapshot {time}", "time" to formatDateTime(invite.createdAt))) })
                            AssistChip(onClick = {}, label = { Text(t("{count} shared", "count" to shared.size)) })
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { vm.copyResultLink(context) }, enabled = s.loadStatus == "ready" && !s.copying) {
                                if (s.copying) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Icon(Icons.Outlined.ContentCopy, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(t("Copy result link"))
                            }
                            OutlinedButton(onClick = { nav.openPlace(placeId) }) { Text(t("Browse place")) }
                        }
                        if (s.loadStatus == "ready") Notice("warning", t("The inviter controls the snapshot. Copying a result link shares every matching banner ID."))
                        s.copyStatus?.let { Notice(it.severity, it.message) }
                    }
                }
            }
            if (s.loadStatus == "auth-required" && s.inviteStatus != "invalid") item {
                Notice("info", t("Authenticate with Bannergress in the top bar to compare to-do lists."), action = t("Authenticate"), onAction = { nav.signIn() })
            }
            if (s.loadStatus == "error" && s.inviteStatus != "invalid") item {
                Notice("error", s.loadError.orEmpty(), action = t("Retry"), onAction = { vm.reload() })
            }
            if ((s.loadStatus == "loading" || s.placeStatus == "loading") && s.inviteStatus != "invalid") item {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                    Text(t("Loading to-do banners..."), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (s.loadStatus == "ready" && s.inviteStatus != "invalid") {
                item { Text(t("Shared to-do banners"), style = MaterialTheme.typography.titleMedium) }
                if (shared.isEmpty()) item { Notice("info", t("You do not share any to-do banners in this place.")) }
                items(shared.take(s.visibleCount), key = { it.id }) { banner -> BannerCard(banner, onClick = { openBanner(banner.id) }, selected = banner.id == openId) }
                if (s.visibleCount < shared.size) item { OutlinedButton(onClick = { vm.showMore() }) { Text(t("Show more")) } }
            }
        }
    }
    }
}

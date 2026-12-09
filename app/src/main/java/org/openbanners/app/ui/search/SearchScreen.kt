package org.openbanners.app.ui.search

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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import org.openbanners.app.AppContainer
import org.openbanners.app.container
import org.openbanners.app.data.BannerQuery
import org.openbanners.app.data.BannerSort
import org.openbanners.app.data.Place
import org.openbanners.app.ui.AppNav
import org.openbanners.app.ui.components.BannerListDetail
import org.openbanners.app.ui.components.EmptyState
import org.openbanners.app.ui.components.FeedList
import org.openbanners.app.ui.components.PagedFeed
import org.openbanners.app.ui.explore.SectionTitle

class SearchViewModel(private val c: AppContainer) : ViewModel() {
    val feed = PagedFeed(viewModelScope, c.repo)
    val submitted = MutableStateFlow("")
    val places = MutableStateFlow<List<Place>>(emptyList())
    val sort = MutableStateFlow(BannerSort.RELEVANCE)
    val onlineOnly = MutableStateFlow(c.settings.onlineOnly.value)
    val recent = MutableStateFlow(c.settings.recentSearches)
    private var placesJob: Job? = null

    fun submit(q: String) {
        val query = q.trim()
        if (query.isEmpty()) return
        submitted.value = query
        recent.value = (listOf(query) + recent.value.filter { !it.equals(query, ignoreCase = true) }).take(8)
        c.settings.recentSearches = recent.value
        load()
        placesJob?.cancel()
        placesJob = viewModelScope.launch {
            places.value = emptyList()
            runCatching { c.places.search(query) }.onSuccess { places.value = it.take(12) }
        }
    }

    fun load(refresh: Boolean = false) {
        if (submitted.value.isEmpty()) return
        feed.load(BannerQuery(query = submitted.value, sort = sort.value, online = if (onlineOnly.value) true else null), refresh)
    }

    fun setSort(s: BannerSort) { sort.value = s; load() }
    fun setOnline(on: Boolean) { onlineOnly.value = on; c.settings.setOnlineOnly(on); load() }
    fun clearRecent() { recent.value = emptyList(); c.settings.recentSearches = emptyList() }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchScreen(nav: AppNav) {
    val context = LocalContext.current
    val vm: SearchViewModel = viewModel { SearchViewModel(context.container) }
    val feed by vm.feed.state.collectAsStateWithLifecycle()
    val submitted by vm.submitted.collectAsStateWithLifecycle()
    val places by vm.places.collectAsStateWithLifecycle()
    val sort by vm.sort.collectAsStateWithLifecycle()
    val online by vm.onlineOnly.collectAsStateWithLifecycle()
    val recent by vm.recent.collectAsStateWithLifecycle()
    var text by rememberSaveable { mutableStateOf(submitted) }
    var sortMenu by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current

    BannerListDetail(nav) { open, selected ->
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            TextField(
                value = text,
                onValueChange = { text = it },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                placeholder = { Text("Search banners and places") },
                leadingIcon = { Icon(Icons.Outlined.Search, null) },
                trailingIcon = { if (text.isNotEmpty()) IconButton(onClick = { text = "" }) { Icon(Icons.Outlined.Close, "Clear") } },
                singleLine = true,
                shape = RoundedCornerShape(28.dp),
                colors = TextFieldDefaults.colors(
                    focusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                    unfocusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                ),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { vm.submit(text); focus.clearFocus() }),
            )
            if (submitted.isEmpty()) {
                Column(Modifier.padding(horizontal = 16.dp)) {
                    if (recent.isNotEmpty()) {
                        Row { Box(Modifier.weight(1f)) { SectionTitle("Recent searches") }; androidx.compose.material3.TextButton(onClick = { vm.clearRecent() }) { Text("Clear") } }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            recent.forEach { r -> SuggestionChip(onClick = { text = r; vm.submit(r) }, label = { Text(r) }, icon = { Icon(Icons.Outlined.History, null) }) }
                        }
                    } else {
                        EmptyState("Find a banner", "Search by title, place or words in the description. Places lead to all their banners.", Icons.Outlined.Search)
                    }
                }
            } else {
                FeedList(
                    state = feed,
                    onRefresh = { vm.load(refresh = true) },
                    onLoadMore = { vm.feed.loadMore() },
                    onOpen = open,
                    selectedId = selected,
                    emptyTitle = "No banners match \"$submitted\"",
                    emptyBody = "Try fewer words, or turn off Online only.",
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 0.dp, bottom = 24.dp),
                    header = {
                        if (places.isNotEmpty()) item(key = "places") {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(places, key = { it.id }) { p ->
                                    AssistChip(onClick = { nav.openPlace(p.id) }, label = { Text(p.formattedAddress ?: p.name) }, leadingIcon = { Icon(Icons.Outlined.Place, null) })
                                }
                            }
                        }
                        item(key = "filters") {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(selected = online, onClick = { vm.setOnline(!online) }, label = { Text("Online only") })
                                Box {
                                    AssistChip(onClick = { sortMenu = true }, label = { Text(sort.label) }, leadingIcon = { Icon(Icons.AutoMirrored.Outlined.Sort, null) })
                                    DropdownMenu(sortMenu, onDismissRequest = { sortMenu = false }) {
                                        BannerSort.entries.filter { !it.listsOnly && !it.needsLocation }.forEach { s ->
                                            DropdownMenuItem(text = { Text(s.label) }, onClick = { sortMenu = false; vm.setSort(s) })
                                        }
                                    }
                                }
                            }
                        }
                    },
                )
            }
        }
    }
}

package org.openbanners.app.ui.search

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import org.openbanners.app.ui.LocalNavigationRail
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
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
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
import org.openbanners.app.i18n.t
import org.openbanners.app.ui.AppNav
import org.openbanners.app.ui.components.BannerListDetail
import org.openbanners.app.ui.components.BrowseFeed
import org.openbanners.app.ui.components.EmptyState
import org.openbanners.app.ui.components.FeedList
import org.openbanners.app.ui.components.ListControls
import org.openbanners.app.ui.components.fullItem
import org.openbanners.app.ui.explore.SectionTitle
import org.openbanners.app.ui.explore.browseSorts

/** Website SearchForm.jsx timings. */
const val MIN_QUERY_LENGTH = 2
const val SEARCH_DEBOUNCE_MS = 300L
const val RECENT_SEARCH_IDLE_MS = 1500L

class SearchViewModel(private val c: AppContainer) : ViewModel() {
    val submitted = MutableStateFlow("")
    val browse = BrowseFeed(viewModelScope, c, BannerSort.RELEVANCE) { submitted.value.takeIf { it.isNotEmpty() }?.let { BannerQuery(query = it) } }
    val places = MutableStateFlow<List<Place>>(emptyList())
    val recent = MutableStateFlow(c.settings.recentSearches)
    private var placesJob: Job? = null
    /** The Search tab tap (AppNav.searchFocusRequest) that already opened the keyboard. */
    var handledFocusRequest = 0

    /** Search for [q]; [remember] adds it to Recent searches (on Search, or after a pause in typing like the website). */
    fun submit(q: String, remember: Boolean = true) {
        val query = q.trim()
        if (remember && query.length >= MIN_QUERY_LENGTH) addRecent(query)
        if (query.isEmpty() || query == submitted.value) return
        submitted.value = query
        browse.reload()
        placesJob?.cancel()
        placesJob = viewModelScope.launch {
            places.value = emptyList()
            runCatching { c.places.search(query) }.onSuccess { places.value = it.take(12) }
        }
    }

    fun addRecent(query: String) {
        // "Ensche" saved during a typing pause makes way for "Enschede".
        recent.value = (listOf(query) + recent.value.filter { !query.startsWith(it, ignoreCase = true) }).take(8)
        c.settings.recentSearches = recent.value
    }

    /** Text cleared: back to Recent searches. */
    fun clear() { submitted.value = ""; placesJob?.cancel(); places.value = emptyList() }

    fun clearRecent() { recent.value = emptyList(); c.settings.recentSearches = emptyList() }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchScreen(nav: AppNav, initialQuery: String? = null) {
    val context = LocalContext.current
    val c = context.container
    val vm: SearchViewModel = viewModel { SearchViewModel(c) }
    val feed by vm.browse.feed.state.collectAsStateWithLifecycle()
    val sort by vm.browse.sort.collectAsStateWithLifecycle()
    val submitted by vm.submitted.collectAsStateWithLifecycle()
    val places by vm.places.collectAsStateWithLifecycle()
    val recent by vm.recent.collectAsStateWithLifecycle()
    val filters by c.settings.filters.collectAsStateWithLifecycle()
    val auth by c.auth.state.collectAsStateWithLifecycle()
    var field by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue(initialQuery ?: submitted)) }
    val text = field.text
    /** Replaces the text, cursor at the end. */
    fun setText(value: String) { field = TextFieldValue(value, TextRange(value.length)) }
    val focus = LocalFocusManager.current
    LaunchedEffect(initialQuery) { initialQuery?.takeIf { it.isNotBlank() }?.let { vm.submit(it) } }
    // Search as you type (website SearchForm): from 2 characters, 300 ms after the last key; it joins
    // Recent searches once typing has paused for 1.5 s.
    LaunchedEffect(text) {
        val q = text.trim()
        // Too short (or cleared): drop the old results so they don't sit under the new text.
        if (q.length < MIN_QUERY_LENGTH) { vm.clear(); return@LaunchedEffect }
        kotlinx.coroutines.delay(SEARCH_DEBOUNCE_MS)
        vm.submit(q, remember = false)
        kotlinx.coroutines.delay(RECENT_SEARCH_IDLE_MS - SEARCH_DEBOUNCE_MS)
        vm.addRecent(q)
    }

    // Tapping Search in the bar or rail focuses the field and opens the keyboard, once per tap: coming back to
    // Search (back from a place, or from another tab's back stack) keeps the results and the keyboard closed.
    val focusRequest by nav.searchFocusRequest.collectAsStateWithLifecycle()
    val fieldFocus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(focusRequest) {
        if (focusRequest == 0 || focusRequest == vm.handledFocusRequest) return@LaunchedEffect
        vm.handledFocusRequest = focusRequest
        // Cursor after the text that's already there, so typing goes on from it.
        field = field.copy(selection = TextRange(field.text.length))
        // The field is laid out a frame or two after the screen (list pane, navigation transition).
        repeat(10) {
            withFrameNanos { }
            if (runCatching { fieldFocus.requestFocus() }.isSuccess) { keyboard?.show(); return@LaunchedEffect }
        }
    }
    // Unfolded foldables and tablets (rail shown): the field sits at the bottom, in reach of the thumb, and rises
    // with the keyboard. Phones keep it at the top, under the status bar, as in most Android apps.
    val bottomField = LocalNavigationRail.current

    BannerListDetail(nav) { openBanner, selected ->
        // Opening a result closes the keyboard; going back doesn't reopen it.
        val open: (String) -> Unit = { id -> focus.clearFocus(); openBanner(id) }
        val searchField = @Composable {
            TextField(
                value = field,
                onValueChange = { field = it },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
                    .focusRequester(fieldFocus)
                    // TalkBack: the search field first, also when it sits at the bottom.
                    .semantics { traversalIndex = -1f },
                placeholder = { Text(t("Search banners and places")) },
                leadingIcon = { Icon(Icons.Outlined.Search, null) },
                trailingIcon = { if (text.isNotEmpty()) IconButton(onClick = { setText("") }) { Icon(Icons.Outlined.Close, t("Clear")) } },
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
        }
        Column(Modifier.fillMaxSize().statusBarsPadding().semantics { isTraversalGroup = true }) {
            if (!bottomField) searchField()
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = if (bottomField) Alignment.BottomStart else Alignment.TopStart) {
                if (submitted.isEmpty()) {
                    // Website SearchPage: a hint while the query is still under MIN_QUERY_LENGTH, next to the field.
                    val hint = @Composable { if (text.isNotBlank()) Text(t("Keep typing…"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 4.dp)) }
                    Column(Modifier.padding(horizontal = 16.dp)) {
                        if (!bottomField) hint()
                        if (recent.isNotEmpty()) {
                            Row { Box(Modifier.weight(1f)) { SectionTitle(t("Recent searches")) }; TextButton(onClick = { vm.clearRecent() }) { Text(t("Clear")) } }
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                recent.forEach { r -> SuggestionChip(onClick = { setText(r); vm.submit(r) }, label = { Text(r) }, icon = { Icon(Icons.Outlined.History, null) }) }
                            }
                        } else {
                            EmptyState(t("Find a banner"), t("Banners, cities or regions"), Icons.Outlined.Search)
                        }
                        if (bottomField) hint()
                    }
                } else {
                    FeedList(
                        state = feed,
                        onRefresh = { vm.browse.reload(refresh = true) },
                        onLoadMore = { vm.browse.feed.loadMore() },
                        onOpen = open,
                        selectedId = selected,
                        emptyTitle = t("No matching banners found."),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = if (bottomField) 8.dp else 24.dp),
                        header = {
                            if (places.isNotEmpty()) fullItem("places") {
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    items(places, key = { it.id }) { p ->
                                        AssistChip(onClick = { focus.clearFocus(); nav.openPlace(p.id) }, label = { Text(p.formattedAddress ?: p.name) }, leadingIcon = { Icon(Icons.Outlined.Place, null) })
                                    }
                                }
                            }
                            fullItem("controls") {
                                ListControls(
                                    sort = sort, sorts = browseSorts(search = true), onSort = vm.browse::setSort,
                                    filters = filters, onFilters = vm.browse::setFilters, signedIn = auth.signedIn,
                                )
                            }
                        },
                    )
                }
            }
            if (bottomField) {
                // Above the keyboard when it's open, above the gesture/navigation bar when it's closed.
                Box(Modifier.windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars).only(WindowInsetsSides.Bottom))) { searchField() }
            }
        }
    }
}

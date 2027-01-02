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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import org.openbanners.app.i18n.tn
import androidx.compose.ui.layout.Layout
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.stateDescription
import org.openbanners.app.ui.AppNav
import org.openbanners.app.ui.components.BannerListDetail
import org.openbanners.app.ui.components.BrowseFeed
import org.openbanners.app.data.PlaceRanking
import org.openbanners.app.ui.explore.PlaceChip
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.ui.draw.alpha
import java.text.NumberFormat
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import kotlinx.coroutines.flow.first
import org.openbanners.app.ui.components.FeedList
import org.openbanners.app.ui.components.ListControls
import org.openbanners.app.ui.components.fullItem
import org.openbanners.app.ui.explore.SectionTitle
import org.openbanners.app.ui.explore.browseSorts

/** Website SearchForm.jsx timings. */
const val MIN_QUERY_LENGTH = 2
const val SEARCH_DEBOUNCE_MS = 300L
const val RECENT_SEARCH_IDLE_MS = 1500L

/**
 * The Places section of a search (website SearchResults.jsx): [query] is the query the shown [results] belong to;
 * they stay while the next query loads ([loading]) and are replaced only when its answer is in.
 */
data class PlacesState(
    val query: String? = null,
    val results: List<Place> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
    /** "Did you mean X?" (PlaceSuggest): a place for a finished search that found no good place. */
    val suggestion: Place? = null,
)

class SearchViewModel(private val c: AppContainer) : ViewModel() {
    val submitted = MutableStateFlow("")
    val browse = BrowseFeed(viewModelScope, c, BannerSort.RELEVANCE) { submitted.value.takeIf { it.isNotEmpty() }?.let { BannerQuery(query = it) } }
    val places = MutableStateFlow(PlacesState())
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
        loadPlaces(query)
    }

    /** Places for [query]; a newer query cancels this one and its late answer is dropped. */
    private fun loadPlaces(query: String) {
        placesJob?.cancel()
        places.value = places.value.copy(loading = true, error = null, suggestion = null)
        placesJob = viewModelScope.launch {
            val home = PlaceRanking.country(c.settings.city.value)
            val next = try {
                PlacesState(query, c.places.search(query, home))
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                PlacesState(query, emptyList(), error = t("Couldn't load matching places."))
            }
            if (submitted.value == query) places.value = next
        }
    }

    fun retryPlaces() { submitted.value.takeIf { it.isNotEmpty() }?.let(::loadPlaces) }

    private var suggestJob: Job? = null
    private var suggestedFor: String? = null

    /**
     * A finished search (Search key, or a pause in typing): when no place matches well, look for "Did you mean X?".
     * Never while typing, as the geocoder's usage policy asks.
     */
    private fun suggest(query: String) {
        val q = query.trim()
        if (q.length < 3 || suggestedFor == q) return
        suggestedFor = q
        suggestJob?.cancel()
        suggestJob = viewModelScope.launch {
            val st = places.first { it.query == q && !it.loading }
            if (st.error != null) { suggestedFor = null; return@launch }
            val s = c.placeSuggest.suggest(q, st.results) ?: return@launch
            if (submitted.value == q && places.value.query == q) places.value = places.value.copy(suggestion = s)
        }
    }

    fun addRecent(query: String) {
        suggest(query)
        // "Ensche" saved during a typing pause makes way for "Enschede".
        recent.value = (listOf(query) + recent.value.filter { !query.startsWith(it, ignoreCase = true) }).take(8)
        c.settings.recentSearches = recent.value
    }

    /** Opening a result counts as a finished search (website SearchPage). */
    fun rememberSubmitted() { submitted.value.takeIf { it.length >= MIN_QUERY_LENGTH }?.let(::addRecent) }

    /** Text cleared or too short: back to Recent searches. */
    fun clear() { submitted.value = ""; placesJob?.cancel(); suggestJob?.cancel(); suggestedFor = null; places.value = PlacesState() }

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
    // Recent searches once typing has paused for 1.5 s. Clearing the field shows Recent searches at once;
    // a 1-letter query drops the results after the same 300 ms.
    LaunchedEffect(text) {
        val q = text.trim()
        if (q.isEmpty()) { vm.clear(); return@LaunchedEffect }
        kotlinx.coroutines.delay(SEARCH_DEBOUNCE_MS)
        if (q.length < MIN_QUERY_LENGTH) { vm.clear(); return@LaunchedEffect }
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
    val nf = remember { NumberFormat.getIntegerInstance() }

    BannerListDetail(nav) { openBanner, selected ->
        // Opening a result closes the keyboard and counts as a finished search; going back doesn't reopen it.
        val open: (String) -> Unit = { id -> focus.clearFocus(); vm.rememberSubmitted(); openBanner(id) }
        val openPlace: (Place) -> Unit = { p -> focus.clearFocus(); vm.rememberSubmitted(); nav.openPlace(p.id) }
        val searchField = @Composable {
            TextField(
                value = field,
                onValueChange = { field = it },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
                    .focusRequester(fieldFocus)
                    .testTag("nav:search-field")
                    // TalkBack: the search field first, also when it sits at the bottom.
                    .semantics { traversalIndex = -1f },
                placeholder = { Text(t("Banners, cities or regions")) },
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
                    // Website SearchPage without results: Recent searches (or a hint) while the field is empty,
                    // "Keep typing…" under 2 characters, "Searching…" until the first query goes out.
                    val typing = text.trim()
                    Column(Modifier.padding(horizontal = 16.dp)) {
                        when {
                            typing.isNotEmpty() -> MutedLine(if (typing.length < MIN_QUERY_LENGTH) t("Keep typing…") else t("Searching…"))
                            recent.isNotEmpty() -> {
                                Row(verticalAlignment = Alignment.CenterVertically) { Box(Modifier.weight(1f)) { SectionTitle(t("Recent searches")) }; TextButton(onClick = { vm.clearRecent() }) { Text(t("Clear")) } }
                                recent.forEach { r ->
                                    Row(
                                        Modifier.fillMaxWidth().clickable { setText(r); vm.submit(r) }.padding(vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Icon(Icons.Outlined.History, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                        Spacer(Modifier.width(16.dp))
                                        Text(r, style = MaterialTheme.typography.bodyLarge)
                                    }
                                }
                            }
                            else -> MutedLine(t("Type a banner title, a city or a region. Results show up as you type."))
                        }
                    }
                } else {
                    val noResults = places.query == submitted && !places.loading && places.error == null && places.results.isEmpty() &&
                        feed.loaded && !feed.loading && feed.error == null && feed.items.isEmpty() && feed.fetched == 0
                    FeedList(
                        state = feed,
                        onRefresh = { vm.browse.reload(refresh = true); vm.retryPlaces() },
                        onLoadMore = { vm.browse.feed.loadMore() },
                        onOpen = open,
                        selectedId = selected,
                        emptyTitle = if (noResults) t("No results found for \"{query}\".", "query" to submitted) else t("No matching banners found."),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = if (bottomField) 8.dp else 24.dp),
                        header = {
                            // Always the first item, with the same key: the grid never inserts it above the banners
                            // later (which kept the banners in view and scrolled the places away). Nothing found at
                            // all: one message (the empty state below), no Places heading, sort or filters.
                            fullItem("places") {
                                if (noResults) places.suggestion?.let { DidYouMean(it, openPlace) }
                                else PlacesSection(places, nf, onOpen = openPlace, onRetry = vm::retryPlaces)
                            }
                            if (!noResults) fullItem("controls") {
                                Column {
                                    SectionTitle(t("Banners"))
                                    ListControls(
                                        sort = sort, sorts = browseSorts(search = true), onSort = vm.browse::setSort,
                                        filters = filters, onFilters = vm.browse::setFilters, signedIn = auth.signedIn,
                                    )
                                }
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

@Composable
private fun MutedLine(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 8.dp))
}

/** Rows of places shown until "Show all N places" (Michael 2026-12-19: "ens" listed ~100 places above the banners). */
private const val PLACE_ROWS = 3

/**
 * How many items fit in the first [rows] rows when items [widths] wide wrap in [maxWidth] with [spacing] between
 * them, like a FlowRow; null when they all fit.
 */
internal fun itemsInRows(widths: List<Int>, maxWidth: Int, spacing: Int, rows: Int): Int? {
    var row = 1
    var x = 0
    widths.forEachIndexed { i, w ->
        if (i > 0 && x + spacing + w > maxWidth) { row++; x = 0 } else if (i > 0) x += spacing
        if (row > rows) return i
        x += w
    }
    return null
}

/**
 * A FlowRow that places only the items of its first [rows] rows (all when [rows] is null) and reports how many it
 * shows through [onLimit] (null: everything fits). Items past the rows aren't placed, so TalkBack skips them too.
 */
@Composable
private fun FoldedFlow(rows: Int?, spacing: androidx.compose.ui.unit.Dp, onLimit: (Int?) -> Unit, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Layout(content, modifier) { measurables, constraints ->
        val gap = spacing.roundToPx()
        val placeables = measurables.map { it.measure(constraints.copy(minWidth = 0, minHeight = 0)) }
        val limit = rows?.let { itemsInRows(placeables.map { it.width }, constraints.maxWidth, gap, it) }
        onLimit(limit)
        val shown = placeables.take(limit ?: placeables.size)
        val positions = ArrayList<Pair<Int, Int>>(shown.size)
        var x = 0; var y = 0; var rowHeight = 0; var width = 0
        shown.forEachIndexed { i, p ->
            if (i > 0 && x + gap + p.width > constraints.maxWidth) { x = 0; y += rowHeight + gap; rowHeight = 0 } else if (i > 0) x += gap
            positions += x to y
            x += p.width
            width = maxOf(width, x)
            rowHeight = maxOf(rowHeight, p.height)
        }
        val height = if (shown.isEmpty()) 0 else y + rowHeight
        layout(if (constraints.hasBoundedWidth) constraints.maxWidth else width, height.coerceIn(constraints.minHeight, constraints.maxHeight)) {
            shown.forEachIndexed { i, p -> p.place(positions[i].first, positions[i].second) }
        }
    }
}

/**
 * Website SearchResults "Places": every ranked place (up to the API's 100) as chips with flag / city icon, short name
 * and banner count, folded to three measured rows with "Show all N places" / "Show fewer" (a new query folds them
 * again); "Loading places..." only while there's nothing to show yet, the old places dimmed while the next query
 * loads; an error with Retry; "No matching places found.".
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PlacesSection(state: PlacesState, nf: NumberFormat, onOpen: (Place) -> Unit, onRetry: () -> Unit) {
    var expanded by rememberSaveable(state.query) { mutableStateOf(false) }
    var limit by remember { mutableStateOf<Int?>(null) }
    // "Show fewer" sits below up to 100 places: scroll back to the top of Places first, or the shorter list would
    // leave you down among the banners.
    val top = remember { BringIntoViewRequester() }
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxWidth().bringIntoViewRequester(top).padding(bottom = 4.dp)) {
        SectionTitle(t("Places"))
        Spacer(Modifier.size(8.dp))
        state.suggestion?.let { DidYouMean(it, onOpen) }
        // Places with the same name get their kind: The Hague (City), The Hague (Municipality).
        val kinds = state.results.associate { it.id to org.openbanners.app.ui.explore.placeKind(it) }
        val labels = remember(state.results, kinds) { org.openbanners.app.data.labelsWithKind(state.results, { it.shortName ?: it.name }) { kinds[it.id] } }
        when {
            state.error != null -> Row(verticalAlignment = Alignment.CenterVertically) {
                Text(state.error, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error, modifier = Modifier.weight(1f))
                TextButton(onClick = onRetry, modifier = Modifier.testTag("nav:retry")) { Text(t("Retry")) }
            }
            state.results.isNotEmpty() -> Column {
                FoldedFlow(
                    rows = if (expanded) null else PLACE_ROWS, spacing = 8.dp,
                    onLimit = { if (!expanded && it != limit) limit = it },
                    modifier = Modifier.fillMaxWidth().alpha(if (state.loading) 0.6f else 1f),
                ) {
                    state.results.forEachIndexed { i, p -> PlaceChip(p, countries = false, nf = nf, onOpen = onOpen, label = labels.getOrNull(i) ?: p.shortName ?: p.name) }
                }
                if (expanded || limit != null) {
                    val stateText = if (expanded) t("Expanded") else t("Collapsed")
                    Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.Center) {
                        TextButton(onClick = {
                            if (expanded) scope.launch { top.bringIntoView(Rect(0f, 0f, 1f, 1f)); expanded = false } else expanded = true
                        }, modifier = Modifier.semantics { stateDescription = stateText }) {
                            Text(if (expanded) t("Show fewer") else tn("Show all {count} place", "Show all {count} places", state.results.size))
                        }
                    }
                }
            }
            state.loading || state.query == null -> MutedLine(t("Loading places..."))
            state.suggestion != null -> Unit
            else -> MutedLine(t("No matching places found."))
        }
    }
}

/** "Did you mean X?" for a search without a good place (typo, another name: munchen, nyc). */
@Composable
private fun DidYouMean(place: Place, onOpen: (Place) -> Unit) {
    val label = listOfNotNull(place.name, place.formattedAddress?.takeIf { it != place.name }?.substringAfterLast(", ")?.takeIf { it != place.name }).joinToString(", ")
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(8.dp)).clickable { onOpen(place) }.testTag("nav:did-you-mean").padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.Search, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(12.dp))
        Text(t("Did you mean {place}?", "place" to label), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.primary)
    }
}

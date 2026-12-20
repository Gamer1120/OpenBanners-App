package org.openbanners.app.ui.components

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animate
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.compose.material3.adaptive.layout.AnimatedPane
import androidx.compose.material3.adaptive.layout.ListDetailPaneScaffoldRole
import androidx.compose.material3.adaptive.layout.MutableThreePaneScaffoldState
import androidx.compose.material3.adaptive.layout.PaneAdaptedValue
import androidx.compose.material3.adaptive.layout.PaneScaffoldDirective
import androidx.compose.material3.adaptive.layout.calculatePaneScaffoldDirective
import androidx.compose.material3.adaptive.layout.rememberPaneExpansionState
import androidx.compose.material3.adaptive.navigation.BackNavigationBehavior
import androidx.compose.material3.adaptive.navigation.ThreePaneScaffoldNavigator
import androidx.compose.material3.adaptive.navigation.NavigableListDetailPaneScaffold
import androidx.compose.material3.adaptive.navigation.rememberListDetailPaneScaffoldNavigator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.window.core.layout.WindowWidthSizeClass
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.openbanners.app.i18n.t
import org.openbanners.app.ui.AppNav
import org.openbanners.app.ui.detail.BannerDetailScreen

/** The divider's position until you move it: the list gets 45 % of the room next to the banner. */
internal const val DEFAULT_SPLIT = 0.45f

/**
 * The divider stays wherever you let go of it, as long as both panes keep at least this share of the room. Let go closer
 * to an edge and the pane there is hidden: the other one gets the whole screen (Back brings the split back).
 */
internal const val MIN_PANE_SHARE = 0.15f

/** While dragging, the divider stops this close to an edge (the pane there never quite disappears under the finger). */
internal const val DRAG_EDGE = 0.04f

/**
 * The divider's new position (the list's share of the room, 0–1) after the finger moved [deltaPx]: it follows the
 * finger exactly across [panesWidthPx] (the scaffold minus the gap), within [DRAG_EDGE] of either side.
 */
internal fun draggedSplit(split: Float, deltaPx: Float, panesWidthPx: Int): Float =
    if (panesWidthPx <= 0) split else (split + deltaPx / panesWidthPx).coerceIn(DRAG_EDGE, 1f - DRAG_EDGE)

/** Where the divider stays when the finger lifts at [split]: right there, or a pane full screen near the edges (0 or 1). */
internal fun releasedSplit(split: Float): Float = when {
    split < MIN_PANE_SHARE -> 0f
    split > 1f - MIN_PANE_SHARE -> 1f
    else -> split
}

/** A ratio worth keeping for next time: a real split, not one pane full screen. */
internal fun isSplitRatio(split: Float): Boolean = split >= MIN_PANE_SHARE && split <= 1f - MIN_PANE_SHARE

/** The divider position per kind of screen ([BannerListDetail]'s splitKey), kept on this device across app restarts. */
internal class SplitRatioStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("split-ratio", Context.MODE_PRIVATE)

    fun load(key: String): Float = prefs.getFloat(key, DEFAULT_SPLIT).takeIf { isSplitRatio(it) } ?: DEFAULT_SPLIT

    fun save(key: String, split: Float) {
        if (isSplitRatio(split)) prefs.edit().putFloat(key, split).apply()
    }
}

/**
 * The narrowest space list and banner share side by side; below it the list gets the whole width. The unfolded
 * Galaxy Z Fold7 gives the scaffold about 670 dp in portrait (750 dp window minus the rail) and 750 dp in landscape;
 * a landscape phone about 830 dp. Material 3's own directive only splits "expanded" windows (840 dp or more), which
 * left the unfolded Fold with one pane (v15–v19).
 * Narrower than this also happens while the window is being laid out: on a cold start (e.g. from a banner link) during
 * a rotation the screen can be measured at about 0 px; that stays one pane until the real width arrives.
 */
internal val MIN_SPLIT_WIDTH = 600.dp

/** The gap between list and banner (Material 3's gap for expanded windows; medium windows get none from it). */
internal val PANE_GAP = 24.dp

/**
 * How many panes side by side: two when the window isn't phone-narrow ([windowAllowsSplit]: 600 dp or more) and the
 * space this screen really got is at least [minSplitWidthPx]; one otherwise.
 */
internal fun splitPartitions(windowAllowsSplit: Boolean, availableWidthPx: Int, minSplitWidthPx: Int): Int =
    if (windowAllowsSplit && availableWidthPx >= minSplitWidthPx) 2 else 1

/**
 * [windowDirective] with [partitions] panes side by side, and always the gap between them, also with one pane (where
 * it isn't used). Material 3 adaptive 1.1 measures the panes with the directive the scaffold was first composed with
 * (its update assigns the old value to itself), so a screen first shown as one pane (a phone in portrait, gap 0) put
 * list and banner without a gap at the wrong ratio after turning to landscape.
 */
@OptIn(ExperimentalMaterial3AdaptiveApi::class)
internal fun splitDirective(windowDirective: PaneScaffoldDirective, partitions: Int): PaneScaffoldDirective {
    val gap = maxOf(windowDirective.horizontalPartitionSpacerSize, PANE_GAP)
    return if (partitions == windowDirective.maxHorizontalPartitions && gap == windowDirective.horizontalPartitionSpacerSize) windowDirective
    else windowDirective.copy(maxHorizontalPartitions = partitions, horizontalPartitionSpacerSize = gap)
}

/**
 * The width to lay the pane scaffold out at: what it gets, but never less than the gap between the panes.
 * Material 3 adaptive (1.1–1.3) gives two panes "width minus gap" between them; with less room than the gap that is
 * negative and it crashes ("width and height must be >= 0"), and so does placing the divider handle.
 */
internal fun paneScaffoldWidth(maxWidthPx: Int, gapPx: Int): Int = maxOf(maxWidthPx, gapPx, 0)

/** Lays the scaffold out at least [gap] wide (see [paneScaffoldWidth]); anything beyond the real width is clipped. */
internal fun Modifier.atLeastPaneGapWide(gap: Dp): Modifier = clipToBounds().layout { measurable, constraints ->
    val width = paneScaffoldWidth(constraints.maxWidth, gap.roundToPx())
    if (width == constraints.maxWidth) {
        val placeable = measurable.measure(constraints)
        layout(placeable.width, placeable.height) { placeable.place(0, 0) }
    } else {
        val placeable = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
        layout(constraints.maxWidth, placeable.height) { placeable.place(0, 0) }
    }
}

/**
 * List + banner detail. Phone: the detail slides over the list (predictive back pops it).
 * Unfolded Fold / tablet: list and detail side by side, with a divider you can drag to any ratio; it stays where you let
 * go (see [MIN_PANE_SHARE]). Let go near the left edge and the banner gets the whole screen, near the right edge the
 * list; Back (or the banner's back arrow) brings the split back. The ratio is kept per [splitKey] ("browse", "map",
 * "together") on this device: across banners, rotation and app restarts.
 *
 * [hideEmptyDetail]: on wide screens the list keeps the whole width until a banner is opened (Map, Banner Together).
 * [phoneOpensPage]: on phones a banner opens as its own page (the screen's old behaviour) instead of over the list.
 */
@OptIn(ExperimentalMaterial3AdaptiveApi::class)
@Composable
fun BannerListDetail(
    nav: AppNav,
    hideEmptyDetail: Boolean = false,
    phoneOpensPage: Boolean = false,
    splitKey: String = "browse",
    list: @Composable (open: (String) -> Unit, selectedId: String?) -> Unit,
) {
    val window = currentWindowAdaptiveInfo()
    ListDetailSplit(
        windowDirective = calculatePaneScaffoldDirective(window),
        windowAllowsSplit = window.windowSizeClass.windowWidthSizeClass != WindowWidthSizeClass.COMPACT,
        hideEmptyDetail = hideEmptyDetail,
        phoneOpensPage = phoneOpensPage,
        splitKey = splitKey,
        openPage = { nav.openBanner(it) },
        list = list,
        detail = { id, showBack, onBack -> BannerDetailScreen(bannerId = id, nav = nav, showBack = showBack, onBack = onBack) },
    )
}

/**
 * [BannerListDetail] without the app's navigation (tests drive it with a two-pane [windowDirective]).
 * Side by side only when this screen really got the room for it (see [MIN_SPLIT_WIDTH]), and the scaffold is never laid
 * out narrower than the gap between the panes (see [paneScaffoldWidth]).
 */
@OptIn(ExperimentalMaterial3AdaptiveApi::class)
@Composable
internal fun ListDetailSplit(
    windowDirective: PaneScaffoldDirective,
    windowAllowsSplit: Boolean = windowDirective.maxHorizontalPartitions > 1,
    hideEmptyDetail: Boolean = false,
    phoneOpensPage: Boolean = false,
    splitKey: String = "browse",
    openPage: (String) -> Unit,
    list: @Composable (open: (String) -> Unit, selectedId: String?) -> Unit,
    detail: @Composable (id: String, showBack: Boolean, onBack: () -> Unit) -> Unit,
) = BoxWithConstraints(Modifier.fillMaxSize()) {
    val partitions = splitPartitions(
        windowAllowsSplit,
        constraints.maxWidth,
        with(LocalDensity.current) { MIN_SPLIT_WIDTH.roundToPx() },
    )
    val adaptive = splitDirective(windowDirective, partitions)
    val canSplit = adaptive.maxHorizontalPartitions > 1
    var detailOpen by rememberSaveable { mutableStateOf(false) }
    val directive = if (hideEmptyDetail && !detailOpen) adaptive.copy(maxHorizontalPartitions = 1) else adaptive
    val navigator = rememberListDetailPaneScaffoldNavigator<String>(scaffoldDirective = directive)
    val scope = rememberCoroutineScope()
    val selected = navigator.currentDestination?.contentKey
    // Opening or closing a banner on Map / Banner Together changes the directive on purpose and then navigates, which
    // moves the panes with an animation; the layout sync below leaves those alone (see open and closeAll).
    val ownMove = remember { booleanArrayOf(false) }
    // Material 3 adaptive 1.1 moves the panes only when it navigates, not when the directive changes. Turning a phone
    // with a banner open (one pane → side by side, or back) kept the old layout: in landscape the banner stayed full
    // width without its back arrow, in portrait the list stayed squeezed beside it (v20, v21). Later versions of the
    // library sync it the same way.
    LaunchedEffect(navigator, directive) { if (!ownMove[0]) syncPaneLayout(navigator) }
    // The banner was closed (Back): Map and Banner Together give the list the whole width again.
    LaunchedEffect(selected) { if (selected == null) detailOpen = false }
    val value = navigator.scaffoldValue
    val listVisible = value[ListDetailPaneScaffoldRole.List] == PaneAdaptedValue.Expanded
    val twoPane = listVisible && value[ListDetailPaneScaffoldRole.Detail] == PaneAdaptedValue.Expanded
    // The divider: the list's share of the room next to the banner (0 = banner full screen, 1 = list full screen).
    // No anchors, so Material 3 never snaps it; this screen moves it (see DragHandle) and keeps the last real split.
    val context = LocalContext.current
    val store = remember(context) { SplitRatioStore(context) }
    var ratio by rememberSaveable(splitKey) { mutableFloatStateOf(store.load(splitKey)) }
    val split = rememberSaveable(splitKey) { mutableFloatStateOf(ratio) }
    val expansion = rememberPaneExpansionState()
    val setSplit: (Float) -> Unit = { s ->
        split.floatValue = s.coerceIn(0f, 1f)
        expansion.setFirstPaneProportion(split.floatValue)
    }
    val atDetailFull by remember(split) { derivedStateOf { split.floatValue == 0f } }
    val atListFull by remember(split) { derivedStateOf { split.floatValue == 1f } }
    val detailFull = twoPane && atDetailFull
    val listFull = twoPane && atListFull
    val animateSplit: (Float) -> Unit = { target ->
        scope.launch { animate(split.floatValue, target) { v, _ -> setSplit(v) } }
    }
    val restoreSplit: () -> Unit = { animateSplit(ratio) }
    val gapPx = with(LocalDensity.current) { adaptive.horizontalPartitionSpacerSize.roundToPx() }
    val panesWidthPx = paneScaffoldWidth(constraints.maxWidth, gapPx) - gapPx

    val open: (String) -> Unit = { id ->
        if (phoneOpensPage && !canSplit) openPage(id)
        else {
            val widens = hideEmptyDetail && !detailOpen && canSplit
            if (widens) ownMove[0] = true
            detailOpen = true
            // The list was given the whole width: make room for the banner again.
            if (listFull) restoreSplit()
            scope.launch {
                try {
                    // The scaffold lays out its panes when it navigates, not when the directive changes: wait until
                    // the two-pane directive is in place, or the banner would open over the whole width.
                    snapshotFlow { navigator.scaffoldDirective.maxHorizontalPartitions }.first { it == adaptive.maxHorizontalPartitions }
                    if (navigator.currentDestination?.contentKey != id) navigator.navigateTo(ListDetailPaneScaffoldRole.Detail, id)
                } finally {
                    if (widens) {
                        ownMove[0] = false
                        syncPaneLayout(navigator)
                    }
                }
            }
        }
    }
    // Side by side: close the banner (all banners opened from this list, one after the other, at once).
    val closeAll: () -> Unit = {
        scope.launch {
            val narrows = hideEmptyDetail
            try {
                if (narrows) {
                    // Single pane first, then navigate, so the list slides back over the whole width (see open).
                    ownMove[0] = true
                    detailOpen = false
                    snapshotFlow { navigator.scaffoldDirective.maxHorizontalPartitions }.first { it == 1 }
                }
                while (navigator.currentDestination?.contentKey != null && navigator.navigateBack(BackNavigationBehavior.PopLatest)) Unit
            } finally {
                if (narrows) {
                    ownMove[0] = false
                    syncPaneLayout(navigator)
                }
            }
        }
    }

    NavigableListDetailPaneScaffold(
        navigator = navigator,
        modifier = Modifier.atLeastPaneGapWide(adaptive.horizontalPartitionSpacerSize).layout { measurable, constraints ->
            // The panes start at the kept position. Done here, just before the panes are measured: Material 3 restores
            // the expansion state's own (empty) saved data after the first composition, which would undo it.
            if (expansion.isUnspecified()) expansion.setFirstPaneProportion(split.floatValue.coerceIn(0f, 1f))
            val placeable = measurable.measure(constraints)
            layout(placeable.width, placeable.height) { placeable.place(0, 0) }
        },
        // Side by side, the panes stay the same when a banner opens; going back by content (not by layout) makes
        // Back close the banner there instead of leaving the screen.
        defaultBackBehavior = BackNavigationBehavior.PopUntilContentChange,
        paneExpansionState = expansion,
        paneExpansionDragHandle = { _ ->
            DragHandle(
                onDrag = { delta -> setSplit(draggedSplit(split.floatValue, delta, panesWidthPx)) },
                onRelease = {
                    val released = releasedSplit(split.floatValue)
                    if (isSplitRatio(released)) {
                        ratio = released
                        store.save(splitKey, released)
                        setSplit(released)
                    } else animateSplit(released)
                },
            )
        },
        listPane = {
            AnimatedPane { list(open, selected) }
        },
        detailPane = {
            AnimatedPane {
                if (selected != null) {
                    detail(
                        selected,
                        showBannerBack(listVisible, detailFull),
                        {
                            when {
                                detailFull -> restoreSplit()
                                twoPane -> closeAll()
                                else -> scope.launch { navigator.navigateBack(BackNavigationBehavior.PopUntilContentChange) }
                            }
                        },
                    )
                } else {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        EmptyState(t("Pick a banner"), t("Its missions, route and passphrases show here."), icon = Icons.Outlined.Flag)
                    }
                }
            }
        },
    )
    // After the scaffold's own Back handling, so these go first. A pane dragged to full screen comes back to the split.
    BackHandler(enabled = detailFull || listFull) { restoreSplit() }
    // Side by side, Back closes the banner (all banners opened from this list, one after the other, at once)
    // instead of leaving the screen.
    BackHandler(enabled = twoPane && selected != null && !detailFull && !listFull) { closeAll() }
}

/**
 * The banner gets a back arrow whenever it has the screen to itself: one pane (a phone in portrait, or a window too
 * narrow to split), or the divider let go near the list's edge.
 */
internal fun showBannerBack(listVisible: Boolean, detailFull: Boolean): Boolean = !listVisible || detailFull

/** Lays the panes out the way [navigator] says they should be now (after the directive changed, e.g. on rotation). */
@OptIn(ExperimentalMaterial3AdaptiveApi::class)
private suspend fun <T> syncPaneLayout(navigator: ThreePaneScaffoldNavigator<T>) {
    val state = navigator.scaffoldState as? MutableThreePaneScaffoldState ?: return
    val wanted = navigator.scaffoldValue
    if (state.targetState != wanted) state.snapTo(wanted)
}

/**
 * The divider's handle: a pill in the middle of the gap, wider while you drag it. It moves the divider itself (rather
 * than Material 3's paneExpansionDraggable, which snaps to anchors when you let go), so it stays where the finger lifts.
 */
@Composable
private fun DragHandle(onDrag: (Float) -> Unit, onRelease: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val dragged by interaction.collectIsDraggedAsState()
    Box(
        Modifier.size(width = 48.dp, height = 96.dp).draggable(
            state = rememberDraggableState(onDrag),
            orientation = Orientation.Horizontal,
            interactionSource = interaction,
            // Follow the finger from the first pixel (no touch slop lost), so the divider ends exactly under it.
            startDragImmediately = true,
            onDragStopped = { onRelease() },
        ),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(width = if (dragged) 8.dp else 4.dp, height = 48.dp)
                .background(if (dragged) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outline, RoundedCornerShape(50)),
        )
    }
}

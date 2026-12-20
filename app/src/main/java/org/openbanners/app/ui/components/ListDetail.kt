package org.openbanners.app.ui.components

import androidx.activity.compose.BackHandler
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
import androidx.compose.material3.adaptive.layout.PaneAdaptedValue
import androidx.compose.material3.adaptive.layout.PaneExpansionAnchor
import androidx.compose.material3.adaptive.layout.PaneExpansionState
import androidx.compose.material3.adaptive.layout.PaneScaffoldDirective
import androidx.compose.material3.adaptive.layout.ThreePaneScaffoldScope
import androidx.compose.material3.adaptive.layout.calculatePaneScaffoldDirective
import androidx.compose.material3.adaptive.layout.defaultDragHandleSemantics
import androidx.compose.material3.adaptive.layout.rememberPaneExpansionState
import androidx.compose.material3.adaptive.navigation.BackNavigationBehavior
import androidx.compose.material3.adaptive.navigation.NavigableListDetailPaneScaffold
import androidx.compose.material3.adaptive.navigation.rememberListDetailPaneScaffoldNavigator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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

/** Where the divider between list and banner snaps to: banner full screen, the split, list full width. */
@OptIn(ExperimentalMaterial3AdaptiveApi::class)
private val DETAIL_FULL = PaneExpansionAnchor.Proportion(0f)
@OptIn(ExperimentalMaterial3AdaptiveApi::class)
private val SPLIT = PaneExpansionAnchor.Proportion(0.45f)
@OptIn(ExperimentalMaterial3AdaptiveApi::class)
private val LIST_FULL = PaneExpansionAnchor.Proportion(1f)
@OptIn(ExperimentalMaterial3AdaptiveApi::class)
private val ANCHORS = listOf(DETAIL_FULL, SPLIT, LIST_FULL)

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

/** [windowDirective] with [partitions] panes side by side (and a gap between them when there are two). */
@OptIn(ExperimentalMaterial3AdaptiveApi::class)
internal fun splitDirective(windowDirective: PaneScaffoldDirective, partitions: Int): PaneScaffoldDirective = when {
    partitions == windowDirective.maxHorizontalPartitions -> windowDirective
    partitions > 1 -> windowDirective.copy(
        maxHorizontalPartitions = partitions,
        horizontalPartitionSpacerSize = maxOf(windowDirective.horizontalPartitionSpacerSize, PANE_GAP),
    )
    else -> windowDirective.copy(maxHorizontalPartitions = partitions)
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
 * Unfolded Fold / tablet: list and detail side by side, with a divider you can drag: all the way left gives the
 * banner the whole screen, all the way right the list; Back (or the banner's back arrow) brings the split back.
 * The divider's position is kept per screen, also across rotation.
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
    list: @Composable (open: (String) -> Unit, selectedId: String?) -> Unit,
) {
    val window = currentWindowAdaptiveInfo()
    ListDetailSplit(
        windowDirective = calculatePaneScaffoldDirective(window),
        windowAllowsSplit = window.windowSizeClass.windowWidthSizeClass != WindowWidthSizeClass.COMPACT,
        hideEmptyDetail = hideEmptyDetail,
        phoneOpensPage = phoneOpensPage,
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
    // The banner was closed (Back): Map and Banner Together give the list the whole width again.
    LaunchedEffect(selected) { if (selected == null) detailOpen = false }
    val value = navigator.scaffoldValue
    val listVisible = value[ListDetailPaneScaffoldRole.List] == PaneAdaptedValue.Expanded
    val twoPane = listVisible && value[ListDetailPaneScaffoldRole.Detail] == PaneAdaptedValue.Expanded
    val expansion = rememberPaneExpansionState(keyProvider = value, anchors = ANCHORS, initialAnchoredIndex = 1)
    val detailFull = twoPane && expansion.currentAnchor == DETAIL_FULL
    val listFull = twoPane && expansion.currentAnchor == LIST_FULL
    val restoreSplit: () -> Unit = { scope.launch { expansion.animateTo(SPLIT) } }

    val open: (String) -> Unit = { id ->
        if (phoneOpensPage && !canSplit) openPage(id)
        else {
            detailOpen = true
            // The list was given the whole width: make room for the banner again.
            if (listFull) restoreSplit()
            scope.launch {
                // The scaffold lays out its panes when it navigates, not when the directive changes: wait until
                // the two-pane directive is in place, or the banner would open over the whole width.
                snapshotFlow { navigator.scaffoldDirective.maxHorizontalPartitions }.first { it == adaptive.maxHorizontalPartitions }
                if (navigator.currentDestination?.contentKey != id) navigator.navigateTo(ListDetailPaneScaffoldRole.Detail, id)
            }
        }
    }

    NavigableListDetailPaneScaffold(
        navigator = navigator,
        modifier = Modifier.atLeastPaneGapWide(adaptive.horizontalPartitionSpacerSize),
        // Side by side, the panes stay the same when a banner opens; going back by content (not by layout) makes
        // Back close the banner there instead of leaving the screen.
        defaultBackBehavior = BackNavigationBehavior.PopUntilContentChange,
        paneExpansionState = expansion,
        paneExpansionDragHandle = { state -> DragHandle(state) },
        listPane = {
            AnimatedPane { list(open, selected) }
        },
        detailPane = {
            AnimatedPane {
                if (selected != null) {
                    detail(
                        selected,
                        !listVisible || detailFull,
                        { if (detailFull) restoreSplit() else scope.launch { navigator.navigateBack(BackNavigationBehavior.PopUntilContentChange) } },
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
    BackHandler(enabled = twoPane && selected != null && !detailFull && !listFull) {
        scope.launch {
            if (hideEmptyDetail) {
                // Single pane first, then navigate, so the list gets the whole width back (see open).
                detailOpen = false
                snapshotFlow { navigator.scaffoldDirective.maxHorizontalPartitions }.first { it == 1 }
            }
            while (navigator.currentDestination?.contentKey != null && navigator.navigateBack(BackNavigationBehavior.PopLatest)) Unit
        }
    }
}

/** The divider's handle (Material 3 adaptive): a pill in the middle of the gap, wider while you drag it. */
@OptIn(ExperimentalMaterial3AdaptiveApi::class)
@Composable
private fun ThreePaneScaffoldScope.DragHandle(state: PaneExpansionState) {
    val interaction = remember { MutableInteractionSource() }
    val dragged by interaction.collectIsDraggedAsState()
    Box(
        Modifier.paneExpansionDraggable(state, 48.dp, interaction, state.defaultDragHandleSemantics()),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(width = if (dragged) 8.dp else 4.dp, height = 48.dp)
                .background(if (dragged) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outline, RoundedCornerShape(50)),
        )
    }
}

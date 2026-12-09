package org.openbanners.app.ui.components

import org.openbanners.app.i18n.t
import org.openbanners.app.i18n.tn
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.layout.AnimatedPane
import androidx.compose.material3.adaptive.layout.ListDetailPaneScaffoldRole
import androidx.compose.material3.adaptive.layout.PaneAdaptedValue
import androidx.compose.material3.adaptive.navigation.NavigableListDetailPaneScaffold
import androidx.compose.material3.adaptive.navigation.rememberListDetailPaneScaffoldNavigator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import kotlinx.coroutines.launch
import org.openbanners.app.ui.detail.BannerDetailScreen
import org.openbanners.app.ui.AppNav

/**
 * List + banner detail. Phone: the detail slides over the list (predictive back pops it).
 * Unfolded Fold / tablet: list and detail side by side.
 */
@OptIn(ExperimentalMaterial3AdaptiveApi::class)
@Composable
fun BannerListDetail(
    nav: AppNav,
    list: @Composable (open: (String) -> Unit, selectedId: String?) -> Unit,
) {
    val navigator = rememberListDetailPaneScaffoldNavigator<String>()
    val scope = rememberCoroutineScope()
    val selected = navigator.currentDestination?.contentKey
    val listVisible = navigator.scaffoldValue[ListDetailPaneScaffoldRole.List] == PaneAdaptedValue.Expanded
    NavigableListDetailPaneScaffold(
        navigator = navigator,
        listPane = {
            AnimatedPane {
                list({ id -> scope.launch { navigator.navigateTo(ListDetailPaneScaffoldRole.Detail, id) } }, selected)
            }
        },
        detailPane = {
            AnimatedPane {
                if (selected != null) {
                    BannerDetailScreen(
                        bannerId = selected,
                        nav = nav,
                        showBack = !listVisible,
                        onBack = { scope.launch { navigator.navigateBack() } },
                    )
                } else {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        EmptyState(t("Pick a banner"), t("Its missions, route and passphrases show here."), icon = Icons.Outlined.Flag)
                    }
                }
            }
        },
    )
}

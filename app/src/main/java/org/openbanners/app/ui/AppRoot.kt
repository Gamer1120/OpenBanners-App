package org.openbanners.app.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.Bookmarks
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import kotlinx.coroutines.flow.Flow
import org.openbanners.app.container
import org.openbanners.app.data.AppLink
import org.openbanners.app.ui.detail.BannerDetailScreen
import org.openbanners.app.ui.explore.ExploreScreen
import org.openbanners.app.ui.explore.PlaceScreen
import org.openbanners.app.ui.lists.ListsScreen
import org.openbanners.app.ui.map.MapScreen
import org.openbanners.app.ui.profile.ProfileScreen
import org.openbanners.app.ui.search.SearchScreen

enum class Tab(val route: String, val label: String, val icon: ImageVector, val selectedIcon: ImageVector) {
    EXPLORE("explore", "Explore", Icons.Outlined.Explore, Icons.Filled.Explore),
    MAP("map", "Map", Icons.Outlined.Map, Icons.Filled.Map),
    SEARCH("search", "Search", Icons.Outlined.Search, Icons.Filled.Search),
    LISTS("lists", "Lists", Icons.Outlined.Bookmarks, Icons.Filled.Bookmarks),
    PROFILE("profile", "You", Icons.Outlined.AccountCircle, Icons.Filled.AccountCircle),
}

/** Navigation actions the screens use. */
class AppNav(private val controller: NavHostController, private val context: Context) {
    fun openBanner(id: String) = controller.navigate("banner/" + Uri.encode(id))
    fun openPlace(id: String) = controller.navigate("place/" + Uri.encode(id))
    fun openRoute(id: String) = controller.navigate("route/" + Uri.encode(id))
    /** Walk mode; [fromMission] (1-based): the big button starts on that mission. */
    fun openWalk(id: String, fromMission: Int? = null) =
        controller.navigate("walk/" + Uri.encode(id) + (if (fromMission != null) "?from=" + fromMission else ""))
    /** BannerGuider; [withLocation]: the map follows you. */
    fun openGuider(id: String, withLocation: Boolean = false, mission: Int? = null) =
        controller.navigate("guider/" + Uri.encode(id) + "?location=" + withLocation + (if (mission != null) "&mission=" + mission else ""))
    fun openLink(link: AppLink) = when (link) {
        is AppLink.Banner -> openBanner(link.id)
        is AppLink.Walk -> openWalk(link.id, link.from)
        is AppLink.Guider -> openGuider(link.id, link.withLocation, link.currentMission)
    }
    fun openTab(tab: Tab) = controller.navigate(tab.route) {
        popUpTo(controller.graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
    fun back() = controller.popBackStack()

    fun signIn() {
        val uri = context.container.auth.buildAuthorizationUri()
        openCustomTab(uri)
    }

    fun openCustomTab(uri: Uri) {
        try {
            CustomTabsIntent.Builder().setShowTitle(true).build().launchUrl(context, uri)
        } catch (e: ActivityNotFoundException) {
            openExternal(uri.toString())
        }
    }

    fun openExternal(url: String, fallback: String? = null) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: ActivityNotFoundException) {
            if (fallback != null) openExternal(fallback) else Toast.makeText(context, "No app can open this link.", Toast.LENGTH_SHORT).show()
        }
    }

    fun share(title: String, url: String) {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, url).putExtra(Intent.EXTRA_SUBJECT, title)
        context.startActivity(Intent.createChooser(send, title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

@Composable
fun AppRoot(deepLinks: Flow<AppLink>) {
    val controller = rememberNavController()
    val context = LocalContext.current
    val nav = remember(controller) { AppNav(controller, context) }
    val entry by controller.currentBackStackEntryAsState()
    val route = entry?.destination?.route

    LaunchedEffect(deepLinks) {
        deepLinks.collect { link -> nav.openLink(link) }
    }

    val currentTab = Tab.entries.firstOrNull { it.route == route }
        ?: if (route?.startsWith("place") == true) Tab.EXPLORE else null

    NavigationSuiteScaffold(
        navigationSuiteItems = {
            Tab.entries.forEach { tab ->
                val selected = tab == currentTab
                item(
                    selected = selected,
                    onClick = { nav.openTab(tab) },
                    icon = { Icon(if (selected) tab.selectedIcon else tab.icon, contentDescription = null) },
                    label = { Text(tab.label) },
                )
            }
        },
    ) {
        NavHost(
            navController = controller,
            startDestination = Tab.EXPLORE.route,
            enterTransition = { fadeIn() + slideInHorizontally { it / 10 } },
            exitTransition = { fadeOut() },
            popEnterTransition = { fadeIn() },
            popExitTransition = { fadeOut() + slideOutHorizontally { it / 10 } },
        ) {
            composable(Tab.EXPLORE.route) { ExploreScreen(nav) }
            composable(Tab.MAP.route) { MapScreen(nav) }
            composable(Tab.SEARCH.route) { SearchScreen(nav) }
            composable(Tab.LISTS.route) { ListsScreen(nav) }
            composable(Tab.PROFILE.route) { ProfileScreen(nav) }
            composable("banner/{id}", arguments = listOf(navArgument("id") { type = NavType.StringType })) { e ->
                val id = e.arguments?.getString("id").orEmpty()
                BannerDetailScreen(bannerId = id, nav = nav, showBack = true, onBack = { nav.back() })
            }
            composable("route/{id}", arguments = listOf(navArgument("id") { type = NavType.StringType })) { e ->
                org.openbanners.app.ui.detail.RouteScreen(bannerId = e.arguments?.getString("id").orEmpty(), nav = nav)
            }
            composable(
                "walk/{id}?from={from}",
                arguments = listOf(navArgument("id") { type = NavType.StringType }, navArgument("from") { type = NavType.StringType; nullable = true; defaultValue = null }),
            ) { e ->
                org.openbanners.app.ui.walk.WalkModeScreen(
                    bannerId = e.arguments?.getString("id").orEmpty(),
                    fromMission = org.openbanners.app.walk.WalkMode.parseFromMission(e.arguments?.getString("from")),
                    nav = nav,
                )
            }
            composable(
                "guider/{id}?location={location}&mission={mission}",
                arguments = listOf(
                    navArgument("id") { type = NavType.StringType },
                    navArgument("location") { type = NavType.BoolType; defaultValue = false },
                    navArgument("mission") { type = NavType.StringType; nullable = true; defaultValue = null },
                ),
            ) { e ->
                org.openbanners.app.ui.guider.BannerGuiderScreen(
                    bannerId = e.arguments?.getString("id").orEmpty(),
                    withLocation = e.arguments?.getBoolean("location") ?: false,
                    linkMission = e.arguments?.getString("mission")?.toIntOrNull(),
                    nav = nav,
                )
            }
            composable("place/{id}", arguments = listOf(navArgument("id") { type = NavType.StringType })) { e ->
                PlaceScreen(placeId = e.arguments?.getString("id").orEmpty(), nav = nav)
            }
        }
    }
}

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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.only
import androidx.compose.material3.DrawerDefaults
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarDefaults
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailDefaults
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Surface
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffoldDefaults
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffoldLayout
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteType
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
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
import org.openbanners.app.Browsers
import org.openbanners.app.data.OwnSiteLinks
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow
import org.openbanners.app.data.BannerLinks
import org.openbanners.app.data.MapBbox
import org.openbanners.app.planner.PlanScreen
import org.openbanners.app.planner.PlannerStartScreen
import org.openbanners.app.container
import org.openbanners.app.ui.detail.BannerDetailScreen
import org.openbanners.app.ui.explore.ExploreScreen
import org.openbanners.app.ui.explore.PlaceScreen
import org.openbanners.app.ui.lists.ListsScreen
import org.openbanners.app.ui.map.MapScreen
import org.openbanners.app.ui.profile.ProfileScreen
import org.openbanners.app.ui.search.SearchScreen
import org.openbanners.app.i18n.t
import org.openbanners.app.i18n.tk
import org.openbanners.app.ui.together.togetherRoutes

enum class Tab(val route: String, val label: String, val icon: ImageVector, val selectedIcon: ImageVector) {
    EXPLORE("explore", tk("Banners"), Icons.Outlined.Explore, Icons.Filled.Explore),
    MAP("map", tk("Map"), Icons.Outlined.Map, Icons.Filled.Map),
    SEARCH("search", tk("Search"), Icons.Outlined.Search, Icons.Filled.Search),
    LISTS("lists", tk("Lists"), Icons.Outlined.Bookmarks, Icons.Filled.Bookmarks),
    PROFILE("profile", tk("You"), Icons.Outlined.AccountCircle, Icons.Filled.AccountCircle),
}

/** True where the navigation rail is shown (unfolded foldables, tablets) instead of the bottom bar. */
val LocalNavigationRail = compositionLocalOf { false }

/** Navigation actions the screens use. */
class AppNav(private val controller: NavHostController, private val context: Context) {
    fun openBanner(id: String) = controller.navigate("banner/" + Uri.encode(id))
    fun openPlace(id: String) = controller.navigate("place/" + Uri.encode(id))
    fun openRoute(id: String) = controller.navigate("route/" + Uri.encode(id))
    fun openAgent(name: String) = controller.navigate("agent/" + Uri.encode(name))
    /** Walk mode; [fromMission] (1-based): the big button starts on that mission. */
    fun openWalk(id: String, fromMission: Int? = null) =
        controller.navigate("walk/" + Uri.encode(id) + (if (fromMission != null) "?from=" + fromMission else ""))
    /** BannerGuider; [withLocation]: the map follows you. */
    fun openGuider(id: String, withLocation: Boolean = false, mission: Int? = null) =
        controller.navigate("guider/" + Uri.encode(id) + "?location=" + withLocation + (if (mission != null) "&mission=" + mission else ""))
    fun openPlanner() = controller.navigate("planner") { launchSingleTop = true }
    fun openPlan(id: String) = controller.navigate("planner/" + Uri.encode(id))
    /** After deleting a plan: back to the planner start (the website's navigate("/planner", { replace: true })). */
    fun closePlan() {
        if (!controller.popBackStack("planner", inclusive = false)) {
            controller.popBackStack()
            openPlanner()
        }
    }
    /** An app route; one the app doesn't have (yet) opens the same path on openbanners.org. */
    fun open(route: String) {
        try { controller.navigate(route) } catch (e: IllegalArgumentException) { openCustomTab(Uri.parse("https://openbanners.org/" + route)) }
    }
    /** Banner Rerouter; with [bannerId], that banner becomes the portal pool. */
    fun openRerouter(bannerId: String? = null) = controller.navigate(if (bannerId == null) "rerouter" else "rerouter?banner=" + Uri.encode(bannerId))
    /** The tab whose stack is showing: the last tab screen in the back stack (a banner opened from the map → Map). */
    fun activeTab(): Tab? {
        val routes = controller.currentBackStack.value.mapNotNull { it.destination.route }
        return routes.asReversed().firstNotNullOfOrNull { r -> Tab.entries.firstOrNull { it.route == r } }
    }

    private val searchFocus = MutableStateFlow(0)
    /**
     * Goes up each time you tap the Search tab in the bar or rail; Search then focuses its field and opens the
     * keyboard once per tap. 0: no tap yet (also after the app was restarted), so coming back never opens it.
     */
    val searchFocusRequest: StateFlow<Int> get() = searchFocus

    /** [userTap]: tapped in the bar or rail (Search then opens the keyboard), not a link. */
    fun openTab(tab: Tab, userTap: Boolean = false) {
        if (userTap && tab == Tab.SEARCH) searchFocus.value++
        // The tab you're in: back to its first screen. (Saving and restoring its own stack brought the same page back.)
        if (activeTab() == tab) { controller.popBackStack(tab.route, inclusive = false); return }
        controller.navigate(tab.route) {
            popUpTo(controller.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }
    fun back() = controller.popBackStack()

    /**
     * The top bar's back arrow: back when there is in-app history, otherwise up to [parent] (a route such as the
     * parent place), or home (website: navigate(-1), else the parent place or /).
     */
    fun up(parent: String? = null) {
        if (controller.previousBackStackEntry != null) { controller.popBackStack(); return }
        if (parent != null) navigate(parent, popCurrent = true) else openTab(Tab.EXPLORE)
    }

    /** The map fitted to [bbox] ("west,south,east,north", as in openbanners.org/map?bbox=…). */
    fun openMap(bbox: String) = controller.navigate("map?bbox=" + Uri.encode(bbox))

    /** The place page's Map button: the map fitted to the place's area. */
    fun openMap(place: org.openbanners.app.data.Place) { MapBbox.of(place)?.let { openMap(it) } }

    /** Any route (feature packages add their own, e.g. ui/together). popCurrent replaces the current screen. */
    fun navigate(route: String, popCurrent: Boolean = false) = controller.navigate(route) {
        if (popCurrent) controller.currentDestination?.id?.let { popUpTo(it) { inclusive = true } }
    }

    fun signIn() {
        val uri = context.container.auth.buildAuthorizationUri()
        openCustomTab(uri)
    }

    fun openCustomTab(uri: Uri) {
        // openbanners.org / bannergress.com pages: a plain Custom Tab resolves to this app's own link filters and
        // reopens the app, so pin the browser (no browser at all: Browsers.open shows the message).
        val ownSite = OwnSiteLinks.isOwnSite(uri.toString())
        val browser = if (ownSite) Browsers.anyBrowser(context) else null
        if (ownSite && browser == null) { Browsers.open(context, uri); return }
        try {
            val tab = CustomTabsIntent.Builder().setShowTitle(true).build()
            if (browser != null) tab.intent.setPackage(browser)
            tab.launchUrl(context, uri)
        } catch (e: ActivityNotFoundException) {
            openExternal(uri.toString())
        }
    }

    fun openExternal(url: String, fallback: String? = null) {
        // Never back into this app: openbanners.org / bannergress.com pages go to the browser.
        if (OwnSiteLinks.isOwnSite(url)) { Browsers.open(context, Uri.parse(url)); return }
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: ActivityNotFoundException) {
            if (fallback != null) openExternal(fallback) else Toast.makeText(context, t("No app can open this link."), Toast.LENGTH_SHORT).show()
        }
    }

    fun openDirections(lat: Double, lng: Double) =
        openExternal(BannerLinks.walkingDirections(lat, lng), fallback = BannerLinks.webDirections(lat, lng))

    fun share(title: String, url: String) {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, url).putExtra(Intent.EXTRA_SUBJECT, title)
        context.startActivity(Intent.createChooser(send, title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

/** Sent through the deep-link channel for https://openbanners.org/rerouter (the channel otherwise carries banner ids). */

@Composable
fun AppRoot(deepLinks: Flow<String>) {
    val controller = rememberNavController()
    val context = LocalContext.current
    val nav = remember(controller) { AppNav(controller, context) }
    val entry by controller.currentBackStackEntryAsState()
    val route = entry?.destination?.route

    LaunchedEffect(deepLinks) {
        // App routes from openbanners.org links (data/AppLinks.kt); tabs switch, everything else opens on top.
        deepLinks.collect { target ->
            val tab = Tab.entries.firstOrNull { it.route == target }
            if (tab != null) nav.openTab(tab) else runCatching { controller.navigate(target) }
        }
    }

    val currentTab = Tab.entries.firstOrNull { it.route == route }
        ?: when {
            route?.startsWith("place") == true || route?.startsWith("agent") == true -> Tab.EXPLORE
            route?.startsWith("map?") == true -> Tab.MAP
            route?.startsWith("search") == true -> Tab.SEARCH
            route?.startsWith("together") == true -> Tab.LISTS
            route in setOf("settings", "translate", "privacy") || route?.startsWith("overlay-connect") == true || route?.startsWith("planner") == true -> Tab.PROFILE
            // Banner pages and the like: the tab they were opened from.
            else -> entry?.let { nav.activeTab() }
        }

    AppNavigationScaffold(currentTab, onTab = { nav.openTab(it, userTap = true) }) {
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
            composable("map?bbox={bbox}", arguments = listOf(navArgument("bbox") { type = NavType.StringType; nullable = true })) { e ->
                MapScreen(nav, bbox = e.arguments?.getString("bbox"))
            }
            composable(Tab.SEARCH.route) { SearchScreen(nav) }
            composable("search?q={q}", arguments = listOf(navArgument("q") { type = NavType.StringType; nullable = true })) { e -> SearchScreen(nav, initialQuery = e.arguments?.getString("q")) }
            composable(Tab.LISTS.route) { ListsScreen(nav) }
            composable(Tab.PROFILE.route) { ProfileScreen(nav) }
            composable("banner/{id}?markDone={markDone}", arguments = listOf(navArgument("id") { type = NavType.StringType }, navArgument("markDone") { type = NavType.StringType; nullable = true })) { e ->
                val id = e.arguments?.getString("id").orEmpty()
                BannerDetailScreen(bannerId = id, nav = nav, showBack = true, onBack = { nav.up() }, markDone = e.arguments?.getString("markDone") == "1")
            }
            composable("agent/{name}", arguments = listOf(navArgument("name") { type = NavType.StringType })) { e ->
                org.openbanners.app.ui.explore.AgentScreen(agent = e.arguments?.getString("name").orEmpty(), nav = nav)
            }
            composable("settings") { org.openbanners.app.ui.profile.SettingsScreen(nav) }
            composable("translate") { org.openbanners.app.ui.profile.TranslationEditorScreen(nav) }
            composable("privacy") { org.openbanners.app.ui.profile.PrivacyScreen(nav) }
            composable("overlay-connect?action={action}&challenge={challenge}&state={state}", arguments = listOf(
                navArgument("action") { type = NavType.StringType; nullable = true },
                navArgument("challenge") { type = NavType.StringType; nullable = true },
                navArgument("state") { type = NavType.StringType; nullable = true },
            )) { e -> org.openbanners.app.ui.profile.OverlayConnectScreen(nav, e.arguments?.getString("action"), e.arguments?.getString("challenge"), e.arguments?.getString("state")) }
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
            composable("planner") { org.openbanners.app.planner.PlannerStartScreen(nav) }
            composable("planner/{planId}", arguments = listOf(navArgument("planId") { type = NavType.StringType })) { e ->
                org.openbanners.app.planner.PlanScreen(planId = e.arguments?.getString("planId").orEmpty(), nav = nav)
            }
            composable(
                "rerouter?banner={banner}",
                arguments = listOf(navArgument("banner") { type = NavType.StringType; nullable = true; defaultValue = null }),
            ) { e ->
                org.openbanners.app.ui.rerouter.RerouterScreen(nav, bannerId = e.arguments?.getString("banner"))
            }
            composable("place/{id}", arguments = listOf(navArgument("id") { type = NavType.StringType })) { e ->
                PlaceScreen(placeId = e.arguments?.getString("id").orEmpty(), nav = nav)
            }
            togetherRoutes(nav)
        }
    }
}

/**
 * NavigationSuiteScaffold (bottom bar on phones, rail on foldables and tablets), with the rail's items centred
 * vertically as Material 3 recommends for large screens. NavigationSuiteScaffold 1.3 always puts them at the top.
 */
@Composable
private fun AppNavigationScaffold(currentTab: Tab?, onTab: (Tab) -> Unit, content: @Composable () -> Unit) {
    val layoutType = NavigationSuiteScaffoldDefaults.calculateFromAdaptiveInfo(currentWindowAdaptiveInfo())
    @Composable fun TabIcon(tab: Tab) = Icon(if (tab == currentTab) tab.selectedIcon else tab.icon, contentDescription = null)
    Surface(color = NavigationSuiteScaffoldDefaults.containerColor, contentColor = NavigationSuiteScaffoldDefaults.contentColor) {
        NavigationSuiteScaffoldLayout(
            layoutType = layoutType,
            navigationSuite = {
                if (layoutType == NavigationSuiteType.NavigationBar) {
                    NavigationBar(Modifier.testTag("nav:tabs")) {
                        Tab.entries.forEach { tab ->
                            NavigationBarItem(selected = tab == currentTab, onClick = { onTab(tab) }, icon = { TabIcon(tab) }, label = { Text(t(tab.label)) })
                        }
                    }
                } else {
                    NavigationRail(Modifier.testTag("nav:tabs")) {
                        Spacer(Modifier.weight(1f))
                        Tab.entries.forEach { tab ->
                            NavigationRailItem(selected = tab == currentTab, onClick = { onTab(tab) }, icon = { TabIcon(tab) }, label = { Text(t(tab.label)) })
                        }
                        Spacer(Modifier.weight(1f))
                    }
                }
            },
        ) {
            // Like NavigationSuiteScaffold: the screens don't pad for the side the bar or rail already covers.
            val covered = when (layoutType) {
                NavigationSuiteType.NavigationBar -> NavigationBarDefaults.windowInsets.only(WindowInsetsSides.Bottom)
                NavigationSuiteType.NavigationRail -> NavigationRailDefaults.windowInsets.only(WindowInsetsSides.Start)
                NavigationSuiteType.NavigationDrawer -> DrawerDefaults.windowInsets.only(WindowInsetsSides.Start)
                else -> WindowInsets(0, 0, 0, 0)
            }
            CompositionLocalProvider(LocalNavigationRail provides (layoutType != NavigationSuiteType.NavigationBar)) {
                Box(Modifier.consumeWindowInsets(covered)) { content() }
            }
        }
    }
}

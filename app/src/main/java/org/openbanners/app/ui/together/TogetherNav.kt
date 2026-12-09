package org.openbanners.app.ui.together

import android.net.Uri
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import org.openbanners.app.together.TogetherLink
import org.openbanners.app.ui.AppNav

/** Banner Together routes (under Lists, like the website's /lists/together). */
object TogetherRoutes {
    const val LAUNCHER = "together"
    const val PLACE = "together/place/{placeId}?hash={hash}"
    const val ROOM = "together/live/{placeId}/{roomId}?hash={hash}"

    fun place(placeId: String, hash: String? = null) = "together/place/" + Uri.encode(placeId) + (hash?.let { "?hash=" + Uri.encode(it) } ?: "")
    fun room(placeId: String, roomId: String, hash: String? = null) =
        "together/live/" + Uri.encode(placeId) + "/" + Uri.encode(roomId) + (hash?.let { "?hash=" + Uri.encode(it) } ?: "")

    fun route(link: TogetherLink): String = when {
        link.placeId == null -> LAUNCHER
        link.roomId == null -> place(link.placeId, link.hash)
        else -> room(link.placeId, link.roomId, link.hash)
    }
}

fun AppNav.openTogether() = navigate(TogetherRoutes.LAUNCHER)
fun AppNav.openTogetherPlace(placeId: String) = navigate(TogetherRoutes.place(placeId))
fun AppNav.openTogetherRoom(placeId: String, roomId: String, replace: Boolean = false) =
    navigate(TogetherRoutes.room(placeId, roomId), popCurrent = replace)
fun AppNav.openTogetherLink(link: TogetherLink) = navigate(TogetherRoutes.route(link))

fun NavGraphBuilder.togetherRoutes(nav: AppNav) {
    composable(TogetherRoutes.LAUNCHER) { TogetherLauncherScreen(nav) }
    composable(
        TogetherRoutes.PLACE,
        arguments = listOf(
            navArgument("placeId") { type = NavType.StringType },
            navArgument("hash") { type = NavType.StringType; nullable = true; defaultValue = null },
        ),
    ) { e ->
        val placeId = e.arguments?.getString("placeId").orEmpty()
        val hash = e.arguments?.getString("hash")
        if (hash != null && hash.startsWith(org.openbanners.app.together.SnapshotInvites.HASH_PREFIX)) {
            SnapshotInviteScreen(placeId, hash, nav)
        } else {
            LiveRoomScreen(placeId, null, null, nav)
        }
    }
    composable(
        TogetherRoutes.ROOM,
        arguments = listOf(
            navArgument("placeId") { type = NavType.StringType },
            navArgument("roomId") { type = NavType.StringType },
            navArgument("hash") { type = NavType.StringType; nullable = true; defaultValue = null },
        ),
    ) { e ->
        LiveRoomScreen(e.arguments?.getString("placeId").orEmpty(), e.arguments?.getString("roomId").orEmpty(), e.arguments?.getString("hash"), nav)
    }
}

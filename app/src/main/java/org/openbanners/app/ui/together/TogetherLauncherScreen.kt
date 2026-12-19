package org.openbanners.app.ui.together

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.LocationCity
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import org.openbanners.app.container
import org.openbanners.app.data.Place
import org.openbanners.app.i18n.t
import org.openbanners.app.i18n.tn
import org.openbanners.app.together.LiveAccess
import org.openbanners.app.ui.AppNav
import org.openbanners.app.ui.explore.flag
import org.openbanners.app.ui.components.DeviceLocation
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.openbanners.app.data.BannerQuery
import org.openbanners.app.data.BannerSort
import java.text.NumberFormat

/** Lists → Banner Together: pick the place to compare To do / Done / Hidden in (website BannerTogetherLauncher). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TogetherLauncherScreen(nav: AppNav) {
    val context = LocalContext.current
    val c = context.container
    val services = remember { TogetherServices.get(context) }
    var query by rememberSaveable { mutableStateOf("") }
    var places by remember { mutableStateOf<List<Place>>(emptyList()) }
    var status by remember { mutableStateOf("idle") }
    var rooms by remember { mutableStateOf<List<LiveAccess>>(emptyList()) }
    var roomPlaces by remember { mutableStateOf<Map<String, Place>>(emptyMap()) }
    val trimmed = query.trim()
    // Same places as the Banners start page: country, province, city (website BannerTogetherLauncher yourPlaces);
    // the city you browsed last until those are known.
    val chain by c.yourPlaces.chain.collectAsStateWithLifecycle()
    val lastCity by c.settings.city.collectAsStateWithLifecycle()
    val yourPlaces = chain.let { p ->
        if (p?.city != null || p?.country != null) listOf(p.country, p.region, p.city) else listOf(lastCity)
    }.filterNotNull().distinctBy { it.id }

    LaunchedEffect(Unit) {
        // Normally loaded by the Banners tab already; this covers opening Lists first.
        val here = c.settings.lastLocation
            ?: (if (DeviceLocation.granted(context)) DeviceLocation.current(context)?.also { c.settings.lastLocation = it } else null)
        c.yourPlaces.load(here) { at ->
            c.bannergress.banners(BannerQuery(near = at, sort = BannerSort.CLOSEST, limit = 5)).map { it.startPlaceId }
        }
    }
    LaunchedEffect(Unit) {
        rooms = services.access.activeRooms()
        roomPlaces = rooms.map { it.placeId }.distinct().mapNotNull { id -> runCatching { c.places.place(id) }.getOrNull()?.let { id to it } }.toMap()
    }
    LaunchedEffect(trimmed) {
        if (trimmed.length < 2) {
            places = emptyList(); status = "idle"; return@LaunchedEffect
        }
        delay(300)
        status = "loading"
        try {
            // Website searchPlaces(): ranked, the best 12.
            places = c.places.search(trimmed, org.openbanners.app.data.PlaceRanking.country(c.settings.city.value)).take(12)
            status = "done"
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            places = emptyList(); status = "error"
        }
    }

    Scaffold(topBar = { TogetherTopBar(nav, null, t("Lists")) }) { padding ->
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding() + 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Card(shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.Top) {
                        Icon(Icons.Outlined.Groups, null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(t("Banner Together"), style = MaterialTheme.typography.titleMedium)
                            Text(
                                t("Plan a banner day with friends. Start a live room for a place, share the invite link and compare everyone’s To do, Done and Hidden lists. Your lists stay private until you join."),
                                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
            if (rooms.isNotEmpty()) {
                item { Text(t("Your live rooms"), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 4.dp)) }
                items(rooms, key = { "room-" + it.roomId }) { room ->
                    val place = roomPlaces[room.placeId]
                    ListItem(
                        headlineContent = { Text(place?.name ?: room.placeId) },
                        supportingContent = { Text(t("Live peer room") + " · " + t("Expires {date}", "date" to formatDateTime(room.expiresAt))) },
                        leadingContent = { Icon(Icons.Outlined.Security, null, tint = MaterialTheme.colorScheme.primary) },
                        trailingContent = { Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null) },
                        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable { nav.openTogetherRoom(room.placeId, room.roomId) },
                    )
                }
            }
            if (yourPlaces.isNotEmpty()) {
                item { Text(t("Your places"), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 4.dp)) }
                items(yourPlaces, key = { "yours-" + it.id }) { place -> PlaceRow(place) { nav.openTogetherPlace(place.id) } }
            }
            item {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    leadingIcon = { Icon(Icons.Outlined.Search, null) },
                    placeholder = { Text(t("Search a city or region")) },
                    label = { Text(t("Place for Banner Together")) },
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                )
            }
            when {
                status == "loading" -> item { Text(t("Searching…"), style = MaterialTheme.typography.bodySmall) }
                status == "error" -> item { Text(t("Places are unavailable right now."), style = MaterialTheme.typography.bodySmall) }
                status == "done" && places.isEmpty() -> item { Text(t("No places match “{query}”.", "query" to trimmed), style = MaterialTheme.typography.bodySmall) }
            }
            items(places, key = { "place-" + it.id }) { place -> PlaceRow(place) { nav.openTogetherPlace(place.id) } }
            item {
                Text(t("Got an invite link? Just open it, it brings you to the room."), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
            }
        }
    }
}

@Composable
private fun PlaceRow(place: Place, onClick: () -> Unit) {
    // Banner Together loads every banner of the place, at most TogetherData.MAX_BANNERS (100,000, like the website;
    // 2026-12-19 raised from 10,000 so the United States, Japan and Germany work). Bigger places would only fail later.
    val tooBig = place.numberOfBanners > org.openbanners.app.together.TogetherData.MAX_BANNERS
    ListItem(
        headlineContent = { Text(place.longName ?: place.name) },
        supportingContent = {
            val count = place.numberOfBanners
            Column {
                Text(listOfNotNull(place.formattedAddress, if (count > 0) tn("{count} banner", "{count} banners", count, "count" to NumberFormat.getIntegerInstance().format(count)) else null).joinToString(" · "))
                if (tooBig) Text(t("Too many banners for Banner Together. Pick a province or city."), color = MaterialTheme.colorScheme.error)
            }
        },
        leadingContent = {
            val countryFlag = if (place.type == "country") flag(place.shortName) else ""
            if (countryFlag.isNotEmpty()) Text(countryFlag, style = MaterialTheme.typography.titleLarge)
            else Icon(if (place.type == "locality") Icons.Outlined.LocationCity else Icons.Outlined.Place, null)
        },
        trailingContent = { if (!tooBig) Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null) },
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable(enabled = !tooBig, onClick = onClick),
    )
}

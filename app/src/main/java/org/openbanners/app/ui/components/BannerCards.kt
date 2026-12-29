package org.openbanners.app.ui.components

import org.openbanners.app.i18n.t
import org.openbanners.app.i18n.tn
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.Route
import androidx.compose.material.icons.automirrored.outlined.DirectionsWalk
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import org.openbanners.app.data.BannerLinks
import org.openbanners.app.data.BannerSummary
import org.openbanners.app.data.Format
import org.openbanners.app.data.ListType

/** Bannergress pictures are columns x rows of 100 px tiles; keep the real shape, capped for tall banners. */
fun bannerAspect(width: Int?, missions: Int): Float {
    val cols = (width ?: 6).coerceAtLeast(1)
    val rows = ((missions + cols - 1) / cols).coerceAtLeast(1)
    return (cols.toFloat() / rows).coerceIn(0.6f, 6f)
}

/** Box aspect a wall tile never goes below; taller banners pan (website: BannerWall MIN_TILE_ASPECT). */
const val MIN_TILE_ASPECT = 0.8f

/** The banner's real columns / rows shape, uncapped. */
private fun rawBannerAspect(width: Int?, missions: Int): Float {
    val cols = (width ?: 6).coerceAtLeast(1)
    val rows = ((missions + cols - 1) / cols).coerceAtLeast(1)
    return cols.toFloat() / rows
}

/**
 * [maxRowsShown]: small thumbnails, cropped to the top rows.
 * [minAspect]: the whole banner at its own shape, but in a box no narrower than [minAspect];
 * a taller banner pans down and back up like the website (BannerImage: 5 s down, 1 s pause,
 * 1 s up, 1 s pause; down and up 2x / 4x slower above 250 / 500 missions).
 */
@Composable
fun BannerPicture(banner: BannerSummary, modifier: Modifier = Modifier, maxRowsShown: Int? = null, minAspect: Float? = null) {
    if (minAspect != null) {
        PanningBannerPicture(banner, minAspect, modifier)
        return
    }
    val aspect = bannerAspect(banner.width, banner.numberOfMissions)
    val shown = if (maxRowsShown != null) aspect.coerceAtLeast((banner.width ?: 6).toFloat() / maxRowsShown) else aspect
    Box(
        modifier
            .fillMaxWidth()
            .aspectRatio(shown)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
    ) {
        AsyncImage(
            model = BannerLinks.pictureUrl(banner.picture),
            contentDescription = null,
            contentScale = if (maxRowsShown != null) ContentScale.Crop else ContentScale.Fit,
            alignment = Alignment.TopCenter,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

@Composable
private fun PanningBannerPicture(banner: BannerSummary, minAspect: Float, modifier: Modifier) {
    val bannerShape = rawBannerAspect(banner.width, banner.numberOfMissions)
    // Barely-too-tall banners keep their own shape instead of panning a few pixels.
    val boxAspect = if (bannerShape < minAspect * 0.97f) minAspect else bannerShape
    // The picture's real shape once loaded (it can be a little off the columns x rows guess), like the website's measurePan.
    var loadedAspect by remember(banner.picture) { mutableStateOf<Float?>(null) }
    val aspect = loadedAspect ?: bannerShape
    val panFraction = (1f - aspect / boxAspect).let { if (it < 0.03f) 0f else it }
    val pan = if (panFraction > 0f) {
        val slow = when {
            banner.numberOfMissions > 500 -> 4
            banner.numberOfMissions > 250 -> 2
            else -> 1
        }
        val down = 5000 * slow
        val up = 1000 * slow
        val easing = CubicBezierEasing(0.42f, 0f, 0.58f, 1f)
        rememberInfiniteTransition(label = "banner-pan").animateFloat(
            initialValue = 0f,
            targetValue = 0f,
            animationSpec = infiniteRepeatable(
                keyframes {
                    durationMillis = down + 1000 + up + 1000
                    0f at 0 using easing
                    1f at down using easing
                    1f at down + 1000 using easing
                    0f at down + 1000 + up
                },
            ),
            label = "banner-pan-offset",
        )
    } else null
    Box(
        modifier
            .fillMaxWidth()
            .aspectRatio(boxAspect)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
    ) {
        AsyncImage(
            model = BannerLinks.pictureUrl(banner.picture),
            contentDescription = null,
            contentScale = ContentScale.FillWidth,
            alignment = Alignment.TopCenter,
            onSuccess = { st -> st.result.image.let { if (it.width > 0 && it.height > 0) loadedAspect = it.width.toFloat() / it.height } },
            modifier = Modifier
                .fillMaxWidth()
                .wrapContentHeight(Alignment.Top, unbounded = true)
                .aspectRatio(aspect)
                .graphicsLayer { if (pan != null) translationY = -pan.value * panFraction * size.height },
        )
    }
}

@Composable
fun StatLine(icon: ImageVector, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(15.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(4.dp))
        Text(text, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** A banner in a list: picture on top, title, place and key numbers. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun BannerCard(
    banner: BannerSummary,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    distanceMeters: Double? = null,
) {
    // Status (website 2026-12-29): tinted card, 1 dp line, 4 dp stripe on the left, badge on the picture.
    val look = statusLook(banner.listType)
    val interaction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    Card(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().animateContentSize()
            .then(if (look != null) Modifier.semantics { stateDescription = look.label } else Modifier),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = when {
                selected -> MaterialTheme.colorScheme.secondaryContainer
                look != null -> if (pressed) look.pressed else look.background
                else -> MaterialTheme.colorScheme.surfaceContainerLow
            },
        ),
        border = look?.border,
        interactionSource = interaction,
    ) {
        Column(Modifier.statusStripe(look).padding(12.dp)) {
            Box {
                BannerPicture(banner, minAspect = MIN_TILE_ASPECT)
                if (look != null) StatusBadge(look, Modifier.align(Alignment.TopEnd).padding(7.dp))
            }
            Spacer(Modifier.height(10.dp))
            Text(
                banner.title ?: banner.id,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            banner.formattedAddress?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.height(6.dp))
            // Website wall card: missions, length, missions per km (walking icon), then distance and offline count.
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                StatLine(Icons.Outlined.Flag, tn("{count} mission", "{count} missions", banner.numberOfMissions))
                StatLine(Icons.Outlined.Route, Format.distance(banner.lengthMeters))
                Format.missionsPerKm(banner.numberOfMissions, banner.lengthMeters)?.let { StatLine(Icons.AutoMirrored.Outlined.DirectionsWalk, "$it/km") }
                distanceMeters?.let { StatLine(Icons.Outlined.Place, t("{distance} away", "distance" to Format.distanceAway(it))) }
                if (banner.numberOfDisabledMissions > 0) StatLine(Icons.Outlined.WarningAmber, t("{count} offline", "count" to banner.numberOfDisabledMissions))
            }
        }
    }
}

/**
 * Compact row (map sheet, lists on small heights). [short]: an even slimmer row for windows with little height (phone
 * landscape): smaller picture, one-line title, no address, tighter padding.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun BannerRow(banner: BannerSummary, onClick: () -> Unit, modifier: Modifier = Modifier, selected: Boolean = false, distanceMeters: Double? = null, onListType: ((ListType) -> Unit)? = null, walkTime: Boolean = false, action: (@Composable () -> Unit)? = null, short: Boolean = false) {
    val look = statusLook(banner.listType)
    val interaction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = when {
            selected -> MaterialTheme.colorScheme.secondaryContainer
            look != null -> if (pressed) look.pressed else look.background
            else -> MaterialTheme.colorScheme.surfaceContainerLow
        },
        border = look?.border,
        interactionSource = interaction,
        modifier = modifier.fillMaxWidth()
            .then(if (look != null) Modifier.semantics { stateDescription = look.label } else Modifier),
    ) {
        // action: a button inside the card at its bottom-right (the map's selected banner, website RowCard "Details").
        // On short windows it sits at the end of the stats line instead of on its own line, unless the row is narrow.
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.statusStripe(look)) {
        val inline = short && action != null && maxWidth >= 320.dp
        Column(Modifier.fillMaxWidth()) {
        val pad = if (short) 8.dp else 10.dp
        Row(Modifier.padding(pad), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(if (short) 72.dp else 112.dp)) { BannerPicture(banner, maxRowsShown = 2) }
            Spacer(Modifier.width(if (short) 10.dp else 12.dp))
            Column(Modifier.weight(1f)) {
                Text(banner.title ?: banner.id, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = if (short) 1 else 2, overflow = TextOverflow.Ellipsis)
                if (!short) banner.formattedAddress?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                Spacer(Modifier.height(if (short) 2.dp else 4.dp))
                // Wraps whole stats to a new line when the row is narrow (the map's card beside a banner on an
                // unfolded Fold), instead of squeezing the last one into a one-letter-wide column.
                Row(verticalAlignment = Alignment.CenterVertically) {
                FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                    StatLine(Icons.Outlined.Flag, "${banner.numberOfMissions}")
                    StatLine(Icons.Outlined.Route, Format.distance(banner.lengthMeters))
                    // Map cards (website BannerRow): the walk at 4.5 km/h instead of a distance.
                    // Too long to walk in a day (e.g. 380 km): the route length above says enough.
                    if (walkTime) banner.lengthMeters?.takeIf { it <= MAX_WALK_METERS }?.let { m -> StatLine(Icons.AutoMirrored.Outlined.DirectionsWalk, t("{time} walk", "time" to "~" + Format.walkMinutes(m))) }
                    else distanceMeters?.let { StatLine(Icons.Outlined.Place, Format.distanceAway(it)) }
                    if (look != null) StatusChip(look)
                }
                if (inline) { Spacer(Modifier.width(8.dp)); action?.invoke() }
                }
            }
            if (onListType != null) RowListActions(ListType.fromApi(banner.listType), onListType)
        }
        if (action != null && !inline) Row(Modifier.fillMaxWidth().padding(start = pad, end = pad, bottom = pad), horizontalArrangement = Arrangement.End) { action() }
        }
        }
    }
}

/** Longest route that still gets a walking time (about 10 hours at 4.5 km/h). */
const val MAX_WALK_METERS = 45_000L

/** To do / Done / Hide on a compact row (website BannergressListActions): same call as the banner page. */
@Composable
private fun RowListActions(current: ListType?, onListType: (ListType) -> Unit) {
    var open by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    val looks = listOf(ListType.TODO, ListType.DONE, ListType.HIDDEN).associateWith { statusLook(it) }
    androidx.compose.foundation.layout.Box {
        androidx.compose.material3.IconButton(onClick = { open = true }) { Icon(androidx.compose.material.icons.Icons.Outlined.MoreVert, t("List banners")) }
        androidx.compose.material3.DropdownMenu(open, onDismissRequest = { open = false }) {
            listOf(ListType.TODO to t("To do"), ListType.DONE to t("Done"), ListType.HIDDEN to t("Hide")).forEach { (lt, label) ->
                androidx.compose.material3.DropdownMenuItem(text = { Text(label) }, onClick = { open = false; onListType(if (current == lt) ListType.NONE else lt) },
                    trailingIcon = { if (current == lt) looks[lt]?.let { StatusBadge(it) } })
            }
        }
    }
}

val ListContentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp)

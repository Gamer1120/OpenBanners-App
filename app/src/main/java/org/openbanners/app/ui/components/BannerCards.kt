package org.openbanners.app.ui.components

import org.openbanners.app.i18n.t
import org.openbanners.app.i18n.tn
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material.icons.outlined.BookmarkAdded
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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

@Composable
fun BannerPicture(banner: BannerSummary, modifier: Modifier = Modifier, maxRowsShown: Int? = null) {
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
fun ListTypeBadge(listType: String?, modifier: Modifier = Modifier) {
    val (icon, label) = when (ListType.fromApi(listType)) {
        ListType.TODO -> Icons.Outlined.BookmarkAdded to t("To do")
        ListType.DONE -> Icons.Outlined.CheckCircle to t("Done")
        ListType.HIDDEN -> Icons.Outlined.VisibilityOff to t("Hidden")
        else -> return
    }
    Surface(shape = RoundedCornerShape(8.dp), color = MaterialTheme.colorScheme.secondaryContainer, modifier = modifier) {
        Row(Modifier.padding(horizontal = 8.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer)
            Spacer(Modifier.width(4.dp))
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSecondaryContainer)
        }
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
@Composable
fun BannerCard(
    banner: BannerSummary,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    distanceMeters: Double? = null,
) {
    Card(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().animateContentSize(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    ) {
        Column(Modifier.padding(12.dp)) {
            BannerPicture(banner, maxRowsShown = 2)
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    banner.title ?: banner.id,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                ListTypeBadge(banner.listType, Modifier.padding(start = 8.dp))
            }
            banner.formattedAddress?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                StatLine(Icons.Outlined.Flag, tn("{count} mission", "{count} missions", banner.numberOfMissions))
                StatLine(Icons.Outlined.Route, Format.distance(banner.lengthMeters))
                distanceMeters?.let { StatLine(Icons.Outlined.Place, t("{distance} away", "distance" to Format.distanceAway(it))) }
                if (banner.numberOfDisabledMissions > 0) StatLine(Icons.Outlined.WarningAmber, t("{count} offline", "count" to banner.numberOfDisabledMissions))
            }
        }
    }
}

/** Compact row (map sheet, lists on small heights). */
@Composable
fun BannerRow(banner: BannerSummary, onClick: () -> Unit, modifier: Modifier = Modifier, selected: Boolean = false, distanceMeters: Double? = null, onListType: ((ListType) -> Unit)? = null) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(112.dp)) { BannerPicture(banner, maxRowsShown = 2) }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(banner.title ?: banner.id, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                banner.formattedAddress?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    StatLine(Icons.Outlined.Flag, "${banner.numberOfMissions}")
                    StatLine(Icons.Outlined.Route, Format.distance(banner.lengthMeters))
                    distanceMeters?.let { StatLine(Icons.Outlined.Place, Format.distanceAway(it)) }
                }
            }
            ListTypeBadge(banner.listType)
            if (onListType != null) RowListActions(ListType.fromApi(banner.listType), onListType)
        }
    }
}

/** To do / Done / Hide on a compact row (website BannergressListActions): same call as the banner page. */
@Composable
private fun RowListActions(current: ListType?, onListType: (ListType) -> Unit) {
    var open by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    androidx.compose.foundation.layout.Box {
        androidx.compose.material3.IconButton(onClick = { open = true }) { Icon(androidx.compose.material.icons.Icons.Outlined.MoreVert, t("List banners")) }
        androidx.compose.material3.DropdownMenu(open, onDismissRequest = { open = false }) {
            listOf(ListType.TODO to t("To do"), ListType.DONE to t("Done"), ListType.HIDDEN to t("Hide")).forEach { (lt, label) ->
                androidx.compose.material3.DropdownMenuItem(text = { Text(label) }, onClick = { open = false; onListType(if (current == lt) ListType.NONE else lt) },
                    trailingIcon = { if (current == lt) Icon(Icons.Outlined.CheckCircle, null, tint = MaterialTheme.colorScheme.primary) })
            }
        }
    }
}

val ListContentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp)

package org.openbanners.app.ui.together

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.openbanners.app.i18n.I18n
import org.openbanners.app.i18n.t
import org.openbanners.app.i18n.tn
import org.openbanners.app.together.Js
import org.openbanners.app.ui.AppNav
import java.text.DateFormat
import java.util.Date
import java.util.Locale

/** Lists top bar entry ("Together", like the website's Lists → Together button). */
@Composable
fun TogetherAction(nav: AppNav) {
    TextButton(onClick = { nav.openTogether() }) {
        Icon(Icons.Outlined.Groups, null, Modifier.size(18.dp))
        Text(t("Together"), modifier = Modifier.padding(start = 6.dp))
    }
}

/** You tab entry (replaces the old website link). */
@Composable
fun TogetherProfileEntry(nav: AppNav) {
    ListItem(
        headlineContent = { Text(t("Banner Together")) },
        supportingContent = { Text(t("Plan a banner day with friends. Start a live room for a place, share the invite link and compare everyone’s To do, Done and Hidden lists. Your lists stay private until you join."), maxLines = 2, overflow = TextOverflow.Ellipsis) },
        leadingContent = { Icon(Icons.Outlined.Groups, null, tint = MaterialTheme.colorScheme.primary) },
        trailingContent = { Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null) },
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable { nav.openTogether() },
    )
}

/** Shared top bar: "Banner Together" with "<place> · <subtitle>" (website BannerTogetherHeader). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TogetherTopBar(nav: AppNav, placeLabel: String?, subtitle: String, scroll: TopAppBarScrollBehavior? = null) {
    TopAppBar(
        title = {
            Column {
                Text(t("Banner Together"), maxLines = 1)
                Text(
                    listOfNotNull(placeLabel, subtitle).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        },
        navigationIcon = { IconButton(onClick = { nav.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
        scrollBehavior = scroll,
    )
}

/** An Alert (success / info / warning / error) with an optional action, like the website's MUI alerts. */
@Composable
fun Notice(severity: String, text: String, modifier: Modifier = Modifier, action: String? = null, onAction: (() -> Unit)? = null) {
    val scheme = MaterialTheme.colorScheme
    val (container, content, icon) = when (severity) {
        "error" -> Triple(scheme.errorContainer, scheme.onErrorContainer, Icons.Outlined.ErrorOutline)
        "warning" -> Triple(scheme.tertiaryContainer, scheme.onTertiaryContainer, Icons.Outlined.WarningAmber)
        "success" -> Triple(scheme.secondaryContainer, scheme.onSecondaryContainer, Icons.Outlined.CheckCircle)
        else -> Triple(scheme.surfaceContainerHigh, scheme.onSurface, Icons.Outlined.Info)
    }
    Card(modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = container, contentColor = content)) {
        Row(Modifier.padding(start = 14.dp, end = 8.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(icon, null, Modifier.size(20.dp))
            Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            if (action != null && onAction != null) TextButton(onClick = onAction) { Text(action, color = if (content == Color.Unspecified) scheme.primary else content) }
        }
    }
}

internal fun copyToClipboard(context: Context, text: String): Boolean = try {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(ClipData.newPlainText(t("Banner Together"), text))
    true
} catch (e: Exception) {
    false
}

/** Intl.DateTimeFormat(language, { dateStyle: "medium", timeStyle: "short" }) */
internal fun formatDateTime(iso: String?): String {
    val millis = Js.canonicalIsoMillis(iso) ?: return iso.orEmpty()
    return DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, Locale.forLanguageTag(I18n.language)).format(Date(millis))
}

/** formatSnapshotAge */
internal fun formatAge(iso: String?, now: Long = System.currentTimeMillis()): String {
    val millis = Js.canonicalIsoMillis(iso) ?: return ""
    val minutes = (maxOf(0, now - millis) / 60000).toInt()
    if (minutes < 1) return t("less than a minute old")
    if (minutes < 60) return tn("{count} minute old", "{count} minutes old", minutes)
    val hours = minutes / 60
    val rest = minutes % 60
    return if (rest == 0) tn("{count} hour old", "{count} hours old", hours)
    else tn("{count} hour {minutes} minutes old", "{count} hours {minutes} minutes old", hours, "minutes" to rest)
}

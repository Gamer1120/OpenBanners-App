package org.openbanners.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.openbanners.app.data.ListType
import org.openbanners.app.i18n.t
import org.openbanners.app.ui.theme.StatusColors

/** A banner's To do / Done / Hidden look in the current theme (colours from ui/theme/StatusColors.kt). */
data class StatusLook(
    val type: ListType,
    val background: Color,
    val pressed: Color,
    val line: Color,
    val strong: Color,
    val onStrong: Color,
    val label: String,
    val icon: ImageVector,
) {
    val border: BorderStroke get() = BorderStroke(1.dp, line)
}

@Composable
fun statusLook(type: ListType?): StatusLook? {
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val p = StatusColors.palette(type, dark) ?: return null
    val (label, icon) = when (type) {
        ListType.TODO -> t("To do") to Icons.Filled.Bookmark
        ListType.DONE -> t("Done") to Icons.Filled.Check
        else -> t("Hidden") to Icons.Filled.VisibilityOff
    }
    return StatusLook(type!!, Color(p.background), Color(p.pressed), Color(p.line), Color(p.strong), Color(p.onStrong), label, icon)
}

@Composable
fun statusLook(listType: String?): StatusLook? = statusLook(ListType.fromApi(listType))

/** The 4 dp stripe in the status colour along the card's left edge (the card's shape clips its corners). */
fun Modifier.statusStripe(look: StatusLook?): Modifier =
    if (look == null) this else drawBehind { drawRect(look.strong, size = Size(4.dp.toPx(), size.height)) }

/** Small filled status badge for the top-right corner of a banner picture (wall tiles, no buttons). */
@Composable
fun StatusBadge(look: StatusLook, modifier: Modifier = Modifier) {
    Box(
        modifier.size(26.dp).shadow(3.dp, CircleShape).background(look.strong, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(look.icon, look.label, Modifier.size(17.dp), tint = look.onStrong)
    }
}

/** "To do" / "Done" / "Hidden" chip with a coloured dot (compact cards without buttons). */
@Composable
fun StatusChip(look: StatusLook, modifier: Modifier = Modifier) {
    Surface(shape = RoundedCornerShape(50), color = look.strong.copy(alpha = 0.18f), border = BorderStroke(1.dp, look.line), modifier = modifier) {
        Row(Modifier.padding(horizontal = 8.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).background(look.strong, CircleShape))
            Spacer(Modifier.width(5.dp))
            Text(look.label, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
        }
    }
}

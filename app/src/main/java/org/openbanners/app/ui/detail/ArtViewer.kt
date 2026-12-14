package org.openbanners.app.ui.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.FitScreen
import androidx.compose.material.icons.outlined.Numbers
import androidx.compose.material.icons.outlined.ZoomIn
import androidx.compose.material.icons.outlined.ZoomOut
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilledTonalIconToggleButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import org.openbanners.app.data.BannerDetail
import org.openbanners.app.data.BannerLinks
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import org.openbanners.app.i18n.t

/** Maths of the website's art viewer (src/components/bannerDetails/artViewer.js). Sizes in dp of one mission tile. */
object ArtMath {
    const val GAP_RATIO = 0.06f
    const val MAX_TILE = 480f
    const val MAX_START_TILE = 200f
    const val COMPOSITE_BELOW = 28f
    const val NUMBERS_FROM = 26f
    /** Space around the grid inside the area below the toolbar, in dp. */
    const val MARGIN = 8f

    data class Area(val width: Float, val height: Float)

    /** Room for the tiles: the screen minus the toolbar (incl. status bar), the bottom/side system insets and [MARGIN] on each side. */
    fun viewport(screenW: Float, screenH: Float, bar: Float, bottom: Float, start: Float, end: Float) =
        Area(max(1f, screenW - start - end - 2 * MARGIN), max(1f, screenH - bar - bottom - 2 * MARGIN))

    /** Height in dp of [rows] rows of [tile]-sized circles with their gaps. */
    fun gridHeight(tile: Float, rows: Int) = rows * tile + max(0, rows - 1) * tile * GAP_RATIO

    fun fitTile(w: Float, h: Float, cols: Int, rows: Int): Float {
        val byW = w / (cols + max(0, cols - 1) * GAP_RATIO)
        val byH = h / (rows + max(0, rows - 1) * GAP_RATIO)
        return max(1f, min(byW, byH))
    }

    fun startTile(w: Float, h: Float, cols: Int, rows: Int): Float {
        val whole = fitTile(w, h, cols, rows)
        val fullWidth = fitTile(w, Float.POSITIVE_INFINITY, cols, rows)
        val comfortable = min(160f, max(72f, h / 7))
        return min(MAX_START_TILE, max(whole, min(fullWidth, comfortable)))
    }

    fun range(w: Float, h: Float, cols: Int, rows: Int): ClosedFloatingPointRange<Float> {
        val whole = fitTile(w, h, cols, rows)
        val start = startTile(w, h, cols, rows)
        return min(whole, start)..max(MAX_TILE, start)
    }

    /** Cells row by row from the top left; each is the mission index or -1 (empty). Mission 1 sits bottom-right, like in Ingress. */
    fun cells(slots: List<Int>, width: Int): List<Int> {
        val slotCount = (slots.maxOrNull() ?: -1) + 1
        val rows = max(1, ceil(slotCount / width.toDouble()).toInt())
        val padding = rows * width - slotCount
        val bySlot = slots.withIndex().associate { (i, s) -> s to i }
        return (0 until rows * width).map { cell -> if (cell < padding) -1 else bySlot[slotCount - 1 - (cell - padding)] ?: -1 }
    }
}

/** Full-screen banner artwork from its mission pictures: pinch / buttons to zoom, scroll to pan, numbers on/off. */
@Composable
fun ArtViewer(detail: BannerDetail, onClose: () -> Unit) {
    val missions = detail.orderedMissions
    val cols = (detail.width ?: 6).coerceAtLeast(1)
    val cells = remember(detail) { ArtMath.cells(detail.missionSlots.takeIf { it.size == missions.size } ?: missions.indices.toList(), cols) }
    val rows = cells.size / cols
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        BoxWithConstraints(Modifier.fillMaxSize().background(Color(0xFF0E0E10))) {
            val density = LocalDensity.current
            val direction = LocalLayoutDirection.current
            // Status bar, gesture/navigation bar and camera cutout: the whole banner must fit inside these.
            val safe = WindowInsets.safeDrawing
            val insetStart = with(density) { safe.getLeft(this, direction).toDp() }
            val insetEnd = with(density) { safe.getRight(this, direction).toDp() }
            val insetBottom = with(density) { safe.getBottom(this).toDp() }
            // The toolbar's measured height already includes the status bar inset (it pads itself below it).
            var barPx by remember { mutableIntStateOf(0) }
            val barHeight = with(density) { barPx.toDp() }
            val area = ArtMath.viewport(maxWidth.value, maxHeight.value, barHeight.value, insetBottom.value, insetStart.value, insetEnd.value)
            val w = area.width
            val h = area.height
            val range = remember(w, h) { ArtMath.range(w, h, cols, rows) }
            val start = remember(w, h) { ArtMath.startTile(w, h, cols, rows) }
            // null = the start size; it follows the available area (first measure, rotation) until the user zooms.
            var zoomed by remember(w, h) { mutableStateOf<Float?>(null) }
            // Read through the state so gesture handlers (keyed on the range only) never see a stale size.
            fun current() = (zoomed ?: start).coerceIn(range.start, range.endInclusive)
            val tile = current()
            var numbers by remember { mutableStateOf(false) }
            fun zoom(f: Float) { zoomed = (current() * f).coerceIn(range.start, range.endInclusive) }
            val gap = tile * ArtMath.GAP_RATIO
            val px = with(density) { tile.dp.toPx() }.toInt()
            val pictureSize = when { px <= 160 -> 160; px <= 320 -> 320; else -> 640 }

            if (barPx > 0) Box(
                Modifier.fillMaxSize().padding(top = barHeight, bottom = insetBottom, start = insetStart, end = insetEnd)
                    .pointerInput(range) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false)
                            do {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                if (event.changes.count { it.pressed } >= 2) {
                                    val z = event.calculateZoom()
                                    if (z != 1f) { zoom(z); event.changes.forEach { it.consume() } }
                                }
                            } while (event.changes.any { it.pressed })
                        }
                    }
                    .pointerInput(range, start) { detectTapGestures(onDoubleTap = { zoomed = if (current() < start * 1.5f) (start * 2).coerceAtMost(range.endInclusive) else null }) },
                contentAlignment = Alignment.TopCenter,
            ) {
                if (tile < ArtMath.COMPOSITE_BELOW || missions.none { it.picture != null }) {
                    // Tiny tiles: the banner's own picture instead of 1 000+ tiles.
                    AsyncImage(model = BannerLinks.pictureUrl(detail.picture), contentDescription = t("Banner artwork"), contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().padding(ArtMath.MARGIN.dp))
                } else {
                    val hScroll = rememberScrollState()
                    val total = cols * tile + (cols - 1) * gap + 2 * ArtMath.MARGIN
                    Box(Modifier.fillMaxHeight().horizontalScroll(hScroll)) {
                    LazyColumn(Modifier.width(max(total, w + 2 * ArtMath.MARGIN).dp).fillMaxHeight(), contentPadding = PaddingValues(vertical = ArtMath.MARGIN.dp),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(gap.dp, Alignment.CenterVertically)) {
                        items(rows) { r ->
                            Row(Modifier.padding(horizontal = ArtMath.MARGIN.dp), horizontalArrangement = Arrangement.spacedBy(gap.dp)) {
                                for (cc in 0 until cols) {
                                    val index = cells[r * cols + cc]
                                    Box(Modifier.size(tile.dp).clip(RoundedCornerShape((tile * 0.5f).dp)).background(if (index >= 0) Color(0xFF26262B) else Color.Transparent), contentAlignment = Alignment.Center) {
                                        if (index >= 0) {
                                            val m = missions[index]
                                            m.picture?.let { AsyncImage(model = "$it=s$pictureSize", contentDescription = t("Mission {number}: {title}", "number" to index + 1, "title" to (m.title ?: "")), contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize().alpha(if (m.isOffline) 0.35f else 1f)) }
                                            if (numbers && tile >= ArtMath.NUMBERS_FROM) Text("${index + 1}", color = Color.White, fontWeight = FontWeight.Bold, fontSize = (tile * 0.28f).coerceIn(9f, 40f).sp,
                                                modifier = Modifier.background(Color(0x99000000), RoundedCornerShape(6.dp)).padding(horizontal = 4.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }
                    }
                }
            }
            // Toolbar on a translucent strip: zoomed-in art may pan underneath it, the title stays readable.
            // onSizeChanged first, so the measured height includes the status bar inset and the padding.
            Row(Modifier.fillMaxWidth().onSizeChanged { barPx = it.height }.background(Color(0xCC0E0E10))
                .windowInsetsPadding(safe.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(detail.title ?: "", color = Color.White, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(end = 4.dp))
                FilledTonalIconToggleButton(checked = numbers, onCheckedChange = { numbers = it }) { Icon(Icons.Outlined.Numbers, t("Show mission numbers")) }
                FilledTonalIconButton(onClick = { zoom(1 / 1.4f) }) { Icon(Icons.Outlined.ZoomOut, t("Zoom out")) }
                FilledTonalIconButton(onClick = { zoom(1.4f) }) { Icon(Icons.Outlined.ZoomIn, t("Zoom in")) }
                FilledTonalIconButton(onClick = { zoomed = range.start }) { Icon(Icons.Outlined.FitScreen, t("Show whole banner")) }
                Spacer(Modifier.width(4.dp))
                FilledTonalIconButton(onClick = onClose) { Icon(Icons.Outlined.Close, t("Close")) }
            }
        }
    }
}

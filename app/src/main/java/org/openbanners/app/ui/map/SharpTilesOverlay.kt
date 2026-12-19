package org.openbanners.app.ui.map

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.MapTileProviderBase
import org.osmdroid.tileprovider.ReusableBitmapDrawable
import org.osmdroid.util.MapTileIndex
import org.osmdroid.util.RectL
import org.osmdroid.util.TileSystem
import org.osmdroid.views.Projection
import org.osmdroid.views.overlay.TilesOverlay
import kotlin.math.floor
import kotlin.math.roundToLong

/**
 * The map tiles, taken from the zoom level closest to the screen instead of osmdroid's "always the level below".
 *
 * The tile servers (OpenStreetMap, Esri) only have 256 px tiles, and with [MapView.isTilesScaledToDpi] each one is
 * already stretched by the screen density (~2.6x on a phone). osmdroid then picks floor(zoom): a map left at zoom
 * 9.9 after a pinch drew zoom-9 tiles another 1.9x larger, ~5x in total, which looked blurry and low resolution.
 * Rounding the zoom instead (Leaflet does the same on the website) keeps that extra stretch between 0.7x and 1.4x;
 * labels keep their usual size on average. [extraDetail] above 0.5 picks finer tiles still (used for satellite
 * photos, which have no labels to shrink).
 *
 * While the tiles of the new level load, cached tiles of the levels around it are drawn in their place (scaled),
 * instead of osmdroid's grey grid.
 */
class SharpTilesOverlay(
    provider: MapTileProviderBase,
    context: Context,
    private val wrapX: Boolean,
    private val wrapY: Boolean,
) : TilesOverlay(provider, context, wrapX, wrapY) {
    /** Added to the map zoom before rounding down: 0.5 = nearest level, 1.0 = one level finer than osmdroid. */
    var extraDetail = 0.5

    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val fillPaint = Paint()
    private val tiles = Rect()
    private val dst = Rect()
    private val part = Rect()
    private val src = Rect()
    private val protectViewPort = RectL()
    private val protectedArea = Rect()
    private val lastProtected = Rect()
    private var lastProtectedZoom = -1

    override fun setColorFilter(filter: ColorFilter?) {
        super.setColorFilter(filter)
        bitmapPaint.colorFilter = filter
        fillPaint.colorFilter = filter
    }

    private fun tileZoom(zoom: Double): Int {
        val source = mTileProvider.tileSource
        return floor(zoom + extraDetail).toInt().coerceIn(source.minimumZoomLevel, source.maximumZoomLevel)
    }

    /** Size of one tile of level [tileZoom] in map pixels at [zoom]. */
    private fun tileSize(zoom: Double, tileZoom: Int) = TileSystem.MapSize(zoom) / (1 shl tileZoom)

    private fun tileRange(viewPort: RectL, size: Double, out: Rect) {
        out.left = TileSystem.getTileFromMercator(viewPort.left, size)
        out.top = TileSystem.getTileFromMercator(viewPort.top, size)
        out.right = TileSystem.getTileFromMercator(viewPort.right, size)
        out.bottom = TileSystem.getTileFromMercator(viewPort.bottom, size)
    }

    /**
     * Keeps the tiles on screen (of the level we draw) in the memory cache. osmdroid ran this cache upkeep on every
     * frame, and each run started a new background thread to preload the level around; now it runs only when the
     * tiles on screen change (a new level, or the map moved by a tile).
     */
    override fun protectDisplayedTilesForCache(pCanvas: Canvas, pProjection: Projection) {
        pProjection.getMercatorViewPort(protectViewPort)
        val zoom = pProjection.zoomLevel
        val z = tileZoom(zoom)
        tileRange(protectViewPort, tileSize(zoom, z), protectedArea)
        if (z == lastProtectedZoom && protectedArea == lastProtected) return
        lastProtectedZoom = z
        lastProtected.set(protectedArea)
        mTileProvider.tileCache.mapTileArea.set(z, protectedArea)
        MapPerf.maintenance++
        MapPerf.trace("map.tileCacheMaintenance") { mTileProvider.tileCache.maintenance() }
    }

    override fun drawTiles(c: Canvas, projection: Projection, zoomLevel: Double, viewPort: RectL) {
        mProjection = projection
        val z = tileZoom(zoomLevel)
        val size = tileSize(zoomLevel, z)
        tileRange(viewPort, size, tiles)
        val count = 1 shl z
        // Room for three screens of tiles, not one: zooming in and out quickly goes back and forth between levels,
        // and with room for only the current level each change dropped the other level's tiles (and their stand-ins
        // for the level below), so they were read from disk and decoded again (~0.25 MB per tile at most 3x).
        mTileProvider.ensureCapacity(3 * (tiles.width() + 1) * (tiles.height() + 1) + Configuration.getInstance().cacheMapTileOvershoot)
        val offsetX = projection.offsetX
        val offsetY = projection.offsetY
        fun px(i: Int) = ((i * size).roundToLong() + offsetX).toInt()
        fun py(j: Int) = ((j * size).roundToLong() + offsetY).toInt()
        for (x in tiles.left..tiles.right) {
            if (!wrapX && (x < 0 || x >= count)) continue
            for (y in tiles.top..tiles.bottom) {
                if (!wrapY && (y < 0 || y >= count)) continue
                val tx = Math.floorMod(x, count)
                val ty = Math.floorMod(y, count)
                dst.set(px(x), py(y), px(x + 1), py(y + 1))
                // Asks the provider for the tile (memory, disk, then network) like osmdroid's own overlay.
                if (!drawTile(c, mTileProvider.getMapTile(MapTileIndex.getTileIndex(z, tx, ty)))) drawStandIn(c, z, tx, ty)
            }
        }
    }

    private fun drawTile(c: Canvas, tile: Drawable?): Boolean {
        tile ?: return false
        if (tile is ReusableBitmapDrawable) {
            tile.beginUsingDrawable()
            try {
                if (!tile.isBitmapValid) return false
                onTileReadyToDraw(c, tile, dst)
            } finally {
                tile.finishUsingDrawable()
            }
        } else {
            onTileReadyToDraw(c, tile, dst)
        }
        return true
    }

    /** A tile that isn't loaded yet: the matching part of a cached coarser tile, then any cached finer tiles. */
    private fun drawStandIn(c: Canvas, z: Int, tx: Int, ty: Int) {
        var covered = false
        for (up in 1..4) {
            if (z - up < 0) break
            val parent = mTileProvider.tileCache.getMapTile(MapTileIndex.getTileIndex(z - up, tx shr up, ty shr up))
            if (drawPart(c, parent, up, tx, ty)) { covered = true; break }
        }
        if (!covered) {
            fillPaint.color = loadingBackgroundColor
            c.drawRect(dst, fillPaint)
        }
        if (z + 1 > mTileProvider.tileSource.maximumZoomLevel) return
        val w = dst.width() / 2f
        val h = dst.height() / 2f
        for (dx in 0..1) for (dy in 0..1) {
            val child = mTileProvider.tileCache.getMapTile(MapTileIndex.getTileIndex(z + 1, tx * 2 + dx, ty * 2 + dy)) ?: continue
            part.set((dst.left + dx * w).toInt(), (dst.top + dy * h).toInt(), (dst.left + (dx + 1) * w).toInt(), (dst.top + (dy + 1) * h).toInt())
            drawBitmap(c, child, null, part)
        }
    }

    /** Draws the quarter (sixteenth, ...) of [ancestor], [up] levels coarser, that covers tile [tx], [ty]. */
    private fun drawPart(c: Canvas, ancestor: Drawable?, up: Int, tx: Int, ty: Int): Boolean {
        val bitmap = (ancestor as? BitmapDrawable)?.bitmap ?: return false
        val n = 1 shl up
        val w = bitmap.width / n
        val h = bitmap.height / n
        if (w == 0 || h == 0) return false
        val ox = (tx and (n - 1)) * w
        val oy = (ty and (n - 1)) * h
        src.set(ox, oy, ox + w, oy + h)
        return drawBitmap(c, ancestor, src, dst)
    }

    private fun drawBitmap(c: Canvas, tile: Drawable, from: Rect?, to: Rect): Boolean {
        val reusable = tile as? ReusableBitmapDrawable
        reusable?.beginUsingDrawable()
        try {
            if (reusable != null && !reusable.isBitmapValid) return false
            val bitmap: Bitmap = (tile as? BitmapDrawable)?.bitmap ?: return false
            if (bitmap.isRecycled) return false
            c.drawBitmap(bitmap, from, to, bitmapPaint)
            return true
        } finally {
            reusable?.finishUsingDrawable()
        }
    }
}

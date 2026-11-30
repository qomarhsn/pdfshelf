package com.qomarhsn.pdfshelf.core.pdf

/** One rendered square of a zoomed page, positioned in scaled-page pixels. */
data class Tile(val left: Int, val top: Int, val width: Int, val height: Int) {
    val region: PixelRegion get() = PixelRegion(left, top, width, height)
}

/**
 * Decides which tiles of a zoomed page the renderer must produce (ARCHITECTURE: tiles when
 * zoom > ~1.5x). Pure math so the viewport selection is unit-testable without a renderer.
 */
object TileMath {

    /** Edge of a tile in scaled-page pixels (512x512 ARGB = 1 MB). */
    const val TILE_SIZE = 512

    /** Above this zoom the base bitmap is scaled up past its own resolution and tiles take over. */
    const val TILE_ZOOM_THRESHOLD = 1.5f

    fun usesTiles(zoom: Float): Boolean = zoom > TILE_ZOOM_THRESHOLD

    /** Number of tiles covering a page of [pageWidth] x [pageHeight] pixels. */
    fun tileCount(pageWidth: Int, pageHeight: Int, tileSize: Int = TILE_SIZE): Int =
        columns(pageWidth, tileSize) * rows(pageHeight, tileSize)

    /**
     * Tiles of the page intersecting [viewport] (scaled-page pixels, may lie partly outside
     * the page); every tile is clipped to the page bounds. Null viewport = whole page.
     */
    fun tiles(pageWidth: Int, pageHeight: Int, viewport: PixelRegion?, tileSize: Int = TILE_SIZE): List<Tile> {
        if (pageWidth <= 0 || pageHeight <= 0 || tileSize <= 0) return emptyList()
        val firstColumn: Int
        val lastColumn: Int
        val firstRow: Int
        val lastRow: Int
        if (viewport == null) {
            firstColumn = 0
            lastColumn = columns(pageWidth, tileSize) - 1
            firstRow = 0
            lastRow = rows(pageHeight, tileSize) - 1
        } else {
            val right = viewport.left + viewport.width
            val bottom = viewport.top + viewport.height
            if (right <= 0 || bottom <= 0 || viewport.left >= pageWidth || viewport.top >= pageHeight) return emptyList()
            firstColumn = (maxOf(0, viewport.left) / tileSize)
            lastColumn = ((minOf(pageWidth, right) - 1) / tileSize)
            firstRow = (maxOf(0, viewport.top) / tileSize)
            lastRow = ((minOf(pageHeight, bottom) - 1) / tileSize)
        }
        val result = ArrayList<Tile>((lastColumn - firstColumn + 1) * (lastRow - firstRow + 1))
        for (row in firstRow..lastRow) {
            for (column in firstColumn..lastColumn) {
                val left = column * tileSize
                val top = row * tileSize
                result += Tile(left, top, minOf(tileSize, pageWidth - left), minOf(tileSize, pageHeight - top))
            }
        }
        return result
    }

    private fun columns(pageWidth: Int, tileSize: Int): Int = (pageWidth + tileSize - 1) / tileSize

    private fun rows(pageHeight: Int, tileSize: Int): Int = (pageHeight + tileSize - 1) / tileSize
}

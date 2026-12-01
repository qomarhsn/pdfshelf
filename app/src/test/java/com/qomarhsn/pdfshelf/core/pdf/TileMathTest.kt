package com.qomarhsn.pdfshelf.core.pdf

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TileMathTest {

    @Test
    fun pageSmallerThanOneTileIsASingleClippedTile() {
        val tiles = TileMath.tiles(pageWidth = 300, pageHeight = 200, viewport = null, tileSize = 512)
        assertEquals(listOf(Tile(0, 0, 300, 200)), tiles)
    }

    @Test
    fun fullGridCoversThePageWithClippedEdges() {
        val tiles = TileMath.tiles(pageWidth = 1000, pageHeight = 700, viewport = null, tileSize = 512)
        assertEquals(4, tiles.size)
        assertEquals(Tile(0, 0, 512, 512), tiles[0])
        assertEquals(Tile(512, 0, 488, 512), tiles[1])
        assertEquals(Tile(0, 512, 512, 188), tiles[2])
        assertEquals(Tile(512, 512, 488, 188), tiles[3])
        // Tiles never overlap and cover the page exactly.
        assertEquals(1000 * 700, tiles.sumOf { it.width * it.height })
    }

    @Test
    fun viewportSelectsOnlyIntersectingTiles() {
        val viewport = PixelRegion(left = 400, top = 400, width = 400, height = 400)
        val tiles = TileMath.tiles(pageWidth = 2000, pageHeight = 2000, viewport = viewport, tileSize = 512)
        // Columns 0 and 1, rows 0 and 1 intersect x 400..800, y 400..800.
        assertEquals(
            listOf(Tile(0, 0, 512, 512), Tile(512, 0, 512, 512), Tile(0, 512, 512, 512), Tile(512, 512, 512, 512)),
            tiles,
        )
    }

    @Test
    fun viewportOutsideThePageYieldsNoTiles() {
        val above = PixelRegion(left = 0, top = -600, width = 720, height = 400)
        assertTrue(TileMath.tiles(720, 1000, above).isEmpty())
        val right = PixelRegion(left = 1000, top = 0, width = 300, height = 300)
        assertTrue(TileMath.tiles(720, 1000, right).isEmpty())
    }

    @Test
    fun viewportTouchingThePageEdgeStillIncludesTheEdgeTile() {
        val bottom = PixelRegion(left = 0, top = 900, width = 720, height = 200) // page is 1000 tall
        val tiles = TileMath.tiles(720, 1000, bottom, tileSize = 512)
        assertEquals(listOf(Tile(0, 512, 512, 488), Tile(512, 512, 208, 488)), tiles)
    }

    @Test
    fun zoomThresholdDecidesBetweenBaseBitmapAndTiles() {
        assertFalse(TileMath.usesTiles(1.0f))
        assertFalse(TileMath.usesTiles(1.5f))
        assertTrue(TileMath.usesTiles(1.51f))
        assertTrue(TileMath.usesTiles(3f))
    }

    @Test
    fun layoutTilesShareEdgesExactlyAfterScaling() {
        // 1000 zoomed px at zoom 2.5 = 400 layout px; 512 px tiles become 205 / 195 layout px.
        val tiles = TileMath.layoutTiles(pageWidthZ = 1000, pageHeightZ = 700, viewportZ = null, zoom = 2.5f, tileSize = 512)
        assertEquals(4, tiles.size)
        val topRow = tiles.filter { it.region.top == 0 }
        assertEquals(PixelRegion(0, 0, 512, 512), topRow[0].region)
        assertEquals(PixelRegion(512, 0, 488, 512), topRow[1].region)
        assertEquals(0, topRow[0].layout.left)
        assertEquals(205, topRow[0].layout.width)
        assertEquals(205, topRow[1].layout.left)
        assertEquals(195, topRow[1].layout.width)
        assertEquals(400, topRow[1].layout.left + topRow[1].layout.width)
        assertEquals(280, tiles.last().layout.top + tiles.last().layout.height)
    }

    @Test
    fun layoutTilesAtZoomOneAreTheTilesThemselves() {
        val tiles = TileMath.layoutTiles(1000, 700, null, zoom = 1f, tileSize = 512)
        assertEquals(TileMath.tiles(1000, 700, null, 512).map { it.region }, tiles.map { it.layout })
    }

    @Test
    fun tileCountMatchesTheGrid() {
        assertEquals(1, TileMath.tileCount(300, 200, 512))
        assertEquals(4, TileMath.tileCount(1000, 700, 512))
        assertEquals(6, TileMath.tileCount(1000, 1100, 512))
        assertEquals(16, TileMath.tileCount(2048, 2048, 512))
    }
}

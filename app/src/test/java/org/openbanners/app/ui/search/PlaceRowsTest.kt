package org.openbanners.app.ui.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlaceRowsTest {
    @Test
    fun countsTheItemsOfTheFirstRows() {
        // 100 wide, gap 10: rows [40 40] [60 30] [30 20] [50]
        val widths = listOf(40, 40, 60, 30, 30, 20, 50)
        assertEquals(6, itemsInRows(widths, maxWidth = 100, spacing = 10, rows = 3))
        assertEquals(4, itemsInRows(widths, maxWidth = 100, spacing = 10, rows = 2))
    }

    @Test
    fun nullWhenEverythingFits() {
        assertNull(itemsInRows(listOf(40, 40, 60), maxWidth = 100, spacing = 10, rows = 3))
        assertNull(itemsInRows(emptyList(), maxWidth = 100, spacing = 10, rows = 3))
    }

    @Test
    fun aWiderScreenFitsMore() {
        val widths = List(30) { 90 }
        assertEquals(3, itemsInRows(widths, maxWidth = 100, spacing = 8, rows = 3))
        assertEquals(12, itemsInRows(widths, maxWidth = 400, spacing = 8, rows = 3))
    }

    @Test
    fun aChipWiderThanTheRowGetsARowOfItsOwn() {
        assertEquals(2, itemsInRows(listOf(150, 150, 150), maxWidth = 100, spacing = 8, rows = 2))
    }
}

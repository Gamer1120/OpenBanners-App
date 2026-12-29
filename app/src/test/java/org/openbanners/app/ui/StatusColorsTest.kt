package org.openbanners.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.openbanners.app.data.ListType
import org.openbanners.app.ui.theme.StatusColors

/** The status palette matches the website's 2026-12-29 design. */
class StatusColorsTest {
    @Test fun darkColours() {
        val todo = StatusColors.palette("todo", dark = true)!!
        assertEquals(0xFF4B3410, todo.background)
        assertEquals(0xFFE4AA3A, todo.strong)
        assertEquals(0xFF241703, todo.onStrong)
        assertEquals(0xFF173F26, StatusColors.palette("done", dark = true)!!.background)
        assertEquals(0xFF69B77B, StatusColors.palette(ListType.DONE, dark = true)!!.strong)
        assertEquals(0xFF431E1E, StatusColors.palette("blacklist", dark = true)!!.background)
        assertEquals(0xFFD47777, StatusColors.palette("hide", dark = true)!!.strong)
    }

    @Test fun lightColours() {
        assertEquals(0xFFFBECC8, StatusColors.palette("todo", dark = false)!!.background)
        assertEquals(0xFFB7791F, StatusColors.palette("todo", dark = false)!!.strong)
        assertEquals(0xFF2F8A4A, StatusColors.palette("done", dark = false)!!.strong)
        assertEquals(0xFFB84A4A, StatusColors.palette("blacklist", dark = false)!!.strong)
    }

    @Test fun noListIsPlain() {
        assertNull(StatusColors.palette(null as String?, dark = true))
        assertNull(StatusColors.palette("none", dark = true))
        assertNull(StatusColors.palette(ListType.NONE, dark = false))
    }
}

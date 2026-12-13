package org.openbanners.app

import org.junit.Assert.assertEquals
import org.junit.Test
import org.openbanners.app.data.Format

/** Same values as the website's mapMath formatMinutes(walkingMinutes(m)). */
class WalkMinutesTest {
    @Test fun shortWalks() {
        assertEquals("1 min", Format.walkMinutes(10))
        assertEquals("5 min", Format.walkMinutes(300))
        assertEquals("30 min", Format.walkMinutes(2200))
    }

    @Test fun hours() {
        assertEquals("1 h", Format.walkMinutes(4500))
        assertEquals("1 h 5", Format.walkMinutes(4900))
        assertEquals("38 h 35", Format.walkMinutes(173500))
    }
}

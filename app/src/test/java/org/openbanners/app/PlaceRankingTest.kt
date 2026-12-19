package org.openbanners.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.openbanners.app.data.Place
import org.openbanners.app.data.PlaceRanking

/** Same cases as the website's src/cityPlace.test.js. */
class PlaceRankingTest {
    private fun place(name: String, address: String, type: String = "locality", banners: Int = 1) =
        Place(id = name, shortName = name, longName = name, formattedAddress = address, type = type, numberOfBanners = banners)

    // Shape of the real API answer for "Ens": ordered by banner count, matched on names never displayed.
    private val ens = listOf(
        place("Queensland", "Queensland, Australia", "administrative_area_level_1", 819),
        place("Moscow", "Moscow, Russia", "locality", 609),
        place("London", "London, UK", "locality", 516),
        place("Athens", "Athens, Greece", "locality", 104),
        place("Enschede", "Enschede, Netherlands", "locality", 94),
        place("Smolensk", "Smolensk, Smolensk Oblast, Russia", "locality", 52),
        place("Ensenada", "Ensenada, Baja California, Mexico", "locality", 3),
    )

    @Test fun shownNameStartingWithQueryComesFirst() {
        val names = PlaceRanking.rank(ens, "Ens").map { it.longName }
        assertEquals(listOf("Enschede", "Ensenada"), names.take(2))
        assertFalse("Moscow" in names)
        assertFalse("London" in names)
        assertTrue(names.indexOf("Queensland") > 1)
    }

    @Test fun homeCountryWinsWithinSameMatch() {
        val places = listOf(
            place("Ensenada", "Ensenada, Baja California, Mexico", "locality", 300),
            place("Enschede", "Enschede, Netherlands", "locality", 94),
        )
        assertEquals("Enschede", PlaceRanking.rank(places, "ens", "netherlands")[0].longName)
        assertEquals("netherlands", PlaceRanking.country(places[1]))
    }

    @Test fun matchRanks() {
        assertEquals(0, PlaceRanking.matchRank(place("Amersfoort", "Amersfoort, Netherlands"), "amer"))
        assertEquals(1, PlaceRanking.matchRank(place("Palm Beach Gardens", "Palm Beach Gardens, FL, USA"), "gard"))
        assertEquals(2, PlaceRanking.matchRank(place("Samer", "62830 Samer, France"), "amer"))
        assertNull(PlaceRanking.matchRank(place("Moscow", "Moscow, Russia"), "ens"))
        assertEquals(2, PlaceRanking.matchRank(place("Guayaramerín", "Guayaramerín, Bolivia"), "ramerin"))
    }

    @Test fun fallsBackToApiMatches() {
        assertEquals(listOf("Moscow"), PlaceRanking.rank(listOf(place("Moscow", "Moscow, Russia")), "Moskau").map { it.longName })
    }
}

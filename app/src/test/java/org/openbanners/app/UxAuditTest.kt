package org.openbanners.app

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.openbanners.app.data.AppLinks
import org.openbanners.app.data.MapBbox
import org.openbanners.app.data.NominatimGeocoder
import org.openbanners.app.data.Place
import org.openbanners.app.data.PlaceRanking
import org.openbanners.app.data.PlaceSuggest
import org.openbanners.app.data.labelsWithKind

/** UX audit 2027-01-02: search suggestions, accent folding, duplicate place names, map links. */
class UxAuditTest {
    private fun place(id: String, name: String, type: String = "locality", banners: Int = 10, box: List<Double>? = null, address: String = name) =
        Place(id = id, shortName = name, longName = name, formattedAddress = address, type = type, numberOfBanners = banners,
            boundaryMinLatitude = box?.get(0), boundaryMaxLatitude = box?.get(1), boundaryMinLongitude = box?.get(2), boundaryMaxLongitude = box?.get(3))

    private val munich = place("munich-bfb4", "Munich", box = listOf(48.06, 48.25, 11.36, 11.72), address = "Munich, Germany")
    private val munichDistrict = place("munich-981f", "Munich", type = "administrative_area_level_3", box = listOf(47.9, 48.3, 11.38, 11.85), address = "Munich, Germany")
    private val newYork = place("new-york-1", "New York", box = listOf(40.47, 40.92, -74.26, -73.7), address = "New York, NY, USA")
    private val newYorkState = place("new-york-2", "New York", type = "administrative_area_level_1", box = listOf(40.4, 45.1, -79.8, -71.8), address = "New York, USA")
    private val bakony = place("bakonycsernye-1", "Bakonycsernye", address = "Bakonycsernye, Hungary")
    private val enschede = place("enschede-1", "Enschede", banners = 94, address = "Enschede, Netherlands")

    private fun suggest(places: Map<String, List<Place>>, hit: NominatimGeocoder.Hit?) =
        PlaceSuggest(places = { q -> places[q.lowercase()].orEmpty() }, geocode = { hit })

    @Test fun accentsAreFolded() {
        assertEquals("munchen", PlaceRanking.normalize("München"))
        assertEquals("sao paulo", PlaceRanking.normalize("São Paulo"))
        assertEquals(0, PlaceRanking.matchRank(place("sp", "São Paulo"), "sao paulo"))
    }

    @Test fun wordPrefixRanksAboveInnerSubstring() {
        val ranked = PlaceRanking.rank(listOf(bakony, place("nyc-x", "Nycklinge")), "nyc")
        assertEquals("Nycklinge", ranked.first().longName)
    }

    @Test fun geocoderSuggestsThePlaceContainingTheAnswer() = runTest {
        val s = suggest(mapOf("munich" to listOf(munichDistrict, munich)), NominatimGeocoder.Hit("Munich", 48.137, 11.575, 12))
        assertEquals("munich-bfb4", s.suggest("munchen", emptyList())?.id)
    }

    @Test fun nycOffersNewYorkOverAnInnerSubstringMatch() = runTest {
        val s = suggest(mapOf("new york" to listOf(newYorkState, newYork)), NominatimGeocoder.Hit("New York", 40.71, -74.0, 10))
        assertEquals("new-york-1", s.suggest("nyc", listOf(bakony))?.id)
    }

    @Test fun typoFindsTheCloseName() = runTest {
        val s = suggest(mapOf("ensc" to listOf(enschede)), null)
        assertEquals("enschede-1", s.suggest("enschde", emptyList())?.id)
    }

    @Test fun noSuggestionWhenAGoodMatchIsShown() = runTest {
        val s = suggest(mapOf("munich" to listOf(munich)), NominatimGeocoder.Hit("Munich", 48.137, 11.575, 12))
        assertNull(s.suggest("munich", listOf(munich)))
    }

    @Test fun countryLevelPicksTheCountry() {
        val nl = place("nl", "Netherlands", type = "country", box = listOf(50.7, 53.6, 3.3, 7.2))
        val ov = place("ov", "Overijssel", type = "administrative_area_level_1", box = listOf(52.1, 52.8, 5.8, 7.1))
        assertEquals("nl", PlaceSuggest.pick(listOf(ov, nl), 4)?.id)
        assertEquals("ov", PlaceSuggest.pick(listOf(ov, nl), 14)?.id)
    }

    @Test fun parsesNominatim() {
        val hit = NominatimGeocoder.parse("""[{"lat":"48.1371079","lon":"11.5753822","place_rank":12,"addresstype":"city","name":"Munich","display_name":"Munich, Bavaria, Germany"}]""")
        assertEquals(NominatimGeocoder.Hit("Munich", 48.1371079, 11.5753822, 12), hit)
        assertNull(NominatimGeocoder.parse("[]"))
    }

    @Test fun editDistance() {
        assertEquals(1, PlaceSuggest.distance("enschde", "enschede"))
        assertEquals(1, PlaceSuggest.distance("amsetrdam", "amsterdam"))
    }

    @Test fun samePlaceNamesGetTheirKind() {
        val city = place("hague-1", "The Hague")
        val muni = place("hague-2", "The Hague", type = "administrative_area_level_2")
        val kinds = mapOf("hague-1" to "City", "hague-2" to "Municipality")
        assertEquals(listOf("The Hague (City)", "The Hague (Municipality)"), labelsWithKind(listOf(city, muni), { it.shortName ?: it.name }) { kinds[it.id] })
    }

    @Test fun mapBbox() {
        assertEquals("11.36,48.06,11.72,48.25", MapBbox.of(munich))
        val box = MapBbox.parse("6.7,52.1,7,52.3")!!
        assertEquals(52.2, box.centerLat, 1e-9)
        assertNull(MapBbox.parse("7,52.3,6.7"))
        assertNull(MapBbox.parse("6.7,52.3,7,52.1"))
        assertNull(MapBbox.parse("a,b,c,d"))
        assertEquals(true, AppLinks.route("https://openbanners.org/map?bbox=6.7,52.1,7,52.3")?.startsWith("map?bbox=6.7"))
        assertEquals("map", AppLinks.route("https://openbanners.org/map?bbox=nonsense"))
        assertEquals("map", AppLinks.route("https://openbanners.org/map"))
    }
}

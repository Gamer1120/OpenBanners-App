package org.openbanners.app

import org.junit.Assert.assertEquals
import org.junit.Test
import org.openbanners.app.data.Place
import org.openbanners.app.data.ancestors
import org.openbanners.app.data.crumbLabels

/** The place screen's breadcrumb keeps every higher level, also when levels share a name (Michael 2027-01-02). */
class PlaceCrumbsTest {
    private val nl = Place(id = "netherlands-2585", longName = "Netherlands", type = "country")
    private val province = Place(id = "groningen-903f", longName = "Groningen", type = "administrative_area_level_1", parentPlace = nl)
    private val municipality = Place(id = "groningen-8374", longName = "Groningen", type = "administrative_area_level_2", parentPlace = province)
    private val city = Place(id = "groningen-9a3b", longName = "Groningen", type = "locality", parentPlace = municipality)
    private val kind: (Place) -> String? = { when (it.type) { "country" -> "Country"; "administrative_area_level_1" -> "Province"; "administrative_area_level_2" -> "Municipality"; "locality" -> "City"; else -> null } }

    @Test fun ancestorsCountryFirst() {
        assertEquals(listOf("netherlands-2585", "groningen-903f", "groningen-8374"), city.ancestors().map { it.id })
        assertEquals(emptyList<Place>(), nl.ancestors())
    }

    @Test fun sameNamedLevelsGetTheirKindInsteadOfBeingDropped() {
        assertEquals(
            listOf("Netherlands", "Groningen (Province)", "Groningen (Municipality)", "Groningen (City)"),
            crumbLabels(city.ancestors(), city, kind),
        )
    }

    @Test fun distinctNamesStayPlain() {
        val utrechtseHeuvelrug = Place(id = "uh", longName = "Utrechtse Heuvelrug", type = "administrative_area_level_2",
            parentPlace = Place(id = "utrecht-fdf7", longName = "Utrecht", type = "administrative_area_level_1", parentPlace = nl))
        assertEquals(listOf("Netherlands", "Utrecht", "Utrechtse Heuvelrug"), crumbLabels(utrechtseHeuvelrug.ancestors(), utrechtseHeuvelrug, kind))
    }
}

package org.openbanners.app.data

import java.text.Normalizer

/**
 * Website cityPlace.js getPlaceMatchRank / rankPlacesForQuery: orders the API's places for a typed query.
 * The API orders by banner count and also matches names in other languages and sub-places ("Ens" finds
 * Moscow), so places are judged only on the names shown.
 */
object PlaceRanking {
    private val MARKS = Regex("[\u0300-\u036f]")
    private val WORD_SPLIT = Regex("[^\\p{L}\\p{N}]+")

    fun normalize(value: String?): String = Normalizer.normalize(value ?: "", Normalizer.Form.NFD).replace(MARKS, "").lowercase()

    /** Last part of the formatted address ("Enschede, Netherlands" -> "netherlands"). */
    fun country(place: Place?): String = normalize(place?.formattedAddress?.split(",")?.last()).trim()

    /** 0 = a name starts with it, 1 = a word in a name does, 2 = somewhere inside a name, null = only a hidden name matched. */
    fun matchRank(place: Place, query: String): Int? {
        val needle = normalize(query).trim()
        if (needle.isEmpty()) return 0
        val names = listOfNotNull(place.shortName, place.longName, place.formattedAddress).filter { it.isNotEmpty() }.map(::normalize)
        if (names.any { it.startsWith(needle) }) return 0
        if (names.any { name -> name.split(WORD_SPLIT).any { it.startsWith(needle) } }) return 1
        return if (names.any { it.contains(needle) }) 2 else null
    }

    /** Best name match first, then [homeCountry] (from the last city), cities before regions, then banner count, then API order. */
    fun rank(places: List<Place>, query: String, homeCountry: String = ""): List<Place> {
        val entries = places.mapIndexed { i, p -> Triple(p, i, matchRank(p, query)) }
        val shown = entries.filter { it.third != null }
        // Nothing matches a shown name (e.g. "Moskau" for Moscow): keep the API's own matches.
        val pool = if (shown.isNotEmpty()) shown.map { Triple(it.first, it.second, it.third!!) } else entries.map { Triple(it.first, it.second, 3) }
        fun home(p: Place) = if (homeCountry.isNotEmpty() && country(p) == homeCountry) 0 else 1
        return pool.sortedWith(
            compareBy<Triple<Place, Int, Int>> { it.third }
                .thenBy { home(it.first) }
                .thenBy { if (it.first.type == "locality") 0 else 1 }
                .thenByDescending { it.first.numberOfBanners }
                .thenBy { it.second },
        ).map { it.first }
    }
}

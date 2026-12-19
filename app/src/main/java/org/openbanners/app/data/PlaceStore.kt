package org.openbanners.app.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import java.io.File

/** Places (countries, sub-places) with a small file cache so Explore works offline. */
class PlaceStore(private val dir: File, private val api: BannergressApi) {
    private fun file(key: String) = File(dir, "places-" + key.replace(Regex("[^A-Za-z0-9_-]"), "_") + ".json")

    suspend fun cached(key: String): List<Place>? = withContext(Dispatchers.IO) {
        runCatching { ApiJson.decodeFromString(ListSerializer(Place.serializer()), file(key).readText()) }.getOrNull()
    }

    suspend fun countries(): List<Place> = store("countries", api.places(type = "country"))
    suspend fun children(parentId: String): List<Place> = store("children-$parentId", api.places(parentPlaceId = parentId))
    /** Places for a typed search, ranked like the website (PlaceRanking); [homeCountry] from the last city. */
    suspend fun search(query: String, homeCountry: String = ""): List<Place> = PlaceRanking.rank(api.places(query = query), query, homeCountry)

    suspend fun place(id: String): Place? = cachedPlace(id) { true }

    /** A place with its parents; places cached before parents were kept are fetched again. */
    suspend fun withParents(id: String): Place? = cachedPlace(id) { it.parentPlace != null || it.type == "country" }

    /**
     * A cached place younger than [FRESH_MS] is used as is; an older one is fetched again so banner counts
     * don't drift apart between screens, and only used when that fails (offline).
     */
    private suspend fun cachedPlace(id: String, usable: (Place) -> Boolean): Place? {
        val key = "place-$id"
        val hit = cached(key)?.firstOrNull()?.takeIf(usable)
        val age = withContext(Dispatchers.IO) { System.currentTimeMillis() - file(key).lastModified() }
        if (hit != null && age in 0 until FRESH_MS) return hit
        return try { api.place(id).also { store(key, listOf(it)) } } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { hit ?: throw e }
    }

    private companion object { const val FRESH_MS = 60 * 60 * 1000L }

    /**
     * Your country / province / city: the locality of the nearest banners' start places that contains you
     * (website cityPlace.js resolveCityAt; Bannergress knows it, no reverse geocoder needed).
     */
    suspend fun chainAt(lat: Double, lng: Double, nearest: List<String?>): PlaceChain {
        var fallback: Place? = null
        for (id in nearest.filterNotNull().distinct().take(5)) {
            val place = runCatching { withParents(id) }.getOrNull() ?: continue
            if (fallback == null) fallback = place
            val city = generateSequence(place) { it.parentPlace }.firstOrNull { it.type == "locality" }
            if (city != null && city.contains(lat, lng)) return PlaceChain.of(place)
        }
        // Outside every nearby city (countryside): still offer the country and province.
        return fallback?.let { PlaceChain.of(it).copy(city = null) } ?: PlaceChain.EMPTY
    }

    private suspend fun store(key: String, list: List<Place>): List<Place> = withContext(Dispatchers.IO) {
        runCatching { dir.mkdirs(); file(key).writeText(ApiJson.encodeToString(ListSerializer(Place.serializer()), list)) }
        list
    }
}

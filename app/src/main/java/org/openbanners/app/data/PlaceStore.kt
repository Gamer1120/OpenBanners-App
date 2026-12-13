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
    suspend fun search(query: String): List<Place> = api.places(query = query)

    suspend fun place(id: String): Place? {
        cached("place-$id")?.firstOrNull()?.let { return it }
        return api.place(id).also { store("place-$id", listOf(it)) }
    }

    /** A place with its parents; places cached before parents were kept are fetched again. */
    suspend fun withParents(id: String): Place? {
        cached("place-$id")?.firstOrNull()?.takeIf { it.parentPlace != null || it.type == "country" }?.let { return it }
        return api.place(id).also { store("place-$id", listOf(it)) }
    }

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

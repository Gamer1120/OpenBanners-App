package org.openbanners.app.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * OpenStreetMap Nominatim, only for Search's "Did you mean …?" when Bannergress finds no place by that name
 * ("munchen", "nyc", "sao paulo"). Usage policy (operations.osmfoundation.org/policies/nominatim): an identifying
 * User-Agent (AppContainer's), at most one request per second, results cached, never called while typing
 * (only for a finished search).
 */
class NominatimGeocoder(
    private val http: OkHttpClient,
    private val base: String = "https://nominatim.openstreetmap.org",
    private val now: () -> Long = System::currentTimeMillis,
) {
    /** [rank]: Nominatim place_rank (4 country, 8 state, 12-16 city/municipality). */
    data class Hit(val name: String, val lat: Double, val lng: Double, val rank: Int)

    private val mutex = Mutex()
    private var lastRequest = 0L
    private val cache = object : LinkedHashMap<String, Hit?>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Hit?>?) = size > 100
    }

    /** null: no match (cached too) or the request failed (not cached, so a later search tries again). */
    suspend fun search(query: String): Hit? {
        val key = PlaceRanking.normalize(query).trim()
        if (key.length < 2) return null
        return mutex.withLock {
            if (cache.containsKey(key)) return@withLock cache[key]
            val wait = lastRequest + MIN_SPACING_MS - now()
            if (wait > 0) delay(wait)
            lastRequest = now()
            val url = "$base/search".toHttpUrl().newBuilder()
                .addQueryParameter("q", query.trim()).addQueryParameter("format", "jsonv2")
                .addQueryParameter("limit", "1").addQueryParameter("accept-language", "en")
                .build()
            val body = withContext(Dispatchers.IO) {
                runCatching {
                    http.newCall(Request.Builder().url(url).header("Accept", "application/json").build()).execute().use { r ->
                        if (r.isSuccessful) r.body?.string() else null
                    }
                }.getOrNull()
            } ?: return@withLock null
            val hit = parse(body)
            cache[key] = hit
            hit
        }
    }

    companion object {
        const val MIN_SPACING_MS = 1100L

        fun parse(body: String): Hit? {
            val first = runCatching { ApiJson.parseToJsonElement(body) as? JsonArray }.getOrNull()?.firstOrNull() as? JsonObject ?: return null
            fun s(k: String) = (first[k] as? JsonPrimitive)?.contentOrNull
            val lat = s("lat")?.toDoubleOrNull() ?: return null
            val lng = s("lon")?.toDoubleOrNull() ?: return null
            val name = s("name")?.takeIf { it.isNotBlank() } ?: s("display_name")?.substringBefore(',')?.trim() ?: return null
            return Hit(name, lat, lng, (first["place_rank"] as? JsonPrimitive)?.intOrNull ?: 16)
        }
    }
}

/**
 * Search's "Did you mean X?": a Bannergress place for a query that found no (good) place. First typos, from the
 * places that start like the query ("enschde" → Enschede); then the geocoder, with the Bannergress place whose
 * area contains its answer ("munchen" → Munich, "nyc" → New York).
 */
class PlaceSuggest(
    private val places: suspend (String) -> List<Place>,
    private val geocode: suspend (String) -> NominatimGeocoder.Hit?,
    /** Places around a point when no place of that name contains it (PlaceStore.chainAt via the nearest banners). */
    private val around: suspend (Double, Double) -> Place? = { _, _ -> null },
) {
    suspend fun suggest(query: String, shown: List<Place>): Place? {
        val q = PlaceRanking.normalize(query).trim()
        if (q.length < 3) return null
        // A good match is already listed: nothing to suggest.
        if (shown.any { (PlaceRanking.matchRank(it, query) ?: 3) <= 1 }) return null
        val shownIds = shown.map { it.id }.toSet()
        typo(q)?.let { if (it.id !in shownIds) return it }
        val hit = geocode(query) ?: return null
        val candidates = runCatching { places(hit.name) }.getOrDefault(emptyList()).filter { it.contains(hit.lat, hit.lng) }
        val best = pick(candidates, hit.rank) ?: runCatching { around(hit.lat, hit.lng) }.getOrNull()
        return best?.takeIf { it.id !in shownIds }
    }

    private suspend fun typo(q: String): Place? {
        if (q.length < 5) return null
        val prefix = q.take(4)
        val found = runCatching { places(prefix) }.getOrDefault(emptyList())
        val limit = if (q.length >= 8) 2 else 1
        return found.mapNotNull { p ->
            val d = listOfNotNull(p.shortName, p.longName).map { distance(q, PlaceRanking.normalize(it)) }.minOrNull() ?: return@mapNotNull null
            if (d <= limit) p to d else null
        }.sortedWith(compareBy<Pair<Place, Int>> { it.second }.thenByDescending { it.first.numberOfBanners }).firstOrNull()?.first
    }

    companion object {
        /** The place of the geocoder's level: a country for a country, else the smallest area, cities first. */
        fun pick(containing: List<Place>, rank: Int): Place? {
            if (containing.isEmpty()) return null
            if (rank <= 4) containing.firstOrNull { it.type == "country" }?.let { return it }
            if (rank <= 8) containing.firstOrNull { it.type == "administrative_area_level_1" }?.let { return it }
            fun area(p: Place) = ((p.boundaryMaxLatitude ?: 0.0) - (p.boundaryMinLatitude ?: 0.0)) * ((p.boundaryMaxLongitude ?: 0.0) - (p.boundaryMinLongitude ?: 0.0))
            return containing.sortedWith(compareBy<Place> { if (it.type == "locality") 0 else 1 }.thenBy { area(it) }).first()
        }

        /** Damerau-Levenshtein (optimal string alignment) distance. */
        fun distance(a: String, b: String): Int {
            val d = Array(a.length + 1) { IntArray(b.length + 1) }
            for (i in 0..a.length) d[i][0] = i
            for (j in 0..b.length) d[0][j] = j
            for (i in 1..a.length) for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                d[i][j] = minOf(d[i - 1][j] + 1, d[i][j - 1] + 1, d[i - 1][j - 1] + cost)
                if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) d[i][j] = minOf(d[i][j], d[i - 2][j - 2] + 1)
            }
            return d[a.length][b.length]
        }
    }
}

package org.openbanners.app.data

import org.openbanners.app.i18n.t
import org.openbanners.app.i18n.tn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import org.openbanners.app.i18n.tk

/** [code]: the passphrase service's error code ("export_limit", "not_verified", "sync_off" …); [data]: its whole error body. */
class ApiException(val status: Int, message: String, val code: String? = null, val data: kotlinx.serialization.json.JsonObject? = null) : IOException(message)

/**
 * Bannergress requests are spaced out (at most [maxConcurrent] at a time and one start per [minSpacingMs]):
 * the app browses like one website visitor and never crawls.
 */
class RateLimiter(private val maxConcurrent: Int = 3, private val minSpacingMs: Long = 150, private val clock: () -> Long = System::currentTimeMillis) {
    private val permits = Semaphore(maxConcurrent)
    private val spacing = Mutex()
    private var lastStart = 0L

    suspend fun <T> run(block: suspend () -> T): T = permits.withPermit {
        spacing.withLock {
            val wait = lastStart + minSpacingMs - clock()
            if (wait > 0) delay(wait)
            lastStart = clock()
        }
        block()
    }
}

/** Sort options of the website's list pages (orderBy + orderDirection go straight to /bnrs). */
enum class BannerSort(val label: String, val orderBy: String, val direction: String, val needsLocation: Boolean = false, val listsOnly: Boolean = false, val searchOnly: Boolean = false, val efficiency: Boolean = false) {
    RELEVANCE(tk("Best match"), "relevance", "DESC", searchOnly = true),
    ADDED_DESC(tk("Recently added"), "listAdded", "DESC", listsOnly = true),
    ADDED_ASC(tk("Added longest ago"), "listAdded", "ASC", listsOnly = true),
    CLOSEST(tk("Closest first"), "proximityStartPoint", "ASC", needsLocation = true),
    FURTHEST(tk("Furthest first"), "proximityStartPoint", "DESC", needsLocation = true),
    CREATED_DESC(tk("Newest first"), "created", "DESC"),
    CREATED_ASC(tk("Oldest first"), "created", "ASC"),
    TITLE_ASC(tk("A–Z"), "title", "ASC"),
    TITLE_DESC(tk("Z–A"), "title", "DESC"),
    MISSIONS_DESC(tk("Most missions"), "numberOfMissions", "DESC"),
    MISSIONS_ASC(tk("Fewest missions"), "numberOfMissions", "ASC"),
    LENGTH_ASC(tk("Shortest first"), "lengthMeters", "ASC"),
    LENGTH_DESC(tk("Longest first"), "lengthMeters", "DESC"),
    /**
     * Missions per km, sorted by Bannergress (bannergress/backend#498, like the website since 2026-12-28). A length of 0
     * counts as infinitely efficient (first in DESC); banners without a length come last in both directions.
     */
    EFFICIENCY_DESC(tk("Most missions per km"), "efficiency", "DESC", efficiency = true),
    EFFICIENCY_ASC(tk("Fewest missions per km"), "efficiency", "ASC", efficiency = true);
}

data class BannerQuery(
    val placeId: String? = null,
    val author: String? = null,
    val query: String? = null,
    val listType: ListType? = null,
    val sort: BannerSort = BannerSort.CREATED_DESC,
    val online: Boolean? = true,
    val near: Pair<Double, Double>? = null,
    val bounds: Bounds? = null,
    val limit: Int = 50,
    val offset: Int = 0,
    /** Send the sign-in along (list markers; Bannergress then also leaves out hidden banners). */
    val authenticate: Boolean = false,
) {
    data class Bounds(val minLat: Double, val maxLat: Double, val minLng: Double, val maxLng: Double)

    /** Stable cache key for a result page. */
    fun cacheKey(): String = listOfNotNull(
        placeId?.let { "p=$it" }, author?.let { "a=$it" }, query?.let { "q=$it" }, listType?.let { "l=${it.api}" },
        "s=${sort.name}", online?.let { "o=$it" }, if (authenticate) "auth" else null, near?.let { "n=%.2f,%.2f".format(it.first, it.second) }, "off=$offset",
    ).joinToString("&")

    fun toUrl(base: String = BannerLinks.API): HttpUrl {
        val b = "$base/bnrs".toHttpUrl().newBuilder()
        placeId?.let { b.addQueryParameter("placeId", it) }
        author?.let { b.addQueryParameter("author", it) }
        query?.takeIf { it.isNotBlank() }?.let { b.addQueryParameter("query", prefixQuery(it)) }
        listType?.let { b.addQueryParameter("listTypes", it.api) }
        bounds?.let {
            // Rounded outwards to about 100 m (see roundBounds), so the area's centre never gives away where you are.
            val r = roundBounds(it, near)
            b.addQueryParameter("minLatitude", r[0])
            b.addQueryParameter("maxLatitude", r[1])
            b.addQueryParameter("minLongitude", r[2])
            b.addQueryParameter("maxLongitude", r[3])
        }
        b.addQueryParameter("orderBy", sort.orderBy)
        b.addQueryParameter("orderDirection", sort.direction)
        if (sort.needsLocation || near != null) {
            near?.let {
                // Rounded to 3 decimals (about 100 m): plenty to sort by distance, and Bannergress never gets the exact spot.
                b.addQueryParameter("proximityLatitude", roundCoordinate(it.first))
                b.addQueryParameter("proximityLongitude", roundCoordinate(it.second))
            }
        }
        online?.let { b.addQueryParameter("online", it.toString()) }
        b.addQueryParameter("limit", limit.toString())
        b.addQueryParameter("offset", offset.toString())
        return b.build()
    }

    companion object {
        /** A coordinate rounded to 3 decimals (about 100 m), as sent for sorting by distance. */
        fun roundCoordinate(value: Double): String = plain(java.math.BigDecimal(value).setScale(3, java.math.RoundingMode.HALF_UP))

        private fun plain(d: java.math.BigDecimal): String = d.stripTrailingZeros().let { if (it.scale() < 1) it.setScale(1) else it }.toPlainString()

        /**
         * The map area as sent to Bannergress: min latitude, max latitude, min longitude, max longitude, rounded
         * outwards to 3 decimals (about 100 m), so the area always covers what's on screen and no banners are lost.
         *
         * Right after "Near me" the map's centre is your position. So when the centre is known, the limits are worked
         * out from the centre rounded to 3 decimals (as sent for sorting by distance) plus the distances to the edges
         * and half a grid step: two positions that round to the same point give the same area, and the area reveals
         * no more than that rounded point.
         */
        fun roundBounds(bounds: Bounds, center: Pair<Double, Double>? = null): List<String> {
            val step = java.math.BigDecimal("0.0005")
            fun floor(d: java.math.BigDecimal) = d.setScale(3, java.math.RoundingMode.FLOOR)
            fun ceil(d: java.math.BigDecimal) = d.setScale(3, java.math.RoundingMode.CEILING)
            fun clamp(d: java.math.BigDecimal, limit: Int): java.math.BigDecimal {
                val l = java.math.BigDecimal(limit)
                return d.min(l).max(l.negate())
            }
            val c = center?.takeIf { (lat, lng) -> lat in bounds.minLat..bounds.maxLat && lng in bounds.minLng..bounds.maxLng }
            val (minLat, maxLat, minLng, maxLng) = if (c == null) {
                listOf(floor(java.math.BigDecimal(bounds.minLat)), ceil(java.math.BigDecimal(bounds.maxLat)), floor(java.math.BigDecimal(bounds.minLng)), ceil(java.math.BigDecimal(bounds.maxLng)))
            } else {
                val lat = java.math.BigDecimal(c.first).setScale(3, java.math.RoundingMode.HALF_UP)
                val lng = java.math.BigDecimal(c.second).setScale(3, java.math.RoundingMode.HALF_UP)
                listOf(
                    floor(lat - java.math.BigDecimal(c.first - bounds.minLat) - step),
                    ceil(lat + java.math.BigDecimal(bounds.maxLat - c.first) + step),
                    floor(lng - java.math.BigDecimal(c.second - bounds.minLng) - step),
                    ceil(lng + java.math.BigDecimal(bounds.maxLng - c.second) + step),
                )
            }
            return listOf(plain(clamp(minLat, 90)), plain(clamp(maxLat, 90)), plain(clamp(minLng, 180)), plain(clamp(maxLng, 180)))
        }

        /** Same as the website's toPrefixQuery: ASCII queries match as a prefix ("amsterdam ri" -> "amsterdam ri*"). */
        fun prefixQuery(query: String): String {
            val trimmed = query.trim()
            return if (trimmed.isEmpty() || trimmed.endsWith("*") || trimmed.any { it.code > 0x7f }) trimmed else "$trimmed*"
        }
    }
}

class BannergressApi(
    private val http: OkHttpClient,
    private val tokens: suspend () -> String?,
    private val base: String = BannerLinks.API,
    private val limiter: RateLimiter = RateLimiter(),
) {
    suspend fun banners(query: BannerQuery, authenticated: Boolean = query.listType != null): List<BannerSummary> {
        val body = get(query.toUrl(base), authenticated || query.authenticate || query.listType != null)
        return ApiJson.decodeFromString(ListSerializer(BannerSummary.serializer()), body)
    }

    /** Banners whose event is on at [nowIso], newest first: the Mission Day planner's "Active Mission Days" (as on the Bannergress home page). */
    suspend fun activeEvents(nowIso: String): List<BannerSummary> {
        val url = "$base/bnrs".toHttpUrl().newBuilder()
            .addQueryParameter("minEventTimestamp", nowIso)
            .addQueryParameter("maxEventTimestamp", nowIso)
            .addQueryParameter("orderBy", "created")
            .addQueryParameter("orderDirection", "DESC")
            .addQueryParameter("online", "true")
            .addQueryParameter("limit", "50")
            .build()
        return ApiJson.decodeFromString(ListSerializer(BannerSummary.serializer()), get(url, false))
    }

    suspend fun banner(id: String): BannerDetail = bannerSignedIn(id).first

    /** The banner, and whether it was asked for with a sign-in (only then does a missing listType mean "on no list"). */
    suspend fun bannerSignedIn(id: String): Pair<BannerDetail, Boolean> {
        val url = "$base/bnrs/".toHttpUrl().newBuilder().addPathSegment(id).build()
        val signedIn = tokens() != null
        return ApiJson.decodeFromString(BannerDetail.serializer(), get(url, true)) to signedIn
    }

    /** /places; a [query] is sent like the website's search (SearchResults.jsx): collapsePlaces, limit 100, offset 0. */
    suspend fun places(query: String? = null, type: String? = null, parentPlaceId: String? = null): List<Place> {
        val b = "$base/places".toHttpUrl().newBuilder().addQueryParameter("used", "true")
        query?.let { b.addQueryParameter("collapsePlaces", "true").addQueryParameter("query", it).addQueryParameter("limit", "100").addQueryParameter("offset", "0") }
        type?.let { b.addQueryParameter("type", it) }
        parentPlaceId?.let { b.addQueryParameter("parentPlaceId", it) }
        return ApiJson.decodeFromString(ListSerializer(Place.serializer()), get(b.build(), false))
    }

    suspend fun place(id: String): Place {
        val url = "$base/places/".toHttpUrl().newBuilder().addPathSegment(id).build()
        return ApiJson.decodeFromString(Place.serializer(), get(url, false))
    }

    suspend fun agentName(): String? {
        val body = get("$base/user".toHttpUrl(), true, requireAuth = true)
        return ApiJson.decodeFromString(BannergressUser.serializer(), body).agent?.name?.trim()?.takeIf { it.isNotEmpty() }
    }

    suspend fun setListType(bannerId: String, listType: ListType) {
        val url = "$base/bnrs/".toHttpUrl().newBuilder().addPathSegment(bannerId).addPathSegment("settings").build()
        val json = buildJsonObject { put("listType", listType.api) }.toString()
        send(Request.Builder().url(url).post(json.toRequestBody(JSON)), requireAuth = true)
    }

    /** Raw rate-limited GET (Banner Together builds its own /bnrs queries, like the website). */
    suspend fun getRaw(url: HttpUrl, authenticate: Boolean, requireAuth: Boolean = false): String = get(url, authenticate, requireAuth)

    private suspend fun get(url: HttpUrl, authenticate: Boolean, requireAuth: Boolean = false): String =
        send(Request.Builder().url(url).get(), authenticate, requireAuth)

    private suspend fun send(builder: Request.Builder, authenticate: Boolean = true, requireAuth: Boolean = false): String {
        val token = if (authenticate) tokens() else null
        if (requireAuth && token == null) throw ApiException(401, t("Authenticate with Bannergress first."))
        token?.let { builder.header("Authorization", "Bearer $it") }
        builder.header("Accept", "application/json")
        val request = builder.build()
        return limiter.run {
            withContext(Dispatchers.IO) {
                var attempt = 0
                while (true) {
                    http.newCall(request).execute().use { response ->
                        val text = response.body?.string().orEmpty()
                        if (response.isSuccessful) return@withContext text
                        // Same as the website: one retry on gateway errors.
                        if (response.code in setOf(502, 503, 504) && attempt == 0 && request.method == "GET") {
                            attempt++
                        } else {
                            // Without a token a 401/403 means "sign in first" (e.g. banners by an agent), not an expired sign-in.
                            val loginRequired = token == null && (response.code == 401 || response.code == 403)
                            throw ApiException(response.code, when (response.code) {
                                404 -> t("Banner not found.")
                                // Without a token it isn't an expired sign-in: Bannergress needs one (e.g. banners by an agent).
                                401, 403 -> if (token == null) t("Authenticate with Bannergress first.") else t("Your Bannergress sign-in expired. Sign in again.")
                                429 -> t("Bannergress asks to slow down. Try again in a minute.")
                                else -> t("Bannergress answered {status}.", "status" to response.code)
                            }, if (loginRequired) LOGIN_REQUIRED else null)
                        }
                    }
                    delay(1000)
                }
                @Suppress("UNREACHABLE_CODE")
                ""
            }
        }
    }

    companion object {
        val JSON = "application/json".toMediaType()
        /** ApiException.code of a 401/403 sent without a sign-in: the list needs one ("Sign in to see banners by this agent"). */
        const val LOGIN_REQUIRED = "login_required"
    }
}

/** OpenBanners' own service (passphrases, notes, settings): https://openbanners.org/_openbanners/passphrases/v1. */
class OpenBannersApi(
    private val http: OkHttpClient,
    private val tokens: suspend () -> String?,
    private val base: String = BannerLinks.SITE + "/_openbanners/passphrases/v1",
) {
    suspend fun passphrases(bannerId: String): PassphraseListing =
        ApiJson.decodeFromString(PassphraseListing.serializer(), call("/banners/" + BannerLinks.encodeSegment(bannerId)))

    suspend fun vote(answerId: Long, vote: String?): PassphraseListing {
        val body = buildJsonObject { if (vote == null) put("vote", JsonNull) else put("vote", vote) }.toString()
        return ApiJson.decodeFromString(PassphraseListing.serializer(), call("/answers/$answerId/vote", "POST", body))
    }

    suspend fun submitAnswer(bannerId: String, missionId: String, stepIndex: Int, text: String): String {
        val body = """{"answers":[{"missionId":${ApiJson.encodeToString(kotlinx.serialization.serializer<String>(), missionId)},"stepIndex":$stepIndex,"kind":"text","text":${ApiJson.encodeToString(kotlinx.serialization.serializer<String>(), text)}}]}"""
        return call("/banners/" + BannerLinks.encodeSegment(bannerId) + "/answers", "POST", body)
    }

    suspend fun note(bannerId: String): NoteResponse =
        ApiJson.decodeFromString(NoteResponse.serializer(), call("/notes/banners/" + BannerLinks.encodeSegment(bannerId)))

    suspend fun saveNote(bannerId: String, text: String): NoteResponse {
        val body = buildJsonObject { put("text", text) }.toString()
        return ApiJson.decodeFromString(NoteResponse.serializer(), call("/notes/banners/" + BannerLinks.encodeSegment(bannerId), "POST", body))
    }

    /** Any call to the passphrase service (path below /_openbanners/passphrases/v1); throws ApiException with the server's message. */
    suspend fun call(path: String, method: String = "GET", body: String? = null, authenticate: Boolean = true): String = withContext(Dispatchers.IO) {
        val token = if (authenticate) tokens() else null
        val builder = Request.Builder().url(base + path).header("Accept", "application/json")
        token?.let { builder.header("Authorization", "Bearer $it") }
        // POST /export (and any other POST/PUT without data) still needs a body for OkHttp; the server reads it as none.
        val rb: RequestBody? = body?.toRequestBody(BannergressApi.JSON) ?: if (method == "POST" || method == "PUT") ByteArray(0).toRequestBody(null) else null
        builder.method(method, rb)
        http.newCall(builder.build()).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val obj = runCatching { ApiJson.parseToJsonElement(text) as? kotlinx.serialization.json.JsonObject }.getOrNull()
                val str = { k: String -> (obj?.get(k) as? kotlinx.serialization.json.JsonPrimitive)?.takeIf { it.isString }?.content }
                throw ApiException(response.code, str("message") ?: org.openbanners.app.i18n.t("Couldn't reach the passphrase service."), str("error"), obj)
            }
            text
        }
    }
}

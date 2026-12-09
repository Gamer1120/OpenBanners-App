package org.openbanners.app.data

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

class ApiException(val status: Int, message: String) : IOException(message)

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
enum class BannerSort(val label: String, val orderBy: String, val direction: String, val needsLocation: Boolean = false, val listsOnly: Boolean = false, val searchOnly: Boolean = false) {
    RELEVANCE("Best match", "relevance", "DESC", searchOnly = true),
    ADDED_DESC("Recently added", "listAdded", "DESC", listsOnly = true),
    ADDED_ASC("Added longest ago", "listAdded", "ASC", listsOnly = true),
    CLOSEST("Closest first", "proximityStartPoint", "ASC", needsLocation = true),
    FURTHEST("Furthest first", "proximityStartPoint", "DESC", needsLocation = true),
    CREATED_DESC("Newest banners", "created", "DESC"),
    CREATED_ASC("Oldest banners", "created", "ASC"),
    TITLE_ASC("A–Z", "title", "ASC"),
    TITLE_DESC("Z–A", "title", "DESC"),
    MISSIONS_DESC("Most missions", "numberOfMissions", "DESC"),
    MISSIONS_ASC("Fewest missions", "numberOfMissions", "ASC"),
    LENGTH_ASC("Shortest first", "lengthMeters", "ASC"),
    LENGTH_DESC("Longest first", "lengthMeters", "DESC"),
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
) {
    data class Bounds(val minLat: Double, val maxLat: Double, val minLng: Double, val maxLng: Double)

    /** Stable cache key for a result page. */
    fun cacheKey(): String = listOfNotNull(
        placeId?.let { "p=$it" }, author?.let { "a=$it" }, query?.let { "q=$it" }, listType?.let { "l=${it.api}" },
        "s=${sort.name}", online?.let { "o=$it" }, near?.let { "n=%.2f,%.2f".format(it.first, it.second) }, "off=$offset",
    ).joinToString("&")

    fun toUrl(base: String = BannerLinks.API): HttpUrl {
        val b = "$base/bnrs".toHttpUrl().newBuilder()
        placeId?.let { b.addQueryParameter("placeId", it) }
        author?.let { b.addQueryParameter("author", it) }
        query?.takeIf { it.isNotBlank() }?.let { b.addQueryParameter("query", prefixQuery(it)) }
        listType?.let { b.addQueryParameter("listTypes", it.api) }
        bounds?.let {
            b.addQueryParameter("minLatitude", it.minLat.toString())
            b.addQueryParameter("maxLatitude", it.maxLat.toString())
            b.addQueryParameter("minLongitude", it.minLng.toString())
            b.addQueryParameter("maxLongitude", it.maxLng.toString())
        }
        b.addQueryParameter("orderBy", sort.orderBy)
        b.addQueryParameter("orderDirection", sort.direction)
        if (sort.needsLocation || near != null) {
            near?.let {
                b.addQueryParameter("proximityLatitude", it.first.toString())
                b.addQueryParameter("proximityLongitude", it.second.toString())
            }
        }
        online?.let { b.addQueryParameter("online", it.toString()) }
        b.addQueryParameter("limit", limit.toString())
        b.addQueryParameter("offset", offset.toString())
        return b.build()
    }

    companion object {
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
        val body = get(query.toUrl(base), authenticated || query.listType != null)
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

    suspend fun banner(id: String): BannerDetail {
        val url = "$base/bnrs/".toHttpUrl().newBuilder().addPathSegment(id).build()
        return ApiJson.decodeFromString(BannerDetail.serializer(), get(url, true))
    }

    suspend fun places(query: String? = null, type: String? = null, parentPlaceId: String? = null): List<Place> {
        val b = "$base/places".toHttpUrl().newBuilder().addQueryParameter("used", "true")
        query?.let { b.addQueryParameter("collapsePlaces", "true").addQueryParameter("query", it) }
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

    private suspend fun get(url: HttpUrl, authenticate: Boolean, requireAuth: Boolean = false): String =
        send(Request.Builder().url(url).get(), authenticate, requireAuth)

    private suspend fun send(builder: Request.Builder, authenticate: Boolean = true, requireAuth: Boolean = false): String {
        val token = if (authenticate) tokens() else null
        if (requireAuth && token == null) throw ApiException(401, "Sign in with Bannergress first.")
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
                            throw ApiException(response.code, when (response.code) {
                                404 -> "Not found on Bannergress."
                                401, 403 -> "Bannergress refused the sign-in. Sign in again."
                                429 -> "Bannergress asks to slow down. Try again in a minute."
                                else -> "Bannergress answered ${response.code}."
                            })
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
        val rb: RequestBody? = body?.toRequestBody(BannergressApi.JSON)
        builder.method(method, rb)
        http.newCall(builder.build()).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val message = runCatching {
                    ApiJson.parseToJsonElement(text).let { (it as? kotlinx.serialization.json.JsonObject)?.get("message")?.toString()?.trim('"') }
                }.getOrNull()
                throw ApiException(response.code, message ?: "Couldn't reach the passphrase service.")
            }
            text
        }
    }
}

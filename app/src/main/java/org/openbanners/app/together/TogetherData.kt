package org.openbanners.app.together

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.openbanners.app.data.ApiException
import org.openbanners.app.data.BannerLinks
import org.openbanners.app.i18n.t
import java.io.File

/** A participant's private list membership for one place (website: fetchBannerTogetherMembership). */
data class Membership(val capturedAt: String, val lists: LiveLists)

class AuthRequiredException(message: String) : TogetherException(message, "AUTH_REQUIRED")

/**
 * Port of the website's src/bannerTogetherData.js: the public place catalog (every banner of the place, by title)
 * and the signed-in user's To do / Done / Hidden IDs in that place, both paged 100 at a time from Bannergress
 * (first page alone, then windows of 4 pages), through the app's rate-limited [get].
 */
class TogetherData(
    private val get: suspend (url: HttpUrl, authenticate: Boolean) -> String,
    private val apiBase: String = BannerLinks.API,
) {
    private fun catalogUrl(placeId: String, offset: Int): HttpUrl = (apiBase + "/bnrs").toHttpUrl().newBuilder()
        .addQueryParameter("placeId", placeId)
        .addQueryParameter("orderBy", "title")
        .addQueryParameter("orderDirection", "ASC")
        .addQueryParameter("limit", PAGE_SIZE.toString())
        .addQueryParameter("offset", offset.toString())
        .apply { CATALOG_ATTRIBUTES.forEach { addQueryParameter("attributes", it) } }
        .build()

    private fun membershipUrl(placeId: String, offset: Int, listType: String): HttpUrl = (apiBase + "/bnrs").toHttpUrl().newBuilder()
        .addQueryParameter("placeId", placeId)
        .addQueryParameter("listTypes", listType)
        .addQueryParameter("orderBy", "listAdded")
        .addQueryParameter("orderDirection", "DESC")
        .addQueryParameter("limit", PAGE_SIZE.toString())
        .addQueryParameter("offset", offset.toString())
        .addQueryParameter("attributes", "id")
        .addQueryParameter("attributes", "listType")
        .build()

    /** fetchBannerTogetherPages: page 0, then windows of [PAGE_CONCURRENCY] pages until a short page. */
    private suspend fun pages(request: suspend (offset: Int) -> JsonArray, onPage: (JsonArray, Int) -> Unit) = coroutineScope {
        var next = 0
        var window = 1
        while (true) {
            val offsets = (0 until window).map { next + it * PAGE_SIZE }.filter { it <= MAX_BANNERS }
            if (offsets.isEmpty()) throw TogetherException(t("Banner Together pagination exceeded the safe page limit."))
            val results = offsets.map { offset -> async { offset to runCatching { request(offset) } } }
            for (deferred in results) {
                val (offset, result) = deferred.await()
                val page = result.getOrElse { e ->
                    results.forEach { it.cancel() }
                    throw e
                }
                if (page.size > PAGE_SIZE) throw TogetherException(t("Bannergress returned an invalid Banner Together page."))
                onPage(page, offset)
                if (page.size < PAGE_SIZE) {
                    results.forEach { it.cancel() }
                    return@coroutineScope
                }
                next = offset + PAGE_SIZE
            }
            window = PAGE_CONCURRENCY
        }
    }

    suspend fun fetchCatalog(placeId: String, onPage: (List<CatalogBanner>) -> Unit = {}): List<CatalogBanner> {
        val byId = LinkedHashMap<String, CatalogBanner>()
        pages({ offset ->
            val text = try {
                get(catalogUrl(placeId, offset), false)
            } catch (e: ApiException) {
                throw TogetherException(t("Bannergress could not load the place banner catalog."))
            }
            (runCatching { Js.parse(text) }.getOrNull() as? JsonArray) ?: throw TogetherException(t("Bannergress returned an unexpected banner catalog."))
        }) { page, offset ->
            if (offset >= MAX_BANNERS && page.isNotEmpty()) throw TogetherException(t("The place banner catalog exceeded the safe page limit."))
            page.forEach { element -> catalogBanner(element as? JsonObject)?.let { byId[it.id] = it } }
            // Progress only (the room compares once the catalog is ready): sorting ~14,000 titles after each of
            // ~140 pages of a big country kept the main thread busy, so the list is sorted once at the end.
            onPage(byId.values.toList())
        }
        return withContext(Dispatchers.Default) { sortCatalog(byId.values) }
    }

    suspend fun fetchMembership(placeId: String, onProgress: (Int) -> Unit = {}): Membership = coroutineScope {
        val listTypeById = LinkedHashMap<String, String>()
        PRIVATE_LIST_TYPES.map { listType ->
            async {
                pages({ offset ->
                    val text = try {
                        get(membershipUrl(placeId, offset, listType), true)
                    } catch (e: ApiException) {
                        if (e.status == 401 || e.status == 403) throw AuthRequiredException(t("Authenticate with Bannergress to compare banner lists."))
                        throw TogetherException(t("Bannergress could not load the private banner lists."))
                    }
                    (runCatching { Js.parse(text) }.getOrNull() as? JsonArray) ?: throw TogetherException(t("Bannergress returned unexpected private list data."))
                }) { page, offset ->
                    if (offset >= MAX_BANNERS && page.isNotEmpty()) throw TogetherException(t("The private banner lists exceeded the safe page limit."))
                    synchronized(listTypeById) {
                        page.forEach { element ->
                            val o = element as? JsonObject ?: return@forEach
                            val id = Js.string(o["id"])?.takeIf { it.isNotEmpty() } ?: return@forEach
                            val returned = when (val lt = Js.string(o["listType"])) { "hide" -> "blacklist"; in PRIVATE_LIST_TYPES -> lt; else -> null }
                            if (returned != null && returned != listType) throw TogetherException(t("Bannergress returned overlapping private list memberships. Refresh and try again."))
                            val previous = listTypeById[id]
                            if (previous != null && previous != listType) throw TogetherException(t("Bannergress returned overlapping private list memberships. Refresh and try again."))
                            listTypeById[id] = listType
                            if (listTypeById.size > MAX_BANNERS) throw TogetherException(t("The private banner lists exceeded the safe page limit."))
                        }
                        onProgress(listTypeById.size)
                    }
                }
            }
        }.awaitAll()
        val grouped = PRIVATE_LIST_TYPES.associateWith { type -> listTypeById.filterValues { it == type }.keys.sorted() }
        Membership(Js.isoString(System.currentTimeMillis()), LiveLists(grouped.getValue("todo"), grouped.getValue("done"), grouped.getValue("blacklist")))
    }

    companion object {
        const val PAGE_SIZE = 100
        const val PAGE_CONCURRENCY = 4
        /** Same as the website: big countries (United States ~14,000) load in ~150 pages; only a runaway guard. */
        const val MAX_BANNERS = 100000
        const val CACHE_TTL_MS = 4L * 60 * 60 * 1000
        val PRIVATE_LIST_TYPES = listOf("todo", "done", "blacklist")
        val CATALOG_ATTRIBUTES = listOf("id", "title", "picture", "numberOfMissions", "lengthMeters", "numberOfDisabledMissions", "formattedAddress")

        fun catalogBanner(o: JsonObject?): CatalogBanner? {
            val id = Js.string(o?.get("id"))?.takeIf { it.isNotEmpty() } ?: return null
            fun int(key: String) = Js.safeInteger(o!![key])?.takeIf { it >= 0 }
            return CatalogBanner(
                id = id,
                title = Js.string(o!!["title"]),
                picture = Js.string(o["picture"]),
                numberOfMissions = int("numberOfMissions")?.toInt(),
                lengthMeters = int("lengthMeters"),
                numberOfDisabledMissions = int("numberOfDisabledMissions")?.toInt(),
                formattedAddress = Js.string(o["formattedAddress"]),
            )
        }

        /** Title, then ID (localeCompare). */
        fun sortCatalog(banners: Collection<CatalogBanner>): List<CatalogBanner> {
            // Collation keys: one key per banner instead of a full collation per comparison (big catalogs).
            val collator = java.text.Collator.getInstance()
            return banners.map { Triple(collator.getCollationKey(it.title ?: ""), collator.getCollationKey(it.id), it) }
                .sortedWith { a, b -> a.first.compareTo(b.first).takeIf { it != 0 } ?: a.second.compareTo(b.second) }
                .map { it.third }
        }

        fun catalogToJson(banners: List<CatalogBanner>): List<Map<String, Any?>> = banners.map { b ->
            linkedMapOf<String, Any?>("id" to b.id).apply {
                b.title?.let { put("title", it) }
                b.picture?.let { put("picture", it) }
                b.numberOfMissions?.let { put("numberOfMissions", it) }
                b.lengthMeters?.let { put("lengthMeters", it) }
                b.numberOfDisabledMissions?.let { put("numberOfDisabledMissions", it) }
                b.formattedAddress?.let { put("formattedAddress", it) }
            }
        }
    }
}

/**
 * The website's localStorage caches (4 hours): the public place catalog, and the membership per account and place.
 * Kept as files; the membership cache is keyed by a SHA-256 of the account (agent name), like the website's account fingerprint.
 */
class TogetherCache(private val catalogDir: File, private val membershipDir: File) {
    private fun key(value: String) = Js.base64UrlEncode(LiveCrypto.sha256(Js.utf8(value)))

    private fun catalogFile(placeId: String) = File(catalogDir, "catalog-" + key(placeId) + ".json")
    private fun membershipFile(account: String, placeId: String) = File(membershipDir, "membership-" + key("account:" + account) + "-" + key(placeId) + ".json")

    private fun fresh(capturedAt: String?, now: Long): Boolean {
        val millis = Js.canonicalIsoMillis(capturedAt) ?: return false
        return millis - now <= LiveCrypto.FUTURE_TOLERANCE_MS && now - millis < TogetherData.CACHE_TTL_MS
    }

    suspend fun loadCatalog(placeId: String, now: Long = System.currentTimeMillis()): Pair<String, List<CatalogBanner>>? = withContext(Dispatchers.IO) {
        val file = catalogFile(placeId)
        runCatching {
            val o = Js.parse(file.readText()) as JsonObject
            val capturedAt = Js.string(o["capturedAt"])
            if (Js.string(o["placeId"]) != placeId || !fresh(capturedAt, now)) error("stale")
            capturedAt!! to TogetherData.sortCatalog((o["banners"] as JsonArray).mapNotNull { TogetherData.catalogBanner(it as? JsonObject) })
        }.getOrElse { file.delete(); null }
    }

    suspend fun saveCatalog(placeId: String, banners: List<CatalogBanner>, now: Long = System.currentTimeMillis()): String? = withContext(Dispatchers.IO) {
        val capturedAt = Js.isoString(now)
        runCatching {
            catalogDir.mkdirs()
            catalogFile(placeId).writeText(Js.stringify(linkedMapOf("version" to 1, "placeId" to placeId, "capturedAt" to capturedAt, "banners" to TogetherData.catalogToJson(banners))))
            capturedAt
        }.getOrNull()
    }

    suspend fun loadMembership(account: String, placeId: String, now: Long = System.currentTimeMillis()): Membership? = withContext(Dispatchers.IO) {
        val file = membershipFile(account, placeId)
        runCatching {
            val o = Js.parse(file.readText()) as JsonObject
            val capturedAt = Js.string(o["capturedAt"])
            if (Js.string(o["placeId"]) != placeId || !fresh(capturedAt, now)) error("stale")
            val lists = o["lists"] as JsonObject
            fun ids(key: String) = (lists[key] as JsonArray).map { Js.string(it) }
            Membership(capturedAt!!, LiveCrypto.normalizeLists(ids("todo"), ids("done"), ids("blacklist"), requireSorted = true))
        }.getOrElse { file.delete(); null }
    }

    suspend fun saveMembership(account: String, placeId: String, membership: Membership): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            membershipDir.mkdirs()
            membershipFile(account, placeId).writeText(Js.stringify(linkedMapOf("version" to 2, "placeId" to placeId, "capturedAt" to membership.capturedAt, "lists" to membership.lists.toJson())))
            true
        }.getOrDefault(false)
    }

    /** Sign-out: drop every cached private membership. */
    fun clearMemberships() {
        membershipDir.listFiles()?.forEach { it.delete() }
    }
}

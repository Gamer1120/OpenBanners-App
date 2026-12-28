package org.openbanners.app.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import org.openbanners.app.data.db.CacheDao
import org.openbanners.app.data.db.CachedBanner
import org.openbanners.app.data.db.CachedQuery

/** Cache-first access to banners: Room keeps everything that was shown, the network refreshes it. */
class BannerRepository(private val dao: CacheDao, private val api: BannergressApi) {

    suspend fun cachedPage(query: BannerQuery): List<BannerSummary>? {
        val cached = dao.query(query.cacheKey()) ?: return null
        val ids = ApiJson.decodeFromString(ListSerializer(String.serializer()), cached.idsJson)
        val byId = dao.banners(ids).associateBy { it.id }
        return ids.mapNotNull { id -> byId[id]?.let { decodeSummary(it) } }
    }

    suspend fun fetchPage(query: BannerQuery): List<BannerSummary> {
        val result = api.banners(query)
        storeSummaries(result)
        dao.putQuery(CachedQuery(query.cacheKey(), ApiJson.encodeToString(ListSerializer(String.serializer()), result.map { it.id }), System.currentTimeMillis()))
        return result
    }

    /** Map browsing: no per-page cache (the area changes all the time), but every banner is kept. */
    suspend fun fetchArea(query: BannerQuery): List<BannerSummary> = api.banners(query).also { storeSummaries(it) }

    private suspend fun storeSummaries(list: List<BannerSummary>) {
        if (list.isEmpty()) return
        val existing = dao.banners(list.map { it.id }).associateBy { it.id }
        val now = System.currentTimeMillis()
        dao.putBanners(list.map { b ->
            val old = existing[b.id]
            CachedBanner(
                id = b.id,
                summaryJson = ApiJson.encodeToString(BannerSummary.serializer(), b),
                detailJson = old?.detailJson,
                listType = b.listType ?: old?.listType,
                updatedAt = now,
                detailUpdatedAt = old?.detailUpdatedAt,
                lastOpenedAt = old?.lastOpenedAt,
            )
        })
    }

    suspend fun cachedDetail(id: String): BannerDetail? = dao.banner(id)?.detailJson?.let { decodeDetail(it) }

    suspend fun cachedSummary(id: String): BannerSummary? = dao.banner(id)?.let { decodeSummary(it) }

    /** Bumped by every list change made in the app, so a banner fetched before it can't put the old mark back. */
    private val listWrites = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val listWriteSeq = java.util.concurrent.atomic.AtomicLong()

    suspend fun fetchDetail(id: String): BannerDetail {
        val startedAt = listWriteSeq.get()
        val (detail, signedIn) = api.bannerSignedIn(id)
        val old = dao.banner(id)
        val now = System.currentTimeMillis()
        val changedMeanwhile = (listWrites[id] ?: -1) >= startedAt
        val listType = listTypeAfterFetch(detail.listType, old?.listType, signedIn, changedMeanwhile)
        dao.putBanners(listOf(CachedBanner(
            id = detail.id,
            summaryJson = ApiJson.encodeToString(BannerSummary.serializer(), detail.toSummary()),
            detailJson = ApiJson.encodeToString(BannerDetail.serializer(), detail),
            listType = listType,
            updatedAt = now,
            detailUpdatedAt = now,
            lastOpenedAt = now,
        )))
        return detail
    }

    fun recent(limit: Int = 20): Flow<List<BannerSummary>> = dao.recent(limit).map { list -> list.mapNotNull { decodeSummary(it) } }

    fun listTypeOf(id: String): Flow<ListType?> = dao.observeBanner(id).map { ListType.fromApi(it?.listType) }

    suspend fun setListType(id: String, listType: ListType) {
        listWrites[id] = listWriteSeq.getAndIncrement()
        api.setListType(id, listType)
        listWrites[id] = listWriteSeq.getAndIncrement()
        dao.setListType(id, if (listType == ListType.NONE) null else listType.api)
        dao.deleteQueries("l=")
        dao.deleteQueries("a=")
    }

    suspend fun clearAccountData() {
        dao.clearListTypes()
        dao.deleteQueries("l=")
        dao.deleteQueries("a=")
    }

    companion object {
        /**
         * The list mark to keep after fetching a banner, as the website does (bannergressSync.js): Bannergress leaves
         * listType out (or sends "none") for a banner on no list, so with a sign-in that clears the old mark. Without a
         * sign-in, or when the list was changed in the app while the request ran, the stored mark stays.
         */
        fun listTypeAfterFetch(fetched: String?, stored: String?, signedIn: Boolean, changedMeanwhile: Boolean): String? = when {
            changedMeanwhile -> stored
            !signedIn -> fetched?.takeIf { it != "none" } ?: stored
            fetched == null || fetched == "none" -> null
            else -> fetched
        }
    }

    private fun decodeSummary(c: CachedBanner): BannerSummary? =
        runCatching { ApiJson.decodeFromString(BannerSummary.serializer(), c.summaryJson).copy(listType = c.listType) }.getOrNull()

    private fun decodeDetail(json: String): BannerDetail? = runCatching { ApiJson.decodeFromString(BannerDetail.serializer(), json) }.getOrNull()
}

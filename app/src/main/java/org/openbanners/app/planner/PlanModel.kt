package org.openbanners.app.planner

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import org.openbanners.app.data.ApiJson
import org.openbanners.app.data.BannerDetail
import org.openbanners.app.data.BannerLinks
import org.openbanners.app.data.Format
import org.openbanners.app.i18n.I18n
import org.openbanners.app.i18n.t
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.text.NumberFormat
import java.util.Locale

/*
 * Mission Day plans, as the website keeps them (src/missionPlans.js, server/passphrases.mjs /plans):
 * missions picked from one or more banners in your own order. Anyone with the edit link changes it.
 */

@Serializable
data class PlanItem(
    val bannerId: String = "",
    val missionId: String,
    val done: Boolean = false,
    val reversed: Boolean = false,
)

/** The server's planOut(): opened with the read-only link, [id] is that link's id and [readOnly] is true. */
@Serializable
data class Plan(
    val id: String,
    val viewId: String? = null,
    val readOnly: Boolean = false,
    val title: String = "",
    val banners: List<String> = emptyList(),
    val items: List<PlanItem> = emptyList(),
    val version: Long = 0,
    val updatedAt: String? = null,
) {
    companion object {
        fun parse(json: String): Plan = ApiJson.decodeFromString(serializer(), json)
    }
}

/** One edit operation, sent as-is to POST /plans/<id> { ops } (same fields and order as the website). */
sealed class PlanOp {
    abstract fun toJson(): JsonObject

    data class Title(val title: String) : PlanOp() {
        override fun toJson() = buildJsonObject { put("op", "title"); put("title", title) }
    }
    data class AddBanner(val bannerId: String) : PlanOp() {
        override fun toJson() = buildJsonObject { put("op", "addBanner"); put("bannerId", bannerId) }
    }
    data class RemoveBanner(val bannerId: String) : PlanOp() {
        override fun toJson() = buildJsonObject { put("op", "removeBanner"); put("bannerId", bannerId) }
    }
    data class Add(val bannerId: String, val missionId: String, val index: Int? = null) : PlanOp() {
        override fun toJson() = buildJsonObject {
            put("op", "add"); put("bannerId", bannerId); put("missionId", missionId)
            index?.let { put("index", it) }
        }
    }
    data class Remove(val missionId: String) : PlanOp() {
        override fun toJson() = buildJsonObject { put("op", "remove"); put("missionId", missionId) }
    }
    data class Move(val missionId: String, val index: Int) : PlanOp() {
        override fun toJson() = buildJsonObject { put("op", "move"); put("missionId", missionId); put("index", index) }
    }
    data class Done(val missionId: String, val done: Boolean) : PlanOp() {
        override fun toJson() = buildJsonObject { put("op", "done"); put("missionId", missionId); put("done", done) }
    }
    data class Reverse(val missionId: String, val reversed: Boolean) : PlanOp() {
        override fun toJson() = buildJsonObject { put("op", "reverse"); put("missionId", missionId); put("reversed", reversed) }
    }

    companion object {
        fun body(ops: List<PlanOp>): String = buildJsonObject { putJsonArray("ops") { ops.forEach { add(it.toJson()) } } }.toString()
    }
}

/** The server's plan changes, applied locally so the screen follows at once (missionPlans.js applyOps). */
fun applyOps(plan: Plan, ops: List<PlanOp>): Plan {
    var title = plan.title
    val banners = plan.banners.toMutableList()
    var items = plan.items.toMutableList()
    fun at(missionId: String) = items.indexOfFirst { it.missionId == missionId }
    fun clamp(index: Int?, length: Int) = index?.coerceIn(0, length) ?: length
    for (change in ops) {
        when (change) {
            is PlanOp.Title -> title = change.title.trim().ifEmpty { title }
            is PlanOp.AddBanner -> if (change.bannerId !in banners) banners += change.bannerId
            is PlanOp.RemoveBanner -> {
                banners.removeAll { it == change.bannerId }
                items = items.filter { it.bannerId != change.bannerId }.toMutableList()
            }
            is PlanOp.Add -> if (at(change.missionId) == -1) {
                if (change.bannerId !in banners) banners += change.bannerId
                items.add(clamp(change.index, items.size), PlanItem(change.bannerId, change.missionId, done = false))
            }
            is PlanOp.Remove -> at(change.missionId).takeIf { it != -1 }?.let { items.removeAt(it) }
            is PlanOp.Move -> at(change.missionId).takeIf { it != -1 }?.let { from ->
                val item = items.removeAt(from)
                items.add(clamp(change.index, items.size), item)
            }
            is PlanOp.Done -> at(change.missionId).takeIf { it != -1 }?.let { items[it] = items[it].copy(done = change.done) }
            is PlanOp.Reverse -> at(change.missionId).takeIf { it != -1 }?.let { items[it] = items[it].copy(reversed = change.reversed) }
        }
    }
    return plan.copy(title = title, banners = banners, items = items)
}

data class LatLng(val latitude: Double, val longitude: Double)

/** A banner's mission as the planner shows it (missionPlans.js missionsOf + orient). */
data class PlanMission(
    val id: String,
    val number: Int,
    val title: String,
    val shortTitle: String,
    val picture: String,
    val steps: Int,
    val lengthMeters: Long?,
    val offline: Boolean,
    val anyOrder: Boolean,
    val path: List<LatLng>,
    val start: LatLng?,
    val end: LatLng?,
    val reversed: Boolean = false,
    val bannerId: String = "",
    val bannerTitle: String = "",
)

object MissionPlans {
    private val PUNCTUATION = listOf(":", ",", "|", " - ", "–", "—")
    // No (?U): Android's regex engine rejects it (the app crashed on first use); \p{Z} covers the Unicode spaces.
    private val LEADING = Regex("^[\\s\\p{Z}:,|–—-]+")

    /** The part of the titles all missions share ("MD 2026: Paris,"), cut at a word break. */
    fun sharedTitlePrefix(titles: List<String>): String {
        if (titles.size < 2) return ""
        var prefix = titles[0]
        for (title in titles) {
            while (!title.startsWith(prefix)) prefix = prefix.dropLast(1)
        }
        // Prefer punctuation, so "Pont de Sully" / "Pont Neuf" keep their shared "Pont".
        val punctuation = PUNCTUATION.maxOf { prefix.lastIndexOf(it) }
        val cut = if (punctuation != -1) punctuation else prefix.lastIndexOf(" ")
        return if (cut == -1) "" else prefix.substring(0, cut + 1)
    }

    /** Missions of a banner in banner order, with their number and first/last portal. */
    fun missionsOf(banner: BannerDetail?): List<PlanMission> {
        if (banner == null) return emptyList()
        val missions = banner.missions.entries
            .sortedBy { it.key.toDoubleOrNull() ?: Double.MAX_VALUE }
            .mapIndexedNotNull { index, entry ->
                val mission = entry.value
                val id = mission.id?.takeIf { it.isNotEmpty() } ?: return@mapIndexedNotNull null
                val pois = mission.steps.mapNotNull { it.poi }.mapNotNull { poi ->
                    val lat = poi.latitude
                    val lng = poi.longitude
                    if (lat != null && lng != null && lat.isFinite() && lng.isFinite()) LatLng(lat, lng) else null
                }
                val number = index + 1
                PlanMission(
                    id = id,
                    number = number,
                    title = mission.title?.takeIf { it.isNotEmpty() } ?: t("Mission {number}", "number" to number),
                    shortTitle = "",
                    picture = mission.picture.orEmpty(),
                    steps = mission.steps.size,
                    lengthMeters = mission.lengthMeters,
                    offline = !mission.status.isNullOrEmpty() && mission.status != "published",
                    anyOrder = mission.type == "anyOrder",
                    path = pois,
                    start = pois.firstOrNull(),
                    end = pois.lastOrNull(),
                    bannerId = banner.id,
                    bannerTitle = banner.title ?: "",
                )
            }
        val prefix = sharedTitlePrefix(missions.map { it.title })
        return missions.map { m ->
            m.copy(shortTitle = m.title.substring(prefix.length).replace(LEADING, "").ifEmpty { m.title })
        }
    }

    /** An any-order mission walked from its last portal back to its first: path and start/end turned around. */
    fun orient(mission: PlanMission, reversed: Boolean): PlanMission =
        if (!reversed || !mission.anyOrder) mission
        else mission.copy(reversed = true, path = mission.path.reversed(), start = mission.end, end = mission.start)

    fun distanceMeters(from: LatLng?, to: LatLng?): Double? =
        if (from == null || to == null) null else Format.haversine(from.latitude, from.longitude, to.latitude, to.longitude)

    /** The website's formatLength(): "850 m", "1.2 km", "14 km" with the language's decimal separator. */
    fun formatLength(meters: Double?): String {
        if (meters == null || !meters.isFinite()) return "?"
        val nf = NumberFormat.getNumberInstance(Locale.forLanguageTag(I18n.language)).apply {
            isGroupingUsed = false
            maximumFractionDigits = 1
        }
        if (meters < 1000) return t("{distance} m", "distance" to nf.format(Math.round(meters)))
        val km = meters / 1000
        return t("{distance} km", "distance" to nf.format(if (km < 10) Math.round(km * 10) / 10.0 else Math.round(km).toDouble()))
    }

    /** Rainbow per banner by mission number, as on the banner page (missionColors): hsl(i*300/count, 80%, 42%). */
    fun missionHue(number: Int, count: Int): Float = Math.round(((number - 1) * 300.0) / maxOf(1, count)).toFloat()
}

/** openbanners.org planner links. */
object PlanLinks {
    const val OVERLAY_PACKAGE = "org.openbanners.overlay"

    fun planUrl(planId: String) = BannerLinks.SITE + "/planner/" + BannerLinks.encodeSegment(planId)

    /** overlayLink.js buildOverlayPlanLink: openbanners-overlay://plan/{planId}?start=1&origin={site} (Overlay v42+). */
    fun overlayPlanLink(planId: String, origin: String = BannerLinks.SITE): String =
        "openbanners-overlay://plan/" + BannerLinks.encodeSegment(planId) + "?start=1&origin=" + URLEncoder.encode(origin, "UTF-8")

    /** "" for https://openbanners.org/planner, the plan id for /planner/<id>, null for anything else. */
    fun fromUrl(url: String?): String? {
        if (url.isNullOrBlank()) return null
        val uri = try { URI(url.trim()) } catch (e: Exception) { return null }
        val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return null
        if (scheme != "https" && scheme != "http") return null
        val host = uri.host?.lowercase(Locale.ROOT) ?: return null
        if (host !in setOf("openbanners.org", "www.openbanners.org", "test.openbanners.org")) return null
        val segments = (uri.rawPath ?: return null).trim('/').split('/')
        if (segments.isEmpty() || segments[0] != "planner") return null
        if (segments.size == 1) return ""
        if (segments.size != 2 || segments[1].isEmpty()) return null
        val id = try { URLDecoder.decode(segments[1].replace("+", "%2B"), "UTF-8") } catch (e: Exception) { return null }
        return id.takeIf { it.isNotBlank() && it.length <= 100 }
    }
}

/** An entry of the recent plans list, in the website's format {id,title,missions,readOnly,openedAt}. */
data class RecentPlan(val id: String, val title: String, val missions: Int, val readOnly: Boolean, val openedAt: Long)

/** Pure list handling for [RecentPlans] (missionPlans.js readRecentPlans / rememberPlan / forgetPlan). */
object RecentPlanList {
    const val MAX = 20

    fun parse(json: String?): List<JsonObject> {
        if (json.isNullOrBlank()) return emptyList()
        val array = runCatching { ApiJson.parseToJsonElement(json) as? JsonArray }.getOrNull() ?: return emptyList()
        return array.mapNotNull { it as? JsonObject }.filter { (it["id"] as? JsonPrimitive)?.isString == true }
    }

    private fun idOf(o: JsonObject) = (o["id"] as JsonPrimitive).content

    fun entries(json: String?): List<RecentPlan> = parse(json).map { o ->
        fun p(key: String) = o[key] as? JsonPrimitive
        RecentPlan(
            id = idOf(o),
            title = p("title")?.takeIf { it.isString }?.content ?: "",
            missions = p("missions")?.content?.toDoubleOrNull()?.toInt() ?: 0,
            readOnly = p("readOnly")?.content == "true",
            openedAt = p("openedAt")?.content?.toDoubleOrNull()?.toLong() ?: 0L,
        )
    }

    fun entryOf(plan: Plan, now: Long): JsonObject = buildJsonObject {
        put("id", plan.id); put("title", plan.title); put("missions", plan.items.size); put("readOnly", plan.readOnly); put("openedAt", now)
    }

    /** The plan first (newest first), at most [MAX]. */
    fun remember(json: String?, plan: Plan, now: Long): String =
        JsonArray((listOf(entryOf(plan, now)) + parse(json).filter { idOf(it) != plan.id }).take(MAX)).toString()

    fun forget(json: String?, planId: String): String =
        JsonArray(parse(json).filter { idOf(it) != planId }).toString()
}

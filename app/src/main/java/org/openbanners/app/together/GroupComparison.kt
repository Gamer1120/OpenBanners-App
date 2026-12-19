package org.openbanners.app.together

import org.openbanners.app.i18n.t
import org.openbanners.app.i18n.tk
import java.text.Collator

/** A participant of a comparison with their lists (todo / done / hidden IDs). */
data class GroupParticipant(val id: String, val label: String, val lists: LiveLists)

/** One alternative ("clause"): for every participant, the statuses that are accepted. */
data class GroupClause(val participantStatuses: Map<String, List<String>>)

/** A catalog banner (the place catalog the room compares against). */
data class CatalogBanner(
    val id: String,
    val title: String? = null,
    val picture: String? = null,
    val numberOfMissions: Int? = null,
    val lengthMeters: Long? = null,
    val numberOfDisabledMissions: Int? = null,
    val formattedAddress: String? = null,
)

data class GroupResult(val id: String, val banner: CatalogBanner?, val participantStatuses: Map<String, String>)

data class GroupEvaluation(
    val results: List<GroupResult>,
    val missingCatalogCount: Int,
    val missingMatchingCatalogCount: Int,
)

/** Port of the website's src/bannerTogetherGroupComparison.js and bannerTogetherResults.js. */
object GroupComparison {
    val STATUSES = listOf("todo", "done", "hidden", "unlisted")
    val STATUS_LABELS = linkedMapOf("todo" to tk("To do"), "done" to tk("Done"), "hidden" to tk("Hide"), "unlisted" to tk("Not listed"))

    const val EVERYONE_TODO = "everyone-todo"
    const val MY_TODO_OTHERS_UNLISTED = "my-todo-others-unlisted"
    const val MY_TODO_NOBODY_ELSE_HIDDEN = "my-todo-nobody-else-hidden"
    const val AT_LEAST_TWO_TODO = "at-least-two-todo"
    const val DEFAULT_PRESET = EVERYONE_TODO
    val PRESET_IDS = listOf(EVERYONE_TODO, MY_TODO_OTHERS_UNLISTED, MY_TODO_NOBODY_ELSE_HIDDEN, AT_LEAST_TWO_TODO)
    val PRESET_LABELS = mapOf(
        EVERYONE_TODO to tk("Everyone to-do"),
        MY_TODO_OTHERS_UNLISTED to tk("My to-do, everyone else not listed"),
        MY_TODO_NOBODY_ELSE_HIDDEN to tk("My to-do, nobody else hidden"),
        AT_LEAST_TWO_TODO to tk("At least two to-do"),
    )

    private const val MAX_PARTICIPANTS = 8
    private val NOT_HIDDEN = STATUSES.filter { it != "hidden" }

    private fun validateIdentifier(value: String, kind: String, maxLength: Int): String {
        if (value.isEmpty() || value.length > maxLength || Js.hasOuterWhitespace(value) || Js.hasControl(value)) {
            throw TogetherException("Banner Together $kind is invalid.")
        }
        return value
    }

    fun normalizeStatus(status: String): String = when (status) {
        "blacklist", "hide" -> "hidden"
        in STATUSES -> status
        else -> throw TogetherException("Unsupported Banner Together list status: $status.")
    }

    private fun normalizeIdentities(participants: List<GroupParticipant>): List<GroupParticipant> {
        if (participants.size < 2 || participants.size > MAX_PARTICIPANTS) {
            throw TogetherException("Banner Together rooms require 2 to $MAX_PARTICIPANTS participants.")
        }
        val ids = HashSet<String>()
        return participants.map { p ->
            val id = validateIdentifier(p.id, "participant ID", 128)
            if (!ids.add(id)) throw TogetherException("Duplicate Banner Together participant ID: $id.")
            p.copy(label = validateIdentifier(p.label, "participant label", 100))
        }
    }

    /** normalizeParticipantLists: an ID may be in one list of a participant only. */
    private fun membershipIndex(lists: LiveLists): Map<String, String> {
        val index = LinkedHashMap<String, String>()
        listOf("todo" to lists.todo, "done" to lists.done, "hidden" to lists.blacklist).forEach { (status, ids) ->
            ids.forEach { raw ->
                val id = validateIdentifier(raw, "banner ID", 256)
                if (index.containsKey(id)) throw TogetherException("Banner $id appears more than once in a participant's lists.")
                index[id] = status
            }
        }
        return index
    }

    fun normalizeClauses(participants: List<GroupParticipant>, clauses: List<GroupClause>): List<GroupClause> {
        val normalized = normalizeIdentities(participants)
        val ids = normalized.map { it.id }.toSet()
        if (clauses.isEmpty()) throw TogetherException(t("Choose at least one Banner Together comparison alternative."))
        return clauses.map { clause ->
            val statuses = clause.participantStatuses
            statuses.keys.firstOrNull { it !in ids }?.let { throw TogetherException("Unknown Banner Together participant in comparison: $it.") }
            val missing = normalized.firstOrNull { it.id !in statuses }
            if (missing != null || statuses.size != normalized.size) {
                throw TogetherException("Comparison alternative is missing participant " + (missing?.label ?: "statuses") + ".")
            }
            GroupClause(normalized.associate { p ->
                val selected = statuses[p.id].orEmpty()
                if (selected.isEmpty()) throw TogetherException("Choose at least one status for Banner Together participant " + p.label + ".")
                val set = selected.map { normalizeStatus(it) }.toSet()
                p.id to STATUSES.filter { it in set }
            })
        }
    }

    fun presetClauses(presetId: String, participants: List<GroupParticipant>, localId: String): List<GroupClause> {
        val normalized = normalizeIdentities(participants)
        if (normalized.none { it.id == localId }) throw TogetherException("The local Banner Together participant is not in this room.")
        fun clause(statuses: (GroupParticipant) -> List<String>) = GroupClause(LinkedHashMap<String, List<String>>().apply { normalized.forEach { put(it.id, statuses(it)) } })
        return when (presetId) {
            EVERYONE_TODO -> listOf(clause { listOf("todo") })
            MY_TODO_OTHERS_UNLISTED -> listOf(clause { if (it.id == localId) listOf("todo") else listOf("unlisted") })
            MY_TODO_NOBODY_ELSE_HIDDEN -> listOf(clause { if (it.id == localId) listOf("todo") else NOT_HIDDEN })
            AT_LEAST_TWO_TODO -> normalized.flatMapIndexed { i, first ->
                normalized.drop(i + 1).map { second -> clause { if (it.id == first.id || it.id == second.id) listOf("todo") else STATUSES } }
            }
            else -> throw TogetherException("Unsupported Banner Together group preset: $presetId.")
        }
    }

    private fun serialize(clauses: List<GroupClause>): List<String> =
        clauses.map { c -> Js.stringify(mapOf("participantStatuses" to LinkedHashMap(c.participantStatuses))) }.toSet().sorted()

    /** findBannerTogetherGroupPresetId: which preset these clauses are, or null for a custom comparison. */
    fun findPresetId(participants: List<GroupParticipant>, localId: String, clauses: List<GroupClause>): String? = try {
        val normalized = serialize(normalizeClauses(participants, clauses))
        PRESET_IDS.firstOrNull { serialize(normalizeClauses(participants, presetClauses(it, participants, localId))) == normalized }
    } catch (e: Exception) {
        null
    }

    fun evaluate(catalog: List<CatalogBanner>, participants: List<GroupParticipant>, localId: String, clauses: List<GroupClause>): GroupEvaluation {
        val normalized = normalizeIdentities(participants)
        val indexes = normalized.associate { it.id to membershipIndex(it.lists) }
        if (normalized.none { it.id == localId }) throw TogetherException("The local Banner Together participant is not in this room.")
        val normalizedClauses = normalizeClauses(normalized, clauses)
        val catalogById = LinkedHashMap<String, CatalogBanner>()
        catalog.forEach { banner ->
            val id = validateIdentifier(banner.id, "banner ID", 256)
            val existing = catalogById[id]
            catalogById[id] = if (existing == null) banner else CatalogBanner(
                id,
                banner.title ?: existing.title, banner.picture ?: existing.picture, banner.numberOfMissions ?: existing.numberOfMissions,
                banner.lengthMeters ?: existing.lengthMeters, banner.numberOfDisabledMissions ?: existing.numberOfDisabledMissions,
                banner.formattedAddress ?: existing.formattedAddress,
            )
        }
        val missing = LinkedHashSet<String>()
        indexes.values.forEach { index -> index.keys.forEach { if (!catalogById.containsKey(it)) missing.add(it) } }
        fun result(id: String, banner: CatalogBanner?) = GroupResult(id, banner, LinkedHashMap<String, String>().apply {
            normalized.forEach { put(it.id, indexes.getValue(it.id)[id] ?: "unlisted") }
        })
        fun matches(r: GroupResult) = normalizedClauses.any { c -> normalized.all { p -> r.participantStatuses[p.id] in c.participantStatuses.getValue(p.id) } }
        val collator = Collator.getInstance().apply { strength = Collator.PRIMARY }
        val idCollator = Collator.getInstance()
        // Collation keys once per result, so ~14,000 banners sort quickly.
        val results = catalogById.map { (id, banner) -> result(id, banner) }.filter { matches(it) }
            .map { r -> Triple(collator.getCollationKey(r.banner?.title?.takeIf { it.isNotEmpty() } ?: r.id), idCollator.getCollationKey(r.id), r) }
            .sortedWith { a, b -> a.first.compareTo(b.first).takeIf { it != 0 } ?: a.second.compareTo(b.second) }
            .map { it.third }
        val missingMatching = missing.map { result(it, null) }.count { matches(it) }
        return GroupEvaluation(results, missing.size, missingMatching)
    }

    // ---- bannerTogetherResults.js: sort + offline filter of the matching banners ----

    /** Sort options of the room results (website ROOM_SORT_OPTIONS). */
    val SORT_OPTIONS = listOf("A-Z", "Distance", "Nr. of Missions", "Efficiency")

    private fun sortValue(option: String, b: CatalogBanner?): Double? = when (option) {
        "Distance" -> b?.lengthMeters?.toDouble()
        "Nr. of Missions" -> b?.numberOfMissions?.toDouble()
        "Efficiency" -> {
            val len = b?.lengthMeters
            val n = b?.numberOfMissions
            if (len != null && len > 0 && n != null) n.toDouble() / len else null
        }
        else -> null
    }

    fun sortAndFilter(results: List<GroupResult>, showOffline: Boolean, option: String, ascending: Boolean): List<GroupResult> {
        val filtered = results.filter { showOffline || (it.banner?.numberOfDisabledMissions ?: 0) <= 0 }
        if (option !in setOf("Distance", "Nr. of Missions", "Efficiency")) return if (ascending) filtered else filtered.reversed()
        return filtered.sortedWith { ra, rb ->
            val a = sortValue(option, ra.banner)
            val b = sortValue(option, rb.banner)
            when {
                a == null -> if (b != null) 1 else 0
                b == null -> -1
                else -> if (ascending) a.compareTo(b) else b.compareTo(a)
            }
        }
    }
}

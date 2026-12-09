package org.openbanners.app.rerouter

/** The page's draft bookkeeping (BannerRerouterPage.jsx): pure functions, so they're testable. */
object RerouterWorkspace {

    /** buildDraftFromImport(). */
    fun draftFromImport(imported: ImportedDraft, now: Long): RerouterDraft = RerouterDraft(
        id = "rerouter-draft-" + now,
        createdAt = now,
        updatedAt = now,
        source = imported.source,
        metadata = imported.metadata,
        importedMissionSet = imported.importedMissionSet,
        portalPool = imported.portalPool,
        importSummary = imported.importSummary,
        excludedPortalKeys = emptyList(),
        requiredPortalKeys = emptyList(),
        selectedStartPortalKey = imported.selectedStartPortalKey,
        selectedEndPortalKey = imported.selectedEndPortalKey,
        routeOptions = imported.routeOptions,
        currentGeneratedRoute = null,
        routeHistory = emptyList(),
    )

    /** finalizeDraft(): keeps the keys valid, required wins over disabled, start/end fall back. */
    fun finalize(draft: RerouterDraft, now: Long): RerouterDraft {
        val available = draft.portalPool.map { it.portalKey }.toHashSet()
        val required = draft.requiredPortalKeys.filter { available.contains(it) }.distinct()
        val excluded = draft.excludedPortalKeys.filter { available.contains(it) }.distinct().filter { !required.contains(it) }
        val excludedSet = excluded.toHashSet()
        val active = draft.portalPool.filter { !excludedSet.contains(it.portalKey) }
        val start = if (active.any { it.portalKey == draft.selectedStartPortalKey }) draft.selectedStartPortalKey else active.firstOrNull()?.portalKey
        val end = if (active.any { it.portalKey == draft.selectedEndPortalKey && it.portalKey != start }) draft.selectedEndPortalKey else null
        return draft.copy(
            updatedAt = now,
            excludedPortalKeys = excluded,
            requiredPortalKeys = required,
            selectedStartPortalKey = start,
            selectedEndPortalKey = end,
            routeOptions = draft.routeOptions.normalized(),
            importSummary = draft.importSummary.copy(
                uniquePortalCount = draft.portalPool.size,
                activePortalCount = active.size,
                excludedPortalCount = excluded.size,
            ),
        )
    }

    fun toggleDisabled(draft: RerouterDraft, portalKey: String): RerouterDraft {
        val excluded = LinkedHashSet(draft.excludedPortalKeys)
        val required = LinkedHashSet(draft.requiredPortalKeys)
        if (excluded.contains(portalKey)) excluded.remove(portalKey) else {
            required.remove(portalKey)
            excluded.add(portalKey)
        }
        return draft.copy(excludedPortalKeys = excluded.toList(), requiredPortalKeys = required.toList(), currentGeneratedRoute = null)
    }

    fun toggleRequired(draft: RerouterDraft, portalKey: String): RerouterDraft {
        val excluded = LinkedHashSet(draft.excludedPortalKeys)
        val required = LinkedHashSet(draft.requiredPortalKeys)
        if (required.contains(portalKey)) required.remove(portalKey) else {
            excluded.remove(portalKey)
            required.add(portalKey)
        }
        return draft.copy(excludedPortalKeys = excluded.toList(), requiredPortalKeys = required.toList(), currentGeneratedRoute = null)
    }

    fun deletePortal(draft: RerouterDraft, portalKey: String): RerouterDraft = draft.copy(
        portalPool = draft.portalPool.filter { it.portalKey != portalKey },
        excludedPortalKeys = draft.excludedPortalKeys.filter { it != portalKey },
        requiredPortalKeys = draft.requiredPortalKeys.filter { it != portalKey },
        currentGeneratedRoute = null,
    )

    fun deleteHistoryEntry(draft: RerouterDraft, entryId: String): RerouterDraft {
        val entry = draft.routeHistory.firstOrNull { it.id == entryId }
        return draft.copy(
            routeHistory = draft.routeHistory.filter { it.id != entryId },
            currentGeneratedRoute = if (draft.currentGeneratedRoute != null && draft.currentGeneratedRoute.id == entry?.route?.id) null else draft.currentGeneratedRoute,
        )
    }

    /** Mission-count choices: multiples of 6 up to what the active portals allow, plus the current value. */
    fun missionCountOptions(draft: RerouterDraft): List<Int> {
        val max = Umm.normalizedMissionCountLimit(RouteGenerator.countActivePortals(draft))
        val options = ArrayList<Int>()
        var count = Umm.MINIMUM_MISSION_COUNT
        while (count <= max) {
            options += count
            count += Umm.MINIMUM_MISSION_COUNT
        }
        if (!options.contains(draft.metadata.missionCount)) {
            options += draft.metadata.missionCount
            options.sort()
        }
        return options
    }

    /** Start + end + required portals (the "route slots" they need). */
    fun reservedPortalCount(draft: RerouterDraft): Int {
        val reserved = LinkedHashSet(draft.requiredPortalKeys)
        draft.selectedStartPortalKey?.let { reserved += it }
        draft.selectedEndPortalKey?.let { reserved += it }
        return reserved.size
    }

    /** "1.5" from 1500 m, "" for none (formatDistanceKilometers). */
    fun kilometersText(meters: Double?): String {
        if (meters == null || !meters.isFinite()) return ""
        val km = meters / 1000
        return if (km == Math.rint(km) && Math.abs(km) < 1e15) km.toLong().toString() else km.toString()
    }

    /** parseDistanceKilometersInput(): metres, or null when empty / not a positive number. */
    fun parseKilometers(text: String): Double? {
        if (text.isBlank()) return null
        val km = Js.stringToNumber(text.replace(',', '.'))
        if (!km.isFinite() || km <= 0) return null
        return km * 1000
    }
}

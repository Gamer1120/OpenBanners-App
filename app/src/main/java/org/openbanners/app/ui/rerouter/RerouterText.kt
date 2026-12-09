package org.openbanners.app.ui.rerouter

import org.openbanners.app.i18n.I18n
import org.openbanners.app.i18n.t
import org.openbanners.app.i18n.tn
import org.openbanners.app.rerouter.PoolPortal
import org.openbanners.app.rerouter.RerouteProgress
import org.openbanners.app.rerouter.RouteOptions
import org.openbanners.app.rerouter.RouteSummary
import org.openbanners.app.rerouter.Umm
import java.text.DateFormat
import java.text.NumberFormat
import java.util.Locale

/** The page's text helpers (BannerRerouterPage.jsx), with the website's English wording. */
internal object RerouterText {
    private fun locale(): Locale = Locale.forLanguageTag(I18n.language)
    fun number(n: Int): String = NumberFormat.getIntegerInstance(locale()).format(n)

    fun timestamp(millis: Long?): String {
        if (millis == null || millis <= 0) return t("Unknown time")
        return DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, locale()).format(java.util.Date(millis))
    }

    fun percentage(value: Double): String = if (!value.isFinite()) "0%" else Math.round(value * 100).toString() + "%"

    private fun modeLabel(summary: RouteSummary): String = summary.distanceModeLabel
        ?: if (summary.loopClosureMode == Umm.LOOP_CLOSURE_MODE_NO_LOOP || summary.loopClosureMode == Umm.LOOP_CLOSURE_MODE_ALLOW_OPEN) "Path" else "Loop"

    /** formatRouteSummaryDistance(). */
    fun summaryDistance(summary: RouteSummary): String {
        val distance = t(summary.distanceLabel ?: summary.loopDistanceLabel.ifEmpty { "Distance unavailable" })
        return if (modeLabel(summary) == "Path") t("Path {distance}", "distance" to distance) else t("Loop {distance}", "distance" to distance)
    }

    /** formatRouteSummaryDescription(). */
    fun summaryDescription(summary: RouteSummary): String {
        val values = arrayOf(
            "start" to summary.startPortalTitle,
            "end" to summary.endPortalTitle,
            "averageHop" to t(summary.averageHopLabel),
            "longestHop" to t(summary.maxHopLabel),
            "window" to summary.targetWindowLabel,
        )
        return if (modeLabel(summary) == "Path") {
            t("Starts at {start} and ends at {end}. Average hop {averageHop}, longest hop {longestHop}, target path distance window {window}.", *values)
        } else {
            t("Starts at {start} and ends at {end}. Average hop {averageHop}, longest hop {longestHop}, target loop distance window {window}.", *values)
        }
    }

    /** formatElapsedDuration(). */
    fun elapsed(millis: Long): String {
        if (millis <= 0) return t("{seconds}s", "seconds" to 0)
        val totalSeconds = Math.max(1, Math.round(millis / 1000.0))
        val minutes = totalSeconds / 60
        val seconds = totalSeconds % 60
        if (minutes <= 0) return t("{seconds}s", "seconds" to totalSeconds)
        return t("{minutes}m {seconds}s", "minutes" to minutes, "seconds" to seconds.toString().padStart(2, '0'))
    }

    /** buildGenerationStatusLines(). */
    fun statusLines(options: RouteOptions?, elapsedMillis: Long): List<String> {
        val o = (options ?: RouteOptions()).normalized()
        val lines = arrayListOf(t("Generating reroutes..."))
        if (o.loopClosureMode == Umm.LOOP_CLOSURE_MODE_STRICT) {
            lines += t("Strict loop closure is enabled, so the generator is testing extra closing variants.")
        } else if (o.loopClosureMode == Umm.LOOP_CLOSURE_MODE_NO_LOOP) {
            lines += t("No-loop mode is enabled, so the generator is building an open route instead of forcing a return to the start.")
        }
        if (o.minLoopDistanceMeters != null || o.maxLoopDistanceMeters != null) {
            lines += t("Hard distance limits are enabled, which adds more candidate checks.")
        }
        if (elapsedMillis >= 5000) {
            lines += t("Still exploring route variants. Tight constraints can take longer, especially with strict loop closure or required portals.")
        }
        return lines
    }

    /** buildCandidateProgressLabel(). */
    fun candidateProgress(p: RerouteProgress?): String? {
        if (p == null) return null
        val considered = number(p.consideredCandidateCount)
        val uniqueText = tn("Found {count} unique route so far.", "Found {count} unique routes so far.", p.uniqueCandidateCount, "count" to number(p.uniqueCandidateCount))
        val total = p.totalCandidateCount
        if (total != null && total > 0) {
            return listOf(
                tn("Considered {considered} of {count} candidate route so far.", "Considered {considered} of {count} candidate routes so far.", total, "considered" to considered, "count" to number(total)),
                uniqueText,
            ).filter { it.isNotEmpty() }.joinToString(" ")
        }
        val consideredText = tn("Considered {count} candidate route so far.", "Considered {count} candidate routes so far.", p.consideredCandidateCount, "count" to considered)
        if (p.isContinuingUniqueSearch) {
            return listOf(consideredText, uniqueText, t("Still searching new unique route variants until you cancel or the search runs out of new options."))
                .joinToString(" ")
        }
        return listOf(consideredText, uniqueText).joinToString(" ")
    }

    /** buildSearchWorkerLabel(). */
    fun workers(p: RerouteProgress?): String? {
        if (p == null || p.shardCount <= 0) return null
        return tn("Using {count} parallel search worker.", "Using {count} parallel search workers.", p.shardCount, "count" to number(p.shardCount))
    }

    fun portalSearchText(p: PoolPortal): String =
        listOfNotNull(p.title, p.sourceMissionTitle, p.guid, p.portalKey).filter { it.isNotEmpty() }.joinToString(" ").lowercase()

    /** comparePortalsByTitle(): natural, case-insensitive title order, then import order. */
    val byTitle: Comparator<PoolPortal> = Comparator { a, b ->
        val c = naturalCompare(a.title, b.title)
        if (c != 0) c else a.sourceOrderIndex - b.sourceOrderIndex
    }

    private val collator = java.text.Collator.getInstance(Locale.ROOT).apply { strength = java.text.Collator.PRIMARY }

    private fun naturalCompare(a: String, b: String): Int {
        val ta = Regex("\\d+|\\D+").findAll(a).map { it.value }.toList()
        val tb = Regex("\\d+|\\D+").findAll(b).map { it.value }.toList()
        for (i in 0 until Math.min(ta.size, tb.size)) {
            val x = ta[i]
            val y = tb[i]
            val c = if (x[0].isDigit() && y[0].isDigit()) {
                val bx = x.toBigInteger()
                val by = y.toBigInteger()
                bx.compareTo(by)
            } else collator.compare(x, y)
            if (c != 0) return c
        }
        return ta.size - tb.size
    }
}

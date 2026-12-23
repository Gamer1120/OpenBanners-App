package org.openbanners.app.data

import org.openbanners.app.i18n.t
import org.openbanners.app.i18n.tn
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Pure banner/passphrase helpers ported from the website (src/bannerFacts.js, Passphrases.jsx). */
object BannerFacts {
    fun isDeletedPassphraseStep(s: Step) = s.isPassphrase && s.poi?.type == "unavailable"
    fun isRequiredPassphraseStep(s: Step) = s.isPassphrase && !isDeletedPassphraseStep(s)

    /** [index, stepIndexes] of missions with passphrases still asked for (hidden steps never count; deleted portals don't). */
    fun passphraseMissions(missions: List<Mission>): List<Pair<Int, List<Int>>> = missions.mapIndexedNotNull { i, m ->
        val steps = m.steps.mapIndexedNotNull { si, s -> si.takeIf { isRequiredPassphraseStep(s) } }
        if (steps.isEmpty()) null else i to steps
    }

    fun hasAnyPassphraseStep(missions: List<Mission>) = missions.any { m -> m.steps.any { it.isPassphrase } }

    data class Slot(val missionId: String, val missionIndex: Int, val stepIndex: Int, val live: Boolean, val pending: Boolean, val missionNumber: Boolean)

    fun isMissionNumberAnswer(a: PassphraseAnswer, missionIndex: Int) = a.kind == "number" || a.answer?.trim() == (missionIndex + 1).toString()

    fun slots(missions: List<Mission>, listing: PassphraseListing?): List<Slot> = passphraseMissions(missions).flatMap { (index, steps) ->
        val id = missions[index].id ?: return@flatMap emptyList()
        steps.map { si ->
            val answers = listing?.answersFor(id, si).orEmpty()
            val best = answers.firstOrNull { it.status == "live" }
            Slot(id, index, si, best != null, answers.any { it.status == "pending" }, best != null && isMissionNumberAnswer(best, index))
        }
    }

    /**
     * Whole-banner verification of the live answers (website passphraseLevel, 2026-12-23): the server's
     * confirmations.level as is (bronze: 1 other agent confirmed them, silver: 3, gold: the verified author). Never
     * recomputed here; anything unknown or missing is "none".
     */
    fun passphraseLevel(c: PassphraseListing.Confirmations?): String = when (val level = c?.level) {
        "gold", "silver", "bronze" -> level
        else -> "none"
    }

    fun medalEmoji(level: String): String = when (level) {
        "gold" -> "\uD83E\uDD47"
        "silver" -> "\uD83E\uDD48"
        "bronze" -> "\uD83E\uDD49"
        else -> "\u26AA"
    }

    /**
     * passphraseMedalText: "Bronze: confirmed by 1 agent", "Silver: confirmed by 3 agents", "Gold: confirmed by the author
     * (and 2 agents)", and for "none" the neutral "No medal yet: nobody has confirmed these answers" (website #59), or ""
     * with [hideNone] (the "Thanks!" right after you confirmed). Callers show it only when answers are known: see [visibleMedalText].
     */
    fun medalText(c: PassphraseListing.Confirmations?, hideNone: Boolean = false): String {
        val others = c?.others ?: c?.agents ?: 0
        return when (passphraseLevel(c)) {
            "gold" -> if (others > 0) tn("Gold: confirmed by the author and {count} agent", "Gold: confirmed by the author and {count} agents", others) else t("Gold: confirmed by the author")
            "silver" -> tn("Silver: confirmed by {count} agent", "Silver: confirmed by {count} agents", others)
            "bronze" -> tn("Bronze: confirmed by {count} agent", "Bronze: confirmed by {count} agents", others)
            else -> if (hideNone) "" else t("No medal yet: nobody has confirmed these answers")
        }
    }

    /** The badge text to show for [listing]: "" while no answer is known (no badge at all, not even "No medal yet"). */
    fun visibleMedalText(listing: PassphraseListing?, hideNone: Boolean = false): String =
        if (listing == null || knownAnswers(listing).isEmpty()) "" else medalText(listing.confirmations, hideNone)

    /**
     * Website AuthorVerify: the "Verify these answers as the author" action shows for a verified author of the banner
     * (viewer.isAuthor: the server matched the Bannergress agent name to the mission authors) while there are live
     * answers to verify and not every one of them is already the author's own (that's gold already).
     */
    fun showAuthorVerify(listing: PassphraseListing?): Boolean {
        if (listing == null || listing.isBlocked || listing.viewer?.isAuthor != true) return false
        if (listing.confirmations?.answerSet == null) return false
        val live = listing.answers.filter { it.status == "live" }
        return live.isNotEmpty() && !live.all { it.source == "author" }
    }

    /** knownAnswerList: the live answers per waypoint, in banner order. */
    data class KnownAnswers(val missionIndex: Int, val stepIndex: Int, val answers: List<String>)

    fun knownAnswers(listing: PassphraseListing?): List<KnownAnswers> =
        listing?.answers.orEmpty().filter { it.status == "live" && it.answer != null }
            .groupBy { (it.missionId ?: "") + ":" + it.stepIndex }.values
            .map { g -> KnownAnswers(g[0].missionIndex, g[0].stepIndex, g.map { it.answer!! }) }
            .sortedWith(compareBy({ it.missionIndex }, { it.stepIndex }))

    enum class DonePromptKind { FILL, CONFIRM }

    /**
     * PassphraseDonePrompt, right after a banner became Done: CONFIRM ("Were these passphrases correct?") when live
     * answers are known and you didn't confirm them yet, FILL ("just the mission numbers?") when none are known and
     * some waypoints lack an answer, else nothing. askAfterDone false (Don't ask again) or a block: nothing.
     */
    fun donePromptKind(missions: List<Mission>, listing: PassphraseListing?, askAfterDone: Boolean = true): DonePromptKind? {
        if (listing == null || listing.isBlocked || !askAfterDone) return null
        if (passphraseMissions(missions).isEmpty()) return null
        val confirmations = listing.confirmations
        if (knownAnswers(listing).isNotEmpty() && confirmations?.answerSet != null) {
            return if (confirmations.mine) null else DonePromptKind.CONFIRM
        }
        val missing = slots(missions, listing).any { !it.live && !it.pending }
        return if (missing && listing.viewer?.isAuthor != true) DonePromptKind.FILL else null
    }

    /** passphraseAnswerSummary: the banner page's one-line count. */
    fun answerSummary(slots: List<Slot>): String {
        val count = slots.size
        if (count == 0) return ""
        val known = slots.count { it.live }
        val numbers = slots.count { it.live && it.missionNumber }
        if (known == 0) return if (count == 1) t("No answer known yet") else t("No answers known yet")
        val knownText = when {
            known < count -> tn("{known} of {count} answer known", "{known} of {count} answers known", count, "known" to known.toString())
            count == 1 -> t("Answer known")
            else -> tn("All {count} answer known", "All {count} answers known", count)
        }
        if (numbers == 0) return knownText
        val numberText = when {
            numbers < known -> tn("{count} is the mission number", "{count} are the mission number", numbers)
            known == 1 -> t("it’s the mission number")
            else -> t("all are the mission number")
        }
        return "$knownText · $numberText"
    }

    /** Your own mission-number answers you can still take back. */
    fun takeBackable(listing: PassphraseListing?) = listing?.answers.orEmpty().filter { it.mine && it.kind == "number" && it.withdrawable }

    /** Oldest latestUpdateStatus of all missions (YYYY-MM-DD), only when every mission has one. */
    fun lastChecked(missions: List<Mission>, numberOfMissions: Int): String? {
        val dates = missions.mapNotNull { m -> m.latestUpdateStatus?.let { runCatching { Instant.parse(it) }.getOrNull() ?: runCatching { LocalDate.parse(it.take(10)).atStartOfDay(ZoneId.of("UTC")).toInstant() }.getOrNull() } }
        val expected = if (numberOfMissions > 0) numberOfMissions else missions.size
        if (dates.isEmpty() || dates.size != expected) return null
        return dates.min().toString().take(10)
    }

    private fun haversine(a: Pair<Double, Double>, b: Pair<Double, Double>): Double {
        val rad = Math.PI / 180
        val dLat = (b.first - a.first) * rad
        val dLon = (b.second - a.second) * rad
        val h = sin(dLat / 2).let { it * it } + cos(a.first * rad) * cos(b.first * rad) * sin(dLon / 2).let { it * it }
        return 2 * 6371008.8 * asin(sqrt(h))
    }

    private fun pos(s: Step): Pair<Double, Double>? = s.poi?.takeIf { it.type != "unavailable" }?.let { p -> if (p.latitude != null && p.longitude != null) p.latitude to p.longitude else null }

    /** Straight line from the first to the last waypoint; null for a loop (≤ 100 m) or unknown ends. */
    fun startToFinishMeters(missions: List<Mission>): Double? {
        if (missions.isEmpty()) return null
        val first = missions.first().steps.firstNotNullOfOrNull { pos(it) } ?: return null
        val last = missions.last().steps.mapNotNull { pos(it) }.lastOrNull() ?: return null
        return haversine(first, last).takeIf { it > 100 }
    }

    /** Total time, or null when any mission is offline or has no time (a partial sum would look shorter). */
    fun totalDurationMs(missions: List<Mission>, numberOfMissions: Int): Long? {
        val expected = if (numberOfMissions > 0) numberOfMissions else missions.size
        if (missions.isEmpty() || missions.size < expected) return null
        var total = 0L
        for (m in missions) {
            val ms = m.averageDurationMilliseconds ?: 0
            if (m.status != "published" || ms <= 0) return null
            total += ms
        }
        return total
    }

    /** Distinct portals; hidden = a hidden mission may add more (Bannergress shows "+"). */
    fun uniquePortals(missions: List<Mission>): Pair<Int, Boolean> =
        missions.flatMap { m -> m.steps.filter { it.poi?.type == "portal" }.mapNotNull { it.poi?.id } }.toSet().size to missions.any { it.type == "hidden" }

    /** Actions per objective in first-seen order (hidden steps count as "hidden"). */
    fun actionCounts(missions: List<Mission>): List<Pair<String, Int>> {
        val counts = LinkedHashMap<String, Int>()
        for (m in missions) for (s in m.steps) {
            if (s.objective != null && s.poi?.type == "unavailable") continue
            val k = s.objective ?: "hidden"
            counts[k] = (counts[k] ?: 0) + 1
        }
        return counts.toList()
    }

    fun missionTypes(missions: List<Mission>): List<Pair<String, Int>> {
        val counts = LinkedHashMap<String, Int>()
        for (m in missions) m.type?.let { counts[it] = (counts[it] ?: 0) + 1 }
        return counts.toList()
    }

    data class Author(val name: String, val faction: String)

    fun authors(missions: List<Mission>): List<Author> {
        val seen = HashSet<String>()
        return missions.mapNotNull { m ->
            val name = m.author?.name?.trim().orEmpty()
            if (name.isEmpty()) return@mapNotNull null
            val faction = m.author?.faction?.trim().orEmpty()
            if (!seen.add(name.lowercase() + "::" + faction.lowercase())) null else Author(name, faction)
        }
    }

    /** "Event on …" / "Event from … to …" */
    fun formatEvent(start: String?, end: String?, locale: Locale = org.openbanners.app.i18n.I18n.locale()): String {
        if (start.isNullOrBlank()) return ""
        val f = DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(locale)
        fun fmt(v: String) = runCatching { LocalDate.parse(v.take(10)).format(f) }.getOrDefault(v.take(10))
        return if (end.isNullOrBlank() || end.take(10) == start.take(10)) t("Event on {date}", "date" to fmt(start)) else t("Event from {start} to {end}", "start" to fmt(start), "end" to fmt(end))
    }

    fun longDate(iso: String?, locale: Locale = org.openbanners.app.i18n.I18n.locale()): String {
        if (iso.isNullOrBlank()) return ""
        val d = runCatching { Instant.parse(iso).atZone(ZoneId.systemDefault()).toLocalDate() }.getOrNull() ?: runCatching { LocalDate.parse(iso.take(10)) }.getOrNull() ?: return iso
        return d.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(locale))
    }

    /** "bad" when the planned offline date has passed, "warn" within 14 days. */
    fun plannedOfflineTone(date: String?, now: Long = System.currentTimeMillis()): String {
        val at = runCatching { LocalDate.parse(date!!.take(10)).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli() }.getOrNull() ?: return ""
        val days = (at - now) / 86_400_000.0
        return if (days <= 0) "bad" else if (days <= 14) "warn" else ""
    }
}

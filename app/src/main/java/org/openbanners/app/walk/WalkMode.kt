package org.openbanners.app.walk

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import org.openbanners.app.data.ApiJson
import org.openbanners.app.data.BannerLinks
import org.openbanners.app.data.Mission
import org.openbanners.app.data.PassphraseAnswer
import org.openbanners.app.data.PassphraseListing
import org.openbanners.app.data.Step
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Walk mode (/banner/:id/walk), the pure logic; port of the website's src/walkMode.js.
 * A player is in Ingress the whole time and only switches to the app for a few seconds, so walk mode is one
 * screen with one huge button, "Open mission N", which copies the mission's passphrase and opens the mission in
 * Ingress in the same tap. Coming back, the button is the next mission, and a mission with several passphrases
 * shows its answers to copy. The screen is ui/walk/WalkModeScreen.kt.
 */
object WalkMode {
    const val STATE_PREFIX = "openbanners-walk:"
    /** The Navigate button only shows when the mission starts further away than this. */
    const val NAVIGATE_MIN_METERS = 1000.0
    /** A tap before the passphrase answers have loaded waits this long for them. */
    const val PASSPHRASE_WAIT_MS = 1000L
    const val HISTORY_LIMIT = 30

    fun stepKey(missionId: String, stepIndex: Int) = missionId + ":" + stepIndex

    private fun positionOf(step: Step): LatLng? {
        val poi = step.poi ?: return null
        if (poi.type == "unavailable") return null
        val lat = poi.latitude ?: return null
        val lng = poi.longitude ?: return null
        return if (lat.isFinite() && lng.isFinite() && (lat != 0.0 || lng != 0.0)) LatLng(lat, lng) else null
    }

    /** A passphrase step a player still has to answer: not on a deleted portal (bannerFacts.isRequiredPassphraseStep). */
    fun isRequiredPassphraseStep(step: Step) = step.isPassphrase && step.poi?.type != "unavailable"

    /**
     * The banner's missions in banner order (bannerMissions.getMissionList): numbered keys sorted by position,
     * keys that aren't positions after the rest; filler slots (missing positions) are simply not there.
     */
    fun missionList(missionsByPosition: Map<String, Mission>): List<Mission> {
        val entries = missionsByPosition.entries.toList()
        fun position(key: String) = key.toIntOrNull()?.takeIf { it >= 0 }
        val numbered = entries.filter { position(it.key) != null }.sortedBy { position(it.key) }
        val unnumbered = entries.filter { position(it.key) == null }
        return (numbered + unnumbered).map { it.value }
    }

    /** The banner's missions numbered 1…n like the banner page, with where each starts and its passphrase steps. */
    fun buildWalkMissions(missionsByPosition: Map<String, Mission>): List<WalkMission> =
        missionList(missionsByPosition).mapIndexed { index, mission ->
            var start: LatLng? = null
            val passphrases = mutableListOf<PassphraseStep>()
            mission.steps.forEachIndexed { stepIndex, step ->
                start = start ?: positionOf(step)
                // Not passphrases on deleted portals: Ingress skips those waypoints.
                if (isRequiredPassphraseStep(step)) passphrases += PassphraseStep(stepIndex, step.poi?.title.orEmpty())
            }
            WalkMission(
                index = index,
                number = index + 1,
                id = mission.id ?: "m" + index,
                title = mission.title.orEmpty(),
                start = start,
                passphrases = passphrases,
                url = mission.id?.let { BannerLinks.ingressMission(it) },
            )
        }

    /** Answers of the passphrase service by "missionId:stepIndex", best first (the server's order). */
    fun answersByStep(listing: PassphraseListing?): Map<String, List<PassphraseAnswer>> =
        listing?.answers.orEmpty().filter { it.missionId != null }.groupBy { stepKey(it.missionId!!, it.stepIndex) }

    /** Whether the authors opted out of published passphrases (blocked: a non-empty list, or any other value). */
    fun isOptedOut(blocked: JsonElement?): Boolean = when (blocked) {
        null, JsonNull -> false
        is JsonArray -> blocked.isNotEmpty()
        is JsonPrimitive -> blocked.booleanOrNull ?: (blocked.contentOrNull?.let { it.isNotEmpty() && it != "0" } ?: false)
        is JsonObject -> true
    }

    /**
     * The answer for one passphrase step, like the Overlay's card: the best live answer; none known: a guess
     * (the mission number); no guess either when the authors opted out.
     */
    fun passphraseAnswer(mission: WalkMission, stepIndex: Int, byStep: Map<String, List<PassphraseAnswer>>?, optedOut: Boolean = false): Answer {
        if (optedOut) return Answer(null, false, null)
        val answers = byStep?.get(stepKey(mission.id, stepIndex)).orEmpty()
        val best = answers.firstOrNull { it.status == "live" && (it.kind == "number" || !it.answer.isNullOrBlank()) }
        if (best != null) return Answer(if (best.kind == "number") mission.number.toString() else best.answer!!.trim(), true, null)
        return Answer(null, false, mission.number.toString())
    }

    /** Every passphrase of a mission with its answer, in step order. */
    fun missionPassphrases(mission: WalkMission?, byStep: Map<String, List<PassphraseAnswer>>?, optedOut: Boolean = false): List<WalkPassphrase> {
        mission ?: return emptyList()
        return mission.passphrases.mapIndexed { order, entry ->
            val a = passphraseAnswer(mission, entry.stepIndex, byStep, optedOut)
            WalkPassphrase(entry.stepIndex, entry.title, order, a.text, a.known, a.guess)
        }
    }

    /** What the big button copies: the mission's only (or first) passphrase, when known. Never a guess, never a later one. */
    fun passphraseToCopy(passphrases: List<WalkPassphrase>?): String? = passphrases?.firstOrNull()?.takeIf { it.known }?.text

    // -----------------------------------------------------------------------------------------------------------
    // State, per banner on this device: current = mission last opened (in progress), done, pick (the mission picked
    // with − / + for the big button; null = the next one), history = earlier states, for Undo.

    fun emptyWalkState() = WalkState()

    private fun indexOf(missions: List<WalkMission>, id: String?) = if (id == null) -1 else missions.indexOfFirst { it.id == id }

    /**
     * The mission the big button opens (an index), -1 when the banner is done: the picked one, else the first
     * mission after the one in progress that isn't done, else an earlier one that isn't done (skipped).
     */
    fun targetMissionIndex(missions: List<WalkMission>, state: WalkState): Int {
        val picked = indexOf(missions, state.pick)
        if (picked >= 0) return picked
        val current = indexOf(missions, state.current)
        fun open(index: Int) = index != current && missions[index].id !in state.done
        for (index in current + 1 until missions.size) if (open(index)) return index
        for (index in 0 until minOf(current + 1, missions.size)) if (open(index)) return index
        return -1
    }

    fun currentMissionIndex(missions: List<WalkMission>, state: WalkState) = indexOf(missions, state.current)

    fun isBannerComplete(missions: List<WalkMission>, state: WalkState) = missions.isNotEmpty() && targetMissionIndex(missions, state) < 0

    /** Every mission done (or the last one opened), whatever − / + picked: the complete screen shows when nothing is picked. */
    fun isWalkFinished(missions: List<WalkMission>, state: WalkState) = isBannerComplete(missions, state.copy(pick = null))

    /** "4 of 18 done": the done missions; once the banner is complete the one opened last counts too. */
    fun doneCount(missions: List<WalkMission>, state: WalkState): Int {
        val complete = isWalkFinished(missions, state)
        return missions.count { it.id in state.done || (complete && it.id == state.current) }
    }

    private fun snapshot(state: WalkState) = WalkSnapshot(state.current, state.done.toList(), state.pick)

    private fun withHistory(state: WalkState, next: WalkState) =
        next.copy(history = (state.history + snapshot(state)).takeLast(HISTORY_LIMIT))

    /** Opening mission N: N is in progress; every mission before it and the one that was in progress are done. */
    fun openMission(missions: List<WalkMission>, state: WalkState, index: Int): WalkState {
        val mission = missions.getOrNull(index) ?: return state
        val done = LinkedHashSet(state.done)
        missions.take(index).forEach { done += it.id }
        val current = state.current
        if (current != null && current != mission.id && indexOf(missions, current) >= 0) done += current
        done -= mission.id
        return withHistory(state, WalkState(current = mission.id, done = done, pick = null))
    }

    /** − / +: the big button opens another mission. Only the target changes (no done marks, no Undo entry). */
    fun pickMission(missions: List<WalkMission>, state: WalkState, index: Int): WalkState {
        val mission = missions.getOrNull(index) ?: return state
        return state.copy(done = LinkedHashSet(state.done), pick = mission.id)
    }

    private val FROM_MISSION = Regex("^[1-9][0-9]{0,4}$")

    /** "Start walk mode from here" (?from=N, 1-based as listed): plain mission numbers only. */
    fun parseFromMission(value: String?): Int? {
        val text = value?.trim() ?: return null
        return if (FROM_MISSION.matches(text)) text.toInt() else null
    }

    /** The big button opens mission N, like pressing + N−1 times; saved progress (done, in progress, Undo) is kept. */
    fun startAtMission(missions: List<WalkMission>, state: WalkState, number: Int?): WalkState {
        val index = if (number != null) number - 1 else -1
        if (index < 0 || index >= missions.size || targetMissionIndex(missions, state) == index) return state
        return pickMission(missions, state, index)
    }

    /**
     * − (step -1) / + (step 1) from the mission the big button opens now; stays put at the first / last mission.
     * Once the banner is complete, the complete screen counts as the place after the last mission: − there picks
     * the last mission, + from the last mission goes back to the complete screen.
     */
    fun stepTarget(missions: List<WalkMission>, state: WalkState, step: Int): WalkState {
        val from = targetMissionIndex(missions, state)
        if (from < 0) return if (step < 0 && missions.isNotEmpty()) pickMission(missions, state, missions.size - 1) else state
        val index = from + step
        if (index >= missions.size && isWalkFinished(missions, state)) return state.copy(done = LinkedHashSet(state.done), pick = null)
        if (index < 0 || index >= missions.size) return state
        return pickMission(missions, state, index)
    }

    /** Whether − / + would move anything (else the button is disabled). */
    fun canStepTarget(missions: List<WalkMission>, state: WalkState, step: Int) = stepTarget(missions, state, step) !== state

    fun undoWalk(state: WalkState): WalkState {
        val last = state.history.lastOrNull() ?: return state
        return WalkState(last.current, LinkedHashSet(last.done), last.pick, state.history.dropLast(1))
    }

    // -----------------------------------------------------------------------------------------------------------
    // Saved as the same JSON as the website's localStorage entry ({ current, done, pick, history, updatedAt }).

    fun isEmpty(state: WalkState) = state.current == null && state.done.isEmpty() && state.pick == null && state.history.isEmpty()

    fun encodeState(state: WalkState, now: Long = System.currentTimeMillis()): String = buildJsonObject {
        putSnapshot(snapshot(state))
        put("history", buildJsonArray { state.history.forEach { add(buildJsonObject { putSnapshot(it) }) } })
        put("updatedAt", now)
    }.toString()

    private fun JsonObjectBuilder.putSnapshot(s: WalkSnapshot) {
        put("current", s.current)
        put("done", buildJsonArray { s.done.forEach { add(JsonPrimitive(it)) } })
        put("pick", s.pick)
    }

    /** The saved state; anything broken comes back as a fresh walk. */
    fun decodeState(json: String?): WalkState {
        if (json.isNullOrBlank()) return emptyWalkState()
        return try {
            val parsed = ApiJson.parseToJsonElement(json) as? JsonObject ?: return emptyWalkState()
            WalkState(
                current = idOrNull(parsed["current"]),
                done = LinkedHashSet(strings(parsed["done"])),
                pick = idOrNull(parsed["pick"]),
                history = ((parsed["history"] as? JsonArray) ?: JsonArray(emptyList()))
                    .mapNotNull { it as? JsonObject }
                    .map { WalkSnapshot(idOrNull(it["current"]), strings(it["done"]), idOrNull(it["pick"])) }
                    .takeLast(HISTORY_LIMIT),
            )
        } catch (e: Exception) {
            emptyWalkState()
        }
    }

    private fun idOrNull(value: JsonElement?): String? = (value as? JsonPrimitive)?.takeIf { it.isString }?.content
    private fun strings(value: JsonElement?): List<String> =
        ((value as? JsonArray) ?: JsonArray(emptyList())).mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content }

    // -----------------------------------------------------------------------------------------------------------
    /**
     * The tap on "Open mission N", in this order: (1) copy the answer, (2) save the state, (3) open the Ingress
     * link. Tapped before the passphrase answers have loaded: pass [waitForPassphrases] (the mission's passphrases
     * once loaded, or null when they didn't arrive in time); the state is saved first then, and nothing is copied
     * when the answer turns out unknown or doesn't arrive (never the guess).
     */
    suspend fun openMissionTap(
        missions: List<WalkMission>,
        state: WalkState,
        index: Int,
        passphrases: List<WalkPassphrase>?,
        waitForPassphrases: (suspend () -> List<WalkPassphrase>?)? = null,
        writeClipboard: (String) -> Boolean,
        save: (WalkState) -> Unit,
        navigate: (String) -> Unit,
    ): TapResult {
        val mission = missions.getOrNull(index)
        val url = mission?.url ?: return TapResult(state, null)
        val next = openMission(missions, state, index)
        val copied: String?
        if (waitForPassphrases != null) {
            save(next)
            val loaded = try { waitForPassphrases() } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; null }
            copied = passphraseToCopy(loaded)?.takeIf { writeClipboard(it) }
        } else {
            copied = passphraseToCopy(passphrases)?.takeIf { writeClipboard(it) }
            save(next)
        }
        navigate(url)
        return TapResult(next, copied)
    }

    /** Distance to where a mission starts (straight line). */
    fun distanceMeters(from: LatLng?, to: LatLng?): Double? {
        if (from == null || to == null) return null
        if (!listOf(from.latitude, from.longitude, to.latitude, to.longitude).all { it.isFinite() }) return null
        fun rad(d: Double) = d * Math.PI / 180
        val dLat = rad(to.latitude - from.latitude)
        val dLng = rad(to.longitude - from.longitude)
        val sLat = sin(dLat / 2)
        val sLng = sin(dLng / 2)
        val a = sLat * sLat + cos(rad(from.latitude)) * cos(rad(to.latitude)) * sLng * sLng
        return 6371000 * 2 * atan2(sqrt(a), sqrt(1 - a))
    }

    /** The Navigate button: only when the mission starts more than 1 km away. */
    fun navigateTarget(mission: WalkMission?, position: LatLng?): NavigateTarget? {
        val start = mission?.start ?: return null
        val distance = distanceMeters(position, start) ?: return null
        return if (distance > NAVIGATE_MIN_METERS) NavigateTarget(distance, start) else null
    }
}

data class LatLng(val latitude: Double, val longitude: Double)

data class PassphraseStep(val stepIndex: Int, val title: String)

data class WalkMission(
    val index: Int,
    val number: Int,
    val id: String,
    val title: String,
    val start: LatLng?,
    val passphrases: List<PassphraseStep>,
    val url: String?,
)

data class Answer(val text: String?, val known: Boolean, val guess: String?)

data class WalkPassphrase(
    val stepIndex: Int,
    val title: String,
    val order: Int,
    val text: String?,
    val known: Boolean,
    val guess: String?,
)

data class WalkSnapshot(val current: String?, val done: List<String>, val pick: String?)

data class WalkState(
    val current: String? = null,
    val done: Set<String> = emptySet(),
    val pick: String? = null,
    val history: List<WalkSnapshot> = emptyList(),
)

data class TapResult(val state: WalkState, val copied: String?)

data class NavigateTarget(val distance: Double, val start: LatLng)

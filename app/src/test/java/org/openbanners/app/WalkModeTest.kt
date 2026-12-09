package org.openbanners.app

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.openbanners.app.data.BannerLinks
import org.openbanners.app.data.Mission
import org.openbanners.app.data.PassphraseAnswer
import org.openbanners.app.data.Poi
import org.openbanners.app.data.Step
import org.openbanners.app.walk.Answer
import org.openbanners.app.walk.LatLng
import org.openbanners.app.walk.PassphraseStep
import org.openbanners.app.walk.WalkMode
import org.openbanners.app.walk.WalkMode.buildWalkMissions
import org.openbanners.app.walk.WalkMode.canStepTarget
import org.openbanners.app.walk.WalkMode.doneCount
import org.openbanners.app.walk.WalkMode.emptyWalkState
import org.openbanners.app.walk.WalkMode.isBannerComplete
import org.openbanners.app.walk.WalkMode.isWalkFinished
import org.openbanners.app.walk.WalkMode.missionPassphrases
import org.openbanners.app.walk.WalkMode.openMission
import org.openbanners.app.walk.WalkMode.parseFromMission
import org.openbanners.app.walk.WalkMode.passphraseAnswer
import org.openbanners.app.walk.WalkMode.passphraseToCopy
import org.openbanners.app.walk.WalkMode.pickMission
import org.openbanners.app.walk.WalkMode.startAtMission
import org.openbanners.app.walk.WalkMode.stepTarget
import org.openbanners.app.walk.WalkMode.targetMissionIndex
import org.openbanners.app.walk.WalkMode.undoWalk
import org.openbanners.app.walk.WalkPassphrase
import org.openbanners.app.walk.WalkState

/** Port of the website's src/walkMode.test.js (the logic; clipboard and localStorage are Android's here). */
class WalkModeTest {
    private fun poi(latitude: Double, longitude: Double, title: String) = Poi(latitude = latitude, longitude = longitude, title = title, type = "portal")
    private fun hack(latitude: Double, title: String) = Step(objective = "hack", poi = poi(latitude, 4.0, title))
    private fun pass(latitude: Double, title: String) = Step(objective = "enterPassphrase", poi = poi(latitude, 4.0, title))

    // Mission 1: one passphrase. (Position 1: a filler slot.) Mission 2: two passphrases. Mission 3: none. Mission 4: one.
    private val banner = mapOf(
        "0" to Mission(id = "m1", title = "One", steps = listOf(hack(52.0, "A"), pass(52.001, "Fountain"))),
        "2" to Mission(id = "m2", title = "Two", steps = listOf(pass(52.002, "Statue"), hack(52.003, "B"), pass(52.004, "Plaque"))),
        "3" to Mission(id = "m3", title = "Three", steps = listOf(hack(52.005, "C"))),
        "4" to Mission(id = "m4", title = "Four", steps = listOf(pass(52.006, "Gate"))),
    )
    private val missions = buildWalkMissions(banner)
    private var nextId = 1L
    private fun live(missionId: String, stepIndex: Int, answer: String, kind: String = "text", status: String = "live") =
        PassphraseAnswer(id = nextId++, missionId = missionId, stepIndex = stepIndex, answer = answer, kind = kind, status = status)
    private fun byStepOf(vararg answers: PassphraseAnswer) = answers.toList().groupBy { it.missionId + ":" + it.stepIndex }
    private fun done(state: WalkState) = state.done.toList()

    // --- walk missions

    @Test fun listsMissionsInBannerOrderWithoutFillerSlots() {
        assertEquals(listOf(1 to "m1", 2 to "m2", 3 to "m3", 4 to "m4"), missions.map { it.number to it.id })
        assertEquals(LatLng(52.0, 4.0), missions[0].start)
        assertEquals(listOf(PassphraseStep(0, "Statue"), PassphraseStep(2, "Plaque")), missions[1].passphrases)
        assertEquals(emptyList<PassphraseStep>(), missions[2].passphrases)
        assertEquals(BannerLinks.ingressMission("m1"), missions[0].url)
    }

    @Test fun ordersByPositionNotByKeyText() {
        val many = (0 until 12).associate { it.toString() to Mission(id = "x" + it, steps = listOf(hack(52.0, "P"))) }
        assertEquals((0 until 12).map { "x" + it }, buildWalkMissions(many).map { it.id })
    }

    @Test fun leavesOutPassphrasesOnDeletedPortals() {
        val gone = Step(objective = "enterPassphrase", poi = Poi(latitude = 52.01, longitude = 4.0, title = "Big Chilis", type = "unavailable"))
        val walk = buildWalkMissions(mapOf(
            "0" to Mission(id = "g1", title = "Only gone", steps = listOf(gone, hack(52.011, "D"))),
            "1" to Mission(id = "g2", title = "Mixed", steps = listOf(gone, pass(52.012, "Gate"))),
        ))
        assertEquals(emptyList<PassphraseStep>(), walk[0].passphrases)
        assertEquals(listOf(PassphraseStep(1, "Gate")), walk[1].passphrases)
        // The start skips the deleted portal too.
        assertEquals(LatLng(52.011, 4.0), walk[0].start)
        // The button copies the passphrase still asked for, not the deleted one's answer.
        val byStep = byStepOf(live("g2", 0, "old"), live("g2", 1, "gate"))
        assertEquals("gate", passphraseToCopy(missionPassphrases(walk[1], byStep)))
    }

    @Test fun answersLikeTheOverlay() {
        val byStep = byStepOf(
            live("m2", 0, "older", status = "pending"),
            live("m2", 0, " lion "),
            live("m2", 0, "tiger"),
            live("m1", 1, "x", kind = "number"),
        )
        assertEquals(Answer("lion", true, null), passphraseAnswer(missions[1], 0, byStep))
        assertEquals(Answer("1", true, null), passphraseAnswer(missions[0], 1, byStep))
        assertEquals(Answer(null, false, "2"), passphraseAnswer(missions[1], 2, byStep))
        // Authors opted out: no answer and no guess.
        assertEquals(Answer(null, false, null), passphraseAnswer(missions[1], 0, byStep, optedOut = true))
    }

    @Test fun optedOutLikeTheWebsite() {
        assertFalse(WalkMode.isOptedOut(null))
        assertFalse(WalkMode.isOptedOut(JsonNull))
        assertFalse(WalkMode.isOptedOut(JsonArray(emptyList())))
        assertTrue(WalkMode.isOptedOut(JsonArray(listOf(JsonObject(mapOf("scope" to JsonPrimitive("banner")))))))
        assertTrue(WalkMode.isOptedOut(JsonPrimitive(true)))
        assertFalse(WalkMode.isOptedOut(JsonPrimitive(false)))
    }

    @Test fun copiesOnlyTheFirstKnownPassphrase() {
        val byStep = byStepOf(live("m1", 1, "fish"), live("m2", 0, "lion"), live("m2", 2, "bear"), live("m4", 9, "wrong step"))
        assertEquals("fish", passphraseToCopy(missionPassphrases(missions[0], byStep)))
        assertEquals("lion", passphraseToCopy(missionPassphrases(missions[1], byStep)))
        assertNull(passphraseToCopy(missionPassphrases(missions[2], byStep)))
        assertNull(passphraseToCopy(missionPassphrases(missions[3], byStep)))
        // First unknown, second known: copies nothing (pasting the second at the first would be wrong).
        assertNull(passphraseToCopy(missionPassphrases(missions[1], byStepOf(live("m2", 2, "bear")))))
    }

    // --- which mission the big button opens

    @Test fun startsAtMissionOneThenTheMissionAfterTheOneOpenedLast() {
        var state = emptyWalkState()
        assertEquals(0, targetMissionIndex(missions, state))
        state = openMission(missions, state, 0)
        assertEquals("m1", state.current)
        assertEquals(1, targetMissionIndex(missions, state))
        assertEquals(0, doneCount(missions, state))
        state = openMission(missions, state, 1)
        assertEquals(listOf("m1"), done(state))
        assertEquals(2, targetMissionIndex(missions, state))
        assertEquals(1, doneCount(missions, state))
    }

    @Test fun marksEveryMissionBeforeTheOneOpenedDone() {
        val state = openMission(missions, emptyWalkState(), 2)
        assertEquals(listOf("m1", "m2"), done(state).sorted())
        assertEquals(3, targetMissionIndex(missions, state))
        assertEquals(2, doneCount(missions, state))
    }

    @Test fun minusPlusMoveTheTargetWithoutMarkingAnything() {
        var state = openMission(missions, emptyWalkState(), 0)
        val doneBefore = done(state)
        val history = state.history.size
        assertEquals(1, targetMissionIndex(missions, state))
        state = stepTarget(missions, state, 1)
        assertEquals(2, targetMissionIndex(missions, state))
        state = stepTarget(missions, state, 1)
        assertEquals(3, targetMissionIndex(missions, state))
        // Last mission: + stays put.
        assertSame(state, stepTarget(missions, state, 1))
        state = stepTarget(missions, state, -1)
        state = stepTarget(missions, state, -1)
        state = stepTarget(missions, state, -1)
        assertEquals(0, targetMissionIndex(missions, state))
        // First mission: − stays put.
        assertSame(state, stepTarget(missions, state, -1))
        assertEquals(doneBefore, done(state))
        assertEquals("m1", state.current)
        assertEquals(history, state.history.size)
    }

    @Test fun opensThePickedMissionAndGoesOnAfterIt() {
        var state = openMission(missions, emptyWalkState(), 0)
        state = pickMission(missions, state, 3)
        assertEquals(3, targetMissionIndex(missions, state))
        state = openMission(missions, state, 3)
        assertNull(state.pick)
        // m1..m3 are done now, m4 is in progress: banner complete.
        assertTrue(isBannerComplete(missions, state))
    }

    @Test fun isCompleteAfterOpeningTheLastMission() {
        var state = emptyWalkState()
        for (index in missions.indices) {
            assertFalse(isBannerComplete(missions, state))
            state = openMission(missions, state, index)
        }
        assertEquals(-1, targetMissionIndex(missions, state))
        assertTrue(isBannerComplete(missions, state))
        assertEquals(4, doneCount(missions, state))
    }

    @Test fun minusPlusAlsoWorkOnceComplete() {
        var state = emptyWalkState()
        missions.indices.forEach { state = openMission(missions, state, it) }
        val history = state.history.size
        assertTrue(isBannerComplete(missions, state))
        assertFalse(canStepTarget(missions, state, 1))
        assertSame(state, stepTarget(missions, state, 1))
        assertTrue(canStepTarget(missions, state, -1))

        state = stepTarget(missions, state, -1)
        assertEquals(3, targetMissionIndex(missions, state))
        assertFalse(isBannerComplete(missions, state))
        assertTrue(isWalkFinished(missions, state))
        // Still all done: picking a mission marks nothing.
        assertEquals(4, doneCount(missions, state))
        state = stepTarget(missions, state, -1)
        assertEquals(2, targetMissionIndex(missions, state))
        state = stepTarget(missions, state, 1)
        assertEquals(3, targetMissionIndex(missions, state))
        assertTrue(canStepTarget(missions, state, 1))
        state = stepTarget(missions, state, 1)
        assertNull(state.pick)
        assertTrue(isBannerComplete(missions, state))
        assertEquals(history, state.history.size)
        assertEquals("m4", state.current)
    }

    @Test fun openingAMissionPickedOnTheCompleteScreenEndsCompleteAgain() {
        var state = emptyWalkState()
        missions.indices.forEach { state = openMission(missions, state, it) }
        state = stepTarget(missions, state, -1)
        state = stepTarget(missions, state, -1)
        state = openMission(missions, state, targetMissionIndex(missions, state))
        assertEquals("m3", state.current)
        assertTrue(isBannerComplete(missions, state))
        assertEquals(4, doneCount(missions, state))
    }

    @Test fun plusAtTheLastMissionStaysPutWhileNotComplete() {
        var state = openMission(missions, emptyWalkState(), 0)
        state = pickMission(missions, state, 3)
        assertFalse(canStepTarget(missions, state, 1))
        assertSame(state, stepTarget(missions, state, 1))
    }

    @Test fun undoesStepByStep() {
        var state = openMission(missions, emptyWalkState(), 0)
        state = openMission(missions, state, 1)
        state = undoWalk(state)
        assertEquals("m1", state.current)
        assertEquals(0, state.done.size)
        state = undoWalk(state)
        assertNull(state.current)
        assertSame(state, undoWalk(state))
    }

    // --- starting at mission N (?from=N)

    @Test fun readsOnlyPlainMissionNumbers() {
        assertEquals(5, parseFromMission("5"))
        assertEquals(12, parseFromMission(" 12 "))
        for (bad in listOf(null, "", "0", "-1", "1.5", "abc", "5x", "1e2", "999999")) assertNull(bad, parseFromMission(bad))
    }

    @Test fun pointsTheBigButtonAtMissionNWithoutMarkingAnything() {
        val fresh = emptyWalkState()
        val state = startAtMission(missions, fresh, 3)
        assertEquals(2, targetMissionIndex(missions, state))
        assertEquals(emptyList<String>(), done(state))
        assertNull(state.current)
        assertEquals(0, state.history.size)
        assertEquals(0, doneCount(missions, state))
        var pressed = fresh
        pressed = stepTarget(missions, pressed, 1)
        pressed = stepTarget(missions, pressed, 1)
        assertEquals(pressed, state)
        // − / + go on from there.
        assertEquals(1, targetMissionIndex(missions, stepTarget(missions, state, -1)))
        assertEquals(3, targetMissionIndex(missions, stepTarget(missions, state, 1)))
    }

    @Test fun leavesTheStateAloneForMissionOneAndNonMissions() {
        val fresh = emptyWalkState()
        assertSame(fresh, startAtMission(missions, fresh, 1))
        for (bad in listOf(0, -2, 5, 99, null)) assertSame(fresh, startAtMission(missions, fresh, bad))
    }

    @Test fun keepsSavedProgressOnlyTheTargetMoves() {
        var saved = openMission(missions, emptyWalkState(), 0)
        saved = openMission(missions, saved, 1)
        // Mission 1 done, mission 2 in progress, the big button on mission 3.
        assertEquals(2, targetMissionIndex(missions, saved))
        val back = startAtMission(missions, saved, 1)
        assertEquals(0, targetMissionIndex(missions, back))
        assertEquals(listOf("m1"), done(back))
        assertEquals("m2", back.current)
        assertEquals(saved.history, back.history)
        assertEquals(1, doneCount(missions, back))
        val ahead = startAtMission(missions, saved, 4)
        assertEquals(3, targetMissionIndex(missions, ahead))
        assertEquals(listOf("m1"), done(ahead))
        // Already the target: nothing changes.
        assertSame(saved, startAtMission(missions, saved, 3))
        // Out of range: nothing changes either.
        assertSame(saved, startAtMission(missions, saved, 9))
    }

    // --- tapping Open mission N

    private val tapAnswers = byStepOf(live("m1", 1, "fish"), live("m2", 0, "lion"))

    private suspend fun tap(index: Int, state: WalkState = emptyWalkState(), clipboardResult: Boolean = true): Pair<List<Pair<String, String?>>, org.openbanners.app.walk.TapResult> {
        val calls = mutableListOf<Pair<String, String?>>()
        val result = WalkMode.openMissionTap(
            missions = missions, state = state, index = index,
            passphrases = missionPassphrases(missions[index], tapAnswers),
            writeClipboard = { text -> calls += "copy" to text; clipboardResult },
            save = { next -> calls += "save" to next.current },
            navigate = { url -> calls += "navigate" to url },
        )
        return calls to result
    }

    @Test fun copiesFirstThenSavesThenOpensIngress() = runTest {
        val (calls, result) = tap(0)
        assertEquals("fish", result.copied)
        assertEquals(listOf("copy" to "fish", "save" to "m1", "navigate" to BannerLinks.ingressMission("m1")), calls)
    }

    @Test fun copiesTheFirstOfTwoPassphrases() = runTest {
        val (calls, _) = tap(1, openMission(missions, emptyWalkState(), 0))
        assertEquals("copy" to "lion", calls[0])
    }

    @Test fun copiesNothingForUnknownOrNoPassphraseAndStillOpensIngress() = runTest {
        for (index in listOf(2, 3)) {
            val (calls, result) = tap(index)
            assertNull(result.copied)
            assertEquals(listOf("save" to missions[index].id, "navigate" to BannerLinks.ingressMission(missions[index].id)), calls)
        }
    }

    @Test fun stillOpensIngressWhenTheClipboardRefuses() = runTest {
        val (calls, result) = tap(0, clipboardResult = false)
        assertNull(result.copied)
        assertEquals(listOf("copy", "save", "navigate"), calls.map { it.first })
    }

    @Test fun tapBeforeAnswersLoadedWaitsThenCopiesTheRealAnswerNeverTheGuess() = runTest {
        val calls = mutableListOf<Pair<String, String?>>()
        val loaded = WalkMode.openMissionTap(
            missions, emptyWalkState(), 0, passphrases = null,
            waitForPassphrases = { missionPassphrases(missions[0], tapAnswers) },
            writeClipboard = { calls += "copy" to it; true }, save = { calls += "save" to it.current }, navigate = { calls += "navigate" to it },
        )
        assertEquals("fish", loaded.copied)
        assertEquals(listOf("save", "copy", "navigate"), calls.map { it.first })
        // Didn't arrive in time / unknown: nothing copied, Ingress still opens.
        for (late in listOf<List<WalkPassphrase>?>(null, missionPassphrases(missions[0], emptyMap()))) {
            calls.clear()
            val result = WalkMode.openMissionTap(
                missions, emptyWalkState(), 0, passphrases = null, waitForPassphrases = { late },
                writeClipboard = { calls += "copy" to it; true }, save = { calls += "save" to it.current }, navigate = { calls += "navigate" to it },
            )
            assertNull(result.copied)
            assertEquals(listOf("save", "navigate"), calls.map { it.first })
        }
    }

    // --- walk state on this device

    @Test fun comesBackAsItWasSaved() {
        val state = openMission(missions, openMission(missions, emptyWalkState(), 0), 1)
        val back = WalkMode.decodeState(WalkMode.encodeState(state))
        assertEquals("m2", back.current)
        assertEquals(listOf("m1"), done(back))
        assertEquals(2, targetMissionIndex(missions, back))
        assertEquals("m1", undoWalk(back).current)
    }

    @Test fun readsTheWebsitesJsonAndSurvivesBrokenData() {
        val website = """{"current":"m2","done":["m1",3],"pick":null,"history":[{"current":"m1","done":[],"pick":null},"x"],"updatedAt":1}"""
        val state = WalkMode.decodeState(website)
        assertEquals(WalkState("m2", setOf("m1"), null, listOf(org.openbanners.app.walk.WalkSnapshot("m1", emptyList(), null))), state)
        assertEquals(emptyWalkState(), WalkMode.decodeState("{nope"))
        assertEquals(emptyWalkState(), WalkMode.decodeState(null))
        assertEquals(emptyWalkState(), WalkMode.decodeState("[1]"))
        assertTrue(WalkMode.isEmpty(emptyWalkState()))
        assertFalse(WalkMode.isEmpty(openMission(missions, emptyWalkState(), 0)))
    }

    @Test fun historyIsCappedAt30() {
        var state = emptyWalkState()
        repeat(40) { state = openMission(missions, state, it % missions.size) }
        assertEquals(30, state.history.size)
        assertEquals(30, WalkMode.decodeState(WalkMode.encodeState(state)).history.size)
    }

    // --- Navigate

    @Test fun navigateShowsOnlyWhenTheMissionStartsMoreThan1KmAway() {
        val mission = missions[0]
        // 0.009° latitude ≈ 1 km.
        assertNull(WalkMode.navigateTarget(mission, LatLng(52.005, 4.0)))
        assertNull(WalkMode.navigateTarget(mission, null))
        val far = WalkMode.navigateTarget(mission, LatLng(52.0207, 4.0))
        assertNotNull(far)
        assertEquals(23L, Math.round(far!!.distance / 100))
        assertEquals(LatLng(52.0, 4.0), far.start)
    }
}

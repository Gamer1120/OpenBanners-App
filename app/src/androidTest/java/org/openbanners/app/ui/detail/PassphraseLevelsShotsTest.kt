package org.openbanners.app.ui.detail

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.openbanners.app.data.ApiJson
import org.openbanners.app.data.BannerDetail
import org.openbanners.app.data.BannerFacts
import org.openbanners.app.data.PassphraseAnswer
import org.openbanners.app.data.PassphraseListing
import org.openbanners.app.data.PassphraseListing.Confirmations
import org.openbanners.app.data.ThemeMode
import org.openbanners.app.i18n.I18n
import org.openbanners.app.i18n.t
import org.openbanners.app.i18n.tn
import org.openbanners.app.ui.theme.OpenBannersTheme
import java.io.File

/**
 * Screenshots of the bronze/silver/gold badge, the medal explanation, the author's Verify and the after-Done popup
 * with FAKED confirmations (production has no confirmed banner yet). No network: everything is local data.
 * Run on the emulator: ./gradlew :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=org.openbanners.app.ui.detail.PassphraseLevelsShotsTest
 * Pictures land in the app's external files dir, folder "levels-shots".
 */
@RunWith(AndroidJUnit4::class)
class PassphraseLevelsShotsTest {
    @get:Rule val rule = createComposeRule()

    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val set = "abcdefghijklmnopqrstuv"

    private val detail = ApiJson.decodeFromString(BannerDetail.serializer(), """{"id":"jokerface-9e4c","title":"Jokerface","numberOfMissions":2,"missions":{
        "0":{"id":"m1","steps":[{"objective":"hack","poi":{"id":"p1","type":"portal"}},{"objective":"enterPassphrase","poi":{"id":"p2","type":"portal"}}]},
        "1":{"id":"m2","steps":[{"objective":"enterPassphrase","poi":{"id":"p3","type":"portal"}}]}}}""")

    private fun live(id: Long, mission: String, index: Int, step: Int, answer: String, source: String = "user") =
        PassphraseAnswer(id = id, missionId = mission, missionIndex = index, stepIndex = step, kind = "text", source = source, status = "live", answer = answer)

    private val answers = listOf(live(1, "m1", 0, 1, "joker"), live(2, "m2", 1, 0, "batman"))

    private fun listing(c: Confirmations, author: Boolean = false) =
        PassphraseListing(bannerId = "jokerface-9e4c", answers = answers, confirmations = c, viewer = PassphraseListing.Viewer(if (author) "Author" else "Agent", isAuthor = author))

    private val bronze = Confirmations(set, agents = 1, others = 1, level = "bronze")
    private val silver = Confirmations(set, agents = 3, others = 3, level = "silver")
    private val gold = Confirmations(set, agents = 2, others = 2, author = true, level = "gold")

    private fun language(code: String) {
        if (code == "en") { I18n.setCatalogForTests("en", emptyMap()); return }
        val assets = instrumentation.targetContext.assets
        val read = { p: String -> I18n.parseCatalog(assets.open(p).bufferedReader().readText()) }
        I18n.setCatalogForTests(code, read("i18n/$code.json") + read("i18n-app/$code.json"))
    }

    private fun shot(name: String) {
        rule.waitForIdle()
        Thread.sleep(400)
        val bitmap = instrumentation.uiAutomation.takeScreenshot()
        val dir = File(instrumentation.targetContext.getExternalFilesDir(null), "levels-shots").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun clickText(text: String) = rule.onAllNodesWithText(text).onFirst().performClick()

    @Composable
    private fun Screen(content: @Composable () -> Unit) = OpenBannersTheme(ThemeMode.LIGHT, dynamicColor = false) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp)) { content() }
        }
    }

    @Test fun shots() {
        var scene by mutableStateOf(0)
        var content: @Composable () -> Unit = {}
        rule.setContent { key(scene) { Screen { content() } } }
        fun show(c: @Composable () -> Unit) { rule.runOnIdle { content = c; scene++ } }
        for (code in listOf("en", "nl")) {
            language(code)

            // The passphrase card (Missions tab) with bronze, explanation open.
            show {
                Text("FAKED data: bronze", style = MaterialTheme.typography.labelSmall)
                PassphrasePanel(detail, listing(bronze), null, false, true, PassphraseActions(), {}, {})
            }
            clickText(t("What do the medals mean?"))
            shot("$code-fake-card-bronze-explained")

            // Known answers nobody has confirmed: the grey "No medal yet" badge (website #59), explanation open.
            show {
                Text("FAKED data: no medal", style = MaterialTheme.typography.labelSmall)
                PassphrasePanel(detail, listing(Confirmations(set, level = "none")), null, false, true, PassphraseActions(), {}, {})
            }
            clickText(t("What do the medals mean?"))
            shot("$code-fake-card-nomedal-explained")

            // No answers known: no badge at all.
            show {
                Text("FAKED data: no answers known", style = MaterialTheme.typography.labelSmall)
                PassphrasePanel(detail, PassphraseListing(bannerId = "jokerface-9e4c", confirmations = Confirmations(null)), null, false, true, PassphraseActions(), {}, {})
            }
            shot("$code-fake-card-noanswers")

            show {
                Text("FAKED data: after-Done popup, no medal", style = MaterialTheme.typography.labelSmall)
                ConfirmPrompt(listing(Confirmations(set, level = "none")), missing = 1, confirmed = false, error = null, busy = false, actions = PassphraseActions(), onShowAnswers = {}, onSignIn = {}, signedIn = true)
            }
            shot("$code-fake-popup-confirm-nomedal")

            // "Thanks!" while still no medal (you added an answer yourself): no badge.
            show {
                ConfirmPrompt(listing(Confirmations(set, agents = 1, level = "none", mine = true)), missing = 0, confirmed = true, error = null, busy = false, actions = PassphraseActions(), onShowAnswers = {}, onSignIn = {}, signedIn = true)
            }
            shot("$code-fake-popup-thanks-nomedal")

            show {
                Text("FAKED data: silver", style = MaterialTheme.typography.labelSmall)
                PassphrasePanel(detail, listing(silver), null, false, true, PassphraseActions(), {}, {})
            }
            shot("$code-fake-card-silver")

            // A verified author who hasn't verified yet (bronze from 1 agent): the Verify button.
            show {
                Text("FAKED data: verified author, not verified yet", style = MaterialTheme.typography.labelSmall)
                PassphrasePanel(detail, listing(bronze, author = true), null, false, true, PassphraseActions(), {}, {})
            }
            shot("$code-fake-card-author-verify")

            show {
                Text("FAKED data: gold, author verified", style = MaterialTheme.typography.labelSmall)
                PassphrasePanel(detail, listing(gold.copy(mine = true), author = true), null, false, true, PassphraseActions(), {}, {})
                PassphrasePanel(detail, listing(Confirmations(set, author = true, level = "gold")), null, false, true, PassphraseActions(), {}, {},
                    modifier = Modifier.padding(top = 12.dp))
            }
            shot("$code-fake-card-gold")

            // After Done: "Were these passphrases correct?" with 1 answer unknown and the list unfolded.
            show {
                Text("FAKED data: after-Done popup", style = MaterialTheme.typography.labelSmall)
                ConfirmPrompt(listing(bronze), missing = 1, confirmed = false, error = null, busy = false, actions = PassphraseActions(), onShowAnswers = {}, onSignIn = {}, signedIn = true)
            }
            clickText(tn("Show {count} answer", "Show all {count} answers", BannerFacts.knownAnswers(listing(bronze)).size))
            shot("$code-fake-popup-confirm")

            // After Yes: "Thanks!" with the new medal and Undo.
            show {
                ConfirmPrompt(listing(silver.copy(mine = true)), missing = 0, confirmed = true, error = null, busy = false, actions = PassphraseActions(), onShowAnswers = {}, onSignIn = {}, signedIn = true)
            }
            shot("$code-fake-popup-thanks")

            // No answers known: the old mission-number question.
            show {
                DonePrompt(detail, DetailState(detail = detail, passphrases = PassphraseListing(confirmations = Confirmations(null)), donePrompt = BannerFacts.DonePromptKind.FILL),
                    PassphraseActions(), {}, {}, {}, true)
            }
            shot("$code-fake-popup-fill")
        }
        I18n.setCatalogForTests("en", emptyMap())
    }
}

package org.openbanners.app.ui.detail

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.openbanners.app.data.BannerDetail
import org.openbanners.app.data.BannerFacts
import org.openbanners.app.data.PassphraseAnswer
import org.openbanners.app.data.PassphraseListing
import org.openbanners.app.data.blockedScope
import org.openbanners.app.i18n.t
import org.openbanners.app.i18n.tn

/**
 * What the passphrase card and the after-Done prompt can do. The screen wires them to its BannerDetailViewModel
 * ([BannerDetailViewModel.passphraseActions]); previews and UI tests pass no-ops.
 */
data class PassphraseActions(
    val unblock: (scope: String) -> Unit = {},
    val fillMissionNumbers: (slots: List<BannerFacts.Slot>, fromPrompt: Boolean) -> Unit = { _, _ -> },
    val takeBack: (ids: List<Long>) -> Unit = {},
    val approve: (answerId: Long) -> Unit = {},
    val deleteAnswer: (answerId: Long) -> Unit = {},
    val objectTo: (scope: String) -> Unit = {},
    /** POST /confirmation for the answer set shown: from the after-Done prompt, or the author's Verify. */
    val confirmAnswers: (fromPrompt: Boolean) -> Unit = {},
    /** DELETE /confirmation (Undo). */
    val unconfirmAnswers: (fromPrompt: Boolean) -> Unit = {},
    val closeDonePrompt: () -> Unit = {},
    val clearFilled: () -> Unit = {},
    val neverAskAfterDone: () -> Unit = {},
)

/** The Missions section's passphrase card (website PassphrasePanel): counts, the medal, the one banner-wide question, Undo, author tools. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PassphrasePanel(
    detail: BannerDetail,
    listing: PassphraseListing?,
    error: String?,
    busy: Boolean,
    signedIn: Boolean,
    actions: PassphraseActions,
    onSignIn: () -> Unit,
    onShowOpen: () -> Unit,
    modifier: Modifier = Modifier,
    verifyError: String? = null,
) {
    val missions = detail.orderedMissions
    if (BannerFacts.passphraseMissions(missions).isEmpty() && !BannerFacts.hasAnyPassphraseStep(missions)) return
    val slots = BannerFacts.slots(missions, listing)
    Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.secondaryContainer, modifier = modifier.fillMaxWidth()) {
        Row(Modifier.padding(14.dp).animateContentSize()) {
            Icon(Icons.Outlined.Key, null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val scope = listing?.blockedScope
                if (scope != null) {
                    Text(if (scope == "author") t("The author asked not to publish passphrases for their banners.") else t("The author asked not to publish passphrases for this banner."),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSecondaryContainer)
                    if (listing.viewer?.isAuthor == true) TextButton(onClick = { actions.unblock(if (scope == "author") "all" else "banner") }, contentPadding = PaddingValues(0.dp)) { Text(t("Allow answers again")) }
                    return@Column
                }
                val known = slots.count { it.live }
                val waiting = slots.count { !it.live && it.pending }
                val open = slots.filter { !it.live && !it.pending }
                Text(t("Passphrases"), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSecondaryContainer)
                Text(
                    when {
                        error != null && listing == null -> t("Couldn’t load the answers.")
                        listing == null -> t("Loading…")
                        else -> tn("{known} of {count} answer known", "{known} of {count} answers known", slots.size, "known" to known.toString()) +
                            (if (waiting > 0) " · " + t("{count} waiting", "count" to waiting) else "")
                    },
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
                if (listing != null && known > 0) PassphraseMedal(listing, explain = true)
                if (listing != null && known == 0 && waiting == 0 && open.isNotEmpty()) {
                    Text(t("On many banners the passphrase is just the mission number: 1 for mission 1, 2 for mission 2, and so on. Is that the case here?"),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSecondaryContainer)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(onClick = { if (signedIn) actions.fillMissionNumbers(open, false) else onSignIn() }, enabled = !busy) { Text(t("Yes, use the mission numbers")) }
                        TextButton(onClick = onShowOpen) { Text(t("No, enter them one by one")) }
                    }
                } else if (listing != null && open.isNotEmpty()) {
                    TextButton(onClick = onShowOpen, contentPadding = PaddingValues(0.dp)) { Text(t("Show the {count} without an answer", "count" to open.size)) }
                }
                val mine = BannerFacts.takeBackable(listing)
                if (mine.isNotEmpty()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(tn("You said {count} answer is its mission number.", "You said {count} answers are their mission number.", mine.size),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSecondaryContainer, modifier = Modifier.weight(1f))
                        TextButton(onClick = { actions.takeBack(mine.map { it.id }) }, enabled = !busy) { Text(t("Undo")) }
                    }
                }
                if (listing?.viewer?.isAuthor == true) AuthorTools(listing, actions, busy, verifyError)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AuthorTools(listing: PassphraseListing, actions: PassphraseActions, busy: Boolean, verifyError: String?) {
    var confirming by remember { mutableStateOf<String?>(null) }
    val pending = listing.answers.filter { it.status == "pending" }
    HorizontalDivider(Modifier.padding(vertical = 4.dp))
    Text(t("You’re an author of this banner"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
    AuthorVerify(listing, busy, verifyError, actions)
    pending.forEach { a ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(t("Mission {mission}, waypoint {waypoint}", "mission" to a.missionIndex + 1, "waypoint" to a.stepIndex + 1), style = MaterialTheme.typography.labelSmall)
                Text((a.answer ?: "") + " · " + t("shows on {date}", "date" to BannerFacts.longDate(a.visibleAt)), style = MaterialTheme.typography.bodyMedium)
            }
            FilledTonalButton(onClick = { actions.approve(a.id) }) { Text(t("Publish")) }
            TextButton(onClick = { actions.deleteAnswer(a.id) }) { Text(t("Delete")) }
        }
    }
    val c = confirming
    if (c != null) {
        Text(if (c == "all") t("This deletes the answers on all your banners for good, and nobody can add new ones.") else t("This deletes the answers on this banner for good, and nobody can add new ones."), style = MaterialTheme.typography.bodySmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { actions.objectTo(c); confirming = null }, colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError)) { Text(t("Delete and block")) }
            TextButton(onClick = { confirming = null }) { Text(t("Cancel")) }
        }
    } else {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { confirming = "banner" }) { Text(t("Don’t publish for this banner")) }
            OutlinedButton(onClick = { confirming = "all" }) { Text(t("Don’t publish for any of my banners")) }
        }
    }
}

/**
 * Website AuthorVerify: a verified author may not walk their own banner, so they verify the live answers here
 * (POST /confirmation, like Yes after Done; the server sees it's the author: gold). Hidden when there's nothing to
 * verify or every answer is already the author's ([BannerFacts.showAuthorVerify]).
 */
@Composable
fun AuthorVerify(listing: PassphraseListing, busy: Boolean, error: String?, actions: PassphraseActions) {
    if (!BannerFacts.showAuthorVerify(listing)) return
    val mine = listing.confirmations?.mine == true
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (mine) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(t("You verified these answers as the author."), style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                TextButton(onClick = { actions.unconfirmAnswers(false) }, enabled = !busy) { Text(t("Undo")) }
            }
        } else {
            Text(t("Check the answers at the waypoints below. When they are all correct, verify them: the banner gets the gold medal."),
                style = MaterialTheme.typography.bodySmall, color = LocalContentColor.current.copy(alpha = 0.8f))
            FilledTonalButton(onClick = { actions.confirmAnswers(false) }, enabled = !busy) {
                Text(BannerFacts.medalEmoji("gold") + " ", modifier = Modifier.clearAndSetSemantics {})
                Text(t("Verify these answers as the author"))
            }
        }
        if (error != null) Text(error, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
    }
}

/** Website pp-medal border colours. */
@Composable
private fun medalColor(level: String) = when (level) {
    "gold" -> Color(0xFFD4A017)
    "silver" -> Color(0xFF8F99A3)
    "bronze" -> Color(0xFFB06A2C)
    else -> MaterialTheme.colorScheme.outline
}

/**
 * The bronze/silver/gold badge (website PassphraseMedal): emoji + text in a pill with the medal's colour as border.
 * The text names the level, so colour is never the only signal; the emoji is decorative. "none" (known answers nobody
 * has confirmed) is a neutral grey "No medal yet" badge (website #59), left out with [hideNone]; nothing without known answers.
 * [explain] adds the folded "What do the medals mean?".
 */
@Composable
fun PassphraseMedal(listing: PassphraseListing?, explain: Boolean = false, hideNone: Boolean = false, modifier: Modifier = Modifier) {
    val text = BannerFacts.visibleMedalText(listing, hideNone)
    if (text.isEmpty()) return
    val level = BannerFacts.passphraseLevel(listing?.confirmations)
    val content = if (level == "none") MaterialTheme.colorScheme.onSurfaceVariant else LocalContentColor.current
    Column(modifier) {
        Surface(shape = RoundedCornerShape(50), border = BorderStroke(2.dp, medalColor(level)), color = Color.Transparent, contentColor = content,
            modifier = Modifier.semantics(mergeDescendants = true) { contentDescription = text }) {
            Row(Modifier.padding(start = 6.dp, end = 10.dp, top = 2.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(BannerFacts.medalEmoji(level), fontSize = 16.sp, modifier = Modifier.clearAndSetSemantics {})
                Spacer(Modifier.width(6.dp))
                Text(text, style = MaterialTheme.typography.labelLarge)
            }
        }
        if (explain) MedalExplanation()
    }
}

/** Website MedalExplanation: a folded list of what the levels mean. */
@Composable
fun MedalExplanation() {
    var open by rememberSaveable { mutableStateOf(false) }
    Column {
        TextButton(onClick = { open = !open }, contentPadding = PaddingValues(0.dp), colors = ButtonDefaults.textButtonColors(contentColor = LocalContentColor.current)) {
            Text(t("What do the medals mean?"), style = MaterialTheme.typography.bodySmall, textDecoration = TextDecoration.Underline)
            Spacer(Modifier.width(4.dp))
            Icon(if (open) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null, Modifier.size(16.dp))
        }
        if (open) Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            listOf(
                "none" to t("No medal: nobody has confirmed the answers yet."),
                "bronze" to t("Bronze: at least 1 agent who didn’t add the answers confirmed them after doing the banner."),
                "silver" to t("Silver: at least 3 such agents confirmed them."),
                "gold" to t("Gold: the banner’s author confirmed them, with an agent name verified on Bannergress."),
            ).forEach { (level, line) ->
                Row {
                    Text(BannerFacts.medalEmoji(level) + " ", style = MaterialTheme.typography.bodySmall, modifier = Modifier.clearAndSetSemantics {})
                    Text(line, style = MaterialTheme.typography.bodySmall)
                }
            }
            Text(t("Only confirmations of the answers as they are now count. When an answer changes, the medal starts over."),
                style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
        }
    }
}

/**
 * Under each passphrase waypoint (website WaypointAnswer): live answers to show/copy, pending ones, add / suggest.
 * No per-answer right/wrong votes any more (2026-12-23): the banner's answers are confirmed as a whole (after Done, or
 * the author's Verify), and a wrong one is corrected with "Suggest a different answer".
 */
@Composable
fun WaypointAnswer(
    missionId: String,
    missionIndex: Int,
    stepIndex: Int,
    deleted: Boolean,
    listing: PassphraseListing?,
    signedIn: Boolean,
    busy: Boolean,
    filledIds: List<Long>?,
    vm: BannerDetailViewModel,
    detail: BannerDetail,
    onSignIn: () -> Unit,
    startOpen: Boolean = false,
    startShown: Boolean = false,
) {
    if (listing == null || listing.isBlocked) return
    val answers = listing.answersFor(missionId, stepIndex)
    val live = answers.filter { it.status == "live" && it.answer != null }
    val pending = answers.filter { it.status == "pending" }
    if (deleted && live.isEmpty() && pending.isEmpty()) return
    var shown by rememberSaveable(missionId, stepIndex) { mutableStateOf(false) }
    var adding by rememberSaveable(missionId, stepIndex) { mutableStateOf(startOpen && live.isEmpty() && pending.isEmpty()) }
    var askRest by rememberSaveable(missionId, stepIndex) { mutableStateOf(false) }
    var text by rememberSaveable(missionId, stepIndex) { mutableStateOf("") }
    val clipboard = LocalClipboardManager.current
    val suggest = live.isNotEmpty() || pending.isNotEmpty()
    // "No, something was wrong" after Done: show the answers, so "Suggest a different answer" is right there.
    LaunchedEffect(startShown) { if (startShown) shown = true }

    Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.fillMaxWidth().padding(start = 26.dp, bottom = 6.dp)) {
        Column(Modifier.padding(10.dp).animateContentSize(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (live.isNotEmpty()) {
                if (!shown) {
                    TextButton(onClick = { shown = true }, contentPadding = PaddingValues(0.dp)) {
                        Icon(Icons.Outlined.Visibility, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp))
                        Text(if (live.size > 1) t("Show answers") else t("Show answer"))
                    }
                } else live.forEach { a -> LiveAnswerRow(a, onCopy = { clipboard.setText(AnnotatedString(a.answer!!)) }) }
            }
            pending.forEach { a ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        (a.answer ?: t("Answer suggested")) + " · " + when {
                            listing.viewer?.isAuthor == true -> t("waiting for you to publish it")
                            a.kind == "number" -> t("mission number, in review")
                            a.reviewed -> t("visible from {date}, unless the author objects", "date" to BannerFacts.longDate(a.visibleAt))
                            else -> t("in review, visible from {date} at the earliest", "date" to BannerFacts.longDate(a.visibleAt))
                        },
                        style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f),
                    )
                    if (a.mine && a.withdrawable) TextButton(onClick = { vm.takeBack(listOf(a.id)) }, enabled = !busy) { Text(t("Take back")) }
                }
            }
            if (live.isEmpty() && pending.isEmpty() && !adding && !askRest) Text(t("No answer known yet"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (askRest) {
                val rest = BannerFacts.slots(detail.orderedMissions, listing).filter { !it.live && !it.pending }
                if (filledIds != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(t("Filled in {count} more as the mission number.", "count" to filledIds.size), style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        TextButton(onClick = { vm.takeBack(filledIds); askRest = false }, enabled = !busy) { Text(t("Undo")) }
                    }
                } else if (rest.isNotEmpty()) {
                    Text(t("That’s the mission number. Are the other passphrases also just their mission number?"), style = MaterialTheme.typography.bodySmall)
                    Row {
                        FilledTonalButton(onClick = { vm.fillMissionNumbers(rest) }, enabled = !busy) { Text(t("Yes, fill in the other {count}", "count" to rest.size)) }
                        TextButton(onClick = { askRest = false }) { Text(t("No")) }
                    }
                }
            }
            if (deleted) return@Column
            if (adding) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(value = text, onValueChange = { text = it.take(200) }, singleLine = true, modifier = Modifier.weight(1f),
                        placeholder = { Text(if (suggest) t("The right answer") else t("The answer")) })
                    TextButton(onClick = {
                        val v = text.trim()
                        if (v.isNotEmpty()) vm.suggest(missionId, missionIndex, stepIndex, v) { isNumber -> askRest = isNumber && !suggest; vm.clearFilled() }
                        text = ""; adding = false
                    }, enabled = text.isNotBlank()) { Text(t("Save")) }
                    IconButton(onClick = { adding = false; text = "" }) { Icon(Icons.Outlined.Close, t("Cancel")) }
                }
            } else if (live.isEmpty() || shown) {
                TextButton(onClick = { if (signedIn) adding = true else onSignIn() }, contentPadding = PaddingValues(0.dp)) {
                    Icon(Icons.Outlined.Add, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp))
                    Text(if (suggest) t("Suggest a different answer") else t("Add answer"))
                }
            }
        }
    }
}

@Composable
private fun LiveAnswerRow(a: PassphraseAnswer, onCopy: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(a.answer!!, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Text(when { a.source == "author" -> t("From the author"); a.kind == "number" -> t("Mission number"); else -> t("Suggested") },
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        IconButton(onClick = onCopy) { Icon(Icons.Outlined.ContentCopy, t("Copy"), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

/**
 * PassphraseDonePrompt: "Nice, banner done!" right after Done. FILL (no answers known): were the passphrases the
 * mission numbers? CONFIRM (answers known): were these passphrases correct? Yes confirms this answer set for the whole
 * banner (bronze/silver/gold); No opens the waypoints, where "Suggest a different answer" is.
 */
@Composable
fun DonePrompt(
    detail: BannerDetail,
    s: DetailState,
    actions: PassphraseActions,
    onOneByOne: () -> Unit,
    onShowAnswers: () -> Unit,
    onSignIn: () -> Unit,
    signedIn: Boolean,
) {
    val listing = s.passphrases
    val busy = s.passphraseBusy
    val filledIds = s.filledIds
    val slots = BannerFacts.slots(detail.orderedMissions, listing)
    val missing = slots.filter { !it.live && !it.pending }
    if (s.donePrompt == BannerFacts.DonePromptKind.CONFIRM) {
        ConfirmPrompt(listing, missing.size, s.answersConfirmed, s.donePromptError, busy, actions, onShowAnswers, onSignIn, signedIn)
        return
    }
    if (filledIds != null) {
        AlertDialog(
            onDismissRequest = { actions.closeDonePrompt(); actions.clearFilled() },
            title = { Text(t("Thanks!")) },
            text = { Text(tn("{count} answer is filled in as the mission number. A moderator checks it before it shows.", "{count} answers are filled in as the mission number. A moderator checks them before they show.", filledIds.size)) },
            confirmButton = { Button(onClick = { actions.closeDonePrompt(); actions.clearFilled() }) { Text(t("Done")) } },
            dismissButton = { TextButton(onClick = { actions.takeBack(filledIds); actions.closeDonePrompt() }, enabled = !busy) { Text(t("Undo")) } },
        )
        return
    }
    AlertDialog(
        onDismissRequest = { actions.closeDonePrompt() },
        title = { Text(t("Nice, banner done!")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    when {
                        slots.size == 1 -> t("It asked for a passphrase.")
                        missing.size < slots.size -> tn("It asked for {total} passphrases, and {count} answer isn’t known yet.", "It asked for {total} passphrases, and {count} answers aren’t known yet.", missing.size, "total" to slots.size)
                        else -> t("It asked for {count} passphrases.", "count" to slots.size)
                    } + " " + t("Was each passphrase just the mission number (1 for mission 1, 2 for mission 2, …)?"),
                )
                DontAskRow(actions)
            }
        },
        confirmButton = { Button(onClick = { actions.fillMissionNumbers(missing, true) }, enabled = !busy) { Text(t("Yes, use the mission numbers")) } },
        dismissButton = { TextButton(onClick = { actions.closeDonePrompt(); onOneByOne() }) { Text(t("No, enter them one by one")) } },
    )
}

@Composable
private fun DontAskRow(actions: PassphraseActions) {
    Row {
        TextButton(onClick = { actions.neverAskAfterDone() }) { Text(t("Don’t ask again")) }
        TextButton(onClick = { actions.closeDonePrompt() }) { Text(t("Not now")) }
    }
}

/** The CONFIRM prompt: the medal, the known answers in a folded list, Yes (confirm, then "Thanks!" with Undo) or No (open the waypoints). */
@Composable
fun ConfirmPrompt(
    listing: PassphraseListing?,
    missing: Int,
    confirmed: Boolean,
    error: String?,
    busy: Boolean,
    actions: PassphraseActions,
    onShowAnswers: () -> Unit,
    onSignIn: () -> Unit,
    signedIn: Boolean,
) {
    val errorText: @Composable () -> Unit = { if (error != null) Text(error, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
    if (confirmed) {
        AlertDialog(
            onDismissRequest = { actions.closeDonePrompt() },
            title = { Text(t("Thanks!")) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(t("Other agents now see that these answers were confirmed."))
                    PassphraseMedal(listing, explain = true, hideNone = true)
                    errorText()
                }
            },
            confirmButton = { Button(onClick = { actions.closeDonePrompt() }) { Text(t("Done")) } },
            dismissButton = { TextButton(onClick = { actions.unconfirmAnswers(true) }, enabled = !busy) { Text(t("Undo")) } },
        )
        return
    }
    val groups = BannerFacts.knownAnswers(listing)
    var open by rememberSaveable { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = { actions.closeDonePrompt() },
        title = { Text(t("Nice, banner done!")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(t("Were these passphrases correct?") +
                    (if (missing > 0) " " + tn("{count} answer isn’t known yet.", "{count} answers aren’t known yet.", missing) else ""))
                PassphraseMedal(listing)
                TextButton(onClick = { open = !open }, contentPadding = PaddingValues(0.dp)) {
                    Icon(if (open) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                    Text(tn("Show {count} answer", "Show all {count} answers", groups.size))
                }
                if (open) Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    groups.forEach { g ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(t("Mission {mission}, waypoint {waypoint}", "mission" to g.missionIndex + 1, "waypoint" to g.stepIndex + 1),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                            Text(g.answers.joinToString(" / "), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                errorText()
                DontAskRow(actions)
            }
        },
        confirmButton = { Button(onClick = { if (signedIn) actions.confirmAnswers(true) else onSignIn() }, enabled = !busy) { Text(t("Yes, they were correct")) } },
        dismissButton = { TextButton(onClick = { actions.closeDonePrompt(); onShowAnswers() }) { Text(t("No, something was wrong")) } },
    )
}

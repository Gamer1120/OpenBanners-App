package org.openbanners.app.ui.detail

import androidx.compose.animation.animateContentSize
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.ThumbDown
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.openbanners.app.data.BannerDetail
import org.openbanners.app.data.BannerFacts
import org.openbanners.app.data.PassphraseAnswer
import org.openbanners.app.data.PassphraseListing
import org.openbanners.app.data.blockedScope
import org.openbanners.app.i18n.t
import org.openbanners.app.i18n.tn

/** The Missions section's passphrase card (website PassphrasePanel): counts, the one banner-wide question, Undo, author tools. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PassphrasePanel(
    detail: BannerDetail,
    listing: PassphraseListing?,
    error: String?,
    busy: Boolean,
    signedIn: Boolean,
    vm: BannerDetailViewModel,
    onSignIn: () -> Unit,
    onShowOpen: () -> Unit,
    modifier: Modifier = Modifier,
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
                    if (listing.viewer?.isAuthor == true) TextButton(onClick = { vm.unblock(if (scope == "author") "all" else "banner") }, contentPadding = PaddingValues(0.dp)) { Text(t("Allow answers again")) }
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
                if (listing != null && known == 0 && waiting == 0 && open.isNotEmpty()) {
                    Text(t("On many banners the passphrase is just the mission number: 1 for mission 1, 2 for mission 2, and so on. Is that the case here?"),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSecondaryContainer)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(onClick = { if (signedIn) vm.fillMissionNumbers(open) else onSignIn() }, enabled = !busy) { Text(t("Yes, use the mission numbers")) }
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
                        TextButton(onClick = { vm.takeBack(mine.map { it.id }) }, enabled = !busy) { Text(t("Undo")) }
                    }
                }
                if (listing?.viewer?.isAuthor == true) AuthorTools(listing, vm)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AuthorTools(listing: PassphraseListing, vm: BannerDetailViewModel) {
    var confirming by remember { mutableStateOf<String?>(null) }
    val pending = listing.answers.filter { it.status == "pending" }
    HorizontalDivider(Modifier.padding(vertical = 4.dp))
    Text(t("You’re an author of this banner"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
    pending.forEach { a ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(t("Mission {mission}, waypoint {waypoint}", "mission" to a.missionIndex + 1, "waypoint" to a.stepIndex + 1), style = MaterialTheme.typography.labelSmall)
                Text((a.answer ?: "") + " · " + t("shows on {date}", "date" to BannerFacts.longDate(a.visibleAt)), style = MaterialTheme.typography.bodyMedium)
            }
            FilledTonalButton(onClick = { vm.approve(a.id) }) { Text(t("Publish")) }
            TextButton(onClick = { vm.deleteAnswer(a.id) }) { Text(t("Delete")) }
        }
    }
    val c = confirming
    if (c != null) {
        Text(if (c == "all") t("This deletes the answers on all your banners for good, and nobody can add new ones.") else t("This deletes the answers on this banner for good, and nobody can add new ones."), style = MaterialTheme.typography.bodySmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { vm.objectTo(c); confirming = null }, colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError)) { Text(t("Delete and block")) }
            TextButton(onClick = { confirming = null }) { Text(t("Cancel")) }
        }
    } else {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { confirming = "banner" }) { Text(t("Don’t publish for this banner")) }
            OutlinedButton(onClick = { confirming = "all" }) { Text(t("Don’t publish for any of my banners")) }
        }
    }
}

/** Under each passphrase waypoint (website WaypointAnswer): live answers to show/vote/copy, pending ones, add / suggest. */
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

    Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.fillMaxWidth().padding(start = 26.dp, bottom = 6.dp)) {
        Column(Modifier.padding(10.dp).animateContentSize(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (live.isNotEmpty()) {
                if (!shown) {
                    TextButton(onClick = { shown = true }, contentPadding = PaddingValues(0.dp)) {
                        Icon(Icons.Outlined.Visibility, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp))
                        Text(if (live.size > 1) t("Show answers") else t("Show answer"))
                    }
                } else live.forEach { a -> LiveAnswerRow(a, signedIn, onVote = { v -> if (!signedIn) onSignIn() else { vm.vote(a.id, if (a.myVote == v) null else v); if (v == "wrong" && a.myVote != v) adding = true } },
                    onCopy = { clipboard.setText(AnnotatedString(a.answer!!)) }) }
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
private fun LiveAnswerRow(a: PassphraseAnswer, signedIn: Boolean, onVote: (String) -> Unit, onCopy: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(a.answer!!, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            val meta = buildList {
                add(when { a.source == "author" -> t("From the author"); a.kind == "number" -> t("Mission number"); else -> t("Suggested") })
                if (a.confirms > 0) add(t("{count} confirmed", "count" to a.confirms))
                if (a.wrongs > 0) add(t("{count} say it’s wrong", "count" to a.wrongs))
            }
            Text(meta.joinToString(" · "), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        IconButton(onClick = onCopy) { Icon(Icons.Outlined.ContentCopy, t("Copy"), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
        if (!a.mine) {
            IconToggleButton(checked = a.myVote == "confirm", onCheckedChange = { onVote("confirm") }) {
                Icon(Icons.Outlined.ThumbUp, t("It's right"), tint = if (a.myVote == "confirm") MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconToggleButton(checked = a.myVote == "wrong", onCheckedChange = { onVote("wrong") }) {
                Icon(Icons.Outlined.ThumbDown, t("It's wrong"), tint = if (a.myVote == "wrong") MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** PassphraseDonePrompt: "Nice, banner done!" — were the passphrases the mission numbers? */
@Composable
fun DonePrompt(detail: BannerDetail, listing: PassphraseListing?, filledIds: List<Long>?, busy: Boolean, vm: BannerDetailViewModel, onOneByOne: () -> Unit) {
    val slots = BannerFacts.slots(detail.orderedMissions, listing)
    val missing = slots.filter { !it.live && !it.pending }
    if (filledIds != null) {
        AlertDialog(
            onDismissRequest = { vm.closeDonePrompt(); vm.clearFilled() },
            title = { Text(t("Thanks!")) },
            text = { Text(tn("{count} answer is filled in as the mission number. A moderator checks it before it shows.", "{count} answers are filled in as the mission number. A moderator checks them before they show.", filledIds.size)) },
            confirmButton = { Button(onClick = { vm.closeDonePrompt(); vm.clearFilled() }) { Text(t("Done")) } },
            dismissButton = { TextButton(onClick = { vm.takeBack(filledIds); vm.closeDonePrompt() }, enabled = !busy) { Text(t("Undo")) } },
        )
        return
    }
    AlertDialog(
        onDismissRequest = { vm.closeDonePrompt() },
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
                Row {
                    TextButton(onClick = { vm.neverAskAfterDone() }) { Text(t("Don’t ask again")) }
                    TextButton(onClick = { vm.closeDonePrompt() }) { Text(t("Not now")) }
                }
            }
        },
        confirmButton = { Button(onClick = { vm.fillMissionNumbers(missing, fromPrompt = true) }, enabled = !busy) { Text(t("Yes, use the mission numbers")) } },
        dismissButton = { TextButton(onClick = { vm.closeDonePrompt(); onOneByOne() }) { Text(t("No, enter them one by one")) } },
    )
}

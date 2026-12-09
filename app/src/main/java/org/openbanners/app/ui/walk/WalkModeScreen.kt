package org.openbanners.app.ui.walk

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PersistableBundle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Navigation
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.openbanners.app.container
import org.openbanners.app.data.BannerLinks
import org.openbanners.app.data.Format
import org.openbanners.app.i18n.t
import org.openbanners.app.ui.AppNav
import org.openbanners.app.ui.components.DeviceLocation
import org.openbanners.app.ui.components.EmptyState
import org.openbanners.app.walk.LatLng
import org.openbanners.app.walk.WalkMode
import org.openbanners.app.walk.WalkPassphrase
import org.openbanners.app.walk.WalkState
import org.openbanners.app.walk.WalkStore

/** Copies [text]; false when the clipboard refused. Marked sensitive so Android 13+ doesn't preview it. */
fun copyToClipboard(context: Context, text: String, label: String = "Passphrase"): Boolean = try {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    val clip = ClipData.newPlainText(label, text)
    if (Build.VERSION.SDK_INT >= 33) clip.description.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
    clipboard.setPrimaryClip(clip)
    true
} catch (e: Exception) {
    false
}

/** While a tap is on its way to Ingress. */
private data class Opening(val number: Int, val copied: String?, val copying: Boolean, val waiting: Boolean)

/** A copy button's feedback for ~2.5 s. */
private data class Copied(val key: String, val ok: Boolean)

/** Where you are, read once each time the screen comes back, only when location is already allowed. */
private enum class LocStatus { IDLE, ASK, LOCATING, OK, DENIED, UNAVAILABLE }

/**
 * Walk mode (/banner/:id/walk): one big "Open mission N" button that copies the passphrase and opens the mission
 * in Ingress; coming back (onResume) it shows the next mission. Port of src/components/walk/WalkModePage.jsx.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WalkModeScreen(bannerId: String, fromMission: Int?, nav: AppNav) {
    val context = LocalContext.current
    val c = context.container
    val vm: WalkBannerViewModel = viewModel(key = "walk:" + bannerId) { WalkBannerViewModel(c, bannerId) }
    val s by vm.state.collectAsStateWithLifecycle()
    val detail = s.detail
    val onBack: () -> Unit = { if (!nav.back()) nav.openBanner(bannerId) }

    if (detail == null || s.status == WalkBannerViewModel.Status.NOT_FOUND) {
        Scaffold(topBar = {
            TopAppBar(
                title = { Text(t("Walk mode")) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, t("Banner page")) } },
            )
        }) { padding ->
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                when (s.status) {
                    WalkBannerViewModel.Status.NOT_FOUND -> EmptyState(t("Banner not found."), null, Icons.Outlined.ErrorOutline)
                    WalkBannerViewModel.Status.ERROR -> EmptyState(t("Couldn't load this banner."), null, action = t("Try again"), onAction = { vm.retry() })
                    else -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator()
                        Spacer(Modifier.height(12.dp))
                        Text(t("Loading banner…"))
                    }
                }
            }
        }
        return
    }
    WalkContent(bannerId, fromMission, nav, vm, s, onBack)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WalkContent(
    bannerId: String,
    fromMission: Int?,
    nav: AppNav,
    vm: WalkBannerViewModel,
    s: WalkBannerViewModel.State,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val detail = s.detail!!
    val store = remember { WalkStore(context) }
    val missions = remember(detail) { WalkMode.buildWalkMissions(detail.missions) }
    var state by remember { mutableStateOf(store.load(bannerId)) }
    // Every change is written at once, so it is saved before a tap leaves for Ingress.
    fun update(change: (WalkState) -> WalkState) {
        val next = change(state)
        if (next !== state) {
            store.save(bannerId, next)
            state = next
        }
    }
    var opening by remember { mutableStateOf<Opening?>(null) }
    var copied by remember { mutableStateOf<Copied?>(null) }
    var menu by remember { mutableStateOf(false) }
    var confirmReset by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    // ?from=N ("Start walk mode from here"): the big button starts on mission N, keeping saved progress. Once.
    var fromApplied by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(missions) {
        if (!fromApplied && missions.isNotEmpty()) {
            fromApplied = true
            if (fromMission != null) update { WalkMode.startAtMission(missions, it, fromMission) }
        }
    }

    // Location, read once per return to the screen and only when already allowed ("Show distance" asks).
    var position by remember { mutableStateOf<LatLng?>(null) }
    var locStatus by remember { mutableStateOf(LocStatus.IDLE) }
    fun locate() {
        if (locStatus == LocStatus.LOCATING) return
        if (position == null) locStatus = LocStatus.LOCATING
        scope.launch {
            val here = DeviceLocation.current(context)
            if (here != null) {
                position = LatLng(here.first, here.second); locStatus = LocStatus.OK
            } else {
                locStatus = if (position != null) LocStatus.OK else LocStatus.UNAVAILABLE
            }
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        if (result.values.any { it }) locate() else locStatus = LocStatus.DENIED
    }

    // Coming back from Ingress: read the saved state again, the tap is over.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, bannerId) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                state = store.load(bannerId)
                opening = null
                if (DeviceLocation.granted(context)) locate() else if (position == null && locStatus != LocStatus.DENIED) locStatus = LocStatus.ASK
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(copied) {
        if (copied != null) { delay(2500); copied = null }
    }

    val byStep = remember(s.answers) { WalkMode.answersByStep(s.answers) }
    val optedOut = remember(s.answers) { WalkMode.isOptedOut(s.answers?.blocked) }
    val answersPending = s.answersPending
    val targetIndex = WalkMode.targetMissionIndex(missions, state)
    val target = missions.getOrNull(targetIndex)
    val current = missions.getOrNull(WalkMode.currentMissionIndex(missions, state))
    val complete = WalkMode.isBannerComplete(missions, state)
    val targetPassphrases = WalkMode.missionPassphrases(target, byStep, optedOut)
    // Only for the mission you are in, and only with more than one passphrase: you come back for the second one.
    val currentRows = if (current != null && current.passphrases.size > 1) WalkMode.missionPassphrases(current, byStep, optedOut) else emptyList()
    val navigate = if (target != null) WalkMode.navigateTarget(target, position) else null

    fun copyRow(key: String, text: String) {
        copied = Copied(key, copyToClipboard(context, text))
    }

    fun open() {
        val tapTarget = target ?: return
        if (opening != null) return
        val waiting = answersPending
        val passphrase = WalkMode.passphraseToCopy(targetPassphrases)
        opening = Opening(tapTarget.number, null, copying = passphrase != null, waiting = waiting)
        val waitForPassphrases: (suspend () -> List<WalkPassphrase>?)? = if (!waiting) null else suspend {
            vm.awaitAnswers(WalkMode.PASSPHRASE_WAIT_MS)?.let { loaded ->
                WalkMode.missionPassphrases(tapTarget, WalkMode.answersByStep(loaded.answers), WalkMode.isOptedOut(loaded.answers?.blocked))
            }
        }
        scope.launch {
            val result = WalkMode.openMissionTap(
                missions = missions,
                state = state,
                index = targetIndex,
                passphrases = targetPassphrases,
                waitForPassphrases = waitForPassphrases,
                writeClipboard = { text -> copyToClipboard(context, text) },
                save = { next -> store.save(bannerId, next) },
                navigate = { url -> nav.openExternal(url) },
            )
            opening = Opening(tapTarget.number, result.copied, copying = false, waiting = false)
            // Still here a while later (nothing opened): show the new state.
            delay(4000)
            if (opening != null) {
                state = result.state
                opening = null
            }
        }
    }

    val total = missions.size
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(detail.title ?: t("Walk mode"), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                        Text(
                            t("{done} of {total} done", "done" to WalkMode.doneCount(missions, state).toString(), "total" to total.toString()),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, t("Banner page")) } },
                actions = {
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, t("Menu")) }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(
                                text = { Text(t("Undo")) }, enabled = state.history.isNotEmpty(),
                                leadingIcon = { Icon(Icons.AutoMirrored.Filled.Undo, null) },
                                onClick = { menu = false; update { WalkMode.undoWalk(it) } },
                            )
                            DropdownMenuItem(
                                text = { Text(t("Reset")) }, leadingIcon = { Icon(Icons.Outlined.RestartAlt, null) },
                                onClick = { menu = false; confirmReset = true },
                            )
                            DropdownMenuItem(
                                text = { Text(t("Banner page")) }, leadingIcon = { Icon(Icons.Outlined.Info, null) },
                                onClick = { menu = false; nav.openBanner(bannerId) },
                            )
                        }
                    }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp).padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (currentRows.isNotEmpty() && current != null) {
                PassphraseRows(current.id, current.number, currentRows, answersPending, copied, ::copyRow)
            }
            if (complete || target != null) {
                // Also on the complete screen: − picks the last mission again, + from the last mission comes back here.
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.padding(top = 4.dp)) {
                    FilledTonalIconButton(
                        onClick = { update { WalkMode.stepTarget(missions, it, -1) } },
                        enabled = WalkMode.canStepTarget(missions, state, -1) && opening == null,
                        modifier = Modifier.size(56.dp),
                    ) { Icon(Icons.Filled.Remove, t("Previous mission")) }
                    FilledTonalIconButton(
                        onClick = { update { WalkMode.stepTarget(missions, it, 1) } },
                        enabled = WalkMode.canStepTarget(missions, state, 1) && opening == null,
                        modifier = Modifier.size(56.dp),
                    ) { Icon(Icons.Filled.Add, t("Next mission")) }
                }
            }
            if (complete) {
                Surface(
                    shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.tertiaryContainer,
                    modifier = Modifier.fillMaxWidth().weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                ) {
                    Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("🏁", style = MaterialTheme.typography.displayMedium)
                        Spacer(Modifier.height(8.dp))
                        Text(t("Banner complete"), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onTertiaryContainer)
                        Text(t("All {count} missions done.", "count" to total.toString()), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onTertiaryContainer)
                    }
                }
                Spacer(Modifier.height(GUESS_SLOT + NAV_SLOT))
            } else if (target != null) {
                Surface(
                    onClick = { open() },
                    shape = RoundedCornerShape(28.dp),
                    color = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.fillMaxWidth().weight(1f).heightIn(min = 160.dp),
                ) {
                    Column(
                        Modifier.padding(24.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            t("Open mission {number}", "number" to target.number.toString()),
                            style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                        )
                        if (target.title.isNotBlank()) {
                            Spacer(Modifier.height(8.dp))
                            Text(target.title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis)
                        }
                        val hint = openHint(targetPassphrases, opening, answersPending)
                        Spacer(Modifier.height(12.dp))
                        Text(
                            hint ?: "",
                            style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center,
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        )
                    }
                }
                // Fixed-height slots, so the big button keeps its size when the guess or Navigate turn up.
                Box(Modifier.height(GUESS_SLOT), contentAlignment = Alignment.Center) {
                    val first = targetPassphrases.firstOrNull()
                    if (!answersPending && first != null && !first.known && first.guess != null) {
                        val key = target.id + ":" + first.stepIndex + ":guess"
                        TextButton(onClick = { copyRow(key, first.guess) }) {
                            Text(copiedLabel(copied, key) ?: t("Copy {number} (guess)", "number" to first.guess))
                        }
                    }
                }
                Box(Modifier.height(NAV_SLOT), contentAlignment = Alignment.Center) {
                    if (navigate != null) {
                        FilledTonalButton(onClick = { nav.openExternal(BannerLinks.walkingDirections(navigate.start.latitude, navigate.start.longitude)) }) {
                            Icon(Icons.Outlined.Navigation, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                            Text(t("Navigate · {distance}", "distance" to Format.distanceAway(navigate.distance)))
                        }
                    } else if (target.start != null && locStatus == LocStatus.ASK) {
                        TextButton(onClick = { if (DeviceLocation.granted(context)) locate() else permission.launch(DeviceLocation.permissions) }) {
                            Text(t("Show distance"))
                        }
                    }
                }
            }
        }
    }

    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            text = { Text(t("Reset your walk progress for this banner?")) },
            confirmButton = { TextButton(onClick = { confirmReset = false; update { WalkMode.emptyWalkState() } }) { Text(t("Reset")) } },
            dismissButton = { TextButton(onClick = { confirmReset = false }) { Text(t("Cancel")) } },
        )
    }
}

private val GUESS_SLOT = 48.dp
private val NAV_SLOT = 52.dp

private fun copiedLabel(copied: Copied?, key: String): String? =
    copied?.takeIf { it.key == key }?.let { if (it.ok) "✓ " + t("Copied") else t("Couldn't copy") }

/** The line under "Open mission N": what the tap copies. */
private fun openHint(passphrases: List<WalkPassphrase>, opening: Opening?, pending: Boolean): String? {
    if (opening != null) {
        if (opening.waiting) return t("Loading passphrases…")
        if (opening.copying) return t("Copying passphrase…")
        return if (opening.copied != null) "✓ " + t("Passphrase copied: {text}", "text" to opening.copied) else t("Opening Ingress…")
    }
    if (passphrases.isEmpty() || pending) return null
    if (!passphrases[0].known) return t("Passphrase answer unknown")
    if (passphrases.size > 1) return "🔑 " + t("Copies passphrase 1 of {count}. The others are here when you come back.", "count" to passphrases.size.toString())
    return "🔑 " + t("Copies the passphrase")
}

@Composable
private fun ColumnScope.PassphraseRows(
    missionId: String,
    number: Int,
    rows: List<WalkPassphrase>,
    pending: Boolean,
    copied: Copied?,
    onCopy: (String, String) -> Unit,
) {
    Column(Modifier.fillMaxWidth().widthIn(max = 560.dp).verticalScroll(rememberScrollState()).weight(0.6f, fill = false), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(t("Mission {number} passphrases", "number" to number.toString()), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
        rows.forEach { row ->
            val key = missionId + ":" + row.stepIndex
            val name = row.title.ifBlank { t("Passphrase {number}", "number" to (row.order + 1).toString()) }
            val known = !pending && row.known && row.text != null
            Surface(
                onClick = { if (known) onCopy(key, row.text!!) },
                enabled = known,
                shape = RoundedCornerShape(16.dp),
                color = if (copied?.key == key && copied.ok) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(name, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            when {
                                pending -> " "
                                known -> row.text!!
                                else -> t("Answer unknown")
                            },
                            style = if (known) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium,
                            fontWeight = if (known) FontWeight.Bold else FontWeight.Normal,
                        )
                    }
                    when {
                        pending -> Unit
                        known -> Text(copiedLabel(copied, key) ?: t("Copy"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                        row.guess != null -> {
                            val guessKey = key + ":guess"
                            TextButton(onClick = { onCopy(guessKey, row.guess) }) {
                                Text(copiedLabel(copied, guessKey) ?: t("Copy {number} (guess)", "number" to row.guess))
                            }
                        }
                    }
                }
            }
        }
    }
}

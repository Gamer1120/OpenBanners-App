package org.openbanners.app.ui.profile

import android.content.Intent
import org.openbanners.app.data.friendlyError
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import org.openbanners.app.container
import org.openbanners.app.data.ApiException
import org.openbanners.app.data.TranslationSuggestion
import org.openbanners.app.data.myTranslationSuggestions
import org.openbanners.app.data.overlayLink
import org.openbanners.app.data.suggestTranslation
import org.openbanners.app.i18n.I18n
import org.openbanners.app.i18n.t
import org.openbanners.app.i18n.tn
import org.openbanners.app.ui.AppNav

private val PLACEHOLDER = Regex("\\{(\\w+)\\}")
fun placeholdersOf(text: String) = PLACEHOLDER.findAll(text).map { it.groupValues[1] }.sorted().toList()

/** /translate: read a language's texts next to the English; signed in, suggest better ones (a moderator approves). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TranslationEditorScreen(nav: AppNav) {
    val context = LocalContext.current
    val c = context.container
    val auth by c.auth.state.collectAsStateWithLifecycle()
    val editable = remember { I18n.LANGUAGES.filter { it.code != "en" } }
    var language by remember { mutableStateOf(if (I18n.language != "en") I18n.language else editable.first().code) }
    var langMenu by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf("all") }
    var limit by remember { mutableIntStateOf(40) }
    var catalog by remember { mutableStateOf<Map<String, Any>?>(null) }
    var overrides by remember { mutableStateOf<Map<String, Any>>(emptyMap()) }
    var mine by remember { mutableStateOf<List<TranslationSuggestion>>(emptyList()) }
    val entries = remember { I18n.editorEntries(context) }
    val forms = remember(language) { I18n.pluralForms(language) }

    LaunchedEffect(language) {
        catalog = null; limit = 40
        val (merged, ov) = I18n.editorCatalog(context, c.http, language)
        catalog = merged; overrides = ov
    }
    LaunchedEffect(language, auth.signedIn) {
        mine = if (auth.signedIn) runCatching { c.openBanners.myTranslationSuggestions(language).suggestions }.getOrDefault(emptyList()) else emptyList()
    }
    val cat = catalog
    val shown = remember(cat, query, filter, mine, entries) {
        if (cat == null) emptyList() else entries.filter { e ->
            val v = cat[e.key]
            val texts = listOfNotNull(e.key, e.one) + when (v) { is String -> listOf(v); is Map<*, *> -> v.values.filterIsInstance<String>(); else -> emptyList() }
            val q = query.trim().lowercase()
            (q.isEmpty() || texts.any { it.lowercase().contains(q) }) && when (filter) {
                "missing" -> if (e.other != null) forms.any { (f, _) -> ((v as? Map<*, *>)?.get(f) as? String).isNullOrEmpty() } else (v as? String).isNullOrEmpty()
                "mine" -> mine.any { it.key == e.key }
                else -> true
            }
        }
    }
    val languageName = editable.first { it.code == language }.name

    Scaffold(topBar = {
        TopAppBar(title = { Text(t("Translation editor")) }, navigationIcon = { IconButton(onClick = { nav.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, t("Back")) } })
    }) { padding ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding() + 4.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                Text(t("Suggest better translations for OpenBanners. A moderator checks every suggestion before everyone sees it.") + if (auth.signedIn) "" else " " + t("Log in with Bannergress to suggest a translation."),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box {
                        OutlinedButton(onClick = { langMenu = true }) { Text(languageName) }
                        DropdownMenu(langMenu, onDismissRequest = { langMenu = false }) {
                            editable.forEach { l -> DropdownMenuItem(text = { Text(l.name) }, onClick = { langMenu = false; language = l.code }) }
                        }
                    }
                    OutlinedTextField(query, { query = it }, Modifier.weight(1f), singleLine = true, placeholder = { Text(t("Search texts")) }, leadingIcon = { Icon(Icons.Outlined.Search, null) })
                }
            }
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    val opts = listOf("all" to t("All"), "missing" to t("Not translated")) + if (auth.signedIn) listOf("mine" to t("Your suggestions")) else emptyList()
                    items(opts) { (v, l) -> FilterChip(selected = filter == v, onClick = { filter = v; limit = 40 }, label = { Text(l) }) }
                    item { Text(tn("{count} text", "{count} texts", shown.size), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 4.dp)) }
                }
            }
            if (cat == null) item { Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() } }
            else if (shown.isEmpty()) item { Text(t("Nothing matches your search."), style = MaterialTheme.typography.bodyMedium) }
            items(shown.take(limit), key = { it.key }) { e ->
                Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(t("English"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (e.other != null) { Text(e.one ?: "", style = MaterialTheme.typography.bodyMedium); Text(e.other, style = MaterialTheme.typography.bodyMedium) }
                        else Text(e.key, style = MaterialTheme.typography.bodyMedium)
                        HorizontalDivider()
                        if (e.other != null) forms.forEach { (form, example) ->
                            val current = ((cat?.get(e.key) as? Map<*, *>)?.get(form) as? String).orEmpty()
                            TextLine(e.key, form, if (example == null) form else "$form · " + t("e.g. {number}", "number" to example), if (form == "one") e.one ?: e.other else e.other, language, current,
                                (overrides[e.key] as? Map<*, *>)?.get(form) != null, mine.firstOrNull { it.key == e.key && it.form == form && it.status == "pending" }?.text, auth.signedIn, nav) { s -> mine = listOf(s) + mine.filter { it.id != s.id } }
                        } else {
                            val current = (cat?.get(e.key) as? String).orEmpty()
                            TextLine(e.key, "", languageName, e.key, language, current, overrides[e.key] is String,
                                mine.firstOrNull { it.key == e.key && it.form.isNullOrEmpty() && it.status == "pending" }?.text, auth.signedIn, nav) { s -> mine = listOf(s) + mine.filter { it.id != s.id } }
                        }
                    }
                }
            }
            if (shown.size > limit) item { FilledTonalButton(onClick = { limit += 80 }) { Text(t("Show more")) } }
        }
    }
}

@Composable
private fun TextLine(key: String, form: String, label: String, english: String, language: String, current: String, updated: Boolean, pending: String?, signedIn: Boolean, nav: AppNav, onSuggested: (TranslationSuggestion) -> Unit) {
    val c = LocalContext.current.container
    val scope = rememberCoroutineScope()
    var mode by remember(key, form, language) { mutableStateOf("view") }
    var text by remember(key, form, language) { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val needed = remember(key) { placeholdersOf(key) }
    val hint = if (needed.isNotEmpty()) t("Keep these placeholders, exactly as they are: {placeholders}", "placeholders" to needed.joinToString(" ") { "{$it}" }) else null
    Column {
        Text(label + if (updated) " · " + t("updated") else "", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
        if (mode == "edit") {
            OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), label = { Text(t("Your translation")) })
            hint?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = { mode = "view" }, enabled = !busy) { Text(t("Cancel")) }
                Button(onClick = {
                    val clean = text.replace(Regex("\\s+"), " ").trim()
                    if (clean.isEmpty()) return@Button
                    if (placeholdersOf(clean) != needed) { error = hint ?: t("This text has no placeholders in curly brackets."); return@Button }
                    if (clean == current) { error = t("That’s already the translation."); return@Button }
                    busy = true; error = null
                    scope.launch {
                        try { onSuggested(c.openBanners.suggestTranslation(language, key, form.ifEmpty { null }, clean)); mode = "sent" }
                        catch (e: Exception) { if ((e as? ApiException)?.status == 401) mode = "login" else error = friendlyError(e) }
                        busy = false
                    }
                }, enabled = !busy && text.isNotBlank()) { Text(t("Suggest")) }
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(current.ifEmpty { t("Not translated yet") }, style = MaterialTheme.typography.bodyMedium, fontWeight = if (current.isEmpty()) FontWeight.Normal else FontWeight.Medium,
                    color = if (current.isEmpty()) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
                IconButton(onClick = { if (!signedIn) mode = "login" else { text = current.ifEmpty { english }; error = null; mode = "edit" } }) { Icon(Icons.Outlined.Edit, t("Suggest a translation")) }
            }
        }
        if (mode == "login") Row(verticalAlignment = Alignment.CenterVertically) {
            Text(t("Log in with Bannergress to suggest a translation."), style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
            FilledTonalButton(onClick = { nav.signIn() }) { Text(t("Log in")) }
        }
        if (mode == "sent") Text(t("Thanks! A moderator will check your suggestion."), style = MaterialTheme.typography.bodySmall)
        if (pending != null && mode != "edit") Text(t("Your suggestion is waiting for review: {text}", "text" to pending), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** /privacy: the website's privacy text, plus what this app keeps on the phone. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PrivacyScreen(nav: AppNav) {
    Scaffold(topBar = {
        TopAppBar(title = { Text(t("Privacy")) }, navigationIcon = { IconButton(onClick = { nav.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, t("Back")) } })
    }) { padding ->
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, top = padding.calculateTopPadding() + 8.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            @Composable fun h(s: String) = Text(s, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
            @Composable fun p(s: String) = Text(s, style = MaterialTheme.typography.bodyMedium)
            p(t("OpenBanners is an unofficial hobby project. It isn't made by Bannergress or Niantic. It shows banner data from Bannergress, and you sign in with your Bannergress account."))
            h(t("What the server logs"))
            // The website's texts, with "your browser" / "this website" / "⋮ → Settings" changed to read right in the app
            // (app-only keys in tools/i18n_app_translations.py; the website keeps its own wording).
            val settingsPath = t("You") + " → " + t("Settings")
            p(t("Like most websites, the OpenBanners server logs every request: your IP address, the page, the time and the app version. These logs are kept for about 15 days, for security and to count visitors, and aren't in backups. There are no ads, no analytics services and no tracking cookies."))
            h(t("Signing in"))
            p(t("You sign in on Bannergress's own page (with Google). Your sign-in is kept in this app. It's only sent to the OpenBanners server for notes, plans, synced settings, passphrases, the Overlay backup, downloading your data and the Telegram invite, so the server can ask Bannergress who you are. The server doesn't store it."))
            h(t("What is stored when you use these features"))
            listOf(
                "Your Bannergress account ID, together with what you save: notes, Mission Day plans, passphrase answers and votes, translation suggestions, your settings and your Overlay backup.",
                "Synced settings: while you're signed in, your language, map filters, Wall/List view, chosen city, closed welcome note and recent plans are saved under your Bannergress account, so they follow you to other devices where you sign in. Your location isn't part of them.",
                "Overlay backup: when you tap “Back up to OpenBanners” in the OpenBanners Overlay app, its settings (overlay, card, route map and compass options) are saved under your Bannergress account and replace the previous backup. For that the app gets a one-time code from OpenBanners, never your Bannergress sign-in, and its access ends after 15 minutes. Your location and progress aren't part of it.",
                "Your To do, Done and Hide marks are kept by Bannergress, not by OpenBanners. This app keeps a copy so it can show them.",
                "Passphrase answers become visible to everyone: mission numbers once a moderator approves them, other answers 30 days after they're sent and approved. Typed answers are shown to the moderators in a Telegram chat for review. Banner authors can remove the answers for their banners.",
                "Banner Together rooms only exist in the server's memory and disappear after at most 4 hours. The lists you compare in them are end-to-end encrypted.",
            ).forEach { p("• " + t(it)) }
            h(t("Deleting your data"))
            p(t("You can delete a Mission Day plan you made on its page and empty a note to remove it. In {settings} you can remove your synced settings (that also turns syncing off) and delete your Overlay backup. For anything else, open an issue on GitHub and it will be removed.", "settings" to settingsPath))
            TextButton(onClick = { nav.openExternal("https://github.com/Gamer1120/OpenBanners/issues") }, contentPadding = PaddingValues(0.dp)) { Text(t("OpenBanners on GitHub")) }
            h(t("A copy of your data"))
            p(t("In {settings}, “Download my data” gives you one JSON file with everything OpenBanners stores for your account, with a short explanation of each part. You can do this once an hour.", "settings" to settingsPath))
            h(t("Your location"))
            p(t("Once you allow location access, your position, rounded to about 100 m, is sent to Bannergress (api.bannergress.com) to sort banners by distance, for example each time the start page opens. The map asks Bannergress for the banners in the area you're looking at. Your position isn't sent to the OpenBanners server.") + " " + t("The limits of that area are rounded outwards to about 100 m, but they still show roughly which area you're looking at. After “{nearMe}” that's the area around you.", "nearMe" to t("Near me")))
            h(t("Other services this app contacts"))
            p(t("Bannergress (banner data and sign-in), Google (mission pictures and sign-in) and OpenStreetMap (map tiles). They have their own privacy policies.") + " " + t("If you pick the Streets or Satellite map layer, its map tiles come from Esri."))
            h(t("On your device"))
            p(t("In this app, your sign-in, settings, recent plans, recent searches, map position and a copy of the banners, pictures and map tiles you looked at are kept in the app's storage on this phone. Apart from the synced settings, they stay there. Uninstalling the app or clearing its storage removes them."))
            TextButton(onClick = { nav.openCustomTab(Uri.parse("https://openbanners.org/overlay/privacy")) }, contentPadding = PaddingValues(0.dp)) { Text(t("Privacy of the OpenBanners Overlay app")) }
            Text(t("Last updated: 26 December 2026"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private val CHALLENGE = Regex("^[A-Za-z0-9_-]{43}$")
private val STATE = Regex("^[A-Za-z0-9_-]{16,64}$")

/** /overlay/connect: the Overlay app asks for a one-time code to back up / restore its settings. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OverlayConnectScreen(nav: AppNav, action: String?, challenge: String?, state: String?) {
    val context = LocalContext.current
    val c = context.container
    val auth by c.auth.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf("idle") } // idle | working | done | error | missing
    val valid = action in setOf("backup", "restore") && challenge != null && CHALLENGE.matches(challenge) && state != null && STATE.matches(state)
    Scaffold(topBar = {
        TopAppBar(title = { Text(t("Connect OpenBanners Overlay")) }, navigationIcon = { IconButton(onClick = { nav.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, t("Back")) } })
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Icon(Icons.Outlined.Layers, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary)
            if (!valid) { Text(t("This link is incomplete. Start again in the Overlay app: Settings → Back up to OpenBanners.")); return@Column }
            Text(if (action == "restore") t("OpenBanners Overlay wants to restore its settings from your OpenBanners account.") else t("OpenBanners Overlay wants to back up its settings to your OpenBanners account."), style = MaterialTheme.typography.titleMedium)
            Text(t("The app only gets access to its own settings backup, for 15 minutes. Your Bannergress sign-in stays in this app."), style = MaterialTheme.typography.bodyMedium)
            when {
                !auth.signedIn -> Button(onClick = { nav.signIn() }) { Text(t("Log in")) }
                status == "done" -> {
                    Text(t("Done. Go back to the Overlay app."))
                    FilledTonalButton(onClick = { context.packageManager.getLaunchIntentForPackage("org.openbanners.overlay")?.let { context.startActivity(it) } }) { Text(t("Open the Overlay app")) }
                }
                else -> {
                    auth.agent?.let { Text(t("Signed in as {agent}", "agent" to it), style = MaterialTheme.typography.bodySmall) }
                    Button(onClick = {
                        status = "working"
                        scope.launch {
                            try {
                                val code = c.openBanners.overlayLink(challenge!!).code
                                val link = "openbanners-overlay://link?code=" + Uri.encode(code) + "&state=" + Uri.encode(state)
                                try {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link)).setPackage("org.openbanners.overlay").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                    status = "done"
                                } catch (e: android.content.ActivityNotFoundException) { status = "missing" }
                            } catch (e: Exception) { status = "error" }
                        }
                    }, enabled = status != "working") { Text(t("Allow")) }
                    if (status == "error") Text(t("Couldn't connect the Overlay. Try again."), color = MaterialTheme.colorScheme.error)
                    if (status == "missing") Text(t("OpenBanners Overlay isn’t installed on this phone, or it’s too old for this link. Install or update it, then try again."), color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}


/** "Join on Telegram": personal one-time invite links from the bot, for people signed in with Bannergress. */
@Composable
fun TelegramJoinDialog(nav: AppNav, onClose: () -> Unit) {
    val context = LocalContext.current
    val c = context.container
    val auth by c.auth.state.collectAsStateWithLifecycle()
    val api = remember { org.openbanners.app.data.TelegramJoinApi(c.http, { c.auth.accessToken() }) }
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf<org.openbanners.app.data.TelegramJoinApi.Status?>(null) }
    var failed by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var opened by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { runCatching { api.status() }.onSuccess { status = it }.onFailure { failed = true } }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onClose,
        title = { Text(t("Join on Telegram")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(t("Get OpenBanners news and chat with other users in our Telegram channel and group. They’re for people who sign in with Bannergress."))
                val st = status
                when {
                    st == null && !failed -> Text(t("Loading…"))
                    failed || st?.enabled != true -> Text(t("Joining on Telegram isn’t available yet."))
                    !auth.signedIn -> Text(t("Sign in with Bannergress to join."))
                    else -> {
                        Text(t("{bot} will send you personal invite links. Each one works once and expires after 15 minutes.", "bot" to ("@" + (st.bot ?: "").removePrefix("@"))))
                        Text(t("This button works once, within 10 minutes."), style = MaterialTheme.typography.bodySmall)
                        Text(t("OpenBanners doesn’t keep track of which Telegram account belongs to which Bannergress account."), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        },
        confirmButton = {
            val st = status
            if (st?.enabled == true && !auth.signedIn) Button(onClick = { onClose(); nav.signIn() }) { Text(t("Sign in with Bannergress")) }
            else if (st?.enabled == true) Button(enabled = !busy, onClick = {
                busy = true
                scope.launch {
                    runCatching { api.code() }.onSuccess { code -> code.url?.let { nav.openExternal(it); opened = true } }.onFailure { failed = true }
                    busy = false
                }
            }) { Text(if (opened) t("Didn’t work? Get a new link") else t("Open Telegram")) }
        },
        dismissButton = { TextButton(onClick = onClose) { Text(t("Close")) } },
    )
}

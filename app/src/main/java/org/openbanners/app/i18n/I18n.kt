package org.openbanners.app.i18n

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import org.openbanners.app.data.ApiJson
import org.openbanners.app.data.BannerLinks
import java.util.Locale

/**
 * The website's translations, used the same way: the English text is the key, t("Log in"),
 * tn("{count} mission", "{count} missions", n). Bundled: the website's src/i18n/locales/<code>.json
 * (assets/i18n/<code>.json) plus app-only texts (assets/i18n-app/<code>.json). Approved translation-editor
 * changes come from the passphrase service (/translations/<code>/approved) and are merged over them, as on the site.
 * Missing texts fall back to English.
 *
 * The catalog is Compose state: composables that call t() recompose when the language changes.
 */
object I18n {
    data class Language(val code: String, val name: String)

    /** Same list and order as the website (src/i18n/index.js). */
    val LANGUAGES = listOf(
        Language("en", "English"), Language("nl", "Nederlands"), Language("de", "Deutsch"), Language("fr", "Français"),
        Language("es", "Español"), Language("it", "Italiano"), Language("pt", "Português"), Language("pl", "Polski"),
        Language("cs", "Čeština"), Language("ru", "Русский"), Language("uk", "Українська"), Language("ja", "日本語"),
        Language("zh-Hans", "简体中文"), Language("zh-Hant", "繁體中文"), Language("ko", "한국어"), Language("id", "Bahasa Indonesia"),
        // Twents (Twente Low Saxon), Michael 2026-12-20. Phones don't offer it, so only the picker chooses it.
        Language("twd", "Tweants"),
    )
    private val CODES = LANGUAGES.map { it.code }.toSet()
    const val AUTO = "auto"

    /** "auto" or a language code. */
    var choice by mutableStateOf(AUTO)
        private set
    var language by mutableStateOf("en")
        private set
    private var catalog by mutableStateOf<Map<String, Any>>(emptyMap())
    private var bundled: Map<String, Any> = emptyMap()
    private var app: Context? = null

    fun isKnown(code: String?) = code == AUTO || code in CODES

    /**
     * Languages without their own ICU/CLDR data: dates, numbers and plural rules use this language
     * (same as the website's FORMAT_FALLBACK). Twents is written in the Netherlands, like Dutch.
     */
    val FORMAT_FALLBACK = mapOf("twd" to "nl")
    fun formatCode(code: String = language): String = FORMAT_FALLBACK[code] ?: code

    /** Locale for formatting in the app's language (dates follow the in-app language choice, not only the phone's). */
    fun locale(): Locale = Locale.forLanguageTag(formatCode())

    /** Device language → one of ours (same rules as the website's fromBrowser). */
    fun fromLocale(locale: Locale = Locale.getDefault()): String {
        val tag = locale.toLanguageTag().lowercase(Locale.ROOT)
        if (tag.startsWith("zh")) return if (Regex("hant|tw|hk|mo").containsMatchIn(tag)) "zh-Hant" else "zh-Hans"
        val base = tag.substringBefore('-')
        return if (base in CODES) base else "en"
    }

    fun init(context: Context) {
        app = context.applicationContext
        val prefs = context.getSharedPreferences("i18n", Context.MODE_PRIVATE)
        choice = prefs.getString("choice", AUTO)?.takeIf { isKnown(it) } ?: AUTO
        apply()
    }

    /** Changes the language (also from settings sync). Returns true if it changed. */
    fun setChoice(next: String?): Boolean {
        val value = if (isKnown(next)) next!! else AUTO
        if (value == choice) return false
        choice = value
        app?.getSharedPreferences("i18n", Context.MODE_PRIVATE)?.edit()?.putString("choice", value)?.apply()
        apply()
        return true
    }

    private fun apply() {
        val code = if (choice == AUTO) fromLocale() else choice
        language = code
        val ctx = app ?: return
        bundled = if (code == "en") emptyMap() else readAsset(ctx, "i18n/$code.json") + readAsset(ctx, "i18n-app/$code.json")
        val cached = ctx.getSharedPreferences("i18n", Context.MODE_PRIVATE).getString("overrides-$code", null)
        catalog = merge(bundled, cached?.let { parseCatalog(it) } ?: emptyMap())
    }

    /** Fetches the translation editor's approved changes for the current language (no sign-in needed). */
    suspend fun refreshOverrides(http: OkHttpClient) {
        val code = language
        if (code == "en") return
        val body = withContext(Dispatchers.IO) {
            runCatching {
                val url = BannerLinks.SITE + "/_openbanners/passphrases/v1/translations/" + BannerLinks.encodeSegment(code) + "/approved"
                http.newCall(Request.Builder().url(url).header("Accept", "application/json").build()).execute().use { r ->
                    if (r.isSuccessful) r.body?.string() else null
                }
            }.getOrNull()
        } ?: return
        val overrides = runCatching { ApiJson.parseToJsonElement(body).jsonObject["overrides"] as? JsonObject }.getOrNull() ?: return
        app?.getSharedPreferences("i18n", Context.MODE_PRIVATE)?.edit()?.putString("overrides-$code", overrides.toString())?.apply()
        if (code == language) catalog = merge(bundled, parseCatalog(overrides.toString()))
    }

    /** The merged catalog of the current language (translation editor). */
    fun currentCatalog(): Map<String, Any> = catalog

    /** For tests and the translation editor preview. */
    fun setCatalogForTests(code: String, entries: Map<String, Any>) { language = code; catalog = entries }

    fun parseCatalog(json: String): Map<String, Any> {
        val obj = runCatching { ApiJson.parseToJsonElement(json).jsonObject }.getOrNull() ?: return emptyMap()
        val out = HashMap<String, Any>(obj.size)
        for ((k, v) in obj) {
            when (v) {
                is JsonPrimitive -> v.contentOrNull?.takeIf { it.isNotEmpty() }?.let { out[k] = it }
                is JsonObject -> out[k] = v.mapNotNull { (f, x) -> (x as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotEmpty() }?.let { f to it } }.toMap()
                else -> Unit
            }
        }
        return out
    }

    /** Same as the website's mergeOverrides: strings replace, plural objects merge per form. */
    @Suppress("UNCHECKED_CAST")
    fun merge(base: Map<String, Any>, overrides: Map<String, Any>): Map<String, Any> {
        if (overrides.isEmpty()) return base
        val out = HashMap(base)
        for ((k, v) in overrides) {
            when (v) {
                is String -> if (v.isNotEmpty()) out[k] = v
                is Map<*, *> -> out[k] = ((base[k] as? Map<String, String>) ?: emptyMap()) + (v as Map<String, String>)
            }
        }
        return out
    }

    private fun readAsset(ctx: Context, path: String): Map<String, Any> =
        runCatching { ctx.assets.open(path).bufferedReader().use { parseCatalog(it.readText()) } }.getOrDefault(emptyMap())

    fun lookup(key: String): Any? = catalog[key]

    /** Translation editor: one language's bundled texts merged with its approved overrides, and the overrides alone. */
    suspend fun editorCatalog(context: Context, http: OkHttpClient, code: String): Pair<Map<String, Any>, Map<String, Any>> = withContext(Dispatchers.IO) {
        val bundledOnly = readAsset(context, "i18n/$code.json")
        val overrides = runCatching {
            val url = BannerLinks.SITE + "/_openbanners/passphrases/v1/translations/" + BannerLinks.encodeSegment(code) + "/approved"
            http.newCall(Request.Builder().url(url).header("Accept", "application/json").build()).execute().use { r -> r.body?.string() }
                ?.let { (ApiJson.parseToJsonElement(it).jsonObject["overrides"] as? JsonObject)?.toString() }?.let { parseCatalog(it) }
        }.getOrNull() ?: emptyMap()
        merge(bundledOnly, overrides) to overrides
    }

    data class EditorEntry(val key: String, val one: String?, val other: String?)

    /** Every website UI text (keys.json), singular and plural, sorted like the website's buildEntries. */
    fun editorEntries(context: Context): List<EditorEntry> {
        val text = runCatching { context.assets.open("i18n/keys.json").bufferedReader().use { it.readText() } }.getOrNull() ?: return emptyList()
        val o = ApiJson.parseToJsonElement(text).jsonObject
        val singular = (o["singular"] as? kotlinx.serialization.json.JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.map { EditorEntry(it, null, null) }
        val plural = (o["plural"] as? kotlinx.serialization.json.JsonArray).orEmpty().mapNotNull { e ->
            val p = e as? JsonObject ?: return@mapNotNull null
            val other = (p["other"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
            EditorEntry(other, (p["one"] as? JsonPrimitive)?.contentOrNull, other)
        }
        return (singular + plural).sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.key })
    }

    /** The plural forms of a language, each with a number that uses it ("few", 3). */
    fun pluralForms(code: String): List<Pair<String, Number?>> {
        val rules = runCatching { android.icu.text.PluralRules.forLocale(Locale.forLanguageTag(formatCode(code))) }.getOrNull() ?: return listOf("one" to 1, "other" to 2)
        val candidates: List<Number> = (0..200).toList() + listOf(1.5, 0.5, 2.5, 1.1)
        return rules.keywords.sortedBy { listOf("zero", "one", "two", "few", "many", "other").indexOf(it) }.map { form ->
            form to candidates.firstOrNull { rules.select(it.toDouble()) == form }
        }
    }

    /** CLDR plural category of [count] in the current language. */
    fun pluralCategory(count: Number, code: String = language): String {
        val icu = runCatching {
            android.icu.text.PluralRules.forLocale(Locale.forLanguageTag(formatCode(code))).select(count.toDouble())
        }.getOrNull()
        if (icu != null) return icu
        // JVM tests / fallback: English-like rule, no plural for these languages.
        if (code in setOf("ja", "zh-Hans", "zh-Hant", "ko", "id")) return "other"
        return if (count.toDouble() == 1.0) "one" else "other"
    }
}

private val PLACEHOLDER = Regex("\\{(\\w+)\\}")

fun fillVars(text: String, vars: Array<out Pair<String, Any?>>): String {
    if (vars.isEmpty()) return text
    val map = vars.toMap()
    return PLACEHOLDER.replace(text) { m -> map[m.groupValues[1]]?.toString() ?: m.value }
}

/** Translated text; vars fill {name} placeholders. */
fun t(text: String, vararg vars: Pair<String, Any?>): String {
    val found = I18n.lookup(text)
    return fillVars(if (found is String && found.isNotEmpty()) found else text, vars)
}

/** Plural: English singular and plural; {count} is filled with [count]. */
fun tn(one: String, other: String, count: Int, vararg vars: Pair<String, Any?>): String {
    val all = arrayOf("count" to (count as Any?)) + vars
    val found = I18n.lookup(other)
    if (found is Map<*, *>) {
        val form = (found[I18n.pluralCategory(count)] ?: found["other"]) as? String
        if (!form.isNullOrEmpty()) return fillVars(form, all)
    }
    return fillVars(if (count == 1) one else other, all)
}

/** Marks a text for translation without translating it (module-level constants; translate with t(constant) where shown). */
fun tk(text: String) = text

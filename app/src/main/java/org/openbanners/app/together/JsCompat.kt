package org.openbanners.app.together

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/** An error with the website's English message (shown through t(), like the website shows error.message). */
open class TogetherException(message: String, val code: String? = null, val status: Int? = null) : Exception(message)

/**
 * Small helpers that behave exactly like the browser APIs the website's Banner Together code uses
 * (its own base64url codec, JSON.stringify, encodeURIComponent, Date#toISOString, String#trim, TextDecoder),
 * so invites, encrypted snapshots and wire messages match the website byte for byte.
 */
internal object Js {
    private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
    private val BASE64URL = Regex("^[A-Za-z0-9_-]+$")
    private val CONTROL = Regex("[\\u0000-\\u001f\\u007f]")

    /** Strict JSON (JSON.parse rules: no lenient extras). */
    val json = Json

    fun base64UrlEncode(bytes: ByteArray): String {
        val out = StringBuilder((bytes.size + 2) / 3 * 4)
        var index = 0
        while (index < bytes.size) {
            val first = bytes[index].toInt() and 0xff
            val hasSecond = index + 1 < bytes.size
            val hasThird = index + 2 < bytes.size
            val second = if (hasSecond) bytes[index + 1].toInt() and 0xff else 0
            val third = if (hasThird) bytes[index + 2].toInt() and 0xff else 0
            val combined = (first shl 16) or (second shl 8) or third
            out.append(ALPHABET[(combined shr 18) and 63])
            out.append(ALPHABET[(combined shr 12) and 63])
            if (hasSecond) out.append(ALPHABET[(combined shr 6) and 63])
            if (hasThird) out.append(ALPHABET[combined and 63])
            index += 3
        }
        return out.toString()
    }

    /** Math.ceil(maximumBytes / 3) * 4 */
    fun maxEncodedLength(maximumBytes: Int): Int = (maximumBytes + 2) / 3 * 4

    /** The website's strict canonical base64url decoder (same checks, same messages). */
    fun base64UrlDecode(value: String?, label: String, maximumBytes: Int? = null): ByteArray {
        if (value == null || value.isEmpty() ||
            (maximumBytes != null && value.length > maxEncodedLength(maximumBytes)) ||
            !BASE64URL.matches(value) || value.length % 4 == 1
        ) throw TogetherException("$label is not valid base64url data.")
        val bytes = java.io.ByteArrayOutputStream(value.length * 3 / 4)
        var buffered = 0
        var bits = 0
        for (c in value) {
            buffered = (buffered shl 6) or ALPHABET.indexOf(c)
            bits += 6
            if (bits >= 8) {
                bits -= 8
                bytes.write((buffered shr bits) and 255)
                buffered = buffered and (if (bits == 0) 0 else (1 shl bits) - 1)
            }
        }
        if (buffered != 0) throw TogetherException("$label has invalid base64url padding bits.")
        val result = bytes.toByteArray()
        if (base64UrlEncode(result) != value) throw TogetherException("$label is not canonical base64url data.")
        return result
    }

    fun isJsWhitespace(c: Char): Boolean = when (c) {
        '\t', '\n', '\u000B', '\u000C', '\r', ' ', '\u00A0', '\u1680', '\u2028', '\u2029', '\u202F', '\u205F', '\u3000', '\uFEFF' -> true
        else -> c in '\u2000'..'\u200A'
    }

    /** value.trim() !== value */
    fun hasOuterWhitespace(value: String): Boolean =
        value.isNotEmpty() && (isJsWhitespace(value.first()) || isJsWhitespace(value.last()))

    fun hasControl(value: String): Boolean = CONTROL.containsMatchIn(value)

    /** Array.from(value).length */
    fun codePointLength(value: String): Int = value.codePointCount(0, value.length)

    private val ISO = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC)
    private val ISO_SHAPE = Regex("^\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}\\.\\d{3}Z$")

    /** new Date(ms).toISOString() for ordinary years. */
    fun isoString(millis: Long): String = ISO.format(Instant.ofEpochMilli(millis))

    /** Millis of a canonical toISOString() value, or null (same as new Date(s).toISOString() === s). */
    fun canonicalIsoMillis(value: String?): Long? {
        if (value == null || !ISO_SHAPE.matches(value)) return null
        val instant = runCatching { Instant.parse(value) }.getOrNull() ?: return null
        val millis = instant.toEpochMilli()
        return if (isoString(millis) == value) millis else null
    }

    /** encodeURIComponent */
    fun encodeURIComponent(value: String): String {
        val out = StringBuilder()
        val hex = "0123456789ABCDEF"
        for (b in value.toByteArray(StandardCharsets.UTF_8)) {
            val c = (b.toInt() and 0xff)
            val ch = c.toChar()
            if (c < 0x80 && (ch in 'A'..'Z' || ch in 'a'..'z' || ch in '0'..'9' || ch in "-_.!~*'()")) out.append(ch)
            else out.append('%').append(hex[c shr 4]).append(hex[c and 15])
        }
        return out.toString()
    }

    /** new TextDecoder("utf-8", { fatal: true }).decode(bytes) (also drops a leading BOM like TextDecoder). */
    fun decodeUtf8Strict(bytes: ByteArray): String? = try {
        val text = StandardCharsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes)).toString()
        if (text.startsWith("\uFEFF")) text.substring(1) else text
    } catch (e: Exception) {
        null
    }

    /** new TextEncoder().encode(text).byteLength */
    fun utf8Length(text: String): Int = text.toByteArray(StandardCharsets.UTF_8).size

    fun utf8(text: String): ByteArray = text.toByteArray(StandardCharsets.UTF_8)

    /**
     * JSON.stringify for maps (in insertion order), lists, strings, integers, booleans and null:
     * same escapes as V8 (short escapes, \u00XX for other control characters, lone surrogates escaped).
     */
    fun stringify(value: Any?): String = StringBuilder().also { write(it, value) }.toString()

    private fun write(out: StringBuilder, value: Any?) {
        when (value) {
            null -> out.append("null")
            is String -> quote(out, value)
            is Boolean -> out.append(if (value) "true" else "false")
            is Int, is Long -> out.append(value.toString())
            is Map<*, *> -> {
                out.append('{')
                var first = true
                for ((k, v) in value) {
                    if (!first) out.append(',')
                    first = false
                    quote(out, k as String)
                    out.append(':')
                    write(out, v)
                }
                out.append('}')
            }
            is List<*> -> {
                out.append('[')
                value.forEachIndexed { i, v -> if (i > 0) out.append(','); write(out, v) }
                out.append(']')
            }
            is JsonElement -> writeJson(out, value)
            else -> throw IllegalArgumentException("Unsupported JSON value: " + value::class)
        }
    }

    private fun writeJson(out: StringBuilder, value: JsonElement) {
        when (value) {
            is JsonNull -> out.append("null")
            is JsonPrimitive -> if (value.isString) quote(out, value.content) else out.append(value.content)
            is JsonObject -> write(out, LinkedHashMap<String, Any?>(value))
            is JsonArray -> write(out, value.toList())
        }
    }

    private fun quote(out: StringBuilder, s: String) {
        out.append('"')
        var i = 0
        while (i < s.length) {
            val c = s[i]
            when {
                c == '"' -> out.append("\\\"")
                c == '\\' -> out.append("\\\\")
                c == '\b' -> out.append("\\b")
                c == '\u000C' -> out.append("\\f")
                c == '\n' -> out.append("\\n")
                c == '\r' -> out.append("\\r")
                c == '\t' -> out.append("\\t")
                c < ' ' -> out.append("\\u").append(String.format("%04x", c.code))
                Character.isHighSurrogate(c) && i + 1 < s.length && Character.isLowSurrogate(s[i + 1]) -> {
                    out.append(c).append(s[i + 1]); i++
                }
                Character.isSurrogate(c) -> out.append("\\u").append(String.format("%04x", c.code))
                else -> out.append(c)
            }
            i++
        }
        out.append('"')
    }

    // ---- reading JSON.parse results ----

    fun parse(text: String): JsonElement = json.parseToJsonElement(text)

    /** A JSON number (not a string/boolean/null) as a double, else null. */
    fun number(element: JsonElement?): Double? {
        val p = element as? JsonPrimitive ?: return null
        if (p is JsonNull || p.isString) return null
        if (p.content == "true" || p.content == "false") return null
        return p.content.toDoubleOrNull()
    }

    /** Number.isSafeInteger(value) as a Long, else null. */
    fun safeInteger(element: JsonElement?): Long? {
        val d = number(element) ?: return null
        if (d.isNaN() || d.isInfinite() || d != Math.floor(d) || Math.abs(d) > 9007199254740991.0) return null
        return d.toLong()
    }

    fun string(element: JsonElement?): String? = (element as? JsonPrimitive)?.takeIf { it.isString }?.content

    fun boolean(element: JsonElement?): Boolean? {
        val p = element as? JsonPrimitive ?: return null
        if (p.isString) return null
        return when (p.content) { "true" -> true; "false" -> false; else -> null }
    }

    fun hasExactKeys(element: JsonElement?, keys: Collection<String>): Boolean {
        val obj = element as? JsonObject ?: return false
        return obj.size == keys.size && obj.keys.all { it in keys }
    }
}

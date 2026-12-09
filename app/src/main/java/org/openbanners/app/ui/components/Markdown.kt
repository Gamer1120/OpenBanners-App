package org.openbanners.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp

/**
 * The few Markdown bits Bannergress renders in descriptions (website SimpleMarkdown.jsx): paragraphs, line
 * breaks, bold, italics, lists and http(s) links. Parsed into plain blocks (unit-tested), drawn natively.
 */
object SimpleMarkdown {
    sealed interface Inline {
        data class Text(val text: String) : Inline
        data class Link(val text: String, val url: String) : Inline
        data class Bold(val parts: List<Inline>) : Inline
        data class Italic(val parts: List<Inline>) : Inline
    }

    data class Block(val kind: String, val lines: List<List<Inline>>) // kind: p, ul, ol

    private val INLINE = Regex("""(\[([^\]]+)\]\((https?://[^\s)]+)\))|(https?://[^\s<>()]+[^\s<>().,!?;:'"])|(\*\*([^*]+)\*\*|__([^_]+)__)|(\*([^*\s][^*]*)\*|_([^_\s][^_]*)_)""")
    private val BULLET = Regex("""^\s*[-*+]\s+""")
    private val NUMBERED = Regex("""^\s*\d+[.)]\s+""")

    fun inline(text: String): List<Inline> {
        val out = ArrayList<Inline>()
        var last = 0
        for (m in INLINE.findAll(text)) {
            if (m.range.first > last) out += Inline.Text(text.substring(last, m.range.first))
            val g = m.groupValues
            out += when {
                g[1].isNotEmpty() -> Inline.Link(g[2], g[3])
                g[4].isNotEmpty() -> Inline.Link(g[4], g[4])
                g[5].isNotEmpty() -> Inline.Bold(inline(g[6].ifEmpty { g[7] }))
                else -> Inline.Italic(inline(g[9].ifEmpty { g[10] }))
            }
            last = m.range.last + 1
        }
        if (last < text.length) out += Inline.Text(text.substring(last))
        return out
    }

    fun parse(text: String): List<Block> = text.replace(Regex("\r\n?"), "\n").split(Regex("\n\\s*\n"))
        .map { b -> b.split("\n").filter { it.isNotBlank() } }
        .filter { it.isNotEmpty() }
        .map { lines ->
            when {
                lines.all { BULLET.containsMatchIn(it) } -> Block("ul", lines.map { inline(it.replace(BULLET, "")) })
                lines.all { NUMBERED.containsMatchIn(it) } -> Block("ol", lines.map { inline(it.replace(NUMBERED, "")) })
                else -> Block("p", lines.map { inline(it) })
            }
        }

    fun plain(parts: List<Inline>): String = parts.joinToString("") { p ->
        when (p) { is Inline.Text -> p.text; is Inline.Link -> p.text; is Inline.Bold -> plain(p.parts); is Inline.Italic -> plain(p.parts) }
    }
}

private fun AnnotatedString.Builder.append(parts: List<SimpleMarkdown.Inline>, link: Color) {
    for (p in parts) when (p) {
        is SimpleMarkdown.Inline.Text -> append(p.text)
        is SimpleMarkdown.Inline.Link -> withLink(LinkAnnotation.Url(p.url, TextLinkStyles(SpanStyle(color = link, textDecoration = TextDecoration.Underline)))) { append(p.text) }
        is SimpleMarkdown.Inline.Bold -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(p.parts, link) }
        is SimpleMarkdown.Inline.Italic -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(p.parts, link) }
    }
}

/** Renders [text]; [maxBlocks] limits how much shows (Read more). */
@Composable
fun MarkdownText(text: String, modifier: Modifier = Modifier, maxBlocks: Int = Int.MAX_VALUE) {
    val blocks = SimpleMarkdown.parse(text)
    val link = MaterialTheme.colorScheme.primary
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        blocks.take(maxBlocks).forEach { b ->
            when (b.kind) {
                "p" -> Text(buildAnnotatedString { b.lines.forEachIndexed { i, l -> if (i > 0) append("\n"); append(l, link) } }, style = MaterialTheme.typography.bodyMedium)
                else -> Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    b.lines.forEachIndexed { i, l ->
                        Row {
                            Text(if (b.kind == "ol") "${i + 1}." else "•", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.width(22.dp).padding(start = 4.dp))
                            Text(buildAnnotatedString { append(l, link) }, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        }
    }
}

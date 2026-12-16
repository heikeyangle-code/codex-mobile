package app.codex.core.render

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration

enum class SyntaxToken {
    Comment,
    Keyword,
    Function,
    Variable,
    StringLiteral,
    Number,
    Type,
    Operator,
    Punctuation,
    Muted,
    DiffAdded,
    DiffRemoved,
    Emphasis,
    Strong,
    Link,
}

data class CodeSpan(
    val start: Int,
    val end: Int,
    val token: SyntaxToken,
)

data class CodeHighlightResult(
    val spans: List<CodeSpan> = emptyList(),
    val languageKnown: Boolean = false,
) {
    companion object {
        val Empty = CodeHighlightResult(emptyList(), languageKnown = false)
    }
}

/**
 * 128-entry LRU syntax-highlighting cache backed by [FastCodeHighlighter] and
 * styled purely via [RenderSyntaxPalette]. Keyed by palette identity so theme switches
 * immediately reflect updated syntax hues.
 */
object CodeHighlightCache {
    private const val MAX_ENTRIES = 128

    private val lock = Any()
    private val cache = object : LinkedHashMap<String, AnnotatedString>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, AnnotatedString>?): Boolean =
            size > MAX_ENTRIES
    }

    fun highlight(code: String, language: String?, palette: RenderSyntaxPalette, isDark: Boolean): AnnotatedString {
        if (code.isEmpty()) return AnnotatedString("")
        val lang = language?.trim()?.lowercase().orEmpty()
        val key = "$isDark|${palette.hashCode()}|$lang|${code.hashCode()}|${code.length}"
        synchronized(lock) {
            cache[key]?.let { return it }
        }
        val rendered = renderWithPalette(code, lang, palette)
        synchronized(lock) {
            cache[key] = rendered
        }
        return rendered
    }

    fun clear() {
        synchronized(lock) { cache.clear() }
    }

    private fun renderWithPalette(code: String, language: String, palette: RenderSyntaxPalette): AnnotatedString {
        val result = FastCodeHighlighter.highlight(code, language)
        if (result.spans.isEmpty()) return AnnotatedString(code)
        return buildAnnotatedString {
            append(code)
            for (span in result.spans) {
                val start = span.start.coerceIn(0, code.length)
                val end = span.end.coerceIn(start, code.length)
                if (end <= start) continue
                addStyle(spanStyleFor(span.token, palette), start, end)
            }
        }
    }

    private fun spanStyleFor(token: SyntaxToken, p: RenderSyntaxPalette): SpanStyle = when (token) {
        SyntaxToken.Comment -> SpanStyle(color = p.comment, fontStyle = FontStyle.Italic)
        SyntaxToken.Keyword -> SpanStyle(color = p.keyword)
        SyntaxToken.Function -> SpanStyle(color = p.function)
        SyntaxToken.Variable -> SpanStyle(color = p.property)
        SyntaxToken.StringLiteral -> SpanStyle(color = p.string)
        SyntaxToken.Number -> SpanStyle(color = p.number)
        SyntaxToken.Type -> SpanStyle(color = p.type)
        SyntaxToken.Operator -> SpanStyle(color = p.operator)
        SyntaxToken.Punctuation -> SpanStyle(color = p.punctuation)
        SyntaxToken.Muted -> SpanStyle(color = p.comment)
        SyntaxToken.DiffAdded -> SpanStyle(color = p.diffAdded)
        SyntaxToken.DiffRemoved -> SpanStyle(color = p.diffRemoved)
        SyntaxToken.Emphasis -> SpanStyle(fontStyle = FontStyle.Italic)
        SyntaxToken.Strong -> SpanStyle(fontWeight = FontWeight.SemiBold)
        SyntaxToken.Link -> SpanStyle(textDecoration = TextDecoration.Underline)
    }
}

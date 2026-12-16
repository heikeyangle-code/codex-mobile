package app.codex.core.render

/**
 * Immutable settled top-level block slice produced by [StreamingMarkdownSplitter].
 *
 * Because settled prefix blocks never change once a subsequent block begins, Compose keys
 * each slice by [stableKey] and skips recomposing/reparsing all settled paragraphs, code blocks,
 * tables, Mermaid diagrams, and display equations while new tokens stream into the active tail.
 */
data class MarkdownBlockSlice(
    val index: Int,
    val stableKey: String,
    val raw: String,
    val isFenced: Boolean = false,
    val isDisplayMath: Boolean = false,
    val isTable: Boolean = false,
)

/**
 * Result of splitting a streaming Markdown document into immutable settled prefix blocks
 * plus the live [activeTail] currently receiving tokens.
 */
data class SplitMarkdownResult(
    val settledBlocks: List<MarkdownBlockSlice>,
    val activeTail: String,
    val hasUnclosedFence: Boolean = false,
    val hasUnclosedMath: Boolean = false,
)

/**
 * Pure, deterministic incremental Markdown block splitter for zero-flicker streaming.
 *
 * Splits only at safe top-level block boundaries:
 * - Closed fenced code blocks (`` ``` `` or `~~~`, matching character and length >= opening fence)
 * - Closed display math blocks (`$$ ... $$`)
 * - Blank-line boundaries outside fences, display math, and multi-line HTML/list continuations
 * - GFM tables stay intact as one block until terminated by a blank line or non-table line
 * - Lists stay grouped until a blank line followed by a non-indented non-list line
 *
 * Pure JVM (zero Android/Compose dependencies) so it can be exhaustively fuzz-tested.
 */
object StreamingMarkdownSplitter {

    private data class FenceState(
        val char: Char,
        val length: Int,
    )

    fun split(markdown: String, streaming: Boolean): SplitMarkdownResult {
        if (markdown.isEmpty()) {
            return SplitMarkdownResult(emptyList(), "")
        }

        val lines = splitLinesPreservingNewlines(markdown)
        val rawBlocks = ArrayList<RawSlice>(8)
        val current = StringBuilder(256)

        var fence: FenceState? = null
        var inDisplayMath = false
        var currentIsFenced = false
        var currentIsMath = false
        var currentIsTable = false
        var currentIsList = false
        var pendingBlankAfterList = false

        fun flushBlock() {
            if (current.isEmpty()) return
            val text = current.toString().trimEnd('\r', '\n')
            if (text.isNotBlank()) {
                rawBlocks.add(
                    RawSlice(
                        raw = text,
                        isFenced = currentIsFenced,
                        isDisplayMath = currentIsMath,
                        isTable = currentIsTable,
                    ),
                )
            }
            current.setLength(0)
            currentIsFenced = false
            currentIsMath = false
            currentIsTable = false
            currentIsList = false
            pendingBlankAfterList = false
        }

        for (i in lines.indices) {
            val lineWithNl = lines[i]
            val line = lineWithNl.trimEnd('\r', '\n')
            val trimmedStart = line.trimStart()
            val leadingSpaces = line.length - trimmedStart.length

            // 1. Inside fenced code block
            val activeFence = fence
            if (activeFence != null) {
                current.append(lineWithNl)
                if (leadingSpaces <= 3 && isClosingFence(trimmedStart, activeFence)) {
                    fence = null
                    flushBlock()
                }
                continue
            }

            // 2. Inside multi-line $$ ... $$ display math block
            if (inDisplayMath) {
                current.append(lineWithNl)
                if (leadingSpaces <= 3 && trimmedStart.trimEnd() == "$$") {
                    inDisplayMath = false
                    flushBlock()
                }
                continue
            }

            // 3. Blank line at top level
            if (line.isBlank()) {
                if (current.isNotEmpty()) {
                    if (currentIsList) {
                        // Peek ahead: if next non-blank line is another list item or indented
                        // continuation, keep the list together so numbering/tightness stays intact.
                        val nextNonBlank = peekNextNonBlank(lines, i + 1)
                        if (nextNonBlank != null && (isListItemLine(nextNonBlank) || hasListContinuationIndent(nextNonBlank))) {
                            current.append(lineWithNl)
                            pendingBlankAfterList = true
                            continue
                        }
                    }
                    flushBlock()
                }
                continue
            }

            // 4. Opening fenced code block (flush any preceding paragraph/list first)
            if (leadingSpaces <= 3) {
                val opened = parseOpeningFence(trimmedStart)
                if (opened != null) {
                    // Only split if not an indented continuation inside a list
                    if (!currentIsList || leadingSpaces == 0) {
                        flushBlock()
                        currentIsFenced = true
                    }
                    fence = opened
                    current.append(lineWithNl)
                    continue
                }
            }

            // 5. Display math block: either single-line `$$ expr $$` or multi-line opening `$$`
            if (leadingSpaces <= 3 && trimmedStart.startsWith("$$")) {
                val trimmed = trimmedStart.trimEnd()
                if (trimmed == "$$") {
                    flushBlock()
                    inDisplayMath = true
                    currentIsMath = true
                    current.append(lineWithNl)
                    continue
                } else if (trimmed.length > 4 && trimmed.endsWith("$$")) {
                    flushBlock()
                    currentIsMath = true
                    current.append(lineWithNl)
                    flushBlock()
                    continue
                }
            }

            // 6. ATX heading at top level always starts a fresh block and ends on its own line
            if (leadingSpaces <= 3 && isAtxHeading(trimmedStart)) {
                flushBlock()
                current.append(lineWithNl)
                flushBlock()
                continue
            }

            // 7. Thematic break (`---`, `***`, `___`) — only when not Setext underline for a paragraph
            if (leadingSpaces <= 3 && isThematicBreak(trimmedStart) && current.isEmpty()) {
                current.append(lineWithNl)
                flushBlock()
                continue
            }

            // 8. GFM table transition
            val looksLikeTable = isTableRow(trimmedStart)
            if (currentIsTable && !looksLikeTable) {
                flushBlock()
            } else if (!currentIsTable && current.isNotEmpty() && looksLikeTable && !currentIsList) {
                // Only start a table if the next line looks like a separator or this looks like header
                val nextLine = lines.getOrNull(i + 1)?.trimEnd('\r', '\n')?.trimStart()
                if (nextLine != null && isTableSeparator(nextLine)) {
                    flushBlock()
                }
            }

            // 9. List detection
            if (current.isEmpty()) {
                currentIsTable = looksLikeTable
                currentIsList = isListItemLine(line)
            } else if (pendingBlankAfterList) {
                pendingBlankAfterList = false
            }

            current.append(lineWithNl)
        }

        // Everything remaining in `current` is the un-flushed tail
        val remainingRaw = current.toString()
        val hasUnclosedFence = fence != null
        val hasUnclosedMath = inDisplayMath

        if (!streaming) {
            if (remainingRaw.isNotBlank()) {
                rawBlocks.add(
                    RawSlice(
                        raw = remainingRaw.trimEnd('\r', '\n'),
                        isFenced = currentIsFenced,
                        isDisplayMath = currentIsMath,
                        isTable = currentIsTable,
                    ),
                )
            }
            val settled = rawBlocks.mapIndexed { idx, slice ->
                MarkdownBlockSlice(
                    index = idx,
                    stableKey = "blk_${idx}_${slice.raw.hashCode()}",
                    raw = slice.raw,
                    isFenced = slice.isFenced,
                    isDisplayMath = slice.isDisplayMath,
                    isTable = slice.isTable,
                )
            }
            return SplitMarkdownResult(
                settledBlocks = settled,
                activeTail = "",
                hasUnclosedFence = hasUnclosedFence,
                hasUnclosedMath = hasUnclosedMath,
            )
        }

        // While streaming:
        // If `remainingRaw` is non-blank, all `rawBlocks` are strictly settled (a block boundary
        // already passed after them) and `remainingRaw` is the live `activeTail`.
        // If `remainingRaw` is blank (stream ended right on a newline/closing fence), keep the
        // very last block as `activeTail` ONLY if it isn't a closed fence/math block — because
        // a paragraph could still receive another line if the model only emitted a single `\n`!
        val tailText: String
        val settledRaw: List<RawSlice>
        if (remainingRaw.isNotBlank()) {
            settledRaw = rawBlocks
            tailText = remainingRaw
        } else if (rawBlocks.isNotEmpty()) {
            val last = rawBlocks.last()
            val canSettleLast = last.isFenced || last.isDisplayMath || markdown.endsWith("\n\n") || markdown.endsWith("\r\n\r\n")
            if (canSettleLast) {
                settledRaw = rawBlocks
                tailText = ""
            } else {
                settledRaw = rawBlocks.subList(0, rawBlocks.size - 1)
                tailText = last.raw
            }
        } else {
            settledRaw = emptyList()
            tailText = ""
        }

        val settled = settledRaw.mapIndexed { idx, slice ->
            MarkdownBlockSlice(
                index = idx,
                stableKey = "blk_${idx}_${slice.raw.hashCode()}",
                raw = slice.raw,
                isFenced = slice.isFenced,
                isDisplayMath = slice.isDisplayMath,
                isTable = slice.isTable,
            )
        }
        return SplitMarkdownResult(
            settledBlocks = settled,
            activeTail = tailText,
            hasUnclosedFence = hasUnclosedFence,
            hasUnclosedMath = hasUnclosedMath,
        )
    }

    /**
     * Stabilizes an in-flight streaming tail so half-typed Markdown constructs don't flicker
     * between raw punctuation and styled text:
     * - Closes an unclosed fenced code block cleanly so syntax highlighting renders immediately.
     * - Closes an unclosed inline backtick span if there is content after the opening backtick.
     * - Leaves partial tables and unclosed `$$` display math intact without garbling output.
     */
    fun stabilizeStreamingTail(tail: String): String {
        if (tail.isBlank()) return tail

        var openFence: FenceState? = null
        val lines = tail.split('\n')
        for (rawLine in lines) {
            val line = rawLine.trimEnd('\r')
            val trimmed = line.trimStart()
            val indent = line.length - trimmed.length
            val active = openFence
            if (active != null) {
                if (indent <= 3 && isClosingFence(trimmed, active)) {
                    openFence = null
                }
            } else if (indent <= 3) {
                openFence = parseOpeningFence(trimmed)
            }
        }
        if (openFence != null) {
            val closing = openFence.char.toString().repeat(openFence.length)
            return if (tail.endsWith("\n")) "$tail$closing" else "$tail\n$closing"
        }

        // Balance a single trailing unclosed inline code tick on the last line (never touch triple ticks).
        val lastNl = tail.lastIndexOf('\n')
        val lastLine = if (lastNl >= 0) tail.substring(lastNl + 1) else tail
        val singleBackticks = countSingleBackticks(lastLine)
        if (singleBackticks % 2 == 1 && !lastLine.trimEnd().endsWith("`")) {
            return "$tail`"
        }
        return tail
    }

    private data class RawSlice(
        val raw: String,
        val isFenced: Boolean,
        val isDisplayMath: Boolean,
        val isTable: Boolean,
    )

    private fun splitLinesPreservingNewlines(text: String): List<String> {
        val result = ArrayList<String>(32)
        var start = 0
        val len = text.length
        while (start < len) {
            val nl = text.indexOf('\n', start)
            if (nl < 0) {
                result.add(text.substring(start))
                break
            } else {
                result.add(text.substring(start, nl + 1))
                start = nl + 1
            }
        }
        return result
    }

    private fun parseOpeningFence(trimmedStart: String): FenceState? {
        if (trimmedStart.length < 3) return null
        val ch = trimmedStart[0]
        if (ch != '`' && ch != '~') return null
        var count = 0
        while (count < trimmedStart.length && trimmedStart[count] == ch) count++
        if (count < 3) return null
        // Backtick info strings cannot contain backticks per CommonMark.
        if (ch == '`' && trimmedStart.indexOf('`', count) >= 0) return null
        return FenceState(ch, count)
    }

    private fun isClosingFence(trimmedStart: String, open: FenceState): Boolean {
        if (trimmedStart.length < open.length) return false
        var count = 0
        while (count < trimmedStart.length && trimmedStart[count] == open.char) count++
        if (count < open.length) return false
        for (i in count until trimmedStart.length) {
            if (!trimmedStart[i].isWhitespace()) return false
        }
        return true
    }

    private fun isAtxHeading(trimmedStart: String): Boolean {
        if (trimmedStart.isEmpty() || trimmedStart[0] != '#') return false
        var hashes = 0
        while (hashes < trimmedStart.length && hashes < 7 && trimmedStart[hashes] == '#') hashes++
        if (hashes !in 1..6) return false
        return hashes == trimmedStart.length || trimmedStart[hashes] == ' ' || trimmedStart[hashes] == '\t'
    }

    private fun isThematicBreak(trimmedStart: String): Boolean {
        if (trimmedStart.length < 3) return false
        val ch = trimmedStart[0]
        if (ch != '-' && ch != '*' && ch != '_') return false
        var count = 0
        for (c in trimmedStart) {
            when {
                c == ch -> count++
                c == ' ' || c == '\t' -> Unit
                else -> return false
            }
        }
        return count >= 3
    }

    private fun isTableRow(trimmedStart: String): Boolean {
        if (trimmedStart.isEmpty()) return false
        val pipes = trimmedStart.count { it == '|' }
        return pipes >= 2 || (trimmedStart.startsWith("|") && pipes >= 1)
    }

    private fun isTableSeparator(trimmedStart: String): Boolean {
        if (!trimmedStart.contains('-')) return false
        var dashes = 0
        for (c in trimmedStart) {
            when (c) {
                '-' -> dashes++
                '|', ':', ' ', '\t' -> Unit
                else -> return false
            }
        }
        return dashes >= 3
    }

    private fun isListItemLine(line: String): Boolean {
        val t = line.trimStart()
        if (t.length >= 2 && (t[0] == '-' || t[0] == '*' || t[0] == '+') && (t[1] == ' ' || t[1] == '\t')) {
            return true
        }
        var d = 0
        while (d < t.length && d < 9 && t[d].isDigit()) d++
        if (d in 1..9 && d + 1 < t.length && (t[d] == '.' || t[d] == ')') && (t[d + 1] == ' ' || t[d + 1] == '\t')) {
            return true
        }
        return false
    }

    private fun hasListContinuationIndent(line: String): Boolean {
        var spaces = 0
        for (c in line) {
            when (c) {
                ' ' -> spaces++
                '\t' -> return true
                else -> break
            }
        }
        return spaces >= 2
    }

    private fun peekNextNonBlank(lines: List<String>, fromIndex: Int): String? {
        for (j in fromIndex until lines.size) {
            val l = lines[j].trimEnd('\r', '\n')
            if (l.isNotBlank()) return l
        }
        return null
    }

    private fun countSingleBackticks(line: String): Int {
        var count = 0
        var i = 0
        while (i < line.length) {
            if (line[i] == '`') {
                var run = 0
                while (i + run < line.length && line[i + run] == '`') run++
                if (run == 1) count++
                i += run
            } else {
                i++
            }
        }
        return count
    }
}

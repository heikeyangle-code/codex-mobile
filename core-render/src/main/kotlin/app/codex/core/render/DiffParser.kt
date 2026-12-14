package app.codex.core.render

/**
 * Pure unified diff parser supporting both standard git `diff --git` / `@@` hunks
 * and Codex `apply_patch` / `FileUpdateChange` unified diff bodies, plus
 * pure word-level inline diff highlighting and single-hunk patch generation.
 */
enum class DiffLineKind { Context, Added, Removed, HunkHeader, Meta }

data class DiffLine(
    val kind: DiffLineKind,
    val text: String,
    val oldLineNumber: Int? = null,
    val newLineNumber: Int? = null,
)

data class DiffHunk(
    val header: String,
    val oldStart: Int,
    val newStart: Int,
    val lines: List<DiffLine>,
)

data class DiffStats(
    val added: Int,
    val removed: Int,
) {
    val totalChanged: Int get() = added + removed
}

/** Half-open character range `[start, end)` highlighting changed inline words in a diff line. */
data class WordDiffSpan(
    val start: Int,
    val end: Int,
)

object WordDiff {
    private val TOKEN_RE = Regex("""[A-Za-z0-9_]+|\s+|[^\sA-Za-z0-9_]+""")

    /**
     * Computes word/token-level inline highlight spans for a paired removed + added line.
     * Fast common-prefix/suffix trimming + bounded LCS over tokens (<= 96 tokens) keeps
     * 120Hz LazyColumn scrolling allocation-light and jitter-free.
     */
    fun computeInlineHighlights(
        removedLine: String,
        addedLine: String,
    ): Pair<List<WordDiffSpan>, List<WordDiffSpan>> {
        if (removedLine == addedLine) return emptyList<WordDiffSpan>() to emptyList()
        if (removedLine.isEmpty()) {
            return emptyList<WordDiffSpan>() to listOf(WordDiffSpan(0, addedLine.length))
        }
        if (addedLine.isEmpty()) {
            return listOf(WordDiffSpan(0, removedLine.length)) to emptyList()
        }

        val oldTokens = tokenize(removedLine)
        val newTokens = tokenize(addedLine)

        var prefix = 0
        val minLen = minOf(oldTokens.size, newTokens.size)
        while (prefix < minLen && oldTokens[prefix].text == newTokens[prefix].text) {
            prefix++
        }

        var oldEnd = oldTokens.size
        var newEnd = newTokens.size
        while (oldEnd > prefix && newEnd > prefix && oldTokens[oldEnd - 1].text == newTokens[newEnd - 1].text) {
            oldEnd--
            newEnd--
        }

        val oldMid = oldTokens.subList(prefix, oldEnd)
        val newMid = newTokens.subList(prefix, newEnd)

        if (oldMid.isEmpty() && newMid.isEmpty()) return emptyList<WordDiffSpan>() to emptyList()
        if (oldMid.isEmpty()) {
            return emptyList<WordDiffSpan>() to listOf(WordDiffSpan(newMid.first().start, newMid.last().end))
        }
        if (newMid.isEmpty()) {
            return listOf(WordDiffSpan(oldMid.first().start, oldMid.last().end)) to emptyList()
        }

        // Guard against pathological ultra-long minified lines
        if (oldMid.size > 96 || newMid.size > 96) {
            return listOf(WordDiffSpan(oldMid.first().start, oldMid.last().end)) to
                listOf(WordDiffSpan(newMid.first().start, newMid.last().end))
        }

        val m = oldMid.size
        val n = newMid.size
        val dp = Array(m + 1) { IntArray(n + 1) }
        for (i in m - 1 downTo 0) {
            for (j in n - 1 downTo 0) {
                dp[i][j] = if (oldMid[i].text == newMid[j].text) {
                    dp[i + 1][j + 1] + 1
                } else {
                    maxOf(dp[i + 1][j], dp[i][j + 1])
                }
            }
        }

        val remSpans = mutableListOf<WordDiffSpan>()
        val addSpans = mutableListOf<WordDiffSpan>()
        var i = 0
        var j = 0
        while (i < m && j < n) {
            when {
                oldMid[i].text == newMid[j].text -> {
                    i++
                    j++
                }
                dp[i + 1][j] >= dp[i][j + 1] -> {
                    appendMerged(remSpans, oldMid[i].start, oldMid[i].end)
                    i++
                }
                else -> {
                    appendMerged(addSpans, newMid[j].start, newMid[j].end)
                    j++
                }
            }
        }
        while (i < m) {
            appendMerged(remSpans, oldMid[i].start, oldMid[i].end)
            i++
        }
        while (j < n) {
            appendMerged(addSpans, newMid[j].start, newMid[j].end)
            j++
        }
        return remSpans to addSpans
    }

    private data class Tok(val text: String, val start: Int, val end: Int)

    private fun tokenize(line: String): List<Tok> =
        TOKEN_RE.findAll(line).map { m -> Tok(m.value, m.range.first, m.range.last + 1) }.toList()

    private fun appendMerged(list: MutableList<WordDiffSpan>, start: Int, end: Int) {
        val last = list.lastOrNull()
        if (last != null && last.end == start) {
            list[list.lastIndex] = WordDiffSpan(last.start, end)
        } else {
            list += WordDiffSpan(start, end)
        }
    }
}

object DiffPatchBuilder {
    /**
     * Builds a standalone git-applicable unified diff patch containing a single [DiffHunk]
     * for hunk-level stage (`git apply --cached`) or hunk-level revert (`git apply -R`).
     */
    fun buildSingleHunkPatch(filePath: String, hunk: DiffHunk): String {
        val cleanPath = filePath.removePrefix("a/").removePrefix("b/").trim()
        val bodyLines = hunk.lines.filter { it.kind != DiffLineKind.Meta && it.kind != DiffLineKind.HunkHeader }
        val oldCount = bodyLines.count { it.kind == DiffLineKind.Context || it.kind == DiffLineKind.Removed }
        val newCount = bodyLines.count { it.kind == DiffLineKind.Context || it.kind == DiffLineKind.Added }
        val header = "@@ -${hunk.oldStart},$oldCount +${hunk.newStart},$newCount @@"
        return buildString {
            appendLine("diff --git a/$cleanPath b/$cleanPath")
            appendLine("--- a/$cleanPath")
            appendLine("+++ b/$cleanPath")
            appendLine(header)
            for (line in bodyLines) {
                when (line.kind) {
                    DiffLineKind.Added -> appendLine("+${line.text}")
                    DiffLineKind.Removed -> appendLine("-${line.text}")
                    DiffLineKind.Context -> appendLine(" ${line.text}")
                    else -> Unit
                }
            }
        }
    }
}

object DiffParser {
    private val HUNK_HEADER_RE = Regex("""^@@\s+-(\d+)(?:,\d+)?\s+\+(\d+)(?:,\d+)?\s+@@(.*)$""")

    fun parse(rawDiff: String): List<DiffHunk> {
        if (rawDiff.isBlank()) return emptyList()
        val hunks = mutableListOf<DiffHunk>()
        var currentHeader: String? = null
        var oldLine = 1
        var newLine = 1
        var oldStart = 1
        var newStart = 1
        var currentLines = mutableListOf<DiffLine>()

        fun flush() {
            if (currentHeader != null || currentLines.isNotEmpty()) {
                hunks += DiffHunk(
                    header = currentHeader ?: "@@ -1 +1 @@",
                    oldStart = oldStart,
                    newStart = newStart,
                    lines = currentLines.toList(),
                )
                currentHeader = null
                currentLines = mutableListOf()
            }
        }

        for (raw in rawDiff.lineSequence()) {
            val hunkMatch = HUNK_HEADER_RE.matchEntire(raw)
            if (hunkMatch != null) {
                flush()
                oldStart = hunkMatch.groupValues[1].toIntOrNull() ?: 1
                newStart = hunkMatch.groupValues[2].toIntOrNull() ?: 1
                oldLine = oldStart
                newLine = newStart
                currentHeader = raw
                continue
            }
            if (raw.startsWith("diff --git ") ||
                raw.startsWith("index ") ||
                raw.startsWith("--- ") ||
                raw.startsWith("+++ ") ||
                raw.startsWith("new file mode") ||
                raw.startsWith("deleted file mode") ||
                raw.startsWith("rename from ") ||
                raw.startsWith("rename to ")
            ) {
                if (currentHeader == null && currentLines.isEmpty()) continue
                currentLines += DiffLine(DiffLineKind.Meta, raw)
                continue
            }
            if (raw.startsWith("\\ No newline")) {
                currentLines += DiffLine(DiffLineKind.Meta, raw)
                continue
            }
            when {
                raw.startsWith("+") -> {
                    currentLines += DiffLine(
                        kind = DiffLineKind.Added,
                        text = raw.drop(1),
                        oldLineNumber = null,
                        newLineNumber = newLine++,
                    )
                }
                raw.startsWith("-") -> {
                    currentLines += DiffLine(
                        kind = DiffLineKind.Removed,
                        text = raw.drop(1),
                        oldLineNumber = oldLine++,
                        newLineNumber = null,
                    )
                }
                raw.startsWith(" ") -> {
                    currentLines += DiffLine(
                        kind = DiffLineKind.Context,
                        text = raw.drop(1),
                        oldLineNumber = oldLine++,
                        newLineNumber = newLine++,
                    )
                }
                else -> {
                    currentLines += DiffLine(
                        kind = DiffLineKind.Context,
                        text = raw,
                        oldLineNumber = oldLine++,
                        newLineNumber = newLine++,
                    )
                }
            }
        }
        flush()
        return hunks
    }

    fun stats(hunks: List<DiffHunk>): DiffStats {
        var added = 0
        var removed = 0
        for (hunk in hunks) {
            for (line in hunk.lines) {
                when (line.kind) {
                    DiffLineKind.Added -> added++
                    DiffLineKind.Removed -> removed++
                    else -> Unit
                }
            }
        }
        return DiffStats(added = added, removed = removed)
    }

    fun stats(rawDiff: String): DiffStats = stats(parse(rawDiff))
}

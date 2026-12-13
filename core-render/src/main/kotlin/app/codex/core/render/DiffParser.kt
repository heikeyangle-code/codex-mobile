package app.codex.core.render

/**
 * Pure unified diff parser supporting both standard git `diff --git` / `@@` hunks
 * and Codex `apply_patch` / `FileUpdateChange` unified diff bodies.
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

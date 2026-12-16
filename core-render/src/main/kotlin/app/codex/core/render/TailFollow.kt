package app.codex.core.render

/**
 * Transcript "follow the newest row" state machine.
 *
 * Rules:
 *  1. A rebuilt transcript (fewer rows than before, e.g. thread switch/clear) re-arms follow.
 *  2. A user drag/flick backwards pauses follow immediately; background streaming NEVER yanks
 *     the user back down until they explicitly drag back to the bottom or tap Jump-to-Bottom.
 *  3. Reaching the bottom (`atBottom`) re-arms ONLY if already following (without nav pause)
 *     or the user actively scrolled down to the bottom.
 *  4. Expanding or collapsing a card in place ([holdOnLocalLayoutToggle]) holds the viewport
 *     steady even while tokens stream in the background, preventing post-toggle jump-back.
 *  5. Content growth, async markdown height settle, or keyboard resize while actively following
 *     and unheld always issue a fresh pixel-exact pin to the true bottom.
 */
class TailFollow(initiallyFollowing: Boolean = true) {

    var following: Boolean = initiallyFollowing
        private set

    var unseenRows: Int = 0
        private set

    private var pausedByNavigation = false
    private var holdPositionAfterToggle = false
    private var previousRows: Int = -1
    private var previousViewportEndPx: Int = -1
    private var previousAtBottom: Boolean = false
    private var previousAnchor: TailAnchor? = null
    private var previousScrolling: Boolean = false

    /**
     * Tracks the last pin together with the geometry it was issued against.
     * Comparing the pin + geometry signature prevents infinite per-frame remeasure loops
     * while guaranteeing that a growing tall tail item or shrinking viewport (IME / dock)
     * always re-pins to the new bottom instead of being swallowed as a duplicate pin.
     */
    private var lastPinKey: PinGuardKey? = null

    fun reArm() {
        following = true
        unseenRows = 0
        pausedByNavigation = false
        holdPositionAfterToggle = false
        lastPinKey = null
    }

    fun pause() {
        following = false
        unseenRows = 0
        pausedByNavigation = true
        holdPositionAfterToggle = false
        lastPinKey = null
    }

    /**
     * Called immediately before a user expands or collapses a card (reasoning/tool/diff/code/accordion).
     * Holds the viewport completely steady — even across subsequent streaming deltas or async
     * rich-block measurements — until the user explicitly scrolls back to the bottom or taps
     * Jump-to-Bottom ([reArm]).
     */
    fun holdOnLocalLayoutToggle() {
        holdPositionAfterToggle = true
        lastPinKey = null
    }

    fun onSnapshot(snapshot: TailSnapshot): TailDecision {
        val viewport = snapshot.viewport
        val rows = snapshot.transcriptRows

        if (previousRows >= 0 && rows < previousRows) {
            reArm()
        }

        val anchor = viewport.anchor
        val previous = previousAnchor
        val movedBackwards = previous != null && anchor.isBefore(previous)
        val gesture = viewport.isScrollInProgress && anchor != previous
        val releasedBackwards = previousScrolling && !viewport.isScrollInProgress && movedBackwards

        if (holdPositionAfterToggle) {
            val imeShrankAtBottom = previousAtBottom &&
                viewport.atBottom &&
                previousViewportEndPx > 0 &&
                viewport.viewportEndOffsetPx < previousViewportEndPx
            val userScrolledBackToBottom = viewport.atBottom && (gesture || previousScrolling)
            if (userScrolledBackToBottom || imeShrankAtBottom) {
                holdPositionAfterToggle = false
            } else if (gesture || releasedBackwards) {
                // User started scrolling manually after toggling; hand control back to normal drag logic.
                holdPositionAfterToggle = false
                if (movedBackwards) {
                    following = false
                    pausedByNavigation = false
                }
            }
        }

        if (viewport.atBottom) {
            val userScrolledToBottom = gesture || previousScrolling
            if ((following && !pausedByNavigation && !holdPositionAfterToggle) || userScrolledToBottom) {
                following = true
                pausedByNavigation = false
                if (userScrolledToBottom) {
                    holdPositionAfterToggle = false
                }
            }
        } else if (releasedBackwards) {
            following = false
            pausedByNavigation = false
            holdPositionAfterToggle = false
        } else if (gesture) {
            pausedByNavigation = false
            if (movedBackwards) {
                following = false
                holdPositionAfterToggle = false
            }
        }

        unseenRows = when {
            following && !holdPositionAfterToggle -> 0
            previousRows < 0 -> unseenRows
            else -> unseenRows + (rows - previousRows).coerceAtLeast(0)
        }

        val pin = when {
            !following -> null
            holdPositionAfterToggle -> null
            viewport.isScrollInProgress -> null
            viewport.totalItems <= 0 -> null
            viewport.atBottom -> null
            else -> viewport.pinToTail()
        }

        val pinKey = pin?.let {
            PinGuardKey(
                totalItems = viewport.totalItems,
                lastVisibleIndex = viewport.lastVisibleIndex,
                lastVisibleOffsetPx = viewport.lastVisibleOffsetPx,
                lastVisibleSizePx = viewport.lastVisibleSizePx,
                viewportEndOffsetPx = viewport.viewportEndOffsetPx,
                bottomContentPaddingPx = viewport.bottomContentPaddingPx,
                poke = snapshot.poke,
            )
        }
        val repeated = pinKey != null && pinKey == lastPinKey
        val issued = if (repeated) null else pin
        lastPinKey = pinKey

        previousRows = rows
        previousViewportEndPx = viewport.viewportEndOffsetPx
        previousAtBottom = viewport.atBottom
        previousAnchor = anchor
        previousScrolling = viewport.isScrollInProgress
        return TailDecision(
            following = following && !holdPositionAfterToggle,
            unseenRows = unseenRows,
            pin = issued,
        )
    }

    fun savedState(): List<Int> = listOf(if (following) 1 else 0, unseenRows, previousRows)

    private data class PinGuardKey(
        val totalItems: Int,
        val lastVisibleIndex: Int,
        val lastVisibleOffsetPx: Int,
        val lastVisibleSizePx: Int,
        val viewportEndOffsetPx: Int,
        val bottomContentPaddingPx: Int,
        val poke: Long,
    )

    companion object {
        fun fromSavedState(saved: List<Int>): TailFollow? {
            val following = saved.getOrNull(0) ?: return null
            val unseen = saved.getOrNull(1) ?: return null
            return TailFollow(initiallyFollowing = following != 0).also {
                if (following == 0) it.unseenRows = unseen.coerceAtLeast(0)
                it.previousRows = saved.getOrNull(2) ?: -1
            }
        }
    }
}

data class TailAnchor(val itemIndex: Int, val itemOffsetPx: Int) {
    fun isBefore(other: TailAnchor): Boolean =
        itemIndex < other.itemIndex || (itemIndex == other.itemIndex && itemOffsetPx < other.itemOffsetPx)
}

data class TailViewport(
    val totalItems: Int,
    val firstVisibleIndex: Int,
    val firstVisibleOffsetPx: Int,
    val lastVisibleIndex: Int,
    val lastVisibleOffsetPx: Int,
    val lastVisibleSizePx: Int,
    val viewportEndOffsetPx: Int,
    val bottomContentPaddingPx: Int,
    val isScrollInProgress: Boolean,
    val atBottom: Boolean,
) {
    val anchor: TailAnchor get() = TailAnchor(firstVisibleIndex, firstVisibleOffsetPx)
    val tailIndex: Int get() = totalItems - 1

    fun pinToTail(): TailPin? {
        if (totalItems <= 0) return null
        val tail = tailIndex
        if (lastVisibleIndex < tail) return TailPin(index = tail, offsetPx = PIN_TO_END_PX)
        if (lastVisibleIndex > tail) return null
        val contentEndPx = viewportEndOffsetPx - bottomContentPaddingPx
        val hidden = lastVisibleOffsetPx + lastVisibleSizePx - contentEndPx
        if (hidden <= 0) return null
        // When the tail item itself is taller than the viewport or near the end,
        // requesting its exact end ensures we never stall a few pixels short.
        return TailPin(index = firstVisibleIndex, offsetPx = firstVisibleOffsetPx + hidden)
    }
}

data class TailPin(val index: Int, val offsetPx: Int)

const val PIN_TO_END_PX = 1 shl 24

data class TailSnapshot(
    val transcriptRows: Int,
    val viewport: TailViewport,
    val poke: Long = 0L,
    val contentRevision: Long = 0L,
)

data class TailDecision(
    val following: Boolean,
    val unseenRows: Int,
    val pin: TailPin?,
)

internal fun freshRowKeysAfter(
    previous: Collection<String>,
    added: Collection<String>,
    max: Int,
): Set<String> {
    require(max > 0) { "max must be positive, was $max" }
    if (added.isEmpty()) return LinkedHashSet(previous)
    val next = LinkedHashSet<String>(previous)
    next += added
    while (next.size > max) next.remove(next.first())
    return next
}

/**
 * Counts how many visible display rows were appended strictly AFTER [lastSeenTailKey].
 */
internal fun countRowsAfterTailKey(rowKeys: List<String>, lastSeenTailKey: String?): Int {
    if (rowKeys.isEmpty() || lastSeenTailKey.isNullOrEmpty()) return 0
    val idx = rowKeys.lastIndexOf(lastSeenTailKey)
    if (idx < 0) return 0
    return (rowKeys.lastIndex - idx).coerceAtLeast(0)
}

/**
 * Distance-aware hysteresis rule for the floating "Scroll to top" button, independent of how
 * tall or short individual chat rows are.
 */
fun shouldShowScrollToTop(
    currentlyShown: Boolean,
    canScrollBackward: Boolean,
    firstVisibleIndex: Int,
    firstVisibleOffsetPx: Int,
    viewportHeightPx: Int,
): Boolean {
    if (!canScrollBackward) return false
    val vh = viewportHeightPx.coerceAtLeast(1)
    return if (currentlyShown) {
        firstVisibleIndex >= 2 ||
            (firstVisibleIndex == 1 && firstVisibleOffsetPx > (vh * 0.35f).toInt()) ||
            (firstVisibleIndex == 0 && firstVisibleOffsetPx > (vh * 0.45f).toInt())
    } else {
        firstVisibleIndex >= 4 ||
            (firstVisibleIndex >= 1 && firstVisibleOffsetPx > (vh * 0.65f).toInt()) ||
            (firstVisibleIndex == 0 && firstVisibleOffsetPx > (vh * 1.1f).toInt())
    }
}

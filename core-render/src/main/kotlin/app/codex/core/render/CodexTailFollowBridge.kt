package app.codex.core.render

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Compose bridge driving [TailFollow] against a [LazyListState].
 *
 * Key invariants:
 * - Single long-lived `LaunchedEffect(listState, tailFollow)` — streaming deltas NEVER cancel
 *   and restart the snapshot collector or interrupt active touch/fling physics.
 * - Pins to the **true bottom pixel** of the tail row rather than `scrollToItem(last, 0)`.
 * - Releases immediately on user upward drag and surfaces [showJumpToBottom].
 * - Never yanks the viewport when expanding/collapsing a card in place ([holdOnLocalToggle]).
 * - Provides pixel-exact above-viewport height compensation ([compensateAboveViewport]) when
 *   offscreen Mermaid/MathJax/SVG/image blocks resolve asynchronously above the reader's gaze.
 */
@Stable
class CodexTailFollowController(
    private val listState: LazyListState,
    private val scope: CoroutineScope,
    private val tailFollow: TailFollow,
) {
    var following: Boolean by mutableStateOf(tailFollow.following)
        internal set

    var unseenRows: Int by mutableIntStateOf(0)
        internal set

    var showJumpToBottom: Boolean by mutableStateOf(false)
        internal set

    var showJumpToTop: Boolean by mutableStateOf(false)
        internal set

    internal var liveRows: Int by mutableIntStateOf(0)
    internal var liveRevision: Long by mutableLongStateOf(0L)
    internal var pokeCounter: Long by mutableLongStateOf(0L)
        private set

    internal var viewportTopInWindowPx: Float by mutableFloatStateOf(Float.NaN)

    fun reArmAndJumpToBottom(totalItems: Int) {
        tailFollow.reArm()
        following = true
        unseenRows = 0
        showJumpToBottom = false
        pokeCounter++
        if (totalItems > 0) {
            scope.launch {
                runCatching {
                    listState.scrollToItem(totalItems - 1, PIN_TO_END_PX)
                }
            }
        }
    }

    fun jumpToTop() {
        tailFollow.pause()
        following = false
        scope.launch {
            runCatching {
                listState.animateScrollToItem(0, 0)
            }
        }
    }

    fun holdOnLocalToggle() {
        tailFollow.holdOnLocalLayoutToggle()
        following = false
    }

    /**
     * Synchronous, zero-jank pixel compensation when a rich block positioned above the viewport's
     * top edge changes height while the user is reading further down the transcript.
     */
    fun compensateAboveViewport(blockBottomInWindowPx: Float, deltaHeightPx: Int) {
        if (deltaHeightPx == 0) return
        if (following || listState.isScrollInProgress) return
        val topY = viewportTopInWindowPx
        if (topY.isNaN()) return
        // Only compensate blocks whose bottom edge was above the visible viewport top.
        if (blockBottomInWindowPx <= topY + 12f) {
            runCatching {
                listState.dispatchRawDelta(deltaHeightPx.toFloat())
            }
        }
    }
}

/**
 * Tracks the LazyColumn's top window Y coordinate so [CodexTailFollowController.compensateAboveViewport]
 * knows precisely which async-resizing blocks lie above the reader's viewport.
 */
fun Modifier.trackViewportTop(controller: CodexTailFollowController): Modifier =
    this.onGloballyPositioned { coords ->
        if (coords.isAttached) {
            controller.viewportTopInWindowPx = coords.positionInWindow().y
        }
    }

/**
 * Prevents 2D gesture fighting between horizontally scrollable rich blocks (wide GFM tables,
 * CSV grids, code blocks, diffs) and the outer vertical transcript `LazyColumn`:
 * - Purely/predominantly vertical drags pass straight through to the outer `LazyColumn`.
 * - Predominantly horizontal drags consume stray micro-vertical jitter so the list doesn't wobble
 *   while panning a wide table or code block horizontally.
 */
@Composable
fun Modifier.horizontalScrollAxisLock(): Modifier {
    val connection = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput) {
                    val ax = abs(available.x)
                    val ay = abs(available.y)
                    // When dragging clearly horizontally (ratio > 1.6x), absorb tiny vertical tremor
                    // so the parent LazyColumn doesn't jitter vertically while panning wide content.
                    if (ax > 2f && ax > ay * 1.6f && ay > 0f) {
                        return Offset(0f, available.y)
                    }
                }
                return Offset.Zero
            }
        }
    }
    return this.nestedScroll(connection)
}

@Composable
fun rememberCodexTailFollow(
    listState: LazyListState,
    transcriptRows: Int,
    contentRevision: Long,
    threadKey: String?,
): CodexTailFollowController {
    val scope = rememberCoroutineScope()
    val tailFollow = remember(threadKey) { TailFollow(initiallyFollowing = true) }
    val controller = remember(listState, tailFollow) {
        CodexTailFollowController(listState = listState, scope = scope, tailFollow = tailFollow)
    }

    // Update Compose snapshot states without cancelling the single LaunchedEffect collector below.
    controller.liveRows = transcriptRows
    controller.liveRevision = contentRevision

    LaunchedEffect(listState, tailFollow) {
        snapshotFlow {
            val layout = listState.layoutInfo
            val visible = layout.visibleItemsInfo
            val lastVisible = visible.lastOrNull()
            val total = layout.totalItemsCount
            val viewportEnd = layout.viewportEndOffset
            val bottomPad = layout.afterContentPadding
            val contentEnd = viewportEnd - bottomPad
            val atBottom = when {
                total <= 0 -> true
                lastVisible == null -> false
                lastVisible.index < total - 1 -> false
                else -> (lastVisible.offset + lastVisible.size) <= (contentEnd + 24)
            }
            TailSnapshot(
                transcriptRows = controller.liveRows,
                viewport = TailViewport(
                    totalItems = total,
                    firstVisibleIndex = listState.firstVisibleItemIndex,
                    firstVisibleOffsetPx = listState.firstVisibleItemScrollOffset,
                    lastVisibleIndex = lastVisible?.index ?: -1,
                    lastVisibleOffsetPx = lastVisible?.offset ?: 0,
                    lastVisibleSizePx = lastVisible?.size ?: 0,
                    viewportEndOffsetPx = viewportEnd,
                    bottomContentPaddingPx = bottomPad,
                    isScrollInProgress = listState.isScrollInProgress,
                    atBottom = atBottom,
                ),
                poke = controller.pokeCounter,
                contentRevision = controller.liveRevision,
            )
        }.collect { snap ->
            val decision = tailFollow.onSnapshot(snap)
            controller.following = decision.following
            controller.unseenRows = decision.unseenRows
            controller.showJumpToBottom = !snap.viewport.atBottom && snap.viewport.totalItems > 0
            controller.showJumpToTop = shouldShowScrollToTop(
                currentlyShown = controller.showJumpToTop,
                canScrollBackward = listState.canScrollBackward,
                firstVisibleIndex = snap.viewport.firstVisibleIndex,
                firstVisibleOffsetPx = snap.viewport.firstVisibleOffsetPx,
                viewportHeightPx = snap.viewport.viewportEndOffsetPx,
            )
            val pin = decision.pin
            if (pin != null) {
                runCatching {
                    listState.scrollToItem(pin.index, pin.offsetPx)
                }
            }
        }
    }

    return controller
}

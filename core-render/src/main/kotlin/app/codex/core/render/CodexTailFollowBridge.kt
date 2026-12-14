package app.codex.core.render

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Compose bridge driving [TailFollow] against a [LazyListState].
 *
 * Solves tall-message streaming auto-scroll:
 * - Pins to the **true bottom pixel** of the tail row rather than `scrollToItem(last, 0)`.
 * - Releases immediately when the user drags/flicks upward and surfaces [showJumpToBottom].
 * - Never yanks the viewport when expanding/collapsing a card in place ([holdOnLocalToggle]).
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

    internal var pokeCounter: Long by mutableLongStateOf(0L)
        private set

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
    }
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

    LaunchedEffect(listState, tailFollow, transcriptRows, contentRevision, controller.pokeCounter) {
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
                transcriptRows = transcriptRows,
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
                contentRevision = contentRevision,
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

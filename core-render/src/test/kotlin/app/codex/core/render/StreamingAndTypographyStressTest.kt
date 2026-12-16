package app.codex.core.render

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamingAndTypographyStressTest {

    @Test
    fun streamingMarkdownSplitterKeepsSettledPrefixKeysImmutableAcrossTokenStream() {
        val fullDoc = """
            # Architecture Overview

            Intro paragraph with `inline_code` and **bold** text across lines
            that continues smoothly.

            ```kotlin
            fun stream(tokens: Sequence<String>): Int {
                return tokens.count()
            }
            ```

            - First list item
            - Second list item

              Indented continuation paragraph inside list.
            - Third list item

            | Column A | Column B |
            | --- | ---: |
            | Alpha | 42 |
            | Beta | 99 |

            $$
            \int_0^\infty e^{-x^2}\,dx = \frac{\sqrt{\pi}}{2}
            $$

            Final summary paragraph after all rich blocks.
        """.trimIndent()

        // Feed progressively in 7-character chunks simulating high-speed SSE delta streaming.
        var previousSettledKeys = emptyList<String>()
        var previousSettledRaw = emptyList<String>()
        var step = 7
        var cursor = 1
        while (cursor <= fullDoc.length) {
            val prefix = fullDoc.substring(0, cursor)
            val split = StreamingMarkdownSplitter.split(prefix, streaming = true)

            // Every previously settled prefix slice MUST remain at the exact same index with
            // the exact same stableKey and raw content so Compose skips recomposing it!
            assertTrue(
                "Settled block count shrank at cursor=$cursor: prev=${previousSettledKeys.size}, now=${split.settledBlocks.size}",
                split.settledBlocks.size >= previousSettledKeys.size,
            )
            for (i in previousSettledKeys.indices) {
                assertEquals(
                    "Settled key mutated at block=$i cursor=$cursor",
                    previousSettledKeys[i],
                    split.settledBlocks[i].stableKey,
                )
                assertEquals(
                    "Settled raw mutated at block=$i cursor=$cursor",
                    previousSettledRaw[i],
                    split.settledBlocks[i].raw,
                )
            }
            previousSettledKeys = split.settledBlocks.map { it.stableKey }
            previousSettledRaw = split.settledBlocks.map { it.raw }
            cursor = if (cursor < fullDoc.length && cursor + step > fullDoc.length) fullDoc.length else cursor + step
        }

        // Settled non-streaming result must have zero activeTail and preserve all rich block flags.
        val finalSplit = StreamingMarkdownSplitter.split(fullDoc, streaming = false)
        assertEquals("", finalSplit.activeTail)
        assertFalse(finalSplit.hasUnclosedFence)
        assertFalse(finalSplit.hasUnclosedMath)
        assertTrue(finalSplit.settledBlocks.any { it.isFenced })
        assertTrue(finalSplit.settledBlocks.any { it.isTable })
        assertTrue(finalSplit.settledBlocks.any { it.isDisplayMath })
        // Prefix keys established while streaming must match the final settled keys.
        for (i in previousSettledKeys.indices) {
            assertEquals(previousSettledKeys[i], finalSplit.settledBlocks[i].stableKey)
        }
    }

    @Test
    fun stabilizeStreamingTailBalancesUnclosedFencesAndInlineBackticksSafely() {
        val unclosedCode = "```rust\nfn main() {\n    println!(\"hi\");"
        val stabilizedCode = StreamingMarkdownSplitter.stabilizeStreamingTail(unclosedCode)
        assertTrue(stabilizedCode.endsWith("\n```"))

        val unclosedTilde = "~~~~python\nx = 1\n"
        val stabilizedTilde = StreamingMarkdownSplitter.stabilizeStreamingTail(unclosedTilde)
        assertTrue(stabilizedTilde.endsWith("~~~~"))

        val unclosedInline = "Call `CodexStateReducer.onNotifications"
        assertEquals("$unclosedInline`", StreamingMarkdownSplitter.stabilizeStreamingTail(unclosedInline))

        val alreadyClosed = "Call `CodexStateReducer` now"
        assertEquals(alreadyClosed, StreamingMarkdownSplitter.stabilizeStreamingTail(alreadyClosed))

        val trailingBareTick = "Typing `"
        assertEquals(trailingBareTick, StreamingMarkdownSplitter.stabilizeStreamingTail(trailingBareTick))
    }

    @Test
    fun tailFollowHoldsPositionAcrossExpandCollapseAndUpwardDragDuringHeavyStreaming() {
        val tf = TailFollow(initiallyFollowing = true)

        // Initial settled bottom state.
        val d0 = tf.onSnapshot(
            TailSnapshot(
                transcriptRows = 10,
                viewport = TailViewport(
                    totalItems = 10,
                    firstVisibleIndex = 7,
                    firstVisibleOffsetPx = 0,
                    lastVisibleIndex = 9,
                    lastVisibleOffsetPx = 700,
                    lastVisibleSizePx = 300,
                    viewportEndOffsetPx = 1000,
                    bottomContentPaddingPx = 0,
                    isScrollInProgress = false,
                    atBottom = true,
                ),
                contentRevision = 1L,
            ),
        )
        assertTrue(d0.following)
        assertNull(d0.pin)

        // User expands a reasoning/diff card mid-stream -> holdOnLocalLayoutToggle().
        tf.holdOnLocalLayoutToggle()

        // 50 streaming deltas arrive and grow the tail row below viewport; viewport MUST stay held
        // and NEVER emit a pin that yanks the reader away from the card they just opened.
        for (rev in 2L..51L) {
            val d = tf.onSnapshot(
                TailSnapshot(
                    transcriptRows = 10 + (rev.toInt() / 10),
                    viewport = TailViewport(
                        totalItems = 10 + (rev.toInt() / 10),
                        firstVisibleIndex = 7,
                        firstVisibleOffsetPx = 0,
                        lastVisibleIndex = 9,
                        lastVisibleOffsetPx = 700,
                        lastVisibleSizePx = 300 + rev.toInt() * 40,
                        viewportEndOffsetPx = 1000,
                        bottomContentPaddingPx = 0,
                        isScrollInProgress = false,
                        atBottom = false,
                    ),
                    contentRevision = rev,
                ),
            )
            assertFalse("Must stay held at rev=$rev", d.following)
            assertNull("Must never yank viewport back to bottom while held at rev=$rev", d.pin)
        }

        // User explicitly taps Jump-to-Bottom -> reArm() immediately resumes pinning.
        tf.reArm()
        val reArmed = tf.onSnapshot(
            TailSnapshot(
                transcriptRows = 15,
                viewport = TailViewport(
                    totalItems = 15,
                    firstVisibleIndex = 7,
                    firstVisibleOffsetPx = 0,
                    lastVisibleIndex = 9,
                    lastVisibleOffsetPx = 700,
                    lastVisibleSizePx = 2300,
                    viewportEndOffsetPx = 1000,
                    bottomContentPaddingPx = 0,
                    isScrollInProgress = false,
                    atBottom = false,
                ),
                contentRevision = 52L,
            ),
        )
        assertTrue(reArmed.following)
        assertNotNull(reArmed.pin)
        assertEquals(14, reArmed.pin?.index)

        // Now simulate upward drag from bottom -> must stay paused across 100 subsequent streaming deltas.
        val draggedUp = tf.onSnapshot(
            TailSnapshot(
                transcriptRows = 15,
                viewport = TailViewport(
                    totalItems = 15,
                    firstVisibleIndex = 5,
                    firstVisibleOffsetPx = 120,
                    lastVisibleIndex = 8,
                    lastVisibleOffsetPx = 800,
                    lastVisibleSizePx = 200,
                    viewportEndOffsetPx = 1000,
                    bottomContentPaddingPx = 0,
                    isScrollInProgress = true,
                    atBottom = false,
                ),
                contentRevision = 53L,
            ),
        )
        assertFalse(draggedUp.following)
        assertNull(draggedUp.pin)

        for (rev in 54L..153L) {
            val streamWhileReading = tf.onSnapshot(
                TailSnapshot(
                    transcriptRows = 15 + (rev.toInt() - 53) / 5,
                    viewport = TailViewport(
                        totalItems = 15 + (rev.toInt() - 53) / 5,
                        firstVisibleIndex = 5,
                        firstVisibleOffsetPx = 120,
                        lastVisibleIndex = 8,
                        lastVisibleOffsetPx = 800,
                        lastVisibleSizePx = 200,
                        viewportEndOffsetPx = 1000,
                        bottomContentPaddingPx = 0,
                        isScrollInProgress = false,
                        atBottom = false,
                    ),
                    contentRevision = rev,
                ),
            )
            assertFalse("Streaming must never re-arm follow while reading above (rev=$rev)", streamWhileReading.following)
            assertNull("Streaming must never yank user downward (rev=$rev)", streamWhileReading.pin)
        }
        assertTrue(tf.unseenRows > 0)
    }

    @Test
    fun scrollToTopHysteresisPreventsButtonFlicker() {
        assertFalse(
            shouldShowScrollToTop(
                currentlyShown = false,
                canScrollBackward = false,
                firstVisibleIndex = 10,
                firstVisibleOffsetPx = 0,
                viewportHeightPx = 1000,
            ),
        )
        assertFalse(
            shouldShowScrollToTop(
                currentlyShown = false,
                canScrollBackward = true,
                firstVisibleIndex = 2,
                firstVisibleOffsetPx = 200,
                viewportHeightPx = 1000,
            ),
        )
        assertTrue(
            shouldShowScrollToTop(
                currentlyShown = false,
                canScrollBackward = true,
                firstVisibleIndex = 4,
                firstVisibleOffsetPx = 0,
                viewportHeightPx = 1000,
            ),
        )
        // Once shown, stays visible down to index 2 (hysteresis band).
        assertTrue(
            shouldShowScrollToTop(
                currentlyShown = true,
                canScrollBackward = true,
                firstVisibleIndex = 2,
                firstVisibleOffsetPx = 0,
                viewportHeightPx = 1000,
            ),
        )
    }

    @Test
    fun classifyRichFenceRoutesAllSupportedFormatsAndRespectsConfigToggles() {
        val defaultCfg = RenderConfig()

        // Never route unfinished streaming blocks to heavy rich viewers.
        assertNull(classifyRichFence("mermaid", "flowchart TD\nA-->B", settled = false, config = defaultCfg))

        assertEquals(RichFenceKind.Mermaid, classifyRichFence("mermaid", "flowchart TD\nA-->B", settled = true, config = defaultCfg))
        assertEquals(RichFenceKind.Svg, classifyRichFence("svg", "<svg viewBox=\"0 0 10 10\"><circle cx=\"5\" cy=\"5\" r=\"4\"/></svg>", settled = true, config = defaultCfg))
        assertEquals(RichFenceKind.Html, classifyRichFence("html", "<details><summary>More</summary><p>Hi</p></details>", settled = true, config = defaultCfg))
        assertEquals(RichFenceKind.Math, classifyRichFence("latex", "\\sum_{i=1}^n i = \\frac{n(n+1)}{2}", settled = true, config = defaultCfg))
        assertEquals(RichFenceKind.Diff, classifyRichFence("diff", "@@ -1,1 +1,1 @@\n-old\n+new", settled = true, config = defaultCfg))
        assertEquals(RichFenceKind.Ansi, classifyRichFence("ansi", "\u001B[32mPASS\u001B[0m", settled = true, config = defaultCfg))
        assertEquals(RichFenceKind.Ansi, classifyRichFence("sh", "\u001B[1;31merror:\u001B[0m failed", settled = true, config = defaultCfg))
        assertEquals(RichFenceKind.Json, classifyRichFence("json", "{\"ok\":true,\"items\":[1,2]}", settled = true, config = defaultCfg))
        assertEquals(RichFenceKind.Yaml, classifyRichFence("yaml", "server:\n  port: 8080\n  tls: true", settled = true, config = defaultCfg))
        assertEquals(RichFenceKind.Xml, classifyRichFence("xml", "<manifest><application name=\"codex\"/></manifest>", settled = true, config = defaultCfg))
        assertEquals(RichFenceKind.Csv, classifyRichFence("csv", "name,score\nalice,98\nbob,87", settled = true, config = defaultCfg))
        assertEquals(RichFenceKind.Tsv, classifyRichFence("tsv", "name\tscore\nalice\t98", settled = true, config = defaultCfg))

        val jvmStack = """
            java.lang.IllegalStateException: Stream closed
                at app.codex.runtime.CodexAppServerHost.start(CodexAppServerHost.kt:120)
                at app.codex.MainActivity.onCreate(MainActivity.kt:44)
        """.trimIndent()
        assertEquals(RichFenceKind.StackTrace, classifyRichFence(null, jvmStack, settled = true, config = defaultCfg))

        // Verify user typography toggles cleanly disable each subsystem.
        val disabledCfg = RenderConfig(
            enableMathRendering = false,
            enableDiagramRendering = false,
            enableStructuredTrees = false,
            enableAnsiColors = false,
        )
        assertNull(classifyRichFence("mermaid", "flowchart TD\nA-->B", settled = true, config = disabledCfg))
        assertNull(classifyRichFence("svg", "<svg viewBox=\"0 0 10 10\"/>", settled = true, config = disabledCfg))
        assertNull(classifyRichFence("latex", "E = mc^2", settled = true, config = disabledCfg))
        assertNull(classifyRichFence("json", "{\"a\":1}", settled = true, config = disabledCfg))
        assertNull(classifyRichFence("yaml", "a: 1", settled = true, config = disabledCfg))
        assertNull(classifyRichFence("ansi", "\u001B[32mPASS\u001B[0m", settled = true, config = disabledCfg))
    }

    @Test
    fun gfmAlertMarkerStrippingAndTypographyScalingWorkCleanly() {
        assertEquals(
            "Verify credentials before deploying.",
            stripLeadingGfmAlertMarker("[!WARNING]\nVerify credentials before deploying."),
        )
        assertEquals(
            "Inline note text",
            stripLeadingGfmAlertMarker("[!note] Inline note text"),
        )
        assertEquals(
            "Regular blockquote stays untouched.",
            stripLeadingGfmAlertMarker("Regular blockquote stays untouched."),
        )

        val base = RenderStyle.DefaultDark
        val scaled = base.withTypography(
            RenderConfig(
                fontScale = 1.2f,
                codeFontScale = 1.15f,
                lineSpacingMultiplier = 1.15f,
                paragraphSpacingDp = 12f,
            ),
        )
        assertTrue(scaled.bodyFontSize.value > base.bodyFontSize.value)
        assertTrue(scaled.codeFontSize.value > base.codeFontSize.value)
        assertTrue(scaled.bodyLineHeight.value > base.bodyLineHeight.value)
        assertTrue(scaled.codeLineHeight.value > base.codeLineHeight.value)
    }

    @Test
    fun ansiCacheRendersSgr256TrueColorInverseAndOsc8Hyperlinks() {
        val style = RenderStyle.DefaultDark
        val raw = "\u001B[1;32mOK\u001B[0m \u001B[38;5;208mOrange\u001B[0m \u001B[38;2;10;20;30mRGB\u001B[0m \u001B]8;;https://openai.com\u001B\\Docs\u001B]8;;\u001B\\"
        val annotated = AnsiAnnotatedCache.render(raw, style)
        assertEquals("OK Orange RGB Docs", annotated.text)
        assertTrue("Expected styled ANSI spans", annotated.spanStyles.size >= 3)
        assertEquals(1, annotated.getLinkAnnotations(0, annotated.length).size)

        // Theme-adaptive color calibration keeps dark-blue / light-yellow readable on dark vs light themes.
        val darkBlue = AnsiAnnotatedCache.resolveRgb(0x000080, isDark = true)
        val lightBlue = AnsiAnnotatedCache.resolveRgb(0x000080, isDark = false)
        assertNotEquals(darkBlue, lightBlue)
    }
}

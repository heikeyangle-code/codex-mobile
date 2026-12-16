package app.codex.core.terminal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CodexNotificationPolicyTest {

    @Test
    fun foregroundSuppressionOnlySuppressesExactActiveThreadOnChatStage() {
        // Backgrounded -> always alert when pref enabled
        assertTrue(
            CodexNotificationPolicy.shouldPostAlert(
                appInForeground = false,
                viewingChatStage = true,
                activeVisibleThreadId = "thr_1",
                eventThreadId = "thr_1",
                userPrefEnabled = true,
            ),
        )
        // Foreground on exact same thread in Chat -> suppress noisy heads-up
        assertFalse(
            CodexNotificationPolicy.shouldPostAlert(
                appInForeground = true,
                viewingChatStage = true,
                activeVisibleThreadId = "thr_1",
                eventThreadId = "thr_1",
                userPrefEnabled = true,
            ),
        )
        // Foreground on Chat viewing a DIFFERENT thread -> alert!
        assertTrue(
            CodexNotificationPolicy.shouldPostAlert(
                appInForeground = true,
                viewingChatStage = true,
                activeVisibleThreadId = "thr_2",
                eventThreadId = "thr_1",
                userPrefEnabled = true,
            ),
        )
        // Foreground on Settings / Workbench -> alert!
        assertTrue(
            CodexNotificationPolicy.shouldPostAlert(
                appInForeground = true,
                viewingChatStage = false,
                activeVisibleThreadId = "thr_1",
                eventThreadId = "thr_1",
                userPrefEnabled = true,
            ),
        )
        // User disabled preference -> never alert
        assertFalse(
            CodexNotificationPolicy.shouldPostAlert(
                appInForeground = false,
                viewingChatStage = false,
                activeVisibleThreadId = null,
                eventThreadId = "thr_1",
                userPrefEnabled = false,
            ),
        )
    }

    @Test
    fun destructiveCommandLockscreenGuardBlocksUnsafeQuickApprove() {
        val destructive = listOf(
            "rm -rf /root/projects/app",
            "git push origin main --force",
            "git push -f origin main",
            "git reset --hard HEAD~5",
            "dd if=/dev/zero of=/tmp/img bs=1M",
            "mkfs.ext4 /dev/sda1",
            "psql -c 'DROP TABLE users;'",
            "chmod -R 777 /root",
        )
        for (cmd in destructive) {
            assertTrue("Expected destructive: $cmd", CodexNotificationPolicy.isDestructiveCommand(cmd))
            assertEquals(
                CodexNotificationPolicy.ApprovalActionMode.ReviewAndDecline,
                CodexNotificationPolicy.actionModeForApproval(
                    CodexNotificationPolicy.ApprovalCategory.CommandExecution,
                    cmd,
                ),
            )
        }

        val safe = listOf(
            "git status",
            "./gradlew :app:testDebugUnitTest",
            "ls -la src/",
            "npm test",
        )
        for (cmd in safe) {
            assertFalse("Expected safe: $cmd", CodexNotificationPolicy.isDestructiveCommand(cmd))
            assertEquals(
                CodexNotificationPolicy.ApprovalActionMode.ApproveAndDecline,
                CodexNotificationPolicy.actionModeForApproval(
                    CodexNotificationPolicy.ApprovalCategory.CommandExecution,
                    cmd,
                ),
            )
        }
    }

    @Test
    fun interactiveApprovalCategoriesRequireInAppReview() {
        assertEquals(
            CodexNotificationPolicy.ApprovalActionMode.ApproveAndDecline,
            CodexNotificationPolicy.actionModeForApproval(CodexNotificationPolicy.ApprovalCategory.FileChange, null),
        )
        assertEquals(
            CodexNotificationPolicy.ApprovalActionMode.ReviewOnly,
            CodexNotificationPolicy.actionModeForApproval(CodexNotificationPolicy.ApprovalCategory.Permissions, null),
        )
        assertEquals(
            CodexNotificationPolicy.ApprovalActionMode.ReviewOnly,
            CodexNotificationPolicy.actionModeForApproval(CodexNotificationPolicy.ApprovalCategory.UserInput, null),
        )
        assertEquals(
            CodexNotificationPolicy.ApprovalActionMode.ReviewOnly,
            CodexNotificationPolicy.actionModeForApproval(CodexNotificationPolicy.ApprovalCategory.McpElicitation, null),
        )
        assertEquals(
            CodexNotificationPolicy.ApprovalActionMode.ReviewOnly,
            CodexNotificationPolicy.actionModeForApproval(CodexNotificationPolicy.ApprovalCategory.DynamicToolCall, null),
        )
    }

    @Test
    fun notificationIdsLiveInDisjointRangesPerChannel() {
        val approvalId = CodexNotificationPolicy.approvalNotificationId("n:42")
        val turnId = CodexNotificationPolicy.turnResultNotificationId("thr_abc")
        val bgId = CodexNotificationPolicy.backgroundTaskNotificationId("term:1")

        assertTrue(approvalId in 4200..4499)
        assertTrue(turnId in 4500..4799)
        assertTrue(bgId in 4810..4999)
        assertNotEquals(CodexNotificationPolicy.ID_LIVE_ENGINE, approvalId)
        assertNotEquals(CodexNotificationPolicy.ID_ENGINE_DISCONNECTED, turnId)
    }

    @Test
    fun durationFormattingCoversSecondsMinutesAndHours() {
        assertEquals("0s", CodexNotificationPolicy.formatDurationShort(0L))
        assertEquals("14s", CodexNotificationPolicy.formatDurationShort(14_200L))
        assertEquals("2m 5s", CodexNotificationPolicy.formatDurationShort(125_000L))
        assertEquals("1h 2m", CodexNotificationPolicy.formatDurationShort(3_720_000L))
    }
}

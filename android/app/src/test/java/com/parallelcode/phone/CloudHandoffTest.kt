package com.parallelcode.phone

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudHandoffTest {
    @Test
    fun readsAnAvailableHandoff() {
        val json = JSONObject(
            """{"available":true,"prompt":"Continue this task: Fix login","branchName":"task/fix-login","canPush":true}""",
        )
        assertEquals(
            CloudHandoff(true, "Continue this task: Fix login", "task/fix-login", true),
            parseCloudHandoff(json),
        )
    }

    @Test
    fun readsUncommittedChangesPromptsAndSessionUrl() {
        val json = JSONObject(
            """
            {
              "available": true,
              "prompt": "Default prompt",
              "branchName": "task/fix-login",
              "canPush": true,
              "uncommitted": {"count": 3, "untracked": 1, "paths": ["a.ts", "b.ts"]},
              "prompts": {"committing": "Committing prompt", "leavingBehind": "Leaving behind prompt"},
              "sessionUrl": "https://claude.ai/code/session-123"
            }
            """.trimIndent(),
        )
        val parsed = parseCloudHandoff(json)
        assertEquals(CloudUncommitted(count = 3, untracked = 1, paths = listOf("a.ts", "b.ts")), parsed.uncommitted)
        assertEquals(CloudPrompts("Committing prompt", "Leaving behind prompt"), parsed.prompts)
        assertEquals("https://claude.ai/code/session-123", parsed.sessionUrl)
    }

    @Test
    fun dropsUnsafeSessionUrlsAndZeroUncommittedCounts() {
        val json = JSONObject(
            """
            {
              "available": true,
              "prompt": "Continue",
              "branchName": "task/x",
              "canPush": true,
              "uncommitted": {"count": 0, "untracked": 0, "paths": []},
              "sessionUrl": "javascript:alert(1)"
            }
            """.trimIndent(),
        )
        val parsed = parseCloudHandoff(json)
        assertNull(parsed.uncommitted)
        assertNull(parsed.sessionUrl)
    }

    @Test
    fun formatsUncommittedLabelLikeDesktop() {
        assertEquals(
            "3 uncommitted changed files (a.ts, b.ts, …), 1 of them new",
            uncommittedLabel(CloudUncommitted(count = 3, untracked = 1, paths = listOf("a.ts", "b.ts"))),
        )
        assertEquals(
            "1 uncommitted changed file (a.ts), a new file",
            uncommittedLabel(CloudUncommitted(count = 1, untracked = 1, paths = listOf("a.ts"))),
        )
        assertEquals(
            "2 uncommitted changed files (a.ts, b.ts), all new",
            uncommittedLabel(CloudUncommitted(count = 2, untracked = 2, paths = listOf("a.ts", "b.ts"))),
        )
        assertEquals(
            "2 uncommitted changed files (a.ts, b.ts)",
            uncommittedLabel(CloudUncommitted(count = 2, untracked = 0, paths = listOf("a.ts", "b.ts"))),
        )
    }

    @Test
    fun defaultCommitLeavesUntrackedFilesOutAndSwitchesPrompt() {
        val trackedOnly = CloudUncommitted(count = 2, untracked = 0, paths = listOf("a.ts", "b.ts"))
        val withNew = CloudUncommitted(count = 2, untracked = 1, paths = listOf("a.ts", "new.ts"))
        assertTrue(defaultCloudCommit(trackedOnly))
        assertFalse(defaultCloudCommit(withNew))

        val handoff = CloudHandoff(
            available = true,
            prompt = "Fallback",
            branchName = "task/x",
            canPush = true,
            uncommitted = trackedOnly,
            prompts = CloudPrompts(committing = "With commit", leavingBehind = "Without commit"),
        )
        assertEquals("With commit", defaultCloudPrompt(handoff, push = true, commit = true))
        assertEquals("Without commit", defaultCloudPrompt(handoff, push = true, commit = false))
        assertEquals("Without commit", defaultCloudPrompt(handoff, push = false, commit = true))
    }

    @Test
    fun keepsTheDesktopReasonWhenUnavailable() {
        val json = JSONObject("""{"available":false,"reason":"Only Claude Code tasks outside Docker can continue in the cloud."}""")
        assertEquals("Only Claude Code tasks outside Docker can continue in the cloud.", parseCloudHandoff(json).reason)
    }

    @Test
    fun readsAnUnknownAnswerAsUnavailable() {
        val handoff = parseCloudHandoff(JSONObject("{}"))
        assertFalse(handoff.available)
        assertEquals("This task cannot continue in the cloud.", handoff.reason)
    }
}

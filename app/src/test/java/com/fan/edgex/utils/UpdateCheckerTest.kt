package com.fan.edgex.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateCheckerTest {

    @Test
    fun parseMarkdownHeading_allowsIndentedHeadings() {
        assertEquals(2 to "🔧 修复与优化", UpdateChecker.parseMarkdownHeading("  ## 🔧 修复与优化"))
    }

    @Test
    fun parseMarkdownHeading_rejectsIndentedCodeBlockHeading() {
        assertNull(UpdateChecker.parseMarkdownHeading("    ## Not a heading"))
    }

    @Test
    fun checkInterval_is48Hours() {
        assertEquals(48L * 60L * 60L * 1000L, UpdateChecker.CHECK_INTERVAL_MS)
    }

    @Test
    fun shouldRunBackgroundCheck_respects48hCooldownAndRetryBackoff() {
        val interval = UpdateChecker.CHECK_INTERVAL_MS
        val now = 10_000_000_000L

        assertTrue(UpdateChecker.shouldRunBackgroundCheck(now, lastCheckMs = 0L, nextRetryMs = 0L))
        assertFalse(UpdateChecker.shouldRunBackgroundCheck(now, lastCheckMs = now - interval + 1, nextRetryMs = 0L))
        assertTrue(UpdateChecker.shouldRunBackgroundCheck(now, lastCheckMs = now - interval, nextRetryMs = 0L))

        // Retry backoff blocks even when lastCheck is old
        assertFalse(UpdateChecker.shouldRunBackgroundCheck(now, lastCheckMs = 0L, nextRetryMs = now + 1000L))
        assertTrue(UpdateChecker.shouldRunBackgroundCheck(now, lastCheckMs = 0L, nextRetryMs = now))
    }

    @Test
    fun shouldNotifyRelease_deduplicatesSkippedAndAlreadyNotifiedVersions() {
        assertTrue(
            UpdateChecker.shouldNotifyRelease(
                releaseTag = "v2.2.0",
                releaseVersion = "2.2.0",
                currentVersion = "2.1.2",
                skippedTag = null,
                lastNotifiedTag = null,
            ),
        )
        // Same version already notified -> suppress repeat notification
        assertFalse(
            UpdateChecker.shouldNotifyRelease(
                releaseTag = "v2.2.0",
                releaseVersion = "2.2.0",
                currentVersion = "2.1.2",
                skippedTag = null,
                lastNotifiedTag = "v2.2.0",
            ),
        )
        // Newer version after previous notification -> notify again
        assertTrue(
            UpdateChecker.shouldNotifyRelease(
                releaseTag = "v2.2.1",
                releaseVersion = "2.2.1",
                currentVersion = "2.1.2",
                skippedTag = null,
                lastNotifiedTag = "v2.2.0",
            ),
        )
        // Skipped version -> suppress
        assertFalse(
            UpdateChecker.shouldNotifyRelease(
                releaseTag = "v2.2.0",
                releaseVersion = "2.2.0",
                currentVersion = "2.1.2",
                skippedTag = "v2.2.0",
                lastNotifiedTag = null,
            ),
        )
        // Not newer than current -> suppress
        assertFalse(
            UpdateChecker.shouldNotifyRelease(
                releaseTag = "v2.1.2",
                releaseVersion = "2.1.2",
                currentVersion = "2.1.2",
                skippedTag = null,
                lastNotifiedTag = null,
            ),
        )
    }

    @Test
    fun shouldNotifyDexUpdate_deduplicatesCaseInsensitively() {
        assertTrue(UpdateChecker.shouldNotifyDexUpdate("a1b2c3d4", null))
        assertFalse(UpdateChecker.shouldNotifyDexUpdate("a1b2c3d4", "A1B2C3D4"))
        assertTrue(UpdateChecker.shouldNotifyDexUpdate("deadbeef", "a1b2c3d4"))
        assertFalse(UpdateChecker.shouldNotifyDexUpdate("", null))
    }

    @Test
    fun summarizeMarkdownForNotification_stripsFormattingAndTruncates() {
        val md = """
            ## New Features
            - Added **background** `update` notifications
            - See [changelog](https://github.com/fcmfcm1999/EdgeX/releases)
        """.trimIndent()
        val summary = UpdateChecker.summarizeMarkdownForNotification(md, maxLength = 240)
        assertEquals(
            "New Features\n• Added background update notifications\n• See changelog",
            summary,
        )
        val short = UpdateChecker.summarizeMarkdownForNotification(md, maxLength = 20)
        assertTrue(short.endsWith("…"))
        assertTrue(short.length <= 20)
    }

    @Test
    fun isAllowedReleaseUrl_onlyAllowsEdgeXGitHubRepo() {
        assertTrue(UpdateChecker.isAllowedReleaseUrl("https://github.com/fcmfcm1999/EdgeX/releases/tag/v2.2.0"))
        assertFalse(UpdateChecker.isAllowedReleaseUrl("https://evil.example.com/EdgeX"))
        assertFalse(UpdateChecker.isAllowedReleaseUrl("javascript:alert(1)"))
    }
}

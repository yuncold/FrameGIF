// Copyright © 2026 yuncold
// SPDX-License-Identifier: GPL-3.0-only

package com.yuncold.framegif.ui

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReleaseCheckTest {
    @Test fun disablingAutomaticChecksSurvivesRestartAndManualStillWorks() = runBlocking {
        var saved = true
        var requests = 0
        fun launchApp() = UpdateChecks(this, "1.0.3", saved, { saved = it }) {
            requests++
            "v1.0.4"
        }
        val first = launchApp()
        yield()
        assertEquals(1, requests)
        assertTrue(first.state.announce)
        first.setAutomatic(false)
        assertFalse(saved)
        assertFalse(first.state.announce)
        val offline = launchApp()
        yield()
        assertEquals(1, requests)
        assertFalse(offline.state.automatic)
        assertEquals(ProjectUrl, offline.state.projectTarget)
        offline.checkNow()
        offline.checkNow()
        yield()
        assertEquals(2, requests)
        assertEquals("v1.0.4", offline.state.available)
        assertEquals(LatestUrl, offline.state.projectTarget)
        assertFalse(offline.state.announce)
        assertFalse(offline.state.automatic)
        offline.setAutomatic(true)
        val enabled = launchApp()
        yield()
        assertEquals(3, requests)
        assertTrue(enabled.state.announce)
        enabled.consume()
        assertFalse(enabled.state.announce)
        assertEquals(LatestUrl, enabled.state.projectTarget)
    }

    @Test fun disablingDuringStartupIgnoresLateResults() = runBlocking {
        val pending = CompletableDeferred<String>()
        val checks = UpdateChecks(this, "1.0.3", true, {}) { pending.await() }
        yield()
        assertTrue(checks.state.checking)
        checks.setAutomatic(false)
        pending.complete("v1.0.4")
        yield()
        assertEquals(UpdateState(automatic = false), checks.state)
        assertEquals(ProjectUrl, checks.state.projectTarget)
    }

    @Test fun manualFailureLeavesTheProjectLinkAvailable() = runBlocking {
        val checks = UpdateChecks(this, "1.0.3", false, {}) { throw java.io.IOException() }
        checks.checkNow()
        yield()
        assertEquals(ProjectUrl, checks.state.projectTarget)
        assertFalse(checks.state.checking)
        assertFalse(checks.state.automatic)
        assertTrue(checks.state.feedback.orEmpty().isNotBlank())
    }

    @Test fun compareNumericVersionsAndDevBase() {
        assertTrue(newerVersion("1.0.9-dev.1", "v1.0.10"))
        assertTrue(newerVersion("1.9.9", "1.10.0"))
        assertTrue(newerVersion("1.12.12", "v2.0.0"))
        assertFalse(newerVersion("1.0.2-dev.1", "v1.0.2"))
        assertFalse(newerVersion("1.1.0", "v1.0.99"))
        assertFalse(newerVersion("1.0.2", "v1.0.3-beta"))
        assertFalse(newerVersion("", "v2.0.0"))
    }

    @Test fun acceptOnlyStableTagsAtTheProject() {
        assertEquals("v1.0.2", releaseTag("$ProjectUrl/releases/tag/v1.0.2"))
        assertEquals("1.0.3", releaseTag("/yuncold/FrameGIF/releases/tag/1.0.3"))
        for (url in listOf("https://example.org/yuncold/FrameGIF/releases/tag/v2.0.0",
            "$ProjectUrl/releases/tag/v1.1.0?x=y", "$ProjectUrl/releases/tag/v2.0.0-rc1",
            "/someone/FrameGIF/releases/tag/v3.1.0", "$ProjectUrl/releases/tag/2147483648.0.1")) {
            assertNull(url, releaseTag(url))
        }
    }

    @Test fun startupIsSilentForEqualOlderAndFailedRequests() {
        for (tag in listOf("v1.0.2", "v1.0.1", null)) {
            assertEquals(UpdateState(), UpdateState(checking = true).checked(tag, "1.0.2-dev.1", manual = false))
        }
    }

    @Test fun pillExpiresIndependentlyOfBadge() {
        val found = UpdateState().checked("v1.0.3", "1.0.2", manual = false)
        assertTrue(found.announce)
        val seen = found.copy(announce = false)
        assertEquals("v1.0.3", seen.available)
        assertEquals(seen, seen.checked("v1.0.3", "1.0.2", manual = true))
        val failed = seen.checked(null, "1.0.2", manual = true)
        assertEquals("v1.0.3", failed.available)
        assertFalse(failed.announce)
        assertTrue(failed.feedback.orEmpty().isNotBlank())
        val current = failed.checked("v1.0.3", "1.0.3", manual = true)
        assertNull(current.available)
        assertFalse(current.announce)
        assertEquals("已是最新版本", current.feedback)
    }
}

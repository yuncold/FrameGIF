// Copyright © 2026 yuncold
// SPDX-License-Identifier: GPL-3.0-only

package com.yuncold.framegif.engine

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class ProbeCacheTest {
    private val file = FileStamp(10, 42, 1024, 1, 2, 3, 4)
    private val info = VideoInfo(720, 480, 1_000, 30.0)

    @Test fun reuseRequiresTheSameUriAndFileVersion() = runBlocking {
        val cache = ProbeCache()
        var calls = 0
        suspend fun read(uri: String, stamp: FileStamp?) =
            cache.read(uri, { stamp }) { calls++; info }
        repeat(3) { assertEquals(info, read("a", file)) }
        assertEquals(1, calls)
        read("b", file)
        read("a", file.copy(modifiedNsec = 9))
        read("a", file.copy(modifiedNsec = 9, changedNsec = 5))
        read("a", file.copy(inode = 43))
        read("a", file.copy(inode = 43, size = 4096))
        repeat(2) { read("a", null) }
        assertEquals(8, calls)
    }

    @Test fun mutationDuringProbeDoesNotPopulateTheCache() = runBlocking {
        val cache = ProbeCache()
        var current = file
        cache.read("a", { current }) {
            current = file.copy(size = 4096)
            info
        }
        val updated = info.copy(width = 1920)
        assertEquals(updated, cache.read("a", { file }) { updated })
    }

    @Test fun onlyRecentlyUsedSourcesStayInMemory() = runBlocking {
        val cache = ProbeCache()
        repeat(32) { cache.read("$it", { file }) { info } }
        cache.read("0", { file }) { error("expected a cache hit") }
        cache.read("new", { file }) { info }
        cache.read("0", { file }) { error("expected a cache hit") }
        val updated = info.copy(height = 1080)
        assertEquals(updated, cache.read("1", { file }) { updated })
    }
}

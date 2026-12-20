// Copyright © 2026 yuncold
// SPDX-License-Identifier: GPL-3.0-only

package com.yuncold.framegif.engine

/** Process-local only. Descriptor numbers are reused, so a /proc/self/fd path is never a cache key. */
internal data class FileStamp(
    val device: Long,
    val inode: Long,
    val size: Long,
    val modifiedSec: Long,
    val modifiedNsec: Long,
    val changedSec: Long,
    val changedNsec: Long,
)

internal class ProbeCache {
    private data class Entry(val stamp: FileStamp, val info: VideoInfo)
    private val entries = LinkedHashMap<String, Entry>(32, .75f, true)

    suspend fun read(uri: String, stamp: () -> FileStamp?, probe: suspend () -> VideoInfo): VideoInfo {
        val before = stamp() ?: return probe()
        synchronized(entries) {
            entries[uri]?.takeIf { it.stamp == before }?.let { return it.info }
        }
        // Never hold the lock during FFprobe, or retain metadata from a file being modified.
        val info = probe()
        if (stamp() == before) synchronized(entries) {
            entries[uri] = Entry(before, info)
            if (entries.size > 32) entries.remove(entries.keys.first())
        }
        return info
    }
}

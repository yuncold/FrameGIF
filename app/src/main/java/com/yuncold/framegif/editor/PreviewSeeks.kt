package com.yuncold.framegif.editor

import kotlin.math.abs

/** Worker-looper only. Keep one native seek in flight and retain only the latest destination. */
internal class PreviewSeeks(initialMs: Long) {
    data class Target(val ms: Long, val syncOnly: Boolean)

    private var inFlight: Target? = null
    private var pending: Target? = null
    private var last = Target(initialMs, false)

    fun request(ms: Long, dragging: Boolean): Target? {
        // Large jumps can skip expensive inter-frame decoding. Alternate with an accurate
        // frame so a long GOP cannot freeze the preview at one keyframe throughout a drag.
        val fast = dragging && !last.syncOnly && abs(ms - last.ms) >= 500L
        val target = Target(ms, fast)
        val active = inFlight ?: return begin(target)
        pending = if (ms == active.ms && (!active.syncOnly || dragging)) null else target
        return null
    }

    fun complete(): Target? {
        inFlight = null
        val next = pending ?: return null
        pending = null
        return begin(next)
    }

    private fun begin(target: Target): Target {
        last = target
        inFlight = target
        return target
    }
}

// Copyright © 2026 yuncold
// SPDX-License-Identifier: GPL-3.0-only

package com.yuncold.framegif.ui

import android.app.Application
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.yuncold.framegif.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class UpdateState(
    val checking: Boolean = false,
    val available: String? = null,
    val feedback: String? = null,
    val announce: Boolean = false,
    val automatic: Boolean = true,
) {
    val projectTarget get() = if (available == null) ProjectUrl else LatestUrl

    fun checked(tag: String?, current: String, manual: Boolean): UpdateState {
        if (tag == null) return copy(
            checking = false,
            feedback = if (manual) "暂时无法连接 GitHub，请稍后再试" else null,
        )
        val newer = newerVersion(current, tag)
        return copy(
            checking = false,
            available = tag.takeIf { newer },
            feedback = if (manual && !newer) "已是最新版本" else null,
            announce = newer && !manual && (announce || available != tag),
        )
    }
}

/** The activity retains the check across rotation, without retriggering it on resume. */
internal class Updates(app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("updates", Context.MODE_PRIVATE)
    val checks = UpdateChecks(
        scope = viewModelScope,
        current = BuildConfig.VERSION_NAME,
        automatic = prefs.getBoolean("automatic", true),
        save = { enabled -> prefs.edit { putBoolean("automatic", enabled) } },
        lookup = { withContext(Dispatchers.IO) { fetchLatestTag() } },
    )
}

internal class UpdateChecks(
    private val scope: CoroutineScope,
    private val current: String,
    automatic: Boolean,
    private val save: (Boolean) -> Unit,
    private val lookup: suspend () -> String,
) {
    var state by mutableStateOf(UpdateState(automatic = automatic))
        private set
    private var startup: Job? = null

    init {
        if (automatic) startup = request(manual = false)
    }

    fun setAutomatic(enabled: Boolean) {
        if (enabled == state.automatic) return
        save(enabled)
        if (!enabled && startup?.isActive == true) {
            startup?.cancel()
            state = state.copy(checking = false)
        }
        state = state.copy(automatic = enabled, announce = false)
    }

    fun checkNow() {
        if (!state.checking) request(manual = true)
    }

    private fun request(manual: Boolean): Job {
        state = state.copy(checking = true, feedback = null)
        return scope.launch {
            val tag = try {
                lookup()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            ensureActive()
            state = state.checked(tag, current, manual)
        }
    }

    fun consume() {
        state = state.copy(announce = false)
    }
}

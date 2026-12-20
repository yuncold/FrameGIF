// Copyright © 2026 yuncold
// SPDX-License-Identifier: GPL-3.0-only

package com.yuncold.framegif.queue

import android.net.Uri
import com.yuncold.framegif.engine.GifSettings
import com.yuncold.framegif.engine.VideoInfo

/** [uri] is for in-app playback only. Only published MediaStore URIs may be shared. */
data class ImportedVideo(val id: String, val uri: Uri, val name: String, val info: VideoInfo)

/** Every input has independent trim, crop and encoding settings. */
data class ExportRequest(val video: ImportedVideo, val options: GifSettings)

enum class TaskStatus { QUEUED, RUNNING, SUCCEEDED, FAILED, CANCELLED }

data class ConversionTask(
    val id: String,
    val name: String,
    val status: TaskStatus = TaskStatus.QUEUED,
    val progress: Float = 0f,
    val stage: String = "等待转换",
    val error: String? = null,
    val outputUri: Uri? = null,
    val outputName: String? = null,
    val sizeBytes: Long = 0L,
    val createdAt: Long = System.currentTimeMillis(),
    val finishedAt: Long? = null,
    val width: Int = 0,
    val height: Int = 0,
    val warning: String? = null,
)

data class QueueState(
    val videos: List<ImportedVideo> = emptyList(),
    val importing: Boolean = false,
    /** Number of attempted documents, including any that failed to open. */
    val imported: Int = 0,
    val importTotal: Int = 0,
    val tasks: List<ConversionTask> = emptyList(),
    val history: List<ConversionTask> = emptyList(),
)

/** Pending rows stay private until the final MediaStore update succeeds. */
internal data class Record(
    val task: ConversionTask,
    val source: Uri? = null,
    val settings: GifSettings? = null,
    val pending: Uri? = null,
)

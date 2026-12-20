// Copyright © 2026 yuncold
// SPDX-License-Identifier: GPL-3.0-only

package com.yuncold.framegif.queue

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.yuncold.framegif.engine.GifEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.FileNotFoundException
import java.util.UUID
import java.util.concurrent.Executors

/**
 * The application owns the queue and the foreground service owns permission to process it.
 * Serialize commands, SQLite and the final publish on one thread. Expensive reads, FFmpeg and
 * the streaming gallery copy suspend that thread so cancel/retry and new imports stay responsive.
 */
class ConversionQueue private constructor(private val app: Context) {
    companion object {
        @Volatile private var instance: ConversionQueue? = null

        fun get(context: Context): ConversionQueue = instance ?: synchronized(this) {
            instance ?: ConversionQueue(context.applicationContext).also { instance = it }
        }
    }

    private val mutableState = MutableStateFlow(QueueState())
    val state: StateFlow<QueueState> = mutableState.asStateFlow()
    private val notices = Channel<String>(Channel.BUFFERED)
    val messages: Flow<String> = notices.receiveAsFlow()
    private val dispatcher = Executors.newSingleThreadExecutor { Thread(it, "FrameGIF-queue") }
        .asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + dispatcher + CoroutineExceptionHandler { _, _ ->
        message("无法更新队列，请检查设备存储空间")
    })
    private val store = QueueStore(app)
    private val files = MediaFiles(app)
    private val records = linkedMapOf<String, Record>()
    private var importJob: Job? = null
    private var importingUri: Uri? = null
    private var service: ConversionService? = null
    private var serviceStartId = 0
    private var successes = 0
    private var failures = 0
    private var active: Attempt? = null

    private class Attempt(val id: String) {
        lateinit var worker: Deferred<Unit>
        var cancelled = false
        var interruption: String? = null
    }

    init {
        scope.launch { restore() }
    }

    private fun restore() {
        var allReadable = true
        val saved = store.load { allReadable = false }
        val interrupted = mutableListOf<Record>()
        saved.forEach { record ->
            val restored = if (record.task.status == TaskStatus.RUNNING || record.task.status == TaskStatus.QUEUED) {
                val pending = record.pending
                if (pending != null && runCatching { files.isPublished(pending) }.getOrDefault(false)) {
                    record.published(pending)
                } else {
                    if (pending != null) files.discardPending(pending)
                    else record.task.outputName?.let(files::discardOrphan)
                    record.stopped("上次转换已中断，点按重试可重新开始")
                }.also { interrupted += it }
            } else record
            records[restored.task.id] = restored
        }
        if (interrupted.isNotEmpty()) save(interrupted)
        publishState()
        if (allReadable) files.cleanupOnStartup(records.values.mapNotNull { it.source }.toSet())
        else message("部分历史数据暂时无法读取")
    }

    fun importVideos(uris: List<Uri>) {
        val documents = uris.distinct()
        if (documents.isEmpty()) return
        // The picker checks this flag synchronously to decide when to open the editor.
        while (true) {
            val old = mutableState.value
            if (old.importing) return
            val starting = old.copy(importing = true, imported = 0, importTotal = documents.size)
            if (mutableState.compareAndSet(old, starting)) break
        }
        scope.launch {
            importJob = scope.launch(start = CoroutineStart.UNDISPATCHED) { importBatch(documents) }
        }
    }

    private suspend fun importBatch(uris: List<Uri>) {
        var errors = 0
        var lastError = ""
        try {
            for ((index, document) in uris.withIndex()) {
                currentCoroutineContext().ensureActive()
                importingUri = document
                val id = UUID.randomUUID().toString()
                try {
                    val video = withContext(Dispatchers.IO) { files.openVideo(id, document) }
                    mutableState.update { it.copy(videos = it.videos + video) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    errors++
                    lastError = describe(e, "无法读取视频，请检查文件格式和剩余空间")
                } finally {
                    importingUri = null
                    releaseUnused(document)
                    releaseUnused(Uri.fromFile(files.inputFile(id)))
                }
                mutableState.update { it.copy(imported = index + 1) }
            }
            if (errors > 0) message("$errors 个视频导入失败。$lastError")
        } finally {
            mutableState.update { it.copy(importing = false) }
        }
    }

    fun cancelImport() {
        scope.launch { importJob?.cancel() }
    }

    fun removeVideo(id: String) {
        scope.launch {
            val source = state.value.videos.firstOrNull { it.id == id } ?: return@launch
            mutableState.update { s -> s.copy(videos = s.videos.filterNot { it.id == id }) }
            releaseUnused(source.uri)
        }
    }

    fun clearVideos() {
        scope.launch {
            importJob?.cancel()
            val old = state.value.videos
            mutableState.update { it.copy(videos = emptyList()) }
            old.forEach { releaseUnused(it.uri) }
        }
    }

    private fun releaseUnused(uri: Uri) {
        if (importingUri == uri || state.value.videos.any { it.uri == uri }) return
        if (records.values.none { it.source == uri }) files.release(uri)
    }

    /** Called while the user is in the editor. clearVideos() may immediately follow this call. */
    fun enqueue(requests: List<ExportRequest>) {
        if (requests.isEmpty()) return
        val batch = requests.toList()
        scope.launch {
            val additions = batch.map { (video, options) ->
                Record(ConversionTask(UUID.randomUUID().toString(), video.name), video.uri, options)
            }
            submit(additions)
        }
    }

    fun retry(id: String) {
        scope.launch {
            val record = records[id] ?: return@launch
            if (record.task.status != TaskStatus.FAILED && record.task.status != TaskStatus.CANCELLED) return@launch
            submit(listOf(record.copy(task = ConversionTask(id, record.task.name))))
        }
    }

    private fun submit(additions: List<Record>) {
        if (!save(additions)) {
            applyRecords(additions.map { it.stopped("保存任务失败，请清理存储空间后重试") })
            return
        }
        // A retry joins the tail of the queue. No failed item can block later videos.
        additions.forEach { records.remove(it.task.id) }
        applyRecords(additions)
        if (service != null) pump() else {
            try {
                checkNotNull(app.startForegroundService(Intent(app, ConversionService::class.java)))
            } catch (_: Exception) {
                interrupt("系统暂时无法启动后台转换，请返回应用后重试")
            }
        }
    }

    fun cancel(id: String) {
        scope.launch { cancelMatching { it == id } }
    }

    fun cancelAll() {
        scope.launch { cancelMatching { true } }
    }

    private fun cancelMatching(matches: (String) -> Boolean) {
        val waiting = records.values.filter { it.task.status == TaskStatus.QUEUED && matches(it.task.id) }
        if (waiting.isNotEmpty()) commit(waiting.map { it.stopped(null) })
        active?.takeIf { matches(it.id) }?.let { attempt ->
            attempt.cancelled = true
            attempt.worker.cancel()
            setProgress(attempt.id, 0f, "正在取消")
        }
    }

    fun removeTask(id: String) {
        scope.launch {
            val record = records[id] ?: return@launch
            if (record.task.status == TaskStatus.RUNNING || record.task.status == TaskStatus.QUEUED) return@launch
            store.remove(listOf(id))
            records.remove(id)
            publishState()
            record.source?.let(::releaseUnused)
        }
    }

    /** Only the history rows are removed. Published images always belong to the user. */
    fun clearHistory() {
        scope.launch {
            val ids = records.values.filter { it.task.status == TaskStatus.SUCCEEDED }.map { it.task.id }
            store.remove(ids)
            ids.forEach { records.remove(it) }
            publishState()
        }
    }

    fun shareIntent(uri: Uri): Intent {
        require(uri.scheme == "content")
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "image/gif"
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newRawUri("GIF", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(send, "分享 GIF")
    }

    fun viewIntent(uri: Uri): Intent {
        require(uri.scheme == "content")
        return Intent(Intent.ACTION_VIEW).setDataAndType(uri, "image/gif")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    internal fun attach(owner: ConversionService, startId: Int, cancelId: String?) {
        scope.launch {
            service = owner
            serviceStartId = startId
            if (cancelId != null) cancelMatching { it == cancelId }
            pump()
        }
    }

    internal fun unavailable(owner: ConversionService, reason: String, failedStart: Boolean = false) {
        scope.launch {
            if (service === owner || (failedStart && service == null)) {
                service = null
                successes = 0
                failures = 0
                interrupt(reason)
            }
        }
    }

    private fun interrupt(reason: String) {
        val waiting = records.values.filter { it.task.status == TaskStatus.QUEUED }
        if (waiting.isNotEmpty()) commit(waiting.map { it.stopped(reason) })
        active?.let {
            it.interruption = reason
            it.worker.cancel()
        }
        message(reason)
    }

    private fun pump() {
        val owner = service ?: return
        if (active != null) return
        val next = records.values.firstOrNull { it.task.status == TaskStatus.QUEUED }
        if (next == null) {
            service = null
            owner.finishBatch(serviceStartId, successes, failures)
            successes = 0
            failures = 0
            return
        }
        val task = next.task.copy(status = TaskStatus.RUNNING, stage = "准备转换")
        val running = next.copy(task = task)
        val attempt = Attempt(task.id)
        active = attempt
        applyRecords(listOf(running))
        attempt.worker = scope.async { convert(running, attempt) }
        // A separate observer also runs when the worker was cancelled before its first instruction.
        scope.launch {
            val failure = runCatching { attempt.worker.await() }.exceptionOrNull()
            try {
                complete(attempt, failure)
            } finally {
                active = null
                pump()
            }
        }
    }

    private suspend fun convert(record: Record, attempt: Attempt) {
        store.save(listOf(record))
        val temp = files.outputFile()
        try {
            val result = GifEngine.convert(app, requireNotNull(record.source), temp, requireNotNull(record.settings)) { p, stage ->
                scope.launch {
                    if (active === attempt && !attempt.cancelled && attempt.interruption == null && p.isFinite()) {
                        setProgress(attempt.id, p.coerceIn(0f, 1f) * 0.96f, stage)
                    }
                }
            }
            currentCoroutineContext().ensureActive()
            val saving = record.copy(task = record.task.copy(
                progress = 0.97f, stage = "正在保存到相册", outputName = files.newName(record.task.name),
                width = result.width, height = result.height, sizeBytes = result.bytes, warning = result.warning,
            ))
            // Persist the unique name before insert, then its URI before any data is copied.
            store.save(listOf(saving))
            val pending = files.insert(requireNotNull(saving.task.outputName))
            val copying = saving.copy(pending = pending)
            applyRecords(listOf(copying))
            store.save(listOf(copying))
            withContext(Dispatchers.IO) { files.copyToPending(temp, pending) }
        } finally {
            temp.delete()
        }
    }

    private fun complete(attempt: Attempt, problem: Throwable?) {
        val record = records.getValue(attempt.id)
        val pending = record.pending
        val finished = if (problem == null && !attempt.cancelled && attempt.interruption == null && pending != null) {
            try {
                files.publish(pending)
                record.published(pending)
            } catch (e: Exception) {
                if (runCatching { files.isPublished(pending) }.getOrDefault(false)) record.published(pending)
                else record.stopped(describe(e, "保存失败，请检查相册和设备剩余空间"))
            }
        } else {
            val reason = when {
                attempt.cancelled -> null
                attempt.interruption != null -> attempt.interruption
                else -> describe(problem, "转换失败，请检查视频格式和剩余空间")
            }
            record.stopped(reason)
        }
        if (finished.task.status != TaskStatus.SUCCEEDED) pending?.let(files::discardPending)
        commit(listOf(finished))
        when (finished.task.status) {
            TaskStatus.SUCCEEDED -> {
                successes++
                record.source?.let(::releaseUnused)
                message(finished.task.warning ?: "GIF 已保存到相册 Pictures/FrameGIF")
            }
            TaskStatus.FAILED -> failures++
            else -> Unit
        }
    }

    private fun Record.stopped(reason: String?): Record {
        val status = if (reason == null) TaskStatus.CANCELLED else TaskStatus.FAILED
        val label = if (reason == null) "已取消" else "转换失败"
        return copy(task = ConversionTask(
            id = task.id, name = task.name, status = status, stage = label, error = reason,
            createdAt = task.createdAt, finishedAt = System.currentTimeMillis(),
        ), pending = null)
    }

    private fun Record.published(uri: Uri) = Record(task.copy(
        status = TaskStatus.SUCCEEDED, stage = "已保存", progress = 1f,
        outputUri = uri, finishedAt = System.currentTimeMillis(),
    ))

    private fun setProgress(id: String, progress: Float, stage: String) {
        val record = records[id] ?: return
        if (record.pending != null || record.task.status != TaskStatus.RUNNING) return
        val updated = record.task.copy(progress = maxOf(record.task.progress, progress), stage = stage)
        records[id] = record.copy(task = updated)
        mutableState.update { old -> old.copy(tasks = old.tasks.map { if (it.id == id) updated else it }) }
    }

    private fun save(batch: List<Record>): Boolean = try {
        store.save(batch)
        true
    } catch (_: Exception) {
        message("队列未能写入设备，请检查剩余空间")
        false
    }

    private fun commit(batch: List<Record>) {
        save(batch)
        applyRecords(batch)
    }

    private fun applyRecords(batch: List<Record>) {
        batch.forEach { records[it.task.id] = it }
        publishState()
    }

    private fun publishState() {
        val (history, tasks) = records.values.map { it.task }.partition { it.status == TaskStatus.SUCCEEDED }
        mutableState.update { it.copy(tasks = tasks, history = history.sortedByDescending { task -> task.finishedAt }) }
    }

    private fun describe(e: Throwable?, fallback: String): String = when {
        e is SecurityException || e is FileNotFoundException -> "源文件已移动或无法读取，请重新选择视频"
        e?.message?.contains("ENOSPC") == true -> "存储空间不足，请清理后重试"
        e is LinkageError -> "手机不支持当前转码组件，请检查应用版本"
        e is OutOfMemoryError -> "内存不足，请降低分辨率或缩短片段"
        else -> e?.message?.takeIf { it.any { c -> c in '一'..'鿿' } }?.take(180) ?: fallback
    }

    private fun message(text: String) {
        notices.trySend(text)
    }
}

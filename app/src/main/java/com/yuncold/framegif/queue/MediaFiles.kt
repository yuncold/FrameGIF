// Copyright © 2026 yuncold
// SPDX-License-Identifier: GPL-3.0-only

package com.yuncold.framegif.queue

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.system.Os
import android.system.OsConstants
import com.yuncold.framegif.engine.GifEngine
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID

/** Local file access only. All entry points run off the main thread. */
internal class MediaFiles(private val app: Context) {
    private val resolver get() = app.contentResolver
    private val inputDir by lazy { File(app.noBackupFilesDir, "queue-inputs").apply { mkdirs() } }
    private val workDir by lazy { File(app.cacheDir, "queue-outputs").apply { mkdirs() } }
    private val gallery = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
    private val readGrant = Intent.FLAG_GRANT_READ_URI_PERMISSION
    private val relativePath = "${Environment.DIRECTORY_PICTURES}/FrameGIF/"

    fun inputFile(id: String) = File(inputDir, "$id.video")

    fun outputFile() = File(workDir, "${UUID.randomUUID()}.gif")

    suspend fun openVideo(id: String, document: Uri): ImportedVideo {
        require(document.scheme == "content") { "请通过文件选择器选择本地素材" }
        val name = runCatching {
            resolver.query(document, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()?.filterNot { it.isISOControl() }?.trim()?.take(200)
            ?.takeIf { it.isNotBlank() } ?: "素材"
        currentCoroutineContext().ensureActive()
        val canReuse = runCatching {
            resolver.takePersistableUriPermission(document, readGrant)
            resolver.openFileDescriptor(document, "r")?.use { pfd ->
                Os.lseek(pfd.fileDescriptor, 0L, OsConstants.SEEK_CUR)
                // FFmpeg opens the descriptor path itself. Test that path now so a provider
                // that forbids reopening needs just one copy across probes, previews and exports.
                FileInputStream("/proc/self/fd/${pfd.fd}").use { reopened ->
                    Os.lseek(reopened.fd, 0L, OsConstants.SEEK_CUR) >= 0L
                }
            } == true
        }.getOrDefault(false)
        val uri = if (canReuse) {
            document
        } else {
            // A pipe or a transient grant would become unusable on seek or after process death.
            val copy = inputFile(id)
            val stream = resolver.openInputStream(document) ?: throw IOException("无法打开所选素材")
            stream.use { input -> copy.outputStream().use { out -> transfer(input, out) } }
            Uri.fromFile(copy)
        }
        currentCoroutineContext().ensureActive()
        return ImportedVideo(id, uri, name, GifEngine.probe(app, uri))
    }

    /** This app only takes persistable grants for SAF inputs. Discard abandoned editor inputs on restart. */
    fun cleanupOnStartup(inUse: Set<Uri>) {
        inputDir.listFiles()?.forEach { file ->
            if (file.isFile && file.extension == "video" && Uri.fromFile(file) !in inUse) file.delete()
        }
        runCatching { resolver.persistedUriPermissions }.getOrDefault(emptyList()).forEach { grant ->
            if (grant.isReadPermission && grant.uri !in inUse) release(grant.uri)
        }
        cleanWorkDir()
    }

    fun cleanWorkDir() {
        workDir.listFiles()?.forEach { if (it.isFile) it.delete() }
    }

    fun release(uri: Uri) {
        when (uri.scheme) {
            "content" -> runCatching { resolver.releasePersistableUriPermission(uri, readGrant) }
            "file" -> {
                val file = File(uri.path ?: return)
                if (file.parentFile == inputDir && file.extension == "video") file.delete()
            }
        }
    }

    fun newName(source: String): String {
        val base = source.substringBeforeLast('.').trim('.', ' ').take(42)
            .replace(Regex("[\\\\/:*?\"<>|]"), "_").ifBlank { "FrameGIF" }
        return "${base}_${UUID.randomUUID().toString().take(12)}.gif"
    }

    fun insert(name: String): Uri {
        val fields = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, "image/gif")
            put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        return resolver.insert(gallery, fields) ?: throw IOException("无法在相册中创建 GIF")
    }

    suspend fun copyToPending(file: File, pending: Uri) {
        val stream = resolver.openOutputStream(pending, "w") ?: throw IOException("无法写入相册")
        stream.use { output -> file.inputStream().use { input -> transfer(input, output) } }
    }

    /** This update is the single commit point. Never delete the image after it returns successfully. */
    fun publish(pending: Uri) {
        val values = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
        if (resolver.update(pending, values, null, null) != 1) throw IOException("无法完成相册保存")
    }

    /** A process kill can occur between the gallery commit and the SQLite commit. */
    fun isPublished(uri: Uri): Boolean {
        val column = MediaStore.MediaColumns.IS_PENDING
        return resolver.query(uri, arrayOf(column), null, null, null)?.use { c ->
            c.moveToFirst() && c.getInt(0) == 0
        } == true
    }

    fun discardPending(uri: Uri) {
        // Filter in the provider as well, in case the publishing call succeeded but its reply was lost.
        runCatching { resolver.delete(uri, "${MediaStore.MediaColumns.IS_PENDING}=1", null) }
    }

    /** Recover the brief gap between MediaStore.insert and persisting its URI in the jobs table. */
    @Suppress("DEPRECATION")
    fun discardOrphan(name: String) {
        val columns = arrayOf(MediaStore.MediaColumns._ID)
        val where = "${MediaStore.MediaColumns.RELATIVE_PATH}=? AND " +
            "${MediaStore.MediaColumns.DISPLAY_NAME}=? AND ${MediaStore.MediaColumns.IS_PENDING}=1"
        runCatching {
            resolver.query(MediaStore.setIncludePending(gallery), columns, where, arrayOf(relativePath, name), null)
                ?.use { c ->
                    while (c.moveToNext()) discardPending(Uri.withAppendedPath(gallery, c.getLong(0).toString()))
                }
        }
    }

    private suspend fun transfer(input: InputStream, output: OutputStream) {
        val context = currentCoroutineContext()
        val buffer = ByteArray(128 * 1024)
        while (true) {
            context.ensureActive()
            val count = input.read(buffer)
            if (count < 0) break
            output.write(buffer, 0, count)
        }
        output.flush()
    }
}

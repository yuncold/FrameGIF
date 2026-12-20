// Copyright © 2026 yuncold
// SPDX-License-Identifier: GPL-3.0-only

package com.yuncold.framegif.queue

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.net.Uri
import com.yuncold.framegif.engine.AspectRatio
import com.yuncold.framegif.engine.CropRect
import com.yuncold.framegif.engine.Direction
import com.yuncold.framegif.engine.Dither
import com.yuncold.framegif.engine.GifSettings
import com.yuncold.framegif.engine.Palette
import org.json.JSONObject

/** Single writer on the queue dispatcher. The progress callback never writes to disk. */
internal class QueueStore(context: Context) : SQLiteOpenHelper(context, "conversions.db", null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE jobs (id TEXT PRIMARY KEY, data TEXT NOT NULL)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        error("不支持此版本的任务数据库")
    }

    fun load(onInvalid: () -> Unit): List<Record> = buildList {
        readableDatabase.rawQuery("SELECT data FROM jobs ORDER BY rowid", null).use { c ->
            while (c.moveToNext()) {
                try {
                    add(decode(JSONObject(c.getString(0))))
                } catch (_: Exception) {
                    // Keep malformed rows on disk and continue recovering the rest of the queue.
                    onInvalid()
                }
            }
        }
    }

    fun save(records: List<Record>) = transaction { db ->
        records.forEach { record ->
            val id = record.task.id
            val values = ContentValues().apply { put("data", encode(record).toString()) }
            if (db.update("jobs", values, "id=?", arrayOf(id)) == 0) {
                values.put("id", id)
                db.insertOrThrow("jobs", null, values)
            }
        }
    }

    fun remove(ids: List<String>) = transaction { db ->
        ids.forEach { id -> db.delete("jobs", "id=?", arrayOf(id)) }
    }

    private fun transaction(action: (SQLiteDatabase) -> Unit) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            action(db)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    private fun encode(record: Record): JSONObject = with(record.task) {
        JSONObject().put("id", id).put("name", name).put("status", status.name)
            .put("stage", stage).put("error", error).put("warning", warning)
            .put("uri", outputUri?.toString()).put("outputName", outputName)
            .put("size", sizeBytes).put("created", createdAt).put("finished", finishedAt)
            .put("width", width).put("height", height)
            .put("source", record.source?.toString()).put("pending", record.pending?.toString())
            .put("options", record.settings?.let { encodeSettings(it) })
    }

    private fun decode(v: JSONObject): Record {
        val status = TaskStatus.valueOf(v.getString("status"))
        return Record(
            task = ConversionTask(
                id = v.getString("id"), name = v.getString("name"), status = status,
                progress = if (status == TaskStatus.SUCCEEDED) 1f else 0f,
                stage = v.getString("stage"), error = v.text("error"), warning = v.text("warning"),
                outputUri = v.text("uri")?.let(Uri::parse), outputName = v.text("outputName"),
                sizeBytes = v.getLong("size"), createdAt = v.getLong("created"),
                finishedAt = v.longOrNull("finished"), width = v.getInt("width"), height = v.getInt("height"),
            ),
            source = v.text("source")?.let(Uri::parse),
            settings = v.optJSONObject("options")?.let { decodeSettings(it) },
            pending = v.text("pending")?.let(Uri::parse),
        )
    }

    // Explicit wire names keep retries independent of Kotlin class names and obfuscation.
    private fun encodeSettings(s: GifSettings): JSONObject = with(s) {
        JSONObject().put("start", startMs).put("end", endMs).put("fps", fps)
            .put("width", width).put("height", height).put("ax", aspect?.x).put("ay", aspect?.y)
            .put("left", crop.left.toDouble()).put("top", crop.top.toDouble())
            .put("right", crop.right.toDouble()).put("bottom", crop.bottom.toDouble())
            .put("speed", speed).put("direction", direction.name).put("loops", loopCount)
            .put("colors", colors).put("dither", dither.name).put("palette", palette.name)
            .put("target", targetBytes)
    }

    private fun decodeSettings(v: JSONObject) = GifSettings(
        startMs = v.getLong("start"), endMs = v.longOrNull("end"), fps = v.getInt("fps"),
        width = v.getInt("width"), height = v.getInt("height"),
        aspect = if (v.has("ax")) AspectRatio(v.getInt("ax"), v.getInt("ay")) else null,
        crop = CropRect(
            v.getDouble("left").toFloat(), v.getDouble("top").toFloat(),
            v.getDouble("right").toFloat(), v.getDouble("bottom").toFloat(),
        ),
        speed = v.getDouble("speed"), direction = Direction.valueOf(v.getString("direction")),
        loopCount = v.getInt("loops"), colors = v.getInt("colors"),
        dither = Dither.valueOf(v.getString("dither")), palette = Palette.valueOf(v.getString("palette")),
        targetBytes = v.longOrNull("target"),
    )

    private fun JSONObject.text(key: String) = if (isNull(key)) null else getString(key)
    private fun JSONObject.longOrNull(key: String) = if (isNull(key)) null else getLong(key)
}

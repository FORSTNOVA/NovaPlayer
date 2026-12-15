package com.novaplayer.app.data

import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import java.io.File
import java.io.IOException
import org.json.JSONException
import org.json.JSONObject

/** Fixed query for the installed Android app. No database bytes or unrelated tables cross the pipe. */
internal object ParkDatabase {
    const val PACKAGE = "com.hentaipark.hentai_park"
    const val LIMIT = 16 * 1024 * 1024

    fun read(privateBase: String, emit: (String, ByteArray) -> Unit) {
        val app = File(privateBase, PACKAGE)
        val db = File(app, "files/park/park.db")
        try {
            Os.stat(app.path)
        } catch (e: ErrnoException) {
            if (e.errno == OsConstants.ENOENT) throw IOException(
                "当前用户下找不到默认目录 ${app.path}，可手动选择下载根目录", e)
            throw e
        }
        val canonical = File(File(privateBase).canonicalFile, "$PACKAGE/files/park/park.db")
        if (db.canonicalFile != canonical) throw IOException("拒绝重定向的 HentaiPark 数据库")
        try {
            if (!OsConstants.S_ISREG(Os.lstat(db.path).st_mode)) throw IOException("下载数据库不是普通文件")
        } catch (e: ErrnoException) {
            throw IOException("无法访问 HentaiPark 下载数据库，请确认已在当前用户下打开过该应用 · ${e.message}", e)
        }
        for (suffix in listOf("-wal", "-shm", "-journal")) {
            val side = File(canonical.path + suffix)
            if (side.canonicalFile != side) throw IOException("拒绝重定向的数据库附属文件")
        }
        val flags = SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS
        try {
            // Override Android's default corruption handler, which may delete a damaged database.
            SQLiteDatabase.openDatabase(canonical.path, null, flags, {
                throw SQLiteException("HentaiPark 下载数据库损坏")
            }).use { database ->
                database.rawQuery("SELECT dir, json FROM download_tasks ORDER BY created_at DESC", null).use { rows ->
                    while (rows.moveToNext()) {
                        val task = JSONObject(rows.getString(1))
                        val media = task.getString("media")
                        if (media !in listOf("video", "bundle")) continue
                        if (!task.isNull("deletingChapters") || task.getJSONArray("completed").length() == 0) continue
                        val item = task.getJSONObject("item")
                        val info = JSONObject().put("media", media).put("source", item.getString("source"))
                            .put("id", item.getString("id")).put("title", item.getString("title"))
                            .put("chapters", task.getJSONArray("chapters"))
                            .put("completed", task.getJSONArray("completed"))
                        if (media == "video") info.put("videoFiles", task.getJSONObject("videoFiles"))
                        val bytes = info.toString().toByteArray()
                        if (bytes.size > LIMIT) throw IOException("下载任务清单过大")
                        emit(rows.getString(0), bytes)
                    }
                }
            }
        } catch (e: SQLiteException) {
            throw IOException("无法只读查询 HentaiPark 下载记录 · ${e.message}", e)
        } catch (e: JSONException) {
            throw IOException("HentaiPark 下载记录格式不正确 · ${e.message}", e)
        }
    }
}

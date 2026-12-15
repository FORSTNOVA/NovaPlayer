package com.novaplayer.app.data

import android.content.Context
import android.net.Uri
import android.util.AtomicFile
import com.novaplayer.app.model.MediaEntry
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** 保存完整扫描结果；授权目录变化或手动刷新时重新扫描。 */
object MediaLibraryCache {
    private const val VERSION = 4

    private fun file(context: Context) =
        AtomicFile(File(context.filesDir, "media-library.json"))

    /** null 表示没有可用缓存，空列表则表示上次扫描确实没有媒体。 */
    suspend fun load(context: Context, roots: List<String>): List<MediaEntry>? =
        withContext(Dispatchers.IO) {
            val cache = file(context)
            if (!cache.baseFile.exists()) return@withContext null
            val json = cache.openRead().bufferedReader(Charsets.UTF_8).use {
                JSONObject(it.readText())
            }
            if (json.getInt("version") != VERSION) return@withContext null
            val savedRoots = json.getJSONArray("roots")
            val rootList = List(savedRoots.length()) { savedRoots.getString(it) }
            if (rootList != roots.distinct().sorted()) return@withContext null
            val entries = json.getJSONArray("entries")
            List(entries.length()) { index ->
                val entry = entries.getJSONObject(index)
                MediaEntry(
                    uri = Uri.parse(entry.getString("uri")),
                    displayName = entry.getString("name"),
                    isVideo = entry.getBoolean("video"),
                    sizeBytes = entry.getLong("size"),
                    durationMs = entry.getLong("duration"),
                    modifiedMs = entry.getLong("modified"),
                )
            }
        }

    suspend fun save(context: Context, roots: List<String>, entries: List<MediaEntry>) =
        withContext(Dispatchers.IO) {
            val json = JSONObject().apply {
                put("version", VERSION)
                put("roots", JSONArray(roots.distinct().sorted()))
                put("entries", JSONArray().apply {
                    entries.forEach { entry ->
                        put(JSONObject().apply {
                            put("uri", entry.uri.toString())
                            put("name", entry.displayName)
                            put("video", entry.isVideo)
                            put("size", entry.sizeBytes)
                            put("duration", entry.durationMs)
                            put("modified", entry.modifiedMs)
                        })
                    }
                })
            }
            val cacheFile = file(context)
            val stream = cacheFile.startWrite()
            try {
                stream.write(json.toString().toByteArray(Charsets.UTF_8))
                cacheFile.finishWrite(stream)
            } catch (error: Exception) {
                cacheFile.failWrite(stream)
                throw error
            }
        }
}

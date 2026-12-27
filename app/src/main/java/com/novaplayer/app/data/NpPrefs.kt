package com.novaplayer.app.data

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import androidx.core.net.toUri
import com.novaplayer.app.model.MediaEntry
import com.novaplayer.app.model.Playlist
import com.novaplayer.app.model.SortOrder
import com.novaplayer.app.model.SortField
import java.io.IOException
import org.json.JSONArray
import org.json.JSONObject

/**
 * 轻量本地状态：授权文件夹、播放历史、播放列表、断点进度、定时关闭、文字大小。
 */
object NpPrefs {

    private const val FILE = "nova_player"
    private const val KEY_ROOTS = "roots"
    private const val KEY_PARK_SOURCE = "hentaipark_source"
    private const val PARK_DATABASE = "download_tasks"
    private const val KEY_HISTORY = "history"
    private const val POSITION_PREFIX = "pos_"
    private const val KEY_PLAYLISTS = "playlists"
    private const val KEY_SLEEP_END = "sleep_end_at"
    private const val KEY_TEXT_SCALE = "text_scale"
    private const val KEY_VIDEO_BG = "video_background"
    private const val KEY_SEEK_SECONDS = "seek_seconds"
    const val KEY_LOUDNESS = "loudness_normalization"
    const val KEY_LOUDNESS_REALTIME = "loudness_realtime"

    fun prefs(context: Context): SharedPreferences =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun loudnessEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_LOUDNESS, false)

    fun setLoudnessEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_LOUDNESS, enabled).apply()
    }

    fun loudnessRealtime(context: Context): Boolean = prefs(context).getBoolean(KEY_LOUDNESS_REALTIME, true)

    fun setLoudnessRealtime(context: Context, realtime: Boolean) {
        prefs(context).edit().putBoolean(KEY_LOUDNESS_REALTIME, realtime).apply()
    }

    // ---------- 授权文件夹 ----------

    fun roots(context: Context): List<String> =
        prefs(context).getStringSet(KEY_ROOTS, emptySet())?.toList() ?: emptyList()

    fun addRoot(context: Context, uriString: String) {
        val set = prefs(context).getStringSet(KEY_ROOTS, emptySet())?.toMutableSet() ?: mutableSetOf()
        set.add(uriString)
        prefs(context).edit().putStringSet(KEY_ROOTS, set).apply()
    }

    fun removeRoot(context: Context, uriString: String) {
        val set = prefs(context).getStringSet(KEY_ROOTS, emptySet())?.toMutableSet() ?: mutableSetOf()
        set.remove(uriString)
        prefs(context).edit().putStringSet(KEY_ROOTS, set).apply()
    }

    // No entry means disconnected. A database connection follows the app's current
    // download paths, whereas a manual choice must reopen exactly the selected URI.
    internal fun parkSource(context: Context): ParkSource? =
        when (val value = prefs(context).getString(KEY_PARK_SOURCE, null)) {
            null -> null
            PARK_DATABASE -> ParkSource.Database
            else -> ParkSource.Folder(value.toUri())
        }

    internal fun setParkSource(context: Context, source: ParkSource?) {
        val editor = prefs(context).edit()
        when (source) {
            null -> editor.remove(KEY_PARK_SOURCE)
            ParkSource.Database -> editor.putString(KEY_PARK_SOURCE, PARK_DATABASE)
            is ParkSource.Folder -> editor.putString(KEY_PARK_SOURCE, source.uri.toString())
        }
        if (!editor.commit()) throw IOException("无法保存 HentaiPark 连接设置")
    }

    // ---------- 播放历史 ----------

    fun affectsRecent(key: String?) = key == KEY_HISTORY || key?.startsWith(POSITION_PREFIX) == true

    fun history(context: Context): List<MediaEntry> {
        val raw = prefs(context).getString(KEY_HISTORY, "") ?: return emptyList()
        return raw.lineSequence().filter { it.isNotBlank() }.mapNotNull { line ->
            val parts = line.split("|", limit = 3)
            if (parts.size != 3) return@mapNotNull null
            runCatching {
                MediaEntry(
                    uri = Uri.parse(parts[0]),
                    displayName = parts[2],
                    isVideo = parts[1] == "1",
                )
            }.getOrNull()
        }.toList()
    }

    fun pushHistory(context: Context, entry: MediaEntry) {
        if (ParkLibrary.isPark(entry.uri)) return
        val existing = history(context).filterNot { it.uri.toString() == entry.uri.toString() }
        val next = (listOf(entry) + existing).take(30)
        val text = next.joinToString("\n") { "${it.uri}|${if (it.isVideo) 1 else 0}|${it.displayName}" }
        prefs(context).edit().putString(KEY_HISTORY, text).apply()
    }

    fun clearHistory(context: Context) {
        prefs(context).edit().remove(KEY_HISTORY).apply()
    }

    fun sortOrder(context: Context, scope: String, initial: SortOrder): SortOrder {
        val stored = prefs(context).getString("sort_$scope", null) ?: return initial
        val (field, descending) = stored.split(':', limit = 2)
        return SortOrder(SortField.valueOf(field), descending.toBooleanStrict())
    }

    fun setSortOrder(context: Context, scope: String, order: SortOrder) {
        prefs(context).edit().putString("sort_$scope", "${order.field.name}:${order.descending}").apply()
    }

    // ---------- 播放列表 ----------

    fun playlists(context: Context): List<Playlist> {
        val raw = prefs(context).getString(KEY_PLAYLISTS, "") ?: ""
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            val result = mutableListOf<Playlist>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val items = o.optJSONArray("items") ?: JSONArray()
                val entries = mutableListOf<MediaEntry>()
                for (j in 0 until items.length()) {
                    val it = items.optJSONObject(j) ?: continue
                    val entry = runCatching {
                        MediaEntry(
                            uri = Uri.parse(it.getString("uri")),
                            displayName = it.optString("title", ""),
                            isVideo = it.optBoolean("video", true),
                            durationMs = it.optLong("duration", 0L),
                        )
                    }.getOrNull()
                    if (entry != null) entries.add(entry)
                }
                result.add(
                    Playlist(
                        id = o.optString("id", System.currentTimeMillis().toString()),
                        name = o.optString("name", "未命名"),
                        entries = entries,
                        createdAt = o.optLong("createdAt", 0L),
                    )
                )
            }
            result
        }.getOrDefault(emptyList())
    }

    fun savePlaylists(context: Context, list: List<Playlist>) {
        val arr = JSONArray()
        list.forEach { p ->
            val o = JSONObject()
            o.put("id", p.id)
            o.put("name", p.name)
            o.put("createdAt", p.createdAt)
            val items = JSONArray()
            p.entries.forEach { e ->
                val it = JSONObject()
                it.put("uri", e.uri.toString())
                it.put("title", e.displayName)
                it.put("video", e.isVideo)
                it.put("duration", e.durationMs)
                items.put(it)
            }
            o.put("items", items)
            arr.put(o)
        }
        prefs(context).edit().putString(KEY_PLAYLISTS, arr.toString()).apply()
    }

    fun createPlaylist(context: Context, name: String): Playlist {
        val playlist = Playlist(
            id = "pl_${System.currentTimeMillis()}",
            name = name.ifBlank { "新建列表" },
        )
        val list = playlists(context).toMutableList()
        list.add(0, playlist)
        savePlaylists(context, list)
        return playlist
    }

    fun deletePlaylist(context: Context, id: String) {
        savePlaylists(context, playlists(context).filterNot { it.id == id })
        prefs(context).edit().remove("sort_$id").apply()
    }

    /** 添加条目到列表（按 uri 去重），返回新增数量 */
    fun addToPlaylist(context: Context, id: String, entries: List<MediaEntry>): Int {
        val list = playlists(context).toMutableList()
        val index = list.indexOfFirst { it.id == id }
        if (index < 0) return 0
        val target = list[index]
        val existUris = target.entries.map { it.uri.toString() }.toHashSet()
        val merged = target.entries + entries.filterNot { existUris.contains(it.uri.toString()) }
        val added = merged.size - target.entries.size
        list[index] = target.copy(entries = merged)
        savePlaylists(context, list)
        return added
    }

    fun removeFromPlaylist(context: Context, id: String, uriString: String) {
        val list = playlists(context).toMutableList()
        val index = list.indexOfFirst { it.id == id }
        if (index < 0) return
        val target = list[index]
        list[index] = target.copy(entries = target.entries.filterNot { it.uri.toString() == uriString })
        savePlaylists(context, list)
    }

    // ---------- 定时关闭 ----------

    /** 记录定时关闭的结束时间戳（毫秒），0 表示未设置 */
    fun setSleepTimer(context: Context, endAtMs: Long) {
        prefs(context).edit().putLong(KEY_SLEEP_END, endAtMs).apply()
    }

    fun sleepTimerEndAt(context: Context): Long =
        prefs(context).getLong(KEY_SLEEP_END, 0L)

    fun clearSleepTimer(context: Context) {
        prefs(context).edit().remove(KEY_SLEEP_END).apply()
    }

    // ---------- 视频后台播放 ----------

    /** 开启后，退出视频播放界面时声音继续在后台播放 */
    fun videoBackgroundEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_VIDEO_BG, false)

    fun setVideoBackgroundEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_VIDEO_BG, enabled).apply()
    }

    // ---------- 快进 / 快退秒数 ----------

    /** 双击快进 / 快退的秒数，默认 10 秒 */
    fun seekSeconds(context: Context): Int =
        prefs(context).getInt(KEY_SEEK_SECONDS, 10)

    fun setSeekSeconds(context: Context, seconds: Int) {
        prefs(context).edit().putInt(KEY_SEEK_SECONDS, seconds).apply()
    }

    // ---------- 文字大小 ----------

    fun textScale(context: Context): Float =
        prefs(context).getFloat(KEY_TEXT_SCALE, 1.0f)

    fun setTextScale(context: Context, scale: Float) {
        prefs(context).edit().putFloat(KEY_TEXT_SCALE, scale).apply()
    }

    // ---------- 断点进度 ----------

    fun savePosition(context: Context, uriString: String, positionMs: Long) {
        if (uriString.isBlank()) return
        prefs(context).edit().putLong(POSITION_PREFIX + uriString, positionMs).apply()
    }

    fun loadPosition(context: Context, uriString: String): Long =
        prefs(context).getLong(POSITION_PREFIX + uriString, 0L)

    fun clearPosition(context: Context, uriString: String) {
        prefs(context).edit().remove(POSITION_PREFIX + uriString).apply()
    }
}

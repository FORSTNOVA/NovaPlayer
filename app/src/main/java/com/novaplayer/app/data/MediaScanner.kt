package com.novaplayer.app.data

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.novaplayer.app.model.MediaEntry
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withContext

internal object MediaTypes {

    private val VIDEO_EXT = setOf(
        "mp4", "mkv", "webm", "3gp", "3g2", "mov", "m4v", "avi",
        "ts", "m2ts", "flv", "wmv", "mpg", "mpeg", "divx", "vob",
    )
    private val AUDIO_EXT = setOf(
        "mp3", "wav", "flac", "aac", "m4a", "ogg", "opus", "wma",
        "amr", "mid", "midi", "ape", "aiff", "aif", "mp2",
    )

    fun video(name: String): Boolean? {
        val dot = name.lastIndexOf('.')
        if (dot <= 0) return null
        return when (name.substring(dot + 1).lowercase()) {
            in VIDEO_EXT -> true
            in AUDIO_EXT -> false
            else -> null
        }
    }
}

object MediaScanner {
    private const val MAX_FILES = 4000
    private const val MAX_DEPTH = 14

    /** 进程内缓存，避免重复解析时长 */
    private val durationCache = ConcurrentHashMap<String, Long>()

    /** 手动重新扫描时重新读取时长，避免同 URI 的文件被替换后沿用旧值。 */
    fun clearDurationCache() = durationCache.clear()

    /** 扫描多个授权目录，合并、去重，展示顺序由各列表决定 */
    suspend fun scanRoots(context: Context, rootUriStrings: List<String>): List<MediaEntry> =
        withContext(Dispatchers.IO) {
            val map = LinkedHashMap<String, MediaEntry>()
            for (uriString in rootUriStrings) {
                val uri = Uri.parse(uriString)
                if (RootMedia.isRoot(uri)) {
                    require(uri.pathSegments.size >= 2) { "请选择应用目录或其子目录" }
                    walkRoot(context, uri, 0, map)
                } else {
                    val doc = requireNotNull(DocumentFile.fromTreeUri(context, uri)) { "无效目录 $uri" }
                    check(doc.isDirectory) { "无法读取授权目录 $uri" }
                    walk(doc, 0, map)
                }
            }
            map.values.toList()
        }

    private suspend fun walkRoot(context: Context, dir: Uri, depth: Int, out: MutableMap<String, MediaEntry>) {
        currentCoroutineContext().ensureActive()
        for (item in RootMedia.list(context, dir)) {
            val child = dir.buildUpon().appendPath(item.name).build()
            if (item.directory) {
                if (item.name.endsWith(".part.hls") || item.name.endsWith(".part.tracks")) continue
                check(depth < MAX_DEPTH) { "目录层级超过 $MAX_DEPTH，请选择更具体的子目录" }
                walkRoot(context, child, depth + 1, out)
            } else {
                out[child.toString()] = MediaEntry(child, item.name.substringBeforeLast('.'),
                    checkNotNull(MediaTypes.video(item.name)), item.size, modifiedMs = item.modified)
                check(out.size <= MAX_FILES) { "媒体超过 $MAX_FILES 个，请缩小扫描范围" }
            }
        }
    }

    private fun walk(dir: DocumentFile, depth: Int, out: MutableMap<String, MediaEntry>) {
        if (depth > MAX_DEPTH || out.size >= MAX_FILES) return
        for (child in dir.listFiles()) {
            if (out.size >= MAX_FILES) return
            when {
                child.isDirectory -> {
                    val folder = requireNotNull(child.name) { "无法读取目录名 · ${child.uri}" }
                    if (!folder.endsWith(".part.hls") && !folder.endsWith(".part.tracks")) walk(child, depth + 1, out)
                }
                child.isFile -> {
                    val name = child.name ?: continue
                    val isVideo = MediaTypes.video(name) ?: continue
                    val uriString = child.uri.toString()
                    if (out.containsKey(uriString)) continue
                    val title = name.substringBeforeLast('.')
                    out[uriString] = MediaEntry(
                        uri = child.uri,
                        displayName = title,
                        modifiedMs = child.lastModified(),
                        isVideo = isVideo,
                        sizeBytes = runCatching { child.length() }.getOrDefault(0L),
                        durationMs = durationCache[uriString] ?: 0L,
                    )
                }
            }
        }
    }

    /** 为时长未知的条目解析时长（仅在扫描会话内查询一次并缓存） */
    suspend fun enrichDurations(context: Context, entries: List<MediaEntry>): List<MediaEntry> {
        val todo = entries.filter { it.durationMs <= 0L }
        if (todo.isEmpty()) return entries
        val resolved: List<Long> = withContext(Dispatchers.IO) {
            // 每批 8 个并发解析
            val results = mutableListOf<Long>()
            for (chunk in todo.chunked(8)) {
                val futures = chunk.map { entry ->
                    async {
                        val key = entry.uri.toString()
                        durationCache[key]?.let { return@async it }
                        val ms = readDuration(context, entry.uri)
                        durationCache[key] = ms
                        ms
                    }
                }
                results.addAll(futures.awaitAll())
            }
            results
        }
        val byUri = HashMap<String, Long>()
        for (i in todo.indices) byUri[todo[i].uri.toString()] = resolved.getOrElse(i) { 0L }
        return entries.map { e ->
            byUri[e.uri.toString()]?.let { if (it > 0L) e.copy(durationMs = it) else e } ?: e
        }
    }

    private fun readDuration(context: Context, uri: Uri): Long {
        if (RootMedia.isRoot(uri)) {
            val retriever = MediaMetadataRetriever()
            try {
                val descriptor = context.contentResolver.openFileDescriptor(uri, "r")
                    ?: throw IOException("无法打开媒体 · ${uri.lastPathSegment}")
                descriptor.use {
                    retriever.setDataSource(it.fileDescriptor)
                }
                return retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                    ?.toLong() ?: throw IOException("无法获取时长 · ${uri.lastPathSegment}")
            } catch (e: RuntimeException) {
                throw IOException("无法解析媒体 · ${uri.lastPathSegment}", e)
            } finally {
                retriever.release()
            }
        }
        return runCatching {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, uri)
                val ms = retriever.extractMetadata(
                    MediaMetadataRetriever.METADATA_KEY_DURATION
                )?.toLongOrNull() ?: 0L
                ms
            } finally {
                runCatching { retriever.release() }
            }
        }.getOrDefault(0L)
    }
}

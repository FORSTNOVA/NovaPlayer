package com.novaplayer.app.data

import android.content.Context
import android.net.Uri
import android.os.Process
import androidx.core.net.toUri
import com.novaplayer.app.model.MediaEntry
import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

internal data class ParkSubtitle(val title: String, val path: String, val size: Long)
internal data class ParkTrack(
    val path: String, val name: String, val folders: List<String>, val video: Boolean,
    val size: Long?, val subtitles: List<ParkSubtitle>,
) {
    val key = ParkPaths.digest(path)
    val file = path.substringAfterLast('/')
    val uri: Uri = Uri.parse("content://${RootMedia.AUTHORITY}/park/$key/$file")
    fun entry(work: String) = MediaEntry(uri, if (work == name) work else "$work · $name", video)
}

internal data class ParkWork(val id: String, val title: String, val source: String, val tracks: List<ParkTrack>) {
    val video = tracks.any { it.video }
    fun queue() = tracks.map { it.entry(title) }
}

internal sealed interface ParkSource {
    data object Database : ParkSource
    data class Folder(val uri: Uri) : ParkSource
}

internal class ParkCatalog(val works: List<ParkWork>, val source: ParkSource) {
    val tracks = works.flatMap { it.tracks }.associateBy { it.key }
    private val entries = works.flatMap { it.queue() }.distinctBy { it.uri }
    private val paths = tracks.values.mapTo(hashSetOf()) { it.path }

    /** Match ordinary Root and primary-storage SAF files by path, never by display name. */
    fun mergedWith(ordinary: List<MediaEntry>): List<MediaEntry> {
        val duplicates = mutableMapOf<String, MediaEntry>()
        val result = ArrayList<MediaEntry>(ordinary.size + entries.size)
        for (entry in ordinary) {
            val uri = entry.uri
            val path = when {
                RootMedia.isRoot(uri) -> uri.pathSegments.joinToString("/")
                uri.authority == "com.android.externalstorage.documents" &&
                    uri.lastPathSegment?.startsWith("primary:") == true ->
                    "shared/" + requireNotNull(uri.lastPathSegment).removePrefix("primary:")
                else -> null
            }
            if (path != null && path in paths) duplicates[path] = entry else result.add(entry)
        }
        for (entry in entries) {
            val track = tracks.getValue(entry.uri.pathSegments[1])
            val scanned = duplicates[track.path]
            result.add(when {
                scanned != null -> scanned.copy(uri = entry.uri, displayName = entry.displayName)
                track.size != null && !track.file.endsWith(".m3u8") -> entry.copy(sizeBytes = track.size)
                else -> entry
            })
        }
        return result
    }

    fun contains(uri: Uri) = tracks[uri.pathSegments[1]]?.uri == uri
}

internal object ParkLibrary {
    private val changes = Mutex()
    private val currentCatalog = MutableStateFlow<ParkCatalog?>(null)
    val updates = currentCatalog.asStateFlow()
    val catalog: ParkCatalog? get() = currentCatalog.value

    fun isPark(uri: Uri) = uri.authority == RootMedia.AUTHORITY && uri.pathSegments.firstOrNull() == "park"

    fun isHls(uri: Uri) = isPark(uri) && uri.lastPathSegment?.endsWith(".m3u8") == true

    suspend fun refresh(context: Context, source: ParkSource): ParkCatalog = withContext(Dispatchers.IO) {
        changes.withLock {
            RootMedia.retryAuthorization()
            fun read(path: String) = RootMedia.parkFile(context, path, source).use { it.text() }
            val works = when (source) {
                ParkSource.Database -> fromDatabase(context, ::read)
                is ParkSource.Folder -> ParkFolders.scan(source.uri, { RootMedia.list(context, it, park = true) }, ::read)
            }
            val result = ParkCatalog(works, source)
            currentCoroutineContext().ensureActive()
            // Publish only a validated selection. An unreadable replacement must not
            // overwrite the last working source or invalidate its active queue.
            if (NpPrefs.parkSource(context) != source) NpPrefs.setParkSource(context, source)
            currentCatalog.value = result
            result
        }
    }

    private suspend fun fromDatabase(context: Context, read: (String) -> String): List<ParkWork> {
        val user = Process.myUserHandle().hashCode()
        val tasks = RootMedia.parkTasks(context)
        return buildList {
            for ((dir, json) in tasks) {
                currentCoroutineContext().ensureActive()
                val work = parse(dir, JSONObject(json), user, read)
                if (work.tracks.isNotEmpty()) add(work)
            }
        }
    }

    suspend fun disconnect(context: Context) = withContext(Dispatchers.IO) {
        changes.withLock {
            NpPrefs.setParkSource(context, null)
            currentCatalog.value = null
        }
    }

    internal fun parse(dir: String, task: JSONObject, user: Int, read: (String) -> String): ParkWork {
        val source = task.getString("source")
        val id = task.getString("id")
        val base = ParkPaths.directory(dir, source, id, user)
        val title = task.getString("title")
        val completed = task.getJSONArray("completed").strings().toSet()
        val chapters = task.getJSONArray("chapters").objects().filter { it.getString("id") in completed }
        require(chapters.size == completed.size) { "$title · 已完成章节与目录不一致" }
        val tracks = chapters.flatMap { chapter ->
            val chapterId = chapter.getString("id")
            val label = chapter.getString("title")
            when (task.getString("media")) {
                "video" -> {
                    val relative = ParkPaths.episode(task.getJSONObject("videoFiles").getString(chapterId), chapterId)
                    val ext = relative.substringAfterLast('.')
                    val video = ext == "m3u8" || requireNotNull(MediaTypes.video(relative))
                    listOf(ParkTrack("$base/$relative", if (label.isBlank()) title else label, emptyList(), video, null, emptyList()))
                }
                "bundle" -> {
                    val folder = "$base/${ParkPaths.digest(chapterId)}"
                    val manifest = JSONObject(read("$folder/bundle.json"))
                    require(manifest.getBoolean("complete")) { "$title · $label 的资源清单尚未完成" }
                    val prefix = if (label.isNotBlank() && label != title) listOf(label) else emptyList()
                    bundle(folder, prefix, manifest)
                }
                else -> throw IOException("不支持的下载任务 · $title")
            }
        }
        return ParkWork("$source:$id", title, source, tracks)
    }

    internal fun bundle(folder: String, prefix: List<String>, manifest: JSONObject): List<ParkTrack> {
        val rows = manifest.getJSONArray("entries").objects()
        val byId = rows.associateBy { it.getString("id") }
        require(byId.size == rows.size && rows.size <= 10000) { "资源清单 ID 重复或条目过多" }
        fun parent(row: JSONObject): String? = if (row.isNull("parent")) null else row.getString("parent")
        fun path(row: JSONObject) = folder + "/" + ParkPaths.attachment(row.getString("id"), row.getString("file"))
        fun size(row: JSONObject) = row.getLong("size").also { require(it > 0) { "零字节资源" } }
        val subtitles = rows.filter { it.getString("type") == "subtitle" }.groupBy { parent(it) }
        return rows.filter { it.getString("type") in listOf("audio", "video") }.map { row ->
            val ancestors = mutableListOf<String>()
            val visited = mutableSetOf<String>()
            var next = parent(row)
            while (next != null) {
                require(visited.add(next)) { "资源清单存在循环目录" }
                val dir = requireNotNull(byId[next]) { "找不到上级目录 $next" }
                require(dir.getString("type") == "directory") { "上级节点不是文件夹" }
                ancestors.add(dir.getString("name"))
                next = parent(dir)
            }
            val ids = linkedSetOf<String>()
            if (!row.isNull("subtitleIds")) ids.addAll(row.getJSONArray("subtitleIds").strings())
            val name = row.getString("name")
            val stem = name.substringBeforeLast('.')
            subtitles[parent(row)]?.forEach { sub ->
                if (sub.getString("name").substringBeforeLast('.').equals(stem, true)) ids.add(sub.getString("id"))
            }
            val linked = ids.map { sid ->
                val sub = requireNotNull(byId[sid]) { "$name · 找不到字幕 $sid" }
                require(sub.getString("type") == "subtitle" && parent(row) == parent(sub)) { "字幕不在当前目录" }
                ParkSubtitle(sub.getString("name"), path(sub), size(sub))
            }
            ParkTrack(path(row), name, prefix + ancestors.asReversed(), row.getString("type") == "video", size(row), linked)
        }
    }

    /** Resolve against the validated media playlist, including nested video/audio renditions. */
    fun sequenceStart(context: Context, segment: Uri): Uri {
        val url = segment.toString()
        val playlist = url.substringBeforeLast(".part.hls/").toUri()
        val directory = playlist.toString().substringBeforeLast('/') + "/"
        val start = (open(context, playlist) as ParkPlaylist).use {
            it.sequenceStart(url.removePrefix(directory))
        }
        return (directory + start).toUri()
    }

    fun open(context: Context, uri: Uri): MediaReader {
        val parts = uri.pathSegments
        if (parts.size < 3) throw IOException("HentaiPark 资源地址缺少文件名")
        val current = catalog ?: throw IOException("请重新进入 HentaiPark 媒体库")
        val track = current.tracks[parts[1]] ?: throw IOException("当前媒体库中找不到此音视频")
        val relative = parts.drop(2).joinToString("/")
        if (uri.scheme != "content" || uri.query != null || uri.fragment != null || parts.any { '/' in it } ||
            !ParkPaths.resource(track.file, relative)) throw IOException("拒绝访问未关联的资源")
        val path = track.path.substringBeforeLast('/') + "/" + relative
        val file = RootMedia.parkFile(context, path, current.source)
        if (file.size <= 0 || (relative == track.file && track.size != null && track.size != file.size)) {
            file.close()
            throw IOException("${track.name} · 文件大小与清单不符")
        }
        if (!relative.endsWith(".m3u8")) return file
        return file.use { ParkPlaylist(relative.substringAfterLast('/'), it.text(), it.modified) }
    }

    suspend fun captions(context: Context, sub: ParkSubtitle) = withContext(Dispatchers.IO) {
        val current = catalog ?: throw IOException("请重新进入 HentaiPark 媒体库")
        RootMedia.parkFile(context, sub.path, current.source).use { file ->
            require(file.size == sub.size) { "字幕大小与清单不符" }
            ParkCaptions.parse(sub.path.substringAfterLast('.'), file.text())
        }
    }

    private fun RootFile.text(): String {
        if (size !in 1L..ParkDatabase.LIMIT.toLong()) throw IOException("清单或字幕长度不合法 · $size")
        val data = ByteArrayOutputStream(size.toInt())
        val block = ByteArray(minOf(size.toInt(), 65536))
        while (data.size() < size) {
            val count = read(data.size().toLong(), minOf(block.size, size.toInt() - data.size()), block)
            if (count == 0) throw IOException("读取清单或字幕时文件被截断")
            data.write(block, 0, count)
        }
        return data.toByteArray().decodeToString(throwOnInvalidSequence = true).removePrefix("\uFEFF")
    }

    private fun JSONArray.strings() = List(length()) { getString(it) }
    private fun JSONArray.objects() = List(length()) { getJSONObject(it) }
}

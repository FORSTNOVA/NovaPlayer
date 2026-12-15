package com.novaplayer.app.data

import android.net.Uri
import java.io.IOException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.json.JSONObject

/** User-selected download tree. No installed package or task database is required. */
internal object ParkFolders {
    suspend fun scan(root: Uri, list: (Uri) -> List<RootItem>, read: (String) -> String): List<ParkWork> {
        ParkPaths.checkFolder(root.pathSegments, browsing = false)
        val works = linkedMapOf<String, MutableList<ParkTrack>>()
        val queue = ArrayDeque<Uri>()
        queue.add(root)
        var visited = 0
        while (queue.isNotEmpty()) {
            currentCoroutineContext().ensureActive()
            val uri = queue.removeFirst()
            val parts = uri.pathSegments
            val folder = parts.joinToString("/")
            if (++visited > 30000 || parts.size > 64) {
                throw IOException("目录范围过大，请选择更具体的下载文件夹 · $folder")
            }
            val start = ParkPaths.workIndex(parts)
            val children = list(uri).sortedBy { it.name }
            if (start == null || parts.size == start + 2) {
                for (child in children) {
                    if (child.directory && (start == null || ParkPaths.isChapter(child.name))) {
                        queue.add(uri.buildUpon().appendPath(child.name).build())
                    }
                }
            }
            if (start != null) {
                val work = parts.take(start + 2).joinToString("/")
                val suffix = parts.drop(start + 2)
                require(suffix.isEmpty() || (suffix.size == 1 && ParkPaths.isChapter(suffix.single()))) {
                    "请选择下载目录、作品目录或章节目录，不能单独选择分片目录"
                }
                for (file in children.filterNot { it.directory }) {
                    val path = "$folder/${file.name}"
                    val tracks = if (file.name == "bundle.json") {
                        require(suffix.size == 1) { "清单不在章节目录 · $path" }
                        val manifest = JSONObject(read(path))
                        require(manifest.getBoolean("complete")) { "资源清单尚未完成 · $path" }
                        ParkLibrary.bundle(folder, emptyList(), manifest)
                    } else {
                        require(file.size > 0) { "视频文件为空 · $path" }
                        val video = file.name.endsWith(".m3u8") || requireNotNull(MediaTypes.video(file.name))
                        val label = if (suffix.isEmpty()) file.name
                            else suffix.single().removePrefix("episode_").take(8) + " · " + file.name
                        listOf(ParkTrack(path, label, emptyList(), video, file.size, emptyList()))
                    }
                    if (tracks.isNotEmpty()) works.getOrPut(work) { mutableListOf() }.addAll(tracks)
                }
            }
        }
        if (works.isEmpty()) throw IOException(
            "所选目录下未找到 HentaiPark 离线音视频。请选择保留来源和作品两层哈希目录的下载文件夹。")
        return works.toSortedMap().map { (work, tracks) ->
            val id = work.substringAfterLast('/').take(10)
            val source = work.substringBeforeLast('/').substringAfterLast('/').take(8)
            val singleAudio = tracks.size == 1 && !tracks.single().video
            val title = if (singleAudio) tracks.single().name else "作品 $id"
            val detail = if (singleAudio) "来源 $source · 作品 $id" else "来源 $source"
            ParkWork(work, title, detail, tracks)
        }
    }
}

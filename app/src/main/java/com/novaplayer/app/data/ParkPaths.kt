package com.novaplayer.app.data

import java.io.IOException
import java.security.MessageDigest

internal object ParkPaths {
    private const val APP = ParkDatabase.PACKAGE
    private val hash = Regex("[0-9a-f]{64}")
    private val video = Regex("video_[0-9]+p[.][a-z0-9]+")
    private val pieces = Regex("[0-9]+[.](mp4|ts)")

    fun digest(id: String): String = MessageDigest.getInstance("SHA-256")
        .digest(id.toByteArray()).joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') }

    fun directory(dir: String, source: String, work: String, user: Int): String {
        require(dir.endsWith("/${digest(source)}/${digest(work)}")) { "作品目录与下载记录不一致" }
        val shared = "/storage/emulated/$user/"
        val external = "${shared}Android/data/"
        val privateRoot = "/data/user/$user/"
        val path = when {
            dir.startsWith("$external$APP/files/") -> "external/" + dir.removePrefix(external)
            dir.startsWith("$privateRoot$APP/files/") -> "private/" + dir.removePrefix(privateRoot)
            user == 0 && dir.startsWith("/data/data/$APP/files/") -> "private/" + dir.removePrefix("/data/data/")
            dir.startsWith("/data/media/$user/Android/data/$APP/files/") ->
                "external/" + dir.removePrefix("/data/media/$user/Android/data/")
            dir.startsWith(shared) && !dir.startsWith("${shared}Android/") -> "shared/" + dir.removePrefix(shared)
            else -> throw IOException("下载目录不在当前用户的 HentaiPark 或内部共享存储范围内 · $dir")
        }
        require(path.split('/').all { it.isNotBlank() && it != "." && it != ".." && '\u0000' !in it }) {
            "无效的 HentaiPark 目录"
        }
        return path
    }

    fun episode(path: String, chapter: String): String {
        val name = path.substringAfterLast('/')
        require(isVideoFile(name)) {
            "不支持的视频文件 $name"
        }
        require(path == name || path == "episode_${digest(chapter)}/$name") { "分集路径与章节不一致" }
        return path
    }

    fun attachment(id: String, name: String): String {
        require(name.substringBeforeLast('.') == digest(id) && '/' !in name) { "资源文件名与清单不一致" }
        require(MediaTypes.video(name) != null || name.substringAfterLast('.') in setOf("m3u8", "lrc", "srt", "vtt")) {
            "不支持的资源格式 $name"
        }
        return name
    }

    /** Allowed relative resources of a single offline playlist, including separated audio. */
    fun resource(main: String, relative: String): Boolean {
        if (relative == main) return true
        if (!main.endsWith(".m3u8")) return false
        val prefix = "$main.part.tracks/"
        val base = if (relative.startsWith(prefix)) {
            val track = relative.removePrefix(prefix)
            if (track == "video.m3u8" || track == "audio.m3u8") return true
            val playlist = track.substringBefore(".part.hls/")
            if (playlist != "video.m3u8" && playlist != "audio.m3u8") return false
            prefix + playlist
        } else main
        val folder = "$base.part.hls/"
        return relative.startsWith(folder) && pieces.matches(relative.removePrefix(folder))
    }

    fun isChapter(name: String) = hash.matches(name.removePrefix("episode_"))

    fun isVideoFile(name: String) = video.matches(name) &&
        (name.endsWith(".m3u8") || MediaTypes.video(name) != null)

    // The first two adjacent hashes identify a source and a work, even when a chapter was picked.
    fun workIndex(path: List<String>) = (1 until path.lastIndex).firstOrNull { n ->
        hash.matches(path[n]) && hash.matches(path[n + 1])
    }

    fun checkFolder(path: List<String>, browsing: Boolean) {
        val valid = when (path.firstOrNull()) {
            "private", "external" -> if (path.size < 3) browsing else path[2] == "files"
            "shared" -> if (path.size == 1) browsing else !path[1].equals("Android", true)
            else -> false
        }
        if (!valid || path.any { it.isEmpty() || it == "." || it == ".." || '\u0000' in it }) {
            throw IOException("请选择应用的 files 目录或内部存储中的下载文件夹")
        }
    }

    /** A manual selection authorizes only Park resources below that root, never a database. */
    fun checkFile(path: List<String>, root: String? = null) {
        if (root != null) {
            val prefix = root.split('/')
            checkFolder(prefix, browsing = false)
            if (path.take(prefix.size) != prefix) throw IOException("文件不在所选下载目录内")
        } else if (path.first() != "shared" && path.getOrNull(1) != APP) {
            throw IOException("不是默认 HentaiPark 应用目录")
        }
        checkFolder(path, browsing = false)
        val start = workIndex(path) ?: throw IOException("缺少 HentaiPark 作品目录")
        val files = path.drop(start + 2)
        if (files.isEmpty() || (files.size == 1 && isChapter(files.first()))) throw IOException("缺少资源文件名")
        val inside = isChapter(files.first())
        val local = if (inside) files.drop(1) else files
        val main = local.first()
        val isMedia = (video.matches(main) || hash.matches(main.substringBeforeLast('.'))) &&
            (MediaTypes.video(main) != null || main.substringAfterLast('.') in setOf("m3u8", "lrc", "srt", "vtt"))
        val manifest = inside && local.size == 1 && main == "bundle.json"
        // For a segment the first component names its playlist's companion directory.
        val playlist = main.removeSuffix(".part.hls").removeSuffix(".part.tracks")
        val nested = local.size > 1 && playlist.endsWith(".m3u8") &&
            (video.matches(playlist) || hash.matches(playlist.removeSuffix(".m3u8"))) &&
            resource(playlist, local.joinToString("/"))
        if (!(manifest || (local.size == 1 && isMedia) || nested)) throw IOException("拒绝访问清单外文件")
    }
}

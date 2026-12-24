package com.novaplayer.app.ui

import android.net.Uri

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.novaplayer.app.data.ParkLibrary
import com.novaplayer.app.data.ParkWork
import com.novaplayer.app.data.RootMedia
import java.io.IOException
import org.json.JSONException

@Composable
internal fun ParkScreen(onBack: () -> Unit, onLibrary: () -> Unit, onPlay: (ParkWork, Int) -> Unit) {
    val context = LocalContext.current.applicationContext
    val catalog by ParkLibrary.updates.collectAsState()
    val library = catalog
    var root by rememberSaveable { mutableStateOf(library?.root) }
    var picking by rememberSaveable { mutableStateOf(false) }
    var request by rememberSaveable { mutableStateOf(false) }
    var failure by rememberSaveable { mutableStateOf<String?>(null) }
    var workId by rememberSaveable { mutableStateOf<String?>(null) }
    var path by rememberSaveable { mutableStateOf(listOf<String>()) }
    var query by rememberSaveable { mutableStateOf("") }
    var searching by rememberSaveable { mutableStateOf(false) }
    var video by rememberSaveable { mutableStateOf(library == null || library.works.any { it.video }) }
    var menu by remember { mutableStateOf(false) }
    var confirm by rememberSaveable { mutableStateOf(false) }
    val scroll = rememberLazyListState()
    val selected = library?.works?.find { it.id == workId }
    fun back() {
        when {
            path.isNotEmpty() -> path = path.dropLast(1)
            selected != null -> workId = null
            searching -> { query = ""; searching = false }
            else -> onBack()
        }
    }
    fun connect(folder: Uri?) {
        root = folder
        failure = null
        request = true
    }
    BackHandler(onBack = ::back)
    if (picking) RootFolderPicker(onClose = { picking = false }, park = true) { folder ->
        picking = false
        connect(folder)
    }
    if (confirm) ConfirmAction("断开 HentaiPark？", "将移除媒体库和播放队列中的专用条目。原文件、列表引用和续播进度会保留。",
        "断开", { confirm = false }) {
        ParkLibrary.disconnect()
        root = null
        confirm = false
        failure = null
        workId = null
        path = emptyList()
        query = ""
    }
    LaunchedEffect(request) {
        if (request) {
            try {
                val result = ParkLibrary.refresh(context, root, library)
                video = result.works.any { it.video }
                query = ""
                searching = false
                workId = null
                path = emptyList()
                scroll.requestScrollToItem(0)
            } catch (e: IOException) {
                failure = "读取失败 · ${e.message}"
            } catch (e: JSONException) {
                failure = "下载清单格式错误 · ${e.message}"
            } catch (e: IllegalArgumentException) {
                failure = "资源校验失败 · ${e.message}"
            } catch (e: SecurityException) {
                failure = "目录授权失败 · ${e.message}"
            } finally {
                request = false
            }
        }
    }
    if (searching && selected == null) {
        SearchHeader(query, "搜索作品、来源或音轨", { query = it; scroll.requestScrollToItem(0) }, ::back)
    } else {
        PageTitle("HentaiPark", ::back) {
            if (library != null && selected == null && !request) {
                ActionIcon(Icons.Default.Search, "搜索离线下载") { searching = true }
                ActionIcon(Icons.Default.MoreVert, "管理连接") { menu = true }
            }
        }
    }
    if (menu && library != null) ActionSheet("管理连接", { menu = false }) {
        OptionRow(Icons.Default.Refresh, "刷新下载") { menu = false; connect(library.root) }
        OptionRow(Icons.Default.FolderOpen, "更换下载根目录") { menu = false; picking = true }
        if (library.root != null) OptionRow(Icons.Default.Storage, "读取默认应用的下载记录") {
            menu = false
            connect(null)
        }
        OptionRow(Icons.Default.LinkOff, "断开连接", destructive = true) { menu = false; confirm = true }
    }
    if (request) {
        LinearProgressIndicator(Modifier.fillMaxWidth())
        Text(if (root == null) "正在读取下载记录，请留意 Root 授权提示" else "正在扫描所选下载目录",
            Modifier.padding(20.dp))
    } else {
        failure?.let { message ->
            ErrorNotice(if (library == null) message else "$message\n连接未更新，当前仍是上次的扫描结果。") { connect(root) }
        }
        when {
            library == null -> {
                LazyColumn(contentPadding = PaddingValues(bottom = 20.dp)) {
                    item {
                        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Icon(Icons.Default.OfflinePin, null, Modifier.size(42.dp), tint = MaterialTheme.colorScheme.primary)
                            Text("连接离线下载", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                            Text("两种方式都需要 Root。连接后，音视频会同时出现在媒体库。青播会保存播放进度，专用条目不写入最近播放。",
                                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        OptionRow(Icons.Default.FolderOpen, "手动选择下载根目录", "适用于自定义下载目录或未安装原应用的设备",
                            trailing = { Icon(Icons.Default.ChevronRight, null) }) { picking = true }
                        OptionRow(Icons.Default.Storage, "通过 Root 读取下载", "按默认应用的下载记录和章节顺序读取",
                            trailing = { Icon(Icons.Default.ChevronRight, null) }) { connect(null) }
                    }
                }
            }
            selected != null -> key(selected.id, path) {
                WorkContents(selected, path, { path = path + it }, { onPlay(selected, it) })
            }
            else -> {
                val works = library.works
                val visible = remember(works, video, query) {
                    val term = query.trim()
                    works.filter { it.video == video && (it.title.contains(term, true) ||
                        it.source.contains(term, true) || it.tracks.any { t -> t.name.contains(term, true) }) }
                }
                FilterStrip(listOf("视频 · ${works.count { it.video }}", "音声 · ${works.count { !it.video }}"),
                    if (video) 0 else 1) {
                    video = it == 0
                    scroll.requestScrollToItem(0)
                }
                LazyColumn(state = scroll, contentPadding = PaddingValues(bottom = 20.dp)) {
                    if (!searching) item {
                        OptionRow(Icons.Default.CheckCircle, "${library.tracks.size} 项已加入媒体库",
                            library.root?.let { RootMedia.label(it) }, trailing = {
                                Text("查看", color = MaterialTheme.colorScheme.primary)
                            }, onClick = onLibrary)
                    }
                    if (visible.isEmpty()) item {
                        Text(if (query.isBlank()) "此分类还没有已完成的下载" else "没有匹配的作品", Modifier.padding(20.dp))
                    }
                    items(visible, key = { it.id }) { work ->
                        ParkRow(if (video) Icons.Default.Videocam else Icons.Default.MusicNote,
                            work.title, "${work.source} · ${work.tracks.size} 项") { workId = work.id }
                    }
                }
            }
        }
    }
}

@Composable
private fun WorkContents(work: ParkWork, path: List<String>, enter: (String) -> Unit, play: (Int) -> Unit) {
    val rows = remember(work, path) { work.tracks.withIndex().filter { it.value.folders.take(path.size) == path } }
    val dirs = rows.mapNotNull { it.value.folders.getOrNull(path.size) }.distinct()
    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(work.title, style = MaterialTheme.typography.titleLarge)
                Text((listOf(work.source) + path).joinToString(" / "), style = MaterialTheme.typography.bodyMedium)
                Button(onClick = { play(0) }) {
                    Icon(Icons.Default.PlayArrow, null)
                    Text("播放整部作品 · ${work.tracks.size} 项")
                }
            }
        }
        items(dirs) { folder ->
            val count = rows.count { it.value.folders.getOrNull(path.size) == folder }
            ParkRow(Icons.Default.FolderOpen, folder, "$count 项") { enter(folder) }
        }
        items(rows.filter { it.value.folders.size == path.size }) { (index, track) ->
            val label = buildList {
                add("第 ${index + 1} 项")
                add(if (track.file.endsWith(".m3u8")) "离线 HLS" else track.file.substringAfterLast('.').uppercase())
                if (track.subtitles.isNotEmpty()) add("${track.subtitles.size} 条字幕")
            }
            ParkRow(if (track.video) Icons.Default.Videocam else Icons.Default.MusicNote,
                track.name, label.joinToString(" · ")) { play(index) }
        }
    }
}

@Composable
private fun ParkRow(icon: ImageVector, title: String, detail: String, click: () -> Unit) {
    OptionRow(icon, title, detail, trailing = { Icon(Icons.Default.ChevronRight, null) }, onClick = click)
}

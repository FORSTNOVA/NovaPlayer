package com.novaplayer.app.ui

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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.novaplayer.app.data.ParkLibrary
import com.novaplayer.app.data.ParkSource
import com.novaplayer.app.data.ParkWork
import com.novaplayer.app.data.RootMedia

@Composable
internal fun ParkScreen(
    connection: ParkConnection,
    onBack: () -> Unit,
    onLibrary: () -> Unit,
    onPlay: (ParkWork, Int) -> Unit,
) {
    val catalog by ParkLibrary.updates.collectAsState()
    val library = catalog
    val source = library?.source
    var picking by rememberSaveable { mutableStateOf(false) }
    var workId by rememberSaveable(source) { mutableStateOf<String?>(null) }
    var path by rememberSaveable(source) { mutableStateOf(listOf<String>()) }
    var query by rememberSaveable(source) { mutableStateOf("") }
    var searching by rememberSaveable(source) { mutableStateOf(false) }
    var video by rememberSaveable(source) { mutableStateOf(library == null || library.works.any { it.video }) }
    var menu by remember { mutableStateOf(false) }
    var confirm by rememberSaveable { mutableStateOf(false) }
    val scroll = key(source) { rememberLazyListState() }
    val selected = library?.works?.find { it.id == workId }
    fun back() {
        when {
            path.isNotEmpty() -> path = path.dropLast(1)
            selected != null -> workId = null
            searching -> { query = ""; searching = false }
            else -> onBack()
        }
    }
    BackHandler(onBack = ::back)
    if (picking) RootFolderPicker(onClose = { picking = false }, park = true) { folder ->
        picking = false
        connection.connect(ParkSource.Folder(folder))
    }
    if (confirm) ConfirmAction("断开 HentaiPark？", "将忘记此来源，停止自动连接，并从媒体库和队列移除专用条目。原文件、播放列表和续播进度会保留。",
        "断开", { confirm = false }) {
        confirm = false
        connection.disconnect()
    }
    if (searching && selected == null) {
        SearchHeader(query, "搜索作品、来源或音轨", { query = it; scroll.requestScrollToItem(0) }, ::back)
    } else {
        PageTitle("HentaiPark", ::back) {
            if (library != null && selected == null && !connection.loading) {
                ActionIcon(Icons.Default.Search, "搜索离线下载") { searching = true }
                ActionIcon(Icons.Default.MoreVert, "管理连接") { menu = true }
            }
        }
    }
    if (menu && library != null) ActionSheet("管理连接", { menu = false }) {
        OptionRow(Icons.Default.Refresh, "刷新下载") { menu = false; connection.connect(library.source) }
        OptionRow(Icons.Default.FolderOpen, "更换下载根目录") { menu = false; picking = true }
        if (source is ParkSource.Folder) OptionRow(Icons.Default.Storage, "读取默认应用的下载记录") {
            menu = false
            connection.connect(ParkSource.Database)
        }
        OptionRow(Icons.Default.LinkOff, "断开连接", destructive = true) { menu = false; confirm = true }
    }
    if (connection.loading) {
        LinearProgressIndicator(Modifier.fillMaxWidth())
        Text(when (connection.target) {
            ParkSource.Database -> "正在读取下载记录，请留意 Root 授权提示"
            is ParkSource.Folder -> "正在扫描所选下载目录"
            null -> "正在断开连接"
        }, Modifier.padding(20.dp))
    } else {
        connection.failure?.let { message ->
            ErrorNotice(if (library == null) message else "$message\n当前仍显示上次的扫描结果。", connection::retry)
        }
        when {
            library == null -> {
                LazyColumn(contentPadding = PaddingValues(bottom = 20.dp)) {
                    item {
                        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Icon(Icons.Default.OfflinePin, null, Modifier.size(42.dp), tint = MaterialTheme.colorScheme.primary)
                            Text("连接离线下载", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                            Text("两种方式都需要 Root。连接成功后，青播会记住来源，每次打开时自动读取并加入媒体库。专用条目保留进度，不写入最近播放。",
                                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (connection.saved != null) {
                            OptionRow(Icons.Default.LinkOff, "断开连接", "忘记上次的来源，停止自动读取",
                                destructive = true) { confirm = true }
                        }
                        OptionRow(Icons.Default.FolderOpen, "手动选择下载根目录", "适用于自定义下载目录或未安装原应用的设备",
                            trailing = { Icon(Icons.Default.ChevronRight, null) }) { picking = true }
                        OptionRow(Icons.Default.Storage, "通过 Root 读取下载", "按默认应用的下载记录和章节顺序读取",
                            trailing = { Icon(Icons.Default.ChevronRight, null) }) { connection.connect(ParkSource.Database) }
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
                            "自动读取 · ${library.source.label()}", trailing = {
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

private fun ParkSource.label(): String = when (this) {
    ParkSource.Database -> "默认应用的下载记录"
    is ParkSource.Folder -> RootMedia.label(uri)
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

package com.novaplayer.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.novaplayer.app.data.ParkLibrary
import com.novaplayer.app.data.ParkWork
import java.io.IOException
import org.json.JSONException

@Composable
internal fun ParkScreen(onBack: () -> Unit, onPlay: (ParkWork, Int) -> Unit, onDisconnect: () -> Unit) {
    val context = LocalContext.current.applicationContext
    var catalog by remember { mutableStateOf(ParkLibrary.catalog) }
    var request by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var workId by rememberSaveable { mutableStateOf<String?>(null) }
    var path by rememberSaveable { mutableStateOf(listOf<String>()) }
    var query by rememberSaveable { mutableStateOf("") }
    var video by rememberSaveable { mutableStateOf(true) }
    val library = catalog
    val selected = library?.works?.find { it.id == workId }
    fun back() {
        when {
            path.isNotEmpty() -> path = path.dropLast(1)
            selected != null -> workId = null
            else -> onBack()
        }
    }
    BackHandler { back() }
    LaunchedEffect(request) {
        if (request > 0) {
            loading = true
            error = null
            try {
                val result = ParkLibrary.refresh(context)
                catalog = result
                video = result.works.any { it.video }
                query = ""
                workId = null
                path = emptyList()
            } catch (e: IOException) {
                error = "读取失败 · ${e.message}"
            } catch (e: JSONException) {
                error = "下载清单格式错误 · ${e.message}"
            } catch (e: IllegalArgumentException) {
                error = "资源校验失败 · ${e.message}"
            } finally {
                loading = false
            }
        }
    }
    Column(Modifier.fillMaxSize().statusBarsPadding().padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { back() }, modifier = Modifier.glass(24.dp)) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回")
            }
            Spacer(Modifier.width(12.dp))
            Text("HentaiPark", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold)
            if (library != null && selected == null) {
                IconButton(onClick = { request++ }, enabled = !loading) { Icon(Icons.Default.Refresh, "刷新下载") }
                TextButton(onClick = {
                    onDisconnect()
                    ParkLibrary.disconnect()
                    catalog = null
                    request = 0
                    error = null
                }, enabled = !loading) { Text("断开") }
            }
        }
        val failure = error
        when {
            loading -> {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text("正在读取下载记录，请留意 Root 授权提示", Modifier.padding(vertical = 16.dp))
            }
            library == null || failure != null -> {
                LazyColumn {
                    item {
                        Column(Modifier.fillMaxWidth().glass(28.dp).padding(22.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            Icon(Icons.Default.FolderOpen, null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.primary)
                            Text("本机离线作品", style = MaterialTheme.typography.titleLarge)
                            Text("通过 Root 只读查询当前用户的 HentaiPark 下载记录和资源清单。仅列出已完成章节，播放时读取原文件。")
                            Text("目录仅在本次应用进程中保留。播放进度会保存在本机，作品不加入普通媒体库和最近播放。",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (failure != null) Text(failure, color = MaterialTheme.colorScheme.error)
                            Button(onClick = { request++ }, Modifier.fillMaxWidth()) {
                                Text(if (failure == null) "通过 Root 读取下载" else "重新读取")
                            }
                        }
                    }
                }
            }
            selected != null -> key(selected.id, path) {
                WorkContents(selected, path, { path = path + it }, { onPlay(selected, it) })
            }
            else -> {
                val works = library.works
                val visible = remember(works, video, query) {
                    works.filter { it.video == video && (it.title.contains(query.trim(), true) ||
                        it.source.contains(query.trim(), true) || it.tracks.any { t -> t.name.contains(query.trim(), true) }) }
                }
                Row(Modifier.fillMaxWidth().glass(28.dp).padding(4.dp)) {
                    FilterPill("视频 · ${works.count { it.video }}", video, { video = true }, Modifier.weight(1f))
                    FilterPill("音声 · ${works.count { !it.video }}", !video, { video = false }, Modifier.weight(1f))
                }
                Spacer(Modifier.height(12.dp))
                MediaSearchField(query, { query = it }, Modifier.glass(28.dp), "搜索作品、来源或音轨")
                Spacer(Modifier.height(12.dp))
                key(video, query) {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (visible.isEmpty()) item {
                            Text(if (query.isEmpty()) "此分类还没有已完成的下载" else "没有匹配的作品",
                                Modifier.padding(16.dp))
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
}

@Composable
private fun WorkContents(work: ParkWork, path: List<String>, enter: (String) -> Unit, play: (Int) -> Unit) {
    val rows = remember(work, path) { work.tracks.withIndex().filter { it.value.folders.take(path.size) == path } }
    val dirs = rows.mapNotNull { it.value.folders.getOrNull(path.size) }.distinct()
    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Column(Modifier.fillMaxWidth().glass(24.dp).padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
    Row(Modifier.fillMaxWidth().frost(22.dp).clickable(onClick = click).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(28.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, maxLines = 3, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(4.dp))
            Text(detail, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
    }
}

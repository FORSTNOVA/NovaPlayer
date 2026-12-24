package com.novaplayer.app.ui

import android.net.Uri
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.compose.ui.unit.dp
import com.novaplayer.app.data.RootItem
import com.novaplayer.app.data.RootMedia
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun RootFolderPicker(onClose: () -> Unit, park: Boolean = false, onAdd: (Uri) -> Unit) {
    val context = LocalContext.current.applicationContext
    var folder by rememberSaveable { mutableStateOf<Uri?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    val current = folder
    var children by remember(current, attempt) { mutableStateOf<List<RootItem>?>(null) }
    var error by remember(current, attempt) { mutableStateOf<String?>(null) }
    var query by remember(current) { mutableStateOf("") }
    val inside = current != null && current.pathSegments.size >= 2
    val packageLevel = park && current != null && current.pathSegments.size == 2 &&
        current.pathSegments.first() != "shared"

    fun up() {
        folder = if (inside) {
            val parts = requireNotNull(current).pathSegments.dropLast(1)
            Uri.Builder().scheme("content").authority(RootMedia.AUTHORITY)
                .apply { parts.forEach { appendPath(it) } }.build()
        } else null
    }

    LaunchedEffect(current, attempt) {
        if (current != null) {
            try {
                children = withContext(Dispatchers.IO) {
                    RootMedia.retryAuthorization()
                    RootMedia.list(context, current, park)
                }
            } catch (e: IOException) {
                error = "读取失败 · ${e.message}"
            } catch (e: SecurityException) {
                error = "授权失败 · ${e.message}"
            }
        }
    }
    Dialog(onDismissRequest = { if (current == null) onClose() else up() },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val view = LocalView.current
        val dark = isSystemInDarkTheme()
        SideEffect {
            val window = (view.parent as DialogWindowProvider).window
            val bars = WindowCompat.getInsetsController(window, view)
            bars.isAppearanceLightStatusBars = !dark
            bars.isAppearanceLightNavigationBars = !dark
        }
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.safeDrawingPadding().widthIn(max = 780.dp).fillMaxSize()) {
                PageTitle(if (park) "选择下载根目录" else "添加 Root 目录",
                    onBack = { if (current == null) onClose() else up() }) {
                    if (current != null) ActionIcon(Icons.Default.Close, "取消选择", onClick = onClose)
                }
                if (current == null) {
                    LazyColumn {
                        item {
                            Text(if (park) "选择应用的 files 目录或存放离线下载的文件夹。不需要安装原应用。"
                                else "在 Root 管理器中授权青播后，可以选择应用或子目录，只读扫描其中的音视频。",
                                Modifier.padding(horizontal = 20.dp, vertical = 12.dp))
                            if (park) OptionRow(Icons.Default.PhoneAndroid, "内部存储", "自定义下载目录") {
                                folder = RootMedia.shared
                            }
                            OptionRow(Icons.Default.FolderOpen, "Android/data", "应用的外部数据目录") {
                                folder = RootMedia.external
                            }
                            OptionRow(Icons.Default.AdminPanelSettings, "应用私有数据", "/data/user") {
                                folder = RootMedia.privateData
                            }
                            Text("目录和媒体名称会保存在本机。仅选择你有权访问的内容。", Modifier.padding(20.dp),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                } else {
                    Text(RootMedia.label(current), Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    val list = children
                    val failure = error
                    when {
                        failure != null -> ErrorNotice(failure) { attempt++ }
                        list == null -> {
                            LinearProgressIndicator(Modifier.fillMaxWidth())
                            Text("正在读取目录，请留意 Root 授权提示", Modifier.padding(20.dp))
                        }
                        else -> {
                            val folders = remember(list) { list.filter { it.directory }.sortedBy { it.name.lowercase() } }
                            val visible = remember(folders, query) { folders.filter { it.name.contains(query.trim(), true) } }
                            if (folders.isNotEmpty()) {
                                OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                                    singleLine = true, leadingIcon = { Icon(Icons.Default.Search, null) },
                                    trailingIcon = { if (query.isNotEmpty()) ActionIcon(Icons.Default.Clear, "清空搜索") { query = "" } },
                                    placeholder = { Text("搜索包名或文件夹") })
                            }
                            key(current, query) {
                                LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
                                    if (visible.isEmpty()) item {
                                        Text(if (query.isBlank()) "没有子目录" else "没有匹配的目录", Modifier.padding(20.dp))
                                    }
                                    items(visible, key = { it.name }) { item ->
                                        OptionRow(Icons.Default.FolderOpen, item.name,
                                            trailing = { Icon(Icons.Default.ChevronRight, null) }) {
                                            folder = current.buildUpon().appendPath(item.name).build()
                                        }
                                    }
                                }
                            }
                            if (inside && !packageLevel) {
                                Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    Text(if (park) "包含子目录，保留下载结构" else "本层 ${list.size - folders.size} 项，另含子目录",
                                        Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                                    Spacer(Modifier.width(8.dp))
                                    Button(onClick = { onAdd(current) }) { Text(if (park) "扫描此目录" else "添加此目录") }
                                }
                            }
                            if (packageLevel) Text("进入存放下载文件的子目录后再扫描。", Modifier.padding(16.dp))
                        }
                    }
                }
            }
        }
    }
}

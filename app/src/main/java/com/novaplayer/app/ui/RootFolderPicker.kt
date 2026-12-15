package com.novaplayer.app.ui

import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.novaplayer.app.data.RootItem
import com.novaplayer.app.data.RootMedia
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun RootFolderPicker(onClose: () -> Unit, park: Boolean = false, onAdd: (Uri) -> Unit) {
    val context = LocalContext.current.applicationContext
    var folder by remember { mutableStateOf<Uri?>(null) }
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
                error = requireNotNull(e.message)
            }
        }
    }
    AlertDialog(
        onDismissRequest = { if (current == null) onClose() else up() },
        title = { Text(if (park) "选择下载根目录" else "添加 Root 目录") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (current == null) {
                    if (park) {
                        Text("通过 Root 选择应用的 files 目录，或存放 HentaiPark 下载的文件夹。仅扫描所选目录及其子目录。")
                        OutlinedButton(onClick = { folder = RootMedia.shared }, Modifier.fillMaxWidth()) {
                            Text("内部存储 · 自定义下载目录")
                        }
                    } else {
                        Text("需要在 Root 管理器中授权青播。选择应用或子目录后，只读扫描其中的音视频。")
                        Text("目录和媒体名称会保存在本机。仅选择你有权访问的内容。", style = MaterialTheme.typography.bodySmall)
                    }
                    OutlinedButton(onClick = { folder = RootMedia.external }, Modifier.fillMaxWidth()) {
                        Text("Android/data")
                    }
                    OutlinedButton(onClick = { folder = RootMedia.privateData }, Modifier.fillMaxWidth()) {
                        Text("应用私有数据 · /data/user")
                    }
                } else {
                    Text(RootMedia.label(current), style = MaterialTheme.typography.bodySmall,
                        maxLines = 3, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    val list = children
                    val failure = error
                    when {
                        failure != null -> {
                            Text(failure, color = MaterialTheme.colorScheme.error)
                            TextButton(onClick = { attempt++ }) { Text("重试") }
                        }
                        list == null -> {
                            LinearProgressIndicator(Modifier.fillMaxWidth())
                            Text("正在读取目录，请留意 Root 授权提示")
                        }
                        else -> {
                            val folders = remember(list) { list.filter { it.directory }.sortedBy { it.name.lowercase() } }
                            val visible = folders.filter { it.name.contains(query.trim(), ignoreCase = true) }
                            if (inside && !park) Text("本层有 ${list.size - folders.size} 个媒体文件，添加时包含子目录。")
                            if (inside && park && !packageLevel) Text("扫描此目录及其子目录，保留原始下载结构。")
                            if (folders.isNotEmpty()) {
                                OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(),
                                    singleLine = true, placeholder = { Text("搜索包名或文件夹") })
                            }
                            if (visible.isEmpty()) {
                                Text(if (query.isBlank()) "没有子目录" else "没有匹配的目录")
                            }
                            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 310.dp)) {
                                items(visible, key = { it.name }) { item ->
                                    Row(Modifier.fillMaxWidth().clickable {
                                        folder = current.buildUpon().appendPath(item.name).build()
                                    }.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Default.FolderOpen, null, tint = MaterialTheme.colorScheme.primary)
                                        Spacer(Modifier.width(10.dp))
                                        Text(item.name, style = MaterialTheme.typography.bodyMedium)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (inside && children != null && !packageLevel) {
                TextButton(onClick = { onAdd(requireNotNull(current)) }) { Text(if (park) "扫描此目录" else "添加此目录") }
            }
        },
        dismissButton = {
            if (current != null) TextButton(onClick = { up() }) { Text("上一级") }
            TextButton(onClick = onClose) { Text("取消") }
        },
    )
}

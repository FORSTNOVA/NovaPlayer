package com.novaplayer.app.ui

import android.net.Uri
import android.provider.DocumentsContract
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.novaplayer.app.data.ParkCatalog
import com.novaplayer.app.data.RootMedia

@Composable
internal fun SourceSheet(dismiss: () -> Unit, choose: () -> Unit, root: () -> Unit, park: () -> Unit) {
    ActionSheet("添加来源", dismiss) {
        OptionRow(Icons.Default.FolderOpen, "选择文件夹", "使用系统文件选择器，无需 Root", onClick = choose)
        OptionRow(Icons.Default.AdminPanelSettings, "添加 Root 目录", "只读访问 Android/data 或应用私有目录", onClick = root)
        OptionRow(Icons.Default.VideoLibrary, "HentaiPark", "连接离线下载或手动选择下载根目录，需要 Root", onClick = park)
    }
}

@Composable
internal fun FolderPage(
    library: LibraryState,
    park: ParkCatalog?,
    add: () -> Unit,
    openPark: () -> Unit,
    notify: (String) -> Unit,
) {
    var removing by rememberSaveable { mutableStateOf<Uri?>(null) }
    var failure by remember { mutableStateOf<String?>(null) }
    val roots = remember(library.roots) { library.roots.sorted().map(Uri::parse) }
    val connection = library.parkConnection
    PageTitle("文件夹") {
        if (roots.isNotEmpty() || connection.saved != null) {
            ActionIcon(Icons.Default.Refresh, "重新扫描", !library.loading, library::rescan)
        }
        ActionIcon(Icons.Default.Add, "添加来源", onClick = add)
    }
    LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            SectionLabel("已添加的文件夹  ·  ${roots.size}")
        }
        if (roots.isEmpty()) item {
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)
                .background(MaterialTheme.colorScheme.surfaceContainerLow, RoundedCornerShape(20.dp))
                .padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text("选择一个文件夹开始扫描。青播只读取你指定的目录和子目录。",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                PrimaryAction(Icons.Default.CreateNewFolder, "添加来源", add)
            }
        }
        items(roots, key = { it.toString() }) { uri ->
            val root = RootMedia.isRoot(uri)
            val path = if (root) RootMedia.label(uri) else DocumentsContract.getTreeDocumentId(uri)
            val title = path.substringAfterLast('/').substringAfterLast(':').ifEmpty { path }
            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(if (root) Icons.Default.AdminPanelSettings else Icons.Default.Folder,
                    null, Modifier.size(46.dp).background(MaterialTheme.colorScheme.secondaryContainer,
                        RoundedCornerShape(14.dp)).padding(10.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(title, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(4.dp))
                    Text(if (root) "Root · $path" else path, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                ActionIcon(Icons.Default.RemoveCircleOutline, "移除文件夹 · $title") { removing = uri }
            }
        }
        if (roots.isNotEmpty()) item {
            OptionRow(Icons.Default.CreateNewFolder, "添加来源", onClick = add)
        }
        item {
            HorizontalDivider(Modifier.padding(horizontal = 20.dp, vertical = 14.dp))
            SectionLabel("离线下载")
            val status = when {
                connection.loading -> "正在更新连接"
                connection.failure != null -> "连接未更新 · 点此管理来源"
                park != null -> "已连接 · ${park.tracks.size} 项已加入媒体库"
                else -> "未连接 · 支持手动选择下载根目录"
            }
            OptionRow(Icons.Default.VideoLibrary, "HentaiPark", status,
                trailing = { Icon(Icons.Default.ChevronRight, null) }, onClick = openPark)
            Text("青播会记住上次连接成功的来源，打开时自动读取。断开连接后将忘记来源。",
                Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    removing?.let { uri ->
        ConfirmAction("移除文件夹？", "青播将停止扫描此目录，保留原文件、播放列表和历史记录。", "移除",
            { removing = null }) {
            removing = null
            try {
                library.removeRoot(uri)
                notify("已移除文件夹")
            } catch (e: SecurityException) {
                failure = "系统未能撤销该目录的读取权限。\n${e.message}"
            }
        }
    }
    failure?.let { message ->
        AlertDialog(onDismissRequest = { failure = null }, title = { Text("移除失败") },
            text = { Text(message) }, confirmButton = { TextButton(onClick = { failure = null }) { Text("知道了") } })
    }
}

@Composable
internal fun SectionLabel(title: String) {
    Text(title, Modifier.padding(horizontal = 20.dp, vertical = 14.dp).semantics { heading() },
        style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.primary)
}

package com.novaplayer.app.ui

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ManageSearch
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.novaplayer.app.data.NpPrefs
import com.novaplayer.app.model.MediaEntry
import com.novaplayer.app.model.SortField
import com.novaplayer.app.model.SortOrder
import com.novaplayer.app.util.formatDuration

internal enum class MediaFilter(val label: String, val scope: String) {
    ALL("全部", "all"), VIDEO("视频", "video"), AUDIO("音乐", "audio");

    fun includes(entry: MediaEntry) = when (this) {
        ALL -> true
        VIDEO -> entry.isVideo
        AUDIO -> !entry.isVideo
    }
}

internal fun List<MediaEntry>.matching(query: String): List<MediaEntry> {
    val term = query.trim()
    return if (term.isEmpty()) this else filter { it.displayName.contains(term, ignoreCase = true) }
}

@Composable
internal fun LibraryPage(
    items: List<MediaEntry>,
    library: LibraryState,
    active: Uri?,
    hasPark: Boolean,
    choose: () -> Unit,
    add: () -> Unit,
    scale: () -> Unit,
    play: PlayQueue,
    addToList: (MediaEntry) -> Unit,
) {
    val context = LocalContext.current
    var options by remember { mutableStateOf(false) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf(MediaFilter.ALL) }
    val states = MediaFilter.entries.map { key(it) { rememberLazyGridState() } }
    val grid = states[filter.ordinal]
    val resultsGrid = rememberLazyGridState()

    fun closeSearch() {
        searching = false
        query = ""
    }

    BackHandler(enabled = searching, onBack = ::closeSearch)
    val connected = library.roots.isNotEmpty() || hasPark
    if (searching) {
        SearchHeader(query, if (filter == MediaFilter.ALL) "搜索媒体库" else "搜索${filter.label}",
            { query = it; resultsGrid.requestScrollToItem(0) }, ::closeSearch)
    } else {
        PageTitle("媒体库") {
            if (connected) {
                ActionIcon(Icons.Default.Search, "搜索媒体库") { searching = true }
                ActionIcon(Icons.Default.CreateNewFolder, "添加来源", onClick = add)
                Box {
                    ActionIcon(Icons.Default.MoreVert, "媒体库菜单") { options = true }
                    DropdownMenu(expanded = options, onDismissRequest = { options = false }) {
                        DropdownMenuItem(text = { Text("重新扫描") }, leadingIcon = { Icon(Icons.Default.Refresh, null) },
                            enabled = !library.loading, onClick = { options = false; library.rescan() })
                        DropdownMenuItem(text = { Text("列表文字大小") }, leadingIcon = { Icon(Icons.Default.FormatSize, null) },
                            onClick = { options = false; scale() })
                    }
                }
            }
        }
    }

    if (!connected) {
        Welcome(choose, add)
    } else if (items.isEmpty()) {
        when {
            library.parkConnection.loading -> EmptyState(Icons.AutoMirrored.Filled.ManageSearch,
                "正在读取 HentaiPark", "请留意 Root 授权提示")
            library.loading -> EmptyState(Icons.AutoMirrored.Filled.ManageSearch, "正在扫描文件夹", "找到的音视频会显示在这里")
            library.parkConnection.failure != null -> EmptyState(Icons.Default.FolderOpen, "离线下载未更新",
                "可以重试，或在「文件夹 → HentaiPark」更换目录或断开连接。")
            library.error == null -> EmptyState(Icons.Default.FolderOpen, "暂未找到音视频", "可以选择其他文件夹，或在文件变化后重新扫描。") {
                PrimaryAction(Icons.Default.CreateNewFolder, "添加来源", add)
                TextButton(onClick = library::rescan) { Text("重新扫描") }
            }
        }
    } else {
        var order by remember(filter) {
            mutableStateOf(NpPrefs.sortOrder(context, filter.scope, SortOrder(SortField.NAME, false)))
        }
        val ordered = remember(items, filter, order) { order.media(items.filter(filter::includes)) }
        val entries = remember(ordered, query) { ordered.matching(query) }
        val scroll = if (searching) resultsGrid else grid
        FilterStrip(MediaFilter.entries.map { it.label }, filter.ordinal) {
            filter = MediaFilter.entries[it]
            if (searching) resultsGrid.requestScrollToItem(0)
        }
        if (entries.isEmpty()) {
            if (query.isNotBlank()) NoResults(::closeSearch)
            else EmptyState(if (filter == MediaFilter.VIDEO) Icons.Default.Movie else Icons.Default.MusicNote,
                "这里还没有${filter.label}", "添加包含${filter.label}的文件夹后就能在这里播放。") {
                PrimaryAction(Icons.Default.CreateNewFolder, "添加来源", add)
            }
        } else {
            val resume = remember(entries, library.recent, library.positions, active, searching) {
                if (active == null && !searching) {
                    val lookup = entries.associateBy { it.uri }
                    library.recent.firstNotNullOfOrNull { history ->
                        val position = library.positions[history.uri]
                        lookup[history.uri]?.takeIf { position != null && position >= 1000L &&
                            (it.durationMs == 0L || position <= it.durationMs - 15_000L) }
                    }
                } else null
            }
            ListTools(entries.size, mediaFields, order, { next ->
                NpPrefs.setSortOrder(context, filter.scope, next)
                order = next
                grid.requestScrollToItem(0)
                resultsGrid.requestScrollToItem(0)
            }) { play(entries, 0) }
            MediaGrid(entries, scroll, active, library.textScale, play, addToList,
                header = if (resume == null) null else {
                    { ResumeCard(resume, library.positions.getValue(resume.uri)) {
                        play(entries, entries.indexOf(resume))
                    } }
                })
        }
    }
}

@Composable
internal fun NoResults(clear: () -> Unit) {
    EmptyState(Icons.Default.SearchOff, "没有匹配的结果", "换个关键词，或清除当前搜索。") {
        TextButton(onClick = clear) { Text("清除搜索") }
    }
}

@Composable
internal fun ListTools(
    count: Int,
    fields: List<SortField>,
    order: SortOrder,
    change: (SortOrder) -> Unit,
    play: () -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
        val compact = maxWidth < 118.dp + 160.dp * LocalDensity.current.fontScale
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = play, contentPadding = PaddingValues(horizontal = 8.dp)) {
                Icon(Icons.Default.PlayCircle, null, Modifier.size(24.dp))
                Spacer(Modifier.width(6.dp))
                Text("播放全部", fontWeight = FontWeight.SemiBold)
            }
            Text("$count 项", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            SortMenu(fields, order, compact, change)
        }
    }
}

@Composable
private fun ResumeCard(entry: MediaEntry, position: Long, play: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val largeText = LocalDensity.current.fontScale > 1.25f
    Row(Modifier.padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 12.dp)
        .fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(colors.secondaryContainer)
        .clickable(onClickLabel = "继续播放", onClick = play).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(if (largeText) 54.dp else 72.dp).clip(RoundedCornerShape(12.dp))) {
            MediaArt(entry, Modifier.fillMaxSize())
            if (largeText) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .36f)),
                contentAlignment = Alignment.Center) {
                Icon(Icons.Default.PlayArrow, null, tint = Color.White)
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text("继续播放  ·  ${formatDuration(position)}", color = colors.onSecondaryContainer,
                style = MaterialTheme.typography.labelMedium)
            Spacer(Modifier.height(5.dp))
            Text(entry.displayName, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (!largeText) Icon(Icons.Default.PlayCircle, null, Modifier.padding(start = 8.dp).size(38.dp), tint = colors.primary)
    }
}

@Composable
private fun Welcome(choose: () -> Unit, add: () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth > 600.dp && maxWidth > maxHeight
        val introduction: @Composable () -> Unit = {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("把喜欢的都放在这里", style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                Spacer(Modifier.height(10.dp))
                Text("选择一个文件夹，青播会自动整理\n其中的视频和音乐。", textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
                Spacer(Modifier.height(28.dp))
                PrimaryAction(Icons.Default.FolderOpen, "选择文件夹", choose)
                Spacer(Modifier.height(4.dp))
                TextButton(onClick = add) {
                    Text("其他来源")
                    Icon(Icons.Default.ExpandMore, null, Modifier.size(18.dp))
                }
            }
        }
        if (wide) {
            Row(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                EmptyLibraryArt(Modifier.widthIn(max = 340.dp).weight(1f, fill = false).aspectRatio(1.44f))
                Spacer(Modifier.width(22.dp))
                introduction()
            }
        } else {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                EmptyLibraryArt(Modifier.widthIn(max = 316.dp).fillMaxWidth().aspectRatio(1.44f))
                Spacer(Modifier.height(22.dp))
                introduction()
                Spacer(Modifier.height(40.dp))
            }
        }
    }
}

@Composable
internal fun RecentPage(
    library: LibraryState,
    byUri: Map<Uri, MediaEntry>,
    active: Uri?,
    play: PlayQueue,
    addToList: (MediaEntry) -> Unit,
    browse: () -> Unit,
) {
    var confirm by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var searching by rememberSaveable { mutableStateOf(false) }
    val grid = rememberLazyGridState()
    val searchGrid = rememberLazyGridState()
    fun close() { searching = false; query = "" }
    BackHandler(enabled = searching, onBack = ::close)
    val recent = remember(library.recent, byUri, query) {
        library.recent.withMetadata(byUri).matching(query)
    }
    if (searching) {
        SearchHeader(query, "搜索最近播放", { query = it; searchGrid.requestScrollToItem(0) }, ::close)
    } else {
        PageTitle("最近播放") {
            if (recent.isNotEmpty()) {
                ActionIcon(Icons.Default.Search, "搜索最近播放") { searching = true }
                ActionIcon(Icons.Default.DeleteOutline, "清空最近播放") { confirm = true }
            }
        }
    }
    when {
        library.recent.isEmpty() -> EmptyState(Icons.Default.History, "还没有播放记录",
            "这里会保留最近播放的 30 个本地文件。") {
            PrimaryAction(Icons.Default.VideoLibrary, "浏览媒体库", browse)
        }
        recent.isEmpty() -> NoResults(::close)
        else -> MediaGrid(recent, if (searching) searchGrid else grid, active, library.textScale,
            { entries, index -> play(listOf(entries[index]), 0) }, addToList, progress = library.positions)
    }
    if (confirm) ConfirmAction("清空最近播放？", "只清除播放记录，保留文件和续播进度。", "清空", { confirm = false }) {
        library.clearRecent()
        confirm = false
    }
}

// 历史和收藏独立于扫描结果，移出媒体库的条目保留其已保存的名称和引用。
internal fun List<MediaEntry>.withMetadata(byUri: Map<Uri, MediaEntry>) =
    map { saved -> byUri[saved.uri] ?: saved }

package com.novaplayer.app.ui

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.novaplayer.app.data.NpPrefs
import com.novaplayer.app.model.MediaEntry
import com.novaplayer.app.model.Playlist
import com.novaplayer.app.model.SortField
import com.novaplayer.app.model.SortOrder

@Composable
internal fun PlaylistsPage(
    library: LibraryState,
    byUri: Map<Uri, MediaEntry>,
    active: Uri?,
    play: PlayQueue,
    addToList: (MediaEntry) -> Unit,
    browse: () -> Unit,
    notify: (String) -> Unit,
) {
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var editor by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    val grid = rememberLazyGridState()
    val context = LocalContext.current
    var order by remember { mutableStateOf(
        NpPrefs.sortOrder(context, "playlists", SortOrder(SortField.CREATED, true))
    ) }
    var query by rememberSaveable { mutableStateOf("") }
    var searching by rememberSaveable { mutableStateOf(false) }
    val searchGrid = rememberLazyGridState()
    val list = library.playlists.firstOrNull { it.id == selected }
    fun closeSearch() { searching = false; query = "" }
    BackHandler(enabled = list != null || searching) {
        if (list != null) selected = null else closeSearch()
    }
    if (list == null) {
        if (searching) SearchHeader(query, "搜索播放列表", { query = it; searchGrid.requestScrollToItem(0) }, ::closeSearch)
        else PageTitle("播放列表") {
            if (library.playlists.isNotEmpty()) {
                ActionIcon(Icons.Default.Search, "搜索播放列表") { searching = true }
                ActionIcon(Icons.Default.Add, "新建播放列表") { editor = true }
            }
        }
        val visible = remember(library.playlists, order, query) {
            order.playlists(library.playlists.filter { it.name.contains(query.trim(), ignoreCase = true) })
        }
        when {
            library.playlists.isEmpty() -> EmptyState(Icons.AutoMirrored.Filled.QueueMusic, "创建第一个播放列表",
                "可以把视频和音乐放在同一个列表，按喜欢的顺序播放。") {
                PrimaryAction(Icons.Default.Add, "新建播放列表") { editor = true }
            }
            visible.isEmpty() -> NoResults(::closeSearch)
            else -> {
                Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("${visible.size} 个列表", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    SortMenu(playlistFields, order) {
                        order = it
                        NpPrefs.setSortOrder(context, "playlists", it)
                        grid.requestScrollToItem(0)
                        searchGrid.requestScrollToItem(0)
                    }
                }
                LazyVerticalGrid(GridCells.Adaptive(340.dp), state = if (searching) searchGrid else grid) {
                    items(visible, key = { it.id }) { playlist ->
                        PlaylistRow(playlist, library.textScale) { selected = playlist.id }
                    }
                }
            }
        }
    } else key(list.id) {
        PlaylistDetails(list, library, byUri, active, play, addToList, browse, notify,
            back = { selected = null }, edit = { editor = true }, delete = { deleting = true })
    }
    if (editor) NameDialog(list, library.playlists, dismiss = { editor = false }) { name ->
        if (list == null) {
            selected = library.create(name).id
            grid.requestScrollToItem(0)
        } else library.rename(list, name)
        editor = false
    }
    if (deleting && list != null) ConfirmAction("删除播放列表？",
        "将删除「${list.name}」及其列表记录，原文件会保留。", "删除", { deleting = false }) {
        library.delete(list)
        selected = null
        deleting = false
        closeSearch()
        notify("已删除播放列表")
    }
}

@Composable
private fun PlaylistRow(playlist: Playlist, scale: Float, open: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = open).padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        val first = playlist.entries.firstOrNull()
        Box(Modifier.size(66.dp).clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.secondaryContainer), contentAlignment = Alignment.Center) {
            if (first == null) Icon(Icons.AutoMirrored.Filled.QueueMusic, null, tint = MaterialTheme.colorScheme.primary)
            else MediaArt(first, Modifier.fillMaxSize())
        }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(playlist.name, fontWeight = FontWeight.SemiBold, maxLines = 2,
                fontSize = (16 * scale).sp, lineHeight = (22 * scale).sp, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(4.dp))
            Text("${playlist.entries.size} 项", style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(Icons.Default.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun PlaylistDetails(
    list: Playlist,
    library: LibraryState,
    byUri: Map<Uri, MediaEntry>,
    active: Uri?,
    play: PlayQueue,
    addToList: (MediaEntry) -> Unit,
    browse: () -> Unit,
    notify: (String) -> Unit,
    back: () -> Unit,
    edit: () -> Unit,
    delete: () -> Unit,
) {
    var adding by rememberSaveable { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    val context = LocalContext.current
    val grid = rememberLazyGridState()
    val results = rememberLazyGridState()
    var order by remember { mutableStateOf(NpPrefs.sortOrder(context, list.id, SortOrder(SortField.ADDED, false))) }
    val entries = remember(list.entries, byUri, order, query) {
        order.media(list.entries.withMetadata(byUri)).matching(query)
    }
    fun closeSearch() { searching = false; query = "" }
    BackHandler(enabled = searching, onBack = ::closeSearch)
    if (adding) {
        PickEntries(list, byUri, library, back = {
            library.selectedForPlaylist = emptyList()
            adding = false
        }) { chosen ->
            val count = library.add(list, chosen)
            library.selectedForPlaylist = emptyList()
            adding = false
            notify("已添加 $count 项")
        }
    } else {
        if (searching) {
            SearchHeader(query, "搜索当前列表", { query = it; results.requestScrollToItem(0) }, ::closeSearch)
        } else PageTitle(list.name, back) {
            if (list.entries.isNotEmpty()) ActionIcon(Icons.Default.Search, "搜索当前列表") { searching = true }
            if (byUri.isNotEmpty()) ActionIcon(Icons.Default.Add, "从媒体库添加") { adding = true }
            ActionIcon(Icons.Default.MoreVert, "管理列表") { menu = true }
        }
        when {
            list.entries.isEmpty() -> EmptyState(Icons.AutoMirrored.Filled.PlaylistAdd, "列表还是空的",
                if (byUri.isEmpty()) "先在媒体库添加一个文件夹，再来挑选要播放的内容。" else "从媒体库选择视频或音乐，可一次添加多项。") {
                if (byUri.isEmpty()) PrimaryAction(Icons.Default.VideoLibrary, "前往媒体库", browse)
                else PrimaryAction(Icons.Default.Add, "从媒体库添加") { adding = true }
            }
            entries.isEmpty() -> NoResults(::closeSearch)
            else -> {
                ListTools(entries.size, listOf(SortField.ADDED) + mediaFields, order, {
                    order = it
                    NpPrefs.setSortOrder(context, list.id, it)
                    grid.requestScrollToItem(0)
                    results.requestScrollToItem(0)
                }) { play(entries, 0) }
                MediaGrid(entries, if (searching) results else grid, active, library.textScale, play, addToList,
                    remove = {
                        library.remove(list, it)
                        if (list.entries.size == 1) closeSearch()
                        notify("已从列表移除")
                    })
            }
        }
    }
    if (menu) ActionSheet(list.name, { menu = false }) {
        OptionRow(Icons.Default.Edit, "重命名") { menu = false; edit() }
        OptionRow(Icons.Default.DeleteOutline, "删除播放列表", destructive = true) { menu = false; delete() }
    }
}

@Composable
private fun PickEntries(
    list: Playlist,
    byUri: Map<Uri, MediaEntry>,
    library: LibraryState,
    back: () -> Unit,
    apply: (List<MediaEntry>) -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var searching by rememberSaveable { mutableStateOf(false) }
    val choices = remember(byUri, list) {
        val added = list.entries.mapTo(HashSet()) { it.uri }
        SortOrder(SortField.NAME, false).media(byUri.values.filterNot { it.uri in added })
    }
    val visible = remember(choices, query) { choices.matching(query) }
    val checked = library.selectedForPlaylist
    val picked = remember(checked, choices) {
        val selectable = choices.associateBy { it.uri }
        checked.mapNotNull(selectable::get)
    }
    val grid = rememberLazyGridState()
    fun close() { searching = false; query = "" }
    BackHandler { if (searching) close() else back() }
    if (searching) SearchHeader(query, "搜索可添加的媒体", { query = it; grid.requestScrollToItem(0) }, ::close)
    else PageTitle("添加媒体", back) {
        ActionIcon(Icons.Default.Search, "搜索可添加的媒体") { searching = true }
    }
    if (picked.size != checked.size) {
        EmptyState(Icons.Default.LinkOff, "已选内容有变化", "部分文件已移出媒体库或已加入列表。请确认后再添加。") {
            TextButton(onClick = { library.selectedForPlaylist = picked.map { it.uri } }) {
                Text("移除失效选择")
            }
        }
    } else if (choices.isEmpty()) {
        EmptyState(Icons.Default.DoneAll, "没有可添加的内容", "此处只显示尚未加入「${list.name}」的媒体。") {
            TextButton(onClick = back) { Text("返回列表") }
        }
    } else {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text("已选 ${picked.size} 项", Modifier.weight(1f))
            Button(onClick = { apply(picked) }, enabled = picked.isNotEmpty()) { Text("添加") }
        }
        if (visible.isEmpty()) NoResults(::close)
        else LazyVerticalGrid(GridCells.Adaptive(360.dp), state = grid) {
            items(visible, key = { it.uri }) { entry ->
                val selected = entry.uri in checked
                MediaRow(entry, false, library.textScale, {
                    library.selectedForPlaylist = if (selected) checked - entry.uri else checked + entry.uri
                }, action = if (selected) "取消选择" else "选择") {
                    Checkbox(selected, onCheckedChange = null, modifier = Modifier.padding(horizontal = 12.dp))
                }
            }
        }
    }
}

@Composable
internal fun AddToListSheet(library: LibraryState, entry: MediaEntry, dismiss: () -> Unit, notify: (String) -> Unit) {
    var editing by rememberSaveable { mutableStateOf(false) }
    fun add(list: Playlist) {
        val count = library.add(list, listOf(entry))
        dismiss()
        notify(if (count > 0) "已添加到「${list.name}」" else "「${list.name}」已有此项")
    }
    if (editing) NameDialog(null, library.playlists, { editing = false }) { add(library.create(it)) }
    else ActionSheet("添加到播放列表", dismiss) {
        Row(Modifier.fillMaxWidth().padding(start = 22.dp, end = 22.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            MediaArt(entry, Modifier.size(48.dp).clip(RoundedCornerShape(10.dp)))
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(entry.displayName, style = MaterialTheme.typography.titleSmall)
                Text(entry.description(), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        HorizontalDivider()
        OptionRow(Icons.Default.Add, "新建播放列表") { editing = true }
        library.playlists.forEach { list ->
            val exists = list.entries.any { it.uri == entry.uri }
            OptionRow(Icons.AutoMirrored.Filled.QueueMusic, list.name,
                if (exists) "已添加" else "${list.entries.size} 项", trailing = {
                    if (exists) Icon(Icons.Default.Check, "已添加", tint = MaterialTheme.colorScheme.primary)
                }) { add(list) }
        }
    }
}

@Composable
private fun NameDialog(
    playlist: Playlist?,
    lists: List<Playlist>,
    dismiss: () -> Unit,
    save: (String) -> Unit,
) {
    var name by rememberSaveable { mutableStateOf(playlist?.name.orEmpty()) }
    val clean = name.trim()
    val duplicate = lists.any { it.id != playlist?.id && it.name.equals(clean, ignoreCase = true) }
    val valid = clean.isNotEmpty() && !duplicate
    val focus = remember { FocusRequester() }
    AlertDialog(onDismissRequest = dismiss,
        title = { Text(if (playlist == null) "新建播放列表" else "重命名播放列表") },
        text = {
            OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth().focusRequester(focus), singleLine = true,
                label = { Text("列表名称") }, isError = duplicate,
                supportingText = { if (duplicate) Text("已有同名播放列表") },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { if (valid) save(clean) }))
            LaunchedEffect(Unit) { focus.requestFocus() }
        },
        dismissButton = { TextButton(onClick = dismiss) { Text("取消") } },
        confirmButton = { TextButton(onClick = { save(clean) }, enabled = valid) {
            Text(if (playlist == null) "创建" else "保存")
        } })
}

@Composable
internal fun TextSizeSheet(scale: Float, dismiss: () -> Unit, apply: (Float) -> Unit) {
    ActionSheet("列表文字大小", dismiss) {
        listOf("小" to .9f, "标准" to 1f, "大" to 1.2f, "超大" to 1.45f).forEach { (name, value) ->
            Row(Modifier.fillMaxWidth().clickable { apply(value) }.padding(horizontal = 22.dp)
                .heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(name, Modifier.weight(1f), fontSize = (value * 16).sp)
                RadioButton(scale == value, onClick = null)
            }
        }
    }
}

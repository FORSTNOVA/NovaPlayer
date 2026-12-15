package com.novaplayer.app.ui

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.History
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.novaplayer.app.R
import com.novaplayer.app.data.MediaScanner
import com.novaplayer.app.data.RootMedia
import com.novaplayer.app.data.ParkLibrary
import com.novaplayer.app.data.ParkWork
import com.novaplayer.app.data.MediaLibraryCache
import com.novaplayer.app.data.NpPrefs
import com.novaplayer.app.data.ThumbnailLoader
import com.novaplayer.app.model.MediaEntry
import com.novaplayer.app.model.Playlist
import com.novaplayer.app.model.SortField
import com.novaplayer.app.model.SortOrder
import com.novaplayer.app.util.formatBytes
import com.novaplayer.app.util.formatDuration
import com.novaplayer.app.playback.PlaybackService
import com.novaplayer.app.util.toast
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CancellationException

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        requestNotificationPermission()
        setContent {
            NovaPlayerTheme {
                LibraryScreen()
            }
        }
    }

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(
                this, Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 101)
        }
    }
}

@Composable
private fun LibraryScreen() {
    val appContext = LocalContext.current.applicationContext
    var rootUris by remember { mutableStateOf(NpPrefs.roots(appContext)) }
    var scannedItems by remember { mutableStateOf(emptyList<MediaEntry>()) }
    val parkCatalog by ParkLibrary.updates.collectAsState()
    val items = remember(scannedItems, parkCatalog) {
        val connected = parkCatalog
        if (connected == null) scannedItems else connected.mergedWith(scannedItems)
    }
    var showHistory by rememberSaveable { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    var tabIndex by remember { mutableStateOf(0) }
    var searchQuery by remember { mutableStateOf("") }
    var showRootDialog by remember { mutableStateOf(false) }
    var showRootPicker by remember { mutableStateOf(false) }
    var showPark by rememberSaveable { mutableStateOf(false) }
    var scanError by remember { mutableStateOf<String?>(null) }
    val authorizationFailure by RootMedia.authorizationFailure.collectAsState()
    var refreshKey by remember { mutableStateOf(0) }
    var playlists by remember { mutableStateOf(NpPrefs.playlists(appContext)) }
    var currentPlaylistId by remember { mutableStateOf<String?>(null) }
    var textScale by remember { mutableStateOf(NpPrefs.textScale(appContext)) }
    var addTargetEntry by remember { mutableStateOf<MediaEntry?>(null) }
    var showTextSizeDialog by remember { mutableStateOf(false) }

    // ---------- 迷你播放条：连接后台播放服务 ----------
    var playerController by remember { mutableStateOf<MediaController?>(null) }
    var nowTitle by remember { mutableStateOf("") }
    var nowIsVideo by remember { mutableStateOf(true) }
    var nowPlayingState by remember { mutableStateOf(false) }
    var nowProgress by remember { mutableStateOf(0f) }
    var hasMedia by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        val token = SessionToken(appContext, ComponentName(appContext, PlaybackService::class.java))
        val future = MediaController.Builder(appContext, token).buildAsync()
        val done = Runnable {
            runCatching { playerController = future.get() }
        }
        future.addListener(done, ContextCompat.getMainExecutor(appContext))
        onDispose {
            runCatching {
                playerController?.release()
                MediaController.releaseFuture(future)
            }
            playerController = null
        }
    }

    DisposableEffect(playerController) {
        val c = playerController
        if (c == null) {
            onDispose { }
        } else {
            val listener = object : Player.Listener {
                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    nowPlayingState = isPlaying
                }

                override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                    val item = c.currentMediaItem
                    hasMedia = item != null
                    if (item != null) {
                        nowTitle = item.mediaMetadata.title?.toString() ?: "媒体"
                        nowIsVideo = item.mediaMetadata.extras
                            ?.getBoolean(PlaybackService.EXTRA_IS_VIDEO, true) ?: true
                    }
                }
            }
            c.addListener(listener)
            // 进入界面时先同步一次当前播放状态
            val item = c.currentMediaItem
            hasMedia = item != null
            if (item != null) {
                nowTitle = item.mediaMetadata.title?.toString() ?: "媒体"
                nowIsVideo = item.mediaMetadata.extras
                    ?.getBoolean(PlaybackService.EXTRA_IS_VIDEO, true) ?: true
            }
            nowPlayingState = c.isPlaying
            onDispose { c.removeListener(listener) }
        }
    }

    LaunchedEffect(nowPlayingState, playerController) {
        while (nowPlayingState) {
            val c = playerController ?: break
            val d = c.duration
            val p = c.currentPosition
            nowProgress = if (d > 0) (p.toFloat() / d).coerceIn(0f, 1f) else 0f
            delay(500)
        }
    }

    // A refresh or disconnect must not leave inaccessible items in a mixed queue.
    LaunchedEffect(playerController, parkCatalog) {
        val c = playerController ?: return@LaunchedEffect
        val connected = parkCatalog
        var end = c.mediaItemCount
        for (i in c.mediaItemCount - 1 downTo 0) {
            val uri = Uri.parse(c.getMediaItemAt(i).mediaId)
            if (ParkLibrary.isPark(uri) && connected?.contains(uri) != true) {
                if (i == c.currentMediaItemIndex) c.pause()
            } else {
                if (end > i + 1) c.removeMediaItems(i + 1, end)
                end = i
            }
        }
        if (end > 0) c.removeMediaItems(0, end)
    }

    fun playPark(work: ParkWork, index: Int) {
        appContext.startActivity(Intent(appContext, PlayerActivity::class.java).apply {
            putExtra(PlayerActivity.EXTRA_PARK_WORK, work.id)
            putExtra(PlayerActivity.EXTRA_INDEX, index)
            putExtra(PlayerActivity.EXTRA_TEMPORARY_MEDIA, true)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        })
    }

    /** 从迷你播放条打开完整播放页（沿用当前播放队列，不打断播放） */
    fun openFromMini() {
        val c = playerController ?: return
        val count = c.mediaItemCount
        if (count <= 0) return
        val entries = ArrayList<MediaEntry>()
        for (i in 0 until count) {
            val item = c.getMediaItemAt(i)
            entries.add(
                MediaEntry(
                    uri = Uri.parse(item.mediaId),
                    displayName = item.mediaMetadata.title?.toString() ?: "媒体",
                    isVideo = item.mediaMetadata.extras
                        ?.getBoolean(PlaybackService.EXTRA_IS_VIDEO, true) ?: true,
                )
            )
        }
        val intent = Intent(appContext, PlayerActivity::class.java).apply {
            putPlaybackQueue(entries)
            putExtra(PlayerActivity.EXTRA_INDEX, c.currentMediaItemIndex)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        appContext.startActivity(intent)
    }

    /** 停止播放并关闭迷你条 */
    fun stopMini() {
        val c = playerController ?: return
        c.stop()
        appContext.stopService(Intent(appContext, PlaybackService::class.java))
        hasMedia = false
        nowProgress = 0f
    }

    // 优先恢复持久化媒体库；仅无缓存、授权目录变化或手动刷新时扫描。
    LaunchedEffect(rootUris, refreshKey) {
        loading = true
        scanError = null
        try {
            if (refreshKey != 0) {
                withContext(Dispatchers.IO) { RootMedia.retryAuthorization() }
                parkCatalog?.let { ParkLibrary.refresh(appContext, it.root, it) }
            }
            if (rootUris.isEmpty()) {
                scannedItems = emptyList()
                return@LaunchedEffect
            }
            val cached = if (refreshKey == 0) {
                MediaLibraryCache.load(appContext, rootUris)
            } else null
            if (cached != null) {
                scannedItems = cached
                Log.d("MediaLibrary", "Loaded ${cached.size} entries from cache")
                return@LaunchedEffect
            }
            Log.d("MediaLibrary", "Scanning ${rootUris.size} authorized folders")
            MediaScanner.clearDurationCache()
            val found = MediaScanner.scanRoots(appContext, rootUris)
            // 不必等待所有文件的时长解析完成才显示媒体库。
            scannedItems = found
            val enriched = MediaScanner.enrichDurations(appContext, found)
            scannedItems = enriched
            MediaLibraryCache.save(appContext, rootUris, enriched)
            Log.d("MediaLibrary", "Saved ${enriched.size} scanned entries")
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Log.e("MediaLibrary", "媒体库更新失败", error)
            scanError = "媒体库更新失败 · ${error.localizedMessage}"
        } finally {
            loading = false
        }
    }

    // 选择文件夹
    val pickFolder = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching {
            appContext.contentResolver.takePersistableUriPermission(
                uri, Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
        NpPrefs.addRoot(appContext, uri.toString())
        rootUris = NpPrefs.roots(appContext)
    }

    fun openPlayer(entries: List<MediaEntry>, index: Int) {
        if (entries.isEmpty()) return
        val entry = entries.getOrNull(index) ?: return
        val missing = entries.firstOrNull { ParkLibrary.isPark(it.uri) && parkCatalog?.contains(it.uri) != true }
        if (missing != null) {
            appContext.toast("请先连接包含「${missing.displayName}」的 HentaiPark 媒体库")
            return
        }
        NpPrefs.pushHistory(appContext, entry)
        val intent = Intent(appContext, PlayerActivity::class.java).apply {
            putPlaybackQueue(entries)
            putExtra(PlayerActivity.EXTRA_INDEX, index.coerceIn(0, entries.size - 1))
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        appContext.startActivity(intent)
    }

    val tabs = listOf("全部", "视频", "音乐", "列表")
    val selectedPlaylist = currentPlaylistId?.let { id -> playlists.first { it.id == id } }
    val scope = if (selectedPlaylist != null) selectedPlaylist.id else listOf("all", "video", "audio", "playlists")[tabIndex]
    val addedOrder = SortOrder(SortField.ADDED, false)
    var order by remember(scope) {
        val initial = when {
            selectedPlaylist != null -> addedOrder
            tabIndex == 3 -> SortOrder(SortField.CREATED, true)
            else -> SortOrder(SortField.NAME, false)
        }
        mutableStateOf(NpPrefs.sortOrder(appContext, scope, initial))
    }
    val libraryScroll = rememberLazyListState()
    fun changeOrder(next: SortOrder) {
        NpPrefs.setSortOrder(appContext, scope, next)
        order = next
        libraryScroll.requestScrollToItem(0)
    }
    val libraryByUri = remember(items) { items.associateBy { it.uri } }
    fun orderedEntries(playlist: Playlist, sort: SortOrder): List<MediaEntry> {
        // 保留已移出媒体库的播放列表条目。仅在仍有扫描记录时使用最新元数据。
        val entries = playlist.entries.map { saved ->
            val scanned = libraryByUri[saved.uri]
            if (scanned == null) saved else scanned
        }
        return sort.media(entries)
    }
    val ordered = remember(items, order, tabIndex) {
        when (tabIndex) {
            0 -> order.media(items)
            1 -> order.media(items.filter { it.isVideo })
            2 -> order.media(items.filter { !it.isVideo })
            else -> emptyList()
        }
    }
    val filtered = remember(ordered, searchQuery) {
        val q = searchQuery.trim()
        if (q.isEmpty()) ordered else ordered.filter { it.displayName.contains(q, ignoreCase = true) }
    }

    Scaffold(
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onBackground,
        // 顶栏自行处理状态栏，避免 Scaffold 再加一遍顶部留白。
        contentWindowInsets = WindowInsets.safeDrawing.only(
            WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom
        ),
        bottomBar = {
            if (hasMedia) {
                MiniPlayerBar(
                    title = nowTitle,
                    isVideo = nowIsVideo,
                    isPlaying = nowPlayingState,
                    progress = nowProgress,
                    hasNext = (playerController?.mediaItemCount ?: 0) > 1,
                    onPlayPause = { playerController?.togglePlayback() },
                    onNext = { playerController?.seekToNextMediaItem() },
                    onStop = { stopMini() },
                    onOpen = { openFromMini() },
                )
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            if (showPark) {
                ParkScreen(onBack = {
                    showPark = false
                    tabIndex = 0
                    searchQuery = ""
                    currentPlaylistId = null
                    libraryScroll.requestScrollToItem(0)
                }, onPlay = ::playPark)
            } else if (showHistory) {
                RecentPlayback(
                    textScale = textScale,
                    onBack = { showHistory = false },
                    onPlay = { openPlayer(listOf(it), 0) },
                )
            } else {
                // 顶栏
                Header(
                    videoCount = items.count { it.isVideo },
                    audioCount = items.count { !it.isVideo },
                    onAddFolder = { pickFolder.launch(null) },
                    onManageRoots = { showRootDialog = true },
                    onRootFolder = { showRootPicker = true },
                    onPark = { showPark = true },
                    onHistory = { showHistory = true },
                    onTextSize = { showTextSizeDialog = true },
                    onRefresh = {
                        loading = true
                        refreshKey++
                    },
                )
                if (scanError != null) {
                    Text(requireNotNull(scanError), Modifier.padding(horizontal = 18.dp), color = MaterialTheme.colorScheme.error)
                } else if (parkCatalog != null || rootUris.any { RootMedia.isRoot(Uri.parse(it)) }) {
                    authorizationFailure?.let {
                        Text(requireNotNull(it.message), Modifier.padding(horizontal = 18.dp), color = MaterialTheme.colorScheme.error)
                    }
                }
                if (loading && items.isNotEmpty()) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                if (items.isNotEmpty()) {
                    // 四个分类一屏显示，数量统一放在顶栏。
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp)
                            .glass(28.dp)
                            .padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        tabs.forEachIndexed { index, label ->
                            FilterPill(
                                text = label,
                                selected = tabIndex == index,
                                onClick = {
                                    currentPlaylistId = null
                                    tabIndex = index
                                    libraryScroll.requestScrollToItem(0)
                                },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
                if (items.isNotEmpty() || tabIndex == 3) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (tabIndex != 3) {
                            MediaSearchField(
                                query = searchQuery,
                                onQueryChange = { searchQuery = it },
                                modifier = Modifier.weight(1f).glass(28.dp),
                            )
                        } else {
                            Spacer(Modifier.weight(1f))
                        }
                        val fields = when {
                            selectedPlaylist != null -> listOf(SortField.ADDED) + mediaFields
                            tabIndex == 3 -> playlistFields
                            else -> mediaFields
                        }
                        SortMenu(fields, order, ::changeOrder)
                    }
                }
                key(scope, order) {
                    when {
                        selectedPlaylist != null -> {
                            BackHandler { currentPlaylistId = null }
                            val playlist = remember(selectedPlaylist, order, libraryByUri) {
                                selectedPlaylist.copy(entries = orderedEntries(selectedPlaylist, order))
                            }
                            PlaylistDetailView(
                                playlist = playlist,
                                textScale = textScale,
                                onBack = { currentPlaylistId = null },
                                onPlayAll = {
                                    if (playlist.entries.isNotEmpty()) openPlayer(playlist.entries, 0)
                                },
                                onPlayEntry = { index ->
                                    if (playlist.entries.isNotEmpty()) openPlayer(playlist.entries, index)
                                },
                                onRemove = { entry ->
                                    NpPrefs.removeFromPlaylist(
                                        appContext, playlist.id, entry.uri.toString()
                                    )
                                    playlists = NpPrefs.playlists(appContext)
                                },
                            )
                        }
                        tabIndex == 3 -> {
                            PlaylistListView(
                                playlists = remember(playlists) { order.playlists(playlists) },
                                textScale = textScale,
                                onCreate = { name ->
                                    NpPrefs.createPlaylist(appContext, name)
                                    playlists = NpPrefs.playlists(appContext)
                                },
                                onOpen = { id ->
                                    currentPlaylistId = id
                                },
                                onPlay = { playlist ->
                                    val saved = NpPrefs.sortOrder(appContext, playlist.id, addedOrder)
                                    openPlayer(orderedEntries(playlist, saved), 0)
                                },
                                onDelete = { id ->
                                    NpPrefs.deletePlaylist(appContext, id)
                                    playlists = NpPrefs.playlists(appContext)
                                },
                            )
                        }
                        loading && items.isEmpty() -> {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator()
                            }
                        }
                        items.isEmpty() -> {
                            Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), contentAlignment = Alignment.Center) {
                                EmptyLibrary(onAddFolder = { pickFolder.launch(null) },
                                    onRootFolder = { showRootPicker = true }, onPark = { showPark = true })
                            }
                        }
                        else -> {
                            LazyColumn(
                                state = libraryScroll,
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = androidx.compose.foundation.layout.PaddingValues(
                                    bottom = 24.dp
                                ),
                            ) {
                                item { Spacer(Modifier.height(6.dp)) }
                                if (filtered.isEmpty() && searchQuery.isNotBlank()) {
                                    item {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(32.dp),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Text(
                                                "没有找到包含「${searchQuery.trim()}」的文件",
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                }
                                itemsIndexed(filtered, key = { _, entry -> entry.uri.toString() }) { index, entry ->
                                    LibraryRow(
                                        entry = entry,
                                        textScale = textScale,
                                        onClick = {
                                            openPlayer(filtered, index)
                                        },
                                        onMore = { addTargetEntry = entry },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showRootPicker) {
        RootFolderPicker(
            onClose = { showRootPicker = false },
            onAdd = { folder ->
                NpPrefs.addRoot(appContext, folder.toString())
                rootUris = NpPrefs.roots(appContext)
                showRootPicker = false
                refreshKey++
            },
        )
    }

    if (showRootDialog) {
        RootManageDialog(
            roots = rootUris,
            onClose = { showRootDialog = false },
            onAdd = {
                showRootDialog = false
                pickFolder.launch(null)
            },
            onRemove = { uriString ->
                NpPrefs.removeRoot(appContext, uriString)
                rootUris = NpPrefs.roots(appContext)
                if (RootMedia.isRoot(Uri.parse(uriString))) {
                    scannedItems = scannedItems.filterNot { it.uri.toString().startsWith("$uriString/") }
                }
                showRootDialog = false
            },
        )
    }

    // 添加到播放列表
    addTargetEntry?.let { entry ->
        AddToPlaylistDialog(
            playlists = playlists,
            entryName = entry.displayName,
            onDismiss = { addTargetEntry = null },
            onPick = { id ->
                NpPrefs.addToPlaylist(appContext, id, listOf(entry))
                playlists = NpPrefs.playlists(appContext)
                addTargetEntry = null
                appContext.toast("已添加到播放列表")
            },
            onCreate = { name ->
                val created = NpPrefs.createPlaylist(appContext, name)
                NpPrefs.addToPlaylist(appContext, created.id, listOf(entry))
                playlists = NpPrefs.playlists(appContext)
                addTargetEntry = null
                appContext.toast("已新建列表并添加")
            },
        )
    }

    // 列表文字大小
    if (showTextSizeDialog) {
        TextSizeDialog(
            currentScale = textScale,
            onPick = { scale ->
                NpPrefs.setTextScale(appContext, scale)
                textScale = scale
                showTextSizeDialog = false
            },
            onDismiss = { showTextSizeDialog = false },
        )
    }
}


@Composable
private fun Header(
    videoCount: Int,
    audioCount: Int,
    onAddFolder: () -> Unit,
    onManageRoots: () -> Unit,
    onRootFolder: () -> Unit,
    onPark: () -> Unit,
    onHistory: () -> Unit,
    onTextSize: () -> Unit,
    onRefresh: () -> Unit,
) {
    var showMenu by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(start = 20.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(3.dp))
            Text(
                "$videoCount 个视频 · $audioCount 首音乐",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Row(
            modifier = Modifier.glass(24.dp).clickable(onClick = onHistory)
                .height(48.dp).padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(Icons.Filled.History, contentDescription = null, modifier = Modifier.size(19.dp))
            Text("最近播放", style = MaterialTheme.typography.labelLarge)
        }
        Spacer(Modifier.width(8.dp))
        IconButton(onClick = onAddFolder, modifier = Modifier.glass(24.dp)) {
            Icon(Icons.Filled.FolderOpen, contentDescription = "添加文件夹")
        }
        Box {
            IconButton(onClick = { showMenu = true }) {
                Icon(Icons.Filled.MoreVert, contentDescription = "更多")
            }
            DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                DropdownMenuItem(
                    text = { Text("重新扫描") },
                    onClick = {
                        showMenu = false
                        onRefresh()
                    },
                )
                DropdownMenuItem(
                    text = { Text("添加 Root 目录") },
                    onClick = {
                        showMenu = false
                        onRootFolder()
                    },
                )
                DropdownMenuItem(
                    text = { Text("HentaiPark 媒体库") },
                    onClick = {
                        showMenu = false
                        onPark()
                    },
                )
                DropdownMenuItem(
                    text = { Text("管理已授权文件夹") },
                    onClick = {
                        showMenu = false
                        onManageRoots()
                    },
                )
                DropdownMenuItem(
                    text = { Text("列表文字大小") },
                    onClick = {
                        showMenu = false
                        onTextSize()
                    },
                )
            }
        }
    }
}

@Composable
internal fun MediaSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    hint: String = "搜索文件名",
) {
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = modifier.fillMaxWidth(),
        placeholder = { Text(hint, style = MaterialTheme.typography.bodyMedium) },
        leadingIcon = {
            Icon(
                Icons.Filled.Search,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        trailingIcon = {
            if (query.isNotEmpty()) {
                IconButton(onClick = { onQueryChange("") }) {
                    Icon(
                        Icons.Filled.Close,
                        contentDescription = "清除",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        },
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyMedium,
        shape = RoundedCornerShape(28.dp),
        colors = OutlinedTextFieldDefaults.colors(
            unfocusedContainerColor = Color.Transparent,
            focusedContainerColor = Color.Transparent,
            unfocusedBorderColor = Color.Transparent,
            focusedBorderColor = MaterialTheme.colorScheme.primary,
        ),
    )
}

@Composable
internal fun FilterPill(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(24.dp))
            .background(
                if (selected) MaterialTheme.colorScheme.primary
                else Color.Transparent
            )
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) MaterialTheme.colorScheme.onPrimary
            else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun EmptyLibrary(onAddFolder: () -> Unit, onRootFolder: () -> Unit, onPark: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 22.dp)
            .glass(36.dp)
            .padding(horizontal = 20.dp, vertical = 34.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            Icons.Filled.FolderOpen,
            contentDescription = null,
            modifier = Modifier.size(84.dp).glass(42.dp).padding(20.dp),
            tint = MaterialTheme.colorScheme.primary,
        )
        Spacer(Modifier.height(20.dp))
        Text("添加你的媒体文件夹", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(8.dp))
        Text(
            "选择手机或 SD 卡中的文件夹，青播会自动查找其中的视频和音乐。",
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(24.dp))
        Button(onClick = onAddFolder) {
            Icon(Icons.Filled.FolderOpen, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("选择文件夹")
        }
        TextButton(onClick = onRootFolder) { Text("添加 Root 目录") }
        TextButton(onClick = onPark) { Text("HentaiPark 媒体库") }
    }
}

@Composable
private fun RecentPlayback(
    textScale: Float,
    onBack: () -> Unit,
    onPlay: (MediaEntry) -> Unit,
) {
    val context = LocalContext.current
    var history by remember { mutableStateOf(NpPrefs.history(context)) }
    var confirmClear by rememberSaveable { mutableStateOf(false) }
    BackHandler(onBack = onBack)

    Row(
        modifier = Modifier.fillMaxWidth().statusBarsPadding().padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        IconButton(onClick = onBack, modifier = Modifier.glass(24.dp)) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
        }
        Column(Modifier.weight(1f)) {
            Text("最近播放", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Text("共 ${history.size} 条", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (history.isNotEmpty()) {
            TextButton(onClick = { confirmClear = true }) { Text("清空") }
        }
    }
    if (history.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("暂无播放记录", modifier = Modifier.glass(24.dp).padding(24.dp))
        }
    } else {
        val historyScroll = rememberLazyListState()
        LazyColumn(Modifier.fillMaxSize(), state = historyScroll) {
            items(history, key = { it.uri.toString() }) { entry ->
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
                        .frost(22.dp).clickable {
                            onPlay(entry)
                            history = NpPrefs.history(context)
                            historyScroll.requestScrollToItem(0)
                        }.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(
                        if (entry.isVideo) Icons.Filled.Videocam else Icons.Filled.MusicNote,
                        contentDescription = if (entry.isVideo) "视频" else "音乐",
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Text(entry.displayName, modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyLarge.copy(fontSize = (15 * textScale).sp),
                        fontWeight = FontWeight.Medium)
                    Icon(Icons.Filled.PlayArrow, contentDescription = "播放")
                }
            }
        }
    }
    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("清空最近播放？") },
            text = { Text("将移除全部播放记录，媒体文件和播放列表会保留。") },
            confirmButton = {
                TextButton(onClick = {
                    NpPrefs.clearHistory(context)
                    history = NpPrefs.history(context)
                    confirmClear = false
                }) { Text("清空记录") }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) { Text("取消") }
            },
        )
    }
}

@Composable
private fun LibraryRow(
    entry: MediaEntry,
    textScale: Float,
    onClick: () -> Unit,
    onMore: () -> Unit,
) {
    val appCtx = LocalContext.current.applicationContext
    val thumbKey = entry.uri.toString()
    var thumb by remember(thumbKey) { mutableStateOf(ThumbnailLoader.cached(thumbKey)) }
    LaunchedEffect(thumbKey) {
        if (thumb == null && !ParkLibrary.isHls(entry.uri)) {
            // 轻微延迟：快速滑动时跳过这些项，避免无效解码
            delay(80)
            thumb = ThumbnailLoader.load(appCtx, entry.uri, entry.isVideo)
        }
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .frost(22.dp)
            .clickable(onClick = onClick)
            .padding(start = 12.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(
                    MaterialTheme.colorScheme.primary.copy(alpha = .12f)
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (thumb != null) {
                Image(
                    bitmap = thumb!!.asImageBitmap(),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Icon(
                    if (entry.isVideo) Icons.Filled.Videocam else Icons.Filled.MusicNote,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(24.dp),
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            if (textScale >= 1.15f || ParkLibrary.isPark(entry.uri)) {
                // 作品和音轨标题通常较长，换行后也可直接点标题播放。
                Text(
                    entry.displayName,
                    style = MaterialTheme.typography.bodyLarge.copy(fontSize = (15 * textScale).sp),
                    fontWeight = FontWeight.Medium,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            } else {
                // 标准 / 小字号：名称过长时横向滚动（跑马灯）
                MarqueeText(
                    text = entry.displayName,
                    modifier = Modifier.fillMaxWidth(),
                    style = MaterialTheme.typography.bodyLarge.copy(fontSize = (15 * textScale).sp),
                    fontWeight = FontWeight.Medium,
                    fadeColor = MaterialTheme.colorScheme.background,
                )
            }
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    when {
                        ParkLibrary.isHls(entry.uri) -> "HentaiPark · HLS"
                        ParkLibrary.isPark(entry.uri) -> {
                            val format = requireNotNull(entry.uri.lastPathSegment).substringAfterLast('.').uppercase()
                            if (entry.durationMs > 0) "HentaiPark · $format · ${formatDuration(entry.durationMs)}"
                            else "HentaiPark · $format"
                        }
                        entry.durationMs > 0 -> formatDuration(entry.durationMs)
                        entry.sizeBytes > 0 -> formatBytes(entry.sizeBytes)
                        else -> "--:--"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if ((entry.durationMs > 0 || ParkLibrary.isPark(entry.uri)) && entry.sizeBytes > 0) {
                    Text(
                        " · ${formatBytes(entry.sizeBytes)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        IconButton(onClick = onMore, modifier = Modifier.size(48.dp)) {
            Icon(
                Icons.Filled.MoreVert,
                contentDescription = "更多操作",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun RootManageDialog(
    roots: List<String>,
    onClose: () -> Unit,
    onAdd: () -> Unit,
    onRemove: (String) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("已授权文件夹") },
        text = {
            if (roots.isEmpty()) {
                Text("还没有授权任何文件夹")
            } else {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    roots.forEach { uriString ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { onRemove(uriString) }
                                .padding(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                Icons.Filled.FolderOpen,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.width(10.dp))
                            val uri = Uri.parse(uriString)
                            Text(
                                if (RootMedia.isRoot(uri)) "Root · ${RootMedia.label(uri)}"
                                else Uri.decode(uriString.substringAfterLast('/')),
                                modifier = Modifier.weight(1f),
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Icon(
                                Icons.Filled.Delete,
                                contentDescription = "移除",
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onAdd) { Text("添加") }
        },
        dismissButton = {
            TextButton(onClick = onClose) { Text("关闭") }
        },
    )
}

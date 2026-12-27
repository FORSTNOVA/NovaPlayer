package com.novaplayer.app.ui

import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.automirrored.outlined.QueueMusic
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.novaplayer.app.data.NpPrefs
import com.novaplayer.app.data.ParkLibrary
import com.novaplayer.app.data.RootMedia
import com.novaplayer.app.model.MediaEntry
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val library by viewModels<LibraryState>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { NovaPlayerTheme { Home(this@MainActivity, library) } }
    }
}

private enum class Destination(val label: String, val icon: ImageVector, val active: ImageVector) {
    LIBRARY("媒体库", Icons.Outlined.VideoLibrary, Icons.Filled.VideoLibrary),
    LISTS("播放列表", Icons.AutoMirrored.Outlined.QueueMusic, Icons.AutoMirrored.Filled.QueueMusic),
    RECENT("最近播放", Icons.Outlined.History, Icons.Filled.History),
    FOLDERS("文件夹", Icons.Outlined.Folder, Icons.Filled.Folder),
}

@Composable
private fun Destinations(rail: Boolean, itemWidth: Dp, current: Destination, change: (Destination) -> Unit) {
    val colors = MaterialTheme.colorScheme
    // 给相邻四字标签各留出边距，字号随系统增大到单个入口可容纳的上限。
    val size = with(LocalDensity.current) {
        minOf(12f, ((itemWidth - 16.dp).coerceAtLeast(40.dp) / 4).toSp().value).sp
    }
    val item: @Composable (Destination, Modifier) -> Unit = { page, slot ->
        val selected = page == current
        val label: @Composable () -> Unit = {
            Text(page.label, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                style = MaterialTheme.typography.labelMedium, fontSize = size, maxLines = 1)
        }
        val icon: @Composable () -> Unit = {
            Icon(if (selected) page.active else page.icon, null)
        }
        if (rail) {
            NavigationRailItem(selected, { change(page) }, icon, label = label)
        } else {
            Column(slot.heightIn(min = 68.dp)
                .selectable(selected, role = Role.Tab, onClick = { change(page) }),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                CompositionLocalProvider(LocalContentColor provides if (selected) colors.primary else colors.onSurfaceVariant) {
                    Box(Modifier.size(60.dp, 32.dp)
                        .background(if (selected) colors.secondaryContainer else Color.Transparent,
                            RoundedCornerShape(20.dp)), contentAlignment = Alignment.Center) {
                        icon()
                    }
                    Spacer(Modifier.height(3.dp))
                    label()
                }
            }
        }
    }
    if (rail) {
        NavigationRail(containerColor = colors.surfaceContainerLow, windowInsets = WindowInsets(0)) {
            Column(Modifier.verticalScroll(rememberScrollState()).selectableGroup().padding(vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Destination.entries.forEach { item(it, Modifier) }
            }
        }
    } else {
        HorizontalDivider(color = colors.outlineVariant.copy(alpha = .6f))
        Row(Modifier.fillMaxWidth().selectableGroup().padding(vertical = 3.dp)) {
            Destination.entries.forEach { item(it, Modifier.weight(1f)) }
        }
    }
}

@Composable
private fun Home(context: MainActivity, library: LibraryState) {
    val connection = library.parkConnection
    val park by ParkLibrary.updates.collectAsState()
    val authError by RootMedia.authorizationFailure.collectAsState()
    val items = remember(library.scanned, park) {
        val connected = park
        if (connected == null) library.scanned else connected.mergedWith(library.scanned)
    }
    val byUri = remember(items) { items.associateBy { it.uri } }
    val snack = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var tab by rememberSaveable { mutableStateOf(Destination.LIBRARY) }
    val pages = rememberSaveableStateHolder()
    var sources by rememberSaveable { mutableStateOf(false) }
    var showRoot by rememberSaveable { mutableStateOf(false) }
    var showPark by rememberSaveable { mutableStateOf(false) }
    var showScale by rememberSaveable { mutableStateOf(false) }
    var target by rememberSaveable { mutableStateOf<MediaEntry?>(null) }
    var permissionError by rememberSaveable { mutableStateOf<String?>(null) }
    val mini = rememberMiniSession(park)

    fun notify(message: String) {
        scope.launch {
            snack.currentSnackbarData?.dismiss()
            snack.showSnackbar(message)
        }
    }

    fun connect(uri: Uri) {
        if (uri.toString() in library.roots) {
            notify("已经添加过这个文件夹")
        } else {
            library.addRoot(uri)
            tab = Destination.LIBRARY
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                connect(uri)
            } catch (e: SecurityException) {
                permissionError = "系统未授予长期读取权限。\n${e.message}"
            }
        }
    }

    fun play(queue: List<MediaEntry>, index: Int) {
        val missing = queue.firstOrNull { ParkLibrary.isPark(it.uri) && park?.contains(it.uri) != true }
        if (missing != null) {
            notify(if (connection.loading) "正在读取 HentaiPark 下载，请稍后播放"
                else "请先连接包含「${missing.displayName}」的 HentaiPark 目录")
            return
        }
        context.startActivity(Intent(context, PlayerActivity::class.java).apply {
            putPlaybackQueue(queue)
            putExtra(PlayerActivity.EXTRA_INDEX, index)
        })
    }

    DisposableEffect(context) {
        val prefs = NpPrefs.prefs(context)
        val observer = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (NpPrefs.affectsRecent(key)) library.refreshRecent()
        }
        prefs.registerOnSharedPreferenceChangeListener(observer)
        library.refreshRecent()
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(observer) }
    }
    BackHandler(enabled = tab != Destination.LIBRARY) { tab = Destination.LIBRARY }
    Surface(Modifier.fillMaxSize()) {
        BoxWithConstraints(Modifier.safeDrawingPadding()) {
            val rail = maxWidth >= 600.dp
            val itemWidth = if (rail) 80.dp else maxWidth / Destination.entries.size
            val keyboard = WindowInsets.ime.getBottom(LocalDensity.current) > 0
            Row(Modifier.fillMaxSize()) {
                val select: (Destination) -> Unit = { tab = it }
                if (rail && !showPark) Destinations(true, itemWidth, tab, select)
                Column(Modifier.weight(1f)) {
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                        Column(Modifier.widthIn(max = 1100.dp).fillMaxSize()) {
                            if (showPark) {
                                ParkScreen(connection, onBack = { showPark = false }, onLibrary = {
                                    showPark = false
                                    tab = Destination.LIBRARY
                                }) { work, index -> play(work.queue(), index) }
                            } else {
                                val problem = library.error
                                if (tab == Destination.LIBRARY || tab == Destination.FOLDERS) {
                                    if (library.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                                    val parkError = connection.failure
                                    if (problem != null) ErrorNotice(problem, library::rescan)
                                    if (parkError != null) {
                                        ErrorNotice("HentaiPark · $parkError", connection::retry)
                                    } else if (problem == null && authError != null && (park != null || library.hasRoot)) {
                                        ErrorNotice("Root 授权失败 · ${authError?.message}", library::rescan)
                                    }
                                }
                                pages.SaveableStateProvider(tab.name) {
                                    when (tab) {
                                        Destination.LIBRARY -> LibraryPage(
                                            items, library, mini.entry?.uri, hasPark = park != null || connection.saved != null,
                                            choose = { picker.launch(null) }, add = { sources = true },
                                            scale = { showScale = true }, play = ::play, addToList = { target = it },
                                        )
                                        Destination.LISTS -> PlaylistsPage(library, byUri, mini.entry?.uri,
                                            play = ::play, addToList = { target = it },
                                            browse = { tab = Destination.LIBRARY }, notify = ::notify)
                                        Destination.RECENT -> RecentPage(library, byUri, mini.entry?.uri, ::play,
                                            { target = it }, { tab = Destination.LIBRARY })
                                        Destination.FOLDERS -> FolderPage(library, park,
                                            add = { sources = true }, openPark = { showPark = true }, notify = ::notify)
                                    }
                                }
                            }
                        }
                        SnackbarHost(snack, Modifier.align(Alignment.BottomCenter))
                    }
                    if (!keyboard) {
                        if (!PlayerActivity.showingPip) MiniPlayerBar(mini)
                        if (!rail && !showPark) Destinations(false, itemWidth, tab, select)
                    }
                }
            }
        }
    }

    if (sources) SourceSheet(
        dismiss = { sources = false },
        choose = { sources = false; picker.launch(null) },
        root = { sources = false; showRoot = true },
        park = { sources = false; showPark = true },
    )
    if (showRoot) RootFolderPicker(onClose = { showRoot = false }) { uri ->
        showRoot = false
        connect(uri)
    }
    if (showScale) TextSizeSheet(library.textScale, { showScale = false }) {
        library.updateScale(it)
        showScale = false
    }
    target?.let { entry ->
        AddToListSheet(library, entry, dismiss = { target = null }, notify = ::notify)
    }
    permissionError?.let { message ->
        AlertDialog(onDismissRequest = { permissionError = null }, title = { Text("无法添加文件夹") },
            text = { Text(message) }, dismissButton = { TextButton(onClick = { permissionError = null }) { Text("取消") } },
            confirmButton = {
                TextButton(onClick = { permissionError = null; picker.launch(null) }) { Text("重新选择") }
            })
    }
}

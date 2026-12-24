package com.novaplayer.app.ui

import android.net.Uri
import android.util.Log
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.novaplayer.app.data.Artwork
import com.novaplayer.app.data.ParkLibrary
import com.novaplayer.app.data.ThumbnailLoader
import com.novaplayer.app.model.MediaEntry
import com.novaplayer.app.util.formatBytes
import com.novaplayer.app.util.formatDuration
import com.novaplayer.app.util.formatMediaLength
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

@Composable
internal fun MediaArt(entry: MediaEntry, modifier: Modifier, large: Boolean = false) {
    val context = LocalContext.current.applicationContext
    val hls = ParkLibrary.isHls(entry.uri)
    val park by ParkLibrary.updates.collectAsState()
    val detached = ParkLibrary.isPark(entry.uri) && park?.contains(entry.uri) != true
    var art by remember(entry.uri, entry.modifiedMs, large, detached) {
        mutableStateOf(ThumbnailLoader.cached(entry, large))
    }
    var failure by remember(entry.uri, entry.modifiedMs, large, detached) { mutableStateOf<String?>(null) }
    LaunchedEffect(entry.uri, entry.modifiedMs, large, detached) {
        if (!detached && !hls && art == null) {
            delay(if (large) 20L else 90L)
            try {
                art = ThumbnailLoader.load(context, entry, large)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                Log.w("MediaArt", "读取封面失败", e)
                failure = "封面读取失败 · ${e.message}"
            }
        }
    }
    Box(modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh),
        contentAlignment = Alignment.Center) {
        val found = art
        when {
            detached -> Icon(Icons.Filled.LinkOff, "HentaiPark 未连接")
            failure != null -> Icon(Icons.Default.BrokenImage, failure,
                tint = MaterialTheme.colorScheme.onSurfaceVariant)
            found is Artwork.Image -> Image(found.bitmap.asImageBitmap(), null, Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop)
            found == Artwork.NoCover -> RecordJacket(entry.uri.toString(), Modifier.fillMaxSize())
            entry.isVideo -> {
                Box(Modifier.fillMaxSize().background(Brush.linearGradient(
                    listOf(Color(0xFF235D5E), Color(0xFF122438)))), contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.PlayCircleOutline, null, tint = Color.White)
                }
            }
            else -> Icon(Icons.Default.MusicNote, null, tint = MaterialTheme.colorScheme.primary)
        }
    }
}

internal fun MediaEntry.formatLabel(): String = when {
    ParkLibrary.isHls(uri) -> "HentaiPark · HLS"
    ParkLibrary.isPark(uri) -> "HentaiPark · ${requireNotNull(uri.lastPathSegment).substringAfterLast('.').uppercase()}"
    isVideo -> "视频"
    else -> "音乐"
}

internal fun MediaEntry.description(): String = buildList {
    add(formatLabel())
    if (durationMs > 0L) add(formatMediaLength(durationMs))
    if (sizeBytes > 0L) add(formatBytes(sizeBytes).replace(' ', '\u00A0'))
}.joinToString("  ·  ")

@Composable
internal fun MediaRow(
    entry: MediaEntry,
    current: Boolean,
    scale: Float,
    onPlay: () -> Unit,
    progress: Long? = null,
    action: String = "播放",
    wideVideo: Boolean = false,
    trailing: @Composable () -> Unit = {},
) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = action, onClick = onPlay)
        .padding(start = 20.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        val width = if (wideVideo) 96.dp else 56.dp
        Box(Modifier.width(width).height(56.dp).clip(RoundedCornerShape(10.dp))) {
            MediaArt(entry, Modifier.fillMaxSize())
            if (current) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .48f)),
                contentAlignment = Alignment.Center) {
                Icon(Icons.Default.GraphicEq, "当前播放项", tint = Color.White)
            }
            if (progress != null && progress >= 1000L && entry.durationMs > 0L) {
                LinearProgressIndicator(progress = { (progress.toFloat() / entry.durationMs).coerceIn(0f, 1f) },
                    modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(4.dp),
                    color = Color(0xFF73F1CA), trackColor = Color.Black.copy(alpha = .5f))
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(entry.displayName, fontWeight = FontWeight.SemiBold, fontSize = (16 * scale).sp,
                lineHeight = (22 * scale).sp, maxLines = if (scale > 1.1f || ParkLibrary.isPark(entry.uri)) 3 else 2,
                color = if (current) colors.primary else colors.onSurface, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(4.dp))
            Text(
                if (progress != null && progress >= 1000L) "上次播到 ${formatDuration(progress)}" else entry.description(),
                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        trailing()
    }
}

@Composable
internal fun MediaGrid(
    entries: List<MediaEntry>,
    grid: LazyGridState,
    active: Uri?,
    scale: Float,
    play: PlayQueue,
    addToList: (MediaEntry) -> Unit,
    progress: Map<Uri, Long> = emptyMap(),
    remove: ((MediaEntry) -> Unit)? = null,
    header: (@Composable () -> Unit)? = null,
) {
    var menu by remember { mutableStateOf<MediaEntry?>(null) }
    var confirm by remember { mutableStateOf<MediaEntry?>(null) }
    val videoOnly = remember(entries) { entries.all { it.isVideo } }
    LazyVerticalGrid(GridCells.Adaptive(360.dp), state = grid,
        contentPadding = PaddingValues(bottom = 18.dp)) {
        if (header != null) item(span = { GridItemSpan(maxLineSpan) }, key = "header") { header() }
        itemsIndexed(entries, key = { _, entry -> entry.uri.toString() }) { i, entry ->
            MediaRow(entry, active == entry.uri, scale, { play(entries, i) }, progress[entry.uri], wideVideo = videoOnly) {
                if (remove == null) {
                    ActionIcon(Icons.AutoMirrored.Filled.PlaylistAdd, "添加到播放列表 · ${entry.displayName}") {
                        addToList(entry)
                    }
                } else {
                    ActionIcon(Icons.Default.MoreVert, "更多操作 · ${entry.displayName}") { menu = entry }
                }
            }
        }
    }
    menu?.let { entry ->
        ActionSheet(entry.displayName, { menu = null }) {
            Text(entry.description(), Modifier.padding(start = 22.dp, end = 16.dp, bottom = 10.dp),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            OptionRow(Icons.AutoMirrored.Filled.PlaylistAdd, "添加到播放列表") {
                menu = null
                addToList(entry)
            }
            if (remove != null) {
                OptionRow(Icons.Default.RemoveCircleOutline, "从列表移除", destructive = true) {
                    menu = null
                    confirm = entry
                }
            }
        }
    }
    confirm?.let { entry ->
        ConfirmAction("从列表移除？", "移除「${entry.displayName}」会保留原文件。", "移除", { confirm = null }) {
            requireNotNull(remove)(entry)
            confirm = null
        }
    }
}

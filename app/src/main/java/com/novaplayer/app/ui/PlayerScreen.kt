package com.novaplayer.app.ui

import android.content.pm.ActivityInfo
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.Player
import com.novaplayer.app.data.ParkLibrary
import com.novaplayer.app.util.formatDuration
import com.novaplayer.app.util.formatMediaLength
import kotlinx.coroutines.delay

@Composable
internal fun PlayerScreen(state: PlaybackUi) {
    val activity = state.activity
    val entry = state.entry
    val subtitles = remember(entry.uri) {
        if (ParkLibrary.isPark(entry.uri)) {
            requireNotNull(ParkLibrary.catalog).tracks.getValue(entry.uri.pathSegments[1]).subtitles
        } else emptyList()
    }
    val visible = !activity.pipMode
    LaunchedEffect(activity.videoRect, visible, activity.background, entry.isVideo, state.playing) {
        activity.updatePip(entry.isVideo && state.playing)
    }
    LaunchedEffect(visible, entry.isVideo) {
        if (!visible && !entry.isVideo) activity.finish()
    }
    var allowReload by remember(entry.uri) { mutableStateOf(false) }
    LaunchedEffect(entry.uri, state.buffering) {
        allowReload = false
        if (ParkLibrary.isHls(entry.uri) && state.buffering) {
            delay(5_000L)
            allowReload = true
        }
    }
    LaunchedEffect(state.playing, entry.uri) {
        while (state.playing) {
            state.tick()
            delay(if (subtitles.isEmpty()) 400L else 100L)
        }
    }
    LaunchedEffect(state.sleepUntil) {
        state.remaining = (state.sleepUntil - System.currentTimeMillis()).coerceAtLeast(0L)
        while (state.remaining > 0L) {
            delay(1000L)
            state.remaining = (state.sleepUntil - System.currentTimeMillis()).coerceAtLeast(0L)
        }
        // 只有服务清除已到期的计时器并暂停播放。
    }
    LaunchedEffect(state.interaction, state.hint) {
        if (state.hint != null) {
            delay(900L)
            state.hint = null
        }
    }
    val canHide = entry.isVideo && state.controls && state.playing && state.target == null &&
        state.panel == null && state.error == null && !state.buffering
    LaunchedEffect(canHide, state.interaction) {
        if (canHide) {
            delay(3500L)
            state.controls = false
        }
    }
    DisposableEffect(state.fullscreen) {
        val window = activity.window
        val bars = WindowInsetsControllerCompat(window, window.decorView)
        if (state.fullscreen) {
            bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            bars.hide(WindowInsetsCompat.Type.systemBars())
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
        onDispose {
            if (activity.requestedOrientation == ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE) {
                activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                bars.show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }
    DisposableEffect(state.playing, entry.isVideo) {
        if (state.playing && entry.isVideo) activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { activity.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }
    BackHandler(enabled = state.fullscreen) { state.fullscreen = false }

    Box(Modifier.fillMaxSize()) {
        if (entry.isVideo) VideoPage(state, allowReload, subtitles)
        else AudioPage(state, subtitles)
        if (visible) {
            state.hint?.let { message ->
                Text(message, Modifier.align(Alignment.Center).background(Color.Black.copy(alpha = .8f),
                    RoundedCornerShape(22.dp)).padding(horizontal = 18.dp, vertical = 12.dp), color = Color.White)
            }
            state.error?.let { message ->
                Box(Modifier.fillMaxSize().safeDrawingPadding().padding(vertical = 54.dp),
                    contentAlignment = Alignment.Center) {
                    ErrorNotice(message, state::retry)
                }
            }
            PlayerPanels(state, subtitles)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TimeBar(state: PlaybackUi) {
    val duration = state.duration
    val current = state.displayed
    val length = remember(duration) { if (duration > 0) formatMediaLength(duration) else "–:––" }
    val elapsed = if (duration > 0 && current >= duration) length else formatDuration(current)
    val enabled = state.seekable && duration > 0 && state.error == null
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth()) {
        Slider(
            value = if (duration > 0L) (current.toFloat() / duration).coerceIn(0f, 1f) else 0f,
            enabled = enabled,
            onValueChange = { fraction -> state.target = (fraction.toDouble() * state.duration).toLong() },
            onValueChangeFinished = {
                // 手指松开时读取最新目标，避免捕获上一帧的进度。
                state.target?.let(state::seekTo)
            },
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).semantics {
                contentDescription = "播放进度"
                stateDescription = "$elapsed / $length"
            },
            thumb = {
                Box(Modifier.size(if (state.target == null) 14.dp else 20.dp).background(colors.primary, CircleShape))
            },
            track = {
                val progress = it.value
                Box(Modifier.fillMaxWidth().height(5.dp).clip(CircleShape).background(Color.White.copy(alpha = .26f))) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(progress).background(colors.primary))
                }
            },
        )
        TimelineLabels(elapsed, length, state.remaining)
    }
}

@Composable
private fun TimelineLabels(elapsed: String, length: String, remaining: Long) {
    val type = MaterialTheme.typography.labelMedium
    val accent = MaterialTheme.colorScheme.primary
    Layout(modifier = Modifier.fillMaxWidth(), content = {
        Text(elapsed, style = type, color = Color.White)
        Text(length, style = type, color = Color.White)
        if (remaining > 0) Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Bedtime, null, Modifier.size(14.dp), tint = accent)
            Text("  ${formatDuration(remaining)} 后暂停", style = type, color = accent)
        }
    }) { items, bounds ->
        // 两端时间分别按自身宽度测量。中间放不下完整倒计时时，单独居中显示一行。
        val loose = bounds.copy(minWidth = 0)
        val start = items[0].measure(loose)
        val end = items[1].measure(loose)
        val timer = if (remaining > 0) items[2].measure(loose) else null
        val width = bounds.maxWidth
        val row = maxOf(start.height, end.height)
        val free = width - 2 * (maxOf(start.width, end.width) + 6.dp.roundToPx())
        val extra = if (timer != null && timer.width > free) timer.height else 0
        layout(width, row + extra) {
            start.placeRelative(0, 0)
            end.placeRelative(width - end.width, 0)
            if (timer != null) timer.placeRelative((width - timer.width) / 2, if (extra > 0) row else 0)
        }
    }
}

@Composable
internal fun Transport(state: PlaybackUi, video: Boolean) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceEvenly) {
        if (!video) {
            IconButton(onClick = { state.player.shuffleModeEnabled = !state.shuffle },
                modifier = Modifier.size(48.dp).semantics { selected = state.shuffle }) {
                Icon(Icons.Default.Shuffle, if (state.shuffle) "关闭随机播放" else "随机播放",
                    tint = if (state.shuffle) colors.primary else colors.onSurfaceVariant)
            }
        }
        IconButton(onClick = { state.skip(false) }, enabled = state.previous,
            modifier = Modifier.size(48.dp), colors = IconButtonDefaults.iconButtonColors(
                contentColor = Color.White, disabledContentColor = Color.White.copy(alpha = .35f))) {
            Icon(Icons.Default.SkipPrevious, "上一项", Modifier.size(34.dp))
        }
        val size = if (video) 64.dp else 72.dp
        FilledIconButton(onClick = state::toggle, enabled = state.error == null, modifier = Modifier.size(size),
            shape = CircleShape, colors = IconButtonDefaults.filledIconButtonColors(
                containerColor = if (video) Color.Black.copy(alpha = .52f) else colors.primary,
                contentColor = if (video) Color.White else colors.onPrimary)) {
            if (state.buffering) CircularProgressIndicator(Modifier.size(size - 6.dp).semantics {
                contentDescription = "正在缓冲"
            }, color = LocalContentColor.current, strokeWidth = 2.dp)
            Icon(when {
                state.ended -> Icons.Default.Replay
                state.playing -> Icons.Default.Pause
                else -> Icons.Default.PlayArrow
            }, when {
                state.ended -> "重新播放"
                state.playing -> "暂停"
                else -> "播放"
            }, Modifier.size(40.dp))
        }
        IconButton(onClick = { state.skip(true) }, enabled = state.next,
            modifier = Modifier.size(48.dp), colors = IconButtonDefaults.iconButtonColors(
                contentColor = Color.White, disabledContentColor = Color.White.copy(alpha = .35f))) {
            Icon(Icons.Default.SkipNext, "下一项", Modifier.size(34.dp))
        }
        if (!video) IconButton(onClick = state::cycleRepeat,
            modifier = Modifier.size(48.dp).semantics { selected = state.repeat != Player.REPEAT_MODE_OFF }) {
            Icon(if (state.repeat == Player.REPEAT_MODE_ONE) Icons.Default.RepeatOne else Icons.Default.Repeat,
                state.repeatTitle(), tint = if (state.repeat == Player.REPEAT_MODE_OFF) colors.onSurfaceVariant else colors.primary)
        }
    }
}

internal fun PlaybackUi.repeatTitle() = when (repeat) {
    Player.REPEAT_MODE_ONE -> "单曲循环"
    Player.REPEAT_MODE_ALL -> "列表循环"
    else -> "顺序播放"
}

internal fun speedLabel(speed: Float) = "${speed.toString().removeSuffix(".0")}×"

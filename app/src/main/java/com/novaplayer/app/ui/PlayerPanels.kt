package com.novaplayer.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import com.novaplayer.app.data.ParkLibrary
import com.novaplayer.app.data.ParkSubtitle
import com.novaplayer.app.playback.LoudnessNormalization
import com.novaplayer.app.util.formatDuration

@Composable
internal fun PlayerPanels(state: PlaybackUi, subtitles: List<ParkSubtitle>) {
    val close = { state.panel = null; state.showControls() }
    when (state.panel) {
        Panel.QUEUE -> QueueSheet(state, close)
        Panel.SPEED -> ActionSheet("播放速度", close) {
            listOf(.5f, .75f, 1f, 1.25f, 1.5f, 1.75f, 2f).forEach { speed ->
                ChoiceRow(if (speed == 1f) "正常速度 · 1×" else speedLabel(speed), state.speed == speed) {
                    state.player.setPlaybackSpeed(speed)
                    close()
                }
            }
        }
        Panel.TIMER -> ActionSheet("定时关闭", close) {
            if (state.remaining > 0L) {
                OptionRow(Icons.Default.TimerOff, "取消定时", "还剩 ${formatDuration(state.remaining)}") { state.setTimer(0) }
            }
            listOf(15, 30, 45, 60, 90).forEach { minutes ->
                OptionRow(Icons.Default.Bedtime, "$minutes 分钟后暂停") { state.setTimer(minutes) }
            }
        }
        Panel.SKIP -> ActionSheet("双击跳转时长", close) {
            listOf(5, 10, 15, 20, 30).forEach { seconds ->
                ChoiceRow("$seconds 秒", state.skipSeconds == seconds) { state.setSkip(seconds) }
            }
        }
        Panel.LOUDNESS -> LoudnessControl(close)
        Panel.CAPTIONS -> ActionSheet("字幕", close) {
            ChoiceRow("关闭字幕", state.subtitle < 0) { state.subtitle = -1; close() }
            subtitles.forEachIndexed { index, sub ->
                ChoiceRow(sub.title, state.subtitle == index) { state.subtitle = index; close() }
            }
        }
        Panel.GESTURES -> ActionSheet("视频手势", close) {
            Text("轻点画面显示或隐藏控制栏。双击中间播放或暂停。\n\n双击左侧快退，双击右侧快进，每次 ${state.skipSeconds} 秒。\n\n在左侧上下滑动调节亮度，在右侧上下滑动调节音量。",
                Modifier.padding(horizontal = 22.dp, vertical = 10.dp), style = MaterialTheme.typography.bodyLarge)
        }
        Panel.TOOLS -> ActionSheet("播放设置", close) {
            val status by LoudnessNormalization.status.collectAsState()
            val activity = state.activity
            if (state.entry.isVideo) {
                OptionRow(Icons.Default.Headphones, "视频后台播放", "返回时保留声音，按主页键进入画中画",
                    trailing = { Switch(activity.background, onCheckedChange = null) }) {
                    activity.setBackgroundPlayback(!activity.background)
                }
                OptionRow(Icons.Default.Shuffle, "随机播放",
                    trailing = { Switch(state.shuffle, onCheckedChange = null) }) {
                    state.player.shuffleModeEnabled = !state.shuffle
                }
                OptionRow(if (state.repeat == Player.REPEAT_MODE_ONE) Icons.Default.RepeatOne else Icons.Default.Repeat,
                    state.repeatTitle(), "点按切换循环模式", onClick = state::cycleRepeat)
                OptionRow(Icons.Default.FastForward, "双击跳转时长", "${state.skipSeconds} 秒") { state.panel = Panel.SKIP }
                OptionRow(Icons.Default.TouchApp, "视频手势") { state.panel = Panel.GESTURES }
            } else {
                OptionRow(Icons.Default.Speed, "播放速度", speedLabel(state.speed)) { state.panel = Panel.SPEED }
                OptionRow(Icons.Default.Bedtime, "定时关闭",
                    if (state.remaining > 0L) "还剩 ${formatDuration(state.remaining)}" else "未开启") {
                    state.panel = Panel.TIMER
                }
            }
            OptionRow(Icons.Default.Equalizer, "音量均衡", status.text) { state.panel = Panel.LOUDNESS }
            if (ParkLibrary.isHls(state.entry.uri)) {
                OptionRow(Icons.Default.Refresh, "重新加载当前位置") { close(); state.retry() }
            }
        }
        null -> Unit
    }
}

@Composable
private fun ChoiceRow(title: String, checked: Boolean, action: () -> Unit) {
    Row(Modifier.fillMaxWidth().selectable(checked, role = Role.RadioButton, onClick = action)
        .heightIn(min = 54.dp).padding(horizontal = 22.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), color = if (checked) MaterialTheme.colorScheme.primary else LocalContentColor.current)
        RadioButton(selected = checked, onClick = null)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QueueSheet(state: PlaybackUi, close: () -> Unit) {
    val scroll = rememberLazyListState(initialFirstVisibleItemIndex = (state.index - 1).coerceAtLeast(0))
    ModalBottomSheet(onDismissRequest = close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("播放队列", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${state.index + 1} / ${state.queue.size}", style = MaterialTheme.typography.bodyMedium)
            ActionIcon(Icons.Default.Close, "关闭队列", onClick = close)
        }
        val large = LocalDensity.current.fontScale >= 1.6f
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { state.player.shuffleModeEnabled = !state.shuffle }) {
                if (!large) {
                    Icon(Icons.Default.Shuffle, null, Modifier.size(20.dp))
                    Spacer(Modifier.width(6.dp))
                }
                Text(if (state.shuffle) "随机已开" else "随机已关")
            }
            TextButton(onClick = state::cycleRepeat) {
                if (!large) {
                    Icon(Icons.Default.Repeat, null, Modifier.size(20.dp))
                    Spacer(Modifier.width(6.dp))
                }
                Text(state.repeatTitle())
            }
        }
        LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false), state = scroll,
            contentPadding = PaddingValues(bottom = 22.dp)) {
            itemsIndexed(state.queue, key = { _, entry -> entry.uri.toString() }) { i, entry ->
                MediaRow(entry, i == state.index, 1f, { state.jump(i) }) {
                    if (i == state.index) Icon(Icons.Default.Check, "当前播放中", Modifier.padding(end = 16.dp),
                        tint = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
}

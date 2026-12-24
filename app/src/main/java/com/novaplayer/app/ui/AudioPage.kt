package com.novaplayer.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.novaplayer.app.data.ParkSubtitle

@Composable
internal fun AudioPage(state: PlaybackUi, subtitles: List<ParkSubtitle>) {
    val palette = MaterialTheme.colorScheme
    val brush = Brush.verticalGradient(listOf(Color(0xFF1A3C37), Color(0xFF101E1E), Color(0xFF0A1313)))
    Column(Modifier.fillMaxSize().background(brush).safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp).heightIn(min = 56.dp),
            verticalAlignment = Alignment.CenterVertically) {
            ActionIcon(Icons.Default.KeyboardArrowDown, "收起播放器") { state.activity.finish() }
            Text("正在播放", Modifier.weight(1f), textAlign = TextAlign.Center,
                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            ActionIcon(Icons.Default.MoreVert, "播放设置") { state.panel = Panel.TOOLS }
        }
        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
            val landscape = maxWidth > 560.dp && maxWidth > maxHeight
            val compact = maxHeight < 535.dp
            val cover = @Composable { side: Dp ->
                Box(Modifier.size(side).clip(RoundedCornerShape(22.dp))) {
                    MediaArt(state.entry, Modifier.fillMaxSize(), large = true)
                    if (state.subtitle in subtitles.indices) {
                        CaptionOverlay(subtitles[state.subtitle], state.position, video = false, controls = false)
                    }
                }
            }
            val details = @Composable {
                Column(Modifier.fillMaxWidth()) {
                    Text(state.entry.displayName, Modifier.fillMaxWidth().basicMarquee(),
                        style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, maxLines = 1)
                    Spacer(Modifier.height(6.dp))
                    Text("${state.entry.formatLabel()}   ·   第 ${state.index + 1} / ${state.queue.size} 项",
                        style = MaterialTheme.typography.bodyMedium, color = palette.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    TimeBar(state)
                    Spacer(Modifier.height(if (landscape || compact) 8.dp else 22.dp))
                    Transport(state, video = false)
                    Spacer(Modifier.height(if (landscape || compact) 8.dp else 22.dp))
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween) {
                        TextButton(onClick = { state.panel = Panel.SPEED }, modifier = Modifier.semantics {
                            contentDescription = "播放速度"
                        }) { Text(speedLabel(state.speed), fontSize = 16.sp, color = palette.onSurface) }
                        IconButton(onClick = { state.panel = Panel.TIMER }) {
                            Icon(Icons.Default.Bedtime, "定时关闭",
                                tint = if (state.remaining > 0) palette.primary else palette.onSurface)
                        }
                        if (subtitles.isNotEmpty()) {
                            ActionIcon(Icons.Default.Subtitles, "字幕") { state.panel = Panel.CAPTIONS }
                        } else ActionIcon(Icons.Default.Equalizer, "音量均衡") { state.panel = Panel.LOUDNESS }
                        ActionIcon(Icons.AutoMirrored.Filled.QueueMusic, "播放队列") { state.panel = Panel.QUEUE }
                    }
                }
            }
            if (landscape) {
                val side = minOf(maxHeight - 24.dp, maxWidth * .36f, 430.dp).coerceAtLeast(100.dp)
                Row(Modifier.fillMaxSize().padding(horizontal = 24.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center) {
                    cover(side)
                    Spacer(Modifier.width(36.dp))
                    Column(Modifier.widthIn(max = 480.dp).weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()).padding(vertical = 8.dp)) { details() }
                }
            } else {
                val extra = (LocalDensity.current.fontScale - 1.4f).coerceAtLeast(0f) * 100f
                val controls = if (compact) 316.dp else 356.dp
                val side = minOf(maxWidth - 64.dp, maxHeight - controls - extra.dp, 460.dp).coerceAtLeast(80.dp)
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                    .padding(horizontal = if (compact) 16.dp else 24.dp, vertical = if (compact) 4.dp else 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    cover(side)
                    Spacer(Modifier.height(if (compact) 14.dp else 32.dp))
                    Box(Modifier.widthIn(max = 480.dp)) { details() }
                }
            }
        }
    }
}

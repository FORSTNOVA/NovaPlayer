package com.novaplayer.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import com.novaplayer.app.data.NpPrefs
import com.novaplayer.app.playback.LoudnessNormalization

@Composable
internal fun LoudnessControl(close: () -> Unit) {
    val context = LocalContext.current
    val status by LoudnessNormalization.status.collectAsState()
    ActionSheet("音量均衡", close) {
        OptionRow(Icons.Default.Equalizer, "开启音量均衡", status.text, trailing = {
            Switch(checked = status.enabled, onCheckedChange = null)
        }) { NpPrefs.setLoudnessEnabled(context, !status.enabled) }
        listOf(true to "实时均衡", false to "按文件统一").forEach { (realtime, label) ->
            Row(Modifier.fillMaxWidth().selectable(status.realtime == realtime, role = Role.RadioButton) {
                NpPrefs.setLoudnessRealtime(context, realtime)
            }.padding(horizontal = 22.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically) {
                RadioButton(selected = status.realtime == realtime, onClick = null)
                Spacer(Modifier.width(18.dp))
                Text(label)
            }
        }
        Text(if (status.realtime)
            "播放时提高轻声、降低响声，支持单声道和立体声。增益会平滑变化，最高放大 20 dB，配有静音保护和峰值控制。"
        else "分析完整音轨后统一调整音量，保留文件内的强弱变化。分析结果会缓存。放大需要 Android 9 或更新系统及设备音效支持。",
            Modifier.padding(horizontal = 22.dp, vertical = 12.dp),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        TextButton(onClick = close, modifier = Modifier.align(Alignment.End).padding(end = 12.dp)) { Text("完成") }
    }
}

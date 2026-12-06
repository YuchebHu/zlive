package com.yucheb.shutterrelay.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yucheb.shutterrelay.BuildConfig
import com.yucheb.shutterrelay.core.Diag
import com.yucheb.shutterrelay.ui.AppViewModel

@Composable
fun SettingsScreen(vm: AppViewModel) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val slots by vm.slots.collectAsStateWithLifecycle()
    val context = LocalContext.current

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("设置", style = MaterialTheme.typography.titleLarge)

        SettingsCard("传输") {
            SettingSwitch(
                title = "拍完自动接收",
                subtitle = "相机新增照片时自动加入下载队列（Wi-Fi）",
                checked = settings.autoReceive,
                onChange = { value -> vm.updateSettings { it.copy(autoReceive = value) } },
            )
            SettingSwitch(
                title = "自动接收 JPG",
                subtitle = "主开关打开时，JPG 自动入队",
                checked = settings.autoJpeg,
                onChange = { value -> vm.updateSettings { it.copy(autoJpeg = value) } },
            )
            SettingSwitch(
                title = "自动接收 RAW",
                subtitle = "NEF 文件较大，按需开启",
                checked = settings.autoRaw,
                onChange = { value -> vm.updateSettings { it.copy(autoRaw = value) } },
            )
            SettingSwitch(
                title = "自动接收视频",
                subtitle = "视频很大，默认关闭；建议手动选或走 USB",
                checked = settings.autoVideo,
                onChange = { value -> vm.updateSettings { it.copy(autoVideo = value) } },
            )
            if (slots.size > 1) {
                ChoiceRow(
                    title = "自动接收卡槽",
                    subtitle = "只自动接收选中的卡槽；手动下载不受影响",
                    options = listOf(0) + slots.map { it.id },
                    selected = settings.autoReceiveStorageId,
                    label = { id ->
                        if (id == 0) "全部"
                        else slots.firstOrNull { it.id == id }?.label ?: "卡槽"
                    },
                    onSelect = { value -> vm.updateSettings { it.copy(autoReceiveStorageId = value) } },
                )
            }
            SettingSwitch(
                title = "允许重复下载",
                subtitle = "关闭时，已下载过的文件会被自动跳过",
                checked = settings.allowRedownload,
                onChange = { value -> vm.updateSettings { it.copy(allowRedownload = value) } },
            )
            TextButton(onClick = { vm.clearHistory() }) { Text("清空下载历史") }
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
            ChoiceRow(
                title = "分块大小",
                subtitle = "网络差就调小，稳定时 4–8 MiB 更快",
                options = listOf(1, 2, 4, 8),
                selected = settings.chunkMb,
                label = { "$it MiB" },
                onSelect = { value -> vm.updateSettings { it.copy(chunkMb = value) } },
            )
            ChoiceRow(
                title = "相册读取数量",
                subtitle = "一次从相机读取多少个文件信息",
                options = listOf(100, 300, 600),
                selected = settings.galleryLimit,
                label = { "$it" },
                onSelect = { value -> vm.updateSettings { it.copy(galleryLimit = value) } },
            )
        }

        SettingsCard("连接") {
            Text("上次相机地址", style = MaterialTheme.typography.titleMedium)
            Text(
                settings.lastHost,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { context.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS)) },
                    modifier = Modifier.weight(1f),
                ) { Text("打开 WLAN 设置") }
                OutlinedButton(
                    onClick = {
                        context.startActivity(
                            Intent(
                                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.parse("package:${context.packageName}"),
                            ),
                        )
                    },
                    modifier = Modifier.weight(1f),
                ) { Text("应用权限") }
            }
            Spacer(Modifier.height(8.dp))
            Button(onClick = { vm.disconnect() }, modifier = Modifier.fillMaxWidth()) {
                Text("断开当前连接")
            }
        }

        SettingsCard("显示") {
            SettingSwitch(
                title = "遥控时屏幕常亮",
                subtitle = "取景和传输时不让屏幕熄灭",
                checked = settings.keepScreenOn,
                onChange = { value -> vm.updateSettings { it.copy(keepScreenOn = value) } },
            )
        }

        SettingsCard("关于") {
            Text("快门快传 ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.titleMedium)
            Text(
                "Wi-Fi: PTP/IP over TCP 15740  ·  USB: MTP",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                "只使用公开的 PTP/IP 协议与 Android 官方 MTP API，不包含尼康官方代码。仅个人使用。",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = {
                    val text = Diag.read().takeLast(80_000).ifBlank { "暂无日志" }
                    val intent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TITLE, "快门快传诊断日志")
                        putExtra(Intent.EXTRA_TEXT, text)
                    }
                    runCatching {
                        context.startActivity(
                            Intent.createChooser(intent, "分享诊断日志")
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                        )
                    }.onFailure {
                        Toast.makeText(context, "没有可用的分享应用，请用“复制日志”", Toast.LENGTH_LONG).show()
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("分享诊断日志") }
            TextButton(onClick = {
                val text = Diag.read().takeLast(80_000).ifBlank { "暂无日志" }
                val clipboard = context.getSystemService(ClipboardManager::class.java)
                clipboard?.setPrimaryClip(ClipData.newPlainText("快门快传诊断日志", text))
                Toast.makeText(context, "诊断日志已复制", Toast.LENGTH_SHORT).show()
            }) { Text("复制日志") }
            TextButton(onClick = { Diag.clear() }) { Text("清空日志") }
        }

        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun SettingsCard(title: String, content: @Composable () -> Unit) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            content()
        }
    }
}

@Composable
private fun SettingSwitch(
    title: String,
    subtitle: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(
                subtitle,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        Spacer(Modifier.width(10.dp))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun <T> ChoiceRow(
    title: String,
    subtitle: String,
    options: List<T>,
    selected: T,
    label: (T) -> String,
    onSelect: (T) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        Text(
            subtitle,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEach { option ->
                FilterChip(
                    selected = option == selected,
                    onClick = { onSelect(option) },
                    label = { Text(label(option)) },
                )
            }
        }
    }
}

package com.yucheb.shutterrelay.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Cable
import androidx.compose.material.icons.outlined.LinkOff
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yucheb.shutterrelay.core.model.ConnectionState
import com.yucheb.shutterrelay.core.model.Source
import com.yucheb.shutterrelay.ui.AppViewModel

@Composable
fun ConnectScreen(vm: AppViewModel, onOpenGallery: () -> Unit) {
    val connection by vm.connection.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    var host by rememberSaveable { mutableStateOf(settings.lastHost) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Column {
            Text("快门快传", style = MaterialTheme.typography.headlineSmall)
            Text(
                "Nikon Z f · Wi-Fi + USB 双通道",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
            val netInfo = remember(connection) { vm.wifiSummary() }
            if (netInfo.isNotBlank()) {
                Text(
                    netInfo,
                    color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }

        StatusCard(connection)

        when (val state = connection) {
            is ConnectionState.Connected -> {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            SourceBadge(state.source)
                            Spacer(Modifier.width(10.dp))
                            Column {
                                Text(state.model, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    state.detail,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                        Button(onClick = onOpenGallery, modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Outlined.PhotoLibrary, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("进入相册")
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedButton(onClick = { vm.refresh() }, modifier = Modifier.weight(1f)) {
                                Icon(Icons.Outlined.Refresh, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("刷新")
                            }
                            OutlinedButton(onClick = { vm.disconnect() }, modifier = Modifier.weight(1f)) {
                                Icon(Icons.Outlined.LinkOff, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("断开")
                            }
                        }
                    }
                }
            }

            else -> {
                OutlinedTextField(
                    value = host,
                    onValueChange = { host = it },
                    label = { Text("相机地址") },
                    supportingText = { Text("默认 192.168.1.1；自动扫描失败时再手填") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Button(
                    onClick = { vm.connectWifi(host.trim().ifBlank { null }) },
                    modifier = Modifier.fillMaxWidth().height(50.dp),
                ) {
                    Icon(Icons.Outlined.Wifi, null, Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("连接相机 Wi-Fi")
                }
                OutlinedButton(
                    onClick = { vm.connectUsb() },
                    modifier = Modifier.fillMaxWidth().height(50.dp),
                ) {
                    Icon(Icons.Outlined.Cable, null, Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("USB 连接（更快）")
                }
                OutlinedButton(
                    onClick = { vm.connectSta(host.trim().ifBlank { null }) },
                    modifier = Modifier.fillMaxWidth().height(50.dp),
                ) {
                    Icon(Icons.Outlined.Wifi, null, Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("手机热点 STA（相机加入热点）")
                }
                if (state is ConnectionState.Error) {
                    Text(
                        state.message,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }

        TipsCard()
    }
}

@Composable
private fun StatusCard(state: ConnectionState) {
    val (color, title, detail) = when (state) {
        is ConnectionState.Disconnected -> Triple(
            MaterialTheme.colorScheme.onSurfaceVariant,
            "未连接",
            "先连相机热点，或插 USB-C 线",
        )
        is ConnectionState.Connecting -> Triple(
            Color(0xFFFDE804),
            "正在连接",
            state.message,
        )
        is ConnectionState.Connected -> Triple(
            Color(0xFF63D471),
            if (state.source == Source.WIFI) "Wi-Fi 已连接" else "USB 已连接",
            "${state.model} · ${state.detail}",
        )
        is ConnectionState.Error -> Triple(
            MaterialTheme.colorScheme.error,
            "连接失败",
            state.message,
        )
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, color.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(color),
            )
            Spacer(Modifier.width(12.dp))
            Column {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(
                    detail,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

@Composable
private fun SourceBadge(source: Source) {
    val text = if (source == Source.WIFI) "Wi-Fi" else "USB"
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.15f),
    ) {
        Text(
            text,
            color = MaterialTheme.colorScheme.primary,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun TipsCard() {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("连接小抄", style = MaterialTheme.typography.titleMedium)
            TipRow("1", "相机：网络菜单 → 连接到智能设备 → Wi-Fi 连接 → 建立 Wi-Fi 连接")
            TipRow("2", "手机先连相机热点；提示“无法访问互联网”时选“保持连接”")
            TipRow("3", "小米：设置 → WLAN → WLAN 助理 → 关闭“智能选网/自动切换移动数据”")
            TipRow("4", "小米：应用管理 → 快门快传 → 省电策略 → 无限制")
            TipRow("5", "USB：设置 → 更多连接方式 → OTG 打开；用 USB 3 数据线")
            TipRow("6", "如果日志出现 InitFail：先退出 SnapBridge、重启相机 Wi-Fi；相机一次只接受一个客户端")
            TipRow("7", "STA 模式：相机网络菜单 → 连接到智能设备 → Wi-Fi 连接（STA 模式）→ 创建配置文件 → 选手机热点")
            TipRow("8", "STA 模式建议手机热点开 5GHz；国行 Zf 只支持 2.4GHz，5GHz 不生效")
            TipRow("9", "STA 找不到相机时，在相机网络信息里看 IP，填到上面的地址栏再点 STA")
        }
    }
}

@Composable
private fun TipRow(number: String, text: String) {
    Row(verticalAlignment = Alignment.Top) {
        Box(
            Modifier
                .size(20.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            Text(number, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(10.dp))
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

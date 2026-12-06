package com.yucheb.shutterrelay.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yucheb.shutterrelay.core.model.TransferStatus
import com.yucheb.shutterrelay.core.model.TransferTask
import com.yucheb.shutterrelay.ui.AppViewModel
import com.yucheb.shutterrelay.ui.formatBytes
import com.yucheb.shutterrelay.ui.formatEta
import com.yucheb.shutterrelay.ui.formatSpeed

@Composable
fun TransfersScreen(vm: AppViewModel) {
    val tasks by vm.transfers.collectAsStateWithLifecycle()
    val totalBytes = tasks.sumOf { if (it.total > 0) it.total else 1L }
    val doneBytes = tasks.sumOf {
        when (it.status) {
            TransferStatus.DONE -> if (it.total > 0) it.total else 1L
            else -> it.bytes
        }
    }
    val fraction = if (totalBytes > 0) (doneBytes.toDouble() / totalBytes).toFloat() else 0f
    val finished = tasks.count { it.status == TransferStatus.DONE }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("传输队列", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.weight(1f))
            if (tasks.any { it.status == TransferStatus.RUNNING || it.status == TransferStatus.QUEUED }) {
                TextButton(onClick = { vm.cancelAll() }) { Text("全部停止") }
            }
            if (tasks.any { it.status == TransferStatus.DONE || it.status == TransferStatus.FAILED || it.status == TransferStatus.CANCELED }) {
                TextButton(onClick = { vm.clearFinished() }) { Text("清除已完成") }
            }
        }

        if (tasks.isNotEmpty()) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Outlined.Download,
                            null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "总进度  $finished / ${tasks.size}",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Spacer(Modifier.weight(1f))
                        Text(
                            "${formatBytes(doneBytes)} / ${formatBytes(totalBytes)}",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    LinearProgressIndicator(
                        progress = { fraction },
                        modifier = Modifier.fillMaxWidth().height(6.dp),
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }

        if (tasks.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        Icons.Outlined.Download,
                        null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text("还没有传输任务", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        "到相册里选照片或视频，点“下载”",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        } else {
            LazyColumn(
                contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(tasks, key = { it.id }) { task ->
                    TransferRow(
                        task = task,
                        onCancel = { vm.cancelTransfer(task.id) },
                        onRetry = { vm.retryTransfer(task.id) },
                    )
                }
            }
        }
    }
}

@Composable
private fun TransferRow(task: TransferTask, onCancel: () -> Unit, onRetry: () -> Unit) {
    val statusColor = when (task.status) {
        TransferStatus.QUEUED -> MaterialTheme.colorScheme.onSurfaceVariant
        TransferStatus.RUNNING -> MaterialTheme.colorScheme.primary
        TransferStatus.DONE -> Color(0xFF63D471)
        TransferStatus.FAILED -> MaterialTheme.colorScheme.error
        TransferStatus.CANCELED -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val statusText = when (task.status) {
        TransferStatus.QUEUED -> "排队中"
        TransferStatus.RUNNING -> "传输中"
        TransferStatus.DONE -> "已完成"
        TransferStatus.FAILED -> "失败"
        TransferStatus.CANCELED -> "已取消"
    }
    val total = if (task.total > 0) task.total else task.item.size
    val progress = if (total > 0) (task.bytes.toDouble() / total).toFloat().coerceIn(0f, 1f) else 0f

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    task.item.name,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(statusText, color = statusColor, style = MaterialTheme.typography.bodySmall)
            }

            Text(
                "${formatBytes(task.bytes)} / ${formatBytes(total)}" +
                    if (task.status == TransferStatus.RUNNING) "  ·  ${formatSpeed(task.speed)}" else "",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )

            if (task.status == TransferStatus.RUNNING) {
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth().height(5.dp),
                )
                val remaining = (total - task.bytes).coerceAtLeast(0)
                Text(
                    "剩余 ${formatEta(remaining, task.speed)}",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
            }

            if (task.error != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Outlined.ErrorOutline,
                        null,
                        Modifier.width(16.dp),
                        tint = MaterialTheme.colorScheme.error,
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        task.error,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }

            Row {
                Spacer(Modifier.weight(1f))
                when (task.status) {
                    TransferStatus.RUNNING, TransferStatus.QUEUED -> TextButton(onClick = onCancel) {
                        Text("取消")
                    }
                    TransferStatus.FAILED, TransferStatus.CANCELED -> Button(onClick = onRetry) {
                        Text("重试")
                    }
                    TransferStatus.DONE -> Unit
                }
            }
        }
    }
}

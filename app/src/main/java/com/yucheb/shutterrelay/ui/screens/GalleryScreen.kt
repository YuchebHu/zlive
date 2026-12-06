package com.yucheb.shutterrelay.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.yucheb.shutterrelay.core.model.MediaItem
import com.yucheb.shutterrelay.core.model.MediaKind
import com.yucheb.shutterrelay.ui.AppViewModel
import com.yucheb.shutterrelay.ui.formatBytes
import java.nio.ByteBuffer

private enum class GalleryFilter(val label: String) {
    ALL("全部"),
    PHOTO("JPG"),
    RAW("RAW"),
    VIDEO("视频"),
    UNDOWNLOADED("未下载"),
}

@Composable
fun GalleryScreen(vm: AppViewModel) {
    val items by vm.items.collectAsStateWithLifecycle()
    val loading by vm.loading.collectAsStateWithLifecycle()
    val slots by vm.slots.collectAsStateWithLifecycle()
    var filter by remember { mutableStateOf(GalleryFilter.ALL) }
    var slotFilter by remember { mutableStateOf<Int?>(null) }
    var selected by remember { mutableStateOf<Set<String>>(emptySet()) }
    var confirmDelete by remember { mutableStateOf(false) }
    var previewItem by remember { mutableStateOf<MediaItem?>(null) }
    var firstFilter by remember { mutableStateOf(true) }

    LaunchedEffect(filter) {
        if (firstFilter) {
            firstFilter = false
            return@LaunchedEffect
        }
        val kind = when (filter) {
            GalleryFilter.PHOTO -> MediaKind.PHOTO
            GalleryFilter.RAW -> MediaKind.RAW
            GalleryFilter.VIDEO -> MediaKind.VIDEO
            GalleryFilter.ALL, GalleryFilter.UNDOWNLOADED -> null
        }
        vm.refreshFilter(kind)
    }

    LaunchedEffect(slots) {
        if (slotFilter != null && slots.none { it.id == slotFilter }) slotFilter = null
    }

    val filtered = items.filter {
        (slotFilter == null || it.storageId == slotFilter) && when (filter) {
            GalleryFilter.ALL -> true
            GalleryFilter.PHOTO -> it.kind == MediaKind.PHOTO
            GalleryFilter.RAW -> it.kind == MediaKind.RAW
            GalleryFilter.VIDEO -> it.kind == MediaKind.VIDEO
            GalleryFilter.UNDOWNLOADED -> !it.downloaded
        }
    }
    val selectedItems = filtered.filter { it.id in selected }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("相机相册", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.width(8.dp))
            Text(
                "${filtered.size} 项",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
            Spacer(Modifier.weight(1f))
            TextButton(onClick = {
                selected = if (selected.size == filtered.size && filtered.isNotEmpty()) emptySet()
                else filtered.map { it.id }.toSet()
            }) {
                Text(if (selected.size == filtered.size && filtered.isNotEmpty()) "取消全选" else "全选")
            }
            IconButton(onClick = { vm.refresh() }) {
                Icon(Icons.Outlined.Refresh, contentDescription = "刷新")
            }
        }

        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            GalleryFilter.entries.forEach { f ->
                FilterChip(
                    selected = filter == f,
                    onClick = { filter = f },
                    label = { Text(f.label) },
                )
            }
        }

        if (slots.size > 1) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = slotFilter == null,
                    onClick = { slotFilter = null },
                    label = { Text("全部卡槽") },
                )
                slots.forEach { slot ->
                    FilterChip(
                        selected = slotFilter == slot.id,
                        onClick = { slotFilter = slot.id },
                        label = { Text("${slot.label} (${slot.count})") },
                    )
                }
            }
        }

        if (loading) {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                color = MaterialTheme.colorScheme.primary,
            )
        }

        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (filtered.isEmpty() && !loading) {
                Column(
                    Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(
                        Icons.Outlined.PhotoLibrary,
                        null,
                        Modifier.size(44.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text("没有文件", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        "连接相机后点右上角刷新",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(filtered, key = { it.id }) { item ->
                        GalleryCell(
                            item = item,
                            selected = item.id in selected,
                            onPreview = { previewItem = item },
                            onToggle = {
                                selected = if (item.id in selected) selected - item.id else selected + item.id
                            },
                            onNeedThumb = { vm.requestThumb(item) },
                        )
                    }
                }
            }
        }

        if (selectedItems.isNotEmpty()) {
            Surface(color = MaterialTheme.colorScheme.surface, shadowElevation = 8.dp) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("已选 ${selectedItems.size}", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = { confirmDelete = true }) {
                        Icon(Icons.Outlined.Delete, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.error)
                        Spacer(Modifier.width(4.dp))
                        Text("删除", color = MaterialTheme.colorScheme.error)
                    }
                    Spacer(Modifier.width(6.dp))
                    Button(onClick = {
                        vm.enqueue(selectedItems)
                        selected = emptySet()
                    }) {
                        Icon(Icons.Outlined.Download, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("下载")
                    }
                }
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("从相机删除？") },
            text = { Text("将删除相机卡上的 ${selectedItems.size} 个文件，此操作不可撤销。") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    vm.delete(selectedItems)
                    selected = emptySet()
                }) { Text("删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("取消") }
            },
        )
    }

    previewItem?.let { item ->
        PreviewDialog(
            item = item,
            vm = vm,
            onDismiss = { previewItem = null },
            onDownload = {
                vm.enqueue(listOf(item))
                previewItem = null
            },
        )
    }
}

@Composable
private fun PreviewDialog(
    item: MediaItem,
    vm: AppViewModel,
    onDismiss: () -> Unit,
    onDownload: () -> Unit,
) {
    var bytes by remember(item.id) { mutableStateOf<ByteArray?>(null) }
    var loading by remember(item.id) { mutableStateOf(true) }
    LaunchedEffect(item.id) {
        loading = true
        bytes = vm.loadPreview(item) ?: item.thumb
        loading = false
    }
    val model = remember(bytes) {
        bytes?.let { ByteBuffer.wrap(it) }
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = 460.dp)
                        .background(Color.Black),
                    contentAlignment = Alignment.Center,
                ) {
                    if (model != null) {
                        AsyncImage(
                            model = model,
                            contentDescription = item.name,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else if (loading) {
                        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                    } else {
                        Text("无法预览", color = Color.White.copy(alpha = 0.6f))
                    }
                }
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(item.name, style = MaterialTheme.typography.titleMedium)
                    Text(
                        "${formatBytes(item.size)}  ·  ${item.date.ifBlank { "时间未知" }}" +
                            if (item.downloaded) "  ·  已下载" else "",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Row(
                        Modifier.fillMaxWidth().padding(top = 6.dp),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        TextButton(onClick = onDismiss) { Text("关闭") }
                        Spacer(Modifier.width(8.dp))
                        Button(onClick = onDownload) {
                            Icon(Icons.Outlined.Download, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(if (item.downloaded) "再次下载" else "下载")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GalleryCell(
    item: MediaItem,
    selected: Boolean,
    onPreview: () -> Unit,
    onToggle: () -> Unit,
    onNeedThumb: () -> Unit,
) {
    val context = LocalContext.current
    val model = remember(item.thumb) {
        item.thumb?.let { bytes ->
            ImageRequest.Builder(context)
                .data(ByteBuffer.wrap(bytes))
                .crossfade(120)
                .build()
        }
    }

    LaunchedEffect(item.id, item.thumb) {
        if (item.thumb == null) onNeedThumb()
    }

    Box(
        Modifier
            .aspectRatio(1f)
            .clip(RoundedCornerShape(7.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable(onClick = onPreview)
            .then(
                if (selected) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(7.dp))
                else Modifier,
            ),
    ) {
        if (model != null) {
            AsyncImage(
                model = model,
                contentDescription = item.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Icon(
                if (item.kind == MediaKind.VIDEO) Icons.Outlined.Movie else Icons.Outlined.Image,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                modifier = Modifier.align(Alignment.Center).size(28.dp),
            )
        }

        if (item.downloaded) {
            Icon(
                Icons.Outlined.CheckCircle,
                contentDescription = "已下载",
                tint = Color(0xFF63D471),
                modifier = Modifier.align(Alignment.TopStart).padding(4.dp).size(16.dp),
            )
        }

        Box(
            Modifier
                .align(Alignment.TopEnd)
                .padding(4.dp)
                .size(19.dp)
                .clip(CircleShape)
                .clickable(onClick = onToggle)
                .background(
                    if (selected) MaterialTheme.colorScheme.primary
                    else Color.Black.copy(alpha = 0.35f),
                )
                .border(
                    1.dp,
                    if (selected) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.7f),
                    CircleShape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) {
                Icon(
                    Icons.Outlined.Check,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(13.dp),
                )
            }
        }

        Row(
            Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .background(Color.Black.copy(alpha = 0.55f))
                .padding(horizontal = 4.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                when (item.kind) {
                    MediaKind.PHOTO -> "JPG"
                    MediaKind.RAW -> "RAW"
                    MediaKind.VIDEO -> "VID"
                    MediaKind.OTHER -> "FILE"
                },
                color = Color(0xFFFDE804),
                fontSize = 8.sp,
            )
            Spacer(Modifier.width(4.dp))
            Text(
                item.name,
                color = Color.White,
                fontSize = 8.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

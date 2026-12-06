package com.yucheb.shutterrelay.ui.screens

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yucheb.shutterrelay.core.model.LiveViewState
import com.yucheb.shutterrelay.ui.AppViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.min
import kotlin.math.roundToInt

@Composable
fun RemoteScreen(vm: AppViewModel) {
    val live by vm.live.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val view = LocalView.current
    var timer by remember { mutableStateOf(0) }
    var countdown by remember { mutableStateOf<Int?>(null) }
    var showControls by remember { mutableStateOf(false) }
    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    var focusPoint by remember { mutableStateOf<androidx.compose.ui.geometry.Offset?>(null) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(focusPoint) {
        if (focusPoint != null) {
            delay(3000)
            focusPoint = null
        }
    }

    val currentContainer by rememberUpdatedState(containerSize)

    LaunchedEffect(Unit) { vm.startLiveView() }
    DisposableEffect(Unit) {
        onDispose { vm.stopLiveView() }
    }
    DisposableEffect(settings.keepScreenOn) {
        view.keepScreenOn = settings.keepScreenOn
        onDispose { view.keepScreenOn = false }
    }

    val bitmap = remember(live.frame) {
        live.frame?.let { BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() }
    }
    val currentBitmap by rememberUpdatedState(bitmap)

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("遥控取景", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.weight(1f))
            if (live.active) {
                Text(
                    "${live.fps.roundToInt()} fps",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.width(8.dp))
            }
            TextButton(onClick = { showControls = true }) { Text("参数") }
            OutlinedButton(onClick = { vm.stopLiveView() }) { Text("退出") }
        }

        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilterChip(
                selected = !live.movieMode,
                onClick = { vm.setLiveViewMode(false) },
                label = { Text("照片") },
            )
            FilterChip(
                selected = live.movieMode,
                onClick = { vm.setLiveViewMode(true) },
                label = { Text("视频") },
            )
            if (live.recording) {
                Text(
                    "● REC",
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.titleMedium,
                )
            }
        }

        Box(
            Modifier
                .fillMaxWidth()
                .weight(1f)
                .background(Color.Black)
                .onSizeChanged { containerSize = it }
                .pointerInput(Unit) {
                    detectTapGestures { offset ->
                        focusPoint = offset
                        val image = currentBitmap ?: return@detectTapGestures
                        val box = currentContainer
                        if (box.width <= 0 || box.height <= 0) return@detectTapGestures
                        val scale = min(
                            box.width.toFloat() / image.width,
                            box.height.toFloat() / image.height,
                        )
                        val shownWidth = image.width * scale
                        val shownHeight = image.height * scale
                        val left = (box.width - shownWidth) / 2f
                        val top = (box.height - shownHeight) / 2f
                        val nx = ((offset.x - left) / shownWidth).coerceIn(0f, 1f)
                        val ny = ((offset.y - top) / shownHeight).coerceIn(0f, 1f)
                        vm.tapFocus(nx, ny)
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            when {
                bitmap != null -> Image(
                    bitmap = bitmap,
                    contentDescription = "实时取景",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
                live.error != null -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        live.error ?: "",
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(24.dp),
                    )
                    if (live.error?.contains("传输") == true) {
                        Button(onClick = {
                            scope.launch {
                                vm.cancelAll()
                                delay(800)
                                vm.startLiveView()
                            }
                        }) { Text("停止传输并重试") }
                    }
                }
                else -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.size(12.dp))
                    Text("正在启动实时取景…", color = Color.White.copy(alpha = 0.7f))
                }
            }

            Column(
                Modifier.align(Alignment.TopStart).padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (live.mode.isNotBlank()) InfoChip(live.mode)
                    if (live.iso.isNotBlank()) InfoChip("ISO ${live.iso}")
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (live.shutter.isNotBlank()) InfoChip(live.shutter)
                    if (live.aperture.isNotBlank()) InfoChip(live.aperture)
                    if (live.expComp.isNotBlank()) InfoChip(live.expComp)
                }
            }

            Text(
                "点画面移动对焦点",
                color = Color.White.copy(alpha = 0.45f),
                fontSize = 10.sp,
                modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp),
            )

            countdown?.let { value ->
                Text(
                    "$value",
                    color = MaterialTheme.colorScheme.primary,
                    fontSize = 72.sp,
                    modifier = Modifier.align(Alignment.Center),
                )
            }

            focusPoint?.let { point ->
                Box(
                    Modifier
                        .align(Alignment.TopStart)
                        .offset {
                            IntOffset(
                                (point.x - 12.dp.toPx()).roundToInt(),
                                (point.y - 12.dp.toPx()).roundToInt(),
                            )
                        }
                        .size(24.dp)
                        .border(2.dp, MaterialTheme.colorScheme.primary, CircleShape),
                )
            }
        }

        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "自拍",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
            Spacer(Modifier.width(8.dp))
            listOf(0, 3, 5, 10).forEach { value ->
                FilterChip(
                    selected = timer == value,
                    onClick = { timer = value },
                    label = { Text(if (value == 0) "关" else "${value}s") },
                    modifier = Modifier.padding(horizontal = 2.dp),
                )
            }
        }

        Row(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 18.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilledTonalButton(
                onClick = { vm.af() },
                shape = CircleShape,
                contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
                modifier = Modifier.size(64.dp),
            ) {
                Text("AF", style = MaterialTheme.typography.titleMedium)
            }

            Box(
                Modifier
                    .size(78.dp)
                    .clip(CircleShape)
                    .border(
                        4.dp,
                        if (live.movieMode) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                        CircleShape,
                    )
                    .clickable {
                        if (live.movieMode) {
                            vm.toggleMovie()
                        } else if (timer == 0) {
                            vm.capture()
                        } else if (countdown == null) {
                            scope.launch {
                                for (i in timer downTo 1) {
                                    countdown = i
                                    delay(1000)
                                }
                                countdown = null
                                vm.capture()
                            }
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier
                        .size(if (live.movieMode && live.recording) 28.dp else 58.dp)
                        .clip(if (live.movieMode && live.recording) RoundedCornerShape(6.dp) else CircleShape)
                        .background(
                            if (live.movieMode) MaterialTheme.colorScheme.error
                            else MaterialTheme.colorScheme.primary,
                        ),
                )
            }

            OutlinedButton(
                onClick = { vm.stopLiveView() },
                shape = CircleShape,
                contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
                modifier = Modifier.size(64.dp),
            ) {
                Icon(Icons.Outlined.Close, contentDescription = "退出取景")
            }
        }
    }

    if (showControls) {
        ControlSheet(live = live, vm = vm, onDismiss = { showControls = false })
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ControlSheet(live: LiveViewState, vm: AppViewModel, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("拍摄参数", style = MaterialTheme.typography.titleLarge)
            Text(
                "${live.mode.ifBlank { "--" }}  ·  ${live.shutter.ifBlank { "--" }}  ·  " +
                    "${live.aperture.ifBlank { "--" }}  ·  ISO ${live.iso.ifBlank { "--" }}",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )

            Text("曝光模式", style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(5 to "P", 3 to "A", 4 to "S", 1 to "M", 2 to "AUTO").forEach { (raw, label) ->
                    FilterChip(
                        selected = live.modeRaw == raw,
                        onClick = { vm.setExposureMode(raw) },
                        label = { Text(label) },
                    )
                }
            }

            ParamRow("光圈", live.aperture.ifBlank { "--" }, onMinus = { vm.stepAperture(-1) }, onPlus = { vm.stepAperture(1) })
            ParamRow("ISO", live.iso.ifBlank { "--" }, onMinus = { vm.stepIso(-1) }, onPlus = { vm.stepIso(1) })
            ParamRow("曝光补偿", live.expComp.ifBlank { "--" }, onMinus = { vm.stepEv(-1) }, onPlus = { vm.stepEv(1) })

            Text("白平衡", style = MaterialTheme.typography.titleMedium)
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                listOf(
                    2 to "自动", 4 to "晴天", 0x8010 to "阴天", 6 to "白炽灯",
                    5 to "荧光灯", 7 to "闪光", 0x8011 to "阴影",
                ).forEach { (raw, label) ->
                    FilterChip(
                        selected = live.wbRaw == raw,
                        onClick = { vm.setWhiteBalance(raw) },
                        label = { Text(label) },
                    )
                }
            }
            Text(
                "快门 ${live.shutter.ifBlank { "--" }}（多数 Z 机身远程只读，用机身拨盘）",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
            Text(
                "如果模式/ISO 改不动：把相机 ISO 拨盘转到 C，模式/快门拨盘转到可命令控制的位置；部分参数 Zf 远程只读。",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
            OutlinedButton(
                onClick = { vm.trySinglePointAf() },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("尝试切单点 AF") }
            Text(
                "点屏对焦要求：镜头 AF 开关在 AF，相机 AF 模式 AF-S/AF-C，AF 区域为单点/宽区域。",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )

            TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text("完成") }
            Spacer(Modifier.height(20.dp))
        }
    }
}

@Composable
private fun ParamRow(label: String, value: String, onMinus: () -> Unit, onPlus: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        OutlinedButton(onClick = onMinus, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp), modifier = Modifier.size(40.dp)) {
            Text("−")
        }
        Text(
            value,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(horizontal = 14.dp),
        )
        OutlinedButton(onClick = onPlus, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp), modifier = Modifier.size(40.dp)) {
            Text("+")
        }
    }
}

@Composable
private fun InfoChip(text: String) {
    Surface(
        shape = RoundedCornerShape(5.dp),
        color = Color.Black.copy(alpha = 0.55f),
    ) {
        Text(
            text,
            color = Color(0xFFFDE804),
            fontSize = 10.sp,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
        )
    }
}

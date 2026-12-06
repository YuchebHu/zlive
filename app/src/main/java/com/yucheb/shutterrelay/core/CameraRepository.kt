package com.yucheb.shutterrelay.core

import android.app.Application
import android.net.Network
import android.net.wifi.WifiManager
import android.os.PowerManager
import android.os.SystemClock
import com.yucheb.shutterrelay.core.Diag
import com.yucheb.shutterrelay.core.data.SettingsStore
import com.yucheb.shutterrelay.core.data.HistoryStore
import com.yucheb.shutterrelay.core.model.AppSettings
import com.yucheb.shutterrelay.core.model.ConnectionState
import com.yucheb.shutterrelay.core.model.LiveViewState
import com.yucheb.shutterrelay.core.model.MediaItem
import com.yucheb.shutterrelay.core.model.MediaKind
import com.yucheb.shutterrelay.core.model.Source
import com.yucheb.shutterrelay.core.model.StorageSlot
import com.yucheb.shutterrelay.core.model.TransferStatus
import com.yucheb.shutterrelay.core.model.TransferTask
import com.yucheb.shutterrelay.core.mtp.UsbMtpClient
import com.yucheb.shutterrelay.core.mtp.UsbObject
import com.yucheb.shutterrelay.core.net.CameraNetwork
import com.yucheb.shutterrelay.core.ptp.NikonProp
import com.yucheb.shutterrelay.core.ptp.PtpEvent
import com.yucheb.shutterrelay.core.ptp.PtpEventCode
import com.yucheb.shutterrelay.core.ptp.PtpFormat
import com.yucheb.shutterrelay.core.ptp.PtpDataType
import com.yucheb.shutterrelay.core.ptp.PtpIpClient
import com.yucheb.shutterrelay.core.ptp.PtpObjectInfo
import com.yucheb.shutterrelay.core.transfer.MediaSaver
import com.yucheb.shutterrelay.service.TransferService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

class CameraRepository private constructor(private val app: Application) {

    companion object {
        private const val EVENT_OBJECT_ADDED_SDRAM = 0xC101

        private val APERTURE_VALUES = intArrayOf(
            140, 180, 200, 280, 350, 400, 450, 500, 560, 630, 710, 800,
            900, 1000, 1100, 1300, 1400, 1600, 1800, 2000, 2200,
        )
        private val ISO_VALUES = longArrayOf(
            100, 125, 160, 200, 250, 320, 400, 500, 640, 800, 1000, 1250,
            1600, 2000, 2500, 3200, 4000, 5000, 6400, 8000, 10000, 12800,
            16000, 20000, 25600, 32000, 40000, 51200,
        )
        private val WB_VALUES = intArrayOf(2, 4, 0x8010, 6, 5, 7, 0x8011)

        @Volatile private var instance: CameraRepository? = null
        fun get(context: android.content.Context): CameraRepository =
            instance ?: synchronized(this) {
                instance ?: CameraRepository(context.applicationContext as Application).also { instance = it }
            }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val ptp = PtpIpClient()
    private val usb = UsbMtpClient(app)
    private val net = CameraNetwork(app)
    private val store = SettingsStore(app)
    private val history = HistoryStore(app)
    private val previewCache = android.util.LruCache<String, ByteArray>(16)

    private val _connection = MutableStateFlow<ConnectionState>(ConnectionState.Disconnected)
    val connection: StateFlow<ConnectionState> = _connection.asStateFlow()

    private val _items = MutableStateFlow<List<MediaItem>>(emptyList())
    val items: StateFlow<List<MediaItem>> = _items.asStateFlow()

    private val _transfers = MutableStateFlow<List<TransferTask>>(emptyList())
    val transfers: StateFlow<List<TransferTask>> = _transfers.asStateFlow()

    private val _live = MutableStateFlow(LiveViewState())
    val live: StateFlow<LiveViewState> = _live.asStateFlow()

    private val _loading = MutableStateFlow(false)
    val loading: StateFlow<Boolean> = _loading.asStateFlow()

    private val _slots = MutableStateFlow<List<StorageSlot>>(emptyList())
    val slots: StateFlow<List<StorageSlot>> = _slots.asStateFlow()

    private val _settings = MutableStateFlow(store.load())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    @Volatile private var source: Source? = null
    @Volatile private var currentHost: String? = null
    private var wifiNetwork: Network? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var wakeLock: PowerManager.WakeLock? = null

    private var heartbeatJob: Job? = null
    private var eventJob: Job? = null
    private var refreshJob: Job? = null
    private val refreshMutex = Mutex()
    @Volatile private var refreshToken = 0
    @Volatile private var reconnecting = false
    @Volatile private var liveViewPaused = false
    private var workerJob: Job? = null
    private var liveJob: Job? = null

    private val knownHandles = mutableSetOf<Int>()
    private val thumbRequests = mutableSetOf<String>()
    private val canceled = mutableSetOf<String>()

    val isWifiAvailable: Boolean get() = net.wifiNetwork() != null
    val currentSource: Source? get() = source
    val isUsbOpen: Boolean get() = usb.isOpen

    fun wifiSummary(): String = listOfNotNull(
        net.currentSsid()?.let { "Wi-Fi: $it" },
        net.currentIp()?.let { "IP: $it" },
    ).joinToString("  ·  ")

    // ---------------------------------------------------------------- connection

    fun connectWifi(host: String? = null) {
        scope.launch {
            disconnectInternal(clearState = false)
            _connection.value = ConnectionState.Connecting("检查 Wi-Fi…")
            val network = net.wifiNetwork()
            if (network == null) {
                _connection.value = ConnectionState.Error("请先在系统设置里连接相机的 Wi-Fi 热点")
                return@launch
            }
            wifiNetwork = network
            net.bindProcess(network)
            acquireLocks()
            val preferred = host?.takeIf { it.isNotBlank() }
                ?: _settings.value.lastHost.takeIf { it.isNotBlank() }
                ?: "192.168.1.1"

            val candidates = LinkedHashSet<String>()
            candidates += preferred
            var lastError: Throwable? = null
            var discovered = false
            var index = 0
            while (index < candidates.size) {
                val target = candidates.elementAt(index)
                _connection.value = ConnectionState.Connecting("连接 $target:15740…")
                Diag.log("CONNECT", "target=$target")
                try {
                    withContext(Dispatchers.IO) {
                        ptp.connect(target, 15740, network, store.guid(), "Android Device")
                    }
                    ptp.onDisconnected = { t ->
                        scope.launch { onConnectionLost(t) }
                    }
                    val info = ptp.deviceInfo ?: ptp.fetchDeviceInfo()
                    source = Source.WIFI
                    currentHost = target
                    Diag.log("CONNECT", "ok model=${info.model} serial=${info.serialNumber}")
                    _connection.value = ConnectionState.Connected(
                        Source.WIFI,
                        info.model.ifBlank { "Nikon Z" },
                        listOf(info.serialNumber, target).filter { it.isNotBlank() }.joinToString(" · "),
                    )
                    updateSettings { it.copy(lastHost = target) }
                    startHeartbeat()
                    refreshNow()
                    return@launch
                } catch (t: Throwable) {
                    lastError = t
                    Diag.log("CONNECT", "failed ${t.message}")
                    runCatching { ptp.close() }
                }
                index++
                if (!discovered && index >= candidates.size) {
                    discovered = true
                    _connection.value = ConnectionState.Connecting("自动查找相机…")
                    val found = net.discoverHost(network)
                    if (found != null && found !in candidates) candidates += found
                }
            }
            _connection.value = ConnectionState.Error("连接失败：${lastError?.message ?: "未找到相机"}")
            net.bindProcess(null)
            releaseLocks()
        }
    }

    fun connectSta(host: String? = null) {
        scope.launch {
            disconnectInternal(clearState = false)
            _connection.value = ConnectionState.Connecting("STA 模式：查找相机…")
            acquireLocks()
            net.bindProcess(null)
            val target = host?.takeIf { it.isNotBlank() } ?: net.discoverHotspotHost()
            if (target == null) {
                _connection.value = ConnectionState.Error(
                    "未找到 STA 相机。请确认相机已加入手机热点，并在相机网络信息里查看 IP 后手填。",
                )
                releaseLocks()
                return@launch
            }
            currentHost = target
            _connection.value = ConnectionState.Connecting("连接 $target:15740…")
            Diag.log("CONNECT", "STA target=$target")
            try {
                withContext(Dispatchers.IO) {
                    ptp.connect(target, 15740, null, store.guid(), "Android Device")
                }
                ptp.onDisconnected = { t -> scope.launch { onConnectionLost(t) } }
                val info = ptp.deviceInfo ?: ptp.fetchDeviceInfo()
                source = Source.WIFI
                _connection.value = ConnectionState.Connected(
                    Source.WIFI,
                    info.model.ifBlank { "Nikon Z" },
                    "STA · ${info.serialNumber} · $target",
                )
                updateSettings { it.copy(lastHost = target) }
                startHeartbeat()
                refreshNow()
            } catch (t: Throwable) {
                Diag.log("CONNECT", "STA failed ${t.message}")
                _connection.value = ConnectionState.Error("STA 连接失败：${t.message ?: "未知错误"}")
                releaseLocks()
            }
        }
    }

    fun connectUsb() {
        scope.launch {
            disconnectInternal(clearState = false)
            _connection.value = ConnectionState.Connecting("等待 USB 授权…")
            try {
                val info = usb.open()
                if (info == null) {
                    _connection.value = ConnectionState.Error(
                        "未发现相机。请插好 USB-C 数据线，并在小米设置 → 更多连接方式 → OTG 中打开 OTG。",
                    )
                    return@launch
                }
                source = Source.USB
                _connection.value = ConnectionState.Connected(
                    Source.USB,
                    info.model.ifBlank { "Nikon Z" },
                    listOf("USB", info.serial).filter { it.isNotBlank() }.joinToString(" · "),
                )
                refreshNow()
            } catch (t: Throwable) {
                _connection.value = ConnectionState.Error("USB 连接失败：${t.message ?: "未知错误"}")
            }
        }
    }

    fun disconnect() {
        scope.launch {
            disconnectInternal(clearState = true)
            _connection.value = ConnectionState.Disconnected
        }
    }

    private suspend fun disconnectInternal(clearState: Boolean) {
        heartbeatJob?.cancel(); heartbeatJob = null
        eventJob?.cancel(); eventJob = null
        refreshJob?.cancel(); refreshJob = null
        liveJob?.cancel(); liveJob = null
        workerJob?.cancel(); workerJob = null
        runCatching { ptp.close() }
        runCatching { usb.close() }
        net.bindProcess(null)
        releaseLocks()
        source = null
        currentHost = null
        wifiNetwork = null
        knownHandles.clear()
        thumbRequests.clear()
        if (clearState) {
            _items.value = emptyList()
            _live.value = LiveViewState()
            _transfers.update { list ->
                list.map { if (it.status == TransferStatus.RUNNING || it.status == TransferStatus.QUEUED) it.copy(status = TransferStatus.CANCELED) else it }
            }
        }
    }

    private suspend fun onConnectionLost(t: Throwable) {
        if (reconnecting) return
        if (source != Source.WIFI) {
            _connection.value = ConnectionState.Error("连接断开：${t.message ?: ""}")
            return
        }
        reconnecting = true
        try {
            _connection.value = ConnectionState.Connecting("连接断开，正在自动重连…")
            val host = currentHost
            repeat(6) { attempt ->
                delay(1000L * (attempt + 1))
                if (_connection.value is ConnectionState.Connected) return
                val network = net.wifiNetwork()
                if (network == null && host == null) {
                    Diag.log("RECONNECT", "camera network is gone")
                    _connection.value = ConnectionState.Error("相机网络已断开，请重新连接相机热点或手机热点")
                    net.bindProcess(null)
                    releaseLocks()
                    return
                }
                if (network != null) {
                    wifiNetwork = network
                    net.bindProcess(network)
                } else {
                    wifiNetwork = null
                    net.bindProcess(null)
                }
                try {
                    val target = host ?: net.discoverHost(network!!) ?: "192.168.1.1"
                    Diag.log("RECONNECT", "attempt=${attempt + 1} target=$target")
                    ptp.connect(target, 15740, network, store.guid(), "Android Device")
                    val info = ptp.deviceInfo ?: ptp.fetchDeviceInfo()
                    currentHost = target
                    _connection.value = ConnectionState.Connected(
                        Source.WIFI,
                        info.model.ifBlank { "Nikon Z" },
                        listOf(info.serialNumber, target).filter { it.isNotBlank() }.joinToString(" · "),
                    )
                    startHeartbeat()
                    return
                } catch (e: Throwable) {
                    Diag.log("RECONNECT", "failed ${e.message}")
                    _connection.value = ConnectionState.Connecting("重连中…（${attempt + 1}/6）")
                }
            }
            _connection.value = ConnectionState.Error("自动重连失败，请检查相机 Wi-Fi 是否还开着")
        } finally {
            reconnecting = false
        }
    }

    // ---------------------------------------------------------------- gallery

    fun refresh() {
        refreshFilter(null)
    }

    fun refreshFilter(kind: MediaKind?) {
        refreshJob?.cancel()
        refreshJob = scope.launch { refreshNow(kind) }
    }

    private suspend fun refreshNow(kind: MediaKind? = null) {
        val src = source ?: return
        val token = ++refreshToken
        refreshMutex.withLock {
            if (token != refreshToken) return
            _loading.value = true
            _items.value = emptyList()
            knownHandles.clear()
            try {
                when (src) {
                    Source.WIFI -> loadWifiGallery(token, kind)
                    Source.USB -> loadUsbGallery(token, kind)
                }
                if (token == refreshToken) Diag.log("GALLERY", "filter=${kind ?: "ALL"} loaded=${_items.value.size}")
            } catch (t: Throwable) {
                Diag.log("GALLERY", "error=${t.message}")
                _messages.emit("读取相册失败：${t.message ?: "未知错误"}")
            } finally {
                if (token == refreshToken) _loading.value = false
            }
        }
    }

    private suspend fun loadWifiGallery(token: Int, kind: MediaKind?) {
        val limit = _settings.value.galleryLimit
        val storageIds = ptp.getStorageIds()
        if (token != refreshToken) return
        val handles = ArrayList<Int>()
        val slotList = ArrayList<StorageSlot>()
        for ((index, storage) in storageIds.withIndex()) {
            val h = if (kind == null) {
                ptp.getObjectHandles(storage)
            } else {
                formatCodes(kind)
                    .flatMap { ptp.getObjectHandles(storage, it) }
                    .distinct()
                    .ifEmpty { ptp.getObjectHandles(storage) }
            }
            Diag.log("GALLERY", "storage=$storage filter=${kind ?: "ALL"} handles=${h.size}")
            slotList += StorageSlot(storage, "卡槽 ${index + 1}", h.size)
            handles += h
            if (token != refreshToken) return
        }
        _slots.value = slotList
        Diag.log("GALLERY", "storages=${storageIds.size} handles=${handles.size}")
        val ordered = handles.distinct().sortedDescending()
        var loaded = 0
        var dirs = 0
        var infoFailed = 0
        var batch = ArrayList<MediaItem>(12)
        for (handle in ordered) {
            if (loaded >= limit) break
            if (token != refreshToken) return
            val info = runCatching { ptp.getObjectInfo(handle) }.getOrElse { e ->
                if (infoFailed < 3) Diag.log("GALLERY", "info failed handle=$handle: ${e.message}")
                infoFailed++
                null
            } ?: continue
            if (info.isDirectory) {
                dirs++
                continue
            }
            val item = info.toMediaItem(Source.WIFI, handle).withHistory()
            if (kind != null && item.kind != kind) continue
            if (loaded < 3) {
                Diag.log("GALLERY", "sample name=${info.fileName} fmt=0x${info.format.toString(16)} size=${info.size}")
            }
            knownHandles += handle
            batch += item
            loaded++
            if (batch.size >= 12) {
                if (token == refreshToken) _items.update { it + batch }
                batch = ArrayList(12)
            }
        }
        if (token != refreshToken) return
        if (batch.isNotEmpty()) _items.update { it + batch }
        Diag.log("GALLERY", "dirs=$dirs infoFailed=$infoFailed loaded=$loaded")

        // First screen gets thumbnails immediately; the rest are loaded on demand.
        var thumbOk = 0
        var thumbFail = 0
        for (item in _items.value.take(60)) {
            if (token != refreshToken) return
            if (loadThumbNow(item)) thumbOk++ else thumbFail++
        }
        Diag.log("THUMB", "ok=$thumbOk fail=$thumbFail")
    }

    private suspend fun loadUsbGallery(token: Int, kind: MediaKind?) {
        val list = usb.listObjects(_settings.value.galleryLimit)
            .filter { kind == null || it.toMediaItem().kind == kind }
        if (token != refreshToken) return
        Diag.log("GALLERY", "usb filter=${kind ?: "ALL"} objects=${list.size}")
        _slots.value = list.groupBy { it.storageId }.entries
            .sortedBy { it.key }
            .mapIndexed { index, entry -> StorageSlot(entry.key, "卡槽 ${index + 1}", entry.value.size) }
        _items.value = list.map { it.toMediaItem().withHistory() }
        var thumbOk = 0
        var thumbFail = 0
        for (item in _items.value.take(60)) {
            if (token != refreshToken) return
            if (loadThumbNow(item)) thumbOk++ else thumbFail++
        }
        Diag.log("THUMB", "usb ok=$thumbOk fail=$thumbFail")
    }

    private suspend fun loadThumbNow(item: MediaItem): Boolean {
        val bytes = when (item.source) {
            Source.WIFI -> {
                val small = runCatching { ptp.getThumb(item.handle) }.getOrNull()
                val large = runCatching { ptp.getLargeThumb(item.handle) }.getOrNull()
                when {
                    small.looksLikeJpeg() -> small
                    large.looksLikeJpeg() -> large
                    item.kind == MediaKind.RAW || item.kind == MediaKind.PHOTO ->
                        fetchEmbeddedJpeg(item) ?: large ?: small
                    else -> large ?: small
                }
            }
            Source.USB -> withContext(Dispatchers.IO) { usb.readThumb(item.handle) }
        } ?: return false
        _items.update { list -> list.map { if (it.id == item.id) it.copy(thumb = bytes) else it } }
        return true
    }

    /** NEF files often have no PTP thumbnail; the embedded JPEG lives near the file head. */
    private suspend fun fetchEmbeddedJpeg(item: MediaItem): ByteArray? = withContext(Dispatchers.IO) {
        val out = java.io.ByteArrayOutputStream()
        runCatching {
            ptp.getPartialObject(item.handle, 0, 2 * 1024 * 1024) { out.write(it) }
        }
        extractJpeg(out.toByteArray())
    }

    private fun extractJpeg(data: ByteArray): ByteArray? {
        var start = -1
        for (i in 0 until data.size - 2) {
            if (data[i] == 0xFF.toByte() && data[i + 1] == 0xD8.toByte() && data[i + 2] == 0xFF.toByte()) {
                start = i
                break
            }
        }
        if (start < 0) return null
        var end = -1
        for (i in data.size - 2 downTo start) {
            if (data[i] == 0xFF.toByte() && data[i + 1] == 0xD9.toByte()) {
                end = i + 2
                break
            }
        }
        return if (end > start) data.copyOfRange(start, end) else null
    }

    private fun ByteArray?.looksLikeJpeg(): Boolean =
        this != null && size > 3 && this[0] == 0xFF.toByte() && this[1] == 0xD8.toByte()

    fun requestThumb(item: MediaItem) {
        if (item.thumb != null || item.kind == MediaKind.VIDEO) return
        if (!thumbRequests.add(item.id)) return
        scope.launch {
            try {
                loadThumbNow(item)
            } finally {
                thumbRequests.remove(item.id)
            }
        }
    }

    /** Large preview for the full-screen viewer; falls back to the embedded JPEG / small thumbnail. */
    suspend fun loadPreview(item: MediaItem): ByteArray? {
        previewCache.get(item.id)?.let { return it }
        val bytes = withContext(Dispatchers.IO) {
            when (item.source) {
                Source.WIFI -> {
                    val large = runCatching { ptp.getLargeThumb(item.handle) }.getOrNull()
                    val small = runCatching { ptp.getThumb(item.handle) }.getOrNull()
                    when {
                        large.looksLikeJpeg() -> large
                        small.looksLikeJpeg() -> small
                        else -> fetchEmbeddedJpeg(item) ?: large ?: small
                    }
                }
                Source.USB -> usb.readThumb(item.handle)
            }
        } ?: return null
        previewCache.put(item.id, bytes)
        return bytes
    }

    fun clearHistory() {
        history.clear()
        _items.update { list -> list.map { it.copy(downloaded = false) } }
        _messages.tryEmit("已清空下载历史")
    }

    private fun formatCodes(kind: MediaKind): List<Int> = when (kind) {
        MediaKind.PHOTO -> listOf(PtpFormat.JPEG, PtpFormat.HEIF)
        MediaKind.RAW -> listOf(PtpFormat.NEF, PtpFormat.NRW, 0xB103)
        MediaKind.VIDEO -> listOf(PtpFormat.MOV, PtpFormat.MP4)
        MediaKind.OTHER -> listOf(0)
    }

    private fun MediaItem.withHistory(): MediaItem = copy(downloaded = history.contains(this))

    private suspend fun deleteItems(items: List<MediaItem>) {
        val ids = items.map { it.id }.toSet()
        for (item in items) {
            val ok = when (item.source) {
                Source.WIFI -> runCatching { ptp.deleteObject(item.handle) }.getOrDefault(false)
                Source.USB -> withContext(Dispatchers.IO) { usb.deleteObject(item.handle) }
            }
            if (!ok) _messages.emit("删除失败：${item.name}")
        }
        _items.update { list -> list.filterNot { it.id in ids } }
    }

    fun delete(items: List<MediaItem>) {
        scope.launch { deleteItems(items) }
    }

    // ---------------------------------------------------------------- transfers

    fun enqueue(items: List<MediaItem>) {
        val skipped = items.count { it.downloaded && !_settings.value.allowRedownload }
        val candidates = items.filter { !it.downloaded || _settings.value.allowRedownload }
        if (skipped > 0) {
            scope.launch { _messages.emit("已跳过 $skipped 个已下载文件") }
        }
        val tasks = candidates
            .filter { it.kind != MediaKind.OTHER }
            .distinctBy { it.id }
            .map { TransferTask(id = it.id, item = it) }
        if (tasks.isEmpty()) return
        canceled.removeAll(tasks.map { it.id }.toSet())
        Diag.log("TRANSFER", "enqueue ${tasks.joinToString { it.item.name }}")
        _transfers.update { current ->
            val updated = current.distinctBy { it.id }.toMutableList()
            for (task in tasks) {
                val index = updated.indexOfFirst { it.id == task.id }
                when {
                    index < 0 -> updated += task
                    updated[index].status == TransferStatus.DONE ||
                        updated[index].status == TransferStatus.FAILED ||
                        updated[index].status == TransferStatus.CANCELED -> updated[index] = task
                    // QUEUED / RUNNING: keep the existing task, do not duplicate.
                }
            }
            updated
        }
        startWorker()
    }

    private fun startWorker() {
        if (workerJob?.isActive == true) return
        workerJob = scope.launch {
            runCatching { TransferService.start(app, "准备传输…") }
            TransferService.awaitForeground()
            try {
                while (isActive) {
                    val task = _transfers.value.firstOrNull { it.status == TransferStatus.QUEUED } ?: break
                    updateTask(task.id) { it.copy(status = TransferStatus.RUNNING, error = null, speed = 0.0) }
                    try {
                        transferOne(task)
                    } catch (c: CancellationException) {
                        updateTask(task.id) { it.copy(status = TransferStatus.CANCELED, speed = 0.0) }
                    } catch (t: Throwable) {
                        Diag.log("TRANSFER", "failed ${task.item.name}: ${t.message}")
                        if (t.message?.contains("0x2009") == true) {
                            _messages.tryEmit("相册句柄已变化，已刷新列表，请重试")
                            refreshFilter(null)
                        }
                        updateTask(task.id) { it.copy(status = TransferStatus.FAILED, error = t.message ?: "传输失败", speed = 0.0) }
                    }
                }
            } finally {
                // Give startForegroundService/onCreate time to settle, and don't stop
                // the service if a new task arrived while we were finishing.
                delay(800)
                if (_transfers.value.none { it.status == TransferStatus.QUEUED || it.status == TransferStatus.RUNNING }) {
                    TransferService.stop(app)
                }
            }
        }
    }

    private suspend fun transferOne(task: TransferTask) {
        val item = task.item
        val dir = File(app.cacheDir, "transfer").apply { mkdirs() }
        val temp = File(dir, "${item.id.replace(':', '_')}_${item.size}.part")
        var offset = if (temp.exists()) temp.length().coerceAtMost(max(item.size, 0)) else 0L
        Diag.log("TRANSFER", "start ${item.name} size=${item.size} offset=$offset source=${item.source}")

        if (item.size > 0 && offset >= item.size) {
            finish(task, temp)
            return
        }

        // Some cameras (including Z f) refuse partial reads over MTP; use Android's importer.
        if (item.source == Source.USB && offset == 0L) {
            val probe = ByteArray(1)
            val n = withContext(Dispatchers.IO) { usb.readPartial(item.handle, 0, 1, probe) }
            if (n <= 0) {
                val ok = withContext(Dispatchers.IO) { usb.importFile(item.handle, temp) }
                if (!ok) throw IOException("USB 读取失败，请重插数据线")
                finish(task, temp)
                return
            }
        }

        RandomAccessFile(temp, "rw").use { raf ->
            raf.seek(offset)
            var lastUpdate = 0L
            var lastBytes = offset
            while (offset < item.size) {
                if (item.id in canceled) throw CancellationException("已取消")
                val remaining = item.size - offset
                val chunk = min(_settings.value.chunkMb.toLong() * 1024 * 1024, remaining)
                    .toInt().coerceAtLeast(1)
                val received = when (item.source) {
                    Source.WIFI -> transferWifiChunk(item, raf, offset, chunk)
                    Source.USB -> transferUsbChunk(item, raf, offset, chunk)
                }
                if (received <= 0L) throw IOException("相机没有返回数据")
                offset += received

                val now = SystemClock.elapsedRealtime()
                if (now - lastUpdate > 400) {
                    val dt = (now - lastUpdate) / 1000.0
                    val speed = if (dt > 0) (offset - lastBytes) / dt else 0.0
                    lastUpdate = now
                    lastBytes = offset
                    updateTask(task.id) { it.copy(bytes = offset, total = item.size, speed = speed) }
                    val pct = if (item.size > 0) (offset * 100 / item.size).toInt() else 0
                    TransferService.update(app, "${item.name}  $pct%", pct, 100)
                }
            }
        }
        finish(task, temp)
    }

    private fun transferWifiChunk(item: MediaItem, raf: RandomAccessFile, offset: Long, chunk: Int): Long {
        val got = ptp.getPartialObject(item.handle, offset, chunk) { data -> raf.write(data) }
        if (got > 0L) return got
        // Firmware without partial support: one streaming pass.
        raf.setLength(0)
        raf.seek(0)
        return ptp.getObject(item.handle) { data -> raf.write(data) }
    }

    private fun transferUsbChunk(item: MediaItem, raf: RandomAccessFile, offset: Long, chunk: Int): Long {
        val buffer = ByteArray(min(chunk, 1 shl 20))
        val n = usb.readPartial(item.handle, offset, buffer.size, buffer)
        if (n <= 0) return 0
        raf.write(buffer, 0, n)
        return n.toLong()
    }

    private suspend fun finish(task: TransferTask, temp: File) {
        val total = if (task.item.size > 0) task.item.size else temp.length()
        try {
            val uri = withContext(Dispatchers.IO) { MediaSaver.save(app, temp, task.item) }
            if (uri == null) {
                Diag.log("SAVE", "failed ${task.item.name}")
                updateTask(task.id) { it.copy(status = TransferStatus.FAILED, error = "保存到系统相册失败") }
                return
            }
            Diag.log("SAVE", "ok ${task.item.name} -> $uri")
            Diag.log("TRANSFER", "done ${task.item.name} bytes=$total")
            history.mark(task.item)
            updateTask(task.id) {
                it.copy(status = TransferStatus.DONE, bytes = total, total = total, speed = 0.0, savedUri = uri.toString())
            }
            _items.update { list -> list.map { if (it.id == task.item.id) it.copy(downloaded = true) else it } }
        } finally {
            temp.delete()
        }
    }

    fun cancelTransfer(id: String) {
        canceled += id
        updateTask(id) { it.copy(status = TransferStatus.CANCELED, speed = 0.0) }
    }

    fun cancelAll() {
        val active = _transfers.value
            .filter { it.status == TransferStatus.QUEUED || it.status == TransferStatus.RUNNING }
            .map { it.id }
            .toSet()
        if (active.isEmpty()) return
        canceled += active
        _transfers.update { list ->
            list.map { if (it.id in active) it.copy(status = TransferStatus.CANCELED, speed = 0.0) else it }
        }
        scope.launch { _messages.emit("已停止 ${active.size} 个任务") }
    }

    fun retryTransfer(id: String) {
        val task = _transfers.value.firstOrNull { it.id == id } ?: return
        val current = _items.value.firstOrNull {
            it.name == task.item.name && it.size == task.item.size
        } ?: task.item
        canceled -= id
        // Drop a possibly full/corrupt .part from a stale object handle.
        runCatching {
            File(app.cacheDir, "transfer").listFiles()
                ?.filter { it.name.startsWith(id.replace(':', '_')) }
                ?.forEach { it.delete() }
        }
        updateTask(id) {
            it.copy(item = current, status = TransferStatus.QUEUED, error = null, bytes = 0, speed = 0.0)
        }
        startWorker()
    }

    fun clearFinished() {
        _transfers.update { list -> list.filter { it.status == TransferStatus.QUEUED || it.status == TransferStatus.RUNNING } }
    }

    private fun updateTask(id: String, block: (TransferTask) -> TransferTask) {
        _transfers.update { list -> list.map { if (it.id == id) block(it) else it } }
    }

    // ---------------------------------------------------------------- live view

    fun startLiveView(movieMode: Boolean = false) {
        if (source != Source.WIFI) {
            _live.value = _live.value.copy(error = "遥控取景需要 Wi-Fi 连接")
            return
        }
        if (_transfers.value.any { it.status == TransferStatus.RUNNING || it.status == TransferStatus.QUEUED }) {
            _live.value = _live.value.copy(active = false, error = "传输进行中：先停止传输再进入遥控")
            return
        }
        if (liveJob?.isActive == true) return
        liveJob = scope.launch {
            try {
                _live.value = _live.value.copy(
                    active = true,
                    error = null,
                    movieMode = movieMode,
                    recording = false,
                )
                ptp.changeApplicationMode(true)
                ptp.changeCameraMode(true)
                ptp.setLiveViewSelector(if (movieMode) 1 else 0)
                ptp.setLiveViewQuality(3, 0)
                ptp.startLiveView()
                logPropDescriptors()
                var ready = false
                repeat(20) {
                    if (!ready) {
                        ready = runCatching { ptp.deviceReady() }.getOrDefault(false)
                        if (!ready) delay(100)
                    }
                }
                ptp.readTimeoutMs = 8_000
                ptp.setReadTimeout(8_000)
                var frames = 0
                var lastFramesAt = SystemClock.elapsedRealtime()
                var lastPropsAt = 0L
                while (isActive) {
                    if (!liveViewPaused) {
                        val jpeg = runCatching { ptp.getLiveViewFrame() }.getOrNull()
                        if (jpeg != null) {
                            frames++
                            val now = SystemClock.elapsedRealtime()
                            val fps = if (now > lastFramesAt) frames * 1000.0 / (now - lastFramesAt) else 0.0
                            if (now - lastFramesAt > 1000) {
                                frames = 0
                                lastFramesAt = now
                            }
                            _live.update { it.copy(frame = jpeg, fps = fps, error = null) }
                        }
                    }
                    val now = SystemClock.elapsedRealtime()
                    if (now - lastPropsAt > 2000 && !liveViewPaused) {
                        lastPropsAt = now
                        readProps()
                    }
                    delay(33)
                }
            } catch (t: Throwable) {
                _live.update { it.copy(active = false, error = t.message ?: "取景失败") }
            } finally {
                ptp.readTimeoutMs = 30_000
                ptp.setReadTimeout(30_000)
                runCatching { ptp.endLiveView() }
                runCatching { ptp.changeCameraMode(false) }
                runCatching { ptp.changeApplicationMode(false) }
            }
        }
    }

    fun setLiveViewMode(movieMode: Boolean) {
        if (_live.value.movieMode == movieMode && liveJob?.isActive == true) return
        scope.launch {
            liveJob?.cancelAndJoin()
            liveJob = null
            delay(150)
            _live.value = _live.value.copy(movieMode = movieMode, recording = false, frame = null)
            startLiveView(movieMode)
        }
    }

    fun stopLiveView() {
        liveJob?.cancel()
        liveJob = null
        _live.value = _live.value.copy(active = false, frame = null, recording = false)
    }

    fun capture() {
        scope.launch {
            liveViewPaused = true
            try {
                ptp.initiateCapture(afFirst = true, media = 0)
            } catch (t: Throwable) {
                _messages.emit("快门失败：${t.message}")
            } finally {
                liveViewPaused = false
            }
        }
    }

    fun toggleMovie() {
        scope.launch {
            liveViewPaused = true
            try {
                val wasRecording = _live.value.recording
                val ok = runCatching {
                    if (wasRecording) ptp.endMovie() else ptp.startMovie()
                }.getOrDefault(false)
                if (ok) {
                    _live.update { it.copy(recording = !wasRecording) }
                    _messages.emit(if (wasRecording) "录像已停止" else "开始录像")
                } else {
                    _messages.emit(if (wasRecording) "停止录像失败" else "开始录像失败：确认相机在视频模式")
                }
            } finally {
                liveViewPaused = false
            }
        }
    }

    fun af() {
        scope.launch {
            liveViewPaused = true
            try {
                val ok = runCatching { ptp.afDrive() }.getOrDefault(false)
                Diag.log("FOCUS", "af -> $ok")
                if (!ok) _messages.emit("AF 失败")
            } finally {
                liveViewPaused = false
            }
        }
    }

    /** Tries to switch the live-view AF area mode to a single point (Nikon 0xD05D). */
    fun trySinglePointAf() {
        scope.launch {
            liveViewPaused = true
            try {
                val desc = runCatching { ptp.getDevicePropDesc(NikonProp.AF_AREA_MODE) }.getOrNull()
                val type = desc?.dataType?.takeIf { it != 0 } ?: PtpDataType.UINT16
                val candidates = desc?.values?.takeIf { it.isNotEmpty() } ?: listOf(0, 1, 2, 3, 4, 5)
                var accepted: Int? = null
                for (value in candidates) {
                    val response = runCatching {
                        ptp.setDevicePropDetailed(NikonProp.AF_AREA_MODE, type, value)
                    }.getOrNull()
                    Diag.log(
                        "AF",
                        "area mode $value type=0x${type.toString(16)} resp=" +
                            (response?.code?.let { "0x${it.toString(16)}" } ?: "exception"),
                    )
                    if (response?.ok == true) {
                        accepted = value
                        break
                    }
                }
                if (accepted != null) {
                    _messages.emit("AF 区域已切到 $accepted，点画面测试对焦")
                } else {
                    _messages.emit("无法切换 AF 区域：相机当前模式不允许")
                }
            } finally {
                liveViewPaused = false
            }
        }
    }

    fun tapFocus(xRatio: Float, yRatio: Float) {
        scope.launch {
            val x = (xRatio.coerceIn(0f, 1f) * 1023).roundToInt().coerceIn(5, 1018)
            val y = (yRatio.coerceIn(0f, 1f) * 767).roundToInt().coerceIn(5, 762)
            liveViewPaused = true
            try {
                var moved = runCatching { ptp.changeAfArea(x, y) }.getOrDefault(false)
                if (!moved) {
                    delay(150)
                    moved = runCatching { ptp.changeAfArea(x, y) }.getOrDefault(false)
                }
                Diag.log("FOCUS", "area $x,$y -> $moved")
                if (moved) {
                    delay(120)
                    val focused = runCatching { ptp.afDrive() }.getOrDefault(false)
                    Diag.log("FOCUS", "af -> $focused")
                    if (!focused) _messages.emit("对焦失败：检查相机 AF 模式")
                } else {
                    _messages.emit("移动对焦点失败：把相机 AF 区域模式设为单点/宽区域再试")
                }
            } finally {
                liveViewPaused = false
            }
        }
    }

    private fun setProp(prop: Int, fallbackType: Int, value: Any, label: String) {
        scope.launch {
            liveViewPaused = true
            try {
                val supported = setOf(
                    PtpDataType.INT8, PtpDataType.UINT8,
                    PtpDataType.INT16, PtpDataType.UINT16,
                    PtpDataType.INT32, PtpDataType.UINT32,
                    PtpDataType.INT64, PtpDataType.UINT64,
                )
                val descriptorType = runCatching { ptp.propType(prop) }.getOrNull()
                val type = if (descriptorType != null && descriptorType in supported) descriptorType else fallbackType
                var response = runCatching { ptp.setDevicePropDetailed(prop, type, value) }.getOrNull()
                Diag.log(
                    "PROP",
                    "$label type=0x${type.toString(16)} value=$value resp=" +
                        (response?.code?.let { "0x${it.toString(16)}" } ?: "exception"),
                )
                if (response?.ok != true && prop == NikonProp.ISO) {
                    val alt = if (type == PtpDataType.UINT16) PtpDataType.UINT32 else PtpDataType.UINT16
                    val altResponse = runCatching { ptp.setDevicePropDetailed(prop, alt, value) }.getOrNull()
                    Diag.log(
                        "PROP",
                        "$label retry type=0x${alt.toString(16)} resp=" +
                            (altResponse?.code?.let { "0x${it.toString(16)}" } ?: "exception"),
                    )
                    if (altResponse?.ok == true) response = altResponse
                }
                delay(400)
                readProps()
                if (response?.ok != true) {
                    _messages.emit("$label 设置失败（相机返回 0x${response?.code?.toString(16) ?: "异常"}）")
                }
            } finally {
                liveViewPaused = false
            }
        }
    }

    fun setExposureMode(raw: Int) = setProp(NikonProp.EXPOSURE_MODE, PtpDataType.UINT8, raw, "模式")
    fun setAperture(raw: Int) = setProp(NikonProp.APERTURE, PtpDataType.UINT16, raw, "光圈")
    fun setIso(raw: Long) = setProp(NikonProp.ISO, PtpDataType.UINT32, raw, "ISO")
    fun setEv(raw: Int) = setProp(NikonProp.EXPOSURE_COMPENSATION, PtpDataType.INT16, raw, "曝光补偿")
    fun setWhiteBalance(raw: Int) = setProp(NikonProp.WHITE_BALANCE, PtpDataType.UINT16, raw, "白平衡")

    fun stepAperture(delta: Int) {
        val values = APERTURE_VALUES
        val current = _live.value.apertureRaw
        val index = values.indexOfFirst { it >= current }.let { if (it < 0) 0 else it }
        setAperture(values[(index + delta).coerceIn(0, values.lastIndex)])
    }

    fun stepIso(delta: Int) {
        val values = ISO_VALUES
        val current = _live.value.isoRaw
        val index = values.indexOfFirst { it >= current }.let { if (it < 0) 0 else it }
        setIso(values[(index + delta).coerceIn(0, values.lastIndex)])
    }

    fun stepEv(delta: Int) {
        setEv((_live.value.expRaw + delta * 333).coerceIn(-5000, 5000))
    }

    fun stepWhiteBalance(delta: Int) {
        val values = WB_VALUES
        val current = _live.value.wbRaw
        val index = values.indexOfFirst { it == current }.let { if (it < 0) 0 else it }
        setWhiteBalance(values[(index + delta).coerceIn(0, values.lastIndex)])
    }

    private fun logPropDescriptors() {
        val defs = listOf(
            "mode" to NikonProp.EXPOSURE_MODE,
            "aperture" to NikonProp.APERTURE,
            "iso" to NikonProp.ISO,
            "shutter" to NikonProp.SHUTTER_SPEED,
            "ev" to NikonProp.EXPOSURE_COMPENSATION,
            "wb" to NikonProp.WHITE_BALANCE,
            "afArea" to NikonProp.AF_AREA_MODE,
            "afMode" to NikonProp.AF_MODE,
            "afPoint" to NikonProp.AF_AREA_POINT,
        )
        for ((name, prop) in defs) {
            val desc = runCatching { ptp.getDevicePropDesc(prop) }.getOrNull()
            if (desc == null) {
                Diag.log("PROP", "desc $name = null")
            } else {
                Diag.log(
                    "PROP",
                    "desc $name type=0x${desc.dataType.toString(16)} getSet=${desc.getSet} current=${desc.current} values=${desc.values}",
                )
            }
        }
    }

    private fun readProps() {
        val isoRaw = rawU32(NikonProp.ISO) ?: 0L
        val shutterRaw = rawU32(NikonProp.SHUTTER_SPEED) ?: 0L
        val apertureRaw = rawU16(NikonProp.APERTURE) ?: 0
        val expRaw = rawI16(NikonProp.EXPOSURE_COMPENSATION) ?: 0
        val modeRaw = rawU8(NikonProp.EXPOSURE_MODE) ?: 0
        val wbRaw = rawU16(NikonProp.WHITE_BALANCE) ?: 0
        _live.update {
            it.copy(
                iso = if (isoRaw > 0) isoRaw.toString() else "",
                shutter = formatShutter(shutterRaw),
                aperture = formatAperture(apertureRaw),
                expComp = formatExpComp(expRaw),
                mode = formatMode(modeRaw),
                modeRaw = modeRaw,
                apertureRaw = apertureRaw,
                isoRaw = isoRaw,
                shutterRaw = shutterRaw,
                expRaw = expRaw,
                wbRaw = wbRaw,
            )
        }
    }

    private fun rawU32(prop: Int): Long? = ptp.getDevicePropRaw(prop)?.takeIf { it.size >= 4 }?.let {
        ByteBuffer.wrap(it).order(ByteOrder.LITTLE_ENDIAN).int.toLong() and 0xFFFFFFFFL
    }

    private fun rawU16(prop: Int): Int? = ptp.getDevicePropRaw(prop)?.takeIf { it.size >= 2 }?.let {
        ByteBuffer.wrap(it).order(ByteOrder.LITTLE_ENDIAN).short.toInt() and 0xFFFF
    }

    private fun rawI16(prop: Int): Int? = ptp.getDevicePropRaw(prop)?.takeIf { it.size >= 2 }?.let {
        ByteBuffer.wrap(it).order(ByteOrder.LITTLE_ENDIAN).short.toInt()
    }

    private fun rawU8(prop: Int): Int? = ptp.getDevicePropRaw(prop)?.takeIf { it.isNotEmpty() }?.let {
        it[0].toInt() and 0xFF
    }

    private fun formatShutter(v: Long): String {
        if (v <= 0) return ""
        val seconds = v / 10_000.0
        return if (seconds >= 1.0) String.format(Locale.US, "%.1fs", seconds)
        else "1/${(1.0 / seconds).roundToInt()}"
    }

    private fun formatAperture(v: Int): String =
        if (v <= 0) "" else String.format(Locale.US, "f/%.1f", v / 100.0)

    private fun formatExpComp(v: Int): String {
        val ev = v / 1000.0
        return String.format(Locale.US, "%+.1f EV", ev)
    }

    private fun formatMode(v: Int): String = when (v) {
        1 -> "M"; 2 -> "AUTO"; 3 -> "A"; 4 -> "S"; 5 -> "P"; else -> ""
    }

    // ---------------------------------------------------------------- events & heartbeat

    private fun startHeartbeat() {
        eventJob?.cancel()
        eventJob = scope.launch {
            ptp.events.collect { handleEvents(listOf(it)) }
        }
        heartbeatJob?.cancel()
        heartbeatJob = scope.launch {
            var lastPing = SystemClock.elapsedRealtime()
            while (isActive && source == Source.WIFI) {
                delay(2500)
                try {
                    handleEvents(ptp.getNikonEvents())
                    val now = SystemClock.elapsedRealtime()
                    if (now - lastPing > 12_000) {
                        lastPing = now
                        ptp.getStorageIds()
                    }
                } catch (t: Throwable) {
                    if (isActive) {
                        _connection.value = ConnectionState.Connecting("连接断开，正在重连…")
                        onConnectionLost(t)
                    }
                    break
                }
            }
        }
    }

    private fun handleEvents(events: List<PtpEvent>) {
        if (source != Source.WIFI) return
        for (event in events) {
            when (event.code) {
                PtpEventCode.OBJECT_ADDED, EVENT_OBJECT_ADDED_SDRAM -> {
                    val handle = event.params.firstOrNull() ?: continue
                    onNewHandle(handle)
                }
            }
        }
    }

    private fun onNewHandle(handle: Int) {
        if (!knownHandles.add(handle)) return
        if (_items.value.any { it.handle == handle }) return
        scope.launch {
            val info = runCatching { ptp.getObjectInfo(handle) }.getOrNull() ?: return@launch
            if (info.isDirectory) return@launch
            val item = info.toMediaItem(Source.WIFI, handle).withHistory()
            _items.update { list -> listOf(item) + list }
            if (_settings.value.autoReceive) {
                val settings = _settings.value
                val allowed = when (item.kind) {
                    MediaKind.PHOTO -> settings.autoJpeg
                    MediaKind.RAW -> settings.autoRaw
                    MediaKind.VIDEO -> settings.autoVideo
                    else -> false
                }
                val slotOk = settings.autoReceiveStorageId == 0 ||
                    info.storageId == settings.autoReceiveStorageId
                if (allowed && slotOk) enqueue(listOf(item))
            }
        }
    }

    // ---------------------------------------------------------------- settings

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        val next = transform(_settings.value)
        _settings.value = next
        store.save(next)
    }

    // ---------------------------------------------------------------- helpers

    private fun acquireLocks() {
        if (wifiLock == null) {
            val wm = app.getSystemService(WifiManager::class.java)
            wifiLock = wm.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "ShutterRelay:wifi").apply {
                setReferenceCounted(false)
                acquire()
            }
        }
        if (wakeLock == null) {
            val pm = app.getSystemService(PowerManager::class.java)
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ShutterRelay:transfer").apply {
                setReferenceCounted(false)
                acquire(30 * 60 * 1000L)
            }
        }
    }

    private fun releaseLocks() {
        runCatching { wifiLock?.takeIf { it.isHeld }?.release() }
        wifiLock = null
        runCatching { wakeLock?.takeIf { it.isHeld }?.release() }
        wakeLock = null
    }

    private fun PtpObjectInfo.toMediaItem(src: Source, handle: Int): MediaItem = MediaItem(
        source = src,
        storageId = storageId,
        handle = handle,
        name = fileName.ifBlank { "IMG_$handle" },
        size = size,
        kind = when {
            fileName.endsWith(".nef", true) || fileName.endsWith(".nrw", true) -> MediaKind.RAW
            fileName.endsWith(".mov", true) || fileName.endsWith(".mp4", true) ||
                fileName.endsWith(".avi", true) -> MediaKind.VIDEO
            fileName.endsWith(".jpg", true) || fileName.endsWith(".jpeg", true) ||
                fileName.endsWith(".heif", true) || fileName.endsWith(".heic", true) ||
                fileName.endsWith(".png", true) -> MediaKind.PHOTO
            format == PtpFormat.JPEG || format == PtpFormat.HEIF ||
                format == PtpFormat.TIFF || format == PtpFormat.PNG -> MediaKind.PHOTO
            format == PtpFormat.NEF || format == PtpFormat.NRW -> MediaKind.RAW
            format == PtpFormat.MOV || format == PtpFormat.MP4 ||
                format == PtpFormat.AVI || format == PtpFormat.MPEG -> MediaKind.VIDEO
            else -> MediaKind.OTHER
        },
        width = width,
        height = height,
        date = captureDate,
    )

    private fun UsbObject.toMediaItem(): MediaItem {
        val lower = name.lowercase(Locale.US)
        val kind = when {
            lower.endsWith(".nef") || lower.endsWith(".nrw") -> MediaKind.RAW
            lower.endsWith(".mov") || lower.endsWith(".mp4") || lower.endsWith(".avi") -> MediaKind.VIDEO
            lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".heif") || lower.endsWith(".png") -> MediaKind.PHOTO
            else -> MediaKind.OTHER
        }
        return MediaItem(
            source = Source.USB,
            storageId = storageId,
            handle = handle,
            name = name,
            size = size,
            kind = kind,
            width = width,
            height = height,
            date = dateSeconds.toString(),
        )
    }

}

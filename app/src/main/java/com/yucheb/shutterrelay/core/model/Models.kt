package com.yucheb.shutterrelay.core.model

enum class Source { WIFI, USB }

enum class MediaKind { PHOTO, RAW, VIDEO, OTHER }

data class MediaItem(
    val source: Source,
    val storageId: Int,
    val handle: Int,
    val name: String,
    val size: Long,
    val kind: MediaKind,
    val width: Int = 0,
    val height: Int = 0,
    val date: String = "",
    val thumb: ByteArray? = null,
    val downloaded: Boolean = false,
) {
    val id: String get() = "${source.name}:$storageId:$handle"
}

sealed interface ConnectionState {
    data object Disconnected : ConnectionState
    data class Connecting(val message: String) : ConnectionState
    data class Connected(val source: Source, val model: String, val detail: String) : ConnectionState
    data class Error(val message: String) : ConnectionState
}

enum class TransferStatus { QUEUED, RUNNING, DONE, FAILED, CANCELED }

data class TransferTask(
    val id: String,
    val item: MediaItem,
    val status: TransferStatus = TransferStatus.QUEUED,
    val bytes: Long = 0L,
    val total: Long = item.size,
    val speed: Double = 0.0,
    val error: String? = null,
    val savedUri: String? = null,
)

data class LiveViewState(
    val active: Boolean = false,
    val frame: ByteArray? = null,
    val fps: Double = 0.0,
    val error: String? = null,
    val iso: String = "",
    val shutter: String = "",
    val aperture: String = "",
    val expComp: String = "",
    val mode: String = "",
    val modeRaw: Int = 0,
    val apertureRaw: Int = 0,
    val isoRaw: Long = 0,
    val shutterRaw: Long = 0,
    val expRaw: Int = 0,
    val wbRaw: Int = 0,
    val movieMode: Boolean = false,
    val recording: Boolean = false,
)

data class StorageSlot(
    val id: Int,
    val label: String,
    val count: Int,
)

data class AppSettings(
    val autoReceive: Boolean = false,
    val autoJpeg: Boolean = true,
    val autoRaw: Boolean = true,
    val autoVideo: Boolean = false,
    val autoReceiveStorageId: Int = 0,
    val allowRedownload: Boolean = false,
    val chunkMb: Int = 8,
    val keepScreenOn: Boolean = true,
    val lastHost: String = "192.168.1.1",
    val galleryLimit: Int = 300,
)

val MediaItem.isRaw: Boolean get() = kind == MediaKind.RAW
val MediaItem.isVideo: Boolean get() = kind == MediaKind.VIDEO

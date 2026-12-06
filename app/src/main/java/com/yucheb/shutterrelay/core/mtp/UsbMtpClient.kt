package com.yucheb.shutterrelay.core.mtp

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.mtp.MtpDevice
import android.mtp.MtpObjectInfo
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File

data class UsbCameraInfo(
    val model: String,
    val serial: String,
    val storageCount: Int,
)

data class UsbObject(
    val storageId: Int,
    val handle: Int,
    val name: String,
    val size: Long,
    val format: Int,
    val width: Int,
    val height: Int,
    val dateSeconds: Long,
)

/**
 * Thin wrapper around Android's built-in MTP stack.
 *
 * Nikon Z f over MTP rejects getPartialObject64, so we try the 32-bit call first and
 * fall back to Android's whole-file import when a camera does not implement partial reads.
 */
class UsbMtpClient(private val context: Context) {

    private val usbManager = context.getSystemService(UsbManager::class.java)
    private var device: MtpDevice? = null
    private var openDevice: UsbDevice? = null
    private val lock = Any()

    val isOpen: Boolean get() = device != null

    suspend fun open(): UsbCameraInfo? = withContext(Dispatchers.IO) {
        val usbDevice = findCamera() ?: return@withContext null
        if (!usbManager.hasPermission(usbDevice)) {
            val granted = requestPermission(usbDevice)
            if (!granted) return@withContext null
        }
        val mtp = MtpDevice(usbDevice)
        val connection = usbManager.openDevice(usbDevice) ?: return@withContext null
        if (!mtp.open(connection)) {
            runCatching { connection.close() }
            return@withContext null
        }
        synchronized(lock) {
            device = mtp
            openDevice = usbDevice
        }
        val info = mtp.deviceInfo
        val storages = mtp.storageIds ?: intArrayOf()
        UsbCameraInfo(
            model = info?.model ?: usbDevice.productName ?: "Nikon",
            serial = info?.serialNumber ?: "",
            storageCount = storages.size,
        )
    }

    suspend fun listObjects(limit: Int = 400): List<UsbObject> = withContext(Dispatchers.IO) {
        val mtp = device ?: return@withContext emptyList()
        val out = ArrayList<UsbObject>()
        synchronized(lock) {
            for (storage in mtp.storageIds ?: intArrayOf()) {
                val handles = mtp.getObjectHandles(storage, 0, 0) ?: continue
                for (handle in handles.sortedDescending()) {
                    if (out.size >= limit) break
                    val info = runCatching { mtp.getObjectInfo(handle) }.getOrNull() ?: continue
                    if (info.format == 0x3001) continue // association / folder
                    out += info.toObject(storage, handle)
                }
            }
        }
        out
    }

    fun readThumb(handle: Int): ByteArray? = synchronized(lock) {
        runCatching { device?.getThumbnail(handle) }.getOrNull()
    }

    /**
     * Reads [size] bytes at [offset]. Returns bytes read, 0 when the camera refuses partial reads.
     */
    fun readPartial(handle: Int, offset: Long, size: Int, buffer: ByteArray): Int = synchronized(lock) {
        val mtp = device ?: return 0
        val n = runCatching {
            mtp.getPartialObject(handle, offset, size.toLong(), buffer)
        }.getOrDefault(0L)
        if (n > 0L) return n.coerceAtMost(size.toLong()).toInt()
        runCatching {
            mtp.getPartialObject64(handle, offset, size.toLong(), buffer)
        }.getOrDefault(0L).coerceAtMost(size.toLong()).toInt()
    }

    /** Whole-file fallback (Android writes into [target]). */
    fun importFile(handle: Int, target: File): Boolean = synchronized(lock) {
        val mtp = device ?: return false
        target.parentFile?.mkdirs()
        runCatching { mtp.importFile(handle, target.absolutePath) }.getOrDefault(false)
    }

    fun deleteObject(handle: Int): Boolean = synchronized(lock) {
        device?.deleteObject(handle) == true
    }

    fun close() {
        synchronized(lock) {
            runCatching { device?.close() }
            device = null
            openDevice = null
        }
    }

    private fun findCamera(): UsbDevice? {
        return usbManager.deviceList.values.firstOrNull { usb ->
            (0 until usb.interfaceCount).any { i ->
                val intf = usb.getInterface(i)
                intf.interfaceClass == UsbConstants.USB_CLASS_STILL_IMAGE &&
                    intf.interfaceSubclass == 1 &&
                    intf.interfaceProtocol == 1
            }
        } ?: usbManager.deviceList.values.firstOrNull { usb ->
            usb.vendorId == 0x04B0 // Nikon, fallback for unusual descriptors
        }
    }

    private suspend fun requestPermission(device: UsbDevice): Boolean {
        val deferred = CompletableDeferred<Boolean>()
        val action = "${context.packageName}.USB_PERMISSION"
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) {
                if (intent.action != action) return
                val granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
                if (!deferred.isCompleted) deferred.complete(granted)
            }
        }
        ContextCompat.registerReceiver(
            context,
            receiver,
            IntentFilter(action),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        try {
            val intent = Intent(action).setPackage(context.packageName)
            val flags = PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            val pi = PendingIntent.getBroadcast(context, 0, intent, flags)
            usbManager.requestPermission(device, pi)
            return withTimeoutOrNull(30_000) { deferred.await() } ?: false
        } finally {
            runCatching { context.unregisterReceiver(receiver) }
        }
    }

    private fun MtpObjectInfo.toObject(storageId: Int, handle: Int) = UsbObject(
        storageId = storageId,
        handle = handle,
        name = name ?: "IMG_$handle",
        size = compressedSizeLong,
        format = format,
        width = imagePixWidth,
        height = imagePixHeight,
        dateSeconds = dateCreated,
    )
}

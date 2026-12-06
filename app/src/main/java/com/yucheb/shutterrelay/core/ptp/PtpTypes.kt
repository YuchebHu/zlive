package com.yucheb.shutterrelay.core.ptp

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** A single PTP/IP event. */
data class PtpEvent(val code: Int, val params: IntArray = IntArray(0)) {
    override fun equals(other: Any?): Boolean =
        other is PtpEvent && other.code == code && other.params.contentEquals(params)

    override fun hashCode(): Int = 31 * code + params.contentHashCode()
}

data class PtpDeviceInfo(
    val standardVersion: Int,
    val vendorExtensionId: Int,
    val vendorExtensionVersion: Int,
    val vendorExtensionDesc: String,
    val manufacturer: String,
    val model: String,
    val deviceVersion: String,
    val serialNumber: String,
    val operations: Set<Int>,
    val events: Set<Int>,
    val properties: Set<Int>,
)

data class PtpObjectInfo(
    val storageId: Int,
    val format: Int,
    val protectionStatus: Int,
    val size: Long,
    val thumbFormat: Int,
    val thumbSize: Long,
    val thumbWidth: Int,
    val thumbHeight: Int,
    val width: Int,
    val height: Int,
    val parentHandle: Int,
    val associationType: Int,
    val sequenceNumber: Int,
    val fileName: String,
    val captureDate: String,
    val modificationDate: String,
) {
    val isDirectory: Boolean get() = format == PtpFormat.ASSOCIATION
}

/** Little-endian reader for PTP payloads. */
class PtpReader(data: ByteArray) {
    private val buf: ByteBuffer = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)

    val remaining: Int get() = buf.remaining()

    fun u8(): Int = buf.get().toInt() and 0xFF
    fun i8(): Int = buf.get().toInt()
    fun u16(): Int = buf.short.toInt() and 0xFFFF
    fun i16(): Int = buf.short.toInt()
    fun u32(): Long = buf.int.toLong() and 0xFFFFFFFFL
    fun i32(): Int = buf.int
    fun u64(): Long = buf.long

    /** PTP string: one length byte (UTF-16 characters including the null), then UTF-16LE. */
    fun string(): String {
        if (buf.remaining() < 1) return ""
        val count = u8()
        if (count == 0) return ""
        val byteCount = count * 2
        val read = minOf(byteCount, buf.remaining())
        val bytes = ByteArray(read)
        buf.get(bytes)
        return String(bytes, Charsets.UTF_16LE).trimEnd('\u0000')
    }

    fun u16Array(): IntArray {
        val count = u32().toInt()
        val out = IntArray(count)
        for (i in 0 until count) out[i] = u16()
        return out
    }

    fun u32Array(): LongArray {
        val count = u32().toInt()
        val out = LongArray(count)
        for (i in 0 until count) out[i] = u32()
        return out
    }

    /** Reads one property value based on its PTP data type. */
    fun propValue(dataType: Int): Any? = when (dataType) {
        PtpDataType.INT8 -> i8()
        PtpDataType.UINT8 -> u8()
        PtpDataType.INT16 -> i16()
        PtpDataType.UINT16 -> u16()
        PtpDataType.INT32 -> i32()
        PtpDataType.UINT32 -> u32()
        PtpDataType.INT64, PtpDataType.UINT64 -> u64()
        PtpDataType.STRING -> string()
        else -> null
    }

    companion object {
        fun parseDeviceInfo(data: ByteArray): PtpDeviceInfo {
            val r = PtpReader(data)
            val standardVersion = r.u16()
            val vendorId = r.u32().toInt()
            val vendorVersion = r.u16()
            val vendorDesc = r.string()
            r.u16() // functional mode
            val ops = r.u16Array().toSet()
            val events = r.u16Array().toSet()
            val props = r.u16Array().toSet()
            r.u16Array() // capture formats
            r.u16Array() // image formats
            val manufacturer = r.string()
            val model = r.string()
            val deviceVersion = r.string()
            val serial = r.string()
            return PtpDeviceInfo(
                standardVersion = standardVersion,
                vendorExtensionId = vendorId,
                vendorExtensionVersion = vendorVersion,
                vendorExtensionDesc = vendorDesc,
                manufacturer = manufacturer,
                model = model,
                deviceVersion = deviceVersion,
                serialNumber = serial,
                operations = ops,
                events = events,
                properties = props,
            )
        }

        fun parseObjectInfo(data: ByteArray): PtpObjectInfo {
            val r = PtpReader(data)
            val storageId = r.u32().toInt()
            val format = r.u16()
            val protection = r.u16()
            val size = r.u32()
            val thumbFormat = r.u16()
            val thumbSize = r.u32()
            val thumbW = r.u32().toInt()
            val thumbH = r.u32().toInt()
            val width = r.u32().toInt()
            val height = r.u32().toInt()
            r.u32() // image bit depth
            val parent = r.u32().toInt()
            val associationType = r.u16()
            r.u32() // association desc
            val sequence = r.u32().toInt()
            val name = r.string()
            val captureDate = r.string()
            val modificationDate = r.string()
            return PtpObjectInfo(
                storageId = storageId,
                format = format,
                protectionStatus = protection,
                size = size,
                thumbFormat = thumbFormat,
                thumbSize = thumbSize,
                thumbWidth = thumbW,
                thumbHeight = thumbH,
                width = width,
                height = height,
                parentHandle = parent,
                associationType = associationType,
                sequenceNumber = sequence,
                fileName = name,
                captureDate = captureDate,
                modificationDate = modificationDate,
            )
        }

        fun parseEventList(data: ByteArray): List<PtpEvent> {
            if (data.size < 2) return emptyList()
            val r = PtpReader(data)
            val count = r.u16()
            val out = ArrayList<PtpEvent>(count)
            repeat(count) {
                if (r.remaining < 6) return@repeat
                val code = r.u16()
                val p1 = r.u32().toInt()
                out += PtpEvent(code, intArrayOf(p1))
            }
            return out
        }
    }
}

data class PtpResponse(val code: Int, val transactionId: Int, val params: IntArray) {
    val ok: Boolean get() = code == PtpResp.OK
}

data class PtpPropDesc(
    val property: Int,
    val dataType: Int,
    val getSet: Int,
    val factoryDefault: Any?,
    val current: Any?,
    val formFlag: Int,
    val values: List<Int> = emptyList(),
)

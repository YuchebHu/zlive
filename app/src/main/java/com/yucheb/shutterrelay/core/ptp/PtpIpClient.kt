package com.yucheb.shutterrelay.core.ptp

import android.net.Network
import com.yucheb.shutterrelay.core.Diag
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID

class PtpException(val responseCode: Int, message: String) : IOException(message)

/**
 * Minimal, streaming PTP/IP client for Nikon Z cameras.
 *
 * Two TCP connections to port 15740: a command/data channel and an event channel.
 * All command transactions are serialized; large downloads are streamed chunk by chunk
 * so memory use is independent of file size.
 */
class PtpIpClient {

    private val ioLock = Any()
    private var cmdSocket: Socket? = null
    private var evtSocket: Socket? = null
    private var cmdIn: InputStream? = null
    private var cmdOut: OutputStream? = null
    private var evtIn: InputStream? = null
    private var evtOut: OutputStream? = null
    private var eventThread: Thread? = null
    private var transactionId = 0

    @Volatile private var closed = false
    @Volatile var isConnected: Boolean = false
        private set

    var deviceInfo: PtpDeviceInfo? = null
        private set

    var host: String = ""
        private set

    /** Read timeout for normal transactions; live view lowers it. */
    @Volatile var readTimeoutMs: Int = 30_000

    private val _events = MutableSharedFlow<PtpEvent>(
        replay = 0,
        extraBufferCapacity = 128,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val events: SharedFlow<PtpEvent> = _events

    /** Called from the event reader thread when the socket dies unexpectedly. */
    @Volatile var onDisconnected: ((Throwable) -> Unit)? = null

    fun connect(
        host: String,
        port: Int = 15740,
        network: Network? = null,
        guid: ByteArray = NIKON_GUID,
        clientName: String = "Android Device",
        timeoutMs: Int = 12_000,
    ) {
        close()
        closed = false
        this.host = host
        transactionId = 0

        val cmd = Socket()
        if (network != null) {
            runCatching { network.bindSocket(cmd) }
                .onFailure { Diag.log("PTP", "bind command socket failed: ${it.message}") }
        }
        cmd.tcpNoDelay = true
        cmd.keepAlive = true
        cmd.sendBufferSize = 1 shl 20
        cmd.receiveBufferSize = 4 shl 20
        cmd.connect(InetSocketAddress(host, port), timeoutMs)
        cmd.soTimeout = readTimeoutMs
        cmdSocket = cmd
        cmdIn = BufferedInputStream(cmd.getInputStream(), 256 * 1024)
        cmdOut = BufferedOutputStream(cmd.getOutputStream(), 64 * 1024)

        // Nikon bodies drop the connection if the first PTP/IP packet follows
        // the TCP handshake too quickly. 350 ms matches the verified Z-series clients.
        runCatching { Thread.sleep(SETTLE_AFTER_CONNECT_MS) }

        val name = (clientName + "\u0000").toByteArray(Charsets.UTF_16LE)
        val initPayload = ByteBuffer.allocate(16 + name.size + 4).order(ByteOrder.LITTLE_ENDIAN)
            .put(guid)
            .put(name)
            .putInt(0x00010000)
            .array()
        sendPacket(cmdOut!!, PtpIpType.INIT_COMMAND_REQUEST, initPayload)
        val (ackType, ackPayload) = readPacket(cmdIn!!)
        if (ackType == PtpIpType.INIT_FAIL) {
            Diag.log("PTP", "camera sent INIT_FAIL")
            throw IOException("Camera refused PTP/IP init (InitFail)")
        }
        if (ackType != PtpIpType.INIT_COMMAND_ACK) {
            throw IOException("PTP/IP init failed: packet type $ackType")
        }
        if (ackPayload.size < 4) throw IOException("PTP/IP init ack too short")
        val connectionNumber = le32(ackPayload, 0)
        Diag.log("PTP", "init ack conn=$connectionNumber")

        val evt = Socket()
        if (network != null) {
            runCatching { network.bindSocket(evt) }
                .onFailure { Diag.log("PTP", "bind event socket failed: ${it.message}") }
        }
        evt.tcpNoDelay = true
        evt.keepAlive = true
        evt.receiveBufferSize = 1 shl 20
        evt.connect(InetSocketAddress(host, port), timeoutMs)
        evt.soTimeout = 8_000
        val eventInput = BufferedInputStream(evt.getInputStream(), 64 * 1024)
        val eventOutput = BufferedOutputStream(evt.getOutputStream(), 8 * 1024)

        runCatching { Thread.sleep(SETTLE_AFTER_CONNECT_MS) }

        val eventReady = runCatching {
            val evtReq = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(connectionNumber)
                .array()
            sendPacket(eventOutput, PtpIpType.INIT_EVENT_REQUEST, evtReq)
            val (evtAckType, _) = readPacket(eventInput)
            if (evtAckType != PtpIpType.INIT_EVENT_ACK) {
                throw IOException("PTP/IP event init failed: packet type $evtAckType")
            }
            true
        }.onFailure {
            Diag.log("PTP", "event channel unavailable (degraded): ${it.message}")
            runCatching { evt.close() }
        }.getOrDefault(false)

        if (eventReady) {
            evtSocket = evt
            evtIn = eventInput
            evtOut = eventOutput
            runCatching { evt.soTimeout = 0 }
        } else {
            evtSocket = null
            evtIn = null
            evtOut = null
        }

        isConnected = true
        if (eventReady) startEventReader()

        val session = execute(PtpOp.OPEN_SESSION, intArrayOf(SESSION_ID))
        Diag.log("PTP", "open session 0x${session.code.toString(16)}")
        if (!session.ok && session.code != PtpResp.SESSION_ALREADY_OPEN) {
            throw PtpException(session.code, "OpenSession failed: 0x${session.code.toString(16)}")
        }
        deviceInfo = runCatching { fetchDeviceInfo() }.getOrElse {
            // Some bodies answer GetDeviceInfo with a slightly different layout.
            // Keep the session alive and let gallery browsing prove the link.
            PtpDeviceInfo(
                standardVersion = 0,
                vendorExtensionId = 0,
                vendorExtensionVersion = 0,
                vendorExtensionDesc = "",
                manufacturer = "Nikon",
                model = "Nikon Z",
                deviceVersion = "",
                serialNumber = "",
                operations = emptySet(),
                events = emptySet(),
                properties = emptySet(),
            )
        }
    }

    // ---------------------------------------------------------------- operations

    fun fetchDeviceInfo(): PtpDeviceInfo {
        val data = dataIn(PtpOp.GET_DEVICE_INFO, intArrayOf())
        return PtpObjectInfoParser.deviceInfo(data)
    }

    fun getStorageIds(): List<Int> {
        val data = dataIn(PtpOp.GET_STORAGE_IDS, intArrayOf())
        if (data.size < 4) return emptyList()
        val r = PtpReader(data)
        val count = r.u32().toInt().coerceAtMost(64)
        return List(count) { r.u32().toInt() }
    }

    fun getObjectHandles(storageId: Int, format: Int = 0): List<Int> {
        // Nikon uses parent=0 for "all objects in this storage". 0xFFFFFFFF only
        // returns the root folder entries on Z-series bodies.
        val data = dataIn(
            PtpOp.GET_OBJECT_HANDLES,
            intArrayOf(storageId, format, 0),
        )
        if (data.size < 4) return emptyList()
        val r = PtpReader(data)
        val count = r.u32().toInt().coerceAtMost(200_000)
        val out = ArrayList<Int>(count)
        repeat(count) { out += r.u32().toInt() }
        return out
    }

    fun getObjectInfo(handle: Int): PtpObjectInfo =
        PtpReader.parseObjectInfo(dataIn(PtpOp.GET_OBJECT_INFO, intArrayOf(handle)))

    fun getThumb(handle: Int): ByteArray? = runCatching {
        dataIn(PtpOp.GET_THUMB, intArrayOf(handle))
    }.getOrNull()

    fun getLargeThumb(handle: Int): ByteArray? = runCatching {
        dataIn(NikonOp.LARGE_THUMB, intArrayOf(handle))
    }.getOrNull()

    /** Streams a byte range of an object. Returns the number of bytes received. */
    fun getPartialObject(
        handle: Int,
        offset: Long,
        maxBytes: Int,
        sink: (ByteArray) -> Unit,
    ): Long {
        require(offset >= 0)
        require(maxBytes > 0)
        if (offset <= 0xFFFFFFFFL) {
            return dataInStreaming(
                PtpOp.GET_PARTIAL_OBJECT,
                intArrayOf(handle, offset.toInt(), maxBytes),
                sink,
            )
        }
        // 64-bit parameters are encoded as two little-endian uint32 values.
        return dataInStreaming(
            PtpOp.GET_PARTIAL_OBJECT_64,
            intArrayOf(
                handle,
                (offset and 0xFFFFFFFFL).toInt(),
                (offset ushr 32).toInt(),
                maxBytes and 0x7FFFFFFF,
                0,
            ),
            sink,
        )
    }

    /** Streams the whole object. Returns bytes received. */
    fun getObject(handle: Int, sink: (ByteArray) -> Unit): Long =
        dataInStreaming(PtpOp.GET_OBJECT, intArrayOf(handle), sink)

    fun deleteObject(handle: Int): Boolean =
        execute(PtpOp.DELETE_OBJECT, intArrayOf(handle)).ok

    fun getDevicePropRaw(prop: Int): ByteArray? = runCatching {
        dataIn(PtpOp.GET_DEVICE_PROP_VALUE, intArrayOf(prop))
    }.getOrNull()

    fun getDevicePropDesc(prop: Int): PtpPropDesc? = runCatching {
        val data = dataIn(PtpOp.GET_DEVICE_PROP_DESC, intArrayOf(prop))
        val r = PtpReader(data)
        val p = r.u16()
        val type = r.u16()
        val getSet = r.u8()
        val factory = r.propValue(type)
        val current = r.propValue(type)
        val form = if (r.remaining > 0) r.u8() else 0
        val values = if (form == 2 && r.remaining >= 2) {
            val count = r.u16().coerceAtMost(128)
            List(count) { (r.propValue(type) as? Number)?.toInt() ?: 0 }
        } else {
            emptyList()
        }
        PtpPropDesc(p, type, getSet, factory, current, form, values)
    }.getOrNull()

    fun setDeviceProp(prop: Int, dataType: Int, value: Any): Boolean =
        setDevicePropDetailed(prop, dataType, value).ok

    fun setDevicePropDetailed(prop: Int, dataType: Int, value: Any): PtpResponse {
        val payload = when (dataType) {
            PtpDataType.INT8, PtpDataType.UINT8 -> byteArrayOf((value as Number).toByte())
            PtpDataType.INT16, PtpDataType.UINT16 -> ByteBuffer.allocate(2)
                .order(ByteOrder.LITTLE_ENDIAN).putShort((value as Number).toShort()).array()
            PtpDataType.INT32, PtpDataType.UINT32 -> ByteBuffer.allocate(4)
                .order(ByteOrder.LITTLE_ENDIAN).putInt((value as Number).toInt()).array()
            PtpDataType.INT64, PtpDataType.UINT64 -> ByteBuffer.allocate(8)
                .order(ByteOrder.LITTLE_ENDIAN).putLong((value as Number).toLong()).array()
            else -> throw IllegalArgumentException("Unsupported property type $dataType")
        }
        return dataOut(PtpOp.SET_DEVICE_PROP_VALUE, intArrayOf(prop), payload)
    }

    fun propType(prop: Int): Int? = getDevicePropDesc(prop)?.dataType

    /** Nikon event queue (0x90C7). Returns an empty list when nothing is pending. */
    fun getNikonEvents(): List<PtpEvent> = runCatching {
        val data = dataIn(NikonOp.GET_EVENT, intArrayOf())
        PtpReader.parseEventList(data)
    }.getOrDefault(emptyList())

    // ---------------------------------------------------------------- Nikon remote

    fun changeApplicationMode(hostControl: Boolean): Boolean =
        execute(NikonOp.CHANGE_APPLICATION_MODE, intArrayOf(if (hostControl) 1 else 0)).ok

    fun changeCameraMode(hostControl: Boolean): Boolean =
        execute(NikonOp.CHANGE_CAMERA_MODE, intArrayOf(if (hostControl) 1 else 0)).ok

    fun setLiveViewSelector(): Boolean =
        setDeviceProp(NikonProp.LIVE_VIEW_SELECTOR, PtpDataType.UINT8, 0)

    fun startLiveView(): Boolean = execute(NikonOp.START_LIVEVIEW, intArrayOf()).ok

    fun endLiveView(): Boolean = execute(NikonOp.END_LIVEVIEW, intArrayOf()).ok

    fun startMovie(): Boolean = execute(NikonOp.START_MOVIE, intArrayOf()).ok

    fun endMovie(): Boolean = execute(NikonOp.END_MOVIE, intArrayOf()).ok

    fun setLiveViewSelector(mode: Int): Boolean =
        setDeviceProp(NikonProp.LIVE_VIEW_SELECTOR, PtpDataType.UINT8, mode)

    fun deviceReady(): Boolean = execute(NikonOp.DEVICE_READY, intArrayOf()).ok

    fun setLiveViewQuality(size: Int, compression: Int) {
        runCatching { setDeviceProp(NikonProp.LIVE_VIEW_SIZE, PtpDataType.UINT8, size) }
        runCatching { setDeviceProp(NikonProp.LIVE_VIEW_COMPRESSION, PtpDataType.UINT8, compression) }
    }

    /** Returns a JPEG frame (display-info header stripped). */
    fun getLiveViewFrame(): ByteArray? {
        val data = runCatching {
            dataIn(NikonOp.GET_LIVEVIEW_IMAGE_EX, intArrayOf())
        }.getOrNull() ?: runCatching {
            dataIn(NikonOp.GET_LIVEVIEW_IMAGE, intArrayOf())
        }.getOrNull() ?: return null
        return extractJpeg(data)
    }

    fun afDrive(): Boolean = execute(NikonOp.AF_DRIVE, intArrayOf()).ok

    /** Applies a new read timeout to the command socket (live view uses a shorter one). */
    fun setReadTimeout(ms: Int) {
        readTimeoutMs = ms
        runCatching { cmdSocket?.soTimeout = ms }
    }

    fun changeAfArea(x: Int, y: Int): Boolean =
        execute(NikonOp.CHANGE_AF_AREA, intArrayOf(x.coerceIn(0, 1024), y.coerceIn(0, 768))).ok

    /** [afFirst] true = AF then release; false = release immediately. [media] 0 = card, 1 = SDRAM. */
    fun initiateCapture(afFirst: Boolean = true, media: Int = 0): Boolean =
        execute(
            NikonOp.INITIATE_CAPTURE,
            intArrayOf(if (afFirst) 0xFFFFFFFE.toInt() else 0xFFFFFFFF.toInt(), media),
        ).ok

    // ---------------------------------------------------------------- internals

    private fun nextTransaction(): Int {
        transactionId = if (transactionId == Int.MAX_VALUE) 1 else transactionId + 1
        return transactionId
    }

    private fun execute(opcode: Int, params: IntArray): PtpResponse =
        synchronized(ioLock) {
            ensureOpen()
            val tx = nextTransaction()
            sendOperationRequest(tx, opcode, params, dataPhase = 1)
            readOperationResponse(tx)
        }

    private fun dataOut(opcode: Int, params: IntArray, payload: ByteArray): PtpResponse =
        synchronized(ioLock) {
            ensureOpen()
            val tx = nextTransaction()
            sendOperationRequest(tx, opcode, params, dataPhase = 2)
            sendDataOut(tx, payload)
            readOperationResponse(tx)
        }

    private fun dataIn(opcode: Int, params: IntArray): ByteArray =
        synchronized(ioLock) {
            ensureOpen()
            val tx = nextTransaction()
            sendOperationRequest(tx, opcode, params, dataPhase = 1)
            val sink = java.io.ByteArrayOutputStream()
            val response = receiveDataIn(tx) { sink.write(it) }
            if (!response.ok) {
                Diag.log("PTP", "op 0x${opcode.toString(16)} resp 0x${response.code.toString(16)}")
                throw PtpException(response.code, "0x${opcode.toString(16)} failed: 0x${response.code.toString(16)}")
            }
            sink.toByteArray()
        }

    private fun dataInStreaming(
        opcode: Int,
        params: IntArray,
        sink: (ByteArray) -> Unit,
    ): Long = synchronized(ioLock) {
        ensureOpen()
        val tx = nextTransaction()
        sendOperationRequest(tx, opcode, params, dataPhase = 1)
        var total = 0L
        val response = receiveDataIn(tx) { data ->
            if (data.isNotEmpty()) {
                sink(data)
                total += data.size
            }
        }
        if (!response.ok) throw PtpException(response.code, "0x${opcode.toString(16)} failed: 0x${response.code.toString(16)}")
        total
    }

    private fun sendOperationRequest(tx: Int, opcode: Int, params: IntArray, dataPhase: Int) {
        val payload = ByteBuffer.allocate(4 + 2 + 4 + params.size * 4).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(dataPhase)
            .putShort(opcode.toShort())
            .putInt(tx)
        params.forEach { payload.putInt(it) }
        sendPacket(cmdOut!!, PtpIpType.OPERATION_REQUEST, payload.array())
    }

    private fun sendDataOut(tx: Int, payload: ByteArray) {
        val start = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(tx)
            .putLong(payload.size.toLong())
            .array()
        sendPacket(cmdOut!!, PtpIpType.START_DATA, start)
        if (payload.isEmpty()) {
            sendPacket(cmdOut!!, PtpIpType.END_DATA, leInt(tx))
            return
        }
        var offset = 0
        val chunk = 1 shl 20
        while (offset < payload.size) {
            val end = minOf(offset + chunk, payload.size)
            val isLast = end == payload.size
            val data = ByteBuffer.allocate(4 + (end - offset)).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(tx)
                .put(payload, offset, end - offset)
                .array()
            sendPacket(cmdOut!!, if (isLast) PtpIpType.END_DATA else PtpIpType.DATA, data)
            offset = end
        }
    }

    private fun receiveDataIn(tx: Int, sink: (ByteArray) -> Unit): PtpResponse {
        var response: PtpResponse? = null
        while (response == null) {
            val (type, payload) = readPacket(cmdIn!!)
            when (type) {
                PtpIpType.START_DATA -> {
                    if (payload.size >= 12) {
                        // total length = payload[4..12), currently unused but useful for progress.
                    }
                }
                PtpIpType.DATA, PtpIpType.END_DATA -> {
                    if (payload.size > 4) {
                        val packetTx = le32(payload, 0)
                        if (packetTx != tx) {
                            // Ignore stale data from a previous cancelled transaction.
                        } else {
                            sink(payload.copyOfRange(4, payload.size))
                        }
                    }
                }
                PtpIpType.OPERATION_RESPONSE -> response = parseResponse(payload)
                PtpIpType.EVENT -> emitEventPayload(payload)
                PtpIpType.KEEPALIVE_REQUEST -> sendPacket(cmdOut!!, PtpIpType.KEEPALIVE_RESPONSE, ByteArray(0))
                PtpIpType.INIT_FAIL -> throw IOException("Camera sent INIT_FAIL")
                else -> Unit
            }
        }
        if (response.transactionId != tx && response.transactionId != 0) {
            // Nikon sometimes answers with transaction id 0 for vendor calls; tolerate it.
        }
        return response
    }

    private fun readOperationResponse(tx: Int): PtpResponse {
        while (true) {
            val (type, payload) = readPacket(cmdIn!!)
            when (type) {
                PtpIpType.OPERATION_RESPONSE -> {
                    val response = parseResponse(payload)
                    if (response.transactionId == tx || response.transactionId == 0) return response
                    // Stale response; keep reading.
                }
                PtpIpType.EVENT -> emitEventPayload(payload)
                PtpIpType.KEEPALIVE_REQUEST -> sendPacket(cmdOut!!, PtpIpType.KEEPALIVE_RESPONSE, ByteArray(0))
                PtpIpType.INIT_FAIL -> throw IOException("Camera sent INIT_FAIL")
                else -> Unit
            }
        }
    }

    private fun parseResponse(payload: ByteArray): PtpResponse {
        if (payload.size < 6) throw IOException("Short PTP response")
        val code = le16(payload, 0)
        val tx = le32(payload, 2)
        val params = ArrayList<Int>(5)
        var offset = 6
        while (offset + 4 <= payload.size && params.size < 5) {
            params += le32(payload, offset)
            offset += 4
        }
        return PtpResponse(code, tx, params.toIntArray())
    }

    private fun startEventReader() {
        eventThread = Thread({
            try {
                while (!closed) {
                    val input = evtIn ?: break
                    val (type, payload) = readPacket(input)
                    when (type) {
                        PtpIpType.EVENT -> emitEventPayload(payload)
                        PtpIpType.KEEPALIVE_REQUEST -> sendPacket(evtOut!!, PtpIpType.KEEPALIVE_RESPONSE, ByteArray(0))
                        PtpIpType.INIT_FAIL -> throw IOException("Camera sent INIT_FAIL on event channel")
                    }
                }
            } catch (t: Throwable) {
                if (!closed) {
                    isConnected = false
                    onDisconnected?.invoke(t)
                }
            }
        }, "ptp-event").apply {
            isDaemon = true
            start()
        }
    }

    private fun emitEventPayload(payload: ByteArray) {
        if (payload.size < 6) return
        val code = le16(payload, 0)
        val params = ArrayList<Int>()
        var offset = 6
        while (offset + 4 <= payload.size && params.size < 5) {
            params += le32(payload, offset)
            offset += 4
        }
        _events.tryEmit(PtpEvent(code, params.toIntArray()))
    }

    private fun ensureOpen() {
        if (closed || !isConnected) throw IOException("PTP/IP not connected")
    }

    fun close() {
        closed = true
        isConnected = false
        runCatching { cmdSocket?.close() }
        runCatching { evtSocket?.close() }
        cmdSocket = null
        evtSocket = null
        cmdIn = null
        cmdOut = null
        evtIn = null
        evtOut = null
        eventThread = null
    }

    // ---------------------------------------------------------------- framing

    private fun sendPacket(out: OutputStream, type: Int, payload: ByteArray) {
        val header = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(payload.size + 8)
            .putInt(type)
            .array()
        out.write(header)
        if (payload.isNotEmpty()) out.write(payload)
        out.flush()
    }

    private fun readPacket(input: InputStream): Pair<Int, ByteArray> {
        val header = ByteArray(8)
        readFully(input, header, 8)
        val length = le32(header, 0)
        val type = le32(header, 4)
        if (length < 8 || length > 256 * 1024 * 1024) {
            throw IOException("Invalid PTP/IP packet length $length")
        }
        val payload = ByteArray(length - 8)
        if (payload.isNotEmpty()) readFully(input, payload, payload.size)
        return type to payload
    }

    private fun readFully(input: InputStream, buf: ByteArray, len: Int) {
        var read = 0
        while (read < len) {
            val n = input.read(buf, read, len - read)
            if (n < 0) throw IOException("Unexpected end of stream")
            read += n
        }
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
        var end = data.size
        for (i in data.size - 2 downTo start) {
            if (data[i] == 0xFF.toByte() && data[i + 1] == 0xD9.toByte()) {
                end = i + 2
                break
            }
        }
        return data.copyOfRange(start, end)
    }

    companion object {
        const val SESSION_ID = 1
        const val UNKNOWN_PARENT = -1 // 0xFFFFFFFF
        private const val SETTLE_AFTER_CONNECT_MS = 350L

        /** Fixed initiator GUID used by Nikon's own app; bodies treat it as a known host. */
        val NIKON_GUID = byteArrayOf(
            0x00, 0x11, 0x22, 0x33, 0x44, 0x55, 0x66, 0x77,
            0x88.toByte(), 0x99.toByte(), 0xAA.toByte(), 0xBB.toByte(),
            0xCC.toByte(), 0xDD.toByte(), 0xEE.toByte(), 0xFF.toByte(),
        )

        fun newGuid(): ByteArray = NIKON_GUID.copyOf()

        private fun le16(b: ByteArray, o: Int): Int =
            (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8)

        private fun le32(b: ByteArray, o: Int): Int =
            (b[o].toInt() and 0xFF) or
                ((b[o + 1].toInt() and 0xFF) shl 8) or
                ((b[o + 2].toInt() and 0xFF) shl 16) or
                ((b[o + 3].toInt() and 0xFF) shl 24)

        private fun leInt(v: Int): ByteArray =
            ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(v).array()
    }
}

/** Kept separate so PtpReader can stay generic. */
private object PtpObjectInfoParser {
    fun deviceInfo(data: ByteArray): PtpDeviceInfo = PtpReader.parseDeviceInfo(data)
}

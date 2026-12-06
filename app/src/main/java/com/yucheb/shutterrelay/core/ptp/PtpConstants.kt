package com.yucheb.shutterrelay.core.ptp

/** PTP/IP packet types (ISO 15740 / CIPA DC-X005). */
object PtpIpType {
    const val INIT_COMMAND_REQUEST = 1
    const val INIT_COMMAND_ACK = 2
    const val INIT_EVENT_REQUEST = 3
    const val INIT_EVENT_ACK = 4
    const val INIT_FAIL = 5
    const val OPERATION_REQUEST = 6
    const val OPERATION_RESPONSE = 7
    const val EVENT = 8
    const val START_DATA = 9
    const val DATA = 10
    const val CANCEL = 11
    const val END_DATA = 12
    const val KEEPALIVE_REQUEST = 13
    const val KEEPALIVE_RESPONSE = 14
}

/** Standard PTP operation codes. */
object PtpOp {
    const val GET_DEVICE_INFO = 0x1001
    const val OPEN_SESSION = 0x1002
    const val CLOSE_SESSION = 0x1003
    const val GET_STORAGE_IDS = 0x1004
    const val GET_STORAGE_INFO = 0x1005
    const val GET_NUM_OBJECTS = 0x1006
    const val GET_OBJECT_HANDLES = 0x1007
    const val GET_OBJECT_INFO = 0x1008
    const val GET_OBJECT = 0x1009
    const val GET_THUMB = 0x100A
    const val DELETE_OBJECT = 0x100B
    const val SEND_OBJECT_INFO = 0x100C
    const val SEND_OBJECT = 0x100D
    const val GET_PARTIAL_OBJECT = 0x101B
    const val GET_DEVICE_PROP_DESC = 0x1014
    const val GET_DEVICE_PROP_VALUE = 0x1015
    const val SET_DEVICE_PROP_VALUE = 0x1016
    const val GET_PARTIAL_OBJECT_64 = 0x95C1
}

object PtpResp {
    const val OK = 0x2001
    const val GENERAL_ERROR = 0x2002
    const val SESSION_NOT_OPEN = 0x2003
    const val INVALID_TRANSACTION_ID = 0x2004
    const val OPERATION_NOT_SUPPORTED = 0x2005
    const val PARAMETER_NOT_SUPPORTED = 0x2006
    const val INCOMPLETE_TRANSFER = 0x2007
    const val INVALID_STORAGE_ID = 0x2008
    const val INVALID_OBJECT_HANDLE = 0x2009
    const val DEVICE_PROP_NOT_SUPPORTED = 0x200A
    const val INVALID_OBJECT_FORMAT_CODE = 0x200B
    const val STORE_FULL = 0x200C
    const val OBJECT_WRITE_PROTECTED = 0x200D
    const val STORE_READ_ONLY = 0x200E
    const val ACCESS_DENIED = 0x200F
    const val NO_THUMBNAIL_PRESENT = 0x2010
    const val DEVICE_BUSY = 0x2019
    const val INVALID_PARENT_OBJECT = 0x201A
    const val INVALID_DEVICE_PROP_VALUE = 0x201B
    const val INVALID_PARAMETER = 0x201C
    const val SESSION_ALREADY_OPEN = 0x201E
    const val TRANSACTION_CANCELLED = 0x201F
    const val DESTINATION_UNSUPPORTED = 0x2020
}

object PtpFormat {
    const val UNDEFINED = 0x3000
    const val ASSOCIATION = 0x3001
    const val SCRIPT = 0x3002
    const val EXECUTABLE = 0x3003
    const val TEXT = 0x3004
    const val HTML = 0x3005
    const val DPOF = 0x3006
    const val AIFF = 0x3007
    const val WAV = 0x3008
    const val MP3 = 0x3009
    const val AVI = 0x300A
    const val MPEG = 0x300B
    const val ASF = 0x300C
    const val MOV = 0x300D
    const val MP4 = 0x300E
    const val JPEG = 0x3801
    const val TIFF = 0x380D
    const val PNG = 0x380B
    const val HEIF = 0x3811
    const val NEF = 0xB101 // Nikon RAW
    const val NRW = 0xB102
}

object PtpEventCode {
    const val OBJECT_ADDED = 0x4002
    const val OBJECT_REMOVED = 0x4003
    const val DEVICE_PROP_CHANGED = 0x4006
    const val CAPTURE_COMPLETE = 0x400D
    const val STORE_ADDED = 0x4004
    const val STORE_REMOVED = 0x4005
}

/** Nikon vendor operation codes used by Z-series bodies. */
object NikonOp {
    const val GET_EVENT = 0x90C7
    const val DEVICE_READY = 0x90C8
    const val AF_DRIVE = 0x90C1
    const val CHANGE_AF_AREA = 0x9205
    const val START_LIVEVIEW = 0x9201
    const val END_LIVEVIEW = 0x9202
    const val GET_LIVEVIEW_IMAGE = 0x9203
    const val GET_LIVEVIEW_IMAGE_EX = 0x9428
    const val CHANGE_CAMERA_MODE = 0x90C2
    const val CHANGE_APPLICATION_MODE = 0x9435
    const val INITIATE_CAPTURE = 0x9207
    const val START_MOVIE = 0x920A
    const val END_MOVIE = 0x920B
    const val INITIATE_CAPTURE_SDRAM = 0x90C0
    const val LARGE_THUMB = 0x90C4
    const val DELETE_SDRAM_IMAGE = 0x90C3
    const val GET_SEND_QUEUE = 0x9408
    const val LOCK_SEND_QUEUE = 0x9407
    const val START_PAIRING = 0x9439
    const val GET_PAIR_CODE = 0x952B
    const val CONFIRM_PAIRING = 0x935A
}

/** Nikon vendor device properties. */
object NikonProp {
    const val LIVE_VIEW_SELECTOR = 0xD1A6
    const val LIVE_VIEW_SIZE = 0xD1AC
    const val LIVE_VIEW_COMPRESSION = 0xD1BC
    const val LIVE_VIEW_STATUS = 0xD1B8
    const val LIVE_VIEW_IMAGE_STATUS = 0xD1BB

    const val EXPOSURE_MODE = 0x500E
    const val APERTURE = 0x5007
    const val ISO = 0x500F
    const val SHUTTER_SPEED = 0x500D
    const val EXPOSURE_COMPENSATION = 0x5010
    const val WHITE_BALANCE = 0x5005
    const val DRIVE_MODE = 0x5013
    const val FOCAL_LENGTH = 0x5008

    const val AF_AREA_MODE = 0xD05D
    const val AF_MODE = 0xD061
    const val AF_AREA_POINT = 0xD08D
}

/** PTP data type codes. */
object PtpDataType {
    const val INT8 = 0x0001
    const val UINT8 = 0x0002
    const val INT16 = 0x0003
    const val UINT16 = 0x0004
    const val INT32 = 0x0005
    const val UINT32 = 0x0006
    const val INT64 = 0x0007
    const val UINT64 = 0x0008
    const val STRING = 0xFFFF
}

package com.yucheb.shutterrelay.core

import android.content.Context
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Tiny on-device diagnostic log so a failed camera connection can be inspected without adb. */
object Diag {
    private val lock = Any()
    private var file: File? = null

    fun init(context: Context) {
        file = File(context.filesDir, "diag.log")
    }

    fun log(tag: String, message: String) {
        Log.d("ShutterRelay", "$tag: $message")
        val f = file ?: return
        synchronized(lock) {
            runCatching {
                if (f.length() > 512 * 1024) f.writeText("")
                f.appendText("${now()} [$tag] $message\n")
            }
        }
    }

    fun read(): String = file?.takeIf { it.exists() }?.readText().orEmpty()

    fun clear() {
        runCatching { file?.writeText("") }
    }

    private fun now(): String =
        SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US).format(Date())
}

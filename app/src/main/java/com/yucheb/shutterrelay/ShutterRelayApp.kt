package com.yucheb.shutterrelay

import android.app.Application
import com.yucheb.shutterrelay.core.CameraRepository
import com.yucheb.shutterrelay.core.Diag

class ShutterRelayApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Diag.init(this)
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                Diag.log(
                    "CRASH",
                    "thread=${thread.name}\n${throwable.stackTraceToString()}",
                )
            }
            previous?.uncaughtException(thread, throwable)
        }
        // Touch the singleton early so settings/state are ready before the first screen.
        CameraRepository.get(this)
    }
}

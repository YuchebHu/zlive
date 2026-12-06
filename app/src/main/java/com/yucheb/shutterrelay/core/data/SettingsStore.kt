package com.yucheb.shutterrelay.core.data

import android.content.Context
import com.yucheb.shutterrelay.core.model.AppSettings

class SettingsStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("shutterrelay", Context.MODE_PRIVATE)

    fun load(): AppSettings = AppSettings(
        autoReceive = prefs.getBoolean("auto_receive", false),
        autoJpeg = prefs.getBoolean("auto_jpeg", true),
        autoRaw = prefs.getBoolean("auto_raw", true),
        autoVideo = prefs.getBoolean("auto_video", false),
        autoReceiveStorageId = prefs.getInt("auto_receive_storage", 0),
        allowRedownload = prefs.getBoolean("allow_redownload", false),
        chunkMb = prefs.getInt("chunk_mb", 8),
        keepScreenOn = prefs.getBoolean("keep_screen_on", true),
        lastHost = prefs.getString("last_host", "192.168.1.1") ?: "192.168.1.1",
        galleryLimit = prefs.getInt("gallery_limit", 300),
    )

    fun save(settings: AppSettings) {
        prefs.edit()
            .putBoolean("auto_receive", settings.autoReceive)
            .putBoolean("auto_jpeg", settings.autoJpeg)
            .putBoolean("auto_raw", settings.autoRaw)
            .putBoolean("auto_video", settings.autoVideo)
            .putInt("auto_receive_storage", settings.autoReceiveStorageId)
            .putBoolean("allow_redownload", settings.allowRedownload)
            .putInt("chunk_mb", settings.chunkMb)
            .putBoolean("keep_screen_on", settings.keepScreenOn)
            .putString("last_host", settings.lastHost)
            .putInt("gallery_limit", settings.galleryLimit)
            .apply()
    }

    fun guid(): ByteArray {
        // Nikon's own app uses a fixed initiator GUID; a random one is refused by some bodies.
        return com.yucheb.shutterrelay.core.ptp.PtpIpClient.NIKON_GUID
    }
}

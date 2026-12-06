package com.yucheb.shutterrelay.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import com.yucheb.shutterrelay.core.CameraRepository
import com.yucheb.shutterrelay.core.model.AppSettings
import com.yucheb.shutterrelay.core.model.MediaItem
import com.yucheb.shutterrelay.core.model.MediaKind

class AppViewModel(app: Application) : AndroidViewModel(app) {

    private val repo = CameraRepository.get(app)

    val connection = repo.connection
    val items = repo.items
    val transfers = repo.transfers
    val live = repo.live
    val loading = repo.loading
    val settings = repo.settings
    val messages = repo.messages
    val slots = repo.slots

    val wifiAvailable: Boolean get() = repo.isWifiAvailable

    fun wifiSummary(): String = repo.wifiSummary()

    fun connectWifi(host: String?) = repo.connectWifi(host)
    fun connectSta(host: String?) = repo.connectSta(host)
    fun connectUsb() = repo.connectUsb()
    fun disconnect() = repo.disconnect()
    fun refresh() = repo.refresh()
    fun refreshFilter(kind: MediaKind?) = repo.refreshFilter(kind)
    fun requestThumb(item: MediaItem) = repo.requestThumb(item)
    fun enqueue(items: List<MediaItem>) = repo.enqueue(items)
    fun cancelTransfer(id: String) = repo.cancelTransfer(id)
    fun cancelAll() = repo.cancelAll()
    fun clearHistory() = repo.clearHistory()
    suspend fun loadPreview(item: MediaItem): ByteArray? = repo.loadPreview(item)
    fun retryTransfer(id: String) = repo.retryTransfer(id)
    fun clearFinished() = repo.clearFinished()
    fun delete(items: List<MediaItem>) = repo.delete(items)
    fun startLiveView() = repo.startLiveView()
    fun setLiveViewMode(movieMode: Boolean) = repo.setLiveViewMode(movieMode)
    fun toggleMovie() = repo.toggleMovie()
    fun stopLiveView() = repo.stopLiveView()
    fun capture() = repo.capture()
    fun af() = repo.af()
    fun tapFocus(x: Float, y: Float) = repo.tapFocus(x, y)
    fun trySinglePointAf() = repo.trySinglePointAf()
    fun setExposureMode(raw: Int) = repo.setExposureMode(raw)
    fun setWhiteBalance(raw: Int) = repo.setWhiteBalance(raw)
    fun stepAperture(delta: Int) = repo.stepAperture(delta)
    fun stepIso(delta: Int) = repo.stepIso(delta)
    fun stepEv(delta: Int) = repo.stepEv(delta)
    fun stepWhiteBalance(delta: Int) = repo.stepWhiteBalance(delta)
    fun updateSettings(transform: (AppSettings) -> AppSettings) = repo.updateSettings(transform)
}

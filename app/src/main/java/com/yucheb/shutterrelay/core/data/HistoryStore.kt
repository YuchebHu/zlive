package com.yucheb.shutterrelay.core.data

import android.content.Context
import com.yucheb.shutterrelay.core.model.MediaItem

/**
 * Persistent fingerprint index of files already saved to the phone.
 * Fingerprint intentionally uses stable fields (name/size/capture date) instead of PTP handles,
 * because handles change when the camera restarts or the card is reinserted.
 */
class HistoryStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("history", Context.MODE_PRIVATE)
    private val lock = Any()

    fun fingerprint(item: MediaItem): String =
        "${item.name.lowercase()}|${item.size}|${item.date}"

    fun contains(item: MediaItem): Boolean = synchronized(lock) {
        prefs.getStringSet(KEY_DONE, emptySet())?.contains(fingerprint(item)) == true
    }

    fun mark(item: MediaItem) {
        synchronized(lock) {
            val set = (prefs.getStringSet(KEY_DONE, emptySet()) ?: emptySet()).toMutableSet()
            if (set.add(fingerprint(item))) {
                prefs.edit().putStringSet(KEY_DONE, set).apply()
            }
        }
    }

    fun clear() {
        synchronized(lock) { prefs.edit().remove(KEY_DONE).apply() }
    }

    fun count(): Int = synchronized(lock) {
        prefs.getStringSet(KEY_DONE, emptySet())?.size ?: 0
    }

    private companion object {
        const val KEY_DONE = "downloaded"
    }
}

package com.aquanode.music.library

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * How often each file was started in this app: every start counts, however
 * short, and every time a repeating song begins again counts once more.
 * Kept only on the phone.
 */
class PlayCounts(context: Context) {
    private val prefs: SharedPreferences = context.getSharedPreferences("play_counts", Context.MODE_PRIVATE)
    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version

    fun count(path: String): Int = prefs.getInt(path, 0)

    fun increment(path: String) {
        prefs.edit().putInt(path, count(path) + 1).apply()
        _version.value += 1
    }
}

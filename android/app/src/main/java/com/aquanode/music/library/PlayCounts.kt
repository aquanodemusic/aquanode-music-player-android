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

    // ---- the songs played last, newest first: at most RECENT_KEEP, each once --------------------------
    // Only a list of the songs' paths, kept on the phone; flushing it forgets the list, never a song.
    private val recentPrefs: SharedPreferences = context.getSharedPreferences("recent_played", Context.MODE_PRIVATE)

    fun recent(): List<String> = (recentPrefs.getString("list", "") ?: "").split('\n').filter { it.isNotEmpty() }

    fun touchRecent(path: String) {
        val list = listOf(path) + recent().filter { it != path }
        recentPrefs.edit().putString("list", list.take(RECENT_KEEP).joinToString("\n")).apply()
        _version.value += 1
    }

    fun flushRecent() {
        recentPrefs.edit().remove("list").apply()
        _version.value += 1
    }

    companion object { const val RECENT_KEEP = 100 }
}

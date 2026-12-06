package com.aquanode.music.ui

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** which cards are folded away (kept between launches) */
object Collapse {
    private var prefs: SharedPreferences? = null
    private val state = mutableStateMapOf<String, Boolean>()

    fun init(context: Context) {
        prefs = context.getSharedPreferences("collapsed", Context.MODE_PRIVATE).also { p ->
            p.all.forEach { (k, v) -> if (v is Boolean) state[k] = v }
        }
        // the global cards (Resample, Loop Interval, Scratch, Granulator) start folded at every launch
        for (k in startFolded) state[k] = true
    }

    private val startFolded = listOf("resample", "interval", "scratch", "granular")

    fun collapsed(key: String) = state[key] ?: false

    fun toggle(key: String) {
        val v = !collapsed(key)
        state[key] = v
        prefs?.edit()?.putBoolean(key, v)?.apply()
    }
}

/** the "v": show or fold away a card's knobs */
@Composable
fun CollapseChevron(key: String, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    val c = Collapse.collapsed(key)
    IconButton(onClick = { Collapse.toggle(key) }, modifier = modifier.size(36.dp)) {
        Icon(if (c) Icons.Default.ExpandMore else Icons.Default.ExpandLess, if (c) "Show the knobs" else "Fold the knobs away", tint = p.textDim)
    }
}

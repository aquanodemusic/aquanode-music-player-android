package com.aquanode.music.fx

import com.aquanode.music.ui.safeRound
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.pow
import org.json.JSONArray

enum class ParamKind { ROTARY, STEPPED, COMBO, BUTTON, HBAR }

/** One control of an Aquanode Modular module, as its descriptor describes it. */
data class FxParam(
    val index: Int,
    val id: String,
    val label: String,
    val kind: ParamKind,
    val min: Float,
    val max: Float,
    val def: Float,
    val log: Boolean,
    val interval: Float,
    val unit: String,
    val row: Int,
    val hidden: Boolean,
    val choices: List<String>,
    val visId: String?,
    val visEq: Float,
    val visFrom: Boolean,
    val vis2Id: String?,
    val vis2Eq: Float,
    val target: Boolean = false,   // an Automation Lane may drive it
    val skew: Float = 1f,          // a plugin knob's skew (JUCE's NormalisableRange)
) {
    val isChoice get() = kind == ParamKind.COMBO || kind == ParamKind.STEPPED
    /** a list too long for a menu (for example, the delays' note values): drawn as a knob */
    val isLongList get() = isChoice && choices.size > 24

    /** knob travel 0..1 -> value */
    fun fromNorm(n: Float): Float {
        val t = n.coerceIn(0f, 1f)
        var v = if (log && min > 0f && max > min) (min * (max / min).toDouble().pow(t.toDouble())).toFloat()
                else if (skew != 1f && t > 0f) min + (max - min) * Math.exp(Math.log(t.toDouble()) / skew).toFloat()
                else min + (max - min) * t
        if (interval > 0f) v = (min + ((v - min) / interval).safeRound() * interval)
        if (isChoice) v = v.safeRound().toFloat()
        return v.coerceIn(min, max)
    }

    fun toNorm(v: Float): Float {
        if (max <= min) return 0f
        if (log && min > 0f) return (ln(v.coerceAtLeast(min) / min) / ln(max / min)).coerceIn(0f, 1f)
        val prop = ((v - min) / (max - min)).coerceIn(0f, 1f)
        return if (skew != 1f && prop > 0f) Math.exp(Math.log(prop.toDouble()) * skew).toFloat().coerceIn(0f, 1f) else prop
    }

    fun format(v: Float): String {
        if (isChoice) return choices.getOrNull(v.safeRound()) ?: v.safeRound().toString()
        if (unit == "Hz" && abs(v) >= 1000f) return String.format("%.2f kHz", v / 1000f)
        if (unit == "ms" && abs(v) >= 1000f) return String.format("%.2f s", v / 1000f)
        val a = abs(v)
        val num = when {
            interval >= 1f -> v.safeRound().toString()
            a >= 100f -> v.safeRound().toString()
            a >= 10f -> String.format("%.1f", v)
            a >= 1f -> String.format("%.2f", v)
            a == 0f -> "0"
            else -> String.format("%.3f", v)
        }
        return if (unit.isEmpty()) num else "$num $unit"
    }
}

data class FxModule(
    val typeId: String,
    val name: String,
    val group: String,
    val description: String,
    val params: List<FxParam>,
    val curve: Boolean,
    val curveDefault: Float,
    val matrix: String?,          // "spq" or "sine"
    val scales: List<String>,     // the Sine Retuner's scale stamps
    val viewer: String?,          // "waveform", "periodogram", "spectrogram"
    val slotOnly: Int = -1,       // the one slot it may go in (Automation Lanes: 0, Record: 4)
) {
    fun param(id: String) = params.firstOrNull { it.id == id }
}

object FxCatalog {
    lateinit var modules: List<FxModule>
        private set
    val byType: Map<String, FxModule> by lazy { modules.associateBy { it.typeId } }
    val groups: List<Pair<String, List<FxModule>>> by lazy {
        modules.groupBy { it.group }.toList()
    }

    fun load(json: String) {
        val arr = JSONArray(json)
        modules = (0 until arr.length()).map { i ->
            val m = arr.getJSONObject(i)
            val ps = m.getJSONArray("params")
            val params = (0 until ps.length()).map { k ->
                val p = ps.getJSONObject(k)
                val ch = p.optJSONArray("choices")
                FxParam(
                    index = k,
                    id = p.getString("id"),
                    label = p.getString("label"),
                    kind = when (p.getString("type")) {
                        "stepped" -> ParamKind.STEPPED
                        "combo" -> ParamKind.COMBO
                        "button" -> ParamKind.BUTTON
                        "hbar" -> ParamKind.HBAR
                        else -> ParamKind.ROTARY
                    },
                    min = p.getDouble("min").toFloat(),
                    max = p.getDouble("max").toFloat(),
                    def = p.getDouble("def").toFloat(),
                    log = p.optBoolean("log"),
                    interval = p.optDouble("interval", 0.0).toFloat(),
                    unit = p.optString("unit"),
                    row = p.optInt("row"),
                    hidden = p.optBoolean("hidden"),
                    choices = if (ch == null) emptyList() else (0 until ch.length()).map { ch.getString(it) },
                    visId = p.optString("visId").ifEmpty { null },
                    visEq = p.optDouble("visEq", 0.0).toFloat(),
                    visFrom = p.optBoolean("visFrom"),
                    vis2Id = p.optString("vis2Id").ifEmpty { null },
                    vis2Eq = p.optDouble("vis2Eq", 0.0).toFloat(),
                    target = p.optBoolean("target"),
                    skew = p.optDouble("skew", 1.0).toFloat(),
                )
            }
            val sc = m.optJSONArray("scales")
            FxModule(
                typeId = m.getString("typeId"),
                name = m.getString("name"),
                group = m.getString("group"),
                description = m.optString("description"),
                params = params,
                curve = m.optBoolean("curve"),
                curveDefault = m.optDouble("curveDefault", 0.5).toFloat(),
                matrix = m.optString("matrix").ifEmpty { null },
                scales = if (sc == null) emptyList() else (0 until sc.length()).map { sc.getString(it) },
                viewer = m.optString("viewer").ifEmpty { null },
                slotOnly = m.optInt("slotOnly", -1),
            )
        }
    }
}

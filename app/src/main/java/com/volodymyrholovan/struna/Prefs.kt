package com.volodymyrholovan.struna

import android.content.Context
import android.content.SharedPreferences
import com.volodymyrholovan.struna.music.Instrument
import com.volodymyrholovan.struna.music.Instruments
import com.volodymyrholovan.struna.music.Notes
import com.volodymyrholovan.struna.music.Tuning
import org.json.JSONArray
import org.json.JSONObject

class Prefs(ctx: Context) {
    private val sp: SharedPreferences = ctx.getSharedPreferences("struna", Context.MODE_PRIVATE)

    var instrumentId: String
        get() = sp.getString("instrument", Instruments.GUITAR6.id)!!
        set(v) = sp.edit().putString("instrument", v).apply()

    val instrument: Instrument get() = Instruments.byId(instrumentId)

    /** Tuning key: "p:<index>" for preset, "c:<index>" for custom. */
    fun tuningKey(inst: Instrument): String = sp.getString("tuning_${inst.id}", "p:0")!!
    fun setTuningKey(inst: Instrument, key: String) = sp.edit().putString("tuning_${inst.id}", key).apply()

    fun currentTuning(inst: Instrument = instrument): Tuning {
        val key = tuningKey(inst)
        val idx = key.substringAfter(':').toIntOrNull() ?: 0
        return if (key.startsWith("c:")) customTunings(inst).getOrNull(idx) ?: inst.defaultTuning
        else inst.tunings.getOrNull(idx) ?: inst.defaultTuning
    }

    fun customTunings(inst: Instrument): List<Tuning> {
        val raw = sp.getString("custom_${inst.id}", null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                val n = o.getJSONArray("notes")
                Tuning(o.getString("name"), (0 until n.length()).map { n.getInt(it) }, custom = true)
            }.filter { it.notes.size == inst.strings }
        } catch (e: Exception) { emptyList() }
    }

    fun saveCustomTunings(inst: Instrument, list: List<Tuning>) {
        val arr = JSONArray()
        list.forEach { t ->
            arr.put(JSONObject().put("name", t.name).put("notes", JSONArray(t.notes)))
        }
        sp.edit().putString("custom_${inst.id}", arr.toString()).apply()
    }

    var a4: Int
        get() = sp.getInt("a4", 440)
        set(v) { sp.edit().putInt("a4", v).apply(); Notes.a4 = v.toDouble() }

    var noteStyle: Int
        get() = sp.getInt("note_style", 0)
        set(v) { sp.edit().putInt("note_style", v).apply(); Notes.style = v }

    var invertPegs: Boolean
        get() = sp.getBoolean("invert_pegs", false)
        set(v) = sp.edit().putBoolean("invert_pegs", v).apply()

    var tolerance: Int
        get() = sp.getInt("tolerance", 3)
        set(v) = sp.edit().putInt("tolerance", v).apply()

    var autoUpdate: Boolean
        get() = sp.getBoolean("auto_update", true)
        set(v) = sp.edit().putBoolean("auto_update", v).apply()

    var vibrate: Boolean
        get() = sp.getBoolean("vibrate", true)
        set(v) = sp.edit().putBoolean("vibrate", v).apply()

    var metronomeBpm: Int
        get() = sp.getInt("bpm", 100)
        set(v) = sp.edit().putInt("bpm", v).apply()

    var metronomeBeats: Int
        get() = sp.getInt("beats", 4)
        set(v) = sp.edit().putInt("beats", v).apply()

    var leftHanded: Boolean
        get() = sp.getBoolean("left_handed", false)
        set(v) = sp.edit().putBoolean("left_handed", v).apply()

    fun applyGlobals() {
        Notes.a4 = a4.toDouble()
        Notes.style = noteStyle
    }
}

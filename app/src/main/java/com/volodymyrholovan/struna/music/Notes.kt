package com.volodymyrholovan.struna.music

import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.roundToInt

/** Note naming and MIDI <-> frequency helpers. MIDI 69 = A4. */
object Notes {
    val SHARP = arrayOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")
    val FLAT = arrayOf("C", "Db", "D", "Eb", "E", "F", "Gb", "G", "Ab", "A", "Bb", "B")
    val SOLFEGE = arrayOf("До", "До#", "Ре", "Ре#", "Мі", "Фа", "Фа#", "Соль", "Соль#", "Ля", "Ля#", "Сі")

    /** 0 = letters with sharps, 1 = letters with flats, 2 = solfège (До Ре Мі). */
    @Volatile var style: Int = 0

    @Volatile var a4: Double = 440.0

    fun pcName(pc: Int, st: Int = style): String {
        val i = ((pc % 12) + 12) % 12
        return when (st) {
            1 -> FLAT[i]
            2 -> SOLFEGE[i]
            else -> SHARP[i]
        }
    }

    fun name(midi: Int, st: Int = style): String = pcName(midi, st)

    fun nameWithOctave(midi: Int, st: Int = style): String = pcName(midi, st) + (midi / 12 - 1)

    fun freq(midi: Double, a: Double = a4): Double = a * 2.0.pow((midi - 69.0) / 12.0)
    fun freq(midi: Int, a: Double = a4): Double = freq(midi.toDouble(), a)

    fun midiOf(freq: Double, a: Double = a4): Double = 69.0 + 12.0 * log2(freq / a)

    fun cents(freq: Double, targetMidi: Int, a: Double = a4): Double =
        1200.0 * log2(freq / freq(targetMidi, a))

    fun nearestMidi(freq: Double, a: Double = a4): Int = midiOf(freq, a).roundToInt()

    /** Parses "E2", "F#3", "Bb1" into MIDI. Returns null if invalid. */
    fun parse(s: String): Int? {
        val m = Regex("^([A-Ga-g])([#b]?)(-?\\d)$").find(s.trim()) ?: return null
        val base = when (m.groupValues[1].uppercase()) {
            "C" -> 0; "D" -> 2; "E" -> 4; "F" -> 5; "G" -> 7; "A" -> 9; else -> 11
        }
        val acc = when (m.groupValues[2]) { "#" -> 1; "b" -> -1; else -> 0 }
        val oct = m.groupValues[3].toInt()
        return (oct + 1) * 12 + base + acc
    }
}

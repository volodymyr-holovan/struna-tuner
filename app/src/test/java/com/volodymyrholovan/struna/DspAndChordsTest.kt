package com.volodymyrholovan.struna

import com.volodymyrholovan.struna.audio.ChromaExtractor
import com.volodymyrholovan.struna.audio.PitchDetector
import com.volodymyrholovan.struna.music.ChordMatcher
import com.volodymyrholovan.struna.music.ChordVoicer
import com.volodymyrholovan.struna.music.Chords
import com.volodymyrholovan.struna.music.Instruments
import com.volodymyrholovan.struna.music.Notes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin

class DspAndChordsTest {
    private val sr = 44100

    /** Guitar-like tone: fundamental plus decaying harmonics and a little noise. */
    private fun tone(freqs: List<Double>, n: Int, seed: Long = 1): FloatArray {
        val rnd = Random(seed)
        return FloatArray(n) { i ->
            val t = i.toDouble() / sr
            var v = 0.0
            for (f in freqs) for (h in 1..6) v += sin(2 * PI * f * h * t + h) * (1.0 / h) * exp(-t * 1.5)
            (v * 0.2 / freqs.size + rnd.nextGaussian() * 0.002).toFloat()
        }
    }

    @Test fun pitchOfEveryGuitarAndBassString() {
        val det = PitchDetector(sr, 4096)
        val strings = Instruments.GUITAR6.defaultTuning.notes + Instruments.BASS5.defaultTuning.notes + Instruments.UKULELE.defaultTuning.notes
        for (m in strings) {
            val f = Notes.freq(m)
            val r = det.detect(tone(listOf(f * 1.01), 4096))!!
            val cents = Notes.cents(r.freq, m)
            assertTrue("MIDI $m: got ${r.freq} Hz for ${f * 1.01} ($cents c)", abs(cents - 17.2) < 3.0)
        }
    }

    /** Like a phone mic: weak fundamental, strong 2nd/3rd harmonics, very quiet, with noise. */
    private fun phoneTone(f: Double, n: Int, gain: Double, noise: Double, seed: Long = 3): FloatArray {
        val rnd = Random(seed)
        val amps = doubleArrayOf(0.08, 1.0, 0.7, 0.45, 0.3, 0.2, 0.12)
        return FloatArray(n) { i ->
            val t = i.toDouble() / sr
            var v = 0.0
            for (h in amps.indices) v += sin(2 * PI * f * (h + 1) * t + h * 0.7) * amps[h]
            (v * gain + rnd.nextGaussian() * noise).toFloat()
        }
    }

    @Test fun quietStringsWithWeakFundamentalAreRead() {
        val det = PitchDetector(sr, 4096)
        val low = PitchDetector(sr, 8192)
        val strings = Instruments.GUITAR6.defaultTuning.notes + Instruments.BASS4.defaultTuning.notes
        for (m in strings) {
            val f = Notes.freq(m) * 0.995 // -8.7 cents
            val d = if (f < 110) low else d4(det)
            val r = d.detect(phoneTone(f, 8192, gain = 0.002, noise = 0.0006))
            assertTrue("MIDI $m: nothing detected", r != null)
            val cents = Notes.cents(r!!.freq, m)
            assertTrue("MIDI $m: got ${r.freq} Hz (${"%.1f".format(cents)} c), clarity ${r.clarity}", abs(cents + 8.7) < 4.0)
            assertTrue("MIDI $m: clarity ${r.clarity}", r.clarity > 0.62)
        }
    }

    private fun d4(d: PitchDetector) = d

    @Test fun cMajorOpenShapeComesFirstOnStandardGuitar() {
        val vs = ChordVoicer.voicings(Instruments.GUITAR6.defaultTuning.notes, 0, Chords.QUALITIES[0])
        assertTrue(vs.isNotEmpty())
        val labels = vs.map { it.label() }
        println("C: $labels")
        assertTrue(labels.contains("x32010"))
        assertEquals("x32010", labels.first())
    }

    @Test fun commonOpenChordsAreFound() {
        val t = Instruments.GUITAR6.defaultTuning.notes
        fun has(root: Int, suffix: String, shape: String) {
            val labels = ChordVoicer.voicings(t, root, Chords.qualityBySuffix(suffix)!!).map { it.label() }
            println("${Notes.pcName(root)}$suffix: $labels")
            assertTrue("${Notes.pcName(root)}$suffix should contain $shape, got $labels", labels.contains(shape))
        }
        has(7, "", "320003")
        has(2, "", "xx0232")
        has(4, "m", "022000")
        has(9, "m", "x02210")
        has(9, "7", "x02020")
        has(5, "", "133211")
    }

    @Test fun ukuleleAndBassVoicings() {
        val uke = ChordVoicer.voicings(Instruments.UKULELE.defaultTuning.notes, 0, Chords.QUALITIES[0], 12)
        println("Uke C: ${uke.map { it.label() }}")
        assertTrue(uke.map { it.label() }.contains("0003"))
        val g7 = ChordVoicer.voicings(Instruments.GUITAR7.defaultTuning.notes, 4, Chords.QUALITIES[1])
        assertTrue(g7.isNotEmpty())
    }

    @Test fun recognisesChordsFromAudio() {
        val ex = ChromaExtractor(sr, 8192)
        fun check(midis: List<Int>, expected: String) {
            val chroma = ex.extract(tone(midis.map { Notes.freq(it) }, 8192))!!
            val best = ChordMatcher.match(chroma, ex.bassPc).first()
            println("$expected -> ${best.name} (${"%.2f".format(best.score)})")
            assertEquals(expected, best.name)
        }
        check(listOf(48, 52, 55, 60, 64), "C")          // C E G C E
        check(listOf(45, 52, 57, 60, 64), "Am")         // A E A C E
        check(listOf(43, 47, 50, 55, 59, 67), "G")      // G B D G B G
        check(listOf(50, 57, 62, 66), "D")
        check(listOf(40, 47, 52, 55, 59, 64), "Em")
        check(listOf(45, 52, 55, 61, 64), "A7")         // A E G C# E
        check(listOf(60, 64, 67, 71), "Cmaj7")          // piano voicing
    }
}

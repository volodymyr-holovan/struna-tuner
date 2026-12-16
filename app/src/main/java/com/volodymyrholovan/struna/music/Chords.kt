package com.volodymyrholovan.struna.music

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * @param intervals semitones above the root; the first is always 0.
 * @param optional intervals that may be left out of a voicing (usually the fifth).
 * @param detect whether this quality takes part in chord recognition.
 */
data class ChordQuality(
    val suffix: String,
    val title: String,
    val intervals: List<Int>,
    val optional: Set<Int> = emptySet(),
    val detect: Boolean = true,
    /** Small penalty in recognition so simple chords win over extended ones on ambiguous input. */
    val complexity: Double = 0.0,
)

object Chords {
    val QUALITIES = listOf(
        ChordQuality("", "мажор", listOf(0, 4, 7)),
        ChordQuality("m", "мінор", listOf(0, 3, 7)),
        ChordQuality("7", "домінантсептакорд", listOf(0, 4, 7, 10), setOf(7), complexity = 0.03),
        ChordQuality("maj7", "великий мажорний септакорд", listOf(0, 4, 7, 11), setOf(7), complexity = 0.03),
        ChordQuality("m7", "малий мінорний септакорд", listOf(0, 3, 7, 10), setOf(7), complexity = 0.03),
        ChordQuality("sus2", "із секундою замість терції", listOf(0, 2, 7), complexity = 0.02),
        ChordQuality("sus4", "із квартою замість терції", listOf(0, 5, 7), complexity = 0.02),
        ChordQuality("5", "квінта (пауер-акорд)", listOf(0, 7), complexity = 0.0),
        ChordQuality("6", "секстакорд", listOf(0, 4, 7, 9), setOf(7), complexity = 0.05),
        ChordQuality("m6", "мінорний секстакорд", listOf(0, 3, 7, 9), setOf(7), complexity = 0.05),
        ChordQuality("add9", "з доданою ноною", listOf(0, 4, 7, 2), setOf(7), complexity = 0.05),
        ChordQuality("madd9", "мінор з доданою ноною", listOf(0, 3, 7, 2), setOf(7), complexity = 0.05),
        ChordQuality("9", "нонакорд", listOf(0, 4, 7, 10, 2), setOf(7), complexity = 0.07),
        ChordQuality("maj9", "великий нонакорд", listOf(0, 4, 7, 11, 2), setOf(7), complexity = 0.07),
        ChordQuality("m9", "мінорний нонакорд", listOf(0, 3, 7, 10, 2), setOf(7), complexity = 0.07),
        ChordQuality("7sus4", "септакорд із квартою", listOf(0, 5, 7, 10), setOf(7), complexity = 0.05),
        ChordQuality("dim", "зменшений", listOf(0, 3, 6), complexity = 0.03),
        ChordQuality("dim7", "зменшений септакорд", listOf(0, 3, 6, 9), complexity = 0.05),
        ChordQuality("m7b5", "напівзменшений", listOf(0, 3, 6, 10), complexity = 0.05),
        ChordQuality("aug", "збільшений", listOf(0, 4, 8), complexity = 0.04),
        ChordQuality("mMaj7", "мінорний з великою септимою", listOf(0, 3, 7, 11), setOf(7), complexity = 0.08),
        ChordQuality("7#9", "септакорд з підвищеною ноною", listOf(0, 4, 7, 10, 3), setOf(7), detect = false),
        ChordQuality("13", "терцдецимакорд", listOf(0, 4, 10, 9), detect = false),
    )

    fun name(root: Int, q: ChordQuality): String = Notes.pcName(root) + q.suffix

    fun qualityBySuffix(s: String): ChordQuality? = QUALITIES.firstOrNull { it.suffix == s }
}

/** One way to hold a chord: fret per string (-1 = muted, 0 = open), from the thickest string. */
data class Voicing(val frets: IntArray, val fingers: IntArray, val barreFret: Int, val barreFrom: Int, val barreTo: Int) {
    val minFret: Int get() = frets.filter { it > 0 }.minOrNull() ?: 0
    val maxFret: Int get() = frets.maxOrNull() ?: 0
    fun key(): String = frets.joinToString(",")
    fun label(): String = frets.joinToString("") { if (it < 0) "x" else if (it > 9) "($it)" else it.toString() }
}

object ChordVoicer {
    private const val SPAN = 3 // max distance between lowest and highest fretted fret
    private val SPAN_COST = doubleArrayOf(0.0, 0.3, 0.9, 2.2)

    /** Generates playable voicings, best first-position shapes first, then ordered up the neck. */
    fun voicings(tuning: List<Int>, root: Int, q: ChordQuality, maxFrets: Int = 15, limit: Int = 12): List<Voicing> {
        val n = tuning.size
        if (n == 0) return emptyList()
        val tones = q.intervals.map { (root + it) % 12 }.toSet()
        val required = q.intervals.filter { it !in q.optional }.map { (root + it) % 12 }.toSet()
        val ascending = (1 until n).all { tuning[it] >= tuning[it - 1] }
        val minSounding = when {
            n >= 6 -> 4
            n == 5 -> 4
            n == 4 -> 3
            else -> n
        }.coerceAtMost(max(q.intervals.size - q.optional.size, n.coerceAtMost(3)))
            .coerceAtLeast(min(n, 3))

        val found = HashMap<String, Pair<Voicing, Double>>()
        val cur = IntArray(n)

        for (base in 1..max(1, maxFrets - SPAN)) {
            // Options per string within this window.
            val opts = Array(n) { s ->
                val list = ArrayList<Int>(5)
                list.add(-1)
                if ((tuning[s] % 12) in tones) list.add(0)
                for (f in base..min(maxFrets, base + SPAN)) if (((tuning[s] + f) % 12) in tones) list.add(f)
                list.toIntArray()
            }
            fun dfs(s: Int) {
                if (s == n) {
                    evaluate(tuning, cur, root, tones, required, ascending, minSounding)?.let { (v, score) ->
                        val k = v.key()
                        val old = found[k]
                        if (old == null || old.second > score) found[k] = v to score
                    }
                    return
                }
                for (f in opts[s]) {
                    // Mutes only on the bass side: once a string sounds, no later mute.
                    if (f == -1 && s > 0 && cur[s - 1] != -1) continue
                    cur[s] = f
                    dfs(s + 1)
                }
            }
            dfs(0)
        }
        // Greedy pick with diversity: skip shapes that differ from a chosen one by a single string.
        val best = ArrayList<Voicing>()
        for ((v, _) in found.values.sortedBy { it.second }) {
            if (best.size >= limit) break
            val near = best.any { b -> (0 until n).count { b.frets[it] != v.frets[it] } <= 1 }
            if (!near) best.add(v)
        }
        return best.sortedWith(compareBy({ it.minFret.coerceAtLeast(if (it.frets.any { f -> f == 0 }) 0 else 1) }, { it.maxFret }))
    }

    private fun evaluate(
        tuning: List<Int>, frets: IntArray, root: Int, tones: Set<Int>, required: Set<Int>,
        ascending: Boolean, minSounding: Int,
    ): Pair<Voicing, Double>? {
        val n = frets.size
        var sounding = 0
        var mutes = 0
        val present = HashSet<Int>()
        var lowestPitch = Int.MAX_VALUE
        var lowestPc = -1
        var minF = Int.MAX_VALUE
        var maxF = 0
        var opens = 0
        for (s in 0 until n) {
            val f = frets[s]
            if (f < 0) { mutes++; continue }
            sounding++
            val p = tuning[s] + f
            present.add(p % 12)
            if (p < lowestPitch) { lowestPitch = p; lowestPc = p % 12 }
            if (f > 0) { minF = min(minF, f); maxF = max(maxF, f) } else opens++
        }
        if (sounding < minSounding) return null
        if (!present.containsAll(required)) return null
        if (ascending) {
            if (lowestPc != root) return null
        } else if (root !in present) return null
        if (minF != Int.MAX_VALUE && maxF - minF > SPAN) return null

        // Finger assignment with an optional index-finger barre at the lowest fretted fret.
        val fingers = IntArray(n)
        var barreFret = 0; var barreFrom = -1; var barreTo = -1
        val fretted = (0 until n).filter { frets[it] > 0 }
        if (fretted.isEmpty()) {
            return Voicing(frets.clone(), fingers, 0, -1, -1) to scoreOf(0, mutes, 0, 0, sounding, opens, tones.size - present.size)
        }
        val atMin = fretted.filter { frets[it] == minF }
        var fingerCount: Int
        if (atMin.size >= 2) {
            val a = atMin.first(); val b = atMin.last()
            val canBarre = (a..b).all { frets[it] >= minF }
            if (canBarre) {
                barreFret = minF; barreFrom = a; barreTo = b
                for (s in a..b) if (frets[s] == minF) fingers[s] = 1
                val rest = fretted.filter { frets[it] > minF }.sortedWith(compareBy({ frets[it] }, { it }))
                if (rest.size > 3) return null
                rest.forEachIndexed { i, s -> fingers[s] = i + 2 }
                fingerCount = 1 + rest.size
            } else {
                if (fretted.size > 4) return null
                fretted.sortedWith(compareBy({ frets[it] }, { it })).forEachIndexed { i, s -> fingers[s] = i + 1 }
                fingerCount = fretted.size
            }
        } else {
            if (fretted.size > 4) return null
            fretted.sortedWith(compareBy({ frets[it] }, { it })).forEachIndexed { i, s -> fingers[s] = i + 1 }
            fingerCount = fretted.size
        }
        // Open strings together with high positions are awkward.
        val openPenalty = (if (opens > 0 && minF > 4) 2.0 * opens else 0.0) +
            (if (opens > 0 && maxF >= 5) 0.5 * opens * (maxF - 4) else 0.0)
        val score = scoreOf(minF, mutes, fingerCount, maxF - minF, sounding, opens, tones.size - present.size) + openPenalty +
            (if (barreFret > 0) 0.6 else 0.0)
        return Voicing(frets.clone(), fingers, barreFret, barreFrom, barreTo) to score
    }

    private fun scoreOf(minF: Int, mutes: Int, fingers: Int, span: Int, sounding: Int, opens: Int, missing: Int): Double =
        minF * 0.55 + mutes * 1.2 + fingers * 0.45 + SPAN_COST[span.coerceIn(0, 3)] - sounding * 0.8 + missing * 1.0 - opens * 0.15
}

/** Recognises a chord from a 12-bin chroma vector (index 0 = C). */
object ChordMatcher {
    data class Match(val root: Int, val quality: ChordQuality, val score: Double, val bass: Int) {
        val name: String
            get() {
                val base = Chords.name(root, quality)
                return if (bass >= 0 && bass != root && ((bass - root + 12) % 12) in quality.intervals)
                    base + "/" + Notes.pcName(bass) else base
            }
    }

    private val candidates = Chords.QUALITIES.filter { it.detect }

    /** @param bassPc pitch class of the lowest strong note, or -1 if unknown. */
    fun match(chroma: DoubleArray, bassPc: Int = -1): List<Match> {
        val norm = sqrt(chroma.sumOf { it * it })
        if (norm <= 1e-9) return emptyList()
        val c = DoubleArray(12) { chroma[it] / norm }
        val out = ArrayList<Match>()
        for (root in 0 until 12) for (q in candidates) {
            val t = DoubleArray(12)
            for (iv in q.intervals) {
                val w = when (iv) { 0 -> 1.0; 3, 4 -> 1.0; 7 -> 0.8; else -> 0.9 }
                t[(root + iv) % 12] = w
            }
            val tn = sqrt(t.sumOf { it * it })
            var dot = 0.0
            for (i in 0 until 12) dot += c[i] * t[i] / tn
            // Energy outside the chord counts against it.
            var outside = 0.0
            for (i in 0 until 12) if (t[i] == 0.0) outside += c[i] * c[i]
            var score = dot - 0.25 * outside - q.complexity
            if (bassPc >= 0) {
                if (bassPc == root) score += 0.06
                else if (((bassPc - root + 12) % 12) !in q.intervals) score -= 0.04
            }
            out.add(Match(root, q, score, bassPc))
        }
        out.sortByDescending { it.score }
        return out
    }

    /** Pitch classes whose chroma energy stands out. */
    fun activeNotes(chroma: DoubleArray, threshold: Double = 0.35): List<Int> {
        val mx = chroma.maxOrNull() ?: return emptyList()
        if (mx <= 0) return emptyList()
        return (0 until 12).filter { chroma[it] / mx >= threshold }.sortedByDescending { chroma[it] }
    }

    fun distance(a: DoubleArray, b: DoubleArray): Double = (0 until 12).sumOf { abs(a[it] - b[it]) }
}

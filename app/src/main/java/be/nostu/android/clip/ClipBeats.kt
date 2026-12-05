package be.nostu.android.clip

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.ln1p
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Tempo & beat detection on mono PCM samples (1:1 port of mobile-video-pwa src/beats.js).
 */
object ClipBeats {
    fun detectBeats(samples: FloatArray, sampleRate: Int): List<Double> {
        if (sampleRate <= 0 || samples.size < sampleRate * 2) return emptyList()

        val hop = 512
        val count = ceil(samples.size.toDouble() / hop).toInt()
        val onsets = FloatArray(count)
        var previous = 0.0
        var total = 0.0
        var maxEnergy = 0.0
        for (frame in 0 until count) {
            var energy = 0.0
            val start = frame * hop
            val end = min((frame + 1) * hop, samples.size)
            for (i in start until end) {
                val s = samples[i].toDouble()
                energy += s * s
            }
            energy /= (end - start)
            if (energy > maxEnergy) maxEnergy = energy
            val logEnergy = ln1p(energy * 1_000_000.0)
            val onset = max(0.0, logEnergy - previous)
            onsets[frame] = onset.toFloat()
            total += onset
            previous = logEnergy
        }
        if (maxEnergy < 1e-10 || total < 1e-6) return emptyList()

        val minLag = max(1, floor(60.0 * sampleRate / (180.0 * hop)).toInt())
        val maxLag = min(count - 1, ceil(60.0 * sampleRate / (70.0 * hop)).toInt())
        val scores = DoubleArray(maxLag + 2)
        var bestLag = minLag
        var bestScore = 0.0
        val ln2 = ln(2.0)
        for (lag in minLag..maxLag) {
            var score = 0.0
            for (i in lag until count) score += onsets[i] * onsets[i - lag]
            scores[lag] = score
            val bpm = 60.0 * sampleRate / (lag * hop)
            score *= 1.0 - 0.15 * abs(ln(bpm / 120.0) / ln2)
            if (score > bestScore) {
                bestScore = score
                bestLag = lag
            }
        }
        if (bestScore <= 0.0) return emptyList()

        var period = bestLag.toDouble()
        if (bestLag in (minLag + 1) until maxLag) {
            val left = scores[bestLag - 1]
            val center = scores[bestLag]
            val right = scores[bestLag + 1]
            val curve = left - 2.0 * center + right
            if (curve < 0.0) period += 0.5 * (left - right) / curve
        }

        var phase = 0
        var phaseScore = -1.0
        val candidates = ceil(period).toInt()
        for (candidate in 0 until candidates) {
            var score = 0.0
            var position = candidate.toDouble()
            while (position < count) {
                val index = position.roundToInt()
                if (index < count) score += onsets[index]
                position += period
            }
            if (score > phaseScore) {
                phaseScore = score
                phase = candidate
            }
        }

        val beats = ArrayList<Double>()
        val radius = (0.07 * sampleRate / hop).roundToInt()
        var position = phase.toDouble()
        while (position < count) {
            var strongest = -1f
            val center = position.roundToInt()
            var best = center
            for (i in max(0, center - radius)..min(count - 1, center + radius)) {
                if (onsets[i] > strongest) {
                    strongest = onsets[i]
                    best = i
                }
            }
            beats.add(best.toDouble() * hop / sampleRate)
            position += period
        }
        return beats
    }

    fun beatsWithin(beats: List<Double>, from: Double, to: Double): List<Double> =
        beats.filter { it >= from && it < to }.map { it - from }
}

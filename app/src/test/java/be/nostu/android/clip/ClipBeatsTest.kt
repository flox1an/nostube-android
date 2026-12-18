package be.nostu.android.clip

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

class ClipBeatsTest {
    private val sampleRate = 11025

    private fun clickTrack(bpm: Double, duration: Double, start: Double = 0.25): FloatArray {
        val samples = FloatArray((sampleRate * duration).toInt())
        val interval = 60.0 / bpm
        val clickLength = (sampleRate * 0.06).toInt()
        var time = start
        while (time < duration) {
            val first = (time * sampleRate).toInt()
            for (i in 0 until clickLength) {
                val index = first + i
                if (index >= samples.size) break
                val decay = exp(-i / (sampleRate * 0.01))
                samples[index] += (0.9 * decay * sin(2.0 * PI * 1000.0 * i / sampleRate)).toFloat()
            }
            time += interval
        }
        return samples
    }

    @Test
    fun `detects beats and tempo from a click track`() {
        val beats = ClipBeats.detectBeats(clickTrack(bpm = 120.0, duration = 8.0), sampleRate)

        assertEquals(16, beats.size)
        beats.forEachIndexed { index, beat ->
            assertEquals(0.25 + index * 0.5, beat, 0.08)
        }
        assertTrue(beats.zipWithNext().all { (first, second) -> second > first })
    }

    @Test
    fun `returns no beats for missing or silent audio`() {
        assertTrue(ClipBeats.detectBeats(FloatArray(0), sampleRate).isEmpty())
        assertTrue(ClipBeats.detectBeats(FloatArray(10), sampleRate).isEmpty())
        assertTrue(ClipBeats.detectBeats(FloatArray(sampleRate * 2 - 1), sampleRate).isEmpty())
        assertTrue(ClipBeats.detectBeats(FloatArray(sampleRate * 2), 0).isEmpty())
        assertTrue(ClipBeats.detectBeats(FloatArray(sampleRate * 2), sampleRate).isEmpty())
    }

    @Test
    fun `beatsWithin includes start, excludes end and rebases times`() {
        val beats = listOf(0.5, 1.0, 1.5, 2.0)

        assertEquals(listOf(0.0, 0.5), ClipBeats.beatsWithin(beats, 1.0, 2.0))
        assertTrue(ClipBeats.beatsWithin(beats, 2.0, 2.0).isEmpty())
        assertTrue(ClipBeats.beatsWithin(emptyList(), 0.0, 10.0).isEmpty())
    }
}

package com.novaplayer.app.playback

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt

class RealtimeLevelerTest {
    private fun steadyOutput(amplitude: Double): Double {
        val processor = RealtimeLeveler(48000, 1)
        var sum = 0.0
        var count = 0
        repeat(200) { block ->
            val data = DoubleArray(960) { amplitude * sin(2 * PI * 1000 * (block * 960 + it) / 48000) }
            processor.process(data, 960)
            if (block >= 150) { data.forEach { sum += it * it; count++ } }
        }
        return sqrt(sum / count)
    }

    @Test fun quietAndLoudSignalsConvergeWithoutWholeFileAnalysis() {
        val rms = listOf(0.01, 0.1, 0.8).map(::steadyOutput)
        rms.forEach { assertEquals(-23.0, 20 * log10(it), 0.5) }
        assertTrue(rms.max() / rms.min() < 1.06)
    }

    @Test fun suddenLoudBlockAfterBoostNeverExceedsSampleCeiling() {
        val processor = RealtimeLeveler(48000, 1)
        repeat(150) {
            processor.process(DoubleArray(960) { i -> 0.01 * sin(2 * PI * 1000 * i / 48000) }, 960)
        }
        assertTrue(processor.gainDb > 15)
        val loud = DoubleArray(960) { if (it % 2 == 0) 0.999 else -0.999 }
        processor.process(loud, 960)
        assertTrue(loud.all { abs(it) <= RealtimeLeveler.PEAK_CEILING + 1e-10 })
    }

    @Test fun stereoRatioAndPolarityArePreserved() {
        val processor = RealtimeLeveler(48000, 2)
        val data = DoubleArray(1920) { i ->
            val left = 0.8 * sin(2 * PI * 1000 * (i / 2) / 48000)
            if (i % 2 == 0) left else -left * 0.5
        }
        processor.process(data, 960)
        repeat(960) { assertEquals(-data[it * 2] * 0.5, data[it * 2 + 1], 1e-12) }
    }

    @Test fun silenceAndLowLevelNoiseAreNotBoostedAfterQuietSpeech() {
        val processor = RealtimeLeveler(48000, 1)
        repeat(150) { processor.process(DoubleArray(960) { 0.01 }, 960) }
        val noise = DoubleArray(960) { if (it % 2 == 0) 0.0001 else -0.0001 }
        processor.process(noise, 960)
        assertTrue(noise.all { abs(it) <= 0.0001 })
        val silence = DoubleArray(960)
        processor.process(silence, 960)
        assertTrue(silence.all { it == 0.0 })
    }

    @Test fun nonFiniteSamplesCannotContaminateTheOutput() {
        val processor = RealtimeLeveler(48000, 1)
        val data = DoubleArray(960) { when (it % 3) { 0 -> Double.NaN; 1 -> Double.POSITIVE_INFINITY; else -> 0.1 } }
        processor.process(data, 960)
        assertTrue(data.all { it.isFinite() && abs(it) <= RealtimeLeveler.PEAK_CEILING })
    }
}

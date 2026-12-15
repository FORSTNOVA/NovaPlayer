package com.novaplayer.app.playback

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.log10

class LoudnessMeterTest {
    private fun tone(rate: Int, channels: Int, amplitude: Double, frequency: Double = 1000.0): Double {
        val meter = LoudnessMeter(rate, channels)
        repeat(rate * 3) { frame ->
            val sample = amplitude * sin(2 * PI * frequency * frame / rate)
            repeat(channels) { meter.add(sample) }
        }
        return requireNotNull(meter.integratedLufs())
    }

    @Test fun referenceOneKhzMonoAt48k() {
        // A -20 dBFS peak 1 kHz mono sine measures approximately -23.0 LUFS.
        assertEquals(-23.0, tone(48000, 1, 0.1), 0.1)
    }

    @Test fun sameProgrammeAtDifferentLevelsConvergesWithFixedGain() {
        val quiet = tone(48000, 2, 0.1)
        val loud = tone(48000, 2, 0.4)
        assertEquals(12.0412, loud - quiet, 0.01)
        val quietOutput = quiet + LoudnessMeasurement(quiet, 0.1).plan().gainDb
        val loudOutput = loud + LoudnessMeasurement(loud, 0.4).plan().gainDb
        assertEquals(-23.0, quietOutput, 0.001)
        assertEquals(quietOutput, loudOutput, 0.001)
    }

    @Test fun weightingMatchesAcrossSampleRates() {
        for (rate in listOf(32000, 44100, 96000)) {
            assertEquals(tone(48000, 2, 0.1), tone(rate, 2, 0.1), 0.1)
        }
    }

    @Test fun silenceDoesNotPullProgrammeLoudnessDown() {
        val meter = LoudnessMeter(48000, 1)
        repeat(48000 * 3) { meter.add(0.0) }
        // A long programme makes the 400 ms boundary blocks' contribution small.
        repeat(48000 * 30) { meter.add(0.1 * sin(2 * PI * 1000 * it / 48000)) }
        repeat(48000 * 3) { meter.add(0.0) }
        assertEquals(tone(48000, 1, 0.1), requireNotNull(meter.integratedLufs()), 0.1)
    }

    @Test fun silenceStaysAtUnityButQuietProgrammeIsAmplified() {
        val meter = LoudnessMeter(44100, 2)
        repeat(44100 * 2) { meter.add(0.0); meter.add(0.0) }
        assertNull(meter.integratedLufs())
        assertEquals(1f, meter.measurement().plan().gain, 0f)
        assertEquals(22.0, LoudnessMeasurement(-45.0, 0.01).plan().gainDb, 0.001)
        assertEquals(1f, LoudnessMeasurement(Double.NaN, 0.01).plan().gain, 0f)
    }

    @Test fun positiveAndNegativeGainReachTheSameTarget() {
        val quiet = tone(48000, 1, 0.01)
        val loud = tone(48000, 1, 0.6)
        val up = LoudnessMeasurement(quiet, 0.01).plan()
        val down = LoudnessMeasurement(loud, 0.6).plan()
        assertTrue(up.gain > 1f)
        assertTrue(down.gain < 1f)
        assertEquals(-23.0, quiet + 20 * log10(up.gain.toDouble()), 0.001)
        assertEquals(-23.0, loud + 20 * log10(down.gain.toDouble()), 0.001)
    }

    @Test fun gainIsLimitedByMeasuredPeakWithoutCompressingDynamics() {
        val limited = LoudnessMeasurement(-50.0, 0.1).plan()
        assertTrue(limited.peakLimited)
        assertEquals(17.0, limited.gainDb, 0.001)
        assertEquals(-3.0, 20 * log10(0.1 * limited.gain), 0.001)
        // Already-high peaks leave no boost headroom, so retain unity.
        assertEquals(1f, LoudnessMeasurement(-40.0, 0.98).plan().gain, 0f)
    }

    @Test fun unsupportedChannelLayoutsAreRejected() {
        assertThrows(IllegalArgumentException::class.java) { LoudnessMeter(48000, 6) }
    }
}

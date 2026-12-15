package com.novaplayer.app.playback

import kotlin.math.PI
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.tan
import kotlin.math.abs

internal data class LoudnessMeasurement(val lufs: Double?, val samplePeak: Double) {
    fun plan(): NormalizationPlan {
        if (lufs == null || !lufs.isFinite() || !samplePeak.isFinite() || samplePeak <= 0) {
            return NormalizationPlan(0.0, false)
        }
        val targetDb = LoudnessMeter.TARGET_LUFS - lufs
        // Reserve 3 dB of decoded-sample headroom when adding gain. This is not
        // a true-peak meter, compressor or limiter. Never make a quiet programme
        // quieter just because it already has a peak above this headroom level.
        val boostHeadroomDb = (-3.0 - 20 * log10(samplePeak)).coerceAtLeast(0.0)
        val appliedDb = if (targetDb > 0) minOf(targetDb, boostHeadroomDb) else targetDb
        return NormalizationPlan(appliedDb, appliedDb < targetDb - 0.01)
    }
}

internal data class NormalizationPlan(val gainDb: Double, val peakLimited: Boolean) {
    val gain: Float get() = 10.0.pow(gainDb / 20).toFloat()
}

/** BS.1770 K weighting and 400 ms blocks with 75% overlap, for mono/stereo PCM.
 * Measures the complete programme; no compressor or peak limiter is applied.
 */
internal class LoudnessMeter(sampleRate: Int, private val channels: Int) {
    init {
        require(sampleRate in 8000..192000 && channels in 1..2)
    }

    private class Filter(private val b: DoubleArray, private val a: DoubleArray) {
        private var z1 = 0.0
        private var z2 = 0.0
        fun process(x: Double): Double {
            val y = b[0] * x + z1
            z1 = b[1] * x - a[0] * y + z2
            z2 = b[2] * x - a[1] * y
            return y
        }
    }

    private fun shelf(rate: Int): Filter {
        val k = tan(PI * 1681.974450955533 / rate)
        val q = 0.7071752369554196
        val vh = 10.0.pow(3.999843853973347 / 20.0)
        val vb = vh.pow(0.4996667741545416)
        val d = 1 + k / q + k * k
        return Filter(
            doubleArrayOf((vh + vb * k / q + k * k) / d,
                2 * (k * k - vh) / d, (vh - vb * k / q + k * k) / d),
            doubleArrayOf(2 * (k * k - 1) / d, (1 - k / q + k * k) / d),
        )
    }

    private fun highPass(rate: Int): Filter {
        val k = tan(PI * 38.13547087602444 / rate)
        val q = 0.5003270373238773
        val d = 1 + k / q + k * k
        return Filter(doubleArrayOf(1.0, -2.0, 1.0),
            doubleArrayOf(2 * (k * k - 1) / d, (1 - k / q + k * k) / d))
    }

    private val shelves = Array(channels) { shelf(sampleRate) }
    private val highPasses = Array(channels) { highPass(sampleRate) }
    private val hopFrames = (sampleRate / 10.0).toInt()
    private val recent = DoubleArray(4)
    private val blocks = ArrayList<Double>()
    private var channel = 0
    private var frames = 0
    private var hops = 0L
    private var energy = 0.0
    private var samplePeak = 0.0

    fun add(sample: Double) {
        require(sample.isFinite())
        samplePeak = maxOf(samplePeak, abs(sample))
        val y = highPasses[channel].process(shelves[channel].process(sample))
        energy += y * y
        channel++
        if (channel != channels) return
        channel = 0
        frames++
        if (frames != hopFrames) return
        recent[(hops % 4).toInt()] = energy / hopFrames
        hops++
        if (hops >= 4) blocks.add(recent.sum() / 4)
        energy = 0.0
        frames = 0
    }

    fun integratedLufs(): Double? {
        val absolute = blocks.filter { it > 10.0.pow((-70.0 + 0.691) / 10) }
        if (absolute.isEmpty()) return null
        val relativeGate = absolute.average() / 10
        val gated = absolute.filter { it >= relativeGate }
        return -0.691 + 10 * log10(gated.average())
    }

    fun measurement() = LoudnessMeasurement(integratedLufs(), samplePeak)

    companion object {
        const val TARGET_LUFS = -23.0
    }
}

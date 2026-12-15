package com.novaplayer.app.playback

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.sqrt

/** Linked-channel AGC with 20 ms block lookahead and a decoded-sample peak ceiling.
 * Unlike per-file normalization this deliberately changes the signal's dynamics.
 */
internal class RealtimeLeveler(private val sampleRate: Int, private val channels: Int) {
    init { require(sampleRate in 8000..192000 && channels in 1..2) }

    private var power = 0.0
    private var initialized = false
    private var gain = 1.0
    private var peakGain = MAX_GAIN
    var gainDb = 0.0
        private set

    fun process(samples: DoubleArray, frames: Int) {
        require(frames > 0 && frames * channels <= samples.size)
        val count = frames * channels
        var energy = 0.0
        var peak = 0.0
        for (i in 0 until count) {
            val x = if (samples[i].isFinite()) samples[i] else 0.0
            samples[i] = x
            energy += x * x
            peak = maxOf(peak, abs(x))
        }
        val blockPower = energy / count
        val seconds = frames.toDouble() / sampleRate
        if (!initialized) {
            power = blockPower
            initialized = true
        } else {
            val smoothing = exp(-seconds / if (blockPower > power) 0.1 else 0.5)
            power = smoothing * power + (1 - smoothing) * blockPower
        }
        // Gate only the *boost*: never mute or truncate quiet original details.
        val boostAllowed = sqrt(blockPower) >= NOISE_FLOOR
        val desired = if (boostAllowed) (TARGET_RMS / sqrt(power.coerceAtLeast(1e-20)))
            .coerceIn(0.01, MAX_GAIN) else 1.0
        val peakBound = if (peak > 0) minOf(MAX_GAIN, PEAK_CEILING / peak) else MAX_GAIN
        peakGain = if (peakBound < peakGain) peakBound else {
            val release = exp(-seconds / 0.25)
            release * peakGain + (1 - release) * peakBound
        }
        val gainDown = exp(-1.0 / (sampleRate * 0.015))
        val gainUp = exp(-1.0 / (sampleRate * 0.8))
        var applied = 1.0
        for (frame in 0 until frames) {
            val smoothing = if (desired < gain) gainDown else gainUp
            gain = smoothing * gain + (1 - smoothing) * desired
            applied = minOf(gain, peakGain, if (boostAllowed) MAX_GAIN else 1.0)
            for (channel in 0 until channels) {
                val index = frame * channels + channel
                samples[index] *= applied
            }
        }
        gainDb = 20 * log10(applied.coerceAtLeast(1e-10))
    }

    companion object {
        const val MAX_GAIN = 10.0 // +20 dB; do not boost arbitrary noise to programme level.
        const val TARGET_RMS = 0.0707945784384138 // -23 dBFS RMS, not an integrated LUFS meter.
        const val NOISE_FLOOR = 0.00177827941003892 // -55 dBFS RMS.
        const val PEAK_CEILING = 0.891250938133746 // -1 dBFS decoded-sample ceiling.
    }
}

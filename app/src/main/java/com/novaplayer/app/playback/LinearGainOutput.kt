package com.novaplayer.app.playback

import android.media.audiofx.AudioEffect
import android.media.audiofx.DynamicsProcessing
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import kotlin.math.log10
import kotlin.math.pow

/** Fixed per-session gain only. EQ, compression and limiting are all disabled. */
internal class LinearGainOutput(private val player: ExoPlayer, private val onSessionChanged: () -> Unit) {
    private var requestedGain = 1f
    private var sessionId = player.audioSessionId
    private var failedSession: Int? = null
    private var boost: Boost? = null
    private val listener = object : Player.Listener {
        override fun onAudioSessionIdChanged(audioSessionId: Int) {
            boost?.release()
            boost = null
            sessionId = audioSessionId
            failedSession = null
            apply(requestedGain)
            onSessionChanged()
        }
    }

    init { player.addListener(listener) }

    val waitingForSession: Boolean get() = requestedGain > 1f && sessionId <= 0
    val boostUnavailable: Boolean get() = requestedGain > 1f &&
        (Build.VERSION.SDK_INT < 28 || failedSession == sessionId)

    // Reads the actual configured effect, rather than assuming setVolume can exceed 1.
    val appliedGain: Float get() = player.volume * (boost?.linearGain ?: 1f)

    fun apply(gain: Float) {
        require(gain.isFinite() && gain >= 0)
        requestedGain = gain
        if (gain <= 1f) {
            // Remove positive gain before raising the player's ordinary volume.
            boost?.release()
            boost = null
            player.volume = gain
            return
        }
        player.volume = 1f
        if (sessionId <= 0 || Build.VERSION.SDK_INT < 28 || failedSession == sessionId) return
        try {
            if (boost == null) boost = Boost(sessionId)
            requireNotNull(boost).setGainDb((20 * log10(gain.toDouble())).toFloat())
        } catch (_: Exception) {
            boost?.release()
            boost = null
            failedSession = sessionId
        }
    }

    fun release() {
        player.removeListener(listener)
        boost?.release()
        boost = null
        player.volume = 1f
    }

    @RequiresApi(28)
    private class Boost(sessionId: Int) {
        private val effect: DynamicsProcessing

        init {
            val config = DynamicsProcessing.Config.Builder(
                DynamicsProcessing.VARIANT_FAVOR_TIME_RESOLUTION, 2,
                false, 0, false, 0, false, 0, false,
            ).build()
            val created = DynamicsProcessing(0, sessionId, config)
            try {
                check(created.hasControl())
                check(created.setEnabled(true) == AudioEffect.SUCCESS)
                effect = created
            } catch (failure: Exception) {
                created.release()
                throw failure
            }
        }

        fun setGainDb(db: Float) {
            check(effect.hasControl())
            effect.setInputGainAllChannelsTo(db)
        }

        val linearGain: Float get() = if (effect.enabled)
            10.0.pow(effect.getInputGainByChannelIndex(0) / 20.0).toFloat() else 1f

        fun release() { effect.release() }
    }
}

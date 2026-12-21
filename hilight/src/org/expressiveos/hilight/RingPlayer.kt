/*
 * SPDX-FileCopyrightText: 2026 Matt Evangelisti
 * SPDX-License-Identifier: Apache-2.0
 */

package org.expressiveos.hilight

import android.content.Context
import android.hardware.lights.Light
import android.hardware.lights.LightsManager
import android.hardware.lights.LightsRequest
import android.hardware.lights.MultiLightEffect
import android.os.Handler
import android.os.Looper
import android.util.Log

/**
 * Plays effects on the light bar, one at a time. Each effect gets its own lights session, which is
 * closed when the effect ends or [stop] is called, handing the lights back to the system.
 */
class RingPlayer(context: Context) {

    private val lightsManager = context.getSystemService(LightsManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private var session: LightsManager.LightsSession? = null

    /** The LEDs that can play effects, in order. Empty on phones without a light bar. */
    val leds: List<Light> =
        lightsManager?.lights?.filter { it.hasAnimationControl() }?.sortedBy { it.ordinal }
            ?: emptyList()

    val isAvailable: Boolean
        get() = leds.isNotEmpty()

    /** The shortest time the LEDs can hold a colour. Effect delays should be whole frames. */
    val frameMillis: Long
        get() = leds.maxOfOrNull { it.minUpdatePeriodMillis }?.coerceAtLeast(1) ?: 1

    /** Rounds [ms] up to whole frames, at least one. */
    fun frames(ms: Long): Long {
        val frame = frameMillis
        return ((ms + frame - 1) / frame).coerceAtLeast(1) * frame
    }

    val isPlaying: Boolean
        get() = session != null

    /** Plays [effect], replacing anything this player is playing. Returns false if it could not. */
    fun play(effect: MultiLightEffect): Boolean {
        val manager = lightsManager ?: return false
        if (!isAvailable) return false
        stop()
        try {
            session = manager.openSession().also {
                it.requestLights(LightsRequest.Builder().setEffect(effect).build())
            }
        } catch (e: RuntimeException) {
            Log.w(TAG, "Couldn't play an effect", e)
            stop()
            return false
        }
        handler.postDelayed(::stop, effect.totalDurationMillis + CLOSE_MARGIN_MS)
        return true
    }

    fun stop() {
        handler.removeCallbacksAndMessages(null)
        session?.close()
        session = null
    }

    private companion object {
        const val TAG = "HiLight"
        const val CLOSE_MARGIN_MS = 300L
    }
}

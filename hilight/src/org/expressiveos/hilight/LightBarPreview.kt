/*
 * SPDX-FileCopyrightText: 2026 Daryl Denson
 * SPDX-License-Identifier: Apache-2.0
 */

package org.expressiveos.hilight

import android.content.Context
import android.graphics.Color
import android.hardware.lights.ColorSequence
import android.hardware.lights.MultiLightEffect

class LightBarPreview(context: Context) {

    private val player = RingPlayer(context)

    val isAvailable: Boolean
        get() = player.isAvailable

    fun play() {
        if (!isAvailable) return
        val leds = player.leds
        // Delays must be whole frames, or the LEDs drift apart.
        val frame = player.frameMillis
        val step = player.frames(STEP_MS)
        val last = leds.size - 1
        val builder = MultiLightEffect.Builder().setIterations(ITERATIONS)
        leds.forEachIndexed { i, led ->
            // Every LED's sequence has the same length, so the iterations stay in step:
            // wait for its turn, glow, fade, then wait for the rest of the sweep.
            val sequence = ColorSequence.Builder()
                .setInterpolationMode(ColorSequence.INTERPOLATION_MODE_LINEAR)
                .addControlPoint(0, Color.TRANSPARENT)
                .addControlPoint(frame + i * step, Color.TRANSPARENT)
                .addControlPoint(player.frames(RISE_MS), COLOR)
                .addControlPoint(player.frames(FALL_MS), Color.TRANSPARENT)
                .addControlPoint(frame + (last - i) * step, Color.TRANSPARENT)
                .build()
            builder.addLightSequence(led, sequence)
        }
        player.play(builder.build())
    }

    fun stop() = player.stop()

    private companion object {
        const val ITERATIONS = 2
        const val STEP_MS = 60L
        const val RISE_MS = 150L
        const val FALL_MS = 300L
        val COLOR = Color.rgb(0xE8, 0xF0, 0xFF)
    }
}

/*
 * SPDX-FileCopyrightText: 2026 Matt Evangelisti
 * SPDX-License-Identifier: Apache-2.0
 */

package org.expressiveos.hilight

import android.graphics.Color
import android.hardware.lights.ColorSequence
import android.hardware.lights.MultiLightEffect
import androidx.annotation.StringRes

/** How a notification lights the bar. [key] is what the rules store. */
enum class Pattern(val key: String, @StringRes val label: Int) {
    PULSE("pulse", R.string.pattern_pulse),
    BREATHE("breathe", R.string.pattern_breathe),
    BLINK("blink", R.string.pattern_blink),
    SWEEP("sweep", R.string.pattern_sweep);

    companion object {
        fun fromKey(key: String?): Pattern = values().firstOrNull { it.key == key } ?: PULSE
    }
}

/** Builds the effects for [Pattern]s, sized to the LEDs of a [RingPlayer]. */
object Effects {

    /**
     * The most control points one LED's sequence may have. The Pixel 11 Pro's lights HAL restarts
     * when a sequence has 12 or more (measured on the phone), so stay well below that.
     */
    const val MAX_POINTS = 10

    /** One pass of [pattern] in [color], repeated to fill about [durationMs], at least once. */
    fun build(player: RingPlayer, pattern: Pattern, color: Int, durationMs: Long): MultiLightEffect {
        val f = player::frames
        val leds = player.leds
        val off = Color.TRANSPARENT
        // Each LED gets the points (delay, colour) of one pass. Every LED's pass has the same
        // total length, so the iterations stay in step.
        val linear = pattern != Pattern.BLINK
        val passes: List<List<Pair<Long, Int>>> = leds.indices.map { i ->
            when (pattern) {
                Pattern.PULSE -> listOf(0L to off, f(120) to color, f(150) to color,
                    f(450) to off, f(700) to off)
                Pattern.BREATHE -> listOf(0L to off, f(1300) to color, f(1300) to off,
                    f(400) to off)
                // No interpolation: each colour is held for the next point's delay.
                Pattern.BLINK -> listOf(0L to color, f(200) to off, f(200) to color,
                    f(200) to off, f(1000) to off)
                // A spot of light travelling round the LEDs, in their order.
                Pattern.SWEEP -> {
                    val step = f(90)
                    val last = leds.size - 1
                    listOf(0L to off, player.frameMillis + i * step to off, f(150) to color,
                        f(300) to off, player.frameMillis + (last - i) * step to off)
                }
            }
        }
        require(passes.isNotEmpty()) { "No ring LEDs to build an effect for" }
        val passMs = passes.first().sumOf { it.first }
        val iterations = (durationMs / passMs).toInt().coerceAtLeast(1)
        val builder = MultiLightEffect.Builder().setIterations(iterations)
        leds.forEachIndexed { i, led ->
            val points = passes[i]
            check(points.size <= MAX_POINTS) { "$pattern has ${points.size} points" }
            val sequence = ColorSequence.Builder().setInterpolationMode(
                if (linear) ColorSequence.INTERPOLATION_MODE_LINEAR
                else ColorSequence.INTERPOLATION_MODE_NONE)
            points.forEach { (delay, c) -> sequence.addControlPoint(delay, c) }
            builder.addLightSequence(led, sequence.build())
        }
        return builder.build()
    }
}

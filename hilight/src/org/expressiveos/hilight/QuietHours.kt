/*
 * SPDX-FileCopyrightText: 2026 Matt Evangelisti
 * SPDX-License-Identifier: Apache-2.0
 */

package org.expressiveos.hilight

import android.content.Context
import java.time.LocalTime

/**
 * A daily window in which app rules don't light the bar. Start and end are minutes after midnight;
 * an end before the start means the window runs over midnight.
 */
class QuietHours(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    var enabled: Boolean
        get() = prefs.getBoolean(KEY_ENABLED, false)
        set(value) = prefs.edit().putBoolean(KEY_ENABLED, value).apply()

    var start: Int
        get() = prefs.getInt(KEY_START, DEFAULT_START)
        set(value) = prefs.edit().putInt(KEY_START, value).apply()

    var end: Int
        get() = prefs.getInt(KEY_END, DEFAULT_END)
        set(value) = prefs.edit().putInt(KEY_END, value).apply()

    /** Whether app rules are held back at [time]. */
    fun isQuiet(time: LocalTime = LocalTime.now()): Boolean {
        if (!enabled || start == end) return false
        val now = time.hour * 60 + time.minute
        return if (start < end) now in start until end else now >= start || now < end
    }

    private companion object {
        const val PREFS = "quiet_hours"
        const val KEY_ENABLED = "enabled"
        const val KEY_START = "start"
        const val KEY_END = "end"
        const val DEFAULT_START = 22 * 60
        const val DEFAULT_END = 7 * 60
    }
}

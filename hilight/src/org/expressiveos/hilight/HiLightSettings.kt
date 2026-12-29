/*
 * SPDX-FileCopyrightText: 2026 Daryl Denson
 * SPDX-License-Identifier: Apache-2.0
 */

package org.expressiveos.hilight

import android.app.NotificationManager
import android.content.ComponentName
import android.content.ContentResolver
import android.content.Context
import android.provider.Settings
import android.util.Log

/**
 * The HiLight settings, as stock Pixel Settings stores them: one Settings.Secure
 * int per trigger. The Google app reads [KEY_GEMINI]; NotificationAttentionHelper
 * reads [KEY_FAVORITE_CALLS]. HiLight counts as on while any trigger is on.
 * Turning it off saves each trigger in "<key>.previous" so turning it back on
 * restores the same choice.
 */
object HiLightSettings {
    const val KEY_GEMINI = "light_animation_feedback_enabled"
    const val KEY_FAVORITE_CALLS = "light_animation_favorite_calls_enabled"
    const val KEY_FAVORITE_MESSAGES = "light_animation_favorite_messages_enabled"
    /** Ours, read by [HiLightListener]: light the bar for apps that have a rule. */
    const val KEY_APP_NOTIFICATIONS = "hilight_app_notifications_enabled"
    val TRIGGERS = listOf(KEY_GEMINI, KEY_FAVORITE_CALLS, KEY_FAVORITE_MESSAGES,
        KEY_APP_NOTIFICATIONS)

    private fun previous(key: String) = "$key.previous"

    fun isOn(cr: ContentResolver, key: String): Boolean =
        Settings.Secure.getInt(cr, key, 0) == 1

    fun set(cr: ContentResolver, key: String, on: Boolean) {
        Settings.Secure.putInt(cr, key, if (on) 1 else 0)
    }

    fun isEnabled(cr: ContentResolver): Boolean = TRIGGERS.any { isOn(cr, it) }

    /**
     * Gives [HiLightListener] notification access when lighting for apps is on. The framework's
     * default listener list is a single overlayable string that other overlays (the launcher's)
     * also set, so the app cannot rely on being in it; switching app lighting on is the consent.
     */
    fun grantListenerAccessIfNeeded(context: Context) {
        if (!isOn(context.contentResolver, KEY_APP_NOTIFICATIONS)) return
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        val listener = ComponentName(context, HiLightListener::class.java)
        if (nm.isNotificationListenerAccessGranted(listener)) return
        try {
            nm.setNotificationListenerAccessGranted(listener, true)
        } catch (e: SecurityException) {
            Log.w("HiLight", "Couldn't give the listener notification access", e)
        }
    }

    fun setEnabled(cr: ContentResolver, enabled: Boolean) {
        if (enabled) {
            val saved = TRIGGERS.associateWith { Settings.Secure.getInt(cr, previous(it), 0) == 1 }
            // Nothing saved (first use, or everything was off): turn on every trigger.
            val restore = if (saved.values.any { it }) saved else TRIGGERS.associateWith { true }
            restore.forEach { (key, on) -> set(cr, key, on) }
        } else {
            TRIGGERS.forEach {
                Settings.Secure.putInt(cr, previous(it), if (isOn(cr, it)) 1 else 0)
                set(cr, it, false)
            }
        }
    }
}

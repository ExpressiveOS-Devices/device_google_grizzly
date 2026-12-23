/*
 * SPDX-FileCopyrightText: 2026 Matt Evangelisti
 * SPDX-License-Identifier: Apache-2.0
 */

package org.expressiveos.hilight

import android.app.Notification
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/**
 * Lights the bar when an app with a rule posts a notification that would alert the user. Nothing
 * lights while the screen is on, for notifications Do Not Disturb holds back, for silent or ongoing
 * ones, or more than once per [COOLDOWN_MS] per app. The light stops when the notification goes
 * away or the screen turns on.
 */
class HiLightListener : NotificationListenerService() {

    private var player: RingPlayer? = null
    private lateinit var rules: RuleStore
    private var playingKey: String? = null
    private val lastLit = HashMap<String, Long>()
    /** Notifications already seen, so "alert only once" updates don't light the bar again. */
    private val seenKeys = HashSet<String>()

    private val screenOn = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = stopLight()
    }

    override fun onListenerConnected() {
        rules = RuleStore(this)
        player = RingPlayer(this)
        registerReceiver(screenOn, IntentFilter(Intent.ACTION_SCREEN_ON), RECEIVER_NOT_EXPORTED)
        activeNotifications?.forEach { seenKeys.add(it.key) }
    }

    override fun onListenerDisconnected() {
        unregisterReceiver(screenOn)
        stopLight()
        player = null
        seenKeys.clear()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification, rankingMap: RankingMap) {
        val firstPost = seenKeys.add(sbn.key)
        val player = player ?: return
        if (!player.isAvailable) return
        if (sbn.user != Process.myUserHandle()) return
        if (!HiLightSettings.isOn(contentResolver, HiLightSettings.KEY_APP_NOTIFICATIONS)) return
        val rule = rules.get(sbn.packageName)?.takeIf { it.enabled } ?: return

        val n = sbn.notification
        if (sbn.isOngoing || n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        if (!firstPost && n.flags and Notification.FLAG_ONLY_ALERT_ONCE != 0) return
        val ranking = Ranking()
        if (!rankingMap.getRanking(sbn.key, ranking)) return
        if (ranking.importance < NotificationManager.IMPORTANCE_DEFAULT) return
        if (!ranking.matchesInterruptionFilter() || ranking.isSuspended) return
        if (getSystemService(PowerManager::class.java).isInteractive) return

        val now = SystemClock.elapsedRealtime()
        val last = lastLit[sbn.packageName]
        if (last != null && now - last < COOLDOWN_MS) return
        lastLit[sbn.packageName] = now

        val appColor = n.color.takeIf { it != Notification.COLOR_DEFAULT }
        appColor?.let { rules.setSeenColor(sbn.packageName, it) }
        val color = Palette.resolve(rule.color, appColor)
        val effect = Effects.build(player, rule.pattern, color, rule.durationMs)
        if (player.play(effect)) playingKey = sbn.key
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification, rankingMap: RankingMap,
            reason: Int) {
        seenKeys.remove(sbn.key)
        if (sbn.key == playingKey) stopLight()
    }

    private fun stopLight() {
        player?.stop()
        playingKey = null
    }

    private companion object {
        const val COOLDOWN_MS = 30_000L
    }
}

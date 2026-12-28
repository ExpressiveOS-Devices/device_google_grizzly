/*
 * SPDX-FileCopyrightText: 2026 Matt Evangelisti
 * SPDX-License-Identifier: Apache-2.0
 */

package org.expressiveos.hilight

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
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
 *
 * Rules with reminders light the bar again every few minutes while any of the app's lighting
 * notifications is still there, until the screen turns on, they are all dismissed, or
 * [REMIND_FOR_MS] has passed.
 *
 * During [QuietHours] app rules don't light the bar, and reminders that fall in them stay dark.
 */
class HiLightListener : NotificationListenerService() {

    private var player: RingPlayer? = null
    private lateinit var rules: RuleStore
    private var playingKey: String? = null
    private val lastLit = HashMap<String, Long>()
    /** Notifications already seen, so "alert only once" updates don't light the bar again. */
    private val seenKeys = HashSet<String>()

    private class Reminder(val since: Long, val keys: MutableSet<String> = HashSet())
    /** Apps with unseen notifications to remind about. */
    private val reminders = HashMap<String, Reminder>()

    private val screenOn = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            stopLight()
            cancelReminders()
        }
    }

    override fun onListenerConnected() {
        rules = RuleStore(this)
        player = RingPlayer(this)
        registerReceiver(screenOn, IntentFilter(Intent.ACTION_SCREEN_ON), RECEIVER_NOT_EXPORTED)
        activeNotifications?.forEach { seenKeys.add(it.key) }
        instance = this
    }

    override fun onListenerDisconnected() {
        instance = null
        unregisterReceiver(screenOn)
        stopLight()
        cancelReminders()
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
        if (QuietHours(this).isQuiet()) return

        val appColor = n.color.takeIf { it != Notification.COLOR_DEFAULT }
        appColor?.let { rules.setSeenColor(sbn.packageName, it) }
        if (rule.remindMinutes > 0) remember(sbn, rule)

        val now = SystemClock.elapsedRealtime()
        val last = lastLit[sbn.packageName]
        if (last != null && now - last < COOLDOWN_MS) return
        lastLit[sbn.packageName] = now

        // A notification without an accent colour of its own (an app's group summary, say) uses
        // the app's last known colour, so "App's own colour" stays the same colour for the app.
        val color = Palette.resolve(rule.color, appColor ?: rules.seenColor(sbn.packageName))
        val effect = Effects.build(player, rule.pattern, color, rule.durationMs)
        if (player.play(effect)) playingKey = sbn.key
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification, rankingMap: RankingMap,
            reason: Int) {
        seenKeys.remove(sbn.key)
        if (sbn.key == playingKey) stopLight()
        val reminder = reminders[sbn.packageName] ?: return
        reminder.keys.remove(sbn.key)
        if (reminder.keys.isEmpty()) cancelReminder(sbn.packageName)
    }

    /** Adds [sbn] to its app's reminder, starting one if the app had none. */
    private fun remember(sbn: StatusBarNotification, rule: AppRule) {
        val reminder = reminders.getOrPut(sbn.packageName) {
            Reminder(SystemClock.elapsedRealtime()).also {
                schedule(sbn.packageName, rule.remindMinutes)
            }
        }
        reminder.keys.add(sbn.key)
    }

    /** Called by [ReminderReceiver] when an app's reminder is due. */
    fun remind(pkg: String) {
        val reminder = reminders[pkg] ?: return
        val player = player
        val rule = rules.get(pkg)?.takeIf { it.enabled && it.remindMinutes > 0 }
        val now = SystemClock.elapsedRealtime()
        // Keep only the notifications that are still there and that DND would still let through.
        val ranking = Ranking()
        val active = activeNotifications?.map { it.key }?.toSet() ?: emptySet()
        reminder.keys.retainAll { key ->
            key in active && currentRanking.getRanking(key, ranking) &&
                ranking.matchesInterruptionFilter() && !ranking.isSuspended
        }
        if (player == null || !player.isAvailable || rule == null || reminder.keys.isEmpty() ||
                now - reminder.since > REMIND_FOR_MS ||
                !HiLightSettings.isOn(contentResolver, HiLightSettings.KEY_APP_NOTIFICATIONS) ||
                getSystemService(PowerManager::class.java).isInteractive) {
            cancelReminder(pkg)
            return
        }
        val color = Palette.resolve(rule.color, rules.seenColor(pkg))
        val effect = Effects.build(player, rule.pattern, color,
            minOf(rule.durationMs, REMINDER_LIGHT_MS))
        if (!QuietHours(this).isQuiet() && player.play(effect)) {
            playingKey = reminder.keys.first()
            lastLit[pkg] = now
        }
        schedule(pkg, rule.remindMinutes)
    }

    private fun schedule(pkg: String, minutes: Int) {
        val alarms = getSystemService(AlarmManager::class.java)
        val at = SystemClock.elapsedRealtime() + minutes * 60_000L
        val intent = reminderIntent(pkg)
        if (alarms.canScheduleExactAlarms()) {
            alarms.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, intent)
        } else {
            alarms.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, intent)
        }
    }

    private fun cancelReminder(pkg: String) {
        reminders.remove(pkg)
        getSystemService(AlarmManager::class.java).cancel(reminderIntent(pkg))
    }

    private fun cancelReminders() = reminders.keys.toList().forEach(::cancelReminder)

    private fun reminderIntent(pkg: String): PendingIntent = PendingIntent.getBroadcast(this, 0,
        Intent(this, ReminderReceiver::class.java)
            .setData(Uri.fromParts(REMINDER_SCHEME, pkg, null)),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private fun stopLight() {
        player?.stop()
        playingKey = null
    }

    companion object {
        private const val COOLDOWN_MS = 30_000L
        /** Reminders stop after this long, so a forgotten notification doesn't light all night. */
        private const val REMIND_FOR_MS = 30 * 60_000L
        /** A reminder is a short light, however long the rule's first light is. */
        private const val REMINDER_LIGHT_MS = 5_000L
        const val REMINDER_SCHEME = "hilight-remind"

        /** The connected listener, for [ReminderReceiver]. */
        var instance: HiLightListener? = null
            private set
    }
}

/** Lights an app's reminder through the connected listener. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pkg = intent.data?.schemeSpecificPart ?: return
        HiLightListener.instance?.remind(pkg)
    }
}

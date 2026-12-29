/*
 * SPDX-FileCopyrightText: 2026 Matt Evangelisti
 * SPDX-License-Identifier: Apache-2.0
 */

package org.expressiveos.hilight

import android.content.Context
import android.graphics.Color
import android.util.Log
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** How notifications from one app light the bar. */
data class AppRule(
    val pkg: String,
    val enabled: Boolean = true,
    val color: Int = Palette.DEFAULT,
    val pattern: Pattern = Pattern.PULSE,
    val durationMs: Long = DEFAULT_DURATION_MS,
    /** Minutes between reminder lights while the notification is unseen, or 0 for none. */
    val remindMinutes: Int = 0,
) {
    companion object {
        const val DEFAULT_DURATION_MS = 10_000L
    }
}

/**
 * The colours offered for rules: saturated ones, which look clean on the bar (white does not), and
 * [APP_COLOR], the posting app's own accent colour.
 */
object Palette {
    /** Stored instead of a colour: use the notification's accent colour, or [DEFAULT] if it has none. */
    const val APP_COLOR = 0

    val COLORS = intArrayOf(
        0xFF2962FF.toInt(), // blue
        0xFF00D1B2.toInt(), // teal
        0xFF00E676.toInt(), // green
        0xFFFFD600.toInt(), // yellow
        0xFFFF6D00.toInt(), // orange
        0xFFFF1744.toInt(), // red
        0xFFFF2D95.toInt(), // pink
        0xFF7C4DFF.toInt(), // purple
    )
    val DEFAULT = COLORS[0]

    /** Every stored value the colour list offers, in the order of R.array.hilight_color_names. */
    val CHOICES = intArrayOf(APP_COLOR) + COLORS

    /** The colour to light: [color] itself, or for [APP_COLOR] the app's [appColor] if it has one. */
    fun resolve(color: Int, appColor: Int?): Int = when {
        color != APP_COLOR -> color
        appColor != null && Color.alpha(appColor) != 0 -> appColor or 0xFF000000.toInt()
        else -> DEFAULT
    }

    fun name(context: Context, color: Int): String {
        val names = context.resources.getStringArray(R.array.hilight_color_names)
        return CHOICES.indexOf(color).takeIf { it >= 0 }?.let { names[it] } ?: ""
    }
}

/**
 * The per-app rules, kept as one JSON document in the app's own preferences:
 * `{"version": 1, "rules": [{"pkg": …, "enabled": …, "color": …, "pattern": …, "durationMs": …,
 * "remindMinutes": …}]}`.
 * Unknown fields are ignored and missing ones take their defaults, so later versions can add
 * fields (contacts, keywords, quiet hours) without a migration.
 */
class RuleStore(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun all(): List<AppRule> {
        val json = prefs.getString(KEY_RULES, null) ?: return emptyList()
        return try {
            val rules = JSONObject(json).optJSONArray("rules") ?: JSONArray()
            (0 until rules.length()).mapNotNull { fromJson(rules.getJSONObject(it)) }
        } catch (e: JSONException) {
            Log.w(TAG, "Ignoring unreadable rules", e)
            emptyList()
        }
    }

    fun get(pkg: String): AppRule? = all().firstOrNull { it.pkg == pkg }

    fun put(rule: AppRule) = save(all().filterNot { it.pkg == rule.pkg } + rule)

    fun remove(pkg: String) {
        save(all().filterNot { it.pkg == pkg })
        prefs.edit().remove(KEY_SEEN_COLOR + pkg).apply()
    }

    /** The accent colour of the app's last notification, so a preview can show the real colour. */
    fun seenColor(pkg: String): Int? =
        if (prefs.contains(KEY_SEEN_COLOR + pkg)) prefs.getInt(KEY_SEEN_COLOR + pkg, 0) else null

    fun setSeenColor(pkg: String, color: Int) {
        if (color != seenColor(pkg)) prefs.edit().putInt(KEY_SEEN_COLOR + pkg, color).apply()
    }

    private fun save(rules: List<AppRule>) {
        val array = JSONArray()
        rules.forEach { array.put(toJson(it)) }
        val doc = JSONObject().put("version", VERSION).put("rules", array)
        prefs.edit().putString(KEY_RULES, doc.toString()).apply()
    }

    private fun toJson(rule: AppRule) = JSONObject()
        .put("pkg", rule.pkg)
        .put("enabled", rule.enabled)
        .put("color", rule.color)
        .put("pattern", rule.pattern.key)
        .put("durationMs", rule.durationMs)
        .put("remindMinutes", rule.remindMinutes)

    private fun fromJson(o: JSONObject): AppRule? {
        val pkg = o.optString("pkg").takeIf { it.isNotEmpty() } ?: return null
        return AppRule(
            pkg = pkg,
            enabled = o.optBoolean("enabled", true),
            color = o.optInt("color", Palette.DEFAULT),
            pattern = Pattern.fromKey(o.optString("pattern")),
            durationMs = o.optLong("durationMs", AppRule.DEFAULT_DURATION_MS),
            remindMinutes = o.optInt("remindMinutes", 0),
        )
    }

    private companion object {
        const val TAG = "HiLight"
        const val PREFS = "app_rules"
        const val KEY_RULES = "rules"
        const val KEY_SEEN_COLOR = "seen_color:"
        const val VERSION = 1
    }
}

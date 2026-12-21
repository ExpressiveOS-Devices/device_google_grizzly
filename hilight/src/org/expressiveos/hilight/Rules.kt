/*
 * SPDX-FileCopyrightText: 2026 Matt Evangelisti
 * SPDX-License-Identifier: Apache-2.0
 */

package org.expressiveos.hilight

import android.content.Context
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
) {
    companion object {
        const val DEFAULT_DURATION_MS = 10_000L
    }
}

/** The colours offered for rules: saturated ones, which look clean on the bar (white does not). */
object Palette {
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
}

/**
 * The per-app rules, kept as one JSON document in the app's own preferences:
 * `{"version": 1, "rules": [{"pkg": …, "enabled": …, "color": …, "pattern": …, "durationMs": …}]}`.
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

    fun remove(pkg: String) = save(all().filterNot { it.pkg == pkg })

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

    private fun fromJson(o: JSONObject): AppRule? {
        val pkg = o.optString("pkg").takeIf { it.isNotEmpty() } ?: return null
        return AppRule(
            pkg = pkg,
            enabled = o.optBoolean("enabled", true),
            color = o.optInt("color", Palette.DEFAULT),
            pattern = Pattern.fromKey(o.optString("pattern")),
            durationMs = o.optLong("durationMs", AppRule.DEFAULT_DURATION_MS),
        )
    }

    private companion object {
        const val TAG = "HiLight"
        const val PREFS = "app_rules"
        const val KEY_RULES = "rules"
        const val VERSION = 1
    }
}

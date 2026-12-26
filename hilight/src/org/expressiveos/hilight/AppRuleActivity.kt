/*
 * SPDX-FileCopyrightText: 2026 Matt Evangelisti
 * SPDX-License-Identifier: Apache-2.0
 */

package org.expressiveos.hilight

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import androidx.preference.ListPreference
import androidx.preference.Preference
import com.android.settingslib.collapsingtoolbar.CollapsingToolbarBaseActivity
import com.android.settingslib.collapsingtoolbar.R as ToolbarR
import com.android.settingslib.widget.MainSwitchPreference
import com.android.settingslib.widget.SettingsBasePreferenceFragment

/** Edits the rule for one app, named by [EXTRA_PACKAGE]. */
class AppRuleActivity : CollapsingToolbarBaseActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pkg = intent.getStringExtra(EXTRA_PACKAGE)
        if (pkg == null) {
            finish()
            return
        }
        title = appLabel(this, pkg)
        if (savedInstanceState == null) {
            supportFragmentManager
                .beginTransaction()
                .replace(ToolbarR.id.content_frame, AppRuleFragment().apply {
                    arguments = Bundle().apply { putString(EXTRA_PACKAGE, pkg) }
                })
                .commit()
        }
    }

    companion object {
        const val EXTRA_PACKAGE = "package"

        fun intent(context: Context, pkg: String): Intent =
            Intent(context, AppRuleActivity::class.java).putExtra(EXTRA_PACKAGE, pkg)
    }
}

class AppRuleFragment : SettingsBasePreferenceFragment() {

    private lateinit var rules: RuleStore
    private lateinit var pkg: String
    private lateinit var player: RingPlayer

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        setPreferencesFromResource(R.xml.hilight_app_rule, rootKey)
        val context = requireContext()
        rules = RuleStore(context)
        pkg = requireArguments().getString(AppRuleActivity.EXTRA_PACKAGE)!!
        player = RingPlayer(context)

        findPreference<MainSwitchPreference>("rule_enabled")!!.addOnSwitchChangeListener { _, on ->
            update { it.copy(enabled = on) }
        }
        findPreference<ListPreference>("rule_color")!!.apply {
            entryValues = Palette.CHOICES.map { it.toString() }.toTypedArray()
            setOnPreferenceChangeListener { _, value ->
                update { it.copy(color = (value as String).toInt()) }
                true
            }
        }
        findPreference<ListPreference>("rule_pattern")!!.apply {
            entries = Pattern.values().map { getString(it.label) }.toTypedArray()
            entryValues = Pattern.values().map { it.key }.toTypedArray()
            setOnPreferenceChangeListener { _, value ->
                update { it.copy(pattern = Pattern.fromKey(value as String)) }
                true
            }
        }
        findPreference<ListPreference>("rule_duration")!!.setOnPreferenceChangeListener { _, value ->
            update { it.copy(durationMs = (value as String).toLong()) }
            true
        }
        findPreference<ListPreference>("rule_remind")!!.setOnPreferenceChangeListener { _, value ->
            update { it.copy(remindMinutes = (value as String).toInt()) }
            true
        }
        findPreference<Preference>("rule_preview")!!.apply {
            isVisible = player.isAvailable
            setOnPreferenceClickListener {
                val rule = currentRule()
                val color = Palette.resolve(rule.color, rules.seenColor(pkg))
                player.play(Effects.build(player, rule.pattern, color, rule.durationMs))
                true
            }
        }
        findPreference<Preference>("rule_remove")!!.setOnPreferenceClickListener {
            player.stop()
            rules.remove(pkg)
            requireActivity().finish()
            true
        }
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    override fun onPause() {
        super.onPause()
        player.stop()
    }

    private fun currentRule(): AppRule = rules.get(pkg) ?: AppRule(pkg)

    /**
     * The colour's name with a dot in the colour the bar will show. For the app's own colour that
     * is the colour of its last notification, or blue (and a note) until it has posted one.
     */
    private fun colorSummary(rule: AppRule): CharSequence {
        val seen = rules.seenColor(pkg)
        val shown = Palette.resolve(rule.color, seen)
        val text = SpannableStringBuilder()
        val dotStart = text.length
        text.append("\u25CF")
        text.setSpan(ForegroundColorSpan(shown), dotStart, text.length,
            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        text.append("  ").append(Palette.name(requireContext(), rule.color))
        if (rule.color == Palette.APP_COLOR) {
            text.append(" · ").append(getString(
                if (seen != null) R.string.hilight_app_color_seen
                else R.string.hilight_app_color_not_seen))
        }
        return text
    }

    private fun update(change: (AppRule) -> AppRule) {
        rules.put(change(currentRule()))
        refresh()
    }

    private fun refresh() {
        val rule = currentRule()
        findPreference<MainSwitchPreference>("rule_enabled")!!.isChecked = rule.enabled
        findPreference<ListPreference>("rule_color")!!.apply {
            value = rule.color.toString()
            summary = colorSummary(rule)
            isEnabled = rule.enabled
        }
        findPreference<ListPreference>("rule_pattern")!!.apply {
            value = rule.pattern.key
            summary = getString(rule.pattern.label)
            isEnabled = rule.enabled
        }
        findPreference<ListPreference>("rule_duration")!!.apply {
            value = rule.durationMs.toString()
            summary = entry ?: ""
            isEnabled = rule.enabled
        }
        findPreference<ListPreference>("rule_remind")!!.apply {
            value = rule.remindMinutes.toString()
            summary = entry ?: ""
            isEnabled = rule.enabled
        }
        findPreference<Preference>("rule_preview")!!.isEnabled = rule.enabled
    }
}

/** The app's name, or its package name if it is not installed. */
fun appLabel(context: Context, pkg: String): CharSequence = try {
    val pm = context.packageManager
    pm.getApplicationInfo(pkg, 0).loadLabel(pm)
} catch (e: PackageManager.NameNotFoundException) {
    pkg
}

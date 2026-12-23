/*
 * SPDX-FileCopyrightText: 2026 Daryl Denson
 * SPDX-License-Identifier: Apache-2.0
 */

package org.expressiveos.hilight

import android.database.ContentObserver
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.content.Intent
import androidx.preference.Preference
import androidx.preference.PreferenceCategory
import androidx.preference.SwitchPreferenceCompat
import com.android.settingslib.widget.MainSwitchPreference
import com.android.settingslib.widget.SettingsBasePreferenceFragment

class HiLightFragment : SettingsBasePreferenceFragment() {

    private lateinit var mainSwitch: MainSwitchPreference
    private lateinit var triggers: Map<String, SwitchPreferenceCompat>
    private lateinit var previewPref: Preference
    private lateinit var preview: LightBarPreview
    private lateinit var appsCategory: PreferenceCategory
    private lateinit var addApp: Preference
    private lateinit var rules: RuleStore

    private val resolver get() = requireContext().contentResolver

    // Another app (or Pixel's own code) may change the settings while this screen is open.
    private val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) = refresh()
    }

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        setPreferencesFromResource(R.xml.hilight_settings, rootKey)
        preview = LightBarPreview(requireContext())

        mainSwitch = findPreference("hilight_main_switch")!!
        mainSwitch.addOnSwitchChangeListener { _, isChecked ->
            if (isChecked != HiLightSettings.isEnabled(resolver)) {
                HiLightSettings.setEnabled(resolver, isChecked)
            }
            refresh()
        }

        triggers = mapOf(
            HiLightSettings.KEY_GEMINI to findPreference<SwitchPreferenceCompat>("hilight_gemini")!!,
            HiLightSettings.KEY_FAVORITE_CALLS to
                findPreference<SwitchPreferenceCompat>("hilight_favorite_calls")!!,
            HiLightSettings.KEY_FAVORITE_MESSAGES to
                findPreference<SwitchPreferenceCompat>("hilight_favorite_messages")!!,
            HiLightSettings.KEY_APP_NOTIFICATIONS to
                findPreference<SwitchPreferenceCompat>("hilight_app_notifications")!!,
        )
        triggers.forEach { (key, pref) ->
            pref.setOnPreferenceChangeListener { _, newValue ->
                HiLightSettings.set(resolver, key, newValue as Boolean)
                refresh()
                true
            }
        }

        rules = RuleStore(requireContext())
        appsCategory = findPreference("hilight_category_apps")!!
        addApp = findPreference<Preference>("hilight_add_app")!!.apply {
            setOnPreferenceClickListener {
                startActivity(Intent(requireContext(), AppPickerActivity::class.java))
                true
            }
        }

        previewPref = findPreference<Preference>("hilight_preview")!!.apply {
            isVisible = preview.isAvailable
            setOnPreferenceClickListener {
                preview.play()
                true
            }
        }
    }

    override fun onResume() {
        super.onResume()
        HiLightSettings.TRIGGERS.forEach {
            resolver.registerContentObserver(Settings.Secure.getUriFor(it), false, observer)
        }
        refresh()
    }

    override fun onPause() {
        super.onPause()
        resolver.unregisterContentObserver(observer)
        preview.stop()
    }

    private fun refresh() {
        val enabled = HiLightSettings.isEnabled(resolver)
        mainSwitch.isChecked = enabled
        triggers.forEach { (key, pref) ->
            pref.isChecked = HiLightSettings.isOn(resolver, key)
            pref.isEnabled = enabled
        }
        previewPref.isEnabled = enabled
        refreshApps(enabled && HiLightSettings.isOn(resolver, HiLightSettings.KEY_APP_NOTIFICATIONS))
        if (!enabled) {
            preview.stop()
        }
    }

    /** One row per app rule, above "Add app"; they open the rule's page. */
    private fun refreshApps(enabled: Boolean) {
        val context = requireContext()
        for (i in appsCategory.preferenceCount - 1 downTo 0) {
            val pref = appsCategory.getPreference(i)
            if (pref !== addApp) appsCategory.removePreference(pref)
        }
        val colorNames = resources.getStringArray(R.array.hilight_color_names)
        rules.all()
            .map { it to appLabel(context, it.pkg).toString() }
            .sortedBy { it.second.lowercase() }
            .forEachIndexed { i, (rule, label) ->
                appsCategory.addPreference(Preference(context).apply {
                    key = "rule_" + rule.pkg
                    order = i
                    title = label
                    icon = try {
                        context.packageManager.getApplicationIcon(rule.pkg)
                    } catch (e: android.content.pm.PackageManager.NameNotFoundException) {
                        null
                    }
                    val color = Palette.COLORS.indexOf(rule.color).takeIf { it >= 0 }
                        ?.let { colorNames[it] } ?: ""
                    summary = if (rule.enabled) {
                        getString(R.string.hilight_rule_summary, getString(rule.pattern.label), color)
                    } else {
                        getString(R.string.hilight_rule_off)
                    }
                    setOnPreferenceClickListener {
                        startActivity(AppRuleActivity.intent(context, rule.pkg))
                        true
                    }
                })
            }
        appsCategory.isEnabled = enabled
        // The category alone does not grey out rows added to it later, so set each row too.
        for (i in 0 until appsCategory.preferenceCount) {
            appsCategory.getPreference(i).isEnabled = enabled
        }
    }
}

/*
 * SPDX-FileCopyrightText: 2026 Daryl Denson
 * SPDX-License-Identifier: Apache-2.0
 */

package org.expressiveos.hilight

import android.app.TimePickerDialog
import android.database.ContentObserver
import android.text.format.DateFormat
import java.time.LocalTime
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
    private lateinit var quietHours: QuietHours
    private lateinit var quietCategory: PreferenceCategory
    private lateinit var quietSwitch: SwitchPreferenceCompat
    private lateinit var quietStart: Preference
    private lateinit var quietEnd: Preference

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
            HiLightSettings.grantListenerAccessIfNeeded(requireContext())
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
                HiLightSettings.grantListenerAccessIfNeeded(requireContext())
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

        quietHours = QuietHours(requireContext())
        quietCategory = findPreference("hilight_category_quiet")!!
        quietSwitch = findPreference<SwitchPreferenceCompat>("hilight_quiet")!!.apply {
            setOnPreferenceChangeListener { _, newValue ->
                quietHours.enabled = newValue as Boolean
                refresh()
                true
            }
        }
        quietStart = findPreference<Preference>("hilight_quiet_start")!!.apply {
            setOnPreferenceClickListener {
                pickTime(quietHours.start) { quietHours.start = it }
                true
            }
        }
        quietEnd = findPreference<Preference>("hilight_quiet_end")!!.apply {
            setOnPreferenceClickListener {
                pickTime(quietHours.end) { quietHours.end = it }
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
        // App lighting may already be on without access, e.g. after its setting was restored
        HiLightSettings.grantListenerAccessIfNeeded(requireContext())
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
        val appsOn = enabled && HiLightSettings.isOn(resolver, HiLightSettings.KEY_APP_NOTIFICATIONS)
        refreshApps(appsOn)
        refreshQuietHours(appsOn)
        if (!enabled) {
            preview.stop()
        }
    }

    private fun refreshQuietHours(appsOn: Boolean) {
        quietSwitch.isChecked = quietHours.enabled
        quietStart.summary = formatTime(quietHours.start)
        quietEnd.summary = formatTime(quietHours.end)
        quietSwitch.isEnabled = appsOn
        quietStart.isEnabled = appsOn && quietHours.enabled
        quietEnd.isEnabled = appsOn && quietHours.enabled
    }

    private fun formatTime(minutes: Int): String = DateFormat.getTimeFormat(requireContext())
        .format(java.util.Date.from(LocalTime.of(minutes / 60, minutes % 60)
            .atDate(java.time.LocalDate.now())
            .atZone(java.time.ZoneId.systemDefault()).toInstant()))

    private fun pickTime(minutes: Int, onPicked: (Int) -> Unit) {
        TimePickerDialog(requireContext(), { _, hour, minute ->
            onPicked(hour * 60 + minute)
            refresh()
        }, minutes / 60, minutes % 60, DateFormat.is24HourFormat(requireContext())).show()
    }

    /** One row per app rule, above "Add app"; they open the rule's page. */
    private fun refreshApps(enabled: Boolean) {
        val context = requireContext()
        for (i in appsCategory.preferenceCount - 1 downTo 0) {
            val pref = appsCategory.getPreference(i)
            if (pref !== addApp) appsCategory.removePreference(pref)
        }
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
                    val color = Palette.name(context, rule.color)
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

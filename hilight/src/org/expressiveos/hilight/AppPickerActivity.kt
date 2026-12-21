/*
 * SPDX-FileCopyrightText: 2026 Matt Evangelisti
 * SPDX-License-Identifier: Apache-2.0
 */

package org.expressiveos.hilight

import android.content.Intent
import android.os.Bundle
import androidx.preference.Preference
import com.android.settingslib.collapsingtoolbar.CollapsingToolbarBaseActivity
import com.android.settingslib.collapsingtoolbar.R as ToolbarR
import com.android.settingslib.widget.SettingsBasePreferenceFragment

/** Lists the apps on the launcher that have no rule yet; picking one makes a rule for it. */
class AppPickerActivity : CollapsingToolbarBaseActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            supportFragmentManager
                .beginTransaction()
                .replace(ToolbarR.id.content_frame, AppPickerFragment())
                .commit()
        }
    }
}

class AppPickerFragment : SettingsBasePreferenceFragment() {

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        val context = requireContext()
        val pm = context.packageManager
        val rules = RuleStore(context)
        val taken = rules.all().map { it.pkg }.toSet() + context.packageName
        val screen = preferenceManager.createPreferenceScreen(context)
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        pm.queryIntentActivities(launcher, 0)
            .map { it.activityInfo.applicationInfo }
            .distinctBy { it.packageName }
            .filterNot { it.packageName in taken }
            .map { it to it.loadLabel(pm).toString() }
            .sortedBy { it.second.lowercase() }
            .forEach { (app, label) ->
                screen.addPreference(Preference(context).apply {
                    key = app.packageName
                    title = label
                    icon = app.loadIcon(pm)
                    setOnPreferenceClickListener {
                        rules.put(AppRule(app.packageName))
                        startActivity(AppRuleActivity.intent(context, app.packageName))
                        requireActivity().finish()
                        true
                    }
                })
            }
        preferenceScreen = screen
    }
}

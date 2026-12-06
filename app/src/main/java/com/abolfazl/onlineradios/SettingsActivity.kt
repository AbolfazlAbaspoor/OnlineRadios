package com.abolfazl.onlineradios

import android.content.SharedPreferences
import android.os.Bundle
import android.text.InputType
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat
import androidx.preference.PreferenceManager

class SettingsActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "Settings"
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        if (savedInstanceState == null) {
            supportFragmentManager.beginTransaction()
                .replace(android.R.id.content, SettingsFragment())
                .commit()
        }
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }
}

class SettingsFragment : PreferenceFragmentCompat(), SharedPreferences.OnSharedPreferenceChangeListener {

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        setPreferencesFromResource(R.xml.preferences, rootKey)

        findPreference<androidx.preference.EditTextPreference>(Prefs.SOURCE_URL)
            ?.setOnBindEditTextListener { editText ->
                editText.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            }

        findPreference<Preference>("sync_now")?.setOnPreferenceClickListener {
            syncNow()
            true
        }
        findPreference<Preference>("reset_channels")?.setOnPreferenceClickListener {
            confirmResetChannels()
            true
        }
        findPreference<Preference>("reset_all")?.setOnPreferenceClickListener {
            confirmResetAll()
            true
        }
        findPreference<Preference>("about")?.summary = "Online Radios 1.0"
        updateLastSync()
    }

    override fun onResume() {
        super.onResume()
        preferenceManager.sharedPreferences?.registerOnSharedPreferenceChangeListener(this)
    }

    override fun onPause() {
        preferenceManager.sharedPreferences?.unregisterOnSharedPreferenceChangeListener(this)
        super.onPause()
    }

    override fun onSharedPreferenceChanged(sharedPreferences: SharedPreferences?, key: String?) {
        val context = context ?: return
        when (key) {
            Prefs.THEME -> RadioApp.applyTheme(context)
            Prefs.SYNC_MODE, Prefs.SYNC_WIFI_ONLY, Prefs.SOURCE_URL -> SyncScheduler.apply(context)
        }
    }

    private fun updateLastSync() {
        val context = context ?: return
        findPreference<Preference>("last_sync")?.summary = ChannelStore.lastSyncSummary(context)
    }

    private fun syncNow() {
        val context = requireContext()
        val preference = findPreference<Preference>("sync_now")
        preference?.isEnabled = false
        preference?.summary = "Updating..."
        ChannelStore.syncAsync(context) { result ->
            if (!isAdded) return@syncAsync
            preference?.isEnabled = true
            preference?.summary = "Download the list from the web address now."
            Toast.makeText(context, result.message, Toast.LENGTH_LONG).show()
            updateLastSync()
        }
    }

    private fun confirmResetChannels() {
        AlertDialog.Builder(requireContext())
            .setTitle("Go back to the built-in channels?")
            .setMessage("The downloaded channel list will be deleted. Your web address stays.")
            .setPositiveButton("Delete it") { _, _ ->
                ChannelStore.resetRemote(requireContext())
                updateLastSync()
                Toast.makeText(requireContext(), "Using the built-in channels", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun confirmResetAll() {
        AlertDialog.Builder(requireContext())
            .setTitle("Reset all settings?")
            .setMessage("Every setting, including the web address, goes back to its default.")
            .setPositiveButton("Reset") { _, _ ->
                val context = requireContext()
                Prefs.of(context).edit().clear().commit()
                PreferenceManager.setDefaultValues(context, R.xml.preferences, true)
                RadioApp.applyTheme(context)
                SyncScheduler.apply(context)
                requireActivity().recreate()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }
}

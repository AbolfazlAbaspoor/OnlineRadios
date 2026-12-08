package com.abolfazl.onlineradios

import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat
import androidx.preference.PreferenceManager
import org.json.JSONArray
import org.json.JSONObject

class SettingsActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeManager.apply(this)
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

    private val exportLauncher =
        registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
            if (uri != null) exportSettings(uri)
        }

    private val importLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) importSettings(uri)
        }

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        setPreferencesFromResource(R.xml.preferences, rootKey)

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
        findPreference<Preference>("languages_open")?.setOnPreferenceClickListener {
            LanguageDialog.show(requireContext(), false)
            true
        }
        findPreference<Preference>("suggest_radio")?.setOnPreferenceClickListener {
            SuggestDialog.show(requireContext())
            true
        }
        findPreference<Preference>("join_channel")?.setOnPreferenceClickListener {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(MainActivity.CHANNEL_URL)))
            } catch (e: Exception) {
                Toast.makeText(requireContext(), "Could not open the link", Toast.LENGTH_LONG).show()
            }
            true
        }
        findPreference<Preference>("home_layout_open")?.setOnPreferenceClickListener {
            startActivity(Intent(requireContext(), HomeLayoutActivity::class.java))
            true
        }
        findPreference<Preference>("export_settings")?.setOnPreferenceClickListener {
            exportLauncher.launch("online-radios-settings.json")
            true
        }
        findPreference<Preference>("import_settings")?.setOnPreferenceClickListener {
            importLauncher.launch(arrayOf("application/json", "text/plain", "application/octet-stream"))
            true
        }
        val version = try {
            requireContext().packageManager.getPackageInfo(requireContext().packageName, 0).versionName
        } catch (e: Exception) {
            ""
        }
        findPreference<Preference>("about")?.summary = "Online Radios $version"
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
            // The colors of this screen change too, so build it again.
            Prefs.PALETTE, Prefs.AMOLED -> activity?.recreate()
            Prefs.SYNC_MODE, Prefs.SYNC_WIFI_ONLY -> SyncScheduler.apply(context)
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
            preference?.summary = "Download the channel list now."
            Toast.makeText(context, result.message, Toast.LENGTH_LONG).show()
            updateLastSync()
        }
    }

    private fun exportSettings(uri: Uri) {
        val context = requireContext()
        try {
            val settings = JSONObject()
            for ((key, value) in Prefs.of(context).all) {
                if (key == Prefs.SLEEP_DEADLINE) continue
                val entry = JSONObject()
                when (value) {
                    is Boolean -> entry.put("type", "boolean").put("value", value)
                    is Int -> entry.put("type", "int").put("value", value)
                    is Long -> entry.put("type", "long").put("value", value)
                    is Float -> entry.put("type", "float").put("value", value.toDouble())
                    is String -> entry.put("type", "string").put("value", value)
                    is Set<*> -> entry.put("type", "set").put("value", JSONArray(value.map { it.toString() }))
                    else -> continue
                }
                settings.put(key, entry)
            }
            val root = JSONObject().put("app", "online-radios").put("version", 1).put("settings", settings)
            context.contentResolver.openOutputStream(uri)?.use {
                it.write(root.toString(2).toByteArray(Charsets.UTF_8))
            }
            Toast.makeText(context, "Settings exported", Toast.LENGTH_LONG).show()
        } catch (e: Exception) {
            Toast.makeText(context, "Could not export: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun importSettings(uri: Uri) {
        val context = requireContext()
        try {
            val text = context.contentResolver.openInputStream(uri)?.use {
                it.readBytes().toString(Charsets.UTF_8)
            } ?: throw IllegalStateException("empty file")
            val root = JSONObject(text)
            if (root.optString("app") != "online-radios") {
                throw IllegalStateException("this is not a settings file of this app")
            }
            val settings = root.getJSONObject("settings")
            val editor = Prefs.of(context).edit()
            var count = 0
            for (key in settings.keys()) {
                if (key == Prefs.SLEEP_DEADLINE || key == "channel_source_url" || key == "include_builtin") continue
                val entry = settings.getJSONObject(key)
                when (entry.getString("type")) {
                    "boolean" -> editor.putBoolean(key, entry.getBoolean("value"))
                    "int" -> editor.putInt(key, entry.getInt("value"))
                    "long" -> editor.putLong(key, entry.getLong("value"))
                    "float" -> editor.putFloat(key, entry.getDouble("value").toFloat())
                    "string" -> editor.putString(key, entry.getString("value"))
                    "set" -> {
                        val array = entry.getJSONArray("value")
                        editor.putStringSet(key, (0 until array.length()).map { array.getString(it) }.toSet())
                    }
                    else -> continue
                }
                count++
            }
            editor.commit()
            RadioApp.applyTheme(context)
            SyncScheduler.apply(context)
            Toast.makeText(context, "Imported $count settings", Toast.LENGTH_LONG).show()
            requireActivity().recreate()
        } catch (e: Exception) {
            Toast.makeText(context, "Could not import: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun confirmResetChannels() {
        AlertDialog.Builder(requireContext())
            .setTitle("Go back to the built-in channels?")
            .setMessage("The downloaded channel list will be deleted. Update it again to get the full list.")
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
            .setMessage("Every setting goes back to its default.")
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

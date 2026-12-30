package com.abolfazl.onlineradios

import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat

/**
 * Settings are split into pages: a short menu first, and one small page for each topic.
 */
class SettingsActivity : AppCompatActivity(), PreferenceFragmentCompat.OnPreferenceStartFragmentCallback {

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeManager.apply(this)
        super.onCreate(savedInstanceState)
        title = getString(R.string.settings)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        if (savedInstanceState == null) {
            supportFragmentManager.beginTransaction()
                .replace(android.R.id.content, SettingsRootFragment())
                .commit()
        }
    }

    // Opens a settings page when its entry in the menu is chosen.
    override fun onPreferenceStartFragment(
        caller: PreferenceFragmentCompat,
        pref: Preference
    ): Boolean {
        val fragment = supportFragmentManager.fragmentFactory
            .instantiate(classLoader, pref.fragment ?: return false)
        fragment.arguments = pref.extras
        supportFragmentManager.beginTransaction()
            .replace(android.R.id.content, fragment)
            .addToBackStack(null)
            .commit()
        title = pref.title
        return true
    }

    override fun onSupportNavigateUp(): Boolean {
        if (supportFragmentManager.backStackEntryCount > 0) {
            supportFragmentManager.popBackStack()
        } else {
            finish()
        }
        return true
    }
}

/** The menu of settings pages. */
class SettingsRootFragment : DescribedPrefsFragment() {

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        setPreferencesFromResource(R.xml.prefs_root, rootKey)
    }

    override fun onResume() {
        super.onResume()
        activity?.title = getString(R.string.settings)
    }
}

/** One settings page. Which page is given in the arguments. */
class SettingsPageFragment : DescribedPrefsFragment(), SharedPreferences.OnSharedPreferenceChangeListener {

    private val btPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) {
                findPreference<androidx.preference.SwitchPreferenceCompat>("bt_autoplay")?.isChecked = true
            } else {
                Toast.makeText(requireContext(), S.t(R.string.bt_perm_denied), Toast.LENGTH_LONG).show()
            }
        }

    private fun hasBluetoothPermission(): Boolean =
        android.os.Build.VERSION.SDK_INT < 31 ||
            androidx.core.content.ContextCompat.checkSelfPermission(
                requireContext(), android.Manifest.permission.BLUETOOTH_CONNECT
            ) == android.content.pm.PackageManager.PERMISSION_GRANTED

    /** The paired devices; the ones ticked start the radio. None ticked means any Bluetooth audio device. */
    private fun chooseBluetoothDevices() {
        if (!hasBluetoothPermission()) {
            btPermission.launch(android.Manifest.permission.BLUETOOTH_CONNECT)
            return
        }
        val devices = try {
            val manager = requireContext().getSystemService(android.bluetooth.BluetoothManager::class.java)
            manager?.adapter?.bondedDevices?.toList().orEmpty()
        } catch (e: SecurityException) {
            emptyList()
        }
        if (devices.isEmpty()) {
            Toast.makeText(requireContext(), S.t(R.string.bt_none_paired), Toast.LENGTH_LONG).show()
            return
        }
        val prefs = Prefs.of(requireContext())
        val saved = prefs.getStringSet(Prefs.BT_DEVICES, emptySet()) ?: emptySet()
        val labels = devices.map { it.name ?: it.address }.toTypedArray()
        val checked = BooleanArray(devices.size) { devices[it].address in saved }
        AlertDialog.Builder(requireContext())
            .setTitle(S.t(R.string.bt_pick_title))
            .setMultiChoiceItems(labels, checked) { _, which, isChecked -> checked[which] = isChecked }
            .setPositiveButton(S.t(R.string.pl_save)) { _, _ ->
                val set = devices.filterIndexed { i, _ -> checked[i] }.map { it.address }.toSet()
                prefs.edit().putStringSet(Prefs.BT_DEVICES, set).apply()
            }
            .setNegativeButton(S.t(R.string.pl_cancel), null)
            .show()
    }

    private val exportLauncher =
        registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
            if (uri != null) exportSettings(uri)
        }

    private val importLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) importSettings(uri)
        }

    private var pageTitle = ""

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        val page = arguments?.getString("page") ?: "other"
        val resource = resources.getIdentifier("prefs_$page", "xml", requireContext().packageName)
        setPreferencesFromResource(resource, rootKey)
        val titleId = resources.getIdentifier("p_page_${page}_t", "string", requireContext().packageName)
        pageTitle = if (titleId != 0) getString(titleId) else getString(R.string.settings)

        // Each page has only some of these. A missing one is simply skipped.
        click("sync_now") { syncNow() }
        click("reset_channels") { confirmResetChannels() }
        click("reset_all") { confirmResetAll() }
        click("languages_open") { LanguageDialog.show(requireContext(), false) }
        click("suggest_radio") { SuggestDialog.show(requireContext()) }
        click("join_channel") {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(MainActivity.CHANNEL_URL)))
            } catch (e: Exception) {
                Toast.makeText(requireContext(), S.t(R.string.up_link_failed), Toast.LENGTH_LONG).show()
            }
        }
        click("home_layout_open") { startActivity(Intent(requireContext(), HomeLayoutActivity::class.java)) }
        click("more_customize") { MoreActivity.showCustomizeDialog(requireContext()) {} }
        click("equalizer_open") { startActivity(Intent(requireContext(), EqualizerActivity::class.java)) }
        findPreference<Preference>("review_open")?.isVisible = Review.isOwner(requireContext())
        click("review_open") { startActivity(Intent(requireContext(), ReviewActivity::class.java)) }
        (activity as? androidx.appcompat.app.AppCompatActivity)?.let { host ->
            findPreference<Preference>("update_install")?.isVisible = UpdateManager.readyFile(host) != null
            findPreference<Preference>("update_progress")?.isVisible = UpdateManager.isDownloading(host)
            click("update_progress") { UpdateManager.showProgress(host) }
            click("update_now") { UpdateManager.check(host, manual = true) }
            click("update_install") { UpdateManager.install(host) }
        }
        click("changes_open") { startActivity(Intent(requireContext(), ChangesActivity::class.java)) }
        click("rec_open") { startActivity(Intent(requireContext(), RecordingsActivity::class.java)) }
        findPreference<androidx.preference.SwitchPreferenceCompat>("bt_autoplay")?.setOnPreferenceChangeListener { _, newValue ->
            if (newValue == true && !hasBluetoothPermission()) {
                btPermission.launch(android.Manifest.permission.BLUETOOTH_CONNECT)
                false
            } else {
                true
            }
        }
        click("bt_devices") { chooseBluetoothDevices() }
        click("alarm_open") { startActivity(Intent(requireContext(), AlarmActivity::class.java)) }
        click("history_open") { startActivity(Intent(requireContext(), HistoryActivity::class.java)) }
        click("cloud_open") { startActivity(Intent(requireContext(), AccountActivity::class.java)) }
        click("export_settings") { exportLauncher.launch("online-radios-settings.json") }
        click("import_settings") {
            importLauncher.launch(arrayOf("application/json", "text/plain", "application/octet-stream"))
        }

        val version = try {
            requireContext().packageManager.getPackageInfo(requireContext().packageName, 0).versionName
        } catch (e: Exception) {
            ""
        }
        findPreference<Preference>("about")?.summary = S.t(R.string.up_app_version, version)
        updateLastSync()
    }

    private fun click(key: String, action: () -> Unit) {
        findPreference<Preference>(key)?.setOnPreferenceClickListener {
            action()
            true
        }
    }

    override fun onResume() {
        super.onResume()
        activity?.title = pageTitle
        preferenceManager.sharedPreferences?.registerOnSharedPreferenceChangeListener(this)
        updateLastSync()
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
            "app_language" -> RadioApp.applyLanguage(context)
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
        preference?.summary = getString(R.string.pref_updating)
        ChannelStore.syncAsync(context) { result ->
            if (!isAdded) return@syncAsync
            preference?.isEnabled = true
            preference?.summary = null
            Toast.makeText(context, result.message, Toast.LENGTH_LONG).show()
            updateLastSync()
        }
    }

    private fun exportSettings(uri: Uri) {
        val context = requireContext()
        try {
            context.contentResolver.openOutputStream(uri)?.use {
                it.write(BackupData.collect(context).toByteArray(Charsets.UTF_8))
            }
            Toast.makeText(context, S.t(R.string.up_exported), Toast.LENGTH_LONG).show()
        } catch (e: Exception) {
            Toast.makeText(context, S.t(R.string.up_export_failed, e.message), Toast.LENGTH_LONG).show()
        }
    }

    private fun importSettings(uri: Uri) {
        val context = requireContext()
        val parsed = try {
            val text = context.contentResolver.openInputStream(uri)?.use {
                it.readBytes().toString(Charsets.UTF_8)
            } ?: throw IllegalStateException(S.t(R.string.up_empty_file))
            BackupData.parse(text)
        } catch (e: Exception) {
            Toast.makeText(context, S.t(R.string.up_import_failed, e.message), Toast.LENGTH_LONG).show()
            return
        }
        AlertDialog.Builder(context)
            .setTitle(S.t(R.string.up_import_title))
            .setMessage(S.t(R.string.up_import_msg))
            .setPositiveButton(S.t(R.string.up_replace)) { _, _ ->
                val count = BackupData.apply(context, parsed)
                Toast.makeText(context, S.t(R.string.up_imported, count), Toast.LENGTH_LONG).show()
                requireActivity().recreate()
            }
            .setNegativeButton(S.t(R.string.up_cancel), null)
            .show()
    }

    private fun confirmResetChannels() {
        AlertDialog.Builder(requireContext())
            .setTitle(S.t(R.string.up_reset_ch_title))
            .setMessage(S.t(R.string.up_reset_ch_msg))
            .setPositiveButton(S.t(R.string.up_delete_it)) { _, _ ->
                ChannelStore.resetRemote(requireContext())
                updateLastSync()
                Toast.makeText(requireContext(), S.t(R.string.up_using_builtin), Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton(S.t(R.string.up_cancel), null)
            .show()
    }

    private fun confirmResetAll() {
        AlertDialog.Builder(requireContext())
            .setTitle(S.t(R.string.up_reset_all_title))
            .setMessage(S.t(R.string.up_reset_all_msg))
            .setPositiveButton(S.t(R.string.up_reset)) { _, _ ->
                val context = requireContext()
                val prefs = Prefs.of(context)
                val editor = prefs.edit()
                for (key in prefs.all.keys) {
                    if (!key.startsWith("cloud_") && key != Prefs.DEFAULTS_VERSION) editor.remove(key)
                }
                editor.commit()
                Prefs.setDefaults(context)
                RadioApp.applyTheme(context)
                SyncScheduler.apply(context)
                requireActivity().recreate()
            }
            .setNegativeButton(S.t(R.string.up_cancel), null)
            .show()
    }
}

/**
 * Base for the settings screens. Each option has a TalkBack action named "Description"
 * (and a long press) that shows what the option does in an alert, instead of a text under the option.
 */
abstract class DescribedPrefsFragment : PreferenceFragmentCompat() {

    override fun onViewCreated(view: android.view.View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        listView.addOnChildAttachStateChangeListener(object : androidx.recyclerview.widget.RecyclerView.OnChildAttachStateChangeListener {
            override fun onChildViewAttachedToWindow(child: android.view.View) = attachDescription(child)
            override fun onChildViewDetachedFromWindow(child: android.view.View) {}
        })
    }

    private fun allPreferences(group: androidx.preference.PreferenceGroup, into: MutableList<Preference>) {
        for (i in 0 until group.preferenceCount) {
            val item = group.getPreference(i)
            if (item is androidx.preference.PreferenceGroup) allPreferences(item, into) else into.add(item)
        }
    }

    private fun descriptionFor(key: String?): Int =
        if (key == null) 0 else resources.getIdentifier("p_${key}_d", "string", requireContext().packageName)

    private fun attachDescription(child: android.view.View) {
        val context = context ?: return
        val titleView = child.findViewById<android.widget.TextView>(android.R.id.title)
        val title = titleView?.text?.toString()
        val list = ArrayList<Preference>()
        allPreferences(preferenceScreen, list)
        val preference = if (title == null) null else list.firstOrNull { it.title?.toString() == title }
        val resId = descriptionFor(preference?.key)
        val oldAction = child.getTag(R.id.desc_action_id) as? Int
        if (preference == null || resId == 0) {
            if (oldAction != null) {
                androidx.core.view.ViewCompat.removeAccessibilityAction(child, oldAction)
                child.setTag(R.id.desc_action_id, null)
                child.setOnLongClickListener(null)
                child.isLongClickable = false
            }
            return
        }
        val show = {
            androidx.appcompat.app.AlertDialog.Builder(context)
                .setTitle(preference.title)
                .setMessage(getString(resId))
                .setPositiveButton(R.string.ok, null)
                .show()
            Unit
        }
        val id = androidx.core.view.ViewCompat.addAccessibilityAction(child, getString(R.string.desc_action)) { _, _ ->
            show()
            true
        }
        child.setTag(R.id.desc_action_id, id)
        child.setOnLongClickListener {
            show()
            true
        }
    }
}

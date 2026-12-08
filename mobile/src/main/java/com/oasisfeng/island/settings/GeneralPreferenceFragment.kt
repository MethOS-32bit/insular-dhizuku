@file:Suppress("DEPRECATION")

package com.oasisfeng.island.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build.VERSION.SDK_INT
import android.os.Build.VERSION_CODES.O
import android.os.Build.VERSION_CODES.P
import android.os.Bundle
import android.os.Handler
import android.preference.Preference
import android.preference.TwoStatePreference
import android.widget.Toast
import androidx.annotation.RequiresApi
import com.oasisfeng.android.ui.Dialogs
import com.oasisfeng.island.appops.AppOpsCompat.GET_APP_OPS_STATS
import com.oasisfeng.island.mobile.R
import com.oasisfeng.island.settings.IslandSettings.BooleanSetting
import com.oasisfeng.island.shortcut.IslandAppShortcut
import com.oasisfeng.island.util.DPM
import com.oasisfeng.island.MainActivity
import com.oasisfeng.island.util.DevicePolicies
import com.oasisfeng.island.util.DhizukuOwner
import com.oasisfeng.island.util.Users
import com.oasisfeng.island.util.Modules
import com.oasisfeng.island.util.Permissions
import eu.chainfire.libsuperuser.Shell
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * General preferences in Settings
 *
 * Extracted from SettingsActivity by Oasis on 2019/7/17.
 */
class GeneralPreferenceFragment: SettingsActivity.SubPreferenceFragment(R.xml.pref_general) {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val context = activity; val settings = IslandSettings(context)

        if (SDK_INT >= O) setup<Preference>(R.string.key_launch_shortcut_prefix) { remove(this) }

        setup<TwoStatePreference>(R.string.key_use_dhizuku) {
            val dpm = context.getSystemService(DPM::class.java)
            if (! Users.isParentProfile() || dpm.isDeviceOwnerApp(Modules.MODULE_ENGINE)) return@setup remove(this)  // Not needed as real device owner.
            if (! DhizukuOwner.isInstalled(context)) {
                isChecked = false; isEnabled = false; setSummary(R.string.pref_use_dhizuku_not_installed); return@setup }
            isChecked = DhizukuOwner.isEnabled(context)
            onChange { enabling -> false/* applied asynchronously */.also {
                if (! enabling) {
                    DhizukuOwner.setEnabled(context, false); isChecked = false
                    return@also restartMainUi() }
                if (! DhizukuOwner.isAvailable(context)) return@also Toast.makeText(context, R.string.toast_dhizuku_unavailable, Toast.LENGTH_LONG).show()
                DhizukuOwner.requestPermission(context) { granted ->
                    if (! granted) return@requestPermission Toast.makeText(context, R.string.toast_dhizuku_permission_denied, Toast.LENGTH_LONG).show()
                    DhizukuOwner.setEnabled(context, true); isChecked = true
                    Toast.makeText(context, R.string.toast_dhizuku_enabled, Toast.LENGTH_LONG).show()
                    restartMainUi() }}}}

        setupSetting(settings.DynamicShortcutLabel(), visible = SDK_INT >= O, onChange = @RequiresApi(O) { true.also {
            Toast.makeText(context, R.string.prompt_updating_shortcuts, Toast.LENGTH_LONG).show()
            Handler().post { IslandAppShortcut.updateAllInActiveProfiles(context) }}})

        setup<TwoStatePreference>(R.string.key_show_admin_message) {
            val policies by lazy { DevicePolicies(context) }
            if (! policies.isProfileOrDeviceOwnerOnCallingUser) return@setup remove(this)

            isChecked = policies.invoke(DPM::getShortSupportMessage) != null
            onChange { enabled -> true.also {
                policies.execute(DPM::setShortSupportMessage, if (enabled) getText(com.oasisfeng.island.shared.R.string.device_admin_support_message_short) else null)
                policies.execute(DPM::setLongSupportMessage, if (enabled) getText(com.oasisfeng.island.shared.R.string.device_admin_support_message_long) else null) }}}

        setup<TwoStatePreference>(R.string.key_preserve_app_ops) {
            if (SDK_INT < P) return@setup remove(this)
            if (Permissions.has(context, GET_APP_OPS_STATS)) lock(true)
            else onChange { enabled -> false/* never toggle instantly */.also {
                if (! enabled || refreshActivationStateForPreserveAppOps()) return@also
                CoroutineScope(Dispatchers.Main).launch {
                    val cmd = "pm grant " + Modules.MODULE_ENGINE + " " + GET_APP_OPS_STATS
                    launch(Dispatchers.IO) { Shell.SU.run(cmd) }.join()

                    if (refreshActivationStateForPreserveAppOps()) return@launch
                    Dialogs.buildAlert(context, null, getString(R.string.prompt_adb_app_ops_command) + "\n\n" + cmd)
                            .withOkButton { refreshActivationStateForPreserveAppOps() }
                            .setNeutralButton(R.string.action_copy) { _,_ ->
                                val cm = context?.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                cm?.setPrimaryClip(ClipData.newPlainText(null, cmd))
                            }.show() }}}}

        setupSetting(settings.AppSettingsHelper())
        setupSetting(settings.AppSettingsHelperExtended())
    }

    private fun restartMainUi() {
        val activity = activity ?: return
        activity.finishAffinity()
        activity.startActivity(Intent(activity, MainActivity::class.java))
    }

    private fun setupSetting(setting: BooleanSetting, visible: Boolean = true, onChange: (Preference.() -> Boolean)? = null)
            = setup<TwoStatePreference>(setting.prefKeyResId) {
        if (! visible) return@setup remove(this)
        isChecked = setting.enabled
        onChange { enabled -> onChange?.invoke(this) != false && setting.set(enabled) }}

    private fun TwoStatePreference.refreshActivationStateForPreserveAppOps(): Boolean {
        return Permissions.has(activity ?: return false, GET_APP_OPS_STATS).also { if (it) lock(true) }
    }
}

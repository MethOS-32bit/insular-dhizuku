package com.oasisfeng.island.hail

import android.app.Activity
import android.app.ActivityOptions
import android.app.AlertDialog
import android.app.PendingIntent
import android.app.PendingIntent.FLAG_IMMUTABLE
import android.app.PendingIntent.FLAG_UPDATE_CURRENT
import android.app.admin.DevicePolicyManager
import android.app.admin.DevicePolicyManager.PERMISSION_GRANT_STATE_GRANTED
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build.VERSION.SDK_INT
import android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE
import android.os.UserHandle
import android.util.Log
import android.widget.Toast
import com.oasisfeng.android.content.pm.LauncherAppsCompat
import com.oasisfeng.island.data.IslandAppInfo
import com.oasisfeng.island.mobile.R
import com.oasisfeng.island.shuttle.Shuttle
import com.oasisfeng.island.util.DevicePolicies
import com.oasisfeng.island.util.Users
import com.oasisfeng.island.util.Users.Companion.isParentProfile

/**
 * Integration with [Hail](https://github.com/aistra0528/Hail), an open-source app freezer, replacing Greenify.
 *
 * Division of labor: Insular (the profile owner of Island) does the actual freezing, while Hail decides *when*
 * (auto-freeze after screen-off, tags, quick-settings tile, shortcuts...).
 *
 *  - Inside Island: Hail runs its "Island" working mode, which sends `com.oasisfeng.island.action.FREEZE` requests
 *    to Insular (package `com.oasisfeng.island.fdroid`). Those require `FREEZE_PACKAGE` / `SUSPEND_PACKAGE`
 *    runtime permissions, which Insular grants to Hail automatically here, as profile owner.
 *  - In mainland: Hail freezes by itself in its "Dhizuku" or "Device Owner" mode. No grant is needed.
 *
 * "Auto-freeze with Hail" opens Hail's per-app sheet (`ACTION_SHOW_APP_INFO`) in the app's user,
 * whose "Freeze" entry adds the app to Hail's list.
 */
object HailClient {

    const val PACKAGE = "com.aistra.hail"
    private const val PERMISSION_FREEZE_PACKAGE = "com.oasisfeng.island.permission.FREEZE_PACKAGE"
    private const val PERMISSION_SUSPEND_PACKAGE = "com.oasisfeng.island.permission.SUSPEND_PACKAGE"
    private const val URL_DOWNLOAD = "https://f-droid.org/packages/$PACKAGE/"
    private const val PREF_EXPLAINED = "hail_explained"

    @JvmStatic fun isInstalled(context: Context, user: UserHandle) =
        LauncherAppsCompat(context).getApplicationInfoNoThrows(PACKAGE, 0, user) != null

    /** Entry point for the "Auto-freeze with Hail" action on an app. */
    @JvmStatic fun requestAutoFreeze(activity: Activity, app: IslandAppInfo) {
        if (! isInstalled(activity, app.user)) return promptInstallation(activity, app.user)
        val prefs = activity.getSharedPreferences("hail", Context.MODE_PRIVATE)
        if (prefs.getBoolean(PREF_EXPLAINED, false)) return addToHail(activity, app)

        val inIsland = ! app.user.isParentProfile()
        AlertDialog.Builder(activity).setTitle(R.string.dialog_hail_title)
            .setMessage(if (inIsland) R.string.dialog_hail_explanation_island else R.string.dialog_hail_explanation_mainland)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.action_continue) { _, _ ->
                prefs.edit().putBoolean(PREF_EXPLAINED, true).apply()
                addToHail(activity, app) }.show()
    }

    /** Grant Hail the Island API permissions in [profile], e.g. right after Hail is installed or cloned there. */
    @JvmStatic fun grantPermissionsInIsland(context: Context, profile: UserHandle) {
        if (profile.isParentProfile()) return
        Shuttle(context, to = profile).launchNoThrows { grantIslandApiPermissions(this) }
    }

    private fun addToHail(activity: Activity, app: IslandAppInfo) {
        val pkg = app.packageName
        val pi: PendingIntent? = if (app.user == Users.current()) prepare(activity, pkg)
            else Shuttle(activity, to = app.user).invokeNoThrows(with = pkg) { prepare(this, it) }
        if (pi == null) return Toast.makeText(activity, R.string.toast_hail_failed, Toast.LENGTH_LONG).show()
        try {   // Hail lives in another user: start it with our foreground privilege (opt-in required since Android 14).
            val options = if (SDK_INT < UPSIDE_DOWN_CAKE) null else ActivityOptions.makeBasic()
                .setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED).toBundle()
            pi.send(activity, 0, null, null, null, null, options)
        } catch (e: PendingIntent.CanceledException) {
            Log.w(TAG, "Error starting Hail", e)
            Toast.makeText(activity, R.string.toast_hail_failed, Toast.LENGTH_LONG).show()
        }
    }

    /** Runs in the user where the app lives. @return PendingIntent to Hail's sheet for [pkg], or null if Hail is absent. */
    private fun prepare(context: Context, pkg: String): PendingIntent? {
        grantIslandApiPermissions(context)
        val intent = Intent(Intent.ACTION_SHOW_APP_INFO).setPackage(PACKAGE)
            .putExtra(Intent.EXTRA_PACKAGE_NAME, pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (context.packageManager.resolveActivity(intent, 0) == null) return null
        return PendingIntent.getActivity(context, pkg.hashCode(), intent, FLAG_IMMUTABLE or FLAG_UPDATE_CURRENT)
    }

    /** As profile owner, pre-grant the permissions Hail's "Island" working mode needs. No-op elsewhere. */
    private fun grantIslandApiPermissions(context: Context) {
        val policies = DevicePolicies(context)
        if (! policies.isProfileOwner) return
        for (permission in arrayOf(PERMISSION_FREEZE_PACKAGE, PERMISSION_SUSPEND_PACKAGE)) try {
            policies.invoke(DevicePolicyManager::setPermissionGrantState, PACKAGE, permission, PERMISSION_GRANT_STATE_GRANTED)
        } catch (e: RuntimeException) { Log.w(TAG, "Error granting $permission to Hail", e) }
    }

    private fun promptInstallation(activity: Activity, user: UserHandle) {
        val inIsland = ! user.isParentProfile()
        val inMainland = inIsland && isInstalled(activity, Users.parentProfile)
        AlertDialog.Builder(activity).setTitle(R.string.dialog_hail_title)
            .setMessage(when {
                inMainland -> R.string.dialog_hail_clone_into_island    // Use Insular's own "Clone" on Hail in mainland.
                inIsland -> R.string.dialog_hail_not_installed_island
                else -> R.string.dialog_hail_not_installed })
            .setNegativeButton(android.R.string.cancel, null)
            .apply { if (! inMainland) setPositiveButton(R.string.action_install) { _, _ -> openDownloadPage(activity) }}
            .show()
    }

    @JvmStatic fun openDownloadPage(context: Context) {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$PACKAGE")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try { context.startActivity(intent) }
        catch (e: ActivityNotFoundException) {
            try { context.startActivity(intent.setData(Uri.parse(URL_DOWNLOAD))) } catch (ignored: ActivityNotFoundException) {}
        }
    }

    private const val TAG = "Island.Hail"
}

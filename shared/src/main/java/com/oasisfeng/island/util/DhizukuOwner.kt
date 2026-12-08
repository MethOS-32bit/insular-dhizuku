package com.oasisfeng.island.util

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build.VERSION.SDK_INT
import android.os.Build.VERSION_CODES.P
import android.os.IBinder
import android.os.IInterface
import android.util.Log
import androidx.annotation.MainThread
import com.rosan.dhizuku.api.Dhizuku
import com.rosan.dhizuku.api.DhizukuRequestPermissionListener
import org.lsposed.hiddenapibypass.HiddenApiBypass

/**
 * Bridge to the device owner privilege shared by [Dhizuku](https://github.com/iamr0s/Dhizuku).
 *
 * Insular normally needs to be the device owner itself to manage apps in the owner user ("mainland").
 * With Dhizuku active as device owner, Insular can borrow that privilege instead: we take a regular
 * [DevicePolicyManager] bound to Dhizuku's package identity and swap its internal `IDevicePolicyManager`
 * binder for one wrapped by [Dhizuku.binderWrapper], so every transaction runs inside Dhizuku's process.
 * Existing code keeps calling public SDK methods, passing [admin] (Dhizuku's admin component) as the admin.
 *
 * Opt-in: nothing here talks to Dhizuku until the user enables it in Settings or setup ([isEnabled]).
 */
object DhizukuOwner {

    class Owner(val manager: DevicePolicyManager, val admin: ComponentName)

    const val DHIZUKU_PACKAGE = "com.rosan.dhizuku"
    private const val PREFS = "dhizuku"
    private const val PREF_KEY_ENABLED = "enabled"

    @Volatile private var sOwner: Owner? = null

    @JvmStatic fun isEnabled(context: Context) = prefs(context).getBoolean(PREF_KEY_ENABLED, false)

    @JvmStatic fun setEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(PREF_KEY_ENABLED, enabled).apply()
        if (! enabled) sOwner = null
    }

    @JvmStatic fun isInstalled(context: Context) = try {
        context.packageManager.getApplicationInfo(DHIZUKU_PACKAGE, 0); true
    } catch (e: PackageManager.NameNotFoundException) { false }

    /**
     * @return the Dhizuku-backed device owner, or null if not opted in, not in the owner user,
     *         Dhizuku unavailable, or permission not granted.
     */
    @JvmStatic @OwnerUser fun get(context: Context): Owner? {
        if (! Users.isParentProfile()) return null      // Device owner only governs the owner user.
        if (! isEnabled(context)) return null
        return connect(context)
    }

    /** Same as [get] but ignores the opt-in flag. Used to probe state before enabling. */
    @JvmStatic fun connect(context: Context): Owner? {
        val app = context.applicationContext ?: context
        return try {
            if (! Dhizuku.init(app)) return null.also { sOwner = null }     // Cheap if the binder is still alive.
            if (! Dhizuku.isPermissionGranted()) return null.also { sOwner = null }
            val admin = Dhizuku.getOwnerComponent()
            sOwner?.takeIf { it.admin == admin }?.let { return it }
            synchronized(this) { Owner(buildManager(app, admin.packageName), admin).also { sOwner = it } }
        } catch (e: Throwable) {    // Includes reflection failures on unexpected ROMs.
            Log.w(TAG, "Dhizuku unavailable", e)
            sOwner = null; null
        }
    }

    /** Whether Dhizuku is installed, activated and reachable (permission not required). */
    @JvmStatic fun isAvailable(context: Context) = try { Dhizuku.init(context.applicationContext ?: context) }
        catch (e: Throwable) { false }

    /** Request Dhizuku permission. [callback] is invoked on main thread with the result. */
    @JvmStatic @MainThread fun requestPermission(context: Context, callback: (granted: Boolean) -> Unit) {
        val app = context.applicationContext
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        try {
            if (! Dhizuku.init(app)) return callback(false)
            if (Dhizuku.isPermissionGranted()) return callback(true)
            Dhizuku.requestPermission(object : DhizukuRequestPermissionListener() {
                override fun onRequestPermission(grantResult: Int) {
                    main.post { callback(grantResult == PackageManager.PERMISSION_GRANTED) }
                }
            })
        } catch (e: Throwable) {
            Log.w(TAG, "Error requesting Dhizuku permission", e)
            callback(false)
        }
    }

    private fun buildManager(context: Context, ownerPackage: String): DevicePolicyManager {
        if (SDK_INT >= P) HiddenApiBypass.addHiddenApiExemptions("Landroid/app/admin/")
        // DevicePolicyManager passes its context's package name as caller package, which must match the calling UID (Dhizuku).
        val ownerContext = context.createPackageContext(ownerPackage, Context.CONTEXT_IGNORE_SECURITY)
        val dpm = ownerContext.getSystemService(DevicePolicyManager::class.java)
            ?: throw IllegalStateException("DevicePolicyManager not available")
        val field = DevicePolicyManager::class.java.getDeclaredField("mService").apply { isAccessible = true }
        val original = field.get(dpm) as IInterface
        val wrapped = Dhizuku.binderWrapper(original.asBinder())
        val stub = Class.forName("android.app.admin.IDevicePolicyManager\$Stub")
        field.set(dpm, stub.getMethod("asInterface", IBinder::class.java).invoke(null, wrapped))
        return dpm
    }

    private fun prefs(context: Context) = (context.applicationContext ?: context).getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private const val TAG = "Island.Dhizuku"
}

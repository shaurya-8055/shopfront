package com.shaurya.shopfront.kiosk

import android.app.Activity
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager

object KioskController {
    private fun dpm(c: Context) = c.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
    private fun admin(c: Context) = ComponentName(c, ShopfrontAdminReceiver::class.java)

    /** Disabled-by-default MAIN+HOME alias of MainActivity: only while kiosk is on does this app compete as a launcher. */
    private fun homeAlias(c: Context) = ComponentName(c, "com.shaurya.shopfront.HomeAlias")

    private fun setAlias(c: Context, enabled: Boolean) = c.packageManager.setComponentEnabledSetting(
        homeAlias(c),
        if (enabled) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
        PackageManager.DONT_KILL_APP,
    )

    fun isDeviceOwner(context: Context) = dpm(context).isDeviceOwnerApp(context.packageName)

    /** Device owner: real lock task, no status bar or keyguard, we are HOME. Otherwise plain screen pinning. */
    fun enter(activity: Activity) {
        if (isDeviceOwner(activity)) {
            val d = dpm(activity)
            val a = admin(activity)
            d.setLockTaskPackages(a, arrayOf(activity.packageName))
            d.setLockTaskFeatures(a, DevicePolicyManager.LOCK_TASK_FEATURE_NONE)
            d.setStatusBarDisabled(a, true)
            d.setKeyguardDisabled(a, true)
            // customers must never see a permission prompt on the scan screen
            d.setPermissionGrantState(a, activity.packageName, android.Manifest.permission.CAMERA, DevicePolicyManager.PERMISSION_GRANT_STATE_GRANTED)
            setAlias(activity, true)
            val home = IntentFilter(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_HOME)
                addCategory(Intent.CATEGORY_DEFAULT)
            }
            d.addPersistentPreferredActivity(a, home, homeAlias(activity))
        }
        activity.startLockTask()
    }

    fun exit(activity: Activity) {
        runCatching { activity.stopLockTask() } // throws if we were not locked
        if (isDeviceOwner(activity)) {
            val d = dpm(activity)
            val a = admin(activity)
            d.clearPackagePersistentPreferredActivities(a, activity.packageName)
            setAlias(activity, false)
            d.setStatusBarDisabled(a, false)
            d.setKeyguardDisabled(a, false)
        }
    }

    /** Hands the tablet back to a normal, un-owned state: clears the HOME preference, disables the alias, drops ownership. */
    @Suppress("DEPRECATION") // clearDeviceOwnerApp is the only way to drop ownership from the app itself
    fun removeDeviceOwner(context: Context) {
        if (!isDeviceOwner(context)) return
        val d = dpm(context)
        d.clearPackagePersistentPreferredActivities(admin(context), context.packageName)
        setAlias(context, false)
        d.clearDeviceOwnerApp(context.packageName)
    }
}

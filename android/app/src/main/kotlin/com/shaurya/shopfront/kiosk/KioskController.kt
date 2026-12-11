package com.shaurya.shopfront.kiosk

import android.app.Activity
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import com.shaurya.shopfront.MainActivity

object KioskController {
    private fun dpm(c: Context) = c.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
    private fun admin(c: Context) = ComponentName(c, ShopfrontAdminReceiver::class.java)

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
            val home = IntentFilter(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_HOME)
                addCategory(Intent.CATEGORY_DEFAULT)
            }
            d.addPersistentPreferredActivity(a, home, ComponentName(activity, MainActivity::class.java))
        }
        activity.startLockTask()
    }

    fun exit(activity: Activity) {
        runCatching { activity.stopLockTask() } // throws if we were not locked
        if (isDeviceOwner(activity)) {
            val d = dpm(activity)
            val a = admin(activity)
            d.clearPackagePersistentPreferredActivities(a, activity.packageName)
            d.setStatusBarDisabled(a, false)
            d.setKeyguardDisabled(a, false)
        }
    }

    /** Call [exit] first. Hands the tablet back to a normal, un-owned state. */
    @Suppress("DEPRECATION") // clearDeviceOwnerApp is the only way to drop ownership from the app itself
    fun removeDeviceOwner(context: Context) {
        if (isDeviceOwner(context)) dpm(context).clearDeviceOwnerApp(context.packageName)
    }
}

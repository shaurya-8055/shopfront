package com.shaurya.shopfront.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import com.shaurya.shopfront.kiosk.KioskController
import java.io.File

fun interface Installer {
    fun install(file: File)
}

/** A PackageInstaller session. Device owner: silent. Otherwise the system asks for confirmation (see [InstallResultReceiver]). Never touches UI. */
class SessionInstaller(private val context: Context) : Installer {
    override fun install(file: File) {
        val owner = KioskController.isDeviceOwner(context)
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setSize(file.length())
            // API 29-30: a device owner installs silently anyway.
            if (owner && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
        }
        val id = installer.createSession(params)
        try {
            installer.openSession(id).use { session ->
                session.openWrite("base.apk", 0, file.length()).use { out ->
                    file.inputStream().use { it.copyTo(out) }
                    session.fsync(out)
                }
                // FLAG_MUTABLE is required: PackageInstaller fills in EXTRA_STATUS / EXTRA_INTENT on this intent.
                val pi = PendingIntent.getBroadcast(
                    context, id,
                    Intent(context, InstallResultReceiver::class.java).setPackage(context.packageName),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
                )
                session.commit(pi.intentSender)
            }
        } catch (e: Exception) {
            runCatching { installer.abandonSession(id) }
            InstallEvents.latest.value = InstallEvent.Failed(PackageInstaller.STATUS_FAILURE, e.message)
            throw e
        }
    }
}

/** Publishes the install status for the UI. It never starts an activity itself (background launches get blocked). */
class InstallResultReceiver : BroadcastReceiver() {
    @Suppress("DEPRECATION")
    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        InstallEvents.latest.value = when (status) {
            PackageInstaller.STATUS_SUCCESS -> return // the app is replaced; BootReceiver relaunches it
            PackageInstaller.STATUS_PENDING_USER_ACTION ->
                InstallEvent.Confirm(intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return)
            else -> InstallEvent.Failed(status, intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE))
        }
    }
}

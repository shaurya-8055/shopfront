package com.shaurya.shopfront.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import com.shaurya.shopfront.R
import com.shaurya.shopfront.kiosk.KioskController
import java.io.File

fun interface Installer {
    fun install(file: File)
}

/** A PackageInstaller session. Device owner: silent. Otherwise the system shows its confirmation (see [InstallResultReceiver]). */
class SessionInstaller(private val context: Context) : Installer {
    override fun install(file: File) {
        val owner = KioskController.isDeviceOwner(context)
        if (!owner && !context.packageManager.canRequestPackageInstalls()) {
            // Without "install unknown apps" the session would fail; send the user to the switch for this app.
            Toast.makeText(context, R.string.update_allow_unknown, Toast.LENGTH_LONG).show()
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            return
        }
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setSize(file.length())
            // API 29-30: a device owner installs silently anyway.
            if (owner && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
        }
        val id = installer.createSession(params)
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
    }
}

/** On success the app is replaced and BootReceiver relaunches it. Owner phones need to confirm once. */
class InstallResultReceiver : BroadcastReceiver() {
    @Suppress("DEPRECATION")
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, -1) != PackageInstaller.STATUS_PENDING_USER_ACTION) return
        val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
        context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

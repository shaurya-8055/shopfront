package com.shaurya.shopfront.kiosk

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import com.shaurya.shopfront.MainActivity
import com.shaurya.shopfront.core.Mode
import com.shaurya.shopfront.core.ModeStore
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

/** After boot or an app update, a DISPLAY tablet goes straight back to the app, kiosk on again. */
@AndroidEntryPoint
class BootReceiver : BroadcastReceiver() {
    @Inject lateinit var modeStore: ModeStore
    @Inject lateinit var store: DataStore<Preferences>

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                runCatching { store.edit { it.remove(ShopHoursStore.EXITED) } }
                if (modeStore.mode.first() == Mode.DISPLAY) {
                    context.startActivity(
                        Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                }
            } catch (_: Exception) {
                // A DataStore or launch failure must never crash at boot; the tablet just stays where it is.
            } finally {
                pending.finish()
            }
        }
    }
}

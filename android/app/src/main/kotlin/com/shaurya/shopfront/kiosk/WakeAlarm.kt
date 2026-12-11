package com.shaurya.shopfront.kiosk

import android.app.Activity
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.shaurya.shopfront.MainActivity
import com.shaurya.shopfront.core.IST
import java.time.ZonedDateTime

/**
 * Wakes the tablet at opening time. The alarm opens MainActivity with [EXTRA_WAKE]; MainActivity turns the
 * screen on and calls [schedule] again, so every firing sets up the next one. Safe to call repeatedly.
 */
object WakeAlarm {
    const val EXTRA_WAKE = "kiosk_wake"
    private const val WINDOW_MS = 10 * 60 * 1000L

    fun schedule(context: Context, hours: ShopHours, now: ZonedDateTime = ZonedDateTime.now(IST)) {
        val alarms = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val at = hours.nextOpen(now).toInstant().toEpochMilli()
        val pi = PendingIntent.getActivity(
            context, 0,
            Intent(context, MainActivity::class.java).putExtra(EXTRA_WAKE, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        // API 31-32 can revoke SCHEDULE_EXACT_ALARM; API 33+ has USE_EXACT_ALARM, always granted.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarms.canScheduleExactAlarms()) {
            alarms.setAlarmClock(AlarmManager.AlarmClockInfo(at, pi), pi)
        } else {
            alarms.setWindow(AlarmManager.RTC_WAKEUP, at, WINDOW_MS, pi)
        }
    }

    /** Turn the screen on over the lock screen when the alarm opened us. */
    fun onWakeIntent(activity: Activity, intent: Intent?) {
        if (intent?.getBooleanExtra(EXTRA_WAKE, false) != true) return
        activity.setTurnScreenOn(true)
        activity.setShowWhenLocked(true)
    }
}

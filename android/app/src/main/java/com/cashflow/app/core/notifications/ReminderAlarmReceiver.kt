/**
 * Receiver AlarmManager untuk menampilkan notifikasi pengingat harian yang aman di layar kunci.
 */
package com.cashflow.app.core.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class ReminderAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val manager = ReminderManager(context)
        if (!manager.isReminderEnabled()) return
        manager.showDailyReminderNotification()
        // Jadwalkan ulang untuk keesokan hari agar tetap akurat tanpa setRepeating yang tidak presisi.
        val time = manager.getReminderTime()
        manager.scheduleDailyReminder(time.first, time.second)
    }
}

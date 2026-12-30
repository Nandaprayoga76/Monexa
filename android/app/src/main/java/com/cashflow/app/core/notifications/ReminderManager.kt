/**
 * Pengelola preferensi pengingat harian opt-in, riwayat run ID, dan notifikasi aman layar kunci.
 */
package com.cashflow.app.core.notifications

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.cashflow.app.MainActivity
import com.cashflow.app.R
import com.cashflow.app.core.config.AppConfig
import java.util.Calendar
import java.util.TimeZone

const val EXTRA_TARGET_TAB = "extra_target_tab"
const val TARGET_TAB_AGENT = "agent"
const val TARGET_TAB_NOTES = "notes"

private const val PREFS_NAME = "cashflow_ui_prefs"
private const val KEY_REMINDER_ENABLED = "reminder_enabled"
private const val KEY_REMINDER_HOUR = "reminder_hour"
private const val KEY_REMINDER_MINUTE = "reminder_minute"
private const val KEY_RECENT_RUN_PREFIX = "recent_runs_"
private const val DEFAULT_HOUR = 20
private const val DEFAULT_MINUTE = 0
private const val MAX_RECENT_RUNS = 10
private const val CHANNEL_DAILY = "daily_reminder"
private const val CHANNEL_RISK = "risk_alert"
private const val REQUEST_CODE_ALARM = 1001
private const val NOTIFICATION_ID_DAILY = 2001
private const val NOTIFICATION_ID_RISK = 2002

class ReminderManager(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun isReminderEnabled(): Boolean = prefs.getBoolean(KEY_REMINDER_ENABLED, false)

    fun getReminderTime(): Pair<Int, Int> =
        prefs.getInt(KEY_REMINDER_HOUR, DEFAULT_HOUR) to prefs.getInt(KEY_REMINDER_MINUTE, DEFAULT_MINUTE)

    fun formatReminderTime(): String {
        val (hour, minute) = getReminderTime()
        return "%02d.%02d".format(hour, minute)
    }

    fun hasNotificationPermission(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun saveAndScheduleReminder(hour: Int, minute: Int) {
        prefs.edit()
            .putBoolean(KEY_REMINDER_ENABLED, true)
            .putInt(KEY_REMINDER_HOUR, hour.coerceIn(0, 23))
            .putInt(KEY_REMINDER_MINUTE, minute.coerceIn(0, 59))
            .apply()
        scheduleDailyReminder(hour, minute)
    }

    fun disableReminder() {
        prefs.edit().putBoolean(KEY_REMINDER_ENABLED, false).apply()
        cancelDailyReminder()
    }

    fun scheduleDailyReminder(hour: Int, minute: Int) {
        val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val pendingIntent = buildAlarmPendingIntent()
        val calendar = Calendar.getInstance(TimeZone.getTimeZone("Asia/Jakarta")).apply {
            set(Calendar.HOUR_OF_DAY, hour.coerceIn(0, 23))
            set(Calendar.MINUTE, minute.coerceIn(0, 59))
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            if (timeInMillis <= System.currentTimeMillis()) {
                add(Calendar.DAY_OF_YEAR, 1)
            }
        }
        alarmManager.setAndAllowWhileIdle(
            AlarmManager.RTC_WAKEUP,
            calendar.timeInMillis,
            pendingIntent
        )
    }

    fun cancelDailyReminder() {
        val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        alarmManager.cancel(buildAlarmPendingIntent())
    }

    fun ensureChannels() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val dailyChannel = NotificationChannel(
            CHANNEL_DAILY,
            "Pengingat harian",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            lockscreenVisibility = NotificationCompat.VISIBILITY_PRIVATE
        }
        val riskChannel = NotificationChannel(
            CHANNEL_RISK,
            "Pengingat rencana",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            lockscreenVisibility = NotificationCompat.VISIBILITY_PRIVATE
        }
        nm.createNotificationChannel(dailyChannel)
        nm.createNotificationChannel(riskChannel)
    }

    fun showDailyReminderNotification() {
        if (!hasNotificationPermission()) return
        ensureChannels()
        val openNotesIntent = Intent(appContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_TARGET_TAB, TARGET_TAB_NOTES)
        }
        val pendingIntent = PendingIntent.getActivity(
            appContext,
            NOTIFICATION_ID_DAILY,
            openNotesIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        // Tanpa nominal, nama tempat, atau detail akun pada notifikasi layar kunci (N02).
        val publicNotification = NotificationCompat.Builder(appContext, CHANNEL_DAILY)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(AppConfig.APP_NAME)
            .setContentText(appContext.getString(R.string.notif_daily_body))
            .build()
        val notification = NotificationCompat.Builder(appContext, CHANNEL_DAILY)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(AppConfig.APP_NAME)
            .setContentText(appContext.getString(R.string.notif_daily_body))
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicNotification)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()
        NotificationManagerCompat.from(appContext).notify(NOTIFICATION_ID_DAILY, notification)
    }

    fun showRiskAlertNotification() {
        if (!hasNotificationPermission()) return
        ensureChannels()
        val openAgentIntent = Intent(appContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_TARGET_TAB, TARGET_TAB_AGENT)
        }
        val pendingIntent = PendingIntent.getActivity(
            appContext,
            NOTIFICATION_ID_RISK,
            openAgentIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val title = appContext.getString(R.string.notif_risk_title)
        val body = appContext.getString(R.string.notif_risk_body, AppConfig.APP_NAME)
        val publicNotification = NotificationCompat.Builder(appContext, CHANNEL_RISK)
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentTitle(title)
            .setContentText(body)
            .build()
        val notification = NotificationCompat.Builder(appContext, CHANNEL_RISK)
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentTitle(title)
            .setContentText(body)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicNotification)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()
        NotificationManagerCompat.from(appContext).notify(NOTIFICATION_ID_RISK, notification)
    }

    fun openNotificationSettings() {
        val intent = Intent().apply {
            action = Settings.ACTION_APP_NOTIFICATION_SETTINGS
            putExtra(Settings.EXTRA_APP_PACKAGE, appContext.packageName)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        appContext.startActivity(intent)
    }

    fun recordRecentRunId(username: String, runId: String) {
        val key = "$KEY_RECENT_RUN_PREFIX$username"
        val current = getRecentRunIds(username).toMutableList()
        current.remove(runId)
        current.add(0, runId)
        val capped = current.take(MAX_RECENT_RUNS)
        prefs.edit().putString(key, capped.joinToString(",")).apply()
    }

    fun getRecentRunIds(username: String): List<String> {
        val raw = prefs.getString("$KEY_RECENT_RUN_PREFIX$username", "").orEmpty()
        if (raw.isBlank()) return emptyList()
        return raw.split(",").map { it.trim() }.filter { it.isNotEmpty() }
    }

    private fun buildAlarmPendingIntent(): PendingIntent {
        val intent = Intent(appContext, ReminderAlarmReceiver::class.java)
        return PendingIntent.getBroadcast(
            appContext,
            REQUEST_CODE_ALARM,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}

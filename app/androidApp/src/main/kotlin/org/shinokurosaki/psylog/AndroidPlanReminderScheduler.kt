package org.shinokurosaki.psylog

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts

private const val REMINDER_CHANNEL_ID = "psylog_medication_reminders"
private const val REMINDER_PREFS = "psylog_reminder_prefs"
private const val KEY_ACTIVE_REQ_CODES = "active_request_codes"
private const val EXTRA_MED_NAME = "extra_med_name"
private const val EXTRA_DOSE_LABEL = "extra_dose_label"
private const val EXTRA_ROUTE_LABEL = "extra_route_label"
private const val EXTRA_TIME_LABEL = "extra_time_label"
private const val EXTRA_NOTIF_ID = "extra_notif_id"

class AndroidPlanReminderScheduler(
    private val activity: ComponentActivity,
) : PlanReminderScheduler {

    private val appContext: Context = activity.applicationContext
    private var pendingCallback: ((Boolean) -> Unit)? = null

    private val permissionLauncher = activity.registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        pendingCallback?.invoke(granted)
        pendingCallback = null
    }

    init {
        ensureNotificationChannel(appContext)
    }

    override val platformHint: String = "Android 系统通知提醒"

    override fun isPermissionGranted(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            appContext.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    override fun requestPermissionIfNeeded(onResult: (Boolean) -> Unit) {
        if (isPermissionGranted()) {
            onResult(true)
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pendingCallback = onResult
            permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            onResult(true)
        }
    }

    override fun syncReminders(items: List<ScheduledReminderItem>) {
        cancelAll()
        val now = System.currentTimeMillis()
        val upcoming = items
            .filter { it.triggerAtEpochMillis > now + 2_000L }
            .sortedBy { it.triggerAtEpochMillis }
            .take(32)
        if (upcoming.isEmpty()) return

        val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val scheduledCodes = mutableSetOf<String>()

        upcoming.forEach { item ->
            val requestCode = (item.idKey.hashCode() and 0x7FFFFFFF).coerceAtLeast(1000)
            val intent = Intent(appContext, PlanReminderReceiver::class.java).apply {
                putExtra(EXTRA_MED_NAME, item.medicationName)
                putExtra(EXTRA_DOSE_LABEL, item.doseLabel)
                putExtra(EXTRA_ROUTE_LABEL, item.routeLabel)
                putExtra(EXTRA_TIME_LABEL, item.scheduledTimeLabel)
                putExtra(EXTRA_NOTIF_ID, requestCode)
            }
            val pending = PendingIntent.getBroadcast(
                appContext,
                requestCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            try {
                alarmManager.setAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    item.triggerAtEpochMillis,
                    pending,
                )
                scheduledCodes += requestCode.toString()
            } catch (_: Throwable) {
                // Gracefully skip if OEM restricts background alarms
            }
        }

        appContext.getSharedPreferences(REMINDER_PREFS, Context.MODE_PRIVATE)
            .edit()
            .putStringSet(KEY_ACTIVE_REQ_CODES, scheduledCodes)
            .apply()
    }

    override fun cancelAll() {
        val prefs = appContext.getSharedPreferences(REMINDER_PREFS, Context.MODE_PRIVATE)
        val codes = prefs.getStringSet(KEY_ACTIVE_REQ_CODES, emptySet()).orEmpty()
        val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
        codes.forEach { codeStr ->
            val reqCode = codeStr.toIntOrNull() ?: return@forEach
            val intent = Intent(appContext, PlanReminderReceiver::class.java)
            val pending = PendingIntent.getBroadcast(
                appContext,
                reqCode,
                intent,
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
            )
            if (pending != null) {
                alarmManager?.cancel(pending)
                pending.cancel()
            }
        }
        prefs.edit().remove(KEY_ACTIVE_REQ_CODES).apply()
    }

    companion object {
        fun ensureNotificationChannel(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
                val channel = NotificationChannel(
                    REMINDER_CHANNEL_ID,
                    "用药提醒",
                    NotificationManager.IMPORTANCE_HIGH,
                ).apply {
                    description = "按用药计划定时发送的本地用药提醒"
                }
                nm.createNotificationChannel(channel)
            }
        }
    }
}

class PlanReminderReceiver : BroadcastReceiver() {
    @Suppress("DEPRECATION")
    override fun onReceive(context: Context, intent: Intent) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        AndroidPlanReminderScheduler.ensureNotificationChannel(context)
        val medName = intent.getStringExtra(EXTRA_MED_NAME) ?: "用药提醒"
        val doseLabel = intent.getStringExtra(EXTRA_DOSE_LABEL).orEmpty()
        val routeLabel = intent.getStringExtra(EXTRA_ROUTE_LABEL).orEmpty()
        val timeLabel = intent.getStringExtra(EXTRA_TIME_LABEL).orEmpty()
        val notifId = intent.getIntExtra(EXTRA_NOTIF_ID, 2001)

        val launchIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPending = PendingIntent.getActivity(
            context,
            notifId,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val contentText = listOfNotNull(
            doseLabel.takeIf { it.isNotBlank() },
            routeLabel.takeIf { it.isNotBlank() },
            timeLabel.takeIf { it.isNotBlank() }?.let { "计划 $it" },
        ).joinToString(" · ")

        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(context, REMINDER_CHANNEL_ID)
        } else {
            Notification.Builder(context)
        }
        val notification = builder
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("用药提醒 · $medName")
            .setContentText(contentText.ifBlank { "已到计划用药时间" })
            .setAutoCancel(true)
            .setContentIntent(contentPending)
            .build()

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        nm?.notify(notifId, notification)
    }
}

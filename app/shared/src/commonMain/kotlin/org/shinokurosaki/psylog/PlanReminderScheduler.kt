package org.shinokurosaki.psylog

data class ScheduledReminderItem(
    val idKey: String,
    val planId: String,
    val medicationName: String,
    val doseLabel: String,
    val routeLabel: String,
    val triggerAtEpochMillis: Long,
    val scheduledTimeLabel: String,
)

/**
 * Cross-platform local medication reminder scheduler.
 * - Android: schedules OS AlarmManager + NotificationChannel alerts.
 * - Windows Desktop: schedules in-process daemon timers + Windows SystemTray toast notifications.
 */
interface PlanReminderScheduler {
    val platformHint: String
    fun isPermissionGranted(): Boolean = true
    fun requestPermissionIfNeeded(onResult: (Boolean) -> Unit = {}) {
        onResult(isPermissionGranted())
    }
    fun syncReminders(items: List<ScheduledReminderItem>)
    fun cancelAll()
}

object NoOpPlanReminderScheduler : PlanReminderScheduler {
    override val platformHint: String = "仅应用内提醒"
    override fun syncReminders(items: List<ScheduledReminderItem>) = Unit
    override fun cancelAll() = Unit
}

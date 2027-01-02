package org.shinokurosaki.psylog.core.domain.model

import org.shinokurosaki.psylog.core.common.EntityId
import org.shinokurosaki.psylog.core.common.RecordedTime

enum class PlanStatus {
    ACTIVE,
    PAUSED,
    COMPLETED,
    CANCELLED
}

enum class PlanScheduleType {
    /** Fixed local wall-clock times (e.g. 08:00, 20:00) repeating every [PlanSchedule.intervalDays] days. */
    DAILY_TIMES,
    /** Fixed elapsed interval in hours (e.g. every 8h, 12h, or 336h/14d for LAI). */
    FIXED_INTERVAL
}

data class DailyClockTime(
    val hour: Int,
    val minute: Int
) : Comparable<DailyClockTime> {
    init {
        require(hour in 0..23) { "Hour must be in 0..23, got $hour" }
        require(minute in 0..59) { "Minute must be in 0..59, got $minute" }
    }

    val minutesOfDay: Int get() = hour * 60 + minute

    fun format(): String =
        "${hour.toString().padStart(2, '0')}:${minute.toString().padStart(2, '0')}"

    override fun compareTo(other: DailyClockTime): Int = minutesOfDay.compareTo(other.minutesOfDay)

    companion object {
        private val REGEX = Regex("^(\\d{1,2}):(\\d{2})$")

        fun parse(raw: String): DailyClockTime? {
            val m = REGEX.matchEntire(raw.trim()) ?: return null
            val h = m.groupValues[1].toIntOrNull() ?: return null
            val min = m.groupValues[2].toIntOrNull() ?: return null
            if (h !in 0..23 || min !in 0..59) return null
            return DailyClockTime(h, min)
        }
    }
}

/**
 * Structured schedule and reminder configuration attached to a [PlanRevision].
 * Drives both medication reminders and future PK curve projections.
 */
data class PlanSchedule(
    val type: PlanScheduleType = PlanScheduleType.DAILY_TIMES,
    val dailyTimes: List<DailyClockTime> = listOf(DailyClockTime(8, 0)),
    val intervalDays: Int = 1,
    val intervalHours: Double? = null,
    val reminderEnabled: Boolean = true,
    val leadMinutes: Int = 0
) {
    fun buildDefaultSummary(): String = when (type) {
        PlanScheduleType.DAILY_TIMES -> {
            val sorted = dailyTimes.distinct().sorted()
            val timesStr = if (sorted.isEmpty()) "08:00" else sorted.joinToString(" / ") { it.format() }
            val freqPrefix = when (intervalDays.coerceAtLeast(1)) {
                1 -> "每日"
                2 -> "隔日"
                7 -> "每周"
                14 -> "每两周"
                28 -> "每28天"
                else -> "每${intervalDays}天"
            }
            "$freqPrefix $timesStr"
        }
        PlanScheduleType.FIXED_INTERVAL -> {
            val hrs = (intervalHours ?: 24.0).coerceAtLeast(1.0)
            if (hrs >= 24.0 && hrs % 24.0 == 0.0) {
                "每 ${(hrs / 24.0).toInt()} 天"
            } else if (hrs == hrs.toLong().toDouble()) {
                "每 ${hrs.toLong()} 小时"
            } else {
                "每 $hrs 小时"
            }
        }
    }
}

data class PlanRevision(
    val id: EntityId,
    val planId: EntityId,
    val revisionNumber: Int,
    val plannedDose: Quantity,
    val route: AdministrationRoute,
    val scheduleSummary: String,
    val schedule: PlanSchedule? = null,
    val notes: String? = null,
    val createdAt: RecordedTime
)

data class MedicationPlan(
    val id: EntityId,
    val medicationInstanceId: EntityId,
    val status: PlanStatus,
    val startAt: RecordedTime,
    val endAt: RecordedTime? = null,
    val createdAt: RecordedTime,
    val updatedAt: RecordedTime,
    val currentRevision: PlanRevision? = null
)

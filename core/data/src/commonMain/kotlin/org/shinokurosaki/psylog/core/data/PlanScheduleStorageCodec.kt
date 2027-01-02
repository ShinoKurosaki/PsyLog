package org.shinokurosaki.psylog.core.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.shinokurosaki.psylog.core.domain.model.DailyClockTime
import org.shinokurosaki.psylog.core.domain.model.PlanSchedule
import org.shinokurosaki.psylog.core.domain.model.PlanScheduleType

@Serializable
private data class StoredPlanSchedule(
    val type: String = PlanScheduleType.DAILY_TIMES.name,
    val dailyTimes: List<String> = emptyList(),
    val intervalDays: Int = 1,
    val intervalHours: Double? = null,
    val reminderEnabled: Boolean = true,
    val leadMinutes: Int = 0
)

internal object PlanScheduleStorageCodec {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        encodeDefaults = true
    }

    fun encode(schedule: PlanSchedule?): String? {
        if (schedule == null) return null
        val stored = StoredPlanSchedule(
            type = schedule.type.name,
            dailyTimes = schedule.dailyTimes.distinct().sorted().map { it.format() },
            intervalDays = schedule.intervalDays.coerceAtLeast(1),
            intervalHours = schedule.intervalHours?.takeIf { it.isFinite() && it > 0.0 },
            reminderEnabled = schedule.reminderEnabled,
            leadMinutes = schedule.leadMinutes.coerceIn(0, 120)
        )
        return json.encodeToString(StoredPlanSchedule.serializer(), stored)
    }

    fun decode(raw: String?): PlanSchedule? {
        val text = raw?.trim() ?: return null
        if (text.isEmpty()) return null
        val stored = runCatching {
            json.decodeFromString(StoredPlanSchedule.serializer(), text)
        }.getOrNull() ?: return null

        val type = runCatching {
            PlanScheduleType.valueOf(stored.type.trim().uppercase())
        }.getOrDefault(PlanScheduleType.DAILY_TIMES)
        val parsedTimes = stored.dailyTimes.mapNotNull(DailyClockTime::parse).distinct().sorted()
        return PlanSchedule(
            type = type,
            dailyTimes = if (type == PlanScheduleType.DAILY_TIMES && parsedTimes.isEmpty()) {
                listOf(DailyClockTime(8, 0))
            } else {
                parsedTimes
            },
            intervalDays = stored.intervalDays.coerceAtLeast(1),
            intervalHours = stored.intervalHours?.takeIf { it.isFinite() && it > 0.0 },
            reminderEnabled = stored.reminderEnabled,
            leadMinutes = stored.leadMinutes.coerceIn(0, 120)
        )
    }
}

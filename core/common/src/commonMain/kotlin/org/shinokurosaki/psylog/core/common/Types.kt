package org.shinokurosaki.psylog.core.common

import kotlin.jvm.JvmInline

@JvmInline
value class EntityId(val value: String) {
    init {
        require(value.isNotBlank()) { "EntityId must not be blank" }
    }

    companion object {
        fun random(): EntityId = EntityId(generateUuid())
    }
}

/**
 * UTC epoch timestamp paired with the IANA time zone ID active when the time was recorded.
 */
data class RecordedTime(
    val epochMillis: Long,
    val zoneId: String
) {
    init {
        require(zoneId.isNotBlank()) { "zoneId must not be blank" }
    }

    companion object {
        fun now(): RecordedTime = currentRecordedTime()
    }
}

/**
 * Exact finite decimal string representation to avoid floating-point rounding across platforms.
 */
@JvmInline
value class DecimalAmount(val raw: String) {
    init {
        require(DECIMAL_PATTERN.matches(raw)) {
            "DecimalAmount must be a valid finite decimal string, got '$raw'"
        }
    }

    private companion object {
        val DECIMAL_PATTERN = Regex("^-?\\d+(\\.\\d+)?$")
    }
}

expect fun generateUuid(): String

expect fun currentRecordedTime(): RecordedTime

/**
 * Wall-clock date and time components in the active local time zone.
 */
data class LocalDateTimeParts(
    val year: Int,
    val month: Int,
    val day: Int,
    val hour: Int,
    val minute: Int,
) {
    fun formatDate(): String =
        "${year.toString().padStart(4, '0')}-${month.toString().padStart(2, '0')}-${day.toString().padStart(2, '0')}"

    fun formatMonthDay(): String =
        "${month.toString().padStart(2, '0')}-${day.toString().padStart(2, '0')}"

    fun formatTime(): String =
        "${hour.toString().padStart(2, '0')}:${minute.toString().padStart(2, '0')}"

    fun formatShortDateTime(): String = "${formatMonthDay()} ${formatTime()}"

    companion object {
        private val DATE_REGEX = Regex("^(\\d{4})-(\\d{1,2})-(\\d{1,2})$")
        private val TIME_REGEX = Regex("^(\\d{1,2}):(\\d{1,2})$")

        fun parse(dateRaw: String, timeRaw: String): LocalDateTimeParts? {
            val dMatch = DATE_REGEX.matchEntire(dateRaw.trim()) ?: return null
            val tMatch = TIME_REGEX.matchEntire(timeRaw.trim()) ?: return null
            val year = dMatch.groupValues[1].toIntOrNull() ?: return null
            val month = dMatch.groupValues[2].toIntOrNull() ?: return null
            val day = dMatch.groupValues[3].toIntOrNull() ?: return null
            val hour = tMatch.groupValues[1].toIntOrNull() ?: return null
            val minute = tMatch.groupValues[2].toIntOrNull() ?: return null
            if (month !in 1..12 || day !in 1..31 || hour !in 0..23 || minute !in 0..59) return null
            return LocalDateTimeParts(year, month, day, hour, minute)
        }
    }
}

expect fun RecordedTime.toLocalParts(): LocalDateTimeParts

expect fun localPartsToRecordedTime(
    parts: LocalDateTimeParts,
    zoneId: String = currentRecordedTime().zoneId,
): RecordedTime?

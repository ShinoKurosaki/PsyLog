package org.shinokurosaki.psylog.core.common

import java.util.Calendar
import java.util.TimeZone
import java.util.UUID

actual fun generateUuid(): String = UUID.randomUUID().toString()

actual fun currentRecordedTime(): RecordedTime =
    RecordedTime(
        epochMillis = System.currentTimeMillis(),
        zoneId = TimeZone.getDefault().id
    )

actual fun RecordedTime.toLocalParts(): LocalDateTimeParts {
    val tz = TimeZone.getTimeZone(zoneId)
    val cal = Calendar.getInstance(tz).apply { timeInMillis = epochMillis }
    return LocalDateTimeParts(
        year = cal.get(Calendar.YEAR),
        month = cal.get(Calendar.MONTH) + 1,
        day = cal.get(Calendar.DAY_OF_MONTH),
        hour = cal.get(Calendar.HOUR_OF_DAY),
        minute = cal.get(Calendar.MINUTE),
    )
}

actual fun localPartsToRecordedTime(parts: LocalDateTimeParts, zoneId: String): RecordedTime? {
    val tz = TimeZone.getTimeZone(zoneId)
    val cal = Calendar.getInstance(tz).apply {
        isLenient = false
        clear()
        set(Calendar.YEAR, parts.year)
        set(Calendar.MONTH, parts.month - 1)
        set(Calendar.DAY_OF_MONTH, parts.day)
        set(Calendar.HOUR_OF_DAY, parts.hour)
        set(Calendar.MINUTE, parts.minute)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }
    return runCatching {
        RecordedTime(epochMillis = cal.timeInMillis, zoneId = zoneId)
    }.getOrNull()
}

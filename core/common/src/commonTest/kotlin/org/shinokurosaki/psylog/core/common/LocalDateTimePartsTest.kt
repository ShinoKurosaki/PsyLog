package org.shinokurosaki.psylog.core.common

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class LocalDateTimePartsTest {
    @Test
    fun roundTripLocalPartsPreservesFields() {
        val parts = LocalDateTimeParts(2026, 7, 15, 9, 5)
        assertEquals("2026-07-15", parts.formatDate())
        assertEquals("07-15", parts.formatMonthDay())
        assertEquals("09:05", parts.formatTime())
        assertEquals("07-15 09:05", parts.formatShortDateTime())

        val parsed = LocalDateTimeParts.parse("2026-07-15", "9:05")
        assertEquals(parts, parsed)

        val recorded = localPartsToRecordedTime(parts, "UTC")
        assertNotNull(recorded)
        assertEquals(parts, recorded.toLocalParts())
    }

    @Test
    fun invalidCalendarDateIsRejected() {
        val feb30 = LocalDateTimeParts.parse("2026-02-30", "10:00")
        assertNotNull(feb30)
        assertNull(localPartsToRecordedTime(feb30, "UTC"))
        assertNull(LocalDateTimeParts.parse("2026/02/01", "10:00"))
        assertNull(LocalDateTimeParts.parse("2026-02-01", "25:00"))
    }
}

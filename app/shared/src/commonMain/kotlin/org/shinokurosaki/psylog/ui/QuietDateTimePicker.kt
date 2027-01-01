package org.shinokurosaki.psylog.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.shinokurosaki.psylog.core.common.LocalDateTimeParts
import org.shinokurosaki.psylog.core.common.RecordedTime
import org.shinokurosaki.psylog.core.common.localPartsToRecordedTime
import org.shinokurosaki.psylog.core.common.toLocalParts
import org.shinokurosaki.psylog.ui.theme.QLColors
import org.shinokurosaki.psylog.ui.theme.QuietPill
import org.shinokurosaki.psylog.ui.theme.QuietTextField

/**
 * Reusable Quiet Ledger date/time selector with quick relative offset pills
 * plus editable `YYYY-MM-DD` and `HH:mm` inputs and strict calendar validation.
 */
@Composable
fun QuietDateTimePicker(
    title: String,
    onTimeChange: (RecordedTime?) -> Unit,
    resetKey: Any = Unit,
) {
    val c = QLColors
    val anchor = remember(resetKey) { RecordedTime.now() }
    val initialParts = remember(anchor) { anchor.toLocalParts() }

    var dateText by remember(resetKey) { mutableStateOf(initialParts.formatDate()) }
    var timeText by remember(resetKey) { mutableStateOf(initialParts.formatTime()) }
    var selectedOffsetMinutes by remember(resetKey) { mutableStateOf<Int?>(0) }

    val resolved = remember(dateText, timeText, anchor.zoneId) {
        LocalDateTimeParts.parse(dateText, timeText)?.let { localPartsToRecordedTime(it, anchor.zoneId) }
    }

    LaunchedEffect(resolved) {
        onTimeChange(resolved)
    }

    fun applyOffsetMinutes(minutesAgo: Int) {
        val now = RecordedTime.now()
        val shifted = RecordedTime(
            epochMillis = now.epochMillis - minutesAgo * 60_000L,
            zoneId = now.zoneId,
        )
        val parts = shifted.toLocalParts()
        dateText = parts.formatDate()
        timeText = parts.formatTime()
        selectedOffsetMinutes = minutesAgo
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.labelMedium, color = c.inkSecondary)
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            listOf(
                0 to "现在",
                15 to "-15分",
                30 to "-30分",
                60 to "-1小时",
                120 to "-2小时",
                240 to "-4小时",
            ).forEach { (mins, label) ->
                QuietPill(
                    text = label,
                    highlighted = selectedOffsetMinutes == mins,
                    onClick = { applyOffsetMinutes(mins) },
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            QuietTextField(
                value = dateText,
                onValueChange = {
                    dateText = it
                    selectedOffsetMinutes = null
                },
                label = "日期 YYYY-MM-DD",
                modifier = Modifier.weight(1.15f),
            )
            QuietTextField(
                value = timeText,
                onValueChange = {
                    timeText = it
                    selectedOffsetMinutes = null
                },
                label = "时间 HH:mm",
                modifier = Modifier.weight(0.85f),
            )
        }
        if (resolved == null) {
            Text(
                text = "请输入有效日期和时间（如 ${initialParts.formatDate()} 与 ${initialParts.formatTime()}）",
                style = MaterialTheme.typography.bodySmall,
                color = c.rose,
            )
        }
    }
}

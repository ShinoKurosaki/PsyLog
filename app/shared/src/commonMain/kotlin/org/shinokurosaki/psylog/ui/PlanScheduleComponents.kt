package org.shinokurosaki.psylog.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import org.shinokurosaki.psylog.PlanReminderScheduler
import org.shinokurosaki.psylog.core.common.DecimalAmount
import org.shinokurosaki.psylog.core.common.EntityId
import org.shinokurosaki.psylog.core.common.RecordedTime
import org.shinokurosaki.psylog.core.common.toLocalParts
import org.shinokurosaki.psylog.core.domain.model.AdministrationRoute
import org.shinokurosaki.psylog.core.domain.model.DailyClockTime
import org.shinokurosaki.psylog.core.domain.model.DoseRecord
import org.shinokurosaki.psylog.core.domain.model.MedicationInstance
import org.shinokurosaki.psylog.core.domain.model.PkParameterProfile
import org.shinokurosaki.psylog.core.domain.model.PlanSchedule
import org.shinokurosaki.psylog.core.domain.model.PlanScheduleType
import org.shinokurosaki.psylog.core.domain.model.Quantity
import org.shinokurosaki.psylog.engine.pk.PkPatientCovariates
import org.shinokurosaki.psylog.engine.pk.PlanProjectionResult
import org.shinokurosaki.psylog.engine.pk.PlanScheduleEngine
import org.shinokurosaki.psylog.engine.pk.UpcomingPlanReminder
import org.shinokurosaki.psylog.ui.theme.QLColors
import org.shinokurosaki.psylog.ui.theme.QuietConnectedButtonGroup
import org.shinokurosaki.psylog.ui.theme.QuietPill
import org.shinokurosaki.psylog.ui.theme.QuietPlate
import org.shinokurosaki.psylog.ui.theme.QuietSegmentedRow
import org.shinokurosaki.psylog.ui.theme.QuietTextField
import org.shinokurosaki.psylog.ui.theme.QuietTonalButton
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

private enum class ProjectionHorizonOption(val label: String, val hours: Double) {
    D3("3天", 72.0),
    D7("7天", 168.0),
    D14("14天", 336.0),
    D30("30天", 720.0),
    D90("90天", 2160.0),
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun QuietPlanScheduleEditor(
    schedule: PlanSchedule,
    onScheduleChange: (PlanSchedule) -> Unit,
    onApplyDefaultSummary: (String) -> Unit,
) {
    val c = QLColors
    var customTimeInput by remember { mutableStateOf("") }
    var customDaysInput by remember(schedule.intervalDays) { mutableStateOf(schedule.intervalDays.toString()) }
    var customHoursInput by remember(schedule.intervalHours) {
        mutableStateOf(schedule.intervalHours?.let(::fmtNum) ?: "12")
    }

    fun emit(updated: PlanSchedule, refreshSummary: Boolean = true) {
        onScheduleChange(updated)
        if (refreshSummary) {
            onApplyDefaultSummary(updated.buildDefaultSummary())
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // Quick clinical schedule presets
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            val presets = listOf(
                "早 08:00" to PlanSchedule(PlanScheduleType.DAILY_TIMES, listOf(DailyClockTime(8, 0)), 1, null, schedule.reminderEnabled, schedule.leadMinutes),
                "晚 22:00" to PlanSchedule(PlanScheduleType.DAILY_TIMES, listOf(DailyClockTime(22, 0)), 1, null, schedule.reminderEnabled, schedule.leadMinutes),
                "早晚 08/20" to PlanSchedule(PlanScheduleType.DAILY_TIMES, listOf(DailyClockTime(8, 0), DailyClockTime(20, 0)), 1, null, schedule.reminderEnabled, schedule.leadMinutes),
                "一日三次" to PlanSchedule(PlanScheduleType.DAILY_TIMES, listOf(DailyClockTime(8, 0), DailyClockTime(14, 0), DailyClockTime(20, 0)), 1, null, schedule.reminderEnabled, schedule.leadMinutes),
                "隔日" to PlanSchedule(PlanScheduleType.DAILY_TIMES, listOf(DailyClockTime(8, 0)), 2, null, schedule.reminderEnabled, schedule.leadMinutes),
                "每12h" to PlanSchedule(PlanScheduleType.FIXED_INTERVAL, emptyList(), 1, 12.0, schedule.reminderEnabled, schedule.leadMinutes),
                "每14天" to PlanSchedule(PlanScheduleType.DAILY_TIMES, listOf(DailyClockTime(9, 0)), 14, null, schedule.reminderEnabled, schedule.leadMinutes),
                "每28天" to PlanSchedule(PlanScheduleType.DAILY_TIMES, listOf(DailyClockTime(9, 0)), 28, null, schedule.reminderEnabled, schedule.leadMinutes),
            )
            presets.forEach { (label, preset) ->
                val active = schedule.type == preset.type &&
                    schedule.dailyTimes == preset.dailyTimes &&
                    schedule.intervalDays == preset.intervalDays &&
                    schedule.intervalHours == preset.intervalHours
                QuietPill(
                    text = label,
                    highlighted = active,
                    onClick = { emit(preset) },
                )
            }
        }

        QuietConnectedButtonGroup(
            options = PlanScheduleType.entries,
            selected = schedule.type,
            labelOf = {
                when (it) {
                    PlanScheduleType.DAILY_TIMES -> "每日定时"
                    PlanScheduleType.FIXED_INTERVAL -> "固定间隔"
                }
            },
            onSelect = { nextType ->
                if (nextType != schedule.type) {
                    val updated = when (nextType) {
                        PlanScheduleType.DAILY_TIMES -> schedule.copy(
                            type = PlanScheduleType.DAILY_TIMES,
                            dailyTimes = schedule.dailyTimes.ifEmpty { listOf(DailyClockTime(8, 0)) },
                            intervalHours = null,
                        )
                        PlanScheduleType.FIXED_INTERVAL -> schedule.copy(
                            type = PlanScheduleType.FIXED_INTERVAL,
                            intervalHours = schedule.intervalHours ?: 12.0,
                        )
                    }
                    emit(updated)
                }
            },
            inPlate = true,
        )

        if (schedule.type == PlanScheduleType.DAILY_TIMES) {
            // Current clock time chips (tap to remove if > 1)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                schedule.dailyTimes.sorted().forEach { ct ->
                    QuietPill(
                        text = if (schedule.dailyTimes.size > 1) "${ct.format()} ×" else ct.format(),
                        highlighted = true,
                        onClick = if (schedule.dailyTimes.size > 1) {
                            {
                                emit(schedule.copy(dailyTimes = schedule.dailyTimes.filterNot { it == ct }))
                            }
                        } else null,
                    )
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                QuietTextField(
                    value = customTimeInput,
                    onValueChange = { customTimeInput = it },
                    label = "添加时刻（如 09:30 / 21:00）",
                    modifier = Modifier.weight(1f),
                )
                QuietTonalButton(
                    text = "+ 时刻",
                    onClick = {
                        val parsed = DailyClockTime.parse(customTimeInput) ?: return@QuietTonalButton
                        val next = (schedule.dailyTimes + parsed).distinct().sorted()
                        emit(schedule.copy(dailyTimes = next))
                        customTimeInput = ""
                    },
                    enabled = DailyClockTime.parse(customTimeInput) != null,
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    listOf(1 to "每日", 2 to "隔日", 7 to "每周", 14 to "14天", 28 to "28天").forEach { (days, lbl) ->
                        QuietPill(
                            text = lbl,
                            highlighted = schedule.intervalDays == days,
                            onClick = { emit(schedule.copy(intervalDays = days)) },
                        )
                    }
                }
                QuietTextField(
                    value = customDaysInput,
                    onValueChange = { raw ->
                        customDaysInput = raw
                        raw.trim().toIntOrNull()?.takeIf { it in 1..365 }?.let { d ->
                            emit(schedule.copy(intervalDays = d))
                        }
                    },
                    label = "间隔天数",
                    modifier = Modifier.weight(0.55f),
                )
            }
        } else {
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                listOf(6.0 to "6h", 8.0 to "8h", 12.0 to "12h", 24.0 to "24h", 336.0 to "14天", 672.0 to "28天").forEach { (hrs, lbl) ->
                    QuietPill(
                        text = lbl,
                        highlighted = schedule.intervalHours == hrs,
                        onClick = { emit(schedule.copy(intervalHours = hrs)) },
                    )
                }
            }
            QuietTextField(
                value = customHoursInput,
                onValueChange = { raw ->
                    customHoursInput = raw
                    raw.trim().toDoubleOrNull()?.takeIf { it >= 1.0 && it <= 4320.0 }?.let { h ->
                        emit(schedule.copy(intervalHours = h))
                    }
                },
                label = "固定给药间隔（小时）",
            )
        }

        // Reminder toggle + lead time
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            QuietPill(
                text = if (schedule.reminderEnabled) "用药提醒：开" else "用药提醒：关",
                highlighted = schedule.reminderEnabled,
                onClick = { emit(schedule.copy(reminderEnabled = !schedule.reminderEnabled), refreshSummary = false) },
            )
            if (schedule.reminderEnabled) {
                listOf(0 to "准点", 10 to "提前10分", 30 to "提前30分").forEach { (lead, lbl) ->
                    QuietPill(
                        text = lbl,
                        rose = schedule.leadMinutes == lead && lead > 0,
                        highlighted = schedule.leadMinutes == lead && lead == 0,
                        onClick = { emit(schedule.copy(leadMinutes = lead), refreshSummary = false) },
                    )
                }
            }
        }
    }
}

@Composable
internal fun QuietUpcomingRemindersSection(
    reminders: List<UpcomingPlanReminder>,
    planReminderScheduler: PlanReminderScheduler,
    enabled: Boolean,
    title: String = "用药提醒",
    maxItems: Int = 5,
    onQuickTake: (UpcomingPlanReminder) -> Unit,
) {
    val c = QLColors
    var permissionGranted by remember { mutableStateOf(planReminderScheduler.isPermissionGranted()) }

    if (reminders.isEmpty() && permissionGranted) return

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, style = MaterialTheme.typography.titleLarge, color = c.ink)
            if (!permissionGranted) {
                QuietPill(
                    text = "开启系统通知",
                    rose = true,
                    onClick = {
                        planReminderScheduler.requestPermissionIfNeeded { granted ->
                            permissionGranted = granted
                        }
                    },
                )
            } else if (reminders.isNotEmpty()) {
                Text(
                    text = planReminderScheduler.platformHint,
                    style = MaterialTheme.typography.bodySmall,
                    color = c.inkTertiary,
                )
            }
        }

        if (reminders.isNotEmpty()) {
            val shown = reminders.take(maxItems)
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                shown.forEachIndexed { idx, item ->
                    val occ = item.occurrence
                    val timeText = occ.scheduledAt.toLocalParts().formatShortDateTime()
                    val countdownText = formatCountdownLabel(item.minutesUntil)
                    QuietSegmentedRow(
                        index = idx,
                        count = shown.size,
                        title = "${item.medicationName} · ${occ.plannedDose.value.raw} ${occ.plannedDose.unit}",
                        subtitle = "$timeText · ${occ.route.zhLabel()}",
                        value = countdownText,
                        valueColor = if (item.isOverdue || item.isDueSoon) c.rose else c.inkBlue,
                        expandedInitially = item.isOverdue || item.isDueSoon,
                        expandedContent = {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                QuietPill(
                                    text = "已服打卡",
                                    highlighted = true,
                                    onClick = if (enabled) ({ onQuickTake(item) }) else null,
                                )
                                Text(
                                    text = occ.scheduleSummary,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = c.inkTertiary,
                                )
                            }
                        },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun QuietPlanProjectionCard(
    medication: MedicationInstance,
    plannedDoseRaw: String,
    plannedDoseUnit: String,
    route: AdministrationRoute,
    schedule: PlanSchedule,
    historicalDoses: List<DoseRecord>,
    savedBodyWeightKg: Double?,
    planId: EntityId = EntityId("preview-plan"),
    planStartAt: RecordedTime = RecordedTime.now(),
    onResolveProfile: suspend (MedicationInstance, AdministrationRoute) -> PkParameterProfile?,
) {
    val c = QLColors
    var profile by remember(medication.id, route) { mutableStateOf<PkParameterProfile?>(null) }
    var profileLoaded by remember(medication.id, route) { mutableStateOf(false) }

    LaunchedEffect(medication.id, route) {
        profileLoaded = false
        profile = onResolveProfile(medication, route)
        profileLoaded = true
    }

    val defaultHorizon = remember(profile, schedule) {
        val rec = PlanScheduleEngine.recommendedProjectionHorizonHours(profile, schedule)
        ProjectionHorizonOption.entries.minByOrNull { abs(it.hours - rec) } ?: ProjectionHorizonOption.D7
    }
    var selectedHorizon by remember(defaultHorizon) { mutableStateOf(defaultHorizon) }
    val medHistory = remember(historicalDoses, medication.id) {
        historicalDoses.filter { it.medicationInstanceId == medication.id }
    }
    var includeHistory by remember(medHistory.isNotEmpty()) { mutableStateOf(medHistory.isNotEmpty()) }

    val parsedQty = remember(plannedDoseRaw, plannedDoseUnit) {
        val cleaned = plannedDoseRaw.trim()
        val u = plannedDoseUnit.trim()
        if (cleaned.isEmpty() || u.isEmpty()) null
        else runCatching { Quantity(DecimalAmount(cleaned), u) }.getOrNull()
    }

    val projection: PlanProjectionResult? = remember(
        profile, parsedQty, route, schedule, selectedHorizon, includeHistory, medHistory, savedBodyWeightKg
    ) {
        val p = profile ?: return@remember null
        val qty = parsedQty ?: return@remember null
        PlanScheduleEngine.simulatePlanProjection(
            profile = p,
            plannedDose = qty,
            route = route,
            schedule = schedule,
            covariates = PkPatientCovariates(bodyWeightKg = savedBodyWeightKg ?: 70.0),
            horizonHours = selectedHorizon.hours,
            historicalDoses = medHistory,
            includeHistory = includeHistory,
            planId = planId,
            medicationInstanceId = medication.id,
            planStartAt = planStartAt,
        )
    }

    QuietPlate(subtle = true) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("计划曲线预估", style = MaterialTheme.typography.labelLarge, color = c.ink)
            projection?.let { proj ->
                QuietPill(
                    text = proj.simulation.confidenceBadge,
                    highlighted = !proj.simulation.isRelativeMode,
                    rose = proj.simulation.isRelativeMode,
                )
            }
        }

        if (!profileLoaded) {
            Text("正在加载药代参数…", style = MaterialTheme.typography.bodySmall, color = c.inkTertiary)
            return@QuietPlate
        }

        if (profile == null) {
            Text("该药物尚未配置 PK 参数，前往药库配置后即可预估曲线。", style = MaterialTheme.typography.bodySmall, color = c.inkTertiary)
            return@QuietPlate
        }

        if (parsedQty == null) {
            Text("输入有效剂量后自动展示曲线预估。", style = MaterialTheme.typography.bodySmall, color = c.inkTertiary)
            return@QuietPlate
        }

        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            ProjectionHorizonOption.entries.forEach { opt ->
                QuietPill(
                    text = opt.label,
                    highlighted = selectedHorizon == opt,
                    onClick = { selectedHorizon = opt },
                )
            }
            if (medHistory.isNotEmpty()) {
                QuietPill(
                    text = if (includeHistory) "衔接当前余量" else "从零预估稳态",
                    rose = includeHistory,
                    onClick = { includeHistory = !includeHistory },
                )
            }
        }

        if (projection == null) {
            Text("暂无法生成该剂量单位的曲线预估。", style = MaterialTheme.typography.bodySmall, color = c.rose)
            return@QuietPlate
        }

        val sim = projection.simulation
        val pts = sim.points
        val maxY = (pts.maxOfOrNull { it.median } ?: 1.0).coerceAtLeast(1e-6) * 1.1
        val minT = pts.first().timeHours
        val maxT = max(pts.last().timeHours, minT + 1.0)

        Canvas(modifier = Modifier.fillMaxWidth().height(148.dp)) {
            val w = size.width
            val h = size.height
            val padX = 6.dp.toPx()
            val padTop = 10.dp.toPx()
            val padBottom = 10.dp.toPx()
            val plotW = (w - 2 * padX).coerceAtLeast(1f)
            val plotH = (h - padTop - padBottom).coerceAtLeast(1f)
            val axisY = padTop + plotH

            fun xOf(t: Double): Float = padX + (((t - minT) / (maxT - minT)).toFloat().coerceIn(0f, 1f)) * plotW
            fun yOf(v: Double): Float = padTop + plotH - ((v / maxY).toFloat().coerceIn(0f, 1f)) * plotH

            val dash = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 5.dp.toPx()), 0f)
            for (step in 1..3) {
                val y = padTop + plotH * (step / 4f)
                drawLine(c.hairline, Offset(padX, y), Offset(padX + plotW, y), 1.dp.toPx(), pathEffect = dash)
            }
            drawLine(c.hairline, Offset(padX, axisY), Offset(padX + plotW, axisY), 1.2.dp.toPx())

            // Vertical "Now" divider when continuing from historical doses
            if (projection.includesHistoricalDoses && 0.0 in minT..maxT) {
                val xNow = xOf(0.0)
                drawLine(
                    color = c.inkBlue.copy(alpha = 0.55f),
                    start = Offset(xNow, padTop),
                    end = Offset(xNow, axisY),
                    strokeWidth = 1.2.dp.toPx(),
                    pathEffect = dash,
                )
            }

            // Projected dose markers along baseline
            val tickH = 5.dp.toPx()
            projection.projectedDoseTimesHours.forEach { t ->
                if (t in minT..maxT) {
                    val x = xOf(t)
                    drawLine(c.rose.copy(alpha = 0.75f), Offset(x, axisY - tickH), Offset(x, axisY), 1.4.dp.toPx())
                }
            }

            // Area wash + main curve
            val area = Path().apply {
                moveTo(xOf(pts.first().timeHours), axisY)
                pts.forEach { p -> lineTo(xOf(p.timeHours), yOf(p.median)) }
                lineTo(xOf(pts.last().timeHours), axisY)
                close()
            }
            drawPath(
                path = area,
                brush = Brush.verticalGradient(
                    colors = listOf(c.inkBlue.copy(alpha = 0.16f), Color.Transparent),
                    startY = padTop,
                    endY = axisY,
                ),
            )
            val line = Path().apply {
                pts.forEachIndexed { idx, p ->
                    if (idx == 0) moveTo(xOf(p.timeHours), yOf(p.median))
                    else lineTo(xOf(p.timeHours), yOf(p.median))
                }
            }
            drawPath(line, c.inkBlue, style = Stroke(2.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }

        // X-axis range footer
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = if (projection.includesHistoricalDoses) "${fmtNum(minT)}h → 现在" else "起点 0h",
                style = MaterialTheme.typography.bodySmall,
                color = c.inkTertiary,
            )
            Text(
                text = "共预估 ${projection.projectedDoseCount} 次给药 · +${selectedHorizon.label}",
                style = MaterialTheme.typography.bodySmall,
                color = c.inkTertiary,
            )
        }

        // Key steady-state projection metrics
        val m = sim.metrics
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            QuietPill("预估峰 ${fmtNum(m.cmax)} ${sim.concentrationUnit}", highlighted = true)
            m.ctrough?.let { QuietPill("稳态谷 ${fmtNum(it)} ${sim.concentrationUnit}") }
            m.cssAvg?.let { QuietPill("均值 ${fmtNum(it)} ${sim.concentrationUnit}") }
            m.accumulationRatio?.let { QuietPill("蓄积 ${fmtNum(it)}×") }
            projection.estimatedSteadyStateDays?.let { d ->
                val dayLabel = if (d < 1.0) "${(d * 24.0).roundToInt()}h 达稳态" else "约 ${fmtNum(d)} 天达稳态"
                QuietPill(dayLabel, rose = true)
            }
        }
    }
}

internal fun formatCountdownLabel(minutesUntil: Long): String = when {
    minutesUntil < -60L -> "已逾 ${(-minutesUntil) / 60} 小时"
    minutesUntil < 0L -> "已逾 ${-minutesUntil} 分"
    minutesUntil == 0L -> "现在应服"
    minutesUntil < 60L -> "${minutesUntil} 分后"
    minutesUntil < 24L * 60L -> {
        val h = minutesUntil / 60L
        val m = minutesUntil % 60L
        if (m == 0L) "${h} 小时后" else "${h}h ${m}m 后"
    }
    else -> "${minutesUntil / (24L * 60L)} 天后"
}

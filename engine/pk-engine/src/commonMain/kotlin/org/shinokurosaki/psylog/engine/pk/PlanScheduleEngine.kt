package org.shinokurosaki.psylog.engine.pk

import org.shinokurosaki.psylog.core.common.EntityId
import org.shinokurosaki.psylog.core.common.LocalDateTimeParts
import org.shinokurosaki.psylog.core.common.RecordedTime
import org.shinokurosaki.psylog.core.common.localPartsToRecordedTime
import org.shinokurosaki.psylog.core.common.toLocalParts
import org.shinokurosaki.psylog.core.domain.model.AdministrationRoute
import org.shinokurosaki.psylog.core.domain.model.DailyClockTime
import org.shinokurosaki.psylog.core.domain.model.DoseRecord
import org.shinokurosaki.psylog.core.domain.model.DoseRecordStatus
import org.shinokurosaki.psylog.core.domain.model.MedicationInstance
import org.shinokurosaki.psylog.core.domain.model.MedicationPlan
import org.shinokurosaki.psylog.core.domain.model.PkParameterProfile
import org.shinokurosaki.psylog.core.domain.model.PlanRevision
import org.shinokurosaki.psylog.core.domain.model.PlanSchedule
import org.shinokurosaki.psylog.core.domain.model.PlanScheduleType
import org.shinokurosaki.psylog.core.domain.model.PlanStatus
import org.shinokurosaki.psylog.core.domain.model.Quantity
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min

data class ScheduledDoseOccurrence(
    val planId: EntityId,
    val medicationInstanceId: EntityId,
    val scheduledAt: RecordedTime,
    val plannedDose: Quantity,
    val route: AdministrationRoute,
    val scheduleSummary: String,
    val leadMinutes: Int = 0
) {
    val triggerAtEpochMillis: Long
        get() = scheduledAt.epochMillis - leadMinutes.coerceAtLeast(0) * 60_000L
}

data class UpcomingPlanReminder(
    val plan: MedicationPlan,
    val medicationName: String,
    val occurrence: ScheduledDoseOccurrence,
    val minutesUntil: Long,
    val isOverdue: Boolean,
    val isDueSoon: Boolean
)

data class PlanProjectionResult(
    val simulation: PkSimulationResult,
    val projectedDoseCount: Int,
    val projectedDoseTimesHours: List<Double>,
    val estimatedHalfLifeHours: Double?,
    val estimatedSteadyStateDays: Double?,
    val includesHistoricalDoses: Boolean
)

/**
 * Pure-Kotlin schedule expansion, reminder calculation, and future PK curve projection engine
 * for [MedicationPlan]s.
 */
object PlanScheduleEngine {

    private const val HOUR_MS = 3_600_000L
    private const val DAY_MS = 86_400_000L
    private const val MAX_OCCURRENCES = 360

    private val TIME_TOKEN_REGEX = Regex("(?<!\\d)(\\d{1,2}):(\\d{2})(?!\\d)")
    private val EVERY_HOURS_REGEX = Regex("(?:每|q|every)\\s*(\\d+(?:\\.\\d+)?)\\s*(?:小时|h|H|hr)")
    private val EVERY_DAYS_REGEX = Regex("(?:每|every)\\s*(\\d+)\\s*(?:天|日|d|D)")

    /**
     * Resolves a structured [PlanSchedule] for a revision, with graceful parsing fallback
     * for legacy free-text [PlanRevision.scheduleSummary] entries.
     * Returns null for PRN / unscheduled plans (e.g. "按需").
     */
    fun resolveEffectiveSchedule(revision: PlanRevision?): PlanSchedule? {
        if (revision == null) return null
        revision.schedule?.let { return it }

        val text = revision.scheduleSummary.trim()
        if (text.isEmpty()) return null
        val lower = text.lowercase()
        if (lower.contains("按需") || lower.contains("prn") || lower.contains("临时")) {
            return null
        }

        // 1. Explicit clock times in text (e.g. "08:00 / 20:00")
        val explicitTimes = TIME_TOKEN_REGEX.findAll(text)
            .mapNotNull { m ->
                val h = m.groupValues[1].toIntOrNull() ?: return@mapNotNull null
                val min = m.groupValues[2].toIntOrNull() ?: return@mapNotNull null
                if (h in 0..23 && min in 0..59) DailyClockTime(h, min) else null
            }
            .distinct()
            .sorted()
            .toList()
        if (explicitTimes.isNotEmpty()) {
            val daysMatch = EVERY_DAYS_REGEX.find(text)
            val intervalDays = daysMatch?.groupValues?.get(1)?.toIntOrNull()?.coerceAtLeast(1)
                ?: if (text.contains("隔日") || text.contains("隔天")) 2 else if (text.contains("每周")) 7 else 1
            return PlanSchedule(
                type = PlanScheduleType.DAILY_TIMES,
                dailyTimes = explicitTimes,
                intervalDays = intervalDays,
                reminderEnabled = false
            )
        }

        // 2. Fixed hour interval (e.g. "每12小时", "q8h")
        EVERY_HOURS_REGEX.find(text)?.let { m ->
            val hrs = m.groupValues[1].toDoubleOrNull()
            if (hrs != null && hrs >= 1.0) {
                return PlanSchedule(
                    type = PlanScheduleType.FIXED_INTERVAL,
                    dailyTimes = emptyList(),
                    intervalHours = hrs,
                    reminderEnabled = false
                )
            }
        }

        // 3. Fixed multi-day interval (e.g. "每14天", "每28天")
        EVERY_DAYS_REGEX.find(text)?.let { m ->
            val days = m.groupValues[1].toIntOrNull()
            if (days != null && days >= 2) {
                return PlanSchedule(
                    type = PlanScheduleType.DAILY_TIMES,
                    dailyTimes = listOf(DailyClockTime(9, 0)),
                    intervalDays = days,
                    reminderEnabled = false
                )
            }
        }

        // 4. Common clinical frequency shorthands
        return when {
            lower.contains("tid") || text.contains("三次") || text.contains("3次") -> PlanSchedule(
                type = PlanScheduleType.DAILY_TIMES,
                dailyTimes = listOf(DailyClockTime(8, 0), DailyClockTime(14, 0), DailyClockTime(20, 0)),
                reminderEnabled = false
            )
            lower.contains("bid") || text.contains("两次") || text.contains("2次") || text.contains("早晚") -> PlanSchedule(
                type = PlanScheduleType.DAILY_TIMES,
                dailyTimes = listOf(DailyClockTime(8, 0), DailyClockTime(20, 0)),
                reminderEnabled = false
            )
            lower.contains("qhs") || lower.contains("qn") || text.contains("睡前") || text.contains("每晚") -> PlanSchedule(
                type = PlanScheduleType.DAILY_TIMES,
                dailyTimes = listOf(DailyClockTime(22, 0)),
                reminderEnabled = false
            )
            text.contains("隔日") || text.contains("隔天") || lower.contains("qod") -> PlanSchedule(
                type = PlanScheduleType.DAILY_TIMES,
                dailyTimes = listOf(DailyClockTime(8, 0)),
                intervalDays = 2,
                reminderEnabled = false
            )
            text.contains("每周") || lower.contains("qw") -> PlanSchedule(
                type = PlanScheduleType.DAILY_TIMES,
                dailyTimes = listOf(DailyClockTime(9, 0)),
                intervalDays = 7,
                reminderEnabled = false
            )
            lower.contains("qd") || text.contains("每日") || text.contains("每天") || text.contains("早一次") -> PlanSchedule(
                type = PlanScheduleType.DAILY_TIMES,
                dailyTimes = listOf(DailyClockTime(8, 0)),
                reminderEnabled = false
            )
            else -> null
        }
    }

    /**
     * Expands scheduled occurrences for an ACTIVE [MedicationPlan] inside `[fromMillis, toMillis]`.
     */
    fun expandPlanOccurrences(
        plan: MedicationPlan,
        fromMillis: Long,
        toMillis: Long,
        zoneId: String,
        recentTakenDoses: List<DoseRecord> = emptyList(),
        deduplicateTaken: Boolean = true
    ): List<ScheduledDoseOccurrence> {
        if (plan.status != PlanStatus.ACTIVE) return emptyList()
        val rev = plan.currentRevision ?: return emptyList()
        val schedule = resolveEffectiveSchedule(rev) ?: return emptyList()
        val effectiveStart = max(fromMillis, plan.startAt.epochMillis)
        val effectiveEnd = plan.endAt?.let { min(toMillis, it.epochMillis) } ?: toMillis
        if (effectiveEnd < effectiveStart) return emptyList()

        val medTakenDoses = recentTakenDoses.filter {
            it.medicationInstanceId == plan.medicationInstanceId && it.status == DoseRecordStatus.TAKEN
        }
        return expandScheduleOccurrences(
            planId = plan.id,
            medicationInstanceId = plan.medicationInstanceId,
            plannedDose = rev.plannedDose,
            route = rev.route,
            scheduleSummary = rev.scheduleSummary,
            schedule = schedule,
            anchorStart = plan.startAt,
            fromMillis = effectiveStart,
            toMillis = effectiveEnd,
            zoneId = zoneId,
            medTakenDoses = medTakenDoses,
            deduplicateTaken = deduplicateTaken
        )
    }

    /**
     * Expands occurrences for any [PlanSchedule] (used both for persisted plans and unsaved draft previews).
     */
    fun expandScheduleOccurrences(
        planId: EntityId,
        medicationInstanceId: EntityId,
        plannedDose: Quantity,
        route: AdministrationRoute,
        scheduleSummary: String,
        schedule: PlanSchedule,
        anchorStart: RecordedTime,
        fromMillis: Long,
        toMillis: Long,
        zoneId: String,
        medTakenDoses: List<DoseRecord> = emptyList(),
        deduplicateTaken: Boolean = false
    ): List<ScheduledDoseOccurrence> {
        if (toMillis < fromMillis) return emptyList()
        val results = mutableListOf<ScheduledDoseOccurrence>()

        when (schedule.type) {
            PlanScheduleType.DAILY_TIMES -> {
                val times = schedule.dailyTimes.distinct().sorted().ifEmpty { listOf(DailyClockTime(8, 0)) }
                val stepDays = schedule.intervalDays.coerceAtLeast(1)

                val anchorParts = anchorStart.toLocalParts()
                val anchorNoon = localPartsToRecordedTime(
                    LocalDateTimeParts(anchorParts.year, anchorParts.month, anchorParts.day, 12, 0),
                    zoneId
                )?.epochMillis ?: anchorStart.epochMillis

                val fromParts = RecordedTime(fromMillis, zoneId).toLocalParts()
                val fromNoon = localPartsToRecordedTime(
                    LocalDateTimeParts(fromParts.year, fromParts.month, fromParts.day, 12, 0),
                    zoneId
                )?.epochMillis ?: fromMillis

                var dayOffset = floor((fromNoon - anchorNoon).toDouble() / DAY_MS.toDouble()).toInt() - 1
                if (dayOffset < 0) dayOffset = 0
                if (stepDays > 1 && dayOffset % stepDays != 0) {
                    dayOffset += stepDays - (dayOffset % stepDays)
                }

                val maxDayOffset = ceil((toMillis - anchorNoon).toDouble() / DAY_MS.toDouble()).toInt() + 2
                var cursorDay = dayOffset
                while (cursorDay <= maxDayOffset && results.size < MAX_OCCURRENCES) {
                    val probeNoon = anchorNoon + cursorDay.toLong() * DAY_MS
                    val dayParts = RecordedTime(probeNoon, zoneId).toLocalParts()
                    for (clock in times) {
                        val occTime = localPartsToRecordedTime(
                            LocalDateTimeParts(dayParts.year, dayParts.month, dayParts.day, clock.hour, clock.minute),
                            zoneId
                        ) ?: continue
                        if (occTime.epochMillis in fromMillis..toMillis) {
                            results += ScheduledDoseOccurrence(
                                planId = planId,
                                medicationInstanceId = medicationInstanceId,
                                scheduledAt = occTime,
                                plannedDose = plannedDose,
                                route = route,
                                scheduleSummary = scheduleSummary,
                                leadMinutes = schedule.leadMinutes
                            )
                        }
                    }
                    cursorDay += stepDays
                }
            }

            PlanScheduleType.FIXED_INTERVAL -> {
                val intervalHrs = (schedule.intervalHours ?: 24.0).coerceAtLeast(1.0)
                val stepMs = (intervalHrs * HOUR_MS).toLong().coerceAtLeast(30 * 60_000L)

                val recentAnchorDose = medTakenDoses
                    .filter { it.takenAt.epochMillis <= fromMillis }
                    .maxByOrNull { it.takenAt.epochMillis }
                    ?.takeIf { (fromMillis - it.takenAt.epochMillis) <= max(7L * DAY_MS, 2L * stepMs) }

                val baseMs = recentAnchorDose?.takenAt?.epochMillis ?: anchorStart.epochMillis
                var cursorMs = if (baseMs >= fromMillis) {
                    baseMs
                } else {
                    val steps = ceil((fromMillis - baseMs).toDouble() / stepMs.toDouble()).toLong().coerceAtLeast(1L)
                    baseMs + steps * stepMs
                }
                while (cursorMs <= toMillis && results.size < MAX_OCCURRENCES) {
                    results += ScheduledDoseOccurrence(
                        planId = planId,
                        medicationInstanceId = medicationInstanceId,
                        scheduledAt = RecordedTime(cursorMs, zoneId),
                        plannedDose = plannedDose,
                        route = route,
                        scheduleSummary = scheduleSummary,
                        leadMinutes = schedule.leadMinutes
                    )
                    cursorMs += stepMs
                }
            }
        }

        val sorted = results.sortedBy { it.scheduledAt.epochMillis }
        if (!deduplicateTaken || medTakenDoses.isEmpty()) return sorted

        val approxStepMs = estimateIntervalMillis(schedule)
        val toleranceMs = min(2L * HOUR_MS, (approxStepMs * 0.4).toLong()).coerceAtLeast(20 * 60_000L)
        return sorted.filterNot { occ ->
            medTakenDoses.any { dose -> abs(dose.takenAt.epochMillis - occ.scheduledAt.epochMillis) <= toleranceMs }
        }
    }

    /**
     * Computes overdue (within last 2h, not yet logged) and upcoming reminders across all active plans.
     */
    fun computeUpcomingReminders(
        plans: List<MedicationPlan>,
        medications: List<MedicationInstance>,
        recentDoses: List<DoseRecord>,
        now: RecordedTime = RecordedTime.now(),
        horizonHours: Double = 48.0,
        includeDisabled: Boolean = false
    ): List<UpcomingPlanReminder> {
        val medMap = medications.associateBy { it.id }
        val fromMs = now.epochMillis - 2L * HOUR_MS
        val toMs = now.epochMillis + (horizonHours * HOUR_MS).toLong()
        val items = mutableListOf<UpcomingPlanReminder>()

        for (plan in plans) {
            if (plan.status != PlanStatus.ACTIVE) continue
            val rev = plan.currentRevision ?: continue
            val schedule = resolveEffectiveSchedule(rev) ?: continue
            if (!includeDisabled && !schedule.reminderEnabled) continue

            val occurrences = expandPlanOccurrences(
                plan = plan,
                fromMillis = fromMs,
                toMillis = toMs,
                zoneId = now.zoneId,
                recentTakenDoses = recentDoses,
                deduplicateTaken = true
            )
            val medName = medMap[plan.medicationInstanceId]?.displayName ?: "未命名药物"
            for (occ in occurrences) {
                val deltaMin = (occ.scheduledAt.epochMillis - now.epochMillis) / 60_000L
                items += UpcomingPlanReminder(
                    plan = plan,
                    medicationName = medName,
                    occurrence = occ,
                    minutesUntil = deltaMin,
                    isOverdue = deltaMin < 0L,
                    isDueSoon = deltaMin in -120L..30L
                )
            }
        }

        return items.sortedBy { it.occurrence.scheduledAt.epochMillis }
    }

    /**
     * Simulates future blood-concentration curve projection for a medication plan.
     *
     * - When [historicalDoses] is non-empty and [includeHistory] is true, seamlessly continues from
     *   actual recent doses (`t <= 0`) into future planned doses (`t > 0`) on `[-historyLeadHours, horizonHours]`.
     * - Otherwise simulates pure steady-state ramp starting from `t = 0` over `[0, horizonHours]`.
     */
    fun simulatePlanProjection(
        profile: PkParameterProfile,
        plannedDose: Quantity,
        route: AdministrationRoute,
        schedule: PlanSchedule,
        covariates: PkPatientCovariates,
        now: RecordedTime = RecordedTime.now(),
        horizonHours: Double = 168.0,
        historicalDoses: List<DoseRecord> = emptyList(),
        includeHistory: Boolean = false,
        planId: EntityId = EntityId("preview-plan"),
        medicationInstanceId: EntityId = EntityId("preview-med"),
        scheduleSummary: String = schedule.buildDefaultSummary(),
        planStartAt: RecordedTime = now,
        sampleCount: Int = 180
    ): PlanProjectionResult? {
        val doseRaw = plannedDose.value.raw.toDoubleOrNull() ?: return null
        val doseMg = PkUnitConverter.doseToMg(doseRaw, plannedDose.unit) ?: return null
        if (doseMg <= 0.0) return null

        val takenHistory = if (includeHistory) {
            val lookbackMs = now.epochMillis - 30L * DAY_MS
            historicalDoses.filter {
                it.status == DoseRecordStatus.TAKEN &&
                    it.takenAt.epochMillis in lookbackMs..now.epochMillis
            }.sortedBy { it.takenAt.epochMillis }
        } else {
            emptyList()
        }

        val hasHistory = takenHistory.isNotEmpty()
        val endMs = now.epochMillis + (horizonHours * HOUR_MS).toLong()
        val futureOccurrences = expandScheduleOccurrences(
            planId = planId,
            medicationInstanceId = medicationInstanceId,
            plannedDose = plannedDose,
            route = route,
            scheduleSummary = scheduleSummary,
            schedule = schedule,
            anchorStart = if (hasHistory) planStartAt else now,
            fromMillis = now.epochMillis,
            toMillis = endMs,
            zoneId = now.zoneId,
            medTakenDoses = takenHistory,
            deduplicateTaken = hasHistory
        )

        val doseEvents = mutableListOf<PkDoseEvent>()
        if (hasHistory) {
            takenHistory.forEach { rec ->
                val raw = rec.actualDose.value.raw.toDoubleOrNull() ?: return@forEach
                val mg = PkUnitConverter.doseToMg(raw, rec.actualDose.unit) ?: return@forEach
                val tH = (rec.takenAt.epochMillis - now.epochMillis) / HOUR_MS.toDouble()
                doseEvents += PkDoseEvent(timeHours = tH, doseMg = mg, route = rec.route)
            }
        }

        val projectedTimesH = mutableListOf<Double>()
        if (futureOccurrences.isNotEmpty()) {
            futureOccurrences.forEach { occ ->
                val tH = (occ.scheduledAt.epochMillis - now.epochMillis) / HOUR_MS.toDouble()
                doseEvents += PkDoseEvent(timeHours = tH, doseMg = doseMg, route = route)
                projectedTimesH += tH
            }
        } else if (!hasHistory) {
            // Ensure pure preview always includes at least the initial dose at t=0
            doseEvents += PkDoseEvent(timeHours = 0.0, doseMg = doseMg, route = route)
            projectedTimesH += 0.0
        }

        val startHours = if (hasHistory) -min(24.0, horizonHours * 0.2) else 0.0
        val sim = PkEngine.simulate(
            PkSimulationRequest(
                profile = profile,
                doses = doseEvents.sortedBy { it.timeHours },
                covariates = covariates,
                startHours = startHours,
                endHours = horizonHours,
                sampleCount = sampleCount,
                monteCarloSamples = 0
            )
        )
        if (sim.points.isEmpty()) return null

        val estHalfLife = estimateHalfLifeHours(profile)
        val estSteadyDays = estHalfLife?.let { (it * 4.5 / 24.0).coerceAtLeast(0.2) }

        return PlanProjectionResult(
            simulation = sim,
            projectedDoseCount = projectedTimesH.size,
            projectedDoseTimesHours = projectedTimesH,
            estimatedHalfLifeHours = estHalfLife,
            estimatedSteadyStateDays = estSteadyDays,
            includesHistoricalDoses = hasHistory
        )
    }

    fun recommendedProjectionHorizonHours(profile: PkParameterProfile?, schedule: PlanSchedule?): Double {
        val intervalHrs = schedule?.let { estimateIntervalMillis(it) / HOUR_MS.toDouble() } ?: 24.0
        val halfLife = profile?.let(::estimateHalfLifeHours) ?: 12.0
        val target = max(intervalHrs * 4.0, halfLife * 5.0)
        return when {
            target > 720.0 -> 2160.0 // 90d for LAI
            target > 336.0 -> 720.0  // 30d
            target > 168.0 -> 336.0  // 14d
            target > 72.0 -> 168.0   // 7d
            else -> 72.0             // 3d
        }
    }

    private fun estimateIntervalMillis(schedule: PlanSchedule): Long {
        return when (schedule.type) {
            PlanScheduleType.FIXED_INTERVAL ->
                ((schedule.intervalHours ?: 24.0) * HOUR_MS).toLong().coerceAtLeast(HOUR_MS)
            PlanScheduleType.DAILY_TIMES -> {
                val perDay = schedule.dailyTimes.distinct().size.coerceAtLeast(1)
                (schedule.intervalDays.coerceAtLeast(1) * DAY_MS) / perDay
            }
        }
    }

    private fun estimateHalfLifeHours(profile: PkParameterProfile): Double? {
        profile.nca.halfLifeHours?.takeIf { it.isFinite() && it > 0.0 }?.let { return it }
        val v1 = profile.compartment.v1Liters?.takeIf { it.isFinite() && it > 0.0 }
        val cl = profile.compartment.clLitersPerHour?.takeIf { it.isFinite() && it > 0.0 }
        if (v1 != null && cl != null) {
            return ln(2.0) / (cl / v1)
        }
        return null
    }
}

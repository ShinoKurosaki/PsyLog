package org.shinokurosaki.psylog.engine.pk

import org.shinokurosaki.psylog.core.common.DecimalAmount
import org.shinokurosaki.psylog.core.common.EntityId
import org.shinokurosaki.psylog.core.common.LocalDateTimeParts
import org.shinokurosaki.psylog.core.common.RecordedTime
import org.shinokurosaki.psylog.core.common.localPartsToRecordedTime
import org.shinokurosaki.psylog.core.domain.model.AdministrationRoute
import org.shinokurosaki.psylog.core.domain.model.DailyClockTime
import org.shinokurosaki.psylog.core.domain.model.DoseRecord
import org.shinokurosaki.psylog.core.domain.model.DoseRecordStatus
import org.shinokurosaki.psylog.core.domain.model.MedicationInstance
import org.shinokurosaki.psylog.core.domain.model.MedicationPlan
import org.shinokurosaki.psylog.core.domain.model.MedicationStatus
import org.shinokurosaki.psylog.core.domain.model.PkAbsorptionModel
import org.shinokurosaki.psylog.core.domain.model.PkAbsorptionParams
import org.shinokurosaki.psylog.core.domain.model.PkCompartmentParams
import org.shinokurosaki.psylog.core.domain.model.PkNcaParams
import org.shinokurosaki.psylog.core.domain.model.PkParameterProfile
import org.shinokurosaki.psylog.core.domain.model.PkParameterSource
import org.shinokurosaki.psylog.core.domain.model.PlanRevision
import org.shinokurosaki.psylog.core.domain.model.PlanSchedule
import org.shinokurosaki.psylog.core.domain.model.PlanScheduleType
import org.shinokurosaki.psylog.core.domain.model.PlanStatus
import org.shinokurosaki.psylog.core.domain.model.Quantity
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlanScheduleEngineTest {

    private val zone = "Asia/Tokyo"

    private fun atLocal(year: Int, month: Int, day: Int, hour: Int, minute: Int): RecordedTime {
        return localPartsToRecordedTime(LocalDateTimeParts(year, month, day, hour, minute), zone)!!
    }

    @Test
    fun dailyTimesBidExpandsAndDeduplicatesAlreadyTakenDose() {
        val medId = EntityId("med-1")
        val planId = EntityId("plan-1")
        val startAt = atLocal(2027, 1, 1, 0, 0)
        val now = atLocal(2027, 1, 2, 8, 15)

        val schedule = PlanSchedule(
            type = PlanScheduleType.DAILY_TIMES,
            dailyTimes = listOf(DailyClockTime(8, 0), DailyClockTime(20, 0)),
            intervalDays = 1,
            reminderEnabled = true,
            leadMinutes = 10
        )
        val plan = MedicationPlan(
            id = planId,
            medicationInstanceId = medId,
            status = PlanStatus.ACTIVE,
            startAt = startAt,
            createdAt = startAt,
            updatedAt = startAt,
            currentRevision = PlanRevision(
                id = EntityId("rev-1"),
                planId = planId,
                revisionNumber = 1,
                plannedDose = Quantity(DecimalAmount("50"), "mg"),
                route = AdministrationRoute.ORAL,
                scheduleSummary = schedule.buildDefaultSummary(),
                schedule = schedule,
                createdAt = startAt
            )
        )
        val med = MedicationInstance(
            id = medId,
            catalogDrugId = null,
            displayName = "舍曲林",
            ingredientSnapshot = null,
            strengthSnapshot = null,
            dosageForm = null,
            createdAt = startAt,
            status = MedicationStatus.ACTIVE
        )

        // Before logging the 08:00 dose: 08:00 is overdue by 15 min
        val beforeTake = PlanScheduleEngine.computeUpcomingReminders(
            plans = listOf(plan),
            medications = listOf(med),
            recentDoses = emptyList(),
            now = now,
            horizonHours = 24.0
        )
        assertTrue(beforeTake.isNotEmpty())
        assertTrue(beforeTake.first().isOverdue)
        assertEquals(-15L, beforeTake.first().minutesUntil)
        assertEquals(beforeTake.first().occurrence.scheduledAt.epochMillis - 10 * 60_000L, beforeTake.first().occurrence.triggerAtEpochMillis)

        // After logging the 08:00 dose at 08:05: overdue reminder clears and next reminder is 20:00
        val takenDose = DoseRecord(
            id = EntityId("dose-1"),
            medicationInstanceId = medId,
            planId = planId,
            actualDose = Quantity(DecimalAmount("50"), "mg"),
            route = AdministrationRoute.ORAL,
            takenAt = atLocal(2027, 1, 2, 8, 5),
            recordedAt = now,
            status = DoseRecordStatus.TAKEN,
            notes = null
        )
        val afterTake = PlanScheduleEngine.computeUpcomingReminders(
            plans = listOf(plan),
            medications = listOf(med),
            recentDoses = listOf(takenDose),
            now = now,
            horizonHours = 24.0
        )
        assertTrue(afterTake.isNotEmpty())
        assertTrue(!afterTake.first().isOverdue)
        assertEquals(atLocal(2027, 1, 2, 20, 0).epochMillis, afterTake.first().occurrence.scheduledAt.epochMillis)
    }

    @Test
    fun fixedIntervalAnchorsToLatestTakenDose() {
        val medId = EntityId("med-int")
        val planId = EntityId("plan-int")
        val startAt = atLocal(2027, 1, 1, 8, 0)
        val lastTaken = atLocal(2027, 1, 2, 9, 30)
        val now = atLocal(2027, 1, 2, 10, 0)

        val schedule = PlanSchedule(
            type = PlanScheduleType.FIXED_INTERVAL,
            dailyTimes = emptyList(),
            intervalHours = 12.0,
            reminderEnabled = true
        )
        val occs = PlanScheduleEngine.expandScheduleOccurrences(
            planId = planId,
            medicationInstanceId = medId,
            plannedDose = Quantity(DecimalAmount("25"), "mg"),
            route = AdministrationRoute.ORAL,
            scheduleSummary = "每 12 小时",
            schedule = schedule,
            anchorStart = startAt,
            fromMillis = now.epochMillis,
            toMillis = now.epochMillis + 36L * 3_600_000L,
            zoneId = zone,
            medTakenDoses = listOf(
                DoseRecord(
                    id = EntityId("d1"),
                    medicationInstanceId = medId,
                    planId = planId,
                    actualDose = Quantity(DecimalAmount("25"), "mg"),
                    route = AdministrationRoute.ORAL,
                    takenAt = lastTaken,
                    recordedAt = lastTaken,
                    status = DoseRecordStatus.TAKEN,
                    notes = null
                )
            ),
            deduplicateTaken = true
        )
        assertEquals(3, occs.size)
        assertEquals(atLocal(2027, 1, 2, 21, 30).epochMillis, occs[0].scheduledAt.epochMillis)
        assertEquals(atLocal(2027, 1, 3, 9, 30).epochMillis, occs[1].scheduledAt.epochMillis)
    }

    @Test
    fun legacyTextFallbackParsesCommonSchedulesAndIgnoresPrn() {
        val now = RecordedTime.now()
        fun rev(summary: String) = PlanRevision(
            id = EntityId.random(),
            planId = EntityId("p"),
            revisionNumber = 1,
            plannedDose = Quantity(DecimalAmount("10"), "mg"),
            route = AdministrationRoute.ORAL,
            scheduleSummary = summary,
            schedule = null,
            createdAt = now
        )

        val bid = PlanScheduleEngine.resolveEffectiveSchedule(rev("每日早晚各一次"))
        assertNotNull(bid)
        assertEquals(2, bid.dailyTimes.size)

        val q12h = PlanScheduleEngine.resolveEffectiveSchedule(rev("每12小时一次"))
        assertNotNull(q12h)
        assertEquals(PlanScheduleType.FIXED_INTERVAL, q12h.type)
        assertEquals(12.0, q12h.intervalHours)

        val prn = PlanScheduleEngine.resolveEffectiveSchedule(rev("焦虑发作时按需服用"))
        assertNull(prn)
    }

    @Test
    fun simulatePlanProjectionBuildsSteadyStateRampAndContinuousCurve() {
        val now = atLocal(2027, 1, 2, 8, 0)
        val profile = PkParameterProfile(
            id = EntityId("pk-proj"),
            source = PkParameterSource.CATALOG_BUNDLED,
            route = AdministrationRoute.ORAL,
            compartment = PkCompartmentParams(v1Liters = 50.0, clLitersPerHour = 2.5, isApparentOverF = true),
            absorption = PkAbsorptionParams(model = PkAbsorptionModel.FIRST_ORDER, kaPerHour = 1.0),
            nca = PkNcaParams(halfLifeHours = 14.0, concentrationUnit = "ng/mL"),
            updatedAt = now
        )
        val schedule = PlanSchedule(
            type = PlanScheduleType.DAILY_TIMES,
            dailyTimes = listOf(DailyClockTime(8, 0), DailyClockTime(20, 0)),
            intervalDays = 1,
            reminderEnabled = true
        )

        val pureProj = PlanScheduleEngine.simulatePlanProjection(
            profile = profile,
            plannedDose = Quantity(DecimalAmount("50"), "mg"),
            route = AdministrationRoute.ORAL,
            schedule = schedule,
            covariates = PkPatientCovariates(70.0),
            now = now,
            horizonHours = 120.0,
            includeHistory = false
        )
        assertNotNull(pureProj)
        assertTrue(pureProj.projectedDoseCount >= 9)
        assertTrue(pureProj.simulation.metrics.cmax > 0.0)
        assertNotNull(pureProj.simulation.metrics.ctrough)
        assertNotNull(pureProj.simulation.metrics.cssAvg)
        assertTrue((pureProj.simulation.metrics.accumulationRatio ?: 0.0) > 1.2)
        assertNotNull(pureProj.estimatedSteadyStateDays)

        // With historical dose 12h ago, continuous projection starts before t=0 with non-zero residual
        val histDose = DoseRecord(
            id = EntityId("h1"),
            medicationInstanceId = EntityId("preview-med"),
            planId = null,
            actualDose = Quantity(DecimalAmount("50"), "mg"),
            route = AdministrationRoute.ORAL,
            takenAt = RecordedTime(now.epochMillis - 12L * 3_600_000L, zone),
            recordedAt = now,
            status = DoseRecordStatus.TAKEN,
            notes = null
        )
        val contProj = PlanScheduleEngine.simulatePlanProjection(
            profile = profile,
            plannedDose = Quantity(DecimalAmount("50"), "mg"),
            route = AdministrationRoute.ORAL,
            schedule = schedule,
            covariates = PkPatientCovariates(70.0),
            now = now,
            horizonHours = 72.0,
            historicalDoses = listOf(histDose),
            includeHistory = true
        )
        assertNotNull(contProj)
        assertTrue(contProj.includesHistoricalDoses)
        assertTrue(contProj.simulation.points.first().timeHours < 0.0)
    }
}

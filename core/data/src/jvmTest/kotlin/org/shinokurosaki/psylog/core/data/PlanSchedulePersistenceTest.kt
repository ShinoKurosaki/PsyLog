package org.shinokurosaki.psylog.core.data

import kotlinx.coroutines.runBlocking
import org.shinokurosaki.psylog.core.common.DecimalAmount
import org.shinokurosaki.psylog.core.common.EntityId
import org.shinokurosaki.psylog.core.common.RecordedTime
import org.shinokurosaki.psylog.core.database.JvmDatabaseDriverFactory
import org.shinokurosaki.psylog.core.domain.model.AdministrationRoute
import org.shinokurosaki.psylog.core.domain.model.DailyClockTime
import org.shinokurosaki.psylog.core.domain.model.MedicationInstance
import org.shinokurosaki.psylog.core.domain.model.MedicationStatus
import org.shinokurosaki.psylog.core.domain.model.PlanSchedule
import org.shinokurosaki.psylog.core.domain.model.PlanScheduleType
import org.shinokurosaki.psylog.core.domain.model.PlanStatus
import org.shinokurosaki.psylog.core.domain.model.Quantity
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class PlanSchedulePersistenceTest {

    @Test
    fun persistsStructuredPlanScheduleAcrossCreateAndRevise(): Unit = runBlocking {
        val container = PsyLogDataContainer(JvmDatabaseDriverFactory.inMemory())
        val med = MedicationInstance(
            id = EntityId.random(),
            catalogDrugId = null,
            displayName = "拉莫三嗪",
            ingredientSnapshot = null,
            strengthSnapshot = null,
            dosageForm = null,
            createdAt = RecordedTime.now(),
            status = MedicationStatus.ACTIVE
        )
        container.medicationRepository.insert(med)

        val initialSchedule = PlanSchedule(
            type = PlanScheduleType.DAILY_TIMES,
            dailyTimes = listOf(DailyClockTime(8, 30), DailyClockTime(20, 30)),
            intervalDays = 1,
            reminderEnabled = true,
            leadMinutes = 10
        )
        val created = container.medicationPlanRepository.createPlan(
            medicationInstanceId = med.id,
            plannedDose = Quantity(DecimalAmount("25"), "mg"),
            route = AdministrationRoute.ORAL,
            scheduleSummary = initialSchedule.buildDefaultSummary(),
            schedule = initialSchedule
        )

        val reloaded = container.medicationPlanRepository.getById(created.id)
        assertNotNull(reloaded)
        val loadedSched = reloaded.currentRevision?.schedule
        assertNotNull(loadedSched)
        assertEquals(PlanScheduleType.DAILY_TIMES, loadedSched.type)
        assertEquals(listOf(DailyClockTime(8, 30), DailyClockTime(20, 30)), loadedSched.dailyTimes)
        assertEquals(true, loadedSched.reminderEnabled)
        assertEquals(10, loadedSched.leadMinutes)

        val revisedSchedule = PlanSchedule(
            type = PlanScheduleType.FIXED_INTERVAL,
            dailyTimes = emptyList(),
            intervalHours = 12.0,
            reminderEnabled = false,
            leadMinutes = 0
        )
        container.medicationPlanRepository.revisePlan(
            planId = created.id,
            status = PlanStatus.ACTIVE,
            plannedDose = Quantity(DecimalAmount("50"), "mg"),
            route = AdministrationRoute.ORAL,
            scheduleSummary = revisedSchedule.buildDefaultSummary(),
            schedule = revisedSchedule
        )

        val afterRevise = container.medicationPlanRepository.getById(created.id)
        assertNotNull(afterRevise)
        assertEquals(2, afterRevise.currentRevision?.revisionNumber)
        assertEquals(PlanScheduleType.FIXED_INTERVAL, afterRevise.currentRevision?.schedule?.type)
        assertEquals(12.0, afterRevise.currentRevision?.schedule?.intervalHours)
        assertEquals(false, afterRevise.currentRevision?.schedule?.reminderEnabled)
    }
}

package org.shinokurosaki.psylog.core.data

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.shinokurosaki.psylog.core.common.DecimalAmount
import org.shinokurosaki.psylog.core.common.EntityId
import org.shinokurosaki.psylog.core.common.RecordedTime
import org.shinokurosaki.psylog.core.database.personal.Medication_plan
import org.shinokurosaki.psylog.core.database.personal.PersonalDatabase
import org.shinokurosaki.psylog.core.database.personal.Plan_revision
import org.shinokurosaki.psylog.core.domain.model.AdministrationRoute
import org.shinokurosaki.psylog.core.domain.model.MedicationPlan
import org.shinokurosaki.psylog.core.domain.model.PlanRevision
import org.shinokurosaki.psylog.core.domain.model.PlanSchedule
import org.shinokurosaki.psylog.core.domain.model.PlanStatus
import org.shinokurosaki.psylog.core.domain.model.Quantity
import org.shinokurosaki.psylog.core.domain.repository.MedicationPlanRepository

class SqlDelightMedicationPlanRepository(
    private val database: PersonalDatabase,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO
) : MedicationPlanRepository {

    private val queries get() = database.personalQueries

    override suspend fun getById(id: EntityId): MedicationPlan? = withContext(dispatcher) {
        queries.selectPlanById(id.value).executeAsOneOrNull()?.let(::hydratePlan)
    }

    override suspend fun getByMedication(medicationId: EntityId): List<MedicationPlan> = withContext(dispatcher) {
        queries.selectPlansByMedication(medicationId.value).executeAsList().map(::hydratePlan)
    }

    override suspend fun getAll(): List<MedicationPlan> = withContext(dispatcher) {
        queries.selectAllPlans().executeAsList().map(::hydratePlan)
    }

    override suspend fun createPlan(
        medicationInstanceId: EntityId,
        plannedDose: Quantity,
        route: AdministrationRoute,
        scheduleSummary: String,
        schedule: PlanSchedule?,
        notes: String?,
        startAt: RecordedTime,
        endAt: RecordedTime?
    ): MedicationPlan = withContext(dispatcher) {
        val now = RecordedTime.now()
        val planId = EntityId.random()
        val revisionId = EntityId.random()
        val trimmedSummary = scheduleSummary.trim().ifEmpty { schedule?.buildDefaultSummary().orEmpty() }
        val normalizedNotes = notes?.trim()?.ifBlank { null }
        val encodedSchedule = PlanScheduleStorageCodec.encode(schedule)

        database.transactionWithResult {
            queries.insertPlan(
                id = planId.value,
                medication_instance_id = medicationInstanceId.value,
                status = PlanStatus.ACTIVE.name,
                start_at_millis = startAt.epochMillis,
                start_at_zone = startAt.zoneId,
                end_at_millis = endAt?.epochMillis,
                end_at_zone = endAt?.zoneId,
                created_at_millis = now.epochMillis,
                created_at_zone = now.zoneId,
                updated_at_millis = now.epochMillis,
                updated_at_zone = now.zoneId
            )
            queries.insertPlanRevision(
                id = revisionId.value,
                plan_id = planId.value,
                revision_number = 1L,
                planned_dose_value = plannedDose.value.raw,
                planned_dose_unit = plannedDose.unit,
                route = route.name,
                schedule_summary = trimmedSummary,
                schedule_json = encodedSchedule,
                notes = normalizedNotes,
                created_at_millis = now.epochMillis,
                created_at_zone = now.zoneId
            )
            queries.insertAuditEvent(
                id = EntityId.random().value,
                entity_type = ENTITY_TYPE_PLAN,
                entity_id = planId.value,
                action = "CREATED",
                payload = "revision=1,status=${PlanStatus.ACTIVE.name}",
                created_at_millis = now.epochMillis,
                created_at_zone = now.zoneId
            )
            val revision = PlanRevision(
                id = revisionId,
                planId = planId,
                revisionNumber = 1,
                plannedDose = plannedDose,
                route = route,
                scheduleSummary = trimmedSummary,
                schedule = schedule,
                notes = normalizedNotes,
                createdAt = now
            )
            MedicationPlan(
                id = planId,
                medicationInstanceId = medicationInstanceId,
                status = PlanStatus.ACTIVE,
                startAt = startAt,
                endAt = endAt,
                createdAt = now,
                updatedAt = now,
                currentRevision = revision
            )
        }
    }

    override suspend fun revisePlan(
        planId: EntityId,
        status: PlanStatus,
        plannedDose: Quantity,
        route: AdministrationRoute,
        scheduleSummary: String,
        schedule: PlanSchedule?,
        notes: String?,
        endAt: RecordedTime?
    ): PlanRevision = withContext(dispatcher) {
        val now = RecordedTime.now()
        val revisionId = EntityId.random()
        val trimmedSummary = scheduleSummary.trim().ifEmpty { schedule?.buildDefaultSummary().orEmpty() }
        val normalizedNotes = notes?.trim()?.ifBlank { null }
        val encodedSchedule = PlanScheduleStorageCodec.encode(schedule)

        database.transactionWithResult {
            val nextRevisionNumber = (queries.selectMaxPlanRevisionNumber(planId.value).executeAsOne() + 1L).toInt()
            queries.updatePlan(
                status = status.name,
                end_at_millis = endAt?.epochMillis,
                end_at_zone = endAt?.zoneId,
                updated_at_millis = now.epochMillis,
                updated_at_zone = now.zoneId,
                id = planId.value
            )
            queries.insertPlanRevision(
                id = revisionId.value,
                plan_id = planId.value,
                revision_number = nextRevisionNumber.toLong(),
                planned_dose_value = plannedDose.value.raw,
                planned_dose_unit = plannedDose.unit,
                route = route.name,
                schedule_summary = trimmedSummary,
                schedule_json = encodedSchedule,
                notes = normalizedNotes,
                created_at_millis = now.epochMillis,
                created_at_zone = now.zoneId
            )
            queries.insertAuditEvent(
                id = EntityId.random().value,
                entity_type = ENTITY_TYPE_PLAN,
                entity_id = planId.value,
                action = "REVISED",
                payload = "revision=$nextRevisionNumber,status=${status.name}",
                created_at_millis = now.epochMillis,
                created_at_zone = now.zoneId
            )
            PlanRevision(
                id = revisionId,
                planId = planId,
                revisionNumber = nextRevisionNumber,
                plannedDose = plannedDose,
                route = route,
                scheduleSummary = trimmedSummary,
                schedule = schedule,
                notes = normalizedNotes,
                createdAt = now
            )
        }
    }

    override suspend fun getRevisions(planId: EntityId): List<PlanRevision> = withContext(dispatcher) {
        queries.selectPlanRevisionsByPlan(planId.value).executeAsList().map { it.toDomain() }
    }

    private fun hydratePlan(row: Medication_plan): MedicationPlan {
        val endMillis = row.end_at_millis
        val endZone = row.end_at_zone
        val endAt = if (endMillis != null && endZone != null) {
            RecordedTime(endMillis, endZone)
        } else {
            null
        }
        val latestRevision = queries.selectLatestPlanRevision(row.id).executeAsOneOrNull()?.toDomain()
        return MedicationPlan(
            id = EntityId(row.id),
            medicationInstanceId = EntityId(row.medication_instance_id),
            status = PlanStatus.valueOf(row.status),
            startAt = RecordedTime(row.start_at_millis, row.start_at_zone),
            endAt = endAt,
            createdAt = RecordedTime(row.created_at_millis, row.created_at_zone),
            updatedAt = RecordedTime(row.updated_at_millis, row.updated_at_zone),
            currentRevision = latestRevision
        )
    }

    private fun Plan_revision.toDomain(): PlanRevision = PlanRevision(
        id = EntityId(id),
        planId = EntityId(plan_id),
        revisionNumber = revision_number.toInt(),
        plannedDose = Quantity(DecimalAmount(planned_dose_value), planned_dose_unit),
        route = AdministrationRoute.valueOf(route),
        scheduleSummary = schedule_summary,
        schedule = PlanScheduleStorageCodec.decode(schedule_json),
        notes = notes,
        createdAt = RecordedTime(created_at_millis, created_at_zone)
    )

    companion object {
        const val ENTITY_TYPE_PLAN = "MEDICATION_PLAN"
    }
}

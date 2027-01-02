package org.shinokurosaki.psylog.core.domain.repository

import org.shinokurosaki.psylog.core.common.EntityId
import org.shinokurosaki.psylog.core.common.RecordedTime
import org.shinokurosaki.psylog.core.domain.model.AdministrationRoute
import org.shinokurosaki.psylog.core.domain.model.MedicationPlan
import org.shinokurosaki.psylog.core.domain.model.PlanRevision
import org.shinokurosaki.psylog.core.domain.model.PlanSchedule
import org.shinokurosaki.psylog.core.domain.model.PlanStatus
import org.shinokurosaki.psylog.core.domain.model.Quantity

interface MedicationPlanRepository {
    suspend fun getById(id: EntityId): MedicationPlan?
    suspend fun getByMedication(medicationId: EntityId): List<MedicationPlan>
    suspend fun getAll(): List<MedicationPlan>
    suspend fun createPlan(
        medicationInstanceId: EntityId,
        plannedDose: Quantity,
        route: AdministrationRoute,
        scheduleSummary: String,
        schedule: PlanSchedule? = null,
        notes: String? = null,
        startAt: RecordedTime = RecordedTime.now(),
        endAt: RecordedTime? = null
    ): MedicationPlan
    suspend fun revisePlan(
        planId: EntityId,
        status: PlanStatus,
        plannedDose: Quantity,
        route: AdministrationRoute,
        scheduleSummary: String,
        schedule: PlanSchedule? = null,
        notes: String? = null,
        endAt: RecordedTime? = null
    ): PlanRevision
    suspend fun getRevisions(planId: EntityId): List<PlanRevision>
}

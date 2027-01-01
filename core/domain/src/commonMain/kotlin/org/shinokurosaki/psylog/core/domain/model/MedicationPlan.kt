package org.shinokurosaki.psylog.core.domain.model

import org.shinokurosaki.psylog.core.common.EntityId
import org.shinokurosaki.psylog.core.common.RecordedTime

enum class PlanStatus {
    ACTIVE,
    PAUSED,
    COMPLETED,
    CANCELLED
}

data class PlanRevision(
    val id: EntityId,
    val planId: EntityId,
    val revisionNumber: Int,
    val plannedDose: Quantity,
    val route: AdministrationRoute,
    val scheduleSummary: String,
    val notes: String? = null,
    val createdAt: RecordedTime
)

data class MedicationPlan(
    val id: EntityId,
    val medicationInstanceId: EntityId,
    val status: PlanStatus,
    val startAt: RecordedTime,
    val endAt: RecordedTime? = null,
    val createdAt: RecordedTime,
    val updatedAt: RecordedTime,
    val currentRevision: PlanRevision? = null
)

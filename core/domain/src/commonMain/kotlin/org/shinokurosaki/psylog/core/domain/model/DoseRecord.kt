package org.shinokurosaki.psylog.core.domain.model

import org.shinokurosaki.psylog.core.common.EntityId
import org.shinokurosaki.psylog.core.common.RecordedTime

data class DoseRecord(
    val id: EntityId,
    val medicationInstanceId: EntityId,
    val planId: EntityId?,
    val actualDose: Quantity,
    val route: AdministrationRoute,
    val takenAt: RecordedTime,
    val recordedAt: RecordedTime,
    val status: DoseRecordStatus,
    val notes: String?
)

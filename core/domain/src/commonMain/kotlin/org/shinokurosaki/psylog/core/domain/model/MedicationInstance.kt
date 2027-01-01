package org.shinokurosaki.psylog.core.domain.model

import org.shinokurosaki.psylog.core.common.EntityId
import org.shinokurosaki.psylog.core.common.RecordedTime

data class MedicationInstance(
    val id: EntityId,
    val catalogDrugId: EntityId?,
    val displayName: String,
    val ingredientSnapshot: String?,
    val strengthSnapshot: Quantity?,
    val dosageForm: String?,
    val createdAt: RecordedTime,
    val status: MedicationStatus
)

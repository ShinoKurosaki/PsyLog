package org.shinokurosaki.psylog.ui

import org.shinokurosaki.psylog.core.common.DecimalAmount
import org.shinokurosaki.psylog.core.common.EntityId
import org.shinokurosaki.psylog.core.common.RecordedTime
import org.shinokurosaki.psylog.core.data.PsyLogDataContainer
import org.shinokurosaki.psylog.core.domain.model.AdministrationRoute
import org.shinokurosaki.psylog.core.domain.model.CatalogDrug
import org.shinokurosaki.psylog.core.domain.model.DoseRecord
import org.shinokurosaki.psylog.core.domain.model.DoseRecordStatus
import org.shinokurosaki.psylog.core.domain.model.MedicationInstance
import org.shinokurosaki.psylog.core.domain.model.MedicationStatus
import org.shinokurosaki.psylog.core.domain.model.Quantity

sealed interface BatchDoseTarget {
    data class Personal(
        val medication: MedicationInstance,
        val planId: EntityId? = null,
    ) : BatchDoseTarget

    data class Catalog(
        val catalogDrug: CatalogDrug,
        val formulation: String?,
    ) : BatchDoseTarget
}

data class BatchDoseDraft(
    val localKey: String,
    val target: BatchDoseTarget,
    val displayTitle: String,
    val amountRaw: String,
    val unit: String,
    val route: AdministrationRoute,
    val takenAt: RecordedTime,
    val status: DoseRecordStatus,
    val notes: String,
)

/**
 * Generates 1 or N chronologically ordered [BatchDoseDraft] items spaced by [intervalHours].
 */
fun expandBatchDoseDrafts(
    target: BatchDoseTarget,
    displayTitle: String,
    amount: DecimalAmount,
    unit: String,
    route: AdministrationRoute,
    anchorTakenAt: RecordedTime,
    status: DoseRecordStatus,
    notes: String,
    repeatCount: Int,
    intervalHours: Int,
    backwards: Boolean,
): List<BatchDoseDraft> {
    val count = repeatCount.coerceAtLeast(1)
    val stepMs = intervalHours.coerceAtLeast(1) * 3_600_000L
    return (0 until count).map { idx ->
        val offset = if (backwards) -idx * stepMs else idx * stepMs
        BatchDoseDraft(
            localKey = EntityId.random().value,
            target = target,
            displayTitle = displayTitle,
            amountRaw = amount.raw,
            unit = unit.trim(),
            route = route,
            takenAt = RecordedTime(anchorTakenAt.epochMillis + offset, anchorTakenAt.zoneId),
            status = status,
            notes = notes.trim(),
        )
    }.sortedBy { it.takenAt.epochMillis }
}

/**
 * Persists a batch of [BatchDoseDraft] records, automatically reusing or creating a single
 * [MedicationInstance] per `(catalogDrugId, formulation)` across the entire batch.
 */
suspend fun persistBatchDoseDrafts(
    dataContainer: PsyLogDataContainer,
    drafts: List<BatchDoseDraft>,
): Result<Int> {
    if (drafts.isEmpty()) return Result.success(0)
    val parsedQuantities = drafts.map { draft ->
        runCatching {
            Quantity(DecimalAmount(draft.amountRaw.trim()), draft.unit.trim())
        }.getOrElse {
            return Result.failure(IllegalArgumentException("「${draft.displayTitle}」剂量格式无效"))
        }
    }

    val now = RecordedTime.now()
    val cachedMedications = dataContainer.medicationRepository.getAll().toMutableList()

    drafts.forEachIndexed { idx, draft ->
        val (targetMedId, targetPlanId) = when (val t = draft.target) {
            is BatchDoseTarget.Personal -> t.medication.id to t.planId
            is BatchDoseTarget.Catalog -> {
                val normalizedForm = t.formulation?.trim()?.ifBlank { null }
                val effectiveForm = normalizedForm ?: t.catalogDrug.dosageForm?.trim()?.ifBlank { null }
                val existing = cachedMedications.firstOrNull { m ->
                    m.catalogDrugId == t.catalogDrug.id &&
                        m.dosageForm?.trim()?.lowercase() == effectiveForm?.lowercase()
                }
                val resolvedMed = existing ?: run {
                    val display = if (normalizedForm != null && !t.catalogDrug.displayName.contains(normalizedForm, ignoreCase = true)) {
                        "${t.catalogDrug.displayName}（$normalizedForm）"
                    } else {
                        t.catalogDrug.displayName
                    }
                    val created = MedicationInstance(
                        id = EntityId.random(),
                        catalogDrugId = t.catalogDrug.id,
                        displayName = display,
                        ingredientSnapshot = t.catalogDrug.genericName,
                        strengthSnapshot = null,
                        dosageForm = effectiveForm,
                        createdAt = now,
                        status = MedicationStatus.ACTIVE,
                    )
                    dataContainer.medicationRepository.insert(created)
                    cachedMedications += created
                    created
                }
                resolvedMed.id to null
            }
        }
        dataContainer.doseRecordRepository.insert(
            DoseRecord(
                id = EntityId.random(),
                medicationInstanceId = targetMedId,
                planId = targetPlanId,
                actualDose = parsedQuantities[idx],
                route = draft.route,
                takenAt = draft.takenAt,
                recordedAt = now,
                status = draft.status,
                notes = draft.notes.trim().ifBlank { null },
            )
        )
    }

    return Result.success(drafts.size)
}

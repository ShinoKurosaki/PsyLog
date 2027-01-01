package org.shinokurosaki.psylog.core.data

import kotlinx.coroutines.runBlocking
import org.shinokurosaki.psylog.core.common.DecimalAmount
import org.shinokurosaki.psylog.core.common.EntityId
import org.shinokurosaki.psylog.core.common.RecordedTime
import org.shinokurosaki.psylog.core.database.JvmDatabaseDriverFactory
import org.shinokurosaki.psylog.core.domain.model.AdministrationRoute
import org.shinokurosaki.psylog.core.domain.model.CatalogDrug
import org.shinokurosaki.psylog.core.domain.model.DoseRecord
import org.shinokurosaki.psylog.core.domain.model.DoseRecordStatus
import org.shinokurosaki.psylog.core.domain.model.EffectRecord
import org.shinokurosaki.psylog.core.domain.model.HealthRecord
import org.shinokurosaki.psylog.core.domain.model.HealthRecordType
import org.shinokurosaki.psylog.core.domain.model.MedicationInstance
import org.shinokurosaki.psylog.core.domain.model.MedicationStatus
import org.shinokurosaki.psylog.core.domain.model.ObservedEffectCategory
import org.shinokurosaki.psylog.core.domain.model.PkObservation
import org.shinokurosaki.psylog.core.domain.model.Quantity
import org.shinokurosaki.psylog.core.domain.model.Report
import org.shinokurosaki.psylog.core.domain.model.ReportVisibility
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DoseDeleteAndClearAllTest {

    @Test
    fun deleteDoseSoftDeletesWithAuditAndClearAllWipesFkSafely(): Unit = runBlocking {
        val container = PsyLogDataContainer(JvmDatabaseDriverFactory.inMemory())
        val now = RecordedTime.now()

        val catId = EntityId.random()
        container.drugCatalogRepository.upsert(
            CatalogDrug(
                id = catId,
                genericName = "test-cat",
                displayName = "目录药",
                casNumber = "555-55-5",
                updatedAt = now,
            )
        )

        val medId = EntityId.random()
        container.medicationRepository.insert(
            MedicationInstance(
                id = medId,
                catalogDrugId = catId,
                displayName = "目录药",
                ingredientSnapshot = "test-cat",
                strengthSnapshot = null,
                dosageForm = "速释片",
                createdAt = now,
                status = MedicationStatus.ACTIVE,
            )
        )

        val doseId = EntityId.random()
        container.doseRecordRepository.insert(
            DoseRecord(
                id = doseId,
                medicationInstanceId = medId,
                planId = null,
                actualDose = Quantity(DecimalAmount("10"), "mg"),
                route = AdministrationRoute.ORAL,
                takenAt = now,
                recordedAt = now,
                status = DoseRecordStatus.TAKEN,
                notes = "test",
            )
        )
        assertEquals(1, container.doseRecordRepository.getAll().size)

        // 1. Delete single dose record
        container.doseRecordRepository.delete(doseId)
        assertTrue(container.doseRecordRepository.getAll().isEmpty())
        val audits = container.auditRepository.getByEntity("DOSE_RECORD", doseId)
        assertTrue(audits.any { it.action == "DELETED" })

        // Add other personal tables to verify FK-safe cascade wipe
        container.medicationPlanRepository.createPlan(
            medicationInstanceId = medId,
            plannedDose = Quantity(DecimalAmount("10"), "mg"),
            route = AdministrationRoute.ORAL,
            scheduleSummary = "每日一次",
            notes = null,
        )
        container.effectRecordRepository.insert(
            EffectRecord(
                id = EntityId.random(),
                medicationInstanceId = medId,
                observedAt = now,
                category = ObservedEffectCategory.SUBJECTIVE,
                description = "平静",
                severity = 3,
            )
        )
        container.healthRecordRepository.insert(
            HealthRecord(
                id = EntityId.random(),
                recordType = HealthRecordType.VITAL,
                name = "体重",
                value = "65",
                unit = "kg",
                measuredAt = now,
                notes = null,
            )
        )
        container.pkObservationRepository.insert(
            PkObservation(
                id = EntityId.random(),
                medicationInstanceId = medId,
                concentration = Quantity(DecimalAmount("12"), "ng/mL"),
                sampledAt = now,
            )
        )
        container.reportRepository.saveDraft(
            report = Report(EntityId.random(), "测试报告", ReportVisibility.PRIVATE, now, now),
            markdownContent = "# hello",
            snapshotManifest = null,
            references = emptyList(),
        )

        // 2. Clear personal data only -> catalog remains intact
        container.clearAllData(includeCatalog = false)
        assertTrue(container.medicationRepository.getAll().isEmpty())
        assertTrue(container.medicationPlanRepository.getAll().isEmpty())
        assertTrue(container.effectRecordRepository.getAll().isEmpty())
        assertTrue(container.healthRecordRepository.getAll().isEmpty())
        assertTrue(container.pkObservationRepository.getAll().isEmpty())
        assertTrue(container.reportRepository.getAll().isEmpty())
        assertTrue(container.auditRepository.getRecent(10).isEmpty())
        assertEquals(1, container.drugCatalogRepository.getAll().size)

        // 3. Clear including catalog -> both DBs completely empty
        container.clearAllData(includeCatalog = true)
        assertTrue(container.drugCatalogRepository.getAll().isEmpty())
    }
}

package org.shinokurosaki.psylog.integration.importexport

import kotlinx.coroutines.runBlocking
import org.shinokurosaki.psylog.core.common.DecimalAmount
import org.shinokurosaki.psylog.core.common.EntityId
import org.shinokurosaki.psylog.core.common.RecordedTime
import org.shinokurosaki.psylog.core.data.PsyLogDataContainer
import org.shinokurosaki.psylog.core.database.JvmDatabaseDriverFactory
import org.shinokurosaki.psylog.core.domain.model.AdministrationRoute
import org.shinokurosaki.psylog.core.domain.model.DoseRecord
import org.shinokurosaki.psylog.core.domain.model.DoseRecordStatus
import org.shinokurosaki.psylog.core.domain.model.EffectRecord
import org.shinokurosaki.psylog.core.domain.model.HealthRecord
import org.shinokurosaki.psylog.core.domain.model.HealthRecordType
import org.shinokurosaki.psylog.core.domain.model.MedicationInstance
import org.shinokurosaki.psylog.core.domain.model.MedicationStatus
import org.shinokurosaki.psylog.core.domain.model.ObservedEffectCategory
import org.shinokurosaki.psylog.core.domain.model.PkCompartmentParams
import org.shinokurosaki.psylog.core.domain.model.PkObservation
import org.shinokurosaki.psylog.core.domain.model.PkParameterProfile
import org.shinokurosaki.psylog.core.domain.model.PkParameterSource
import org.shinokurosaki.psylog.core.domain.model.Quantity
import org.shinokurosaki.psylog.core.domain.model.Report
import org.shinokurosaki.psylog.core.domain.model.ReportVisibility
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ImportExportTest {

    private fun createJsonHelper(container: PsyLogDataContainer) = PersonalJsonExporterImporter(
        medicationRepository = container.medicationRepository,
        medicationPlanRepository = container.medicationPlanRepository,
        doseRecordRepository = container.doseRecordRepository,
        pkProfileRepository = container.pkProfileRepository,
        pkObservationRepository = container.pkObservationRepository,
        pkCurveRepository = container.pkCurveRepository,
        effectRecordRepository = container.effectRecordRepository,
        healthRecordRepository = container.healthRecordRepository,
        reportRepository = container.reportRepository
    )

    @Test
    fun personalJsonRoundTripAndDuplicateIdempotencyWork() = runBlocking {
        val source = PsyLogDataContainer(JvmDatabaseDriverFactory.inMemory())
        val now = RecordedTime(1_700_000_000_000L, "UTC")

        val med = MedicationInstance(
            id = EntityId.random(),
            catalogDrugId = null,
            displayName = "Export Med",
            ingredientSnapshot = "Generic Ingredient",
            strengthSnapshot = Quantity(DecimalAmount("10"), "mg"),
            dosageForm = "Tablet",
            createdAt = now,
            status = MedicationStatus.ACTIVE
        )
        source.medicationRepository.insert(med)
        source.medicationPlanRepository.createPlan(
            medicationInstanceId = med.id,
            plannedDose = Quantity(DecimalAmount("10"), "mg"),
            route = AdministrationRoute.ORAL,
            scheduleSummary = "Daily morning",
            startAt = now
        )
        source.doseRecordRepository.insert(
            DoseRecord(
                id = EntityId.random(),
                medicationInstanceId = med.id,
                planId = null,
                actualDose = Quantity(DecimalAmount("10"), "mg"),
                route = AdministrationRoute.ORAL,
                takenAt = now,
                recordedAt = now,
                status = DoseRecordStatus.TAKEN,
                notes = "With water"
            )
        )
        source.pkProfileRepository.upsertUserProfile(
            PkParameterProfile(
                id = EntityId.random(),
                source = PkParameterSource.USER_CUSTOM,
                medicationInstanceId = med.id,
                route = AdministrationRoute.ORAL,
                compartment = PkCompartmentParams(v1Liters = 45.0, clLitersPerHour = 4.5),
                updatedAt = now
            )
        )
        source.pkObservationRepository.insert(
            PkObservation(
                id = EntityId.random(),
                medicationInstanceId = med.id,
                concentration = Quantity(DecimalAmount("95.2"), "ng/mL"),
                sampledAt = now
            )
        )
        source.effectRecordRepository.insert(
            EffectRecord(
                id = EntityId.random(),
                medicationInstanceId = med.id,
                observedAt = now,
                category = ObservedEffectCategory.THERAPEUTIC,
                description = "Steady baseline",
                severity = 2
            )
        )
        source.healthRecordRepository.insert(
            HealthRecord(
                id = EntityId.random(),
                recordType = HealthRecordType.VITAL,
                name = "HR",
                value = "68",
                unit = "bpm",
                measuredAt = now
            )
        )
        val rep = Report(EntityId.random(), "Backup Report", ReportVisibility.PRIVATE, now, now)
        source.reportRepository.saveDraft(rep, "# Body", null)

        val exportedJson = createJsonHelper(source).exportJson()

        val target = PsyLogDataContainer(JvmDatabaseDriverFactory.inMemory())
        val targetHelper = createJsonHelper(target)
        val firstImport = targetHelper.importJson(exportedJson)
        assertTrue(firstImport.errors.isEmpty(), "Unexpected errors: ${firstImport.errors}")
        assertEquals(1, firstImport.medicationsImported)
        assertEquals(1, firstImport.plansImported)
        assertEquals(1, firstImport.doseRecordsImported)
        assertEquals(1, firstImport.pkProfilesImported)
        assertEquals(1, firstImport.pkObservationsImported)
        assertEquals(1, firstImport.effectRecordsImported)
        assertEquals(1, firstImport.healthRecordsImported)
        assertEquals(1, firstImport.reportsImported)

        // Second import of identical payload must skip duplicates cleanly
        val secondImport = targetHelper.importJson(exportedJson)
        assertEquals(0, secondImport.totalImported)
        assertTrue(secondImport.skippedDuplicates >= 8)
        assertEquals(1, target.medicationRepository.getAll().size)
        assertEquals(1, target.doseRecordRepository.getAll().size)
    }

    @Test
    fun doseCsvHandlesCommasQuotesAndDuplicateSkipping() = runBlocking {
        val source = PsyLogDataContainer(JvmDatabaseDriverFactory.inMemory())
        val now = RecordedTime(1_700_000_000_000L, "UTC")
        val medId = EntityId.random()
        source.medicationRepository.insert(
            MedicationInstance(
                id = medId,
                catalogDrugId = null,
                displayName = "Med, \"Quoted\"",
                ingredientSnapshot = null,
                strengthSnapshot = null,
                dosageForm = null,
                createdAt = now,
                status = MedicationStatus.ACTIVE
            )
        )
        source.doseRecordRepository.insert(
            DoseRecord(
                id = EntityId.random(),
                medicationInstanceId = medId,
                planId = null,
                actualDose = Quantity(DecimalAmount("12.5"), "mg"),
                route = AdministrationRoute.SUBLINGUAL,
                takenAt = now,
                recordedAt = now,
                status = DoseRecordStatus.TAKEN,
                notes = "Note with, comma and \"quotes\""
            )
        )

        val csv = DoseCsvExporterImporter(source.medicationRepository, source.doseRecordRepository).exportCsv()

        val target = PsyLogDataContainer(JvmDatabaseDriverFactory.inMemory())
        val targetCsv = DoseCsvExporterImporter(target.medicationRepository, target.doseRecordRepository)
        val first = targetCsv.importCsv(csv)
        assertTrue(first.errors.isEmpty(), "CSV errors: ${first.errors}")
        assertEquals(1, first.importedCount)
        assertEquals(1, first.createdMedicationsCount)
        val loadedDose = target.doseRecordRepository.getAll().first()
        assertEquals("Note with, comma and \"quotes\"", loadedDose.notes)
        assertEquals("12.5", loadedDose.actualDose.value.raw)

        val second = targetCsv.importCsv(csv)
        assertEquals(0, second.importedCount)
        assertEquals(1, second.skippedDuplicates)
    }
}

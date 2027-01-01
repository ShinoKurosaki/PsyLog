package org.shinokurosaki.psylog.integration.backup

import kotlinx.coroutines.runBlocking
import org.shinokurosaki.psylog.core.common.DecimalAmount
import org.shinokurosaki.psylog.core.common.EntityId
import org.shinokurosaki.psylog.core.common.RecordedTime
import org.shinokurosaki.psylog.core.data.PsyLogDataContainer
import org.shinokurosaki.psylog.core.database.JvmDatabaseDriverFactory
import org.shinokurosaki.psylog.core.domain.model.AdministrationRoute
import org.shinokurosaki.psylog.core.domain.model.CatalogDrug
import org.shinokurosaki.psylog.core.domain.model.DoseRecord
import org.shinokurosaki.psylog.core.domain.model.DoseRecordStatus
import org.shinokurosaki.psylog.core.domain.model.MedicationInstance
import org.shinokurosaki.psylog.core.domain.model.MedicationStatus
import org.shinokurosaki.psylog.core.domain.model.PkCompartmentParams
import org.shinokurosaki.psylog.core.domain.model.PkParameterProfile
import org.shinokurosaki.psylog.core.domain.model.PkParameterSource
import org.shinokurosaki.psylog.core.domain.model.Quantity
import org.shinokurosaki.psylog.integration.importexport.PersonalJsonExporterImporter
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BackupAndIntegrityTest {

    private fun backupManager(c: PsyLogDataContainer): LocalBackupManager {
        val transfer = PersonalJsonExporterImporter(
            medicationRepository = c.medicationRepository,
            medicationPlanRepository = c.medicationPlanRepository,
            doseRecordRepository = c.doseRecordRepository,
            pkProfileRepository = c.pkProfileRepository,
            pkObservationRepository = c.pkObservationRepository,
            pkCurveRepository = c.pkCurveRepository,
            effectRecordRepository = c.effectRecordRepository,
            healthRecordRepository = c.healthRecordRepository,
            reportRepository = c.reportRepository
        )
        return LocalBackupManager(transfer, c.drugCatalogRepository, c.pkProfileRepository)
    }

    private fun integrityChecker(c: PsyLogDataContainer) = DataIntegrityChecker(
        drugCatalogRepository = c.drugCatalogRepository,
        medicationRepository = c.medicationRepository,
        medicationPlanRepository = c.medicationPlanRepository,
        doseRecordRepository = c.doseRecordRepository,
        pkObservationRepository = c.pkObservationRepository,
        pkCurveRepository = c.pkCurveRepository,
        effectRecordRepository = c.effectRecordRepository,
        healthRecordRepository = c.healthRecordRepository,
        reportRepository = c.reportRepository
    )

    @Test
    fun sha256MatchesStandardTestVector() {
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            Sha256.hex("abc")
        )
    }

    @Test
    fun backupVerifyRestoreAndTamperRejectionWork() = runBlocking {
        val source = PsyLogDataContainer(JvmDatabaseDriverFactory.inMemory())
        val now = RecordedTime(1_700_000_000_000L, "UTC")

        val drugId = EntityId.random()
        source.drugCatalogRepository.upsert(
            CatalogDrug(
                id = drugId,
                genericName = "Backup Generic",
                displayName = "Backup Drug",
                casNumber = "7777-77-7",
                updatedAt = now
            )
        )
        source.pkProfileRepository.upsertCatalogProfile(
            PkParameterProfile(
                id = EntityId.random(),
                source = PkParameterSource.CATALOG_BUNDLED,
                catalogDrugId = drugId,
                route = AdministrationRoute.ORAL,
                compartment = PkCompartmentParams(v1Liters = 55.0, clLitersPerHour = 5.5),
                updatedAt = now
            )
        )

        val medId = EntityId.random()
        source.medicationRepository.insert(
            MedicationInstance(
                id = medId,
                catalogDrugId = drugId,
                displayName = "My Backup Med",
                ingredientSnapshot = "Backup Generic",
                strengthSnapshot = Quantity(DecimalAmount("20"), "mg"),
                dosageForm = "Tablet",
                createdAt = now,
                status = MedicationStatus.ACTIVE
            )
        )
        source.doseRecordRepository.insert(
            DoseRecord(
                id = EntityId.random(),
                medicationInstanceId = medId,
                planId = null,
                actualDose = Quantity(DecimalAmount("20"), "mg"),
                route = AdministrationRoute.ORAL,
                takenAt = now,
                recordedAt = now,
                status = DoseRecordStatus.TAKEN,
                notes = "Backup test"
            )
        )

        val created = backupManager(source).createBackupSnapshot(includeCatalog = true)
        val target = PsyLogDataContainer(JvmDatabaseDriverFactory.inMemory())
        val targetMgr = backupManager(target)

        // 1. Tampered backup must be rejected before modifying target DB
        val tampered = created.backupJson.replace("My Backup Med", "Tampered Med")
        val tamperedVerify = targetMgr.verifyBackupIntegrity(tampered)
        assertFalse(tamperedVerify.valid)
        val tamperedRestore = targetMgr.restoreBackupSnapshot(tampered)
        assertFalse(tamperedRestore.verified)
        assertEquals(0, target.medicationRepository.getAll().size)

        // 2. Valid backup passes verification and restores both catalog + personal DBs
        val restore = targetMgr.restoreBackupSnapshot(created.backupJson)
        assertTrue(restore.verified)
        assertTrue(restore.errors.isEmpty(), "Restore errors: ${restore.errors}")
        assertEquals(1, restore.catalogImportedCount)
        assertEquals(1, target.drugCatalogRepository.getAll().size)
        assertEquals(1, target.pkProfileRepository.getCatalogProfiles(drugId).size)
        assertEquals(1, target.medicationRepository.getAll().size)
        assertEquals(1, target.doseRecordRepository.getAll().size)

        // 3. Integrity check after deleting catalog drug confirms snapshot survival (INFO, not ERROR)
        target.drugCatalogRepository.delete(drugId)
        val report = integrityChecker(target).runCheck()
        assertFalse(report.hasErrors)
        assertTrue(report.issues.any { it.code == "DETACHED_CATALOG_REF_SNAPSHOT_OK" })
    }
}

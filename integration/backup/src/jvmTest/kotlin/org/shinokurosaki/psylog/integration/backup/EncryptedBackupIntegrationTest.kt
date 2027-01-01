package org.shinokurosaki.psylog.integration.backup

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
import org.shinokurosaki.psylog.core.domain.model.MedicationInstance
import org.shinokurosaki.psylog.core.domain.model.MedicationStatus
import org.shinokurosaki.psylog.core.domain.model.ObservedEffectCategory
import org.shinokurosaki.psylog.core.domain.model.Quantity
import org.shinokurosaki.psylog.core.security.FieldEncryptor
import org.shinokurosaki.psylog.core.security.InMemoryMasterKeyStore
import org.shinokurosaki.psylog.integration.importexport.PersonalJsonExporterImporter
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class EncryptedBackupIntegrationTest {

    @Test
    fun encryptedLocalFieldsAndPassphraseProtectedBackupRestoreCleanly(): Unit = runBlocking {
        val encryptorA = FieldEncryptor(InMemoryMasterKeyStore())
        val source = PsyLogDataContainer(JvmDatabaseDriverFactory.inMemory(), fieldEncryptor = encryptorA)
        val now = RecordedTime.now()

        val medId = EntityId.random()
        source.medicationRepository.insert(
            MedicationInstance(
                id = medId,
                catalogDrugId = null,
                displayName = "Test Compound",
                ingredientSnapshot = null,
                strengthSnapshot = null,
                dosageForm = null,
                createdAt = now,
                status = MedicationStatus.ACTIVE,
            )
        )
        source.doseRecordRepository.insert(
            DoseRecord(
                id = EntityId.random(),
                medicationInstanceId = medId,
                planId = null,
                actualDose = Quantity(DecimalAmount("10"), "mg"),
                route = AdministrationRoute.ORAL,
                takenAt = now,
                recordedAt = now,
                status = DoseRecordStatus.TAKEN,
                notes = "餐后服用隐私备注",
            )
        )
        source.effectRecordRepository.insert(
            EffectRecord(
                id = EntityId.random(),
                medicationInstanceId = medId,
                observedAt = now,
                category = ObservedEffectCategory.SUBJECTIVE,
                description = "专注度提升且无明显不适",
                severity = 6,
            )
        )

        // Verify raw SQLite storage actually holds enc:v1: ciphertext rather than plaintext
        val rawDoseRow = source.databases.personal.personalQueries.selectAllDoseRecords().executeAsOne()
        assertTrue(rawDoseRow.notes?.startsWith(FieldEncryptor.PREFIX) == true)
        assertFalse(rawDoseRow.notes?.contains("隐私备注") == true)

        // Domain read transparently decrypts
        assertEquals("餐后服用隐私备注", source.doseRecordRepository.getAll().single().notes)

        // Create AES-256-GCM encrypted backup
        val backupMgrA = LocalBackupManager(
            personalTransfer = PersonalJsonExporterImporter(
                source.medicationRepository,
                source.medicationPlanRepository,
                source.doseRecordRepository,
                source.pkProfileRepository,
                source.pkObservationRepository,
                source.pkCurveRepository,
                source.effectRecordRepository,
                source.healthRecordRepository,
                source.reportRepository,
            ),
            drugCatalogRepository = source.drugCatalogRepository,
            pkProfileRepository = source.pkProfileRepository,
        )
        val created = backupMgrA.createBackupSnapshot(includeCatalog = false, passphrase = "MySecretBackupKey#9")
        assertTrue(created.encrypted)
        assertFalse(created.backupJson.contains("隐私备注"))

        // Restore into a brand-new device with a completely different master key
        val encryptorB = FieldEncryptor(InMemoryMasterKeyStore())
        val target = PsyLogDataContainer(JvmDatabaseDriverFactory.inMemory(), fieldEncryptor = encryptorB)
        val backupMgrB = LocalBackupManager(
            personalTransfer = PersonalJsonExporterImporter(
                target.medicationRepository,
                target.medicationPlanRepository,
                target.doseRecordRepository,
                target.pkProfileRepository,
                target.pkObservationRepository,
                target.pkCurveRepository,
                target.effectRecordRepository,
                target.healthRecordRepository,
                target.reportRepository,
            ),
            drugCatalogRepository = target.drugCatalogRepository,
            pkProfileRepository = target.pkProfileRepository,
        )

        // Missing passphrase should ask for passphrase
        val noPass = backupMgrB.verifyBackupIntegrity(created.backupJson, passphrase = null)
        assertFalse(noPass.valid)
        assertTrue(noPass.requiresPassphrase)

        // Wrong passphrase must fail
        val badPass = backupMgrB.verifyBackupIntegrity(created.backupJson, passphrase = "wrong")
        assertFalse(badPass.valid)

        // Correct passphrase decrypts, verifies SHA-256, and restores cleanly
        val restored = backupMgrB.restoreBackupSnapshot(created.backupJson, passphrase = "MySecretBackupKey#9")
        assertTrue(restored.verified)
        assertTrue(restored.errors.isEmpty(), "Unexpected restore errors: ${restored.errors}")
        assertEquals("餐后服用隐私备注", target.doseRecordRepository.getAll().single().notes)
        assertEquals("专注度提升且无明显不适", target.effectRecordRepository.getAll().single().description)
    }
}

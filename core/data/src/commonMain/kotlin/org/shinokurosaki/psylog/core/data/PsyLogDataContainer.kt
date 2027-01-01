package org.shinokurosaki.psylog.core.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.shinokurosaki.psylog.core.database.DatabaseDriverFactory
import org.shinokurosaki.psylog.core.database.PsyLogDatabases
import org.shinokurosaki.psylog.core.database.createPsyLogDatabases
import org.shinokurosaki.psylog.core.domain.repository.AttachmentRepository
import org.shinokurosaki.psylog.core.domain.repository.AuditRepository
import org.shinokurosaki.psylog.core.domain.repository.DoseRecordRepository
import org.shinokurosaki.psylog.core.domain.repository.DrugCatalogRepository
import org.shinokurosaki.psylog.core.domain.repository.EffectRecordRepository
import org.shinokurosaki.psylog.core.domain.repository.HealthRecordRepository
import org.shinokurosaki.psylog.core.domain.repository.MedicationPlanRepository
import org.shinokurosaki.psylog.core.domain.repository.MedicationRepository
import org.shinokurosaki.psylog.core.domain.repository.PkCurveRepository
import org.shinokurosaki.psylog.core.domain.repository.PkObservationRepository
import org.shinokurosaki.psylog.core.domain.repository.PkProfileRepository
import org.shinokurosaki.psylog.core.domain.repository.ReportRepository
import org.shinokurosaki.psylog.core.security.FieldEncryptor

class PsyLogDataContainer(
    driverFactory: DatabaseDriverFactory,
    val fieldEncryptor: FieldEncryptor? = null,
) {
    val databases: PsyLogDatabases = createPsyLogDatabases(driverFactory)

    val drugCatalogRepository: DrugCatalogRepository =
        SqlDelightDrugCatalogRepository(databases.catalog)

    val medicationRepository: MedicationRepository =
        SqlDelightMedicationRepository(databases.personal)

    val medicationPlanRepository: MedicationPlanRepository =
        SqlDelightMedicationPlanRepository(databases.personal)

    val doseRecordRepository: DoseRecordRepository =
        SqlDelightDoseRecordRepository(databases.personal, encryptor = fieldEncryptor)

    val pkProfileRepository: PkProfileRepository =
        SqlDelightPkProfileRepository(databases.personal, databases.catalog)

    val pkObservationRepository: PkObservationRepository =
        SqlDelightPkObservationRepository(databases.personal, encryptor = fieldEncryptor)

    val pkCurveRepository: PkCurveRepository =
        SqlDelightPkCurveRepository(databases.personal)

    val effectRecordRepository: EffectRecordRepository =
        SqlDelightEffectRecordRepository(databases.personal, encryptor = fieldEncryptor)

    val healthRecordRepository: HealthRecordRepository =
        SqlDelightHealthRecordRepository(databases.personal, encryptor = fieldEncryptor)

    val reportRepository: ReportRepository =
        SqlDelightReportRepository(databases.personal, encryptor = fieldEncryptor)

    val attachmentRepository: AttachmentRepository =
        SqlDelightAttachmentRepository(databases.personal)

    val auditRepository: AuditRepository =
        SqlDelightAuditRepository(databases.personal, encryptor = fieldEncryptor)

    /**
     * Permanently clears all personal records stored in `personal.sqlite` in FK-safe order.
     */
    suspend fun clearPersonalData() = withContext(Dispatchers.IO) {
        val q = databases.personal.personalQueries
        databases.personal.transaction {
            q.deleteAllReportExports()
            q.deleteAllReportDataReferences()
            q.deleteAllReportRevisions()
            q.deleteAllReports()
            q.deleteAllAttachments()
            q.deleteAllPkObservations()
            q.deleteAllEffectRecords()
            q.deleteAllHealthRecords()
            q.deleteAllPkCurves()
            q.deleteAllUserPkProfiles()
            q.deleteAllDoseRecords()
            q.deleteAllPlanRevisions()
            q.deleteAllPlans()
            q.deleteAllMedications()
            q.deleteAllAuditEvents()
        }
    }

    /**
     * Permanently clears all drug catalog entries and bundled PK profiles in `drug_catalog.sqlite`.
     */
    suspend fun clearCatalogData() = withContext(Dispatchers.IO) {
        val q = databases.catalog.drugCatalogQueries
        databases.catalog.transaction {
            q.deleteAllDrugPkProfiles()
            q.deleteAllDrugEvidence()
            q.deleteAllEvidenceSources()
            q.deleteAllDrugEffects()
            q.deleteAllDrugTargets()
            q.deleteAllDrugActivityClasses()
            q.deleteAllDrugAliases()
            q.deleteAllDrugIngredients()
            q.deleteAllIngredients()
            q.deleteAllDrugs()
            q.deleteAllImportBatches()
        }
    }

    suspend fun clearAllData(includeCatalog: Boolean) {
        clearPersonalData()
        if (includeCatalog) {
            clearCatalogData()
        }
    }
}

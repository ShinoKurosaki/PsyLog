package org.shinokurosaki.psylog.core.data

import kotlinx.coroutines.runBlocking
import org.shinokurosaki.psylog.core.common.DecimalAmount
import org.shinokurosaki.psylog.core.common.EntityId
import org.shinokurosaki.psylog.core.common.RecordedTime
import org.shinokurosaki.psylog.core.database.JvmDatabaseDriverFactory
import org.shinokurosaki.psylog.core.domain.model.AdministrationRoute
import org.shinokurosaki.psylog.core.domain.model.AliasType
import org.shinokurosaki.psylog.core.domain.model.Attachment
import org.shinokurosaki.psylog.core.domain.model.CatalogDrug
import org.shinokurosaki.psylog.core.domain.model.CatalogEvidenceRef
import org.shinokurosaki.psylog.core.domain.model.DoseRecord
import org.shinokurosaki.psylog.core.domain.model.DoseRecordStatus
import org.shinokurosaki.psylog.core.domain.model.DrugAlias
import org.shinokurosaki.psylog.core.domain.model.DrugEffectEntry
import org.shinokurosaki.psylog.core.domain.model.DrugTarget
import org.shinokurosaki.psylog.core.domain.model.EffectCategory
import org.shinokurosaki.psylog.core.domain.model.EffectRecord
import org.shinokurosaki.psylog.core.domain.model.EffectsProfile
import org.shinokurosaki.psylog.core.domain.model.EvidenceSection
import org.shinokurosaki.psylog.core.domain.model.HealthRecord
import org.shinokurosaki.psylog.core.domain.model.HealthRecordType
import org.shinokurosaki.psylog.core.domain.model.MedicationInstance
import org.shinokurosaki.psylog.core.domain.model.MedicationStatus
import org.shinokurosaki.psylog.core.domain.model.ObservedEffectCategory
import org.shinokurosaki.psylog.core.domain.model.PharmacologyProfile
import org.shinokurosaki.psylog.core.domain.model.PkCompartmentParams
import org.shinokurosaki.psylog.core.domain.model.PkConfidenceTier
import org.shinokurosaki.psylog.core.domain.model.PkCurveSnapshot
import org.shinokurosaki.psylog.core.domain.model.PkNcaParams
import org.shinokurosaki.psylog.core.domain.model.PkObservation
import org.shinokurosaki.psylog.core.domain.model.PkParameterProfile
import org.shinokurosaki.psylog.core.domain.model.PkParameterSource
import org.shinokurosaki.psylog.core.domain.model.PlanStatus
import org.shinokurosaki.psylog.core.domain.model.Quantity
import org.shinokurosaki.psylog.core.domain.model.Report
import org.shinokurosaki.psylog.core.domain.model.ReportDataReference
import org.shinokurosaki.psylog.core.domain.model.ReportExportFormat
import org.shinokurosaki.psylog.core.domain.model.ReportReferenceType
import org.shinokurosaki.psylog.core.domain.model.ReportVisibility
import org.shinokurosaki.psylog.core.domain.model.ToxicologyProfile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DualDatabaseRepositoryTest {

    @Test
    fun medicationSnapshotSurvivesCatalogDeletion() = runBlocking {
        val container = PsyLogDataContainer(JvmDatabaseDriverFactory.inMemory())
        val now = RecordedTime(1_700_000_000_000L, "UTC")

        val catalogDrug = CatalogDrug(
            id = EntityId.random(),
            genericName = "Generic Example",
            displayName = "Display Example",
            dosageForm = "Tablet",
            updatedAt = now
        )
        container.drugCatalogRepository.upsert(catalogDrug)

        val medication = MedicationInstance(
            id = EntityId.random(),
            catalogDrugId = catalogDrug.id,
            displayName = catalogDrug.displayName,
            ingredientSnapshot = catalogDrug.genericName,
            strengthSnapshot = Quantity(DecimalAmount("10"), "mg"),
            dosageForm = catalogDrug.dosageForm,
            createdAt = now,
            status = MedicationStatus.ACTIVE
        )
        container.medicationRepository.insert(medication)

        container.drugCatalogRepository.delete(catalogDrug.id)

        assertNull(container.drugCatalogRepository.getById(catalogDrug.id))
        val storedMedication = container.medicationRepository.getById(medication.id)
        assertNotNull(storedMedication)
        assertEquals(catalogDrug.id, storedMedication.catalogDrugId)
        assertEquals("Generic Example", storedMedication.ingredientSnapshot)
        assertEquals("10", storedMedication.strengthSnapshot?.value?.raw)
        assertEquals("mg", storedMedication.strengthSnapshot?.unit)
    }

    @Test
    fun fullCatalogDrugRoundTripAndSearchWork() = runBlocking {
        val container = PsyLogDataContainer(JvmDatabaseDriverFactory.inMemory())
        val now = RecordedTime(1_700_000_000_000L, "UTC")
        val drugId = EntityId.random()
        val evidenceId = EntityId.random()

        val drug = CatalogDrug(
            id = drugId,
            genericName = "Placeholder Compound A",
            displayName = "Compound A",
            systematicName = "1-placeholder-2-example-amine",
            casNumber = "0000-00-1",
            dosageForm = "Capsule",
            aliases = listOf(
                DrugAlias(alias = "AliasAlpha", type = AliasType.COMMON, language = "en"),
                DrugAlias(alias = "示例别名", type = AliasType.LOCALIZED, language = "zh")
            ),
            activityClasses = listOf("Class-X", "Class-Y"),
            pharmacology = PharmacologyProfile(
                markdown = "## Mechanism\nPlaceholder pharmacology notes.",
                targets = listOf(
                    DrugTarget(name = "Target-1", type = "Receptor", action = "Agonist", affinity = "Ki 10 nM")
                )
            ),
            toxicology = ToxicologyProfile(
                markdown = "## Safety\nPlaceholder toxicology notes."
            ),
            effects = EffectsProfile(
                markdown = "## Observed\nPlaceholder effects notes.",
                entries = listOf(
                    DrugEffectEntry(EffectCategory.THERAPEUTIC, "Effect-1", "Placeholder description")
                )
            ),
            evidenceSources = listOf(
                CatalogEvidenceRef(
                    id = evidenceId,
                    section = EvidenceSection.PHARMACOLOGY,
                    citation = "Example Reference 2026",
                    url = "https://example.org/ref",
                    license = "CC BY 4.0"
                )
            ),
            updatedAt = now
        )

        container.drugCatalogRepository.upsert(drug)

        val loaded = container.drugCatalogRepository.getById(drugId)
        assertNotNull(loaded)
        assertEquals("1-placeholder-2-example-amine", loaded.systematicName)
        assertEquals("0000-00-1", loaded.casNumber)
        assertEquals(2, loaded.aliases.size)
        assertEquals(listOf("Class-X", "Class-Y"), loaded.activityClasses)
        assertEquals("## Mechanism\nPlaceholder pharmacology notes.", loaded.pharmacology.markdown)
        assertEquals(1, loaded.pharmacology.targets.size)
        assertEquals("## Safety\nPlaceholder toxicology notes.", loaded.toxicology.markdown)
        assertEquals("## Observed\nPlaceholder effects notes.", loaded.effects.markdown)
        assertEquals(1, loaded.effects.entries.size)
        assertEquals(1, loaded.evidenceSources.size)

        assertEquals(1, container.drugCatalogRepository.search("AliasAlpha").size)
        assertEquals(1, container.drugCatalogRepository.search("0000-00-1").size)
        assertEquals(1, container.drugCatalogRepository.search("Class-Y").size)
        assertEquals(0, container.drugCatalogRepository.search("nonexistent-term").size)
    }

    @Test
    fun upsertBatchDeduplicatesByCasAndPersistsBatchRecord() = runBlocking {
        val container = PsyLogDataContainer(JvmDatabaseDriverFactory.inMemory())
        val now = RecordedTime(1_700_000_000_000L, "UTC")

        val initial = CatalogDrug(
            id = EntityId.random(),
            genericName = "Compound Initial",
            displayName = "Compound Initial",
            casNumber = "9999-99-9",
            activityClasses = listOf("Class-A"),
            updatedAt = now
        )
        val batch1 = container.drugCatalogRepository.upsertBatch(
            drugs = listOf(initial),
            sourceName = "TestPack",
            sourceVersion = "1.0"
        )
        assertEquals(1, batch1.itemCount)

        val updatedSameCas = CatalogDrug(
            id = EntityId.random(),
            genericName = "Compound Updated",
            displayName = "Compound Updated",
            casNumber = "9999-99-9",
            activityClasses = listOf("Class-B"),
            updatedAt = now
        )
        val batch2 = container.drugCatalogRepository.upsertBatch(
            drugs = listOf(updatedSameCas),
            sourceName = "TestPack",
            sourceVersion = "1.1"
        )
        assertEquals(1, batch2.itemCount)

        val allDrugs = container.drugCatalogRepository.getAll()
        assertEquals(1, allDrugs.size)
        assertEquals(initial.id, allDrugs.first().id)
        assertEquals("Compound Updated", allDrugs.first().displayName)
        assertEquals(listOf("Class-B"), allDrugs.first().activityClasses)

        val batches = container.drugCatalogRepository.getImportBatches()
        assertEquals(2, batches.size)
    }

    @Test
    fun doseRecordCorrectionMarksOriginalAndRecordsAuditEvent() = runBlocking {
        val container = PsyLogDataContainer(JvmDatabaseDriverFactory.inMemory())
        val doseRepo = container.doseRecordRepository as SqlDelightDoseRecordRepository
        val now = RecordedTime(1_700_000_000_000L, "UTC")

        val medicationId = EntityId.random()
        container.medicationRepository.insert(
            MedicationInstance(
                id = medicationId,
                catalogDrugId = null,
                displayName = "Test Med",
                ingredientSnapshot = null,
                strengthSnapshot = null,
                dosageForm = null,
                createdAt = now,
                status = MedicationStatus.ACTIVE
            )
        )

        val original = DoseRecord(
            id = EntityId.random(),
            medicationInstanceId = medicationId,
            planId = null,
            actualDose = Quantity(DecimalAmount("5"), "mg"),
            route = AdministrationRoute.ORAL,
            takenAt = now,
            recordedAt = now,
            status = DoseRecordStatus.TAKEN,
            notes = "Initial"
        )
        doseRepo.insert(original)

        val replacement = original.copy(
            id = EntityId.random(),
            actualDose = Quantity(DecimalAmount("10"), "mg"),
            notes = "Corrected dose"
        )
        doseRepo.correct(original.id, replacement)

        val records = doseRepo.getByMedication(medicationId)
        assertEquals(2, records.size)
        val updatedOriginal = records.first { it.id == original.id }
        val newRecord = records.first { it.id == replacement.id }
        assertEquals(DoseRecordStatus.CORRECTED, updatedOriginal.status)
        assertEquals("10", newRecord.actualDose.value.raw)

        val audits = doseRepo.getAuditEventsForDoseRecord(original.id)
        assertEquals(1, audits.size)
        assertEquals("CORRECTED", audits.first().action)
    }

    @Test
    fun reportDraftPersistsIncrementingRevisions() = runBlocking {
        val container = PsyLogDataContainer(JvmDatabaseDriverFactory.inMemory())
        val now = RecordedTime(1_700_000_000_000L, "UTC")
        val report = Report(
            id = EntityId.random(),
            title = "Observation Draft",
            visibility = ReportVisibility.PRIVATE,
            createdAt = now,
            updatedAt = now
        )

        val rev1 = container.reportRepository.saveDraft(report, "# Draft v1", null)
        val rev2 = container.reportRepository.saveDraft(report, "# Draft v2", "{\"refs\":[]}")

        assertEquals(1, rev1.revisionNumber)
        assertEquals(2, rev2.revisionNumber)
        val storedRevisions = container.reportRepository.getRevisions(report.id)
        assertEquals(2, storedRevisions.size)
        assertEquals("# Draft v2", storedRevisions.first().markdownContent)
    }

    @Test
    fun medicationPlanCreatesImmutableRevisionsAndAuditTrail() = runBlocking {
        val container = PsyLogDataContainer(JvmDatabaseDriverFactory.inMemory())
        val now = RecordedTime(1_700_000_000_000L, "UTC")

        val medicationId = EntityId.random()
        container.medicationRepository.insert(
            MedicationInstance(
                id = medicationId,
                catalogDrugId = null,
                displayName = "Plan Test Med",
                ingredientSnapshot = null,
                strengthSnapshot = null,
                dosageForm = null,
                createdAt = now,
                status = MedicationStatus.ACTIVE
            )
        )

        val plan = container.medicationPlanRepository.createPlan(
            medicationInstanceId = medicationId,
            plannedDose = Quantity(DecimalAmount("10"), "mg"),
            route = AdministrationRoute.ORAL,
            scheduleSummary = "Once daily",
            notes = "Initial plan",
            startAt = now
        )
        assertEquals(PlanStatus.ACTIVE, plan.status)
        assertEquals(1, plan.currentRevision?.revisionNumber)

        val rev2 = container.medicationPlanRepository.revisePlan(
            planId = plan.id,
            status = PlanStatus.ACTIVE,
            plannedDose = Quantity(DecimalAmount("15"), "mg"),
            route = AdministrationRoute.ORAL,
            scheduleSummary = "Once daily morning",
            notes = "Adjusted dose"
        )
        assertEquals(2, rev2.revisionNumber)

        val rev3 = container.medicationPlanRepository.revisePlan(
            planId = plan.id,
            status = PlanStatus.PAUSED,
            plannedDose = Quantity(DecimalAmount("15"), "mg"),
            route = AdministrationRoute.SUBLINGUAL,
            scheduleSummary = "Paused temporarily",
            notes = "Pause note"
        )
        assertEquals(3, rev3.revisionNumber)

        val revisions = container.medicationPlanRepository.getRevisions(plan.id)
        assertEquals(listOf(3, 2, 1), revisions.map { it.revisionNumber })
        assertEquals("10", revisions.last().plannedDose.value.raw)

        val loaded = container.medicationPlanRepository.getById(plan.id)
        assertNotNull(loaded)
        assertEquals(PlanStatus.PAUSED, loaded.status)
        assertEquals(3, loaded.currentRevision?.revisionNumber)
        assertEquals(AdministrationRoute.SUBLINGUAL, loaded.currentRevision?.route)

        val audits = container.auditRepository.getByEntity(
            SqlDelightMedicationPlanRepository.ENTITY_TYPE_PLAN,
            plan.id
        )
        assertEquals(3, audits.size)
        val actions = audits.map { it.action }
        assertTrue(actions.contains("CREATED"))
        assertEquals(2, actions.count { it == "REVISED" })
    }

    @Test
    fun doseRecordCanLinkPlanAndExposeAuditTrailViaAuditRepository() = runBlocking {
        val container = PsyLogDataContainer(JvmDatabaseDriverFactory.inMemory())
        val now = RecordedTime(1_700_000_000_000L, "UTC")

        val medicationId = EntityId.random()
        container.medicationRepository.insert(
            MedicationInstance(
                id = medicationId,
                catalogDrugId = null,
                displayName = "Linked Dose Med",
                ingredientSnapshot = null,
                strengthSnapshot = null,
                dosageForm = null,
                createdAt = now,
                status = MedicationStatus.ACTIVE
            )
        )

        val plan = container.medicationPlanRepository.createPlan(
            medicationInstanceId = medicationId,
            plannedDose = Quantity(DecimalAmount("5"), "mg"),
            route = AdministrationRoute.ORAL,
            scheduleSummary = "As scheduled",
            startAt = now
        )

        val plannedRecord = DoseRecord(
            id = EntityId.random(),
            medicationInstanceId = medicationId,
            planId = plan.id,
            actualDose = Quantity(DecimalAmount("5"), "mg"),
            route = AdministrationRoute.ORAL,
            takenAt = now,
            recordedAt = now,
            status = DoseRecordStatus.TAKEN,
            notes = "Follows plan"
        )
        val adHocRecord = DoseRecord(
            id = EntityId.random(),
            medicationInstanceId = medicationId,
            planId = null,
            actualDose = Quantity(DecimalAmount("2.5"), "mg"),
            route = AdministrationRoute.SUBLINGUAL,
            takenAt = now,
            recordedAt = now,
            status = DoseRecordStatus.TAKEN,
            notes = "Ad-hoc"
        )
        container.doseRecordRepository.insert(plannedRecord)
        container.doseRecordRepository.insert(adHocRecord)

        val corrected = plannedRecord.copy(
            id = EntityId.random(),
            actualDose = Quantity(DecimalAmount("7.5"), "mg"),
            notes = "Corrected planned dose"
        )
        container.doseRecordRepository.correct(plannedRecord.id, corrected)

        val allRecords = container.doseRecordRepository.getByMedication(medicationId)
        assertEquals(3, allRecords.size)
        assertEquals(plan.id, allRecords.first { it.id == plannedRecord.id }.planId)
        assertNull(allRecords.first { it.id == adHocRecord.id }.planId)

        val recentAudits = container.auditRepository.getRecent(limit = 10)
        assertTrue(recentAudits.any { it.entityType == "MEDICATION_PLAN" && it.entityId == plan.id })
        assertTrue(recentAudits.any { it.entityType == "DOSE_RECORD" && it.entityId == plannedRecord.id && it.action == "CORRECTED" })
    }

    @Test
    fun reportReferencesExportsAndAttachmentsPersistProperly() = runBlocking {
        val container = PsyLogDataContainer(JvmDatabaseDriverFactory.inMemory())
        val now = RecordedTime(1_700_000_000_000L, "UTC")
        val report = Report(
            id = EntityId.random(),
            title = "M2 Persistence Test",
            visibility = ReportVisibility.PRIVATE,
            createdAt = now,
            updatedAt = now
        )
        val dummyRefId = EntityId.random()
        val ref = ReportDataReference(
            id = EntityId.random(),
            revisionId = EntityId("placeholder"),
            entityType = ReportReferenceType.DOSE_RECORD,
            entityId = dummyRefId,
            resolvedSnapshot = "{\"summary\":\"test\"}"
        )

        val rev = container.reportRepository.saveDraft(
            report = report,
            markdownContent = "{{dose-record:${dummyRefId.value}}}",
            snapshotManifest = "{\"references\":[]}",
            references = listOf(ref)
        )
        val loadedRefs = container.reportRepository.getReferences(rev.id)
        assertEquals(1, loadedRefs.size)
        assertEquals(rev.id, loadedRefs.first().revisionId)
        assertEquals(ReportReferenceType.DOSE_RECORD, loadedRefs.first().entityType)
        assertEquals(dummyRefId, loadedRefs.first().entityId)

        val exportRecord = container.reportRepository.recordExport(report.id, rev.id, ReportExportFormat.JSON)
        assertEquals(ReportExportFormat.JSON, exportRecord.format)
        val exports = container.reportRepository.getExports(report.id)
        assertEquals(1, exports.size)

        val attachment = Attachment(
            id = EntityId.random(),
            ownerType = "REPORT",
            ownerId = report.id,
            fileName = "lab.pdf",
            mimeType = "application/pdf",
            storagePath = "attachments/reports/lab.pdf",
            byteSize = 1024L,
            sha256 = "abc123",
            createdAt = now
        )
        container.attachmentRepository.insert(attachment)
        assertEquals(1, container.attachmentRepository.getByOwner("REPORT", report.id).size)
        container.attachmentRepository.softDelete(attachment.id)
        assertEquals(0, container.attachmentRepository.getByOwner("REPORT", report.id).size)
    }

    @Test
    fun userPkProfileOverridesCatalogBundledAndSurvivesCatalogDeletion() = runBlocking {
        val container = PsyLogDataContainer(JvmDatabaseDriverFactory.inMemory())
        val now = RecordedTime(1_700_000_000_000L, "UTC")

        val drugId = EntityId.random()
        container.drugCatalogRepository.upsert(
            CatalogDrug(
                id = drugId,
                genericName = "Compound PK",
                displayName = "Compound PK",
                updatedAt = now
            )
        )
        container.pkProfileRepository.upsertCatalogProfile(
            PkParameterProfile(
                id = EntityId.random(),
                source = PkParameterSource.CATALOG_BUNDLED,
                catalogDrugId = drugId,
                route = AdministrationRoute.ORAL,
                compartment = PkCompartmentParams(v1Liters = 50.0, clLitersPerHour = 5.0),
                nca = PkNcaParams(halfLifeHours = 7.0, tmaxHours = 2.0),
                updatedAt = now
            )
        )

        val medId = EntityId.random()
        container.medicationRepository.insert(
            MedicationInstance(
                id = medId,
                catalogDrugId = drugId,
                displayName = "My Compound PK",
                ingredientSnapshot = "Compound PK",
                strengthSnapshot = null,
                dosageForm = "Tablet",
                createdAt = now,
                status = MedicationStatus.ACTIVE
            )
        )

        val effectiveBeforeOverride = container.pkProfileRepository.resolveEffectiveProfile(
            medicationInstanceId = medId,
            catalogDrugId = drugId,
            route = AdministrationRoute.ORAL
        )
        assertNotNull(effectiveBeforeOverride)
        assertEquals(PkParameterSource.CATALOG_BUNDLED, effectiveBeforeOverride.source)
        assertEquals(50.0, effectiveBeforeOverride.compartment.v1Liters)

        container.pkProfileRepository.upsertUserProfile(
            PkParameterProfile(
                id = EntityId.random(),
                source = PkParameterSource.USER_CUSTOM,
                medicationInstanceId = medId,
                route = AdministrationRoute.ORAL,
                compartment = PkCompartmentParams(v1Liters = 62.0, clLitersPerHour = 6.5),
                nca = PkNcaParams(halfLifeHours = 6.5, tmaxHours = 1.5),
                updatedAt = now
            )
        )

        val effectiveAfterOverride = container.pkProfileRepository.resolveEffectiveProfile(
            medicationInstanceId = medId,
            catalogDrugId = drugId,
            route = AdministrationRoute.ORAL
        )
        assertNotNull(effectiveAfterOverride)
        assertEquals(PkParameterSource.USER_CUSTOM, effectiveAfterOverride.source)
        assertEquals(62.0, effectiveAfterOverride.compartment.v1Liters)

        container.drugCatalogRepository.delete(drugId)
        val afterCatalogDelete = container.pkProfileRepository.resolveEffectiveProfile(
            medicationInstanceId = medId,
            catalogDrugId = drugId,
            route = AdministrationRoute.ORAL
        )
        assertNotNull(afterCatalogDelete)
        assertEquals(PkParameterSource.USER_CUSTOM, afterCatalogDelete.source)

        val obs = PkObservation(
            id = EntityId.random(),
            medicationInstanceId = medId,
            concentration = Quantity(DecimalAmount("125.5"), "ng/mL"),
            sampledAt = now,
            notes = "Lab trough"
        )
        container.pkObservationRepository.insert(obs)
        val observations = container.pkObservationRepository.getByMedication(medId)
        assertEquals(1, observations.size)
        assertEquals("125.5", observations.first().concentration.value.raw)
    }

    @Test
    fun effectHealthAndPkCurveSnapshotsPersistAndSoftDelete() = runBlocking {
        val container = PsyLogDataContainer(JvmDatabaseDriverFactory.inMemory())
        val now = RecordedTime(1_700_000_000_000L, "UTC")

        val medId = EntityId.random()
        container.medicationRepository.insert(
            MedicationInstance(
                id = medId,
                catalogDrugId = null,
                displayName = "Timeline Med",
                ingredientSnapshot = null,
                strengthSnapshot = null,
                dosageForm = null,
                createdAt = now,
                status = MedicationStatus.ACTIVE
            )
        )

        val effect = EffectRecord(
            id = EntityId.random(),
            medicationInstanceId = medId,
            observedAt = now,
            durationMinutes = 90,
            category = ObservedEffectCategory.SUBJECTIVE,
            description = "Mild drowsiness",
            severity = 3
        )
        container.effectRecordRepository.insert(effect)
        assertEquals(1, container.effectRecordRepository.getByMedication(medId).size)
        assertEquals("Mild drowsiness", container.effectRecordRepository.getById(effect.id)?.description)

        val health = HealthRecord(
            id = EntityId.random(),
            recordType = HealthRecordType.VITAL,
            name = "Heart Rate",
            value = "72",
            unit = "bpm",
            measuredAt = now,
            notes = "Resting"
        )
        container.healthRecordRepository.insert(health)
        assertEquals(1, container.healthRecordRepository.getAll().size)

        val curve = PkCurveSnapshot(
            id = EntityId.random(),
            medicationInstanceId = medId,
            tier = PkConfidenceTier.MAP_BAYESIAN_CALIBRATED,
            confidenceBadge = "化验校准 (MAP 贝叶斯)",
            concentrationUnit = "ng/mL",
            cmax = 180.0,
            tmaxHours = 2.0,
            ctrough = 45.0,
            aucWindow = 2100.0,
            cssAvg = 87.5,
            accumulationRatio = 1.4,
            generatedAt = now
        )
        container.pkCurveRepository.insert(curve)
        assertEquals(1, container.pkCurveRepository.getByMedication(medId).size)
        assertEquals(180.0, container.pkCurveRepository.getById(curve.id)?.cmax)

        container.effectRecordRepository.delete(effect.id)
        container.healthRecordRepository.delete(health.id)
        container.pkCurveRepository.delete(curve.id)
        assertEquals(0, container.effectRecordRepository.getAll().size)
        assertEquals(0, container.healthRecordRepository.getAll().size)
        assertEquals(0, container.pkCurveRepository.getAll().size)
    }
}

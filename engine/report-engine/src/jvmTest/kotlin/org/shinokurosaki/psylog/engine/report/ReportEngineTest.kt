package org.shinokurosaki.psylog.engine.report

import kotlinx.coroutines.runBlocking
import org.shinokurosaki.psylog.core.common.DecimalAmount
import org.shinokurosaki.psylog.core.common.EntityId
import org.shinokurosaki.psylog.core.common.RecordedTime
import org.shinokurosaki.psylog.core.data.PsyLogDataContainer
import org.shinokurosaki.psylog.core.database.JvmDatabaseDriverFactory
import org.shinokurosaki.psylog.core.domain.model.AdministrationRoute
import org.shinokurosaki.psylog.core.domain.model.Attachment
import org.shinokurosaki.psylog.core.domain.model.DoseRecord
import org.shinokurosaki.psylog.core.domain.model.DoseRecordStatus
import org.shinokurosaki.psylog.core.domain.model.EffectRecord
import org.shinokurosaki.psylog.core.domain.model.HealthRecord
import org.shinokurosaki.psylog.core.domain.model.HealthRecordType
import org.shinokurosaki.psylog.core.domain.model.MedicationInstance
import org.shinokurosaki.psylog.core.domain.model.MedicationStatus
import org.shinokurosaki.psylog.core.domain.model.ObservedEffectCategory
import org.shinokurosaki.psylog.core.domain.model.PkConfidenceTier
import org.shinokurosaki.psylog.core.domain.model.PkCurveSnapshot
import org.shinokurosaki.psylog.core.domain.model.Quantity
import org.shinokurosaki.psylog.core.domain.model.Report
import org.shinokurosaki.psylog.core.domain.model.ReportExportFormat
import org.shinokurosaki.psylog.core.domain.model.ReportReferenceType
import org.shinokurosaki.psylog.core.domain.model.ReportVisibility
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class ReportEngineTest {

    @Test
    fun parserExtractsReferencesAndPreservesBlockOrder() {
        val medId = EntityId("med-123")
        val doseId = EntityId("dose-456")
        val markdown = """
            # Header
            {{medication:${medId.value}}}
            Middle text
            {{unknown-type:abc}}
            {{dose-record:${doseId.value}}}
            Footer
        """.trimIndent()

        val refs = ReportReferenceParser.extractReferences(markdown)
        assertEquals(2, refs.size)
        assertEquals(ReportReferenceType.MEDICATION, refs[0].type)
        assertEquals(medId, refs[0].entityId)
        assertEquals(ReportReferenceType.DOSE_RECORD, refs[1].type)
        assertEquals(doseId, refs[1].entityId)

        val blocks = ReportReferenceParser.parseBlocks(markdown)
        assertEquals(5, blocks.size)
        assertTrue(blocks[0] is ReportBlock.MarkdownTextBlock)
        assertTrue(blocks[1] is ReportBlock.DataReferenceBlock)
        assertTrue(blocks[2] is ReportBlock.MarkdownTextBlock)
        assertTrue(blocks[3] is ReportBlock.DataReferenceBlock)
        assertTrue(blocks[4] is ReportBlock.MarkdownTextBlock)
    }

    @Test
    fun endToEndSnapshotPersistencePrivacyAndExport() = runBlocking {
        val container = PsyLogDataContainer(JvmDatabaseDriverFactory.inMemory())
        val builder = ReportSnapshotBuilder(
            medicationRepository = container.medicationRepository,
            medicationPlanRepository = container.medicationPlanRepository,
            doseRecordRepository = container.doseRecordRepository,
            attachmentRepository = container.attachmentRepository,
            effectRecordRepository = container.effectRecordRepository,
            healthRecordRepository = container.healthRecordRepository,
            pkCurveRepository = container.pkCurveRepository
        )
        val now = RecordedTime(1_700_000_000_000L, "UTC")

        val med = MedicationInstance(
            id = EntityId.random(),
            catalogDrugId = null,
            displayName = "Example Med",
            ingredientSnapshot = "Generic Ingredient",
            strengthSnapshot = Quantity(DecimalAmount("10"), "mg"),
            dosageForm = "Tablet",
            createdAt = now,
            status = MedicationStatus.ACTIVE
        )
        container.medicationRepository.insert(med)

        val plan = container.medicationPlanRepository.createPlan(
            medicationInstanceId = med.id,
            plannedDose = Quantity(DecimalAmount("10"), "mg"),
            route = AdministrationRoute.ORAL,
            scheduleSummary = "Daily",
            notes = "Plan private note",
            startAt = now
        )

        val dose = DoseRecord(
            id = EntityId.random(),
            medicationInstanceId = med.id,
            planId = plan.id,
            actualDose = Quantity(DecimalAmount("10"), "mg"),
            route = AdministrationRoute.ORAL,
            takenAt = now,
            recordedAt = now,
            status = DoseRecordStatus.TAKEN,
            notes = "Dose note"
        )
        container.doseRecordRepository.insert(dose)

        val effect = EffectRecord(
            id = EntityId.random(),
            medicationInstanceId = med.id,
            doseRecordId = dose.id,
            observedAt = now,
            durationMinutes = 60,
            category = ObservedEffectCategory.THERAPEUTIC,
            description = "Calm focus",
            severity = 4
        )
        container.effectRecordRepository.insert(effect)

        val health = HealthRecord(
            id = EntityId.random(),
            recordType = HealthRecordType.VITAL,
            name = "Blood Pressure",
            value = "118/76",
            unit = "mmHg",
            measuredAt = now,
            notes = "Morning check"
        )
        container.healthRecordRepository.insert(health)

        val pkCurve = PkCurveSnapshot(
            id = EntityId.random(),
            medicationInstanceId = med.id,
            tier = PkConfidenceTier.NCA_INVERTED,
            confidenceBadge = "说明书 NCA 反推",
            concentrationUnit = "ng/mL",
            cmax = 150.0,
            tmaxHours = 2.0,
            aucWindow = 1400.0,
            generatedAt = now
        )
        container.pkCurveRepository.insert(pkCurve)

        val report = Report(
            id = EntityId.random(),
            title = "Observation Report",
            visibility = ReportVisibility.PRIVATE,
            createdAt = now,
            updatedAt = now
        )

        container.attachmentRepository.insert(
            Attachment(
                id = EntityId.random(),
                ownerType = "REPORT",
                ownerId = report.id,
                fileName = "notes.txt",
                mimeType = "text/plain",
                storagePath = "attachments/reports/notes.txt",
                byteSize = 128L,
                sha256 = "deadbeef",
                createdAt = now
            )
        )

        val missingId = EntityId("missing-id-001")
        val markdown = buildString {
            appendLine("# Summary")
            appendLine("Contact: user@example.com")
            appendLine(ReportReferenceParser.formatReferenceToken(ReportReferenceType.MEDICATION, med.id))
            appendLine(ReportReferenceParser.formatReferenceToken(ReportReferenceType.MEDICATION_PLAN, plan.id))
            appendLine(ReportReferenceParser.formatReferenceToken(ReportReferenceType.DOSE_RECORD, dose.id))
            appendLine(ReportReferenceParser.formatReferenceToken(ReportReferenceType.DOSE_RECORD, missingId))
            appendLine(ReportReferenceParser.formatReferenceToken(ReportReferenceType.PK_CURVE, pkCurve.id))
            appendLine(ReportReferenceParser.formatReferenceToken(ReportReferenceType.EFFECT_RECORD, effect.id))
            appendLine(ReportReferenceParser.formatReferenceToken(ReportReferenceType.HEALTH_RECORD, health.id))
        }

        val built = builder.buildSnapshot(report, markdown)
        assertEquals(7, built.manifest.references.size)
        assertEquals(1, built.manifest.attachments.size)

        val byId = built.manifest.references.associateBy { it.entityId }
        assertEquals(ReferenceResolutionStatus.RESOLVED, byId[med.id.value]?.status)
        assertEquals(ReferenceResolutionStatus.RESOLVED, byId[plan.id.value]?.status)
        assertEquals(ReferenceResolutionStatus.RESOLVED, byId[dose.id.value]?.status)
        assertEquals(ReferenceResolutionStatus.MISSING, byId[missingId.value]?.status)
        assertEquals(ReferenceResolutionStatus.RESOLVED, byId[pkCurve.id.value]?.status)
        assertEquals(ReferenceResolutionStatus.RESOLVED, byId[effect.id.value]?.status)
        assertEquals(ReferenceResolutionStatus.RESOLVED, byId[health.id.value]?.status)

        val savedRevision = container.reportRepository.saveDraft(
            report = report,
            markdownContent = markdown,
            snapshotManifest = built.manifestJson,
            references = built.references
        )
        assertEquals(1, savedRevision.revisionNumber)
        val storedRefs = container.reportRepository.getReferences(savedRevision.id)
        assertEquals(7, storedRefs.size)

        val findings = ReportPrivacyScanner.scan(report, markdown, built.manifest)
        val codes = findings.map { it.code }.toSet()
        assertTrue(codes.contains("EMAIL_DETECTED"))
        assertTrue(codes.contains("MISSING_REFERENCES"))
        assertTrue(codes.contains("EMBEDDED_NOTES"))

        val exportedMd = ReportExporter.exportStandaloneMarkdown(report, savedRevision, built.manifest)
        assertTrue(exportedMd.contains("title: Observation Report"))
        assertTrue(exportedMd.contains("> **medication**"))
        assertTrue(exportedMd.contains("> [Missing reference: dose-record:missing-id-001]"))

        val exportedJson = ReportExporter.exportJsonPackage(report, savedRevision, built.manifest)
        assertTrue(exportedJson.contains("\"schemaVersion\": 1"))
        assertTrue(exportedJson.contains("\"reportId\": \"${report.id.value}\""))

        val exportRecord = container.reportRepository.recordExport(
            reportId = report.id,
            revisionId = savedRevision.id,
            format = ReportExportFormat.MARKDOWN
        )
        assertNotNull(exportRecord.id)
        assertEquals(1, container.reportRepository.getExports(report.id).size)
    }
}

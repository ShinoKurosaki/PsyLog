package org.shinokurosaki.psylog.integration.backup

import org.shinokurosaki.psylog.core.common.RecordedTime
import org.shinokurosaki.psylog.core.domain.repository.DoseRecordRepository
import org.shinokurosaki.psylog.core.domain.repository.DrugCatalogRepository
import org.shinokurosaki.psylog.core.domain.repository.EffectRecordRepository
import org.shinokurosaki.psylog.core.domain.repository.HealthRecordRepository
import org.shinokurosaki.psylog.core.domain.repository.MedicationPlanRepository
import org.shinokurosaki.psylog.core.domain.repository.MedicationRepository
import org.shinokurosaki.psylog.core.domain.repository.PkCurveRepository
import org.shinokurosaki.psylog.core.domain.repository.PkObservationRepository
import org.shinokurosaki.psylog.core.domain.repository.ReportRepository

enum class IntegritySeverity {
    INFO,
    WARNING,
    ERROR
}

data class IntegrityIssue(
    val code: String,
    val severity: IntegritySeverity,
    val entityType: String,
    val entityId: String,
    val message: String
)

data class IntegrityReport(
    val checkedAt: RecordedTime,
    val summaryCounts: Map<String, Int>,
    val issues: List<IntegrityIssue>
) {
    val hasErrors: Boolean get() = issues.any { it.severity == IntegritySeverity.ERROR }
}

class DataIntegrityChecker(
    private val drugCatalogRepository: DrugCatalogRepository,
    private val medicationRepository: MedicationRepository,
    private val medicationPlanRepository: MedicationPlanRepository,
    private val doseRecordRepository: DoseRecordRepository,
    private val pkObservationRepository: PkObservationRepository,
    private val pkCurveRepository: PkCurveRepository,
    private val effectRecordRepository: EffectRecordRepository,
    private val healthRecordRepository: HealthRecordRepository,
    private val reportRepository: ReportRepository
) {
    suspend fun runCheck(): IntegrityReport {
        val now = RecordedTime.now()
        val issues = mutableListOf<IntegrityIssue>()

        val catalogDrugs = drugCatalogRepository.getAll()
        val catalogIds = catalogDrugs.map { it.id }.toSet()

        val medications = medicationRepository.getAll()
        val medIds = medications.map { it.id }.toSet()

        val plans = medicationPlanRepository.getAll()
        val planIds = plans.map { it.id }.toSet()

        val doses = doseRecordRepository.getAll()
        val observations = pkObservationRepository.getAll()
        val curves = pkCurveRepository.getAll()
        val effects = effectRecordRepository.getAll()
        val healths = healthRecordRepository.getAll()
        val reports = reportRepository.getAll()

        // 1. Cross-database catalog references: verify snapshots remain intact if catalog entry was removed.
        for (med in medications) {
            val catId = med.catalogDrugId
            if (catId != null && !catalogIds.contains(catId)) {
                if (med.displayName.isBlank()) {
                    issues += IntegrityIssue(
                        code = "MISSING_CATALOG_AND_SNAPSHOT",
                        severity = IntegritySeverity.ERROR,
                        entityType = "MEDICATION_INSTANCE",
                        entityId = med.id.value,
                        message = "Catalog drug ${catId.value} is gone and medication snapshot displayName is blank."
                    )
                } else {
                    issues += IntegrityIssue(
                        code = "DETACHED_CATALOG_REF_SNAPSHOT_OK",
                        severity = IntegritySeverity.INFO,
                        entityType = "MEDICATION_INSTANCE",
                        entityId = med.id.value,
                        message = "Catalog drug ${catId.value} no longer exists in catalog DB; local snapshot '${med.displayName}' is intact."
                    )
                }
            }
        }

        // 2. Plans without revisions or pointing to missing medications.
        for (plan in plans) {
            if (!medIds.contains(plan.medicationInstanceId)) {
                issues += IntegrityIssue(
                    code = "ORPHAN_PLAN_MEDICATION",
                    severity = IntegritySeverity.ERROR,
                    entityType = "MEDICATION_PLAN",
                    entityId = plan.id.value,
                    message = "Plan references missing medication ${plan.medicationInstanceId.value}."
                )
            }
            if (plan.currentRevision == null) {
                issues += IntegrityIssue(
                    code = "PLAN_WITHOUT_REVISION",
                    severity = IntegritySeverity.ERROR,
                    entityType = "MEDICATION_PLAN",
                    entityId = plan.id.value,
                    message = "Plan has no immutable PlanRevision rows."
                )
            }
        }

        // 3. Dose records referencing missing medications or missing plans.
        for (dose in doses) {
            if (!medIds.contains(dose.medicationInstanceId)) {
                issues += IntegrityIssue(
                    code = "ORPHAN_DOSE_MEDICATION",
                    severity = IntegritySeverity.ERROR,
                    entityType = "DOSE_RECORD",
                    entityId = dose.id.value,
                    message = "DoseRecord references missing medication ${dose.medicationInstanceId.value}."
                )
            }
            val pId = dose.planId
            if (pId != null && !planIds.contains(pId)) {
                issues += IntegrityIssue(
                    code = "ORPHAN_DOSE_PLAN",
                    severity = IntegritySeverity.WARNING,
                    entityType = "DOSE_RECORD",
                    entityId = dose.id.value,
                    message = "DoseRecord references missing plan ${pId.value}."
                )
            }
        }

        // 4. Report revisions pointing to missing referenced entities.
        for (report in reports) {
            val latestRev = reportRepository.getRevisions(report.id).firstOrNull()
            if (latestRev == null) {
                issues += IntegrityIssue(
                    code = "REPORT_WITHOUT_REVISION",
                    severity = IntegritySeverity.WARNING,
                    entityType = "REPORT",
                    entityId = report.id.value,
                    message = "Report '${report.title}' has no saved revisions."
                )
            } else {
                val refs = reportRepository.getReferences(latestRev.id)
                val missingCount = refs.count { it.resolvedSnapshot?.contains("\"MISSING\"") == true }
                if (missingCount > 0) {
                    issues += IntegrityIssue(
                        code = "REPORT_HAS_MISSING_REFS",
                        severity = IntegritySeverity.WARNING,
                        entityType = "REPORT",
                        entityId = report.id.value,
                        message = "Report '${report.title}' Rev #${latestRev.revisionNumber} has $missingCount missing data reference(s)."
                    )
                }
            }
        }

        val counts = linkedMapOf(
            "catalog_drugs" to catalogDrugs.size,
            "medications" to medications.size,
            "plans" to plans.size,
            "dose_records" to doses.size,
            "pk_observations" to observations.size,
            "pk_curves" to curves.size,
            "effect_records" to effects.size,
            "health_records" to healths.size,
            "reports" to reports.size
        )

        return IntegrityReport(
            checkedAt = now,
            summaryCounts = counts,
            issues = issues
        )
    }
}

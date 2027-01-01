package org.shinokurosaki.psylog.engine.report

import kotlinx.serialization.json.Json
import org.shinokurosaki.psylog.core.common.EntityId
import org.shinokurosaki.psylog.core.common.RecordedTime
import org.shinokurosaki.psylog.core.domain.model.Report
import org.shinokurosaki.psylog.core.domain.model.ReportDataReference
import org.shinokurosaki.psylog.core.domain.model.ReportReferenceType
import org.shinokurosaki.psylog.core.domain.repository.AttachmentRepository
import org.shinokurosaki.psylog.core.domain.repository.DoseRecordRepository
import org.shinokurosaki.psylog.core.domain.repository.EffectRecordRepository
import org.shinokurosaki.psylog.core.domain.repository.HealthRecordRepository
import org.shinokurosaki.psylog.core.domain.repository.MedicationPlanRepository
import org.shinokurosaki.psylog.core.domain.repository.MedicationRepository
import org.shinokurosaki.psylog.core.domain.repository.PkCurveRepository

data class BuiltReportSnapshot(
    val manifest: ReportSnapshotManifest,
    val manifestJson: String,
    val references: List<ReportDataReference>
)

class ReportSnapshotBuilder(
    private val medicationRepository: MedicationRepository,
    private val medicationPlanRepository: MedicationPlanRepository,
    private val doseRecordRepository: DoseRecordRepository,
    private val attachmentRepository: AttachmentRepository,
    private val effectRecordRepository: EffectRecordRepository? = null,
    private val healthRecordRepository: HealthRecordRepository? = null,
    private val pkCurveRepository: PkCurveRepository? = null
) {
    private val json = Json {
        prettyPrint = true
        encodeDefaults = true
    }

    suspend fun buildSnapshot(report: Report, markdownContent: String): BuiltReportSnapshot {
        val now = RecordedTime.now()
        val parsedRefs = ReportReferenceParser.extractReferences(markdownContent)
            .distinctBy { it.type to it.entityId }

        val medicationsById = if (parsedRefs.any {
                it.type == ReportReferenceType.MEDICATION ||
                    it.type == ReportReferenceType.DOSE_RECORD ||
                    it.type == ReportReferenceType.MEDICATION_PLAN ||
                    it.type == ReportReferenceType.PK_CURVE ||
                    it.type == ReportReferenceType.EFFECT_RECORD
            }
        ) {
            medicationRepository.getAll().associateBy { it.id }
        } else {
            emptyMap()
        }

        val dosesById = if (parsedRefs.any { it.type == ReportReferenceType.DOSE_RECORD }) {
            doseRecordRepository.getAll().associateBy { it.id }
        } else {
            emptyMap()
        }

        val resolvedSnapshots = mutableListOf<ResolvedReferenceSnapshot>()
        val dataReferences = mutableListOf<ReportDataReference>()

        for (parsed in parsedRefs) {
            val resolved = when (parsed.type) {
                ReportReferenceType.MEDICATION -> {
                    val med = medicationsById[parsed.entityId]
                    if (med == null) {
                        ResolvedReferenceSnapshot(
                            tokenKey = parsed.type.tokenKey,
                            entityId = parsed.entityId.value,
                            status = ReferenceResolutionStatus.MISSING,
                            summary = "Missing medication (${parsed.entityId.value})"
                        )
                    } else {
                        val details = buildMap {
                            put("displayName", med.displayName)
                            put("status", med.status.name)
                            med.ingredientSnapshot?.let { put("ingredientSnapshot", it) }
                            med.strengthSnapshot?.let { put("strength", "${it.value.raw} ${it.unit}") }
                            med.dosageForm?.let { put("dosageForm", it) }
                        }
                        ResolvedReferenceSnapshot(
                            tokenKey = parsed.type.tokenKey,
                            entityId = parsed.entityId.value,
                            status = ReferenceResolutionStatus.RESOLVED,
                            summary = "${med.displayName} [${med.status}]",
                            details = details
                        )
                    }
                }

                ReportReferenceType.MEDICATION_PLAN -> {
                    val plan = medicationPlanRepository.getById(parsed.entityId)
                    if (plan == null) {
                        ResolvedReferenceSnapshot(
                            tokenKey = parsed.type.tokenKey,
                            entityId = parsed.entityId.value,
                            status = ReferenceResolutionStatus.MISSING,
                            summary = "Missing medication plan (${parsed.entityId.value})"
                        )
                    } else {
                        val medName = medicationsById[plan.medicationInstanceId]?.displayName
                            ?: plan.medicationInstanceId.value
                        val rev = plan.currentRevision
                        val details = buildMap {
                            put("medication", medName)
                            put("status", plan.status.name)
                            if (rev != null) {
                                put("revision", rev.revisionNumber.toString())
                                put("plannedDose", "${rev.plannedDose.value.raw} ${rev.plannedDose.unit}")
                                put("route", rev.route.name)
                                put("schedule", rev.scheduleSummary)
                                rev.notes?.let { put("notes", it) }
                            }
                        }
                        val summary = if (rev != null) {
                            "$medName Plan Rev #${rev.revisionNumber}: ${rev.plannedDose.value.raw} ${rev.plannedDose.unit} ${rev.route} (${plan.status})"
                        } else {
                            "$medName Plan (${plan.status})"
                        }
                        ResolvedReferenceSnapshot(
                            tokenKey = parsed.type.tokenKey,
                            entityId = parsed.entityId.value,
                            status = ReferenceResolutionStatus.RESOLVED,
                            summary = summary,
                            details = details
                        )
                    }
                }

                ReportReferenceType.DOSE_RECORD -> {
                    val record = dosesById[parsed.entityId]
                    if (record == null) {
                        ResolvedReferenceSnapshot(
                            tokenKey = parsed.type.tokenKey,
                            entityId = parsed.entityId.value,
                            status = ReferenceResolutionStatus.MISSING,
                            summary = "Missing dose record (${parsed.entityId.value})"
                        )
                    } else {
                        val medName = medicationsById[record.medicationInstanceId]?.displayName
                            ?: record.medicationInstanceId.value
                        val details = buildMap {
                            put("medication", medName)
                            put("dose", "${record.actualDose.value.raw} ${record.actualDose.unit}")
                            put("route", record.route.name)
                            put("status", record.status.name)
                            put("takenAtEpochMillis", record.takenAt.epochMillis.toString())
                            put("takenAtZone", record.takenAt.zoneId)
                            record.planId?.let { put("planId", it.value) }
                            record.notes?.let { put("notes", it) }
                        }
                        ResolvedReferenceSnapshot(
                            tokenKey = parsed.type.tokenKey,
                            entityId = parsed.entityId.value,
                            status = ReferenceResolutionStatus.RESOLVED,
                            summary = "$medName — ${record.actualDose.value.raw} ${record.actualDose.unit} (${record.route}, ${record.status})",
                            details = details
                        )
                    }
                }

                ReportReferenceType.PK_CURVE -> {
                    val repo = pkCurveRepository
                    if (repo == null) {
                        ResolvedReferenceSnapshot(
                            tokenKey = parsed.type.tokenKey,
                            entityId = parsed.entityId.value,
                            status = ReferenceResolutionStatus.UNSUPPORTED,
                            summary = "PK curve repository not configured"
                        )
                    } else {
                        val curve = repo.getById(parsed.entityId)
                        if (curve == null) {
                            ResolvedReferenceSnapshot(
                                tokenKey = parsed.type.tokenKey,
                                entityId = parsed.entityId.value,
                                status = ReferenceResolutionStatus.MISSING,
                                summary = "Missing PK curve (${parsed.entityId.value})"
                            )
                        } else {
                            val medName = medicationsById[curve.medicationInstanceId]?.displayName
                                ?: curve.medicationInstanceId.value
                            val details = buildMap {
                                put("medication", medName)
                                put("tier", curve.tier.name)
                                put("badge", curve.confidenceBadge)
                                put("cmax", "${curve.cmax} ${curve.concentrationUnit}")
                                put("tmaxHours", curve.tmaxHours.toString())
                                put("aucWindow", "${curve.aucWindow} ${curve.concentrationUnit}*h")
                                curve.ctrough?.let { put("ctrough", "$it ${curve.concentrationUnit}") }
                                curve.cssAvg?.let { put("cssAvg", "$it ${curve.concentrationUnit}") }
                                curve.accumulationRatio?.let { put("accumulationRatio", "${it}x") }
                            }
                            ResolvedReferenceSnapshot(
                                tokenKey = parsed.type.tokenKey,
                                entityId = parsed.entityId.value,
                                status = ReferenceResolutionStatus.RESOLVED,
                                summary = "$medName PK Curve [${curve.confidenceBadge}]: Cmax ${curve.cmax} ${curve.concentrationUnit} at ${curve.tmaxHours}h",
                                details = details
                            )
                        }
                    }
                }

                ReportReferenceType.EFFECT_RECORD -> {
                    val repo = effectRecordRepository
                    if (repo == null) {
                        ResolvedReferenceSnapshot(
                            tokenKey = parsed.type.tokenKey,
                            entityId = parsed.entityId.value,
                            status = ReferenceResolutionStatus.UNSUPPORTED,
                            summary = "Effect record repository not configured"
                        )
                    } else {
                        val effect = repo.getById(parsed.entityId)
                        if (effect == null) {
                            ResolvedReferenceSnapshot(
                                tokenKey = parsed.type.tokenKey,
                                entityId = parsed.entityId.value,
                                status = ReferenceResolutionStatus.MISSING,
                                summary = "Missing effect record (${parsed.entityId.value})"
                            )
                        } else {
                            val medName = effect.medicationInstanceId?.let { medicationsById[it]?.displayName ?: it.value }
                            val details = buildMap {
                                put("category", effect.category.name)
                                put("description", effect.description)
                                medName?.let { put("medication", it) }
                                effect.severity?.let { put("severity", "$it/10") }
                                effect.durationMinutes?.let { put("durationMinutes", it.toString()) }
                            }
                            ResolvedReferenceSnapshot(
                                tokenKey = parsed.type.tokenKey,
                                entityId = parsed.entityId.value,
                                status = ReferenceResolutionStatus.RESOLVED,
                                summary = "[${effect.category}] ${effect.description}" +
                                    (effect.severity?.let { " (severity $it/10)" } ?: ""),
                                details = details
                            )
                        }
                    }
                }

                ReportReferenceType.HEALTH_RECORD -> {
                    val repo = healthRecordRepository
                    if (repo == null) {
                        ResolvedReferenceSnapshot(
                            tokenKey = parsed.type.tokenKey,
                            entityId = parsed.entityId.value,
                            status = ReferenceResolutionStatus.UNSUPPORTED,
                            summary = "Health record repository not configured"
                        )
                    } else {
                        val health = repo.getById(parsed.entityId)
                        if (health == null) {
                            ResolvedReferenceSnapshot(
                                tokenKey = parsed.type.tokenKey,
                                entityId = parsed.entityId.value,
                                status = ReferenceResolutionStatus.MISSING,
                                summary = "Missing health record (${parsed.entityId.value})"
                            )
                        } else {
                            val valueStr = listOfNotNull(health.value, health.unit).joinToString(" ")
                            val details = buildMap {
                                put("recordType", health.recordType.name)
                                put("name", health.name)
                                put("value", valueStr)
                                health.notes?.let { put("notes", it) }
                            }
                            ResolvedReferenceSnapshot(
                                tokenKey = parsed.type.tokenKey,
                                entityId = parsed.entityId.value,
                                status = ReferenceResolutionStatus.RESOLVED,
                                summary = "[${health.recordType}] ${health.name}: $valueStr",
                                details = details
                            )
                        }
                    }
                }
            }

            resolvedSnapshots += resolved
            dataReferences += ReportDataReference(
                id = EntityId.random(),
                revisionId = EntityId("pending"),
                entityType = parsed.type,
                entityId = parsed.entityId,
                resolvedSnapshot = json.encodeToString(ResolvedReferenceSnapshot.serializer(), resolved)
            )
        }

        val attachmentSnapshots = attachmentRepository.getByOwner("REPORT", report.id).map { att ->
            AttachmentSnapshot(
                id = att.id.value,
                fileName = att.fileName,
                mimeType = att.mimeType,
                byteSize = att.byteSize,
                sha256 = att.sha256
            )
        }

        val manifest = ReportSnapshotManifest(
            schemaVersion = 1,
            reportId = report.id.value,
            reportTitle = report.title,
            visibility = report.visibility.name,
            generatedAtEpochMillis = now.epochMillis,
            generatedAtZoneId = now.zoneId,
            references = resolvedSnapshots,
            attachments = attachmentSnapshots
        )

        return BuiltReportSnapshot(
            manifest = manifest,
            manifestJson = json.encodeToString(ReportSnapshotManifest.serializer(), manifest),
            references = dataReferences
        )
    }

    fun decodeManifest(manifestJson: String): ReportSnapshotManifest? =
        runCatching {
            json.decodeFromString(ReportSnapshotManifest.serializer(), manifestJson)
        }.getOrNull()
}

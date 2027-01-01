package org.shinokurosaki.psylog.core.data

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.shinokurosaki.psylog.core.common.EntityId
import org.shinokurosaki.psylog.core.common.RecordedTime
import org.shinokurosaki.psylog.core.database.personal.PersonalDatabase
import org.shinokurosaki.psylog.core.database.personal.Report as DbReport
import org.shinokurosaki.psylog.core.database.personal.Report_data_reference as DbReportDataReference
import org.shinokurosaki.psylog.core.database.personal.Report_export as DbReportExport
import org.shinokurosaki.psylog.core.database.personal.Report_revision as DbReportRevision
import org.shinokurosaki.psylog.core.domain.model.Report
import org.shinokurosaki.psylog.core.domain.model.ReportDataReference
import org.shinokurosaki.psylog.core.domain.model.ReportExportFormat
import org.shinokurosaki.psylog.core.domain.model.ReportExportRecord
import org.shinokurosaki.psylog.core.domain.model.ReportReferenceType
import org.shinokurosaki.psylog.core.domain.model.ReportRevision
import org.shinokurosaki.psylog.core.domain.model.ReportVisibility
import org.shinokurosaki.psylog.core.domain.repository.ReportRepository
import org.shinokurosaki.psylog.core.security.FieldEncryptor

class SqlDelightReportRepository(
    private val database: PersonalDatabase,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val encryptor: FieldEncryptor? = null,
) : ReportRepository {

    private val queries get() = database.personalQueries

    override suspend fun getById(id: EntityId): Report? = withContext(dispatcher) {
        queries.selectReportById(id.value).executeAsOneOrNull()?.toDomain()
    }

    override suspend fun getAll(): List<Report> = withContext(dispatcher) {
        queries.selectAllReports().executeAsList().map { it.toDomain() }
    }

    override suspend fun saveDraft(
        report: Report,
        markdownContent: String,
        snapshotManifest: String?,
        references: List<ReportDataReference>
    ): ReportRevision = withContext(dispatcher) {
        val now = RecordedTime.now()
        database.transactionWithResult {
            val exists = queries.selectReportById(report.id.value).executeAsOneOrNull() != null
            val storedTitle = encryptor?.encrypt(report.title, AAD_TITLE) ?: report.title
            if (exists) {
                queries.updateReport(
                    title = storedTitle,
                    visibility = report.visibility.name,
                    updated_at_millis = now.epochMillis,
                    updated_at_zone = now.zoneId,
                    id = report.id.value
                )
            } else {
                queries.insertReport(
                    id = report.id.value,
                    title = storedTitle,
                    visibility = report.visibility.name,
                    created_at_millis = report.createdAt.epochMillis,
                    created_at_zone = report.createdAt.zoneId,
                    updated_at_millis = now.epochMillis,
                    updated_at_zone = now.zoneId
                )
            }
            val nextRevisionNumber = (queries.selectMaxRevisionNumber(report.id.value).executeAsOne() + 1L).toInt()
            val revision = ReportRevision(
                id = EntityId.random(),
                reportId = report.id,
                revisionNumber = nextRevisionNumber,
                markdownContent = markdownContent,
                snapshotManifest = snapshotManifest,
                createdAt = now
            )
            queries.insertReportRevision(
                id = revision.id.value,
                report_id = revision.reportId.value,
                revision_number = revision.revisionNumber.toLong(),
                markdown_content = encryptor?.encrypt(revision.markdownContent, AAD_MARKDOWN) ?: revision.markdownContent,
                snapshot_manifest = encryptor?.encryptNullable(revision.snapshotManifest, AAD_MANIFEST) ?: revision.snapshotManifest,
                created_at_millis = revision.createdAt.epochMillis,
                created_at_zone = revision.createdAt.zoneId
            )
            references.forEach { ref ->
                queries.insertReportDataReference(
                    id = ref.id.value,
                    revision_id = revision.id.value,
                    entity_type = ref.entityType.name,
                    entity_id = ref.entityId.value,
                    resolved_snapshot = encryptor?.encryptNullable(ref.resolvedSnapshot, AAD_REF_SNAPSHOT) ?: ref.resolvedSnapshot
                )
            }
            queries.insertAuditEvent(
                id = EntityId.random().value,
                entity_type = ENTITY_TYPE_REPORT,
                entity_id = report.id.value,
                action = "SAVED_REVISION",
                payload = "revision=${revision.revisionNumber}",
                created_at_millis = now.epochMillis,
                created_at_zone = now.zoneId
            )
            revision
        }
    }

    override suspend fun getRevisions(reportId: EntityId): List<ReportRevision> = withContext(dispatcher) {
        queries.selectReportRevisionsByReport(reportId.value).executeAsList().map { it.toDomain() }
    }

    override suspend fun getReferences(revisionId: EntityId): List<ReportDataReference> = withContext(dispatcher) {
        queries.selectReportReferencesByRevision(revisionId.value).executeAsList().map { it.toDomain() }
    }

    override suspend fun recordExport(
        reportId: EntityId,
        revisionId: EntityId,
        format: ReportExportFormat
    ): ReportExportRecord = withContext(dispatcher) {
        val now = RecordedTime.now()
        val exportRecord = ReportExportRecord(
            id = EntityId.random(),
            reportId = reportId,
            revisionId = revisionId,
            format = format,
            exportedAt = now
        )
        database.transactionWithResult {
            queries.insertReportExport(
                id = exportRecord.id.value,
                report_id = exportRecord.reportId.value,
                revision_id = exportRecord.revisionId.value,
                format = exportRecord.format.name,
                exported_at_millis = exportRecord.exportedAt.epochMillis,
                exported_at_zone = exportRecord.exportedAt.zoneId
            )
            queries.insertAuditEvent(
                id = EntityId.random().value,
                entity_type = ENTITY_TYPE_REPORT,
                entity_id = reportId.value,
                action = "EXPORTED",
                payload = "format=$format,revisionId=${revisionId.value}",
                created_at_millis = now.epochMillis,
                created_at_zone = now.zoneId
            )
            exportRecord
        }
    }

    override suspend fun getExports(reportId: EntityId): List<ReportExportRecord> = withContext(dispatcher) {
        queries.selectReportExportsByReport(reportId.value).executeAsList().map { it.toDomain() }
    }

    private fun DbReport.toDomain(): Report = Report(
        id = EntityId(id),
        title = encryptor?.decryptOrPlaintext(title, AAD_TITLE) ?: title,
        visibility = ReportVisibility.valueOf(visibility),
        createdAt = RecordedTime(created_at_millis, created_at_zone),
        updatedAt = RecordedTime(updated_at_millis, updated_at_zone)
    )

    private fun DbReportRevision.toDomain(): ReportRevision = ReportRevision(
        id = EntityId(id),
        reportId = EntityId(report_id),
        revisionNumber = revision_number.toInt(),
        markdownContent = encryptor?.decryptOrPlaintext(markdown_content, AAD_MARKDOWN) ?: markdown_content,
        snapshotManifest = encryptor?.decryptNullable(snapshot_manifest, AAD_MANIFEST) ?: snapshot_manifest,
        createdAt = RecordedTime(created_at_millis, created_at_zone)
    )

    private fun DbReportDataReference.toDomain(): ReportDataReference = ReportDataReference(
        id = EntityId(id),
        revisionId = EntityId(revision_id),
        entityType = ReportReferenceType.valueOf(entity_type),
        entityId = EntityId(entity_id),
        resolvedSnapshot = encryptor?.decryptNullable(resolved_snapshot, AAD_REF_SNAPSHOT) ?: resolved_snapshot
    )

    private fun DbReportExport.toDomain(): ReportExportRecord = ReportExportRecord(
        id = EntityId(id),
        reportId = EntityId(report_id),
        revisionId = EntityId(revision_id),
        format = ReportExportFormat.valueOf(format),
        exportedAt = RecordedTime(exported_at_millis, exported_at_zone)
    )

    companion object {
        const val ENTITY_TYPE_REPORT = "REPORT"
        private const val AAD_TITLE = "report:title"
        private const val AAD_MARKDOWN = "report_revision:markdown"
        private const val AAD_MANIFEST = "report_revision:manifest"
        private const val AAD_REF_SNAPSHOT = "report_ref:snapshot"
    }
}

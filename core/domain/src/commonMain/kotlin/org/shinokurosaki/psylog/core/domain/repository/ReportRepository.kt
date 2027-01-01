package org.shinokurosaki.psylog.core.domain.repository

import org.shinokurosaki.psylog.core.common.EntityId
import org.shinokurosaki.psylog.core.domain.model.Report
import org.shinokurosaki.psylog.core.domain.model.ReportDataReference
import org.shinokurosaki.psylog.core.domain.model.ReportExportFormat
import org.shinokurosaki.psylog.core.domain.model.ReportExportRecord
import org.shinokurosaki.psylog.core.domain.model.ReportRevision

interface ReportRepository {
    suspend fun getById(id: EntityId): Report?
    suspend fun getAll(): List<Report>
    suspend fun saveDraft(
        report: Report,
        markdownContent: String,
        snapshotManifest: String? = null,
        references: List<ReportDataReference> = emptyList()
    ): ReportRevision
    suspend fun getRevisions(reportId: EntityId): List<ReportRevision>
    suspend fun getReferences(revisionId: EntityId): List<ReportDataReference>
    suspend fun recordExport(
        reportId: EntityId,
        revisionId: EntityId,
        format: ReportExportFormat
    ): ReportExportRecord
    suspend fun getExports(reportId: EntityId): List<ReportExportRecord>
}

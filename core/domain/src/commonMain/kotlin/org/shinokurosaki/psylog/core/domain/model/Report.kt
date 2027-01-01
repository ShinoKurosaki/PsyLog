package org.shinokurosaki.psylog.core.domain.model

import org.shinokurosaki.psylog.core.common.EntityId
import org.shinokurosaki.psylog.core.common.RecordedTime

data class Report(
    val id: EntityId,
    val title: String,
    val visibility: ReportVisibility,
    val createdAt: RecordedTime,
    val updatedAt: RecordedTime
)

data class ReportRevision(
    val id: EntityId,
    val reportId: EntityId,
    val revisionNumber: Int,
    val markdownContent: String,
    val snapshotManifest: String?,
    val createdAt: RecordedTime
)

enum class ReportReferenceType(val tokenKey: String) {
    MEDICATION("medication"),
    MEDICATION_PLAN("plan"),
    DOSE_RECORD("dose-record"),
    PK_CURVE("pk-curve"),
    EFFECT_RECORD("effect-record"),
    HEALTH_RECORD("health-record");

    companion object {
        fun fromTokenKey(key: String): ReportReferenceType? =
            entries.firstOrNull { it.tokenKey == key }
    }
}

data class ReportDataReference(
    val id: EntityId,
    val revisionId: EntityId,
    val entityType: ReportReferenceType,
    val entityId: EntityId,
    val resolvedSnapshot: String? = null
)

enum class ReportExportFormat {
    MARKDOWN,
    JSON
}

data class ReportExportRecord(
    val id: EntityId,
    val reportId: EntityId,
    val revisionId: EntityId,
    val format: ReportExportFormat,
    val exportedAt: RecordedTime
)

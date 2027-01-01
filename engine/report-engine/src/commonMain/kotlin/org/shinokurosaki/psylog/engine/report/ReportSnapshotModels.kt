package org.shinokurosaki.psylog.engine.report

import kotlinx.serialization.Serializable

@Serializable
enum class ReferenceResolutionStatus {
    RESOLVED,
    MISSING,
    UNSUPPORTED
}

@Serializable
data class ResolvedReferenceSnapshot(
    val tokenKey: String,
    val entityId: String,
    val status: ReferenceResolutionStatus,
    val summary: String,
    val details: Map<String, String> = emptyMap()
)

@Serializable
data class AttachmentSnapshot(
    val id: String,
    val fileName: String,
    val mimeType: String? = null,
    val byteSize: Long,
    val sha256: String? = null
)

@Serializable
data class ReportSnapshotManifest(
    val schemaVersion: Int = 1,
    val reportId: String,
    val reportTitle: String,
    val visibility: String,
    val generatedAtEpochMillis: Long,
    val generatedAtZoneId: String,
    val references: List<ResolvedReferenceSnapshot>,
    val attachments: List<AttachmentSnapshot> = emptyList()
)

@Serializable
data class ReportExportPackage(
    val schemaVersion: Int = 1,
    val reportId: String,
    val title: String,
    val visibility: String,
    val revisionNumber: Int,
    val markdownContent: String,
    val snapshotManifest: ReportSnapshotManifest
)

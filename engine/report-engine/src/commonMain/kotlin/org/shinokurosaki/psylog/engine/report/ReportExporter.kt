package org.shinokurosaki.psylog.engine.report

import kotlinx.serialization.json.Json
import org.shinokurosaki.psylog.core.domain.model.Report
import org.shinokurosaki.psylog.core.domain.model.ReportRevision

object ReportExporter {

    private val json = Json {
        prettyPrint = true
        encodeDefaults = true
    }

    fun exportStandaloneMarkdown(
        report: Report,
        revision: ReportRevision,
        manifest: ReportSnapshotManifest
    ): String {
        val snapshotLookup = manifest.references.associateBy { it.tokenKey to it.entityId }
        val blocks = ReportReferenceParser.parseBlocks(revision.markdownContent)

        val builder = StringBuilder()
        builder.appendLine("---")
        builder.appendLine("report_id: ${report.id.value}")
        builder.appendLine("title: ${report.title}")
        builder.appendLine("revision: ${revision.revisionNumber}")
        builder.appendLine("visibility: ${report.visibility.name}")
        builder.appendLine("---")
        builder.appendLine()

        for (block in blocks) {
            when (block) {
                is ReportBlock.MarkdownTextBlock -> builder.append(block.text)
                is ReportBlock.DataReferenceBlock -> {
                    val ref = block.reference
                    val snap = snapshotLookup[ref.type.tokenKey to ref.entityId.value]
                    if (snap == null) {
                        builder.append("\n> [Unresolved reference: ${ref.rawToken}]\n")
                    } else if (snap.status == ReferenceResolutionStatus.MISSING) {
                        builder.append("\n> [Missing reference: ${ref.type.tokenKey}:${ref.entityId.value}]\n")
                    } else {
                        builder.appendLine()
                        builder.appendLine("> **${ref.type.tokenKey}** (`${ref.entityId.value}`): ${snap.summary}")
                        snap.details.forEach { (key, value) ->
                            builder.appendLine("> - $key: $value")
                        }
                        builder.appendLine()
                    }
                }
            }
        }
        return builder.toString().trimEnd() + "\n"
    }

    fun exportJsonPackage(
        report: Report,
        revision: ReportRevision,
        manifest: ReportSnapshotManifest
    ): String {
        val pkg = ReportExportPackage(
            schemaVersion = 1,
            reportId = report.id.value,
            title = report.title,
            visibility = report.visibility.name,
            revisionNumber = revision.revisionNumber,
            markdownContent = revision.markdownContent,
            snapshotManifest = manifest
        )
        return json.encodeToString(ReportExportPackage.serializer(), pkg)
    }
}

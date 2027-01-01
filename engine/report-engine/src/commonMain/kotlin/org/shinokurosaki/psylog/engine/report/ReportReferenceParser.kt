package org.shinokurosaki.psylog.engine.report

import org.shinokurosaki.psylog.core.common.EntityId
import org.shinokurosaki.psylog.core.domain.model.ReportReferenceType

data class ParsedReportReference(
    val rawToken: String,
    val type: ReportReferenceType,
    val entityId: EntityId,
    val startIndex: Int,
    val endIndex: Int
)

sealed interface ReportBlock {
    data class MarkdownTextBlock(val text: String) : ReportBlock
    data class DataReferenceBlock(val reference: ParsedReportReference) : ReportBlock
}

object ReportReferenceParser {

    val REFERENCE_PATTERN: Regex = Regex("""\{\{([a-z-]+):([A-Za-z0-9_-]+)\}\}""")

    fun formatReferenceToken(type: ReportReferenceType, entityId: EntityId): String =
        "{{${type.tokenKey}:${entityId.value}}}"

    fun extractReferences(markdown: String): List<ParsedReportReference> {
        return REFERENCE_PATTERN.findAll(markdown).mapNotNull { match ->
            val key = match.groupValues[1]
            val idValue = match.groupValues[2]
            val refType = ReportReferenceType.fromTokenKey(key) ?: return@mapNotNull null
            ParsedReportReference(
                rawToken = match.value,
                type = refType,
                entityId = EntityId(idValue),
                startIndex = match.range.first,
                endIndex = match.range.last + 1
            )
        }.toList()
    }

    fun parseBlocks(markdown: String): List<ReportBlock> {
        val references = extractReferences(markdown)
        if (references.isEmpty()) {
            return if (markdown.isEmpty()) emptyList() else listOf(ReportBlock.MarkdownTextBlock(markdown))
        }

        val blocks = mutableListOf<ReportBlock>()
        var cursor = 0
        for (ref in references) {
            if (ref.startIndex > cursor) {
                val slice = markdown.substring(cursor, ref.startIndex)
                if (slice.isNotEmpty()) {
                    blocks += ReportBlock.MarkdownTextBlock(slice)
                }
            }
            blocks += ReportBlock.DataReferenceBlock(ref)
            cursor = ref.endIndex
        }
        if (cursor < markdown.length) {
            val tail = markdown.substring(cursor)
            if (tail.isNotEmpty()) {
                blocks += ReportBlock.MarkdownTextBlock(tail)
            }
        }
        return blocks
    }
}

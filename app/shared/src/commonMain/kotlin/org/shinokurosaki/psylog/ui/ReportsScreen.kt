package org.shinokurosaki.psylog.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.shinokurosaki.psylog.NativeFilePicker
import org.shinokurosaki.psylog.core.common.EntityId
import org.shinokurosaki.psylog.core.common.RecordedTime
import org.shinokurosaki.psylog.core.domain.model.DoseRecord
import org.shinokurosaki.psylog.core.domain.model.EffectRecord
import org.shinokurosaki.psylog.core.domain.model.HealthRecord
import org.shinokurosaki.psylog.core.domain.model.MedicationInstance
import org.shinokurosaki.psylog.core.domain.model.MedicationPlan
import org.shinokurosaki.psylog.core.domain.model.PkCurveSnapshot
import org.shinokurosaki.psylog.core.domain.model.Report
import org.shinokurosaki.psylog.core.domain.model.ReportExportFormat
import org.shinokurosaki.psylog.core.domain.model.ReportReferenceType
import org.shinokurosaki.psylog.core.domain.model.ReportRevision
import org.shinokurosaki.psylog.core.domain.model.ReportVisibility
import org.shinokurosaki.psylog.engine.report.PrivacyFinding
import org.shinokurosaki.psylog.engine.report.ReportBlock
import org.shinokurosaki.psylog.engine.report.ReportReferenceParser
import org.shinokurosaki.psylog.ui.theme.QLColors
import org.shinokurosaki.psylog.ui.theme.QuietConnectedButtonGroup
import org.shinokurosaki.psylog.ui.theme.QuietEmptyPlate
import org.shinokurosaki.psylog.ui.theme.QuietPill
import org.shinokurosaki.psylog.ui.theme.QuietPlate
import org.shinokurosaki.psylog.ui.theme.QuietPrimaryButton
import org.shinokurosaki.psylog.ui.theme.QuietSegmentedRow
import org.shinokurosaki.psylog.ui.theme.QuietTextField
import org.shinokurosaki.psylog.ui.theme.QuietTonalButton

private sealed interface ReportScreenMode {
    data object List : ReportScreenMode
    data class Editor(val report: Report, val initialMarkdown: String) : ReportScreenMode
}

@Composable
fun ReportsScreen(
    reports: List<Report>,
    medications: List<MedicationInstance>,
    plans: List<MedicationPlan>,
    doseRecords: List<DoseRecord>,
    effectRecords: List<EffectRecord>,
    healthRecords: List<HealthRecord>,
    pkCurves: List<PkCurveSnapshot>,
    enabled: Boolean,
    bottomPadding: PaddingValues,
    nativeFilePicker: NativeFilePicker,
    onLoadRevisions: suspend (EntityId) -> List<ReportRevision>,
    onSaveRevision: suspend (Report, String) -> ReportRevision?,
    onInspectRevision: (Report, ReportRevision) -> Pair<List<ReportBlock>, List<PrivacyFinding>>,
    onExportRevision: suspend (Report, ReportRevision, ReportExportFormat) -> String?,
) {
    val c = QLColors
    var mode by remember { mutableStateOf<ReportScreenMode>(ReportScreenMode.List) }
    val scope = rememberCoroutineScope()

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = bottomPadding,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        when (val current = mode) {
            ReportScreenMode.List -> {
                item {
                    QuietPrimaryButton(
                        text = "新建报告",
                        onClick = {
                            val now = RecordedTime.now()
                            mode = ReportScreenMode.Editor(
                                report = Report(EntityId.random(), "", ReportVisibility.PRIVATE, now, now),
                                initialMarkdown = "# 观察报告\n\n",
                            )
                        },
                        enabled = enabled,
                    )
                }

                if (reports.isEmpty()) {
                    item {
                        QuietEmptyPlate(title = "暂无报告")
                    }
                } else {
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            reports.forEachIndexed { idx, rep ->
                                QuietSegmentedRow(
                                    index = idx,
                                    count = reports.size,
                                    title = rep.title,
                                    value = rep.visibility.zhLabel(),
                                    valueColor = if (rep.visibility == ReportVisibility.PUBLIC) c.inkBlue else c.inkSecondary,
                                    onClick = {
                                        scope.launch {
                                            val latest = onLoadRevisions(rep.id).firstOrNull()
                                            mode = ReportScreenMode.Editor(rep, latest?.markdownContent.orEmpty())
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
            }

            is ReportScreenMode.Editor -> {
                item(key = current.report.id.value) {
                    var reportState by remember(current.report.id) { mutableStateOf(current.report) }
                    var title by remember(current.report.id) { mutableStateOf(current.report.title) }
                    var visibility by remember(current.report.id) { mutableStateOf(current.report.visibility) }
                    var markdown by remember(current.report.id) { mutableStateOf(current.initialMarkdown) }
                    var revisions by remember(current.report.id) { mutableStateOf<List<ReportRevision>>(emptyList()) }
                    var blocks by remember(current.report.id) { mutableStateOf<List<ReportBlock>>(emptyList()) }
                    var findings by remember(current.report.id) { mutableStateOf<List<PrivacyFinding>>(emptyList()) }
                    var exportedTitle by remember(current.report.id) { mutableStateOf<String?>(null) }
                    var exportedBody by remember(current.report.id) { mutableStateOf<String?>(null) }
                    val medNames = remember(medications) { medications.associateBy { it.id } }

                    LaunchedEffect(current.report.id) {
                        revisions = onLoadRevisions(current.report.id)
                    }

                    fun appendToken(type: ReportReferenceType, id: EntityId) {
                        val token = ReportReferenceParser.formatReferenceToken(type, id)
                        markdown = if (markdown.isEmpty() || markdown.endsWith("\n")) "$markdown$token\n" else "$markdown\n$token\n"
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            QuietTonalButton(text = "返回", onClick = { mode = ReportScreenMode.List })
                            QuietPill("版本 ${revisions.size}")
                        }

                        QuietPlate {
                            QuietTextField(title, { title = it }, "报告标题")
                            QuietConnectedButtonGroup(
                                options = ReportVisibility.entries,
                                selected = visibility,
                                labelOf = { it.zhLabel() },
                                onSelect = { visibility = it },
                                inPlate = true,
                            )

                            if (medications.isNotEmpty() || plans.isNotEmpty() || doseRecords.isNotEmpty() ||
                                pkCurves.isNotEmpty() || effectRecords.isNotEmpty() || healthRecords.isNotEmpty()
                            ) {
                                Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    medications.take(3).forEach { m ->
                                        QuietPill("+药物 ${m.displayName}", onClick = { appendToken(ReportReferenceType.MEDICATION, m.id) })
                                    }
                                    plans.take(3).forEach { p ->
                                        QuietPill("+计划 #${p.currentRevision?.revisionNumber ?: 0}", onClick = { appendToken(ReportReferenceType.MEDICATION_PLAN, p.id) })
                                    }
                                    doseRecords.take(3).forEach { d ->
                                        val mn = medNames[d.medicationInstanceId]?.displayName ?: "用药"
                                        QuietPill("+用药 $mn", onClick = { appendToken(ReportReferenceType.DOSE_RECORD, d.id) })
                                    }
                                    pkCurves.take(3).forEach { k ->
                                        QuietPill("+曲线 ${k.confidenceBadge}", highlighted = true, onClick = { appendToken(ReportReferenceType.PK_CURVE, k.id) })
                                    }
                                    effectRecords.take(3).forEach { e ->
                                        QuietPill("+药效 ${e.description.take(8)}", onClick = { appendToken(ReportReferenceType.EFFECT_RECORD, e.id) })
                                    }
                                    healthRecords.take(3).forEach { h ->
                                        QuietPill("+检查 ${h.name}", onClick = { appendToken(ReportReferenceType.HEALTH_RECORD, h.id) })
                                    }
                                }
                            }

                            QuietTextField(
                                value = markdown,
                                onValueChange = { markdown = it },
                                label = "Markdown 正文",
                                singleLine = false,
                                minLines = 8,
                            )

                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                QuietPrimaryButton(
                                    text = "保存版本",
                                    onClick = {
                                        scope.launch {
                                            val updated = reportState.copy(
                                                title = title.trim(),
                                                visibility = visibility,
                                                updatedAt = RecordedTime.now(),
                                            )
                                            val saved = onSaveRevision(updated, markdown)
                                            if (saved != null) {
                                                reportState = updated
                                                revisions = onLoadRevisions(updated.id)
                                                val (b, f) = onInspectRevision(updated, saved)
                                                blocks = b
                                                findings = f
                                            }
                                        }
                                    },
                                    enabled = enabled && title.isNotBlank(),
                                )
                                val latest = revisions.firstOrNull()
                                if (latest != null) {
                                    QuietTonalButton(
                                        text = if (nativeFilePicker.isSupported) "导出 MD 文件" else "导出 MD",
                                        onClick = {
                                            scope.launch {
                                                val content = onExportRevision(reportState, latest, ReportExportFormat.MARKDOWN)
                                                if (content != null) {
                                                    val safeBase = reportState.title.trim().replace(Regex("[\\\\/:*?\"<>|\\s]+"), "_")
                                                        .ifBlank { "psylog-report" }
                                                    val saved = if (nativeFilePicker.isSupported) {
                                                        nativeFilePicker.saveTextFile(
                                                            title = "导出 Markdown 报告",
                                                            suggestedName = "$safeBase-v${latest.revisionNumber}.md",
                                                            content = content,
                                                            mimeType = "text/markdown",
                                                        )
                                                    } else {
                                                        null
                                                    }
                                                    exportedTitle = if (saved != null) {
                                                        "已保存 Markdown 到 $saved"
                                                    } else {
                                                        "Markdown · #${latest.revisionNumber}"
                                                    }
                                                    exportedBody = content
                                                }
                                            }
                                        },
                                    )
                                    QuietTonalButton(
                                        text = if (nativeFilePicker.isSupported) "导出 JSON 文件" else "导出 JSON",
                                        onClick = {
                                            scope.launch {
                                                val content = onExportRevision(reportState, latest, ReportExportFormat.JSON)
                                                if (content != null) {
                                                    val safeBase = reportState.title.trim().replace(Regex("[\\\\/:*?\"<>|\\s]+"), "_")
                                                        .ifBlank { "psylog-report" }
                                                    val saved = if (nativeFilePicker.isSupported) {
                                                        nativeFilePicker.saveTextFile(
                                                            title = "导出报告 JSON 快照包",
                                                            suggestedName = "$safeBase-v${latest.revisionNumber}.json",
                                                            content = content,
                                                            mimeType = "application/json",
                                                        )
                                                    } else {
                                                        null
                                                    }
                                                    exportedTitle = if (saved != null) {
                                                        "已保存 JSON 到 $saved"
                                                    } else {
                                                        "JSON 快照包 · #${latest.revisionNumber}"
                                                    }
                                                    exportedBody = content
                                                }
                                            }
                                        },
                                    )
                                }
                            }
                        }

                        if (blocks.isNotEmpty() || findings.isNotEmpty() || revisions.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                QuietSegmentedRow(
                                    index = 0,
                                    count = 2,
                                    title = "引用解析与隐私检查",
                                    value = if (findings.isEmpty()) "通过" else "${findings.size} 项提示",
                                    valueColor = if (findings.isEmpty()) c.inkBlue else c.rose,
                                    expandedContent = {
                                        blocks.filterIsInstance<ReportBlock.DataReferenceBlock>().forEach { ref ->
                                            Text(ref.reference.rawToken, style = MaterialTheme.typography.bodySmall, color = c.inkBlue)
                                        }
                                        findings.forEach { f ->
                                            Text("${f.code} · ${f.message}", style = MaterialTheme.typography.bodySmall, color = c.rose)
                                        }
                                    },
                                )
                                QuietSegmentedRow(
                                    index = 1,
                                    count = 2,
                                    title = "修订历史",
                                    value = "${revisions.size} 版",
                                    valueColor = c.inkSecondary,
                                    expandedContent = {
                                        revisions.forEach { r ->
                                            Text(
                                                "版本 #${r.revisionNumber} · ${r.markdownContent.length} 字",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = c.inkSecondary,
                                            )
                                        }
                                    },
                                )
                            }
                        }

                        exportedBody?.let { text ->
                            QuietPlate {
                                Text(exportedTitle ?: "导出结果", style = MaterialTheme.typography.titleLarge, color = c.ink)
                                SelectionContainer {
                                    Text(text, style = MaterialTheme.typography.bodySmall, color = c.inkSecondary)
                                }
                            }
                        }
                    }
                }
            }
        }

        item { Spacer(Modifier.height(12.dp)) }
    }
}

package org.shinokurosaki.psylog.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.shinokurosaki.psylog.PlanReminderScheduler
import org.shinokurosaki.psylog.core.common.DecimalAmount
import org.shinokurosaki.psylog.core.common.EntityId
import org.shinokurosaki.psylog.core.common.RecordedTime
import org.shinokurosaki.psylog.core.common.toLocalParts
import org.shinokurosaki.psylog.core.domain.model.AdministrationRoute
import org.shinokurosaki.psylog.core.domain.model.AuditEvent
import org.shinokurosaki.psylog.core.domain.model.CatalogDrug
import org.shinokurosaki.psylog.core.domain.model.DailyClockTime
import org.shinokurosaki.psylog.core.domain.model.DoseRecord
import org.shinokurosaki.psylog.core.domain.model.DoseRecordStatus
import org.shinokurosaki.psylog.core.domain.model.EffectRecord
import org.shinokurosaki.psylog.core.domain.model.HealthRecord
import org.shinokurosaki.psylog.core.domain.model.HealthRecordType
import org.shinokurosaki.psylog.core.domain.model.MedicationInstance
import org.shinokurosaki.psylog.core.domain.model.MedicationPlan
import org.shinokurosaki.psylog.core.domain.model.MedicationStatus
import org.shinokurosaki.psylog.core.domain.model.ObservedEffectCategory
import org.shinokurosaki.psylog.core.domain.model.PkCurveSnapshot
import org.shinokurosaki.psylog.core.domain.model.PkObservation
import org.shinokurosaki.psylog.core.domain.model.PkParameterProfile
import org.shinokurosaki.psylog.core.domain.model.PlanRevision
import org.shinokurosaki.psylog.core.domain.model.PlanSchedule
import org.shinokurosaki.psylog.core.domain.model.PlanScheduleType
import org.shinokurosaki.psylog.core.domain.model.PlanStatus
import org.shinokurosaki.psylog.engine.pk.PlanScheduleEngine
import org.shinokurosaki.psylog.ui.theme.QLColors
import org.shinokurosaki.psylog.ui.theme.QuietConnectedButtonGroup
import org.shinokurosaki.psylog.ui.theme.QuietDeleteButton
import org.shinokurosaki.psylog.ui.theme.QuietEmptyPlate
import org.shinokurosaki.psylog.ui.theme.QuietHeroPlate
import org.shinokurosaki.psylog.ui.theme.QuietPill
import org.shinokurosaki.psylog.ui.theme.QuietPlate
import org.shinokurosaki.psylog.ui.theme.QuietPrimaryButton
import org.shinokurosaki.psylog.ui.theme.QuietSectionHeading
import org.shinokurosaki.psylog.ui.theme.QuietSegmentedRow
import org.shinokurosaki.psylog.ui.theme.QuietTextField
import org.shinokurosaki.psylog.ui.theme.QuietTonalButton

private enum class RecordSubTab(val label: String) {
    DOSES("用药"),
    PLANS("计划"),
    TIMELINE("时间轴"),
}

private enum class RecordComposerMode {
    NONE,
    DOSE,
    DOSE_BATCH,
    PLAN,
    EFFECT,
    HEALTH,
}

private enum class QuietTimelineFilter(val label: String) {
    ALL("全部"),
    DOSES("用药"),
    LAB("化验"),
    EFFECTS("药效"),
    HEALTH("检查"),
}

private data class TimelineRowModel(
    val key: String,
    val filter: QuietTimelineFilter,
    val millis: Long,
    val title: String,
    val value: String,
    val isRose: Boolean = false,
    val detail: String? = null,
    val deleteId: EntityId? = null,
)

@Composable
fun RecordHubScreen(
    medications: List<MedicationInstance>,
    catalogDrugs: List<CatalogDrug>,
    plans: List<MedicationPlan>,
    doseRecords: List<DoseRecord>,
    pkObservations: List<PkObservation>,
    effectRecords: List<EffectRecord>,
    healthRecords: List<HealthRecord>,
    pkCurves: List<PkCurveSnapshot>,
    recentAudits: List<AuditEvent>,
    savedBodyWeightKg: Double?,
    planReminderScheduler: PlanReminderScheduler,
    enabled: Boolean,
    bottomPadding: PaddingValues,
    onLoadCatalogPkProfiles: suspend (EntityId) -> List<PkParameterProfile>,
    onResolveProfile: suspend (MedicationInstance, AdministrationRoute) -> PkParameterProfile?,
    onAddDose: (
        medication: MedicationInstance,
        planId: EntityId?,
        amountRaw: String,
        unit: String,
        route: AdministrationRoute,
        takenAt: RecordedTime,
        status: DoseRecordStatus,
        notes: String,
    ) -> Unit,
    onAddDoseFromCatalog: (
        catalogDrug: CatalogDrug,
        formulation: String?,
        amountRaw: String,
        unit: String,
        route: AdministrationRoute,
        takenAt: RecordedTime,
        status: DoseRecordStatus,
        notes: String,
    ) -> Unit,
    onAddDoseBatch: (List<BatchDoseDraft>) -> Unit,
    onCorrectDose: (DoseRecord, String, String, String, () -> Unit) -> Unit,
    onDeleteDose: (EntityId) -> Unit,
    onCreatePlan: (MedicationInstance, String, String, AdministrationRoute, String, PlanSchedule, String) -> Unit,
    onRevisePlan: (MedicationPlan, PlanStatus, String, String, AdministrationRoute, String, PlanSchedule?, String, () -> Unit) -> Unit,
    onLoadPlanRevisions: suspend (EntityId) -> List<PlanRevision>,
    onAddEffect: (EntityId?, ObservedEffectCategory, String, Int?, Int?, RecordedTime) -> Unit,
    onDeleteEffect: (EntityId) -> Unit,
    onAddHealth: (HealthRecordType, String, String, String?, String?, RecordedTime) -> Unit,
    onDeleteHealth: (EntityId) -> Unit,
    onNavigateToLibrary: () -> Unit,
) {
    val c = QLColors
    var subTab by remember { mutableStateOf(RecordSubTab.DOSES) }
    var composer by remember { mutableStateOf(RecordComposerMode.NONE) }
    var timelineFilter by remember { mutableStateOf(QuietTimelineFilter.ALL) }
    var correctingDoseId by remember { mutableStateOf<EntityId?>(null) }
    var revisingPlanId by remember { mutableStateOf<EntityId?>(null) }
    var expandedPlanRevs by remember { mutableStateOf<Map<EntityId, List<PlanRevision>>>(emptyMap()) }

    val scope = rememberCoroutineScope()
    val medById = remember(medications) { medications.associateBy { it.id } }
    val activeMedCount = remember(medications) { medications.count { it.status == MedicationStatus.ACTIVE } }
    val activePlanCount = remember(plans) { plans.count { it.status == PlanStatus.ACTIVE } }
    val validDoses = remember(doseRecords) { doseRecords.filter { it.status != DoseRecordStatus.CORRECTED } }
    val upcomingReminders = remember(plans, medications, doseRecords) {
        PlanScheduleEngine.computeUpcomingReminders(
            plans = plans,
            medications = medications,
            recentDoses = doseRecords,
            now = RecordedTime.now(),
            horizonHours = 48.0,
        )
    }
    val urgentReminders = remember(upcomingReminders) {
        upcomingReminders.filter { it.minutesUntil <= 360L }
    }

    val timelineItems = remember(
        doseRecords, pkObservations, effectRecords, healthRecords, pkCurves, medById, timelineFilter
    ) {
        val all = buildList {
            doseRecords.forEach { d ->
                val med = medById[d.medicationInstanceId]
                val medName = formatMedicationTitle(med)
                add(
                    TimelineRowModel(
                        key = "d-${d.id.value}",
                        filter = QuietTimelineFilter.DOSES,
                        millis = d.takenAt.epochMillis,
                        title = "$medName · ${d.route.zhLabel()}",
                        value = "${d.actualDose.value.raw} ${d.actualDose.unit}",
                        isRose = d.status == DoseRecordStatus.CORRECTED || d.status == DoseRecordStatus.NOT_TAKEN,
                        detail = listOfNotNull(d.status.zhLabel(), d.notes).joinToString(" · "),
                        deleteId = d.id,
                    )
                )
            }
            pkObservations.forEach { o ->
                val medName = medById[o.medicationInstanceId]?.displayName ?: "药物"
                add(
                    TimelineRowModel(
                        key = "o-${o.id.value}",
                        filter = QuietTimelineFilter.LAB,
                        millis = o.sampledAt.epochMillis,
                        title = "$medName · 血药化验",
                        value = "${o.concentration.value.raw} ${o.concentration.unit}",
                        detail = o.notes,
                    )
                )
            }
            pkCurves.forEach { k ->
                val medName = medById[k.medicationInstanceId]?.displayName ?: "药物"
                add(
                    TimelineRowModel(
                        key = "k-${k.id.value}",
                        filter = QuietTimelineFilter.LAB,
                        millis = k.generatedAt.epochMillis,
                        title = "$medName · ${k.confidenceBadge}",
                        value = "${fmtNum(k.cmax)} ${k.concentrationUnit}",
                        detail = "Tmax ${fmtNum(k.tmaxHours)} h · AUC ${fmtNum(k.aucWindow)}",
                    )
                )
            }
            effectRecords.forEach { e ->
                val medName = e.medicationInstanceId?.let { medById[it]?.displayName }
                add(
                    TimelineRowModel(
                        key = "e-${e.id.value}",
                        filter = QuietTimelineFilter.EFFECTS,
                        millis = e.observedAt.epochMillis,
                        title = e.description,
                        value = e.severity?.let { "${e.category.zhLabel()} $it/10" } ?: e.category.zhLabel(),
                        isRose = e.category == ObservedEffectCategory.ADVERSE || e.category == ObservedEffectCategory.WITHDRAWAL,
                        detail = listOfNotNull(
                            medName,
                            e.durationMinutes?.let { "持续 ${it} 分钟" },
                        ).joinToString(" · ").ifEmpty { null },
                        deleteId = e.id,
                    )
                )
            }
            healthRecords.forEach { h ->
                val valStr = listOfNotNull(h.value, h.unit).joinToString(" ")
                add(
                    TimelineRowModel(
                        key = "h-${h.id.value}",
                        filter = QuietTimelineFilter.HEALTH,
                        millis = h.measuredAt.epochMillis,
                        title = "${h.name} · ${h.recordType.zhLabel()}",
                        value = valStr,
                        detail = h.notes,
                        deleteId = h.id,
                    )
                )
            }
        }
        val filtered = if (timelineFilter == QuietTimelineFilter.ALL) all else all.filter { it.filter == timelineFilter }
        filtered.sortedByDescending { it.millis }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = bottomPadding,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Hero Plate
        item {
            QuietHeroPlate {
                val latest = validDoses.firstOrNull()
                val eyebrow = if (latest != null) {
                    val name = medById[latest.medicationInstanceId]?.displayName ?: "最近用药"
                    "最近 · $name"
                } else {
                    "用药记录"
                }
                Text(eyebrow, style = MaterialTheme.typography.labelMedium, color = c.inkSecondary)

                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = latest?.actualDose?.value?.raw ?: validDoses.size.toString(),
                        style = MaterialTheme.typography.displayLarge,
                        color = c.ink,
                    )
                    Text(
                        text = latest?.actualDose?.unit ?: "次",
                        style = MaterialTheme.typography.bodyLarge,
                        color = c.inkTertiary,
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                }

                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    QuietPill("活跃药物 $activeMedCount", highlighted = activeMedCount > 0)
                    QuietPill("进行中计划 $activePlanCount")
                    QuietPill("观察 ${effectRecords.size + healthRecords.size}")
                }

                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    QuietPrimaryButton(
                        text = if (composer == RecordComposerMode.DOSE) "收起" else "记一次用药",
                        onClick = {
                            if (medications.isEmpty() && catalogDrugs.isEmpty()) {
                                onNavigateToLibrary()
                            } else {
                                composer = if (composer == RecordComposerMode.DOSE) RecordComposerMode.NONE else RecordComposerMode.DOSE
                            }
                        },
                        enabled = enabled,
                    )
                    QuietTonalButton(
                        text = if (composer == RecordComposerMode.DOSE_BATCH) "收起" else "批量记录",
                        onClick = {
                            if (medications.isEmpty() && catalogDrugs.isEmpty()) {
                                onNavigateToLibrary()
                            } else {
                                composer = if (composer == RecordComposerMode.DOSE_BATCH) RecordComposerMode.NONE else RecordComposerMode.DOSE_BATCH
                            }
                        },
                        enabled = enabled,
                    )
                    QuietTonalButton(
                        text = if (composer == RecordComposerMode.EFFECT) "收起" else "药效",
                        onClick = {
                            composer = if (composer == RecordComposerMode.EFFECT) RecordComposerMode.NONE else RecordComposerMode.EFFECT
                        },
                        enabled = enabled,
                    )
                    QuietTonalButton(
                        text = if (composer == RecordComposerMode.HEALTH) "收起" else "检查",
                        onClick = {
                            composer = if (composer == RecordComposerMode.HEALTH) RecordComposerMode.NONE else RecordComposerMode.HEALTH
                        },
                        enabled = enabled,
                    )
                }
            }
        }

        // Inline Composers
        item {
            AnimatedVisibility(visible = composer != RecordComposerMode.NONE) {
                when (composer) {
                    RecordComposerMode.DOSE, RecordComposerMode.DOSE_BATCH -> DoseComposerPlate(
                        medications = medications,
                        catalogDrugs = catalogDrugs,
                        plans = plans,
                        initialBatchMode = composer == RecordComposerMode.DOSE_BATCH,
                        onModeSwitch = { isBatch ->
                            composer = if (isBatch) RecordComposerMode.DOSE_BATCH else RecordComposerMode.DOSE
                        },
                        onLoadCatalogPkProfiles = onLoadCatalogPkProfiles,
                        onSubmitPersonal = { med, planId, amount, unit, route, takenAt, status, notes ->
                            onAddDose(med, planId, amount, unit, route, takenAt, status, notes)
                            composer = RecordComposerMode.NONE
                        },
                        onSubmitCatalog = { drug, formulation, amount, unit, route, takenAt, status, notes ->
                            onAddDoseFromCatalog(drug, formulation, amount, unit, route, takenAt, status, notes)
                            composer = RecordComposerMode.NONE
                        },
                        onSubmitBatch = { drafts ->
                            onAddDoseBatch(drafts)
                            composer = RecordComposerMode.NONE
                        },
                    )

                    RecordComposerMode.PLAN -> PlanComposerPlate(
                        medications = medications,
                        doseRecords = doseRecords,
                        savedBodyWeightKg = savedBodyWeightKg,
                        onResolveProfile = onResolveProfile,
                        onSubmit = { med, amount, unit, route, summary, schedule, notes ->
                            onCreatePlan(med, amount, unit, route, summary, schedule, notes)
                            composer = RecordComposerMode.NONE
                        },
                    )

                    RecordComposerMode.EFFECT -> EffectComposerPlate(
                        medications = medications,
                        onSubmit = { medId, cat, desc, sev, dur, observedAt ->
                            onAddEffect(medId, cat, desc, sev, dur, observedAt)
                            composer = RecordComposerMode.NONE
                        },
                    )

                    RecordComposerMode.HEALTH -> HealthComposerPlate(
                        onSubmit = { type, name, value, unit, notes, measuredAt ->
                            onAddHealth(type, name, value, unit, notes, measuredAt)
                            composer = RecordComposerMode.NONE
                        },
                    )

                    RecordComposerMode.NONE -> Unit
                }
            }
        }

        // Sub-tab Connected Button Group
        item {
            QuietConnectedButtonGroup(
                options = RecordSubTab.entries,
                selected = subTab,
                labelOf = { it.label },
                onSelect = { subTab = it },
            )
        }

        when (subTab) {
            RecordSubTab.DOSES -> {
                if (urgentReminders.isNotEmpty()) {
                    item {
                        QuietUpcomingRemindersSection(
                            reminders = urgentReminders,
                            planReminderScheduler = planReminderScheduler,
                            enabled = enabled,
                            title = "即将应服",
                            maxItems = 3,
                            onQuickTake = { rem ->
                                val med = medById[rem.plan.medicationInstanceId] ?: return@QuietUpcomingRemindersSection
                                onAddDose(
                                    med,
                                    rem.plan.id,
                                    rem.occurrence.plannedDose.value.raw,
                                    rem.occurrence.plannedDose.unit,
                                    rem.occurrence.route,
                                    RecordedTime.now(),
                                    DoseRecordStatus.TAKEN,
                                    "计划提醒打卡（${rem.occurrence.scheduledAt.toLocalParts().formatTime()}）",
                                )
                            },
                        )
                    }
                }
                if (doseRecords.isEmpty()) {
                    item {
                        val hasAnyDrug = medications.isNotEmpty() || catalogDrugs.isNotEmpty()
                        QuietEmptyPlate(
                            title = if (!hasAnyDrug) "请先在药库添加或导入药物" else "暂无用药记录",
                            actionLabel = if (!hasAnyDrug) "前往药库" else "记一次用药",
                            onAction = {
                                if (!hasAnyDrug) onNavigateToLibrary()
                                else composer = RecordComposerMode.DOSE
                            },
                        )
                    }
                } else {
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            doseRecords.forEachIndexed { idx, record ->
                                val med = medById[record.medicationInstanceId]
                                val medTitle = formatMedicationTitle(med)
                                val isCorrected = record.status == DoseRecordStatus.CORRECTED
                                val isEditing = correctingDoseId == record.id
                                val takenText = record.takenAt.toLocalParts().formatShortDateTime()
                                QuietSegmentedRow(
                                    index = idx,
                                    count = doseRecords.size,
                                    title = "$medTitle · ${record.route.zhLabel()}",
                                    subtitle = "$takenText · ${record.planId?.let { "按计划" } ?: "临时用药"}",
                                    value = if (isCorrected) "已修正" else "${record.actualDose.value.raw} ${record.actualDose.unit}",
                                    valueColor = if (isCorrected) c.rose else c.inkBlue,
                                    detail = listOfNotNull(
                                        "${record.actualDose.value.raw} ${record.actualDose.unit} · ${record.status.zhLabel()} · 服药时间 $takenText",
                                        record.notes,
                                    ).joinToString("\n"),
                                    expandedContent = {
                                        if (!isCorrected) {
                                            if (!isEditing) {
                                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                    QuietTonalButton(
                                                        text = "修正剂量",
                                                        onClick = { correctingDoseId = record.id },
                                                    )
                                                    QuietDeleteButton(
                                                        onClick = { onDeleteDose(record.id) },
                                                    )
                                                }
                                            } else {
                                                var corrAmount by remember(record.id) { mutableStateOf(record.actualDose.value.raw) }
                                                var corrUnit by remember(record.id) { mutableStateOf(record.actualDose.unit) }
                                                var corrNotes by remember(record.id) { mutableStateOf(record.notes.orEmpty()) }
                                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                    QuietTextField(corrAmount, { corrAmount = it }, "修正剂量", Modifier.weight(1f))
                                                    QuietTextField(corrUnit, { corrUnit = it }, "单位", Modifier.weight(0.8f))
                                                }
                                                QuietTextField(corrNotes, { corrNotes = it }, "备注")
                                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                    QuietPrimaryButton(
                                                        text = "保存修正",
                                                        onClick = {
                                                            onCorrectDose(record, corrAmount, corrUnit, corrNotes) {
                                                                correctingDoseId = null
                                                            }
                                                        },
                                                        enabled = corrAmount.isNotBlank() && corrUnit.isNotBlank(),
                                                    )
                                                    QuietTonalButton(
                                                        text = "取消",
                                                        onClick = { correctingDoseId = null },
                                                    )
                                                }
                                            }
                                        } else {
                                            QuietDeleteButton(
                                                onClick = { onDeleteDose(record.id) },
                                            )
                                        }
                                    },
                                )
                            }
                        }
                    }
                }

                // Collapsible Audit Log Disclosure
                if (recentAudits.isNotEmpty()) {
                    item {
                        QuietSegmentedRow(
                            index = 0,
                            count = 1,
                            title = "操作审计",
                            value = "${recentAudits.size} 条",
                            valueColor = c.inkSecondary,
                            expandedContent = {
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    recentAudits.take(15).forEach { ev ->
                                        Text(
                                            text = "${ev.entityType} · ${ev.action}" +
                                                (ev.payload?.let { " · $it" } ?: ""),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = c.inkSecondary,
                                        )
                                    }
                                }
                            },
                        )
                    }
                }
            }

            RecordSubTab.PLANS -> {
                if (upcomingReminders.isNotEmpty() || !planReminderScheduler.isPermissionGranted()) {
                    item {
                        QuietUpcomingRemindersSection(
                            reminders = upcomingReminders,
                            planReminderScheduler = planReminderScheduler,
                            enabled = enabled,
                            title = "近期用药提醒",
                            maxItems = 6,
                            onQuickTake = { rem ->
                                val med = medById[rem.plan.medicationInstanceId] ?: return@QuietUpcomingRemindersSection
                                onAddDose(
                                    med,
                                    rem.plan.id,
                                    rem.occurrence.plannedDose.value.raw,
                                    rem.occurrence.plannedDose.unit,
                                    rem.occurrence.route,
                                    RecordedTime.now(),
                                    DoseRecordStatus.TAKEN,
                                    "计划提醒打卡（${rem.occurrence.scheduledAt.toLocalParts().formatTime()}）",
                                )
                            },
                        )
                    }
                }
                item {
                    QuietSectionHeading(
                        title = "用药计划",
                        trailing = {
                            QuietPill(
                                text = if (composer == RecordComposerMode.PLAN) "收起" else "+ 新建",
                                highlighted = composer != RecordComposerMode.PLAN,
                                onClick = {
                                    if (medications.isEmpty()) onNavigateToLibrary()
                                    else composer = if (composer == RecordComposerMode.PLAN) RecordComposerMode.NONE else RecordComposerMode.PLAN
                                },
                            )
                        },
                    )
                }

                if (plans.isEmpty()) {
                    item {
                        QuietEmptyPlate(
                            title = "暂无用药计划",
                            actionLabel = if (medications.isEmpty()) "前往药库" else "新建计划",
                            onAction = {
                                if (medications.isEmpty()) onNavigateToLibrary()
                                else composer = RecordComposerMode.PLAN
                            },
                        )
                    }
                } else {
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            plans.forEachIndexed { idx, plan ->
                                val med = medById[plan.medicationInstanceId]
                                val medName = med?.displayName ?: "未知药物"
                                val cur = plan.currentRevision
                                val effectiveSchedule = remember(cur) { PlanScheduleEngine.resolveEffectiveSchedule(cur) }
                                val isRevising = revisingPlanId == plan.id
                                val loadedRevs = expandedPlanRevs[plan.id]
                                var showProjection by remember(plan.id) { mutableStateOf(false) }
                                val nextReminder = remember(upcomingReminders, plan.id) {
                                    upcomingReminders.firstOrNull { it.plan.id == plan.id }
                                }
                                val planSubtitle = listOfNotNull(
                                    cur?.let { "${it.plannedDose.value.raw} ${it.plannedDose.unit} · ${it.route.zhLabel()}" },
                                    if (effectiveSchedule?.reminderEnabled == true) {
                                        nextReminder?.let { "下次 ${it.occurrence.scheduledAt.toLocalParts().formatShortDateTime()}" } ?: "提醒开"
                                    } else {
                                        "提醒关"
                                    },
                                ).joinToString(" · ")

                                QuietSegmentedRow(
                                    index = idx,
                                    count = plans.size,
                                    title = "$medName · ${cur?.scheduleSummary ?: "计划"}",
                                    subtitle = planSubtitle,
                                    value = "${plan.status.zhLabel()} · #${cur?.revisionNumber ?: 0}",
                                    valueColor = when (plan.status) {
                                        PlanStatus.ACTIVE -> c.inkBlue
                                        PlanStatus.PAUSED -> c.rose
                                        else -> c.inkSecondary
                                    },
                                    expandedContent = {
                                        Row(
                                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            if (med != null && cur != null && effectiveSchedule != null) {
                                                QuietTonalButton(
                                                    text = if (showProjection) "收起预估" else "曲线预估",
                                                    onClick = { showProjection = !showProjection },
                                                )
                                            }
                                            QuietTonalButton(
                                                text = if (isRevising) "取消修订" else "修订计划",
                                                onClick = { revisingPlanId = if (isRevising) null else plan.id },
                                            )
                                            QuietTonalButton(
                                                text = if (loadedRevs != null) "隐藏历史" else "版本历史",
                                                onClick = {
                                                    if (loadedRevs != null) {
                                                        expandedPlanRevs = expandedPlanRevs - plan.id
                                                    } else {
                                                        scope.launch {
                                                            val list = onLoadPlanRevisions(plan.id)
                                                            expandedPlanRevs = expandedPlanRevs + (plan.id to list)
                                                        }
                                                    }
                                                },
                                            )
                                        }

                                        if (showProjection && med != null && cur != null && effectiveSchedule != null) {
                                            QuietPlanProjectionCard(
                                                medication = med,
                                                plannedDoseRaw = cur.plannedDose.value.raw,
                                                plannedDoseUnit = cur.plannedDose.unit,
                                                route = cur.route,
                                                schedule = effectiveSchedule,
                                                historicalDoses = doseRecords,
                                                savedBodyWeightKg = savedBodyWeightKg,
                                                planId = plan.id,
                                                planStartAt = plan.startAt,
                                                onResolveProfile = onResolveProfile,
                                            )
                                        }

                                        if (isRevising) {
                                            var revStatus by remember(plan) { mutableStateOf(plan.status) }
                                            var revAmount by remember(plan) { mutableStateOf(cur?.plannedDose?.value?.raw.orEmpty()) }
                                            var revUnit by remember(plan) { mutableStateOf(cur?.plannedDose?.unit ?: "mg") }
                                            var revRoute by remember(plan) { mutableStateOf(cur?.route ?: AdministrationRoute.ORAL) }
                                            var revScheduleObj by remember(plan) {
                                                mutableStateOf(
                                                    effectiveSchedule ?: PlanSchedule(
                                                        type = PlanScheduleType.DAILY_TIMES,
                                                        dailyTimes = listOf(DailyClockTime(8, 0)),
                                                        reminderEnabled = true,
                                                    )
                                                )
                                            }
                                            var revSchedule by remember(plan) { mutableStateOf(cur?.scheduleSummary.orEmpty()) }
                                            var revNotes by remember(plan) { mutableStateOf(cur?.notes.orEmpty()) }

                                            QuietConnectedButtonGroup(
                                                options = PlanStatus.entries,
                                                selected = revStatus,
                                                labelOf = { it.zhLabel() },
                                                onSelect = { revStatus = it },
                                                inPlate = true,
                                            )
                                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                QuietTextField(revAmount, { revAmount = it }, "剂量", Modifier.weight(1f))
                                                QuietTextField(revUnit, { revUnit = it }, "单位", Modifier.weight(0.8f))
                                            }
                                            Row(
                                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            ) {
                                                AdministrationRoute.entries.forEach { r ->
                                                    QuietPill(r.zhLabel(), highlighted = revRoute == r, onClick = { revRoute = r })
                                                }
                                            }
                                            QuietPlanScheduleEditor(
                                                schedule = revScheduleObj,
                                                onScheduleChange = { revScheduleObj = it },
                                                onApplyDefaultSummary = { revSchedule = it },
                                            )
                                            QuietTextField(revSchedule, { revSchedule = it }, "频次方案说明")
                                            QuietTextField(revNotes, { revNotes = it }, "备注")
                                            QuietPrimaryButton(
                                                text = "保存新版本",
                                                onClick = {
                                                    val finalSummary = revSchedule.trim().ifEmpty { revScheduleObj.buildDefaultSummary() }
                                                    onRevisePlan(plan, revStatus, revAmount, revUnit, revRoute, finalSummary, revScheduleObj, revNotes) {
                                                        revisingPlanId = null
                                                        if (expandedPlanRevs.containsKey(plan.id)) {
                                                            scope.launch {
                                                                expandedPlanRevs = expandedPlanRevs + (plan.id to onLoadPlanRevisions(plan.id))
                                                            }
                                                        }
                                                    }
                                                },
                                                enabled = revAmount.isNotBlank() && revUnit.isNotBlank(),
                                            )
                                        }

                                        loadedRevs?.let { revs ->
                                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                                revs.forEach { r ->
                                                    Text(
                                                        text = "#${r.revisionNumber} · ${r.plannedDose.value.raw} ${r.plannedDose.unit} ${r.route.zhLabel()} · ${r.scheduleSummary}",
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = c.inkSecondary,
                                                    )
                                                }
                                            }
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
            }

            RecordSubTab.TIMELINE -> {
                item {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        QuietTimelineFilter.entries.forEach { f ->
                            QuietPill(f.label, highlighted = timelineFilter == f, onClick = { timelineFilter = f })
                        }
                    }
                }

                if (timelineItems.isEmpty()) {
                    item {
                        QuietEmptyPlate(title = "当前筛选下暂无时间轴条目")
                    }
                } else {
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            timelineItems.forEachIndexed { idx, row ->
                                val timeText = RecordedTime(row.millis, RecordedTime.now().zoneId)
                                    .toLocalParts()
                                    .formatShortDateTime()
                                QuietSegmentedRow(
                                    index = idx,
                                    count = timelineItems.size,
                                    title = row.title,
                                    subtitle = timeText,
                                    value = row.value,
                                    valueColor = if (row.isRose) c.rose else c.inkBlue,
                                    detail = row.detail,
                                    expandedContent = row.deleteId?.let { delId ->
                                        {
                                            QuietDeleteButton(
                                                onClick = {
                                                    when (row.filter) {
                                                        QuietTimelineFilter.DOSES -> onDeleteDose(delId)
                                                        QuietTimelineFilter.EFFECTS -> onDeleteEffect(delId)
                                                        QuietTimelineFilter.HEALTH -> onDeleteHealth(delId)
                                                        else -> Unit
                                                    }
                                                },
                                            )
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }

        item { Spacer(Modifier.height(12.dp)) }
    }
}

private enum class DoseDrugSource(val label: String) {
    PERSONAL("个人药物"),
    CATALOG("资料目录"),
}

private fun formatMedicationTitle(med: MedicationInstance?): String {
    if (med == null) return "未知药物"
    val form = med.dosageForm?.trim()?.takeIf { it.isNotEmpty() }
    return if (form != null && !med.displayName.contains(form, ignoreCase = true)) {
        "${med.displayName}（$form）"
    } else {
        med.displayName
    }
}

private data class FormulationChoice(
    val value: String,
    val displayLabel: String,
    val route: AdministrationRoute?,
)

private fun extractFormulationChoices(
    drug: CatalogDrug,
    profiles: List<PkParameterProfile>,
): List<FormulationChoice> {
    val seen = mutableSetOf<String>()
    val result = mutableListOf<FormulationChoice>()

    // Prefer actual PK profiles so every pill corresponds to a real pharmacokinetic release profile.
    if (profiles.isNotEmpty()) {
        val showPkHint = profiles.size > 1
        profiles.forEach { p ->
            val form = p.formulation?.trim()?.takeIf { it.isNotEmpty() } ?: p.route.zhLabel()
            if (seen.add("${p.route.name}|${form.lowercase()}")) {
                val hint = if (showPkHint) {
                    val tmax = p.nca.tmaxHours?.let { "Tmax ${fmtNum(it)}h" }
                    val hl = p.nca.halfLifeHours?.let { "t½ ${fmtNum(it)}h" }
                    listOfNotNull(tmax, hl).joinToString(" · ").takeIf { it.isNotEmpty() }
                } else {
                    null
                }
                val label = if (hint != null) "$form · $hint" else form
                result += FormulationChoice(value = form, displayLabel = label, route = p.route)
            }
        }
        return result
    }

    // Fallback when catalog drug has no PK profiles yet: strip parenthetical salt/CAS metadata before splitting.
    val cleaned = drug.dosageForm
        ?.replace(Regex("（[^）]*）"), "")
        ?.replace(Regex("\\([^)]*\\)"), "")
    cleaned
        ?.split("/", "、", ",", "，", "|")
        ?.map { it.trim() }
        ?.filter { it.isNotEmpty() }
        ?.forEach { form ->
            if (seen.add(form.lowercase())) {
                result += FormulationChoice(value = form, displayLabel = form, route = null)
            }
        }
    return result
}

private enum class DoseComposeStyle(val label: String) {
    SINGLE("单次记录"),
    BATCH("批量记录"),
}

@Composable
private fun DoseComposerPlate(
    medications: List<MedicationInstance>,
    catalogDrugs: List<CatalogDrug>,
    plans: List<MedicationPlan>,
    initialBatchMode: Boolean,
    onModeSwitch: (Boolean) -> Unit,
    onLoadCatalogPkProfiles: suspend (EntityId) -> List<PkParameterProfile>,
    onSubmitPersonal: (MedicationInstance, EntityId?, String, String, AdministrationRoute, RecordedTime, DoseRecordStatus, String) -> Unit,
    onSubmitCatalog: (CatalogDrug, String?, String, String, AdministrationRoute, RecordedTime, DoseRecordStatus, String) -> Unit,
    onSubmitBatch: (List<BatchDoseDraft>) -> Unit,
) {
    val c = QLColors
    val composeStyle = if (initialBatchMode) DoseComposeStyle.BATCH else DoseComposeStyle.SINGLE
    var drugSource by remember(medications.isEmpty(), catalogDrugs.isEmpty()) {
        mutableStateOf(
            if (medications.isEmpty() && catalogDrugs.isNotEmpty()) DoseDrugSource.CATALOG else DoseDrugSource.PERSONAL
        )
    }
    var selectedMedId by remember { mutableStateOf(medications.firstOrNull()?.id) }
    var selectedPlanId by remember { mutableStateOf<EntityId?>(null) }

    var catalogQuery by remember { mutableStateOf("") }
    var selectedCatalogId by remember { mutableStateOf(catalogDrugs.firstOrNull()?.id) }
    var catalogProfiles by remember { mutableStateOf<List<PkParameterProfile>>(emptyList()) }
    var formulationText by remember { mutableStateOf("") }

    var amount by remember { mutableStateOf("") }
    var unit by remember { mutableStateOf("mg") }
    var route by remember { mutableStateOf(AdministrationRoute.ORAL) }
    var resolvedTakenAt by remember { mutableStateOf<RecordedTime?>(RecordedTime.now()) }
    var status by remember { mutableStateOf(DoseRecordStatus.TAKEN) }
    var notes by remember { mutableStateOf("") }

    // Batch-mode queue & repeat backfill controls
    var queuedItems by remember { mutableStateOf<List<BatchDoseDraft>>(emptyList()) }
    var repeatCount by remember { mutableStateOf(1) }
    var repeatIntervalHours by remember { mutableStateOf(24) }
    var repeatBackwards by remember { mutableStateOf(true) }
    var batchNotice by remember { mutableStateOf<String?>(null) }

    val medById = remember(medications) { medications.associateBy { it.id } }
    val allActivePlans = remember(plans) { plans.filter { it.status == PlanStatus.ACTIVE && it.currentRevision != null } }
    val selectedMed = medications.firstOrNull { it.id == selectedMedId } ?: medications.firstOrNull()
    val filteredCatalog = remember(catalogDrugs, catalogQuery) {
        val q = catalogQuery.trim().lowercase()
        if (q.isEmpty()) catalogDrugs
        else catalogDrugs.filter { d ->
            d.displayName.lowercase().contains(q) ||
                d.genericName.lowercase().contains(q) ||
                (d.casNumber?.lowercase()?.contains(q) == true) ||
                d.aliases.any { it.alias.lowercase().contains(q) }
        }
    }
    val selectedCatalog = filteredCatalog.firstOrNull { it.id == selectedCatalogId } ?: filteredCatalog.firstOrNull()
    val formulationChoices = remember(selectedCatalog, catalogProfiles) {
        if (selectedCatalog == null) emptyList() else extractFormulationChoices(selectedCatalog, catalogProfiles)
    }

    LaunchedEffect(selectedCatalog?.id, drugSource) {
        if (drugSource == DoseDrugSource.CATALOG && selectedCatalog != null) {
            val loaded = onLoadCatalogPkProfiles(selectedCatalog.id)
            catalogProfiles = loaded
            val choices = extractFormulationChoices(selectedCatalog, loaded)
            if (choices.isNotEmpty()) {
                val first = choices.first()
                formulationText = first.value
                first.route?.let { route = it }
            } else {
                formulationText = selectedCatalog.dosageForm.orEmpty()
                loaded.firstOrNull()?.route?.let { route = it }
            }
        }
    }

    val activePlans = remember(plans, selectedMed) {
        if (selectedMed == null) emptyList()
        else plans.filter { it.medicationInstanceId == selectedMed.id && it.status == PlanStatus.ACTIVE }
    }

    QuietPlate {
        Text(
            text = if (composeStyle == DoseComposeStyle.BATCH) "批量记录用药" else "记录用药",
            style = MaterialTheme.typography.titleLarge,
            color = c.ink,
        )

        QuietConnectedButtonGroup(
            options = DoseComposeStyle.entries,
            selected = composeStyle,
            labelOf = { it.label },
            onSelect = { onModeSwitch(it == DoseComposeStyle.BATCH) },
            inPlate = true,
        )

        if (composeStyle == DoseComposeStyle.BATCH && allActivePlans.isNotEmpty()) {
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                QuietPill(
                    text = "+ 填入进行中计划 (${allActivePlans.size})",
                    highlighted = true,
                    onClick = {
                        val anchor = resolvedTakenAt ?: RecordedTime.now()
                        val added = allActivePlans.mapNotNull { plan ->
                            val rev = plan.currentRevision ?: return@mapNotNull null
                            val med = medById[plan.medicationInstanceId] ?: return@mapNotNull null
                            BatchDoseDraft(
                                localKey = EntityId.random().value,
                                target = BatchDoseTarget.Personal(med, plan.id),
                                displayTitle = formatMedicationTitle(med),
                                amountRaw = rev.plannedDose.value.raw,
                                unit = rev.plannedDose.unit,
                                route = rev.route,
                                takenAt = anchor,
                                status = DoseRecordStatus.TAKEN,
                                notes = rev.notes.orEmpty(),
                            )
                        }
                        if (added.isNotEmpty()) {
                            queuedItems = queuedItems + added
                            batchNotice = "已从进行中计划填入 ${added.size} 条"
                        }
                    },
                )
            }
        }

        if (catalogDrugs.isNotEmpty()) {
            QuietConnectedButtonGroup(
                options = DoseDrugSource.entries,
                selected = drugSource,
                labelOf = { it.label },
                onSelect = { drugSource = it },
                inPlate = true,
            )
        }

        if (drugSource == DoseDrugSource.PERSONAL) {
            if (medications.isEmpty()) {
                Text("暂无个人药物，可切换到上方「资料目录」直接记录", style = MaterialTheme.typography.bodySmall, color = c.inkSecondary)
            } else {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    medications.forEach { med ->
                        QuietPill(
                            text = formatMedicationTitle(med),
                            highlighted = selectedMed?.id == med.id,
                            onClick = {
                                selectedMedId = med.id
                                selectedPlanId = null
                            },
                        )
                    }
                }
            }
            if (activePlans.isNotEmpty()) {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    activePlans.forEach { p ->
                        val rev = p.currentRevision
                        QuietPill(
                            text = rev?.let { "计划 ${it.plannedDose.value.raw}${it.plannedDose.unit}" } ?: "关联计划",
                            highlighted = selectedPlanId == p.id,
                            rose = selectedPlanId != p.id,
                            onClick = {
                                if (selectedPlanId == p.id) {
                                    selectedPlanId = null
                                } else {
                                    selectedPlanId = p.id
                                    if (rev != null) {
                                        amount = rev.plannedDose.value.raw
                                        unit = rev.plannedDose.unit
                                        route = rev.route
                                    }
                                }
                            },
                        )
                    }
                }
            }
        } else {
            if (catalogDrugs.size > 6) {
                QuietTextField(
                    value = catalogQuery,
                    onValueChange = { catalogQuery = it },
                    label = "搜索目录药物（名称 / 通用名 / CAS）",
                )
            }
            if (filteredCatalog.isEmpty()) {
                Text("无匹配的目录药物", style = MaterialTheme.typography.bodySmall, color = c.inkSecondary)
            } else {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    filteredCatalog.take(20).forEach { drug ->
                        QuietPill(
                            text = drug.displayName,
                            highlighted = selectedCatalog?.id == drug.id,
                            onClick = { selectedCatalogId = drug.id },
                        )
                    }
                }
            }

            if (selectedCatalog != null) {
                if (formulationChoices.isNotEmpty()) {
                    Text(
                        text = if (formulationChoices.size > 1) {
                            "片剂种类 / 剂型（含 ${formulationChoices.size} 组独立 PK 曲线）"
                        } else {
                            "片剂种类 / 剂型"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = c.inkSecondary,
                    )
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        formulationChoices.forEach { choice ->
                            val isChosen = formulationText.trim().equals(choice.value, ignoreCase = true)
                            QuietPill(
                                text = choice.displayLabel,
                                highlighted = isChosen,
                                onClick = {
                                    formulationText = choice.value
                                    choice.route?.let { route = it }
                                },
                            )
                        }
                    }
                }
                QuietTextField(
                    value = formulationText,
                    onValueChange = { formulationText = it },
                    label = "片剂种类 / 剂型（可选，如 速释片 / 缓释片）",
                )
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            QuietTextField(amount, { amount = it; batchNotice = null }, "实际剂量", Modifier.weight(1f))
            QuietTextField(unit, { unit = it }, "单位", Modifier.weight(0.75f))
        }

        QuietDateTimePicker(
            title = if (composeStyle == DoseComposeStyle.BATCH) "基准服药时间" else "服药时间",
            onTimeChange = { resolvedTakenAt = it },
        )

        if (composeStyle == DoseComposeStyle.BATCH) {
            Text("连续补录 / 重复次数", style = MaterialTheme.typography.labelMedium, color = c.inkSecondary)
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                listOf(1, 2, 3, 5, 7).forEach { cnt ->
                    QuietPill(
                        text = if (cnt == 1) "单条" else "×$cnt 次",
                        highlighted = repeatCount == cnt,
                        onClick = { repeatCount = cnt },
                    )
                }
            }
            if (repeatCount > 1) {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    listOf(6, 8, 12, 24).forEach { hrs ->
                        QuietPill(
                            text = "每 ${hrs}h",
                            highlighted = repeatIntervalHours == hrs,
                            onClick = { repeatIntervalHours = hrs },
                        )
                    }
                    QuietPill(
                        text = if (repeatBackwards) "向过去补录" else "向后排入",
                        rose = !repeatBackwards,
                        highlighted = repeatBackwards,
                        onClick = { repeatBackwards = !repeatBackwards },
                    )
                }
                resolvedTakenAt?.let { base ->
                    val stepMs = repeatIntervalHours * 3_600_000L
                    val edgeMillis = if (repeatBackwards) {
                        base.epochMillis - (repeatCount - 1) * stepMs
                    } else {
                        base.epochMillis + (repeatCount - 1) * stepMs
                    }
                    val startLabel = RecordedTime(minOf(base.epochMillis, edgeMillis), base.zoneId).toLocalParts().formatShortDateTime()
                    val endLabel = RecordedTime(maxOf(base.epochMillis, edgeMillis), base.zoneId).toLocalParts().formatShortDateTime()
                    Text(
                        text = "将展开为 $repeatCount 条：$startLabel → $endLabel（每 ${repeatIntervalHours}h）",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.inkSecondary,
                    )
                }
            }
        }

        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            AdministrationRoute.entries.forEach { r ->
                QuietPill(r.zhLabel(), highlighted = route == r, onClick = { route = r })
            }
        }
        QuietConnectedButtonGroup(
            options = listOf(DoseRecordStatus.TAKEN, DoseRecordStatus.NOT_TAKEN, DoseRecordStatus.UNKNOWN),
            selected = status,
            labelOf = { it.zhLabel() },
            onSelect = { status = it },
            inPlate = true,
        )
        QuietTextField(notes, { notes = it }, "备注（可选）")

        val canPrepareItem = amount.isNotBlank() && unit.isNotBlank() && resolvedTakenAt != null &&
            ((drugSource == DoseDrugSource.PERSONAL && selectedMed != null) ||
                (drugSource == DoseDrugSource.CATALOG && selectedCatalog != null))

        if (composeStyle == DoseComposeStyle.SINGLE) {
            QuietPrimaryButton(
                text = "保存记录",
                onClick = {
                    val takenAt = resolvedTakenAt ?: return@QuietPrimaryButton
                    if (drugSource == DoseDrugSource.PERSONAL) {
                        val med = selectedMed ?: return@QuietPrimaryButton
                        onSubmitPersonal(med, selectedPlanId, amount, unit, route, takenAt, status, notes)
                    } else {
                        val drug = selectedCatalog ?: return@QuietPrimaryButton
                        val form = formulationText.trim().ifBlank { null }
                        onSubmitCatalog(drug, form, amount, unit, route, takenAt, status, notes)
                    }
                },
                enabled = canPrepareItem,
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            QuietTonalButton(
                text = if (repeatCount > 1) "+ 展开加入清单（$repeatCount 条）" else "+ 加入待保存清单",
                onClick = {
                    val takenAt = resolvedTakenAt ?: return@QuietTonalButton
                    val validAmount = runCatching { DecimalAmount(amount.trim()) }.getOrElse {
                        batchNotice = "剂量格式无效，请输入有效数字"
                        return@QuietTonalButton
                    }
                    val (target, title) = if (drugSource == DoseDrugSource.PERSONAL) {
                        val med = selectedMed ?: return@QuietTonalButton
                        BatchDoseTarget.Personal(med, selectedPlanId) to formatMedicationTitle(med)
                    } else {
                        val drug = selectedCatalog ?: return@QuietTonalButton
                        val form = formulationText.trim().ifBlank { null }
                        val label = if (form != null && !drug.displayName.contains(form, ignoreCase = true)) {
                            "${drug.displayName}（$form）"
                        } else {
                            drug.displayName
                        }
                        BatchDoseTarget.Catalog(drug, form) to label
                    }

                    val generated = expandBatchDoseDrafts(
                        target = target,
                        displayTitle = title,
                        amount = validAmount,
                        unit = unit,
                        route = route,
                        anchorTakenAt = takenAt,
                        status = status,
                        notes = notes,
                        repeatCount = repeatCount,
                        intervalHours = repeatIntervalHours,
                        backwards = repeatBackwards,
                    )

                    queuedItems = queuedItems + generated
                    batchNotice = "已加入 ${generated.size} 条，共待保存 ${queuedItems.size} 条"
                },
                enabled = canPrepareItem,
                modifier = Modifier.fillMaxWidth(),
            )

            batchNotice?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = c.inkBlue)
            }

            if (queuedItems.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "待保存清单（${queuedItems.size} 条）",
                        style = MaterialTheme.typography.labelMedium,
                        color = c.inkSecondary,
                    )
                    QuietDeleteButton(
                        text = "清空清单",
                        onClick = {
                            queuedItems = emptyList()
                            batchNotice = null
                        },
                    )
                }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    queuedItems.forEach { item ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${item.displayTitle} · ${item.amountRaw} ${item.unit}",
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = c.ink,
                                )
                                Text(
                                    text = "${item.takenAt.toLocalParts().formatShortDateTime()} · ${item.route.zhLabel()} · ${item.status.zhLabel()}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = c.inkTertiary,
                                )
                            }
                            QuietDeleteButton(
                                text = "移除",
                                onClick = {
                                    queuedItems = queuedItems.filterNot { it.localKey == item.localKey }
                                },
                            )
                        }
                    }
                }

                QuietPrimaryButton(
                    text = "批量保存（${queuedItems.size} 条）",
                    onClick = { onSubmitBatch(queuedItems) },
                    enabled = queuedItems.isNotEmpty(),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun PlanComposerPlate(
    medications: List<MedicationInstance>,
    doseRecords: List<DoseRecord>,
    savedBodyWeightKg: Double?,
    onResolveProfile: suspend (MedicationInstance, AdministrationRoute) -> PkParameterProfile?,
    onSubmit: (MedicationInstance, String, String, AdministrationRoute, String, PlanSchedule, String) -> Unit,
) {
    var selectedMedId by remember { mutableStateOf(medications.firstOrNull()?.id) }
    var amount by remember { mutableStateOf("") }
    var unit by remember { mutableStateOf("mg") }
    var route by remember { mutableStateOf(AdministrationRoute.ORAL) }
    var scheduleObj by remember {
        mutableStateOf(
            PlanSchedule(
                type = PlanScheduleType.DAILY_TIMES,
                dailyTimes = listOf(DailyClockTime(8, 0)),
                intervalDays = 1,
                reminderEnabled = true,
            )
        )
    }
    var schedule by remember { mutableStateOf(scheduleObj.buildDefaultSummary()) }
    var notes by remember { mutableStateOf("") }
    var showPreview by remember { mutableStateOf(true) }
    val selectedMed = medications.firstOrNull { it.id == selectedMedId } ?: medications.firstOrNull()

    QuietPlate {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("新建计划", style = MaterialTheme.typography.titleLarge, color = QLColors.ink)
            QuietPill(
                text = if (showPreview) "隐藏预估" else "曲线预估",
                highlighted = showPreview,
                onClick = { showPreview = !showPreview },
            )
        }
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            medications.forEach { med ->
                QuietPill(med.displayName, highlighted = selectedMed?.id == med.id, onClick = { selectedMedId = med.id })
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            QuietTextField(amount, { amount = it }, "计划剂量", Modifier.weight(1f))
            QuietTextField(unit, { unit = it }, "单位", Modifier.weight(0.75f))
        }
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            AdministrationRoute.entries.forEach { r ->
                QuietPill(r.zhLabel(), highlighted = route == r, onClick = { route = r })
            }
        }
        QuietPlanScheduleEditor(
            schedule = scheduleObj,
            onScheduleChange = { scheduleObj = it },
            onApplyDefaultSummary = { schedule = it },
        )
        QuietTextField(schedule, { schedule = it }, "频次方案说明（自动生成，可微调）")
        QuietTextField(notes, { notes = it }, "备注（可选）")

        if (showPreview && selectedMed != null) {
            QuietPlanProjectionCard(
                medication = selectedMed,
                plannedDoseRaw = amount,
                plannedDoseUnit = unit,
                route = route,
                schedule = scheduleObj,
                historicalDoses = doseRecords,
                savedBodyWeightKg = savedBodyWeightKg,
                onResolveProfile = onResolveProfile,
            )
        }

        QuietPrimaryButton(
            text = "创建计划",
            onClick = {
                val med = selectedMed ?: return@QuietPrimaryButton
                val finalSummary = schedule.trim().ifEmpty { scheduleObj.buildDefaultSummary() }
                onSubmit(med, amount, unit, route, finalSummary, scheduleObj, notes)
            },
            enabled = selectedMed != null && amount.isNotBlank() && unit.isNotBlank(),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun EffectComposerPlate(
    medications: List<MedicationInstance>,
    onSubmit: (EntityId?, ObservedEffectCategory, String, Int?, Int?, RecordedTime) -> Unit,
) {
    var medId by remember { mutableStateOf<EntityId?>(null) }
    var category by remember { mutableStateOf(ObservedEffectCategory.SUBJECTIVE) }
    var desc by remember { mutableStateOf("") }
    var severity by remember { mutableStateOf("") }
    var duration by remember { mutableStateOf("") }
    var observedAt by remember { mutableStateOf<RecordedTime?>(RecordedTime.now()) }

    QuietPlate {
        Text("药效观察", style = MaterialTheme.typography.titleLarge, color = QLColors.ink)
        if (medications.isNotEmpty()) {
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                medications.forEach { med ->
                    QuietPill(
                        text = med.displayName,
                        highlighted = medId == med.id,
                        onClick = { medId = if (medId == med.id) null else med.id },
                    )
                }
            }
        }
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            ObservedEffectCategory.entries.forEach { cat ->
                QuietPill(cat.zhLabel(), highlighted = category == cat, onClick = { category = cat })
            }
        }
        QuietTextField(desc, { desc = it }, "观察描述")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            QuietTextField(severity, { severity = it }, "强度 1–10", Modifier.weight(1f))
            QuietTextField(duration, { duration = it }, "持续（分钟）", Modifier.weight(1f))
        }
        QuietDateTimePicker(
            title = "观察时间",
            onTimeChange = { observedAt = it },
        )
        QuietPrimaryButton(
            text = "保存观察",
            onClick = {
                val ts = observedAt ?: return@QuietPrimaryButton
                onSubmit(
                    medId,
                    category,
                    desc.trim(),
                    severity.trim().toIntOrNull()?.coerceIn(1, 10),
                    duration.trim().toIntOrNull()?.takeIf { it > 0 },
                    ts,
                )
            },
            enabled = desc.isNotBlank() && observedAt != null,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun HealthComposerPlate(
    onSubmit: (HealthRecordType, String, String, String?, String?, RecordedTime) -> Unit,
) {
    var type by remember { mutableStateOf(HealthRecordType.LAB) }
    var name by remember { mutableStateOf("") }
    var value by remember { mutableStateOf("") }
    var unit by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf("") }
    var measuredAt by remember { mutableStateOf<RecordedTime?>(RecordedTime.now()) }

    QuietPlate {
        Text("检查与体征", style = MaterialTheme.typography.titleLarge, color = QLColors.ink)
        QuietConnectedButtonGroup(
            options = HealthRecordType.entries,
            selected = type,
            labelOf = { it.zhLabel() },
            onSelect = { type = it },
            inPlate = true,
        )
        QuietTextField(name, { name = it }, "指标名称")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            QuietTextField(value, { value = it }, "数值", Modifier.weight(1f))
            QuietTextField(unit, { unit = it }, "单位", Modifier.weight(0.8f))
        }
        QuietDateTimePicker(
            title = "测量时间",
            onTimeChange = { measuredAt = it },
        )
        QuietTextField(notes, { notes = it }, "备注（可选）")
        QuietPrimaryButton(
            text = "保存检查",
            onClick = {
                val ts = measuredAt ?: return@QuietPrimaryButton
                onSubmit(type, name.trim(), value.trim(), unit.trim().ifBlank { null }, notes.trim().ifBlank { null }, ts)
            },
            enabled = name.isNotBlank() && value.isNotBlank() && measuredAt != null,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

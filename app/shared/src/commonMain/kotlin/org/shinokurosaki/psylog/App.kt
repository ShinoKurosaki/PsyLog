package org.shinokurosaki.psylog

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.shinokurosaki.psylog.core.common.DecimalAmount
import org.shinokurosaki.psylog.core.common.EntityId
import org.shinokurosaki.psylog.core.common.RecordedTime
import org.shinokurosaki.psylog.core.common.toLocalParts
import org.shinokurosaki.psylog.core.data.PsyLogDataContainer
import org.shinokurosaki.psylog.core.domain.model.AuditEvent
import org.shinokurosaki.psylog.core.domain.model.CatalogDrug
import org.shinokurosaki.psylog.core.domain.model.DoseRecord
import org.shinokurosaki.psylog.core.domain.model.DoseRecordStatus
import org.shinokurosaki.psylog.core.domain.model.EffectRecord
import org.shinokurosaki.psylog.core.domain.model.HealthRecord
import org.shinokurosaki.psylog.core.domain.model.HealthRecordType
import org.shinokurosaki.psylog.core.domain.model.MedicationInstance
import org.shinokurosaki.psylog.core.domain.model.MedicationPlan
import org.shinokurosaki.psylog.core.domain.model.MedicationStatus
import org.shinokurosaki.psylog.core.domain.model.PkCurveSnapshot
import org.shinokurosaki.psylog.core.domain.model.PkObservation
import org.shinokurosaki.psylog.core.domain.model.Quantity
import org.shinokurosaki.psylog.core.domain.model.Report
import org.shinokurosaki.psylog.core.domain.model.ReportExportFormat
import org.shinokurosaki.psylog.core.security.AppLockManager
import org.shinokurosaki.psylog.core.security.InMemoryAppLockStore
import org.shinokurosaki.psylog.engine.pk.PlanScheduleEngine
import org.shinokurosaki.psylog.engine.report.ReportExporter
import org.shinokurosaki.psylog.engine.report.ReportPrivacyScanner
import org.shinokurosaki.psylog.engine.report.ReportReferenceParser
import org.shinokurosaki.psylog.engine.report.ReportSnapshotBuilder
import org.shinokurosaki.psylog.engine.report.ReportSnapshotManifest
import org.shinokurosaki.psylog.integration.backup.DataIntegrityChecker
import org.shinokurosaki.psylog.integration.backup.LocalBackupManager
import org.shinokurosaki.psylog.integration.drugcatalog.BundledCatalogSeedLoader
import org.shinokurosaki.psylog.integration.drugcatalog.CatalogUpdateConfig
import org.shinokurosaki.psylog.integration.drugcatalog.CatalogUpdateResult
import org.shinokurosaki.psylog.integration.drugcatalog.DrugCatalogJsonImporter
import org.shinokurosaki.psylog.integration.drugcatalog.GitHubCatalogUpdater
import org.shinokurosaki.psylog.integration.importexport.DoseCsvExporterImporter
import org.shinokurosaki.psylog.integration.importexport.PersonalJsonExporterImporter
import org.shinokurosaki.psylog.ui.DataScreen
import org.shinokurosaki.psylog.ui.LibraryScreen
import org.shinokurosaki.psylog.ui.PkCurveScreen
import org.shinokurosaki.psylog.ui.RecordHubScreen
import org.shinokurosaki.psylog.ui.ReportsScreen
import org.shinokurosaki.psylog.ui.persistBatchDoseDrafts
import org.shinokurosaki.psylog.ui.zhLabel
import org.shinokurosaki.psylog.ui.theme.QLColors
import org.shinokurosaki.psylog.ui.theme.QuietFloatingNavPill
import org.shinokurosaki.psylog.ui.theme.QuietHeroPlate
import org.shinokurosaki.psylog.ui.theme.QuietLedgerTheme
import org.shinokurosaki.psylog.ui.theme.QuietNavTab
import org.shinokurosaki.psylog.ui.theme.QuietPill
import org.shinokurosaki.psylog.ui.theme.QuietPrimaryButton
import org.shinokurosaki.psylog.ui.theme.QuietTabIcon
import org.shinokurosaki.psylog.ui.theme.QuietTextField
import org.shinokurosaki.psylog.ui.theme.QuietThemeMode

@Composable
@Preview
fun App(
    dataContainer: PsyLogDataContainer? = null,
    catalogUpdateConfigStore: CatalogUpdateConfigStore = remember { InMemoryCatalogUpdateConfigStore() },
    nativeFilePicker: NativeFilePicker = NoOpNativeFilePicker,
    appLockManager: AppLockManager = remember { AppLockManager(InMemoryAppLockStore()) },
    planReminderScheduler: PlanReminderScheduler = NoOpPlanReminderScheduler,
) {
    val systemDark = isSystemInDarkTheme()
    var themeMode by remember {
        mutableStateOf(if (systemDark) QuietThemeMode.DARK else QuietThemeMode.LIGHT)
    }

    QuietLedgerTheme(mode = themeMode) {
        val c = QLColors
        var appLockEnabled by remember(appLockManager) { mutableStateOf(appLockManager.isLockEnabled()) }
        var isLocked by remember(appLockManager) { mutableStateOf(appLockManager.isLockEnabled()) }

        if (isLocked) {
            QuietAppUnlockScreen(
                onVerify = { candidate ->
                    if (appLockManager.verify(candidate)) {
                        isLocked = false
                        true
                    } else {
                        false
                    }
                },
            )
            return@QuietLedgerTheme
        }

        val masterKeyInfo = remember(dataContainer) {
            dataContainer?.fieldEncryptor?.describeKeyStore()
        }
        var selectedTab by remember { mutableStateOf(QuietNavTab.RECORDS) }
        var searchQuery by remember { mutableStateOf("") }
        var catalogDrugs by remember { mutableStateOf<List<CatalogDrug>>(emptyList()) }
        var medications by remember { mutableStateOf<List<MedicationInstance>>(emptyList()) }
        var plans by remember { mutableStateOf<List<MedicationPlan>>(emptyList()) }
        var doseRecords by remember { mutableStateOf<List<DoseRecord>>(emptyList()) }
        var pkObservations by remember { mutableStateOf<List<PkObservation>>(emptyList()) }
        var effectRecords by remember { mutableStateOf<List<EffectRecord>>(emptyList()) }
        var healthRecords by remember { mutableStateOf<List<HealthRecord>>(emptyList()) }
        var pkCurves by remember { mutableStateOf<List<PkCurveSnapshot>>(emptyList()) }
        var reports by remember { mutableStateOf<List<Report>>(emptyList()) }
        var recentAudits by remember { mutableStateOf<List<AuditEvent>>(emptyList()) }
        var toastMessage by remember { mutableStateOf<String?>(null) }
        var updateConfig by remember(catalogUpdateConfigStore) {
            mutableStateOf(catalogUpdateConfigStore.load())
        }
        var isCheckingCatalogUpdate by remember { mutableStateOf(false) }
        var catalogUpdateStatus by remember { mutableStateOf<String?>(null) }
        val scope = rememberCoroutineScope()

        LaunchedEffect(toastMessage) {
            if (toastMessage != null) {
                delay(2800)
                toastMessage = null
            }
        }

        // Sync platform OS medication reminders whenever plans, medications, or logged doses change.
        LaunchedEffect(plans, medications, doseRecords, planReminderScheduler) {
            val upcoming = PlanScheduleEngine.computeUpcomingReminders(
                plans = plans,
                medications = medications,
                recentDoses = doseRecords,
                now = RecordedTime.now(),
                horizonHours = 72.0,
            )
            val scheduledItems = upcoming.map { rem ->
                val occ = rem.occurrence
                ScheduledReminderItem(
                    idKey = "${occ.planId.value}:${occ.scheduledAt.epochMillis}",
                    planId = occ.planId.value,
                    medicationName = rem.medicationName,
                    doseLabel = "${occ.plannedDose.value.raw} ${occ.plannedDose.unit}",
                    routeLabel = occ.route.zhLabel(),
                    triggerAtEpochMillis = occ.triggerAtEpochMillis,
                    scheduledTimeLabel = occ.scheduledAt.toLocalParts().formatTime(),
                )
            }
            planReminderScheduler.syncReminders(scheduledItems)
        }

        val importer = remember(dataContainer) {
            dataContainer?.let { DrugCatalogJsonImporter(it.drugCatalogRepository, it.pkProfileRepository) }
        }
        val githubUpdater = remember(dataContainer, importer) {
            if (dataContainer != null && importer != null) {
                GitHubCatalogUpdater(
                    importer = importer,
                    repository = dataContainer.drugCatalogRepository,
                    pkProfileRepository = dataContainer.pkProfileRepository,
                )
            } else {
                null
            }
        }
        val snapshotBuilder = remember(dataContainer) {
            dataContainer?.let {
                ReportSnapshotBuilder(
                    medicationRepository = it.medicationRepository,
                    medicationPlanRepository = it.medicationPlanRepository,
                    doseRecordRepository = it.doseRecordRepository,
                    attachmentRepository = it.attachmentRepository,
                    effectRecordRepository = it.effectRecordRepository,
                    healthRecordRepository = it.healthRecordRepository,
                    pkCurveRepository = it.pkCurveRepository,
                )
            }
        }
        val personalTransfer = remember(dataContainer) {
            dataContainer?.let {
                PersonalJsonExporterImporter(
                    medicationRepository = it.medicationRepository,
                    medicationPlanRepository = it.medicationPlanRepository,
                    doseRecordRepository = it.doseRecordRepository,
                    pkProfileRepository = it.pkProfileRepository,
                    pkObservationRepository = it.pkObservationRepository,
                    pkCurveRepository = it.pkCurveRepository,
                    effectRecordRepository = it.effectRecordRepository,
                    healthRecordRepository = it.healthRecordRepository,
                    reportRepository = it.reportRepository,
                )
            }
        }
        val doseCsvHelper = remember(dataContainer) {
            dataContainer?.let { DoseCsvExporterImporter(it.medicationRepository, it.doseRecordRepository) }
        }
        val backupManager = remember(dataContainer, personalTransfer) {
            if (dataContainer != null && personalTransfer != null) {
                LocalBackupManager(personalTransfer, dataContainer.drugCatalogRepository, dataContainer.pkProfileRepository)
            } else {
                null
            }
        }
        val integrityChecker = remember(dataContainer) {
            dataContainer?.let {
                DataIntegrityChecker(
                    drugCatalogRepository = it.drugCatalogRepository,
                    medicationRepository = it.medicationRepository,
                    medicationPlanRepository = it.medicationPlanRepository,
                    doseRecordRepository = it.doseRecordRepository,
                    pkObservationRepository = it.pkObservationRepository,
                    pkCurveRepository = it.pkCurveRepository,
                    effectRecordRepository = it.effectRecordRepository,
                    healthRecordRepository = it.healthRecordRepository,
                    reportRepository = it.reportRepository,
                )
            }
        }

        suspend fun reloadCatalog(query: String = searchQuery) {
            if (dataContainer == null) return
            catalogDrugs = if (query.isBlank()) {
                dataContainer.drugCatalogRepository.getAll()
            } else {
                dataContainer.drugCatalogRepository.search(query)
            }
        }

        suspend fun reloadAll() {
            if (dataContainer == null) return
            reloadCatalog(searchQuery)
            medications = dataContainer.medicationRepository.getAll()
            plans = dataContainer.medicationPlanRepository.getAll()
            doseRecords = dataContainer.doseRecordRepository.getAll()
            pkObservations = dataContainer.pkObservationRepository.getAll()
            effectRecords = dataContainer.effectRecordRepository.getAll()
            healthRecords = dataContainer.healthRecordRepository.getAll()
            pkCurves = dataContainer.pkCurveRepository.getAll()
            reports = dataContainer.reportRepository.getAll()
            recentAudits = dataContainer.auditRepository.getRecent(limit = 50)
        }

        fun fallbackManifest(report: Report): ReportSnapshotManifest {
            val now = RecordedTime.now()
            return ReportSnapshotManifest(
                reportId = report.id.value,
                reportTitle = report.title,
                visibility = report.visibility.name,
                generatedAtEpochMillis = now.epochMillis,
                generatedAtZoneId = now.zoneId,
                references = emptyList(),
            )
        }

        suspend fun runGitHubCatalogCheck(
            config: CatalogUpdateConfig,
            force: Boolean,
            silentOnFailure: Boolean,
        ) {
            val updater = githubUpdater ?: return
            if (config.repoOrUrl.isBlank()) {
                if (!silentOnFailure) catalogUpdateStatus = "请先填写 GitHub 仓库或 JSON 链接"
                return
            }
            isCheckingCatalogUpdate = true
            try {
                when (val result = updater.checkAndUpdate(config.repoOrUrl, config.lastEtag, force = force)) {
                    is CatalogUpdateResult.Updated -> {
                        val updatedCfg = config.copy(lastEtag = result.etag)
                        updateConfig = updatedCfg
                        catalogUpdateConfigStore.save(updatedCfg)
                        reloadAll()
                        val verTag = result.sourceVersion?.let { " v$it" }.orEmpty()
                        val msg = "已更新药库$verTag（${result.importedCount} 条，PK ${result.importedPkProfileCount} 条）"
                        catalogUpdateStatus = msg
                        toastMessage = msg
                    }
                    is CatalogUpdateResult.AlreadyUpToDate -> {
                        if (result.etag != null && result.etag != config.lastEtag) {
                            val updatedCfg = config.copy(lastEtag = result.etag)
                            updateConfig = updatedCfg
                            catalogUpdateConfigStore.save(updatedCfg)
                        }
                        val verTag = result.currentVersion?.let { " v$it" }.orEmpty()
                        catalogUpdateStatus = "已是最新$verTag"
                        if (!silentOnFailure) toastMessage = "药库已是最新$verTag"
                    }
                    is CatalogUpdateResult.EmptyRemote -> {
                        if (!silentOnFailure) {
                            catalogUpdateStatus = "远端词条为空"
                            toastMessage = "远端 bundled_catalog.json 暂无词条"
                        }
                    }
                    is CatalogUpdateResult.Failed -> {
                        if (!silentOnFailure) {
                            catalogUpdateStatus = result.reason
                            toastMessage = result.reason
                        }
                    }
                }
            } finally {
                isCheckingCatalogUpdate = false
            }
        }

        LaunchedEffect(dataContainer) {
            if (dataContainer != null && importer != null) {
                val seedLoader = BundledCatalogSeedLoader(
                    importer = importer,
                    repository = dataContainer.drugCatalogRepository,
                    pkProfileRepository = dataContainer.pkProfileRepository,
                )
                seedLoader.loadBundledJsonIfNewer(loadBundledCatalogResource())
            }
            reloadAll()
            // Local-first: run optional GitHub catalog update silently in background after local UI is ready.
            if (dataContainer != null && updateConfig.autoCheckOnLaunch && updateConfig.repoOrUrl.isNotBlank()) {
                launch {
                    runGitHubCatalogCheck(
                        config = updateConfig,
                        force = false,
                        silentOnFailure = true,
                    )
                }
            }
        }

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(c.canvas)
                .safeDrawingPadding(),
        ) {
            val isWide = maxWidth >= 760.dp

            Row(modifier = Modifier.fillMaxSize()) {
                if (isWide) {
                    DesktopQuietSidebar(
                        selected = selectedTab,
                        themeMode = themeMode,
                        onSelect = { selectedTab = it },
                        onCycleTheme = { themeMode = themeMode.next() },
                    )
                }

                Box(
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    Column(
                        modifier = Modifier
                            .widthIn(max = 820.dp)
                            .fillMaxSize()
                            .padding(horizontal = 16.dp),
                    ) {
                        // Quiet Top Bar: brand/page title left + at most 1 quiet control right
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 14.dp, bottom = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                verticalAlignment = Alignment.Bottom,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Text(
                                    text = selectedTab.label,
                                    style = MaterialTheme.typography.displaySmall,
                                    color = c.ink,
                                )
                                if (!isWide) {
                                    Text(
                                        text = "PsyLog",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = c.inkTertiary,
                                        modifier = Modifier.padding(bottom = 5.dp),
                                    )
                                }
                            }
                            if (!isWide) {
                                QuietPill(
                                    text = themeMode.label,
                                    onClick = { themeMode = themeMode.next() },
                                )
                            }
                        }

                        val contentBottomPadding = PaddingValues(bottom = if (isWide) 24.dp else 96.dp)
                        val savedWeightKg = remember(healthRecords) {
                            healthRecords
                                .filter { rec ->
                                    val normalized = rec.name.trim().lowercase()
                                    rec.recordType == HealthRecordType.VITAL &&
                                        (normalized == "体重" || normalized == "weight" || normalized == "body_weight")
                                }
                                .maxByOrNull { it.measuredAt.epochMillis }
                                ?.value
                                ?.trim()
                                ?.toDoubleOrNull()
                                ?.takeIf { it > 0.0 }
                        }

                        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                            when (selectedTab) {
                                QuietNavTab.RECORDS -> RecordHubScreen(
                                    medications = medications,
                                    catalogDrugs = catalogDrugs,
                                    plans = plans,
                                    doseRecords = doseRecords,
                                    pkObservations = pkObservations,
                                    effectRecords = effectRecords,
                                    healthRecords = healthRecords,
                                    pkCurves = pkCurves,
                                    recentAudits = recentAudits,
                                    savedBodyWeightKg = savedWeightKg,
                                    planReminderScheduler = planReminderScheduler,
                                    enabled = dataContainer != null,
                                    bottomPadding = contentBottomPadding,
                                    onLoadCatalogPkProfiles = { drugId ->
                                        dataContainer?.pkProfileRepository?.getCatalogProfiles(drugId).orEmpty()
                                    },
                                    onResolveProfile = { med, route ->
                                        dataContainer?.pkProfileRepository?.resolveEffectiveProfile(
                                            medicationInstanceId = med.id,
                                            catalogDrugId = med.catalogDrugId,
                                            route = route,
                                            formulation = med.dosageForm,
                                        )
                                    },
                                    onAddDose = { med, planId, amountRaw, unit, route, takenAt, status, notes ->
                                        if (dataContainer == null) return@RecordHubScreen
                                        val dose = runCatching {
                                            Quantity(DecimalAmount(amountRaw.trim()), unit.trim())
                                        }.getOrElse {
                                            toastMessage = "剂量格式无效"
                                            return@RecordHubScreen
                                        }
                                        scope.launch {
                                            dataContainer.doseRecordRepository.insert(
                                                DoseRecord(
                                                    id = EntityId.random(),
                                                    medicationInstanceId = med.id,
                                                    planId = planId,
                                                    actualDose = dose,
                                                    route = route,
                                                    takenAt = takenAt,
                                                    recordedAt = RecordedTime.now(),
                                                    status = status,
                                                    notes = notes.trim().ifBlank { null },
                                                )
                                            )
                                            reloadAll()
                                            toastMessage = "已记录用药"
                                        }
                                    },
                                    onAddDoseFromCatalog = { catalogDrug, formulation, amountRaw, unit, route, takenAt, status, notes ->
                                        if (dataContainer == null) return@RecordHubScreen
                                        val dose = runCatching {
                                            Quantity(DecimalAmount(amountRaw.trim()), unit.trim())
                                        }.getOrElse {
                                            toastMessage = "剂量格式无效"
                                            return@RecordHubScreen
                                        }
                                        scope.launch {
                                            val normalizedForm = formulation?.trim()?.ifBlank { null }
                                            val effectiveForm = normalizedForm ?: catalogDrug.dosageForm?.trim()?.ifBlank { null }
                                            val existing = dataContainer.medicationRepository.getAll().firstOrNull { m ->
                                                m.catalogDrugId == catalogDrug.id &&
                                                    m.dosageForm?.trim()?.lowercase() == effectiveForm?.lowercase()
                                            }
                                            val targetMed = existing ?: run {
                                                val display = if (normalizedForm != null && !catalogDrug.displayName.contains(normalizedForm, ignoreCase = true)) {
                                                    "${catalogDrug.displayName}（$normalizedForm）"
                                                } else {
                                                    catalogDrug.displayName
                                                }
                                                val created = MedicationInstance(
                                                    id = EntityId.random(),
                                                    catalogDrugId = catalogDrug.id,
                                                    displayName = display,
                                                    ingredientSnapshot = catalogDrug.genericName,
                                                    strengthSnapshot = null,
                                                    dosageForm = effectiveForm,
                                                    createdAt = RecordedTime.now(),
                                                    status = MedicationStatus.ACTIVE,
                                                )
                                                dataContainer.medicationRepository.insert(created)
                                                created
                                            }
                                            dataContainer.doseRecordRepository.insert(
                                                DoseRecord(
                                                    id = EntityId.random(),
                                                    medicationInstanceId = targetMed.id,
                                                    planId = null,
                                                    actualDose = dose,
                                                    route = route,
                                                    takenAt = takenAt,
                                                    recordedAt = RecordedTime.now(),
                                                    status = status,
                                                    notes = notes.trim().ifBlank { null },
                                                )
                                            )
                                            reloadAll()
                                            toastMessage = "已记录 ${targetMed.displayName}"
                                        }
                                    },
                                    onAddDoseBatch = { drafts ->
                                        if (dataContainer == null || drafts.isEmpty()) return@RecordHubScreen
                                        scope.launch {
                                            val result = persistBatchDoseDrafts(dataContainer, drafts)
                                            result.onSuccess { count ->
                                                reloadAll()
                                                toastMessage = "已批量记录 $count 条用药"
                                            }.onFailure { err ->
                                                toastMessage = err.message ?: "批量记录失败"
                                            }
                                        }
                                    },
                                    onCorrectDose = { original, amountRaw, unit, notes, onDone ->
                                        if (dataContainer == null) return@RecordHubScreen
                                        val dose = runCatching {
                                            Quantity(DecimalAmount(amountRaw.trim()), unit.trim())
                                        }.getOrElse {
                                            toastMessage = "剂量格式无效"
                                            return@RecordHubScreen
                                        }
                                        scope.launch {
                                            dataContainer.doseRecordRepository.correct(
                                                original.id,
                                                original.copy(
                                                    id = EntityId.random(),
                                                    actualDose = dose,
                                                    recordedAt = RecordedTime.now(),
                                                    status = DoseRecordStatus.TAKEN,
                                                    notes = notes.trim().ifBlank { null },
                                                ),
                                            )
                                            reloadAll()
                                            toastMessage = "已修正并写入审计"
                                            onDone()
                                        }
                                    },
                                    onDeleteDose = { doseId ->
                                        if (dataContainer == null) return@RecordHubScreen
                                        scope.launch {
                                            dataContainer.doseRecordRepository.delete(doseId)
                                            reloadAll()
                                            toastMessage = "已删除用药记录"
                                        }
                                    },
                                    onCreatePlan = { med, amountRaw, unit, route, scheduleSummary, scheduleObj, notes ->
                                        if (dataContainer == null) return@RecordHubScreen
                                        val dose = runCatching {
                                            Quantity(DecimalAmount(amountRaw.trim()), unit.trim())
                                        }.getOrElse {
                                            toastMessage = "剂量格式无效"
                                            return@RecordHubScreen
                                        }
                                        if (scheduleObj.reminderEnabled && !planReminderScheduler.isPermissionGranted()) {
                                            planReminderScheduler.requestPermissionIfNeeded()
                                        }
                                        scope.launch {
                                            dataContainer.medicationPlanRepository.createPlan(
                                                medicationInstanceId = med.id,
                                                plannedDose = dose,
                                                route = route,
                                                scheduleSummary = scheduleSummary.trim(),
                                                schedule = scheduleObj,
                                                notes = notes.trim().ifBlank { null },
                                            )
                                            reloadAll()
                                            toastMessage = if (scheduleObj.reminderEnabled) "计划已创建并开启提醒" else "计划已创建"
                                        }
                                    },
                                    onRevisePlan = { plan, newStatus, amountRaw, unit, route, scheduleSummary, scheduleObj, notes, onDone ->
                                        if (dataContainer == null) return@RecordHubScreen
                                        val dose = runCatching {
                                            Quantity(DecimalAmount(amountRaw.trim()), unit.trim())
                                        }.getOrElse {
                                            toastMessage = "剂量格式无效"
                                            return@RecordHubScreen
                                        }
                                        if (scheduleObj?.reminderEnabled == true && !planReminderScheduler.isPermissionGranted()) {
                                            planReminderScheduler.requestPermissionIfNeeded()
                                        }
                                        scope.launch {
                                            val rev = dataContainer.medicationPlanRepository.revisePlan(
                                                planId = plan.id,
                                                status = newStatus,
                                                plannedDose = dose,
                                                route = route,
                                                scheduleSummary = scheduleSummary.trim(),
                                                schedule = scheduleObj,
                                                notes = notes.trim().ifBlank { null },
                                            )
                                            reloadAll()
                                            toastMessage = "已保存计划 #${rev.revisionNumber}"
                                            onDone()
                                        }
                                    },
                                    onLoadPlanRevisions = { planId ->
                                        dataContainer?.medicationPlanRepository?.getRevisions(planId).orEmpty()
                                    },
                                    onAddEffect = { medId, cat, desc, sev, dur, observedAt ->
                                        if (dataContainer == null) return@RecordHubScreen
                                        scope.launch {
                                            dataContainer.effectRecordRepository.insert(
                                                EffectRecord(
                                                    id = EntityId.random(),
                                                    medicationInstanceId = medId,
                                                    observedAt = observedAt,
                                                    durationMinutes = dur,
                                                    category = cat,
                                                    description = desc,
                                                    severity = sev,
                                                )
                                            )
                                            reloadAll()
                                            toastMessage = "已保存药效观察"
                                        }
                                    },
                                    onDeleteEffect = { id ->
                                        if (dataContainer == null) return@RecordHubScreen
                                        scope.launch {
                                            dataContainer.effectRecordRepository.delete(id)
                                            reloadAll()
                                            toastMessage = "已删除观察"
                                        }
                                    },
                                    onAddHealth = { type, name, value, unit, notes, measuredAt ->
                                        if (dataContainer == null) return@RecordHubScreen
                                        scope.launch {
                                            dataContainer.healthRecordRepository.insert(
                                                HealthRecord(
                                                    id = EntityId.random(),
                                                    recordType = type,
                                                    name = name,
                                                    value = value,
                                                    unit = unit,
                                                    measuredAt = measuredAt,
                                                    notes = notes,
                                                )
                                            )
                                            reloadAll()
                                            toastMessage = "已保存检查记录"
                                        }
                                    },
                                    onDeleteHealth = { id ->
                                        if (dataContainer == null) return@RecordHubScreen
                                        scope.launch {
                                            dataContainer.healthRecordRepository.delete(id)
                                            reloadAll()
                                            toastMessage = "已删除检查记录"
                                        }
                                    },
                                    onNavigateToLibrary = { selectedTab = QuietNavTab.LIBRARY },
                                )

                                QuietNavTab.CURVE -> {
                                    PkCurveScreen(
                                        medications = medications,
                                        catalogDrugs = catalogDrugs,
                                        plans = plans,
                                        doseRecords = doseRecords,
                                        pkObservations = pkObservations,
                                        effectRecords = effectRecords,
                                        savedBodyWeightKg = savedWeightKg,
                                        enabled = dataContainer != null,
                                        bottomPadding = contentBottomPadding,
                                        onResolveProfile = { med, route ->
                                            dataContainer?.pkProfileRepository?.resolveEffectiveProfile(
                                                medicationInstanceId = med.id,
                                                catalogDrugId = med.catalogDrugId,
                                                route = route,
                                                formulation = med.dosageForm,
                                            )
                                        },
                                        onSaveUserProfile = { profile ->
                                            val active = dataContainer ?: return@PkCurveScreen
                                            active.pkProfileRepository.upsertUserProfile(profile)
                                            reloadAll()
                                            toastMessage = "已保存个体化 PK 参数"
                                        },
                                        onSaveBodyWeight = { weightKg ->
                                            val active = dataContainer ?: return@PkCurveScreen
                                            val formatted = if (weightKg == weightKg.toLong().toDouble()) {
                                                weightKg.toLong().toString()
                                            } else {
                                                (kotlin.math.round(weightKg * 10.0) / 10.0).toString()
                                            }
                                            active.healthRecordRepository.insert(
                                                HealthRecord(
                                                    id = EntityId.random(),
                                                    recordType = HealthRecordType.VITAL,
                                                    name = "体重",
                                                    value = formatted,
                                                    unit = "kg",
                                                    measuredAt = RecordedTime.now(),
                                                    notes = "用于 PK 异速缩放",
                                                )
                                            )
                                            reloadAll()
                                            toastMessage = "已保存体重 $formatted kg"
                                        },
                                        onAddObservation = { med, valueRaw, unit, sampledAt, notes ->
                                            val active = dataContainer ?: return@PkCurveScreen
                                            val conc = runCatching {
                                                Quantity(DecimalAmount(valueRaw.trim()), unit.trim())
                                            }.getOrElse {
                                                toastMessage = "浓度格式无效"
                                                return@PkCurveScreen
                                            }
                                            active.pkObservationRepository.insert(
                                                PkObservation(
                                                    id = EntityId.random(),
                                                    medicationInstanceId = med.id,
                                                    concentration = conc,
                                                    sampledAt = sampledAt,
                                                    notes = notes.trim().ifBlank { null },
                                                )
                                            )
                                            reloadAll()
                                            toastMessage = "已录入化验浓度"
                                        },
                                        onDeleteObservation = { obsId ->
                                            val active = dataContainer ?: return@PkCurveScreen
                                            active.pkObservationRepository.delete(obsId)
                                            reloadAll()
                                            toastMessage = "已删除化验点"
                                        },
                                        onSaveCurveSnapshot = { snapshot ->
                                            val active = dataContainer ?: return@PkCurveScreen
                                            active.pkCurveRepository.insert(snapshot)
                                            reloadAll()
                                            toastMessage = "已保存曲线快照"
                                        },
                                        onNavigateToLibrary = { selectedTab = QuietNavTab.LIBRARY },
                                        onNavigateToRecords = { selectedTab = QuietNavTab.RECORDS },
                                    )
                                }

                                QuietNavTab.LIBRARY -> LibraryScreen(
                                    medications = medications,
                                    catalogDrugs = catalogDrugs,
                                    searchQuery = searchQuery,
                                    enabled = dataContainer != null,
                                    bottomPadding = contentBottomPadding,
                                    nativeFilePicker = nativeFilePicker,
                                    onSearchQueryChange = { q ->
                                        searchQuery = q
                                        scope.launch { reloadCatalog(q) }
                                    },
                                    onAddMedication = { displayName, strengthRaw, unit, dosageFormOverride, linkedCatalog ->
                                        if (dataContainer == null) return@LibraryScreen
                                        val strength = if (strengthRaw.isNotBlank() && unit.isNotBlank()) {
                                            runCatching {
                                                Quantity(DecimalAmount(strengthRaw.trim()), unit.trim())
                                            }.getOrElse {
                                                toastMessage = "规格格式无效"
                                                return@LibraryScreen
                                            }
                                        } else {
                                            null
                                        }
                                        scope.launch {
                                            val resolvedForm = dosageFormOverride?.trim()?.ifBlank { null }
                                                ?: linkedCatalog?.dosageForm?.trim()?.ifBlank { null }
                                            dataContainer.medicationRepository.insert(
                                                MedicationInstance(
                                                    id = EntityId.random(),
                                                    catalogDrugId = linkedCatalog?.id,
                                                    displayName = displayName.trim(),
                                                    ingredientSnapshot = linkedCatalog?.genericName,
                                                    strengthSnapshot = strength,
                                                    dosageForm = resolvedForm,
                                                    createdAt = RecordedTime.now(),
                                                    status = MedicationStatus.ACTIVE,
                                                )
                                            )
                                            reloadAll()
                                            toastMessage = "已添加个人药物"
                                        }
                                    },
                                    onUpdateMedicationStatus = { med, newStatus ->
                                        if (dataContainer == null) return@LibraryScreen
                                        scope.launch {
                                            dataContainer.medicationRepository.update(med.copy(status = newStatus))
                                            reloadAll()
                                            toastMessage = "状态已更新"
                                        }
                                    },
                                    onSaveCatalogDrug = { drug, onSaved ->
                                        if (dataContainer == null) return@LibraryScreen
                                        scope.launch {
                                            dataContainer.drugCatalogRepository.upsert(drug)
                                            reloadAll()
                                            val saved = dataContainer.drugCatalogRepository.getById(drug.id) ?: drug
                                            toastMessage = "词条已保存"
                                            onSaved(saved)
                                        }
                                    },
                                    onDeleteCatalogDrug = { id, onDeleted ->
                                        if (dataContainer == null) return@LibraryScreen
                                        scope.launch {
                                            dataContainer.drugCatalogRepository.delete(id)
                                            reloadAll()
                                            toastMessage = "已删除词条"
                                            onDeleted()
                                        }
                                    },
                                    onLoadSchemaTemplate = { importer?.schemaTemplateJson().orEmpty() },
                                    onImportCatalogJson = { rawJson, onCompleted ->
                                        val activeImporter = importer ?: return@LibraryScreen
                                        scope.launch {
                                            val report = activeImporter.importJson(rawJson)
                                            reloadAll()
                                            toastMessage = if (report.errors.isEmpty()) {
                                                "已导入 ${report.importedCount} 条词条"
                                            } else {
                                                "导入 ${report.importedCount} 条，含 ${report.errors.size} 项错误"
                                            }
                                            if (report.importedCount > 0 && report.errors.isEmpty()) onCompleted()
                                        }
                                    },
                                    onResolveUserPkProfile = { med, route ->
                                        dataContainer?.pkProfileRepository?.resolveEffectiveProfile(
                                            medicationInstanceId = med.id,
                                            catalogDrugId = med.catalogDrugId,
                                            route = route,
                                            formulation = med.dosageForm,
                                        )
                                    },
                                    onSaveUserPkProfile = { profile ->
                                        val active = dataContainer ?: return@LibraryScreen
                                        active.pkProfileRepository.upsertUserProfile(profile)
                                        reloadAll()
                                        toastMessage = "已保存个人 PK 参数"
                                    },
                                    onLoadCatalogPkProfiles = { drugId ->
                                        dataContainer?.pkProfileRepository?.getCatalogProfiles(drugId).orEmpty()
                                    },
                                    onSaveCatalogPkProfile = { profile ->
                                        val active = dataContainer ?: return@LibraryScreen
                                        active.pkProfileRepository.upsertCatalogProfile(profile)
                                        reloadAll()
                                        toastMessage = "已保存目录 PK 参数"
                                    },
                                    catalogUpdateConfig = updateConfig,
                                    isCheckingCatalogUpdate = isCheckingCatalogUpdate,
                                    catalogUpdateStatus = catalogUpdateStatus,
                                    onSaveCatalogUpdateConfig = { newConfig ->
                                        val sanitized = newConfig.copy(
                                            repoOrUrl = newConfig.repoOrUrl.trim(),
                                            lastEtag = if (newConfig.repoOrUrl.trim() != updateConfig.repoOrUrl.trim()) {
                                                null
                                            } else {
                                                newConfig.lastEtag
                                            },
                                        )
                                        updateConfig = sanitized
                                        catalogUpdateConfigStore.save(sanitized)
                                        toastMessage = "已保存更新源设置"
                                    },
                                    onCheckGitHubCatalogUpdate = { repoOrUrl, autoCheck ->
                                        val nextCfg = updateConfig.copy(
                                            repoOrUrl = repoOrUrl.trim(),
                                            autoCheckOnLaunch = autoCheck,
                                            lastEtag = if (repoOrUrl.trim() != updateConfig.repoOrUrl.trim()) {
                                                null
                                            } else {
                                                updateConfig.lastEtag
                                            },
                                        )
                                        updateConfig = nextCfg
                                        catalogUpdateConfigStore.save(nextCfg)
                                        scope.launch {
                                            runGitHubCatalogCheck(
                                                config = nextCfg,
                                                force = false,
                                                silentOnFailure = false,
                                            )
                                        }
                                    },
                                )

                                QuietNavTab.REPORTS -> ReportsScreen(
                                    reports = reports,
                                    medications = medications,
                                    plans = plans,
                                    doseRecords = doseRecords,
                                    effectRecords = effectRecords,
                                    healthRecords = healthRecords,
                                    pkCurves = pkCurves,
                                    enabled = dataContainer != null,
                                    bottomPadding = contentBottomPadding,
                                    nativeFilePicker = nativeFilePicker,
                                    onLoadRevisions = { id -> dataContainer?.reportRepository?.getRevisions(id).orEmpty() },
                                    onSaveRevision = { report, markdown ->
                                        val active = dataContainer ?: return@ReportsScreen null
                                        val builder = snapshotBuilder ?: return@ReportsScreen null
                                        val built = builder.buildSnapshot(report, markdown)
                                        val saved = active.reportRepository.saveDraft(
                                            report = report,
                                            markdownContent = markdown,
                                            snapshotManifest = built.manifestJson,
                                            references = built.references,
                                        )
                                        reloadAll()
                                        toastMessage = "已保存版本 #${saved.revisionNumber}"
                                        saved
                                    },
                                    onInspectRevision = { report, rev ->
                                        val blocks = ReportReferenceParser.parseBlocks(rev.markdownContent)
                                        val manifest = rev.snapshotManifest?.let { snapshotBuilder?.decodeManifest(it) }
                                            ?: fallbackManifest(report)
                                        blocks to ReportPrivacyScanner.scan(report, rev.markdownContent, manifest)
                                    },
                                    onExportRevision = { report, rev, format ->
                                        val active = dataContainer ?: return@ReportsScreen null
                                        val manifest = rev.snapshotManifest?.let { snapshotBuilder?.decodeManifest(it) }
                                            ?: fallbackManifest(report)
                                        val exported = when (format) {
                                            ReportExportFormat.MARKDOWN -> ReportExporter.exportStandaloneMarkdown(report, rev, manifest)
                                            ReportExportFormat.JSON -> ReportExporter.exportJsonPackage(report, rev, manifest)
                                        }
                                        active.reportRepository.recordExport(report.id, rev.id, format)
                                        reloadAll()
                                        toastMessage = "已导出 $format"
                                        exported
                                    },
                                )

                                QuietNavTab.DATA -> DataScreen(
                                    totalPersonalRecords = medications.size + plans.size + doseRecords.size +
                                        pkObservations.size + effectRecords.size + healthRecords.size + pkCurves.size + reports.size,
                                    catalogCount = catalogDrugs.size,
                                    enabled = dataContainer != null,
                                    bottomPadding = contentBottomPadding,
                                    nativeFilePicker = nativeFilePicker,
                                    masterKeyInfo = masterKeyInfo,
                                    isAppLockEnabled = appLockEnabled,
                                    onSetAppPasscode = { currentPin, newPin ->
                                        if (appLockEnabled && !appLockManager.verify(currentPin.orEmpty())) {
                                            "当前口令不正确"
                                        } else {
                                            appLockManager.setPasscode(newPin)
                                            appLockEnabled = true
                                            toastMessage = "应用锁已启用"
                                            null
                                        }
                                    },
                                    onDisableAppLock = { currentPin ->
                                        if (appLockManager.disableLock(currentPin)) {
                                            appLockEnabled = false
                                            toastMessage = "应用锁已关闭"
                                            null
                                        } else {
                                            "当前口令不正确"
                                        }
                                    },
                                    onLockNow = { isLocked = true },
                                    onRunIntegrityCheck = { integrityChecker?.runCheck() },
                                    onExportDoseCsv = { doseCsvHelper?.exportCsv().orEmpty() },
                                    onImportDoseCsv = { csv ->
                                        val helper = doseCsvHelper ?: return@DataScreen "不可用"
                                        val res = helper.importCsv(csv)
                                        reloadAll()
                                        toastMessage = "导入 ${res.importedCount} 条，跳过 ${res.skippedDuplicates} 条"
                                        "导入 ${res.importedCount} 条（新增药物 ${res.createdMedicationsCount}，跳过重复 ${res.skippedDuplicates}）"
                                    },
                                    onCreateBackup = { includeCat, passphrase ->
                                        val mgr = backupManager ?: return@DataScreen null
                                        val created = mgr.createBackupSnapshot(includeCat, passphrase)
                                        toastMessage = if (created.encrypted) "已生成 AES-256-GCM 加密备份" else "已生成 SHA-256 校验备份"
                                        Triple(created.envelope.payloadSha256, created.backupJson, created.encrypted)
                                    },
                                    onVerifyBackup = { raw, passphrase ->
                                        backupManager?.verifyBackupIntegrity(raw, passphrase)
                                    },
                                    onRestoreBackup = { raw, passphrase ->
                                        val mgr = backupManager ?: return@DataScreen "不可用"
                                        val res = mgr.restoreBackupSnapshot(raw, passphrase)
                                        reloadAll()
                                        if (!res.verified) {
                                            toastMessage = "校验失败，已中止恢复"
                                            res.errors.joinToString("；")
                                        } else {
                                            val p = res.personalImportReport
                                            toastMessage = "恢复完成"
                                            "恢复目录 ${res.catalogImportedCount} 条，个人记录 ${p?.totalImported ?: 0} 条（跳过重复 ${p?.skippedDuplicates ?: 0}）"
                                        }
                                    },
                                    onClearAllData = { includeCat ->
                                        val active = dataContainer ?: return@DataScreen
                                        active.clearAllData(includeCatalog = includeCat)
                                        if (includeCat) {
                                            val resetCfg = updateConfig.copy(lastEtag = null)
                                            updateConfig = resetCfg
                                            catalogUpdateConfigStore.save(resetCfg)
                                            catalogUpdateStatus = null
                                        }
                                        reloadAll()
                                        toastMessage = if (includeCat) "已清空全部本地数据与药库" else "已清空全部个人记录"
                                    },
                                )
                            }
                        }
                    }

                    // Quiet Floating Toast Pill
                    toastMessage?.let { msg ->
                        Surface(
                            shape = CircleShape,
                            color = c.ink,
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = if (isWide) 24.dp else 92.dp),
                        ) {
                            Text(
                                text = msg,
                                style = MaterialTheme.typography.labelMedium,
                                color = c.canvas,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp),
                            )
                        }
                    }

                    // Floating Navigation Pill (Mobile / Narrow width)
                    if (!isWide) {
                        QuietFloatingNavPill(
                            selected = selectedTab,
                            onSelect = { selectedTab = it },
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = 14.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DesktopQuietSidebar(
    selected: QuietNavTab,
    themeMode: QuietThemeMode,
    onSelect: (QuietNavTab) -> Unit,
    onCycleTheme: () -> Unit,
) {
    val c = QLColors
    Column(
        modifier = Modifier
            .width(196.dp)
            .fillMaxHeight()
            .background(c.plate)
            .padding(horizontal = 14.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = "PsyLog",
                style = MaterialTheme.typography.titleLarge,
                color = c.ink,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            )
            Spacer(Modifier.height(8.dp))
            QuietNavTab.entries.forEach { tab ->
                val active = tab == selected
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(CircleShape)
                        .background(if (active) c.inkBlueSoft else Color.Transparent)
                        .clickable { onSelect(tab) }
                        .padding(horizontal = 14.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    QuietTabIcon(tab = tab, tint = if (active) c.inkBlue else c.inkSecondary)
                    Text(
                        text = tab.label,
                        style = MaterialTheme.typography.bodyLarge,
                        color = if (active) c.inkBlue else c.inkSecondary,
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("外观", style = MaterialTheme.typography.bodySmall, color = c.inkTertiary)
            QuietPill(text = themeMode.label, onClick = onCycleTheme)
        }
    }
}

@Composable
private fun QuietAppUnlockScreen(
    onVerify: (String) -> Boolean,
) {
    val c = QLColors
    var candidate by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(c.canvas)
            .safeDrawingPadding()
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        QuietHeroPlate(modifier = Modifier.widthIn(max = 420.dp)) {
            Text("PsyLog · 已锁定", style = MaterialTheme.typography.labelMedium, color = c.inkSecondary)
            Text("输入口令解锁", style = MaterialTheme.typography.displaySmall, color = c.ink)
            QuietTextField(
                value = candidate,
                onValueChange = {
                    candidate = it
                    errorMsg = null
                },
                label = "应用锁口令",
                isSecret = true,
            )
            errorMsg?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = c.rose) }
            QuietPrimaryButton(
                text = "解锁",
                onClick = {
                    if (!onVerify(candidate)) {
                        errorMsg = "口令错误，请重试"
                        candidate = ""
                    }
                },
                enabled = candidate.isNotEmpty(),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

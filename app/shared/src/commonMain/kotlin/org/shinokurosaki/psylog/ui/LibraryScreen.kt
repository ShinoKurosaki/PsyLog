package org.shinokurosaki.psylog.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.shinokurosaki.psylog.NativeFilePicker
import org.shinokurosaki.psylog.core.common.EntityId
import org.shinokurosaki.psylog.core.common.RecordedTime
import org.shinokurosaki.psylog.core.domain.model.AdministrationRoute
import org.shinokurosaki.psylog.core.domain.model.CatalogDrug
import org.shinokurosaki.psylog.core.domain.model.DrugAlias
import org.shinokurosaki.psylog.core.domain.model.EffectsProfile
import org.shinokurosaki.psylog.core.domain.model.MedicationInstance
import org.shinokurosaki.psylog.core.domain.model.MedicationStatus
import org.shinokurosaki.psylog.core.domain.model.PharmacologyProfile
import org.shinokurosaki.psylog.core.domain.model.PkParameterProfile
import org.shinokurosaki.psylog.core.domain.model.PkParameterSource
import org.shinokurosaki.psylog.core.domain.model.ToxicologyProfile
import org.shinokurosaki.psylog.integration.drugcatalog.CatalogUpdateConfig
import org.shinokurosaki.psylog.ui.theme.QLColors
import org.shinokurosaki.psylog.ui.theme.QuietConnectedButtonGroup
import org.shinokurosaki.psylog.ui.theme.QuietDeleteButton
import org.shinokurosaki.psylog.ui.theme.QuietEmptyPlate
import org.shinokurosaki.psylog.ui.theme.QuietPill
import org.shinokurosaki.psylog.ui.theme.QuietPlate
import org.shinokurosaki.psylog.ui.theme.QuietPrimaryButton
import org.shinokurosaki.psylog.ui.theme.QuietSectionHeading
import org.shinokurosaki.psylog.ui.theme.QuietSegmentedRow
import org.shinokurosaki.psylog.ui.theme.QuietTextField
import org.shinokurosaki.psylog.ui.theme.QuietTonalButton

private enum class LibraryTab(val label: String) {
    PERSONAL("个人药物"),
    CATALOG("资料目录"),
}

private sealed interface CatalogMode {
    data object Browse : CatalogMode
    data class Detail(val drug: CatalogDrug) : CatalogMode
    data class Edit(val editing: CatalogDrug?) : CatalogMode
    data object ImportJson : CatalogMode
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LibraryScreen(
    medications: List<MedicationInstance>,
    catalogDrugs: List<CatalogDrug>,
    searchQuery: String,
    enabled: Boolean,
    bottomPadding: PaddingValues,
    nativeFilePicker: NativeFilePicker,
    onSearchQueryChange: (String) -> Unit,
    onAddMedication: (
        displayName: String,
        strengthRaw: String,
        unit: String,
        dosageFormOverride: String?,
        linkedCatalog: CatalogDrug?,
    ) -> Unit,
    onUpdateMedicationStatus: (MedicationInstance, MedicationStatus) -> Unit,
    onResolveUserPkProfile: suspend (MedicationInstance, AdministrationRoute) -> PkParameterProfile?,
    onSaveUserPkProfile: suspend (PkParameterProfile) -> Unit,
    onLoadCatalogPkProfiles: suspend (EntityId) -> List<PkParameterProfile>,
    onSaveCatalogPkProfile: suspend (PkParameterProfile) -> Unit,
    onSaveCatalogDrug: (CatalogDrug, onSaved: (CatalogDrug) -> Unit) -> Unit,
    onDeleteCatalogDrug: (EntityId, onDeleted: () -> Unit) -> Unit,
    onLoadSchemaTemplate: () -> String,
    onImportCatalogJson: (String, onCompleted: () -> Unit) -> Unit,
    catalogUpdateConfig: CatalogUpdateConfig,
    isCheckingCatalogUpdate: Boolean,
    catalogUpdateStatus: String?,
    onSaveCatalogUpdateConfig: (CatalogUpdateConfig) -> Unit,
    onCheckGitHubCatalogUpdate: (repoOrUrl: String, autoCheckOnLaunch: Boolean) -> Unit,
) {
    val c = QLColors
    var tab by remember { mutableStateOf(LibraryTab.PERSONAL) }
    var showAddMed by remember { mutableStateOf(false) }
    var editingPkMedId by remember { mutableStateOf<EntityId?>(null) }
    var catalogMode by remember { mutableStateOf<CatalogMode>(CatalogMode.Browse) }
    val scope = rememberCoroutineScope()

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = bottomPadding,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            QuietConnectedButtonGroup(
                options = LibraryTab.entries,
                selected = tab,
                labelOf = { it.label },
                onSelect = {
                    tab = it
                    if (it == LibraryTab.PERSONAL) catalogMode = CatalogMode.Browse
                },
            )
        }

        when (tab) {
            LibraryTab.PERSONAL -> {
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        QuietPrimaryButton(
                            text = if (showAddMed) "收起" else "添加个人药物",
                            onClick = { showAddMed = !showAddMed },
                            enabled = enabled,
                        )
                    }
                }

                item {
                    AnimatedVisibility(visible = showAddMed) {
                        var selectedCatalogId by remember { mutableStateOf<EntityId?>(null) }
                        var displayName by remember { mutableStateOf("") }
                        var dosageForm by remember { mutableStateOf("") }
                        var strengthVal by remember { mutableStateOf("") }
                        var strengthUnit by remember { mutableStateOf("mg") }
                        var linkedProfiles by remember { mutableStateOf<List<PkParameterProfile>>(emptyList()) }
                        val selectedCatalog = catalogDrugs.firstOrNull { it.id == selectedCatalogId }

                        LaunchedEffect(selectedCatalog?.id) {
                            linkedProfiles = if (selectedCatalog != null) {
                                onLoadCatalogPkProfiles(selectedCatalog.id)
                            } else {
                                emptyList()
                            }
                        }
                        val formPills = remember(selectedCatalog, linkedProfiles) {
                            if (selectedCatalog == null) emptyList()
                            else linkedProfiles.mapNotNull { it.formulation?.trim()?.takeIf { f -> f.isNotEmpty() } }.distinct()
                        }

                        QuietPlate {
                            Text("新药物实例", style = MaterialTheme.typography.titleLarge, color = c.ink)
                            if (catalogDrugs.isNotEmpty()) {
                                Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    catalogDrugs.take(16).forEach { drug ->
                                        QuietPill(
                                            text = drug.displayName,
                                            highlighted = selectedCatalogId == drug.id,
                                            onClick = {
                                                if (selectedCatalogId == drug.id) {
                                                    selectedCatalogId = null
                                                } else {
                                                    selectedCatalogId = drug.id
                                                    displayName = drug.displayName
                                                    dosageForm = drug.dosageForm.orEmpty()
                                                }
                                            },
                                        )
                                    }
                                }
                            }
                            if (formPills.isNotEmpty() && selectedCatalog != null) {
                                Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    formPills.forEach { f ->
                                        QuietPill(
                                            text = f,
                                            highlighted = dosageForm.trim().equals(f, ignoreCase = true),
                                            onClick = {
                                                dosageForm = f
                                                displayName = "${selectedCatalog.displayName}（$f）"
                                            },
                                        )
                                    }
                                }
                            }
                            QuietTextField(displayName, { displayName = it }, "名称")
                            QuietTextField(dosageForm, { dosageForm = it }, "片剂种类 / 剂型（可选，如 速释片 / 缓释片）")
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                QuietTextField(strengthVal, { strengthVal = it }, "规格（可选）", Modifier.weight(1f))
                                QuietTextField(strengthUnit, { strengthUnit = it }, "单位", Modifier.weight(0.75f))
                            }
                            QuietPrimaryButton(
                                text = "保存",
                                onClick = {
                                    onAddMedication(
                                        displayName,
                                        strengthVal,
                                        strengthUnit,
                                        dosageForm.trim().ifBlank { null },
                                        selectedCatalog,
                                    )
                                    displayName = ""
                                    dosageForm = ""
                                    strengthVal = ""
                                    selectedCatalogId = null
                                    showAddMed = false
                                },
                                enabled = enabled && displayName.isNotBlank(),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }

                if (medications.isEmpty()) {
                    item {
                        QuietEmptyPlate(
                            title = "尚未添加个人药物",
                            actionLabel = "添加个人药物",
                            onAction = { showAddMed = true },
                        )
                    }
                } else {
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            medications.forEachIndexed { idx, med ->
                                val subtitle = listOfNotNull(
                                    med.strengthSnapshot?.let { "${it.value.raw} ${it.unit}" },
                                    med.ingredientSnapshot,
                                    med.dosageForm,
                                ).joinToString(" · ").ifEmpty { null }
                                val isEditingPk = editingPkMedId == med.id

                                QuietSegmentedRow(
                                    index = idx,
                                    count = medications.size,
                                    title = med.displayName,
                                    subtitle = subtitle,
                                    value = med.status.zhLabel(),
                                    valueColor = when (med.status) {
                                        MedicationStatus.ACTIVE -> c.inkBlue
                                        MedicationStatus.PAUSED -> c.rose
                                        else -> c.inkSecondary
                                    },
                                    expandedContent = {
                                        QuietConnectedButtonGroup(
                                            options = MedicationStatus.entries,
                                            selected = med.status,
                                            labelOf = { it.zhLabel() },
                                            onSelect = { newStatus ->
                                                if (newStatus != med.status) onUpdateMedicationStatus(med, newStatus)
                                            },
                                            inPlate = true,
                                        )

                                        QuietTonalButton(
                                            text = if (isEditingPk) "收起 PK 参数" else "配置 PK 参数",
                                            onClick = { editingPkMedId = if (isEditingPk) null else med.id },
                                        )

                                        if (isEditingPk) {
                                            var pkRoute by remember(med.id) { mutableStateOf(AdministrationRoute.ORAL) }
                                            var resolvedProfile by remember(med.id, pkRoute) {
                                                mutableStateOf<PkParameterProfile?>(null)
                                            }
                                            LaunchedEffect(med.id, pkRoute) {
                                                resolvedProfile = onResolveUserPkProfile(med, pkRoute)
                                            }

                                            val sourceTag = when (resolvedProfile?.source) {
                                                PkParameterSource.USER_CUSTOM -> "当前：个人自定义"
                                                PkParameterSource.CATALOG_BUNDLED -> "当前：继承目录参数"
                                                null -> "当前：未配置"
                                            }
                                            Text(sourceTag, style = MaterialTheme.typography.bodySmall, color = c.inkSecondary)

                                            QuietPkProfileEditor(
                                                source = PkParameterSource.USER_CUSTOM,
                                                route = pkRoute,
                                                onRouteChange = { pkRoute = it },
                                                medicationInstanceId = med.id,
                                                initial = resolvedProfile,
                                                defaultFormulation = med.dosageForm,
                                                onSave = { profile ->
                                                    scope.launch {
                                                        onSaveUserPkProfile(profile)
                                                        resolvedProfile = onResolveUserPkProfile(med, pkRoute)
                                                        editingPkMedId = null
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

            LibraryTab.CATALOG -> {
                when (val mode = catalogMode) {
                    CatalogMode.Browse -> {
                        item {
                            QuietTextField(
                                value = searchQuery,
                                onValueChange = onSearchQueryChange,
                                label = "检索名称、CAS、别名或活性类别",
                                inPlate = false,
                            )
                        }
                        item {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                QuietPrimaryButton(
                                    text = "新建词条",
                                    onClick = { catalogMode = CatalogMode.Edit(null) },
                                    enabled = enabled,
                                )
                                QuietTonalButton(
                                    text = "导入 JSON",
                                    onClick = { catalogMode = CatalogMode.ImportJson },
                                    enabled = enabled,
                                )
                            }
                        }
                        item {
                            var repoInput by remember(catalogUpdateConfig.repoOrUrl) {
                                mutableStateOf(catalogUpdateConfig.repoOrUrl)
                            }
                            var autoCheck by remember(catalogUpdateConfig.autoCheckOnLaunch) {
                                mutableStateOf(catalogUpdateConfig.autoCheckOnLaunch)
                            }
                            val statusValue = when {
                                isCheckingCatalogUpdate -> "检查中…"
                                !catalogUpdateStatus.isNullOrBlank() -> catalogUpdateStatus
                                catalogUpdateConfig.autoCheckOnLaunch -> "启动自动检查"
                                else -> "手动更新"
                            }
                            QuietSegmentedRow(
                                index = 0,
                                count = 1,
                                title = "GitHub 药库更新",
                                value = statusValue,
                                valueColor = if (isCheckingCatalogUpdate) c.inkBlue else c.inkSecondary,
                                expandedContent = {
                                    QuietTextField(
                                        value = repoInput,
                                        onValueChange = { repoInput = it },
                                        label = "GitHub 仓库（owner/repo）或 JSON 链接",
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        QuietPill(
                                            text = if (autoCheck) "启动自动检查：开" else "启动自动检查：关",
                                            highlighted = autoCheck,
                                            onClick = {
                                                autoCheck = !autoCheck
                                                onSaveCatalogUpdateConfig(
                                                    catalogUpdateConfig.copy(
                                                        repoOrUrl = repoInput,
                                                        autoCheckOnLaunch = autoCheck,
                                                    )
                                                )
                                            },
                                        )
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        QuietPrimaryButton(
                                            text = if (isCheckingCatalogUpdate) "检查中…" else "检查并更新",
                                            onClick = { onCheckGitHubCatalogUpdate(repoInput, autoCheck) },
                                            enabled = enabled && !isCheckingCatalogUpdate && repoInput.isNotBlank(),
                                        )
                                        QuietTonalButton(
                                            text = "保存地址",
                                            onClick = {
                                                onSaveCatalogUpdateConfig(
                                                    catalogUpdateConfig.copy(
                                                        repoOrUrl = repoInput,
                                                        autoCheckOnLaunch = autoCheck,
                                                    )
                                                )
                                            },
                                            enabled = enabled && repoInput.isNotBlank(),
                                        )
                                    }
                                },
                            )
                        }
                        if (catalogDrugs.isEmpty()) {
                            item {
                                QuietEmptyPlate(
                                    title = if (searchQuery.isBlank()) "资料目录为空" else "无匹配词条",
                                    actionLabel = if (searchQuery.isBlank()) "导入 JSON" else null,
                                    onAction = if (searchQuery.isBlank()) ({ catalogMode = CatalogMode.ImportJson }) else null,
                                )
                            }
                        } else {
                            item {
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    catalogDrugs.forEachIndexed { idx, drug ->
                                        val sub = listOfNotNull(drug.genericName, drug.casNumber).joinToString(" · ")
                                        val right = drug.activityClasses.firstOrNull() ?: (drug.dosageForm ?: "词条")
                                        QuietSegmentedRow(
                                            index = idx,
                                            count = catalogDrugs.size,
                                            title = drug.displayName,
                                            subtitle = sub,
                                            value = right,
                                            valueColor = c.inkSecondary,
                                            onClick = { catalogMode = CatalogMode.Detail(drug) },
                                        )
                                    }
                                }
                            }
                        }
                    }

                    is CatalogMode.Detail -> {
                        val drug = mode.drug
                        item {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                QuietTonalButton(text = "返回", onClick = { catalogMode = CatalogMode.Browse })
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    QuietTonalButton(text = "编辑", onClick = { catalogMode = CatalogMode.Edit(drug) })
                                    QuietDeleteButton(
                                        onClick = { onDeleteCatalogDrug(drug.id) { catalogMode = CatalogMode.Browse } },
                                    )
                                }
                            }
                        }

                        // Plate 1: Basic Info
                        item {
                            QuietPlate {
                                Text(drug.displayName, style = MaterialTheme.typography.titleLarge, color = c.ink)
                                if (drug.activityClasses.isNotEmpty()) {
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        drug.activityClasses.forEach { cls -> QuietPill(cls, highlighted = true) }
                                    }
                                }
                                BasicInfoLine("通用名", drug.genericName)
                                drug.systematicName?.let { BasicInfoLine("系统命名", it) }
                                drug.casNumber?.let { BasicInfoLine("CAS", it) }
                                drug.dosageForm?.let { BasicInfoLine("剂型", it) }
                                if (drug.aliases.isNotEmpty()) {
                                    BasicInfoLine("别名", drug.aliases.joinToString(" · ") { it.alias })
                                }
                            }
                        }

                        // Plate 2: Catalog PK Parameters (multi-formulation aware) + Quick Add to Personal
                        item {
                            var catalogProfiles by remember(drug.id) { mutableStateOf<List<PkParameterProfile>>(emptyList()) }
                            var selectedProfileId by remember(drug.id) { mutableStateOf<EntityId?>(null) }
                            var pkRoute by remember(drug.id) { mutableStateOf(AdministrationRoute.ORAL) }
                            LaunchedEffect(drug.id) {
                                val loaded = onLoadCatalogPkProfiles(drug.id)
                                catalogProfiles = loaded
                                val first = loaded.firstOrNull()
                                if (first != null) {
                                    selectedProfileId = first.id
                                    pkRoute = first.route
                                }
                            }
                            val selectedProfile = catalogProfiles.firstOrNull { it.id == selectedProfileId }
                            val distinctForms = remember(catalogProfiles) {
                                catalogProfiles.mapNotNull { it.formulation?.trim()?.takeIf { f -> f.isNotEmpty() } }.distinct()
                            }

                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                // One-tap add to Personal Medications (with per-formulation shortcuts when multiple exist)
                                QuietPlate {
                                    Text("加入个人药物", style = MaterialTheme.typography.titleLarge, color = c.ink)
                                    if (distinctForms.isNotEmpty()) {
                                        Row(
                                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            distinctForms.forEach { form ->
                                                QuietTonalButton(
                                                    text = "+ $form",
                                                    onClick = {
                                                        onAddMedication(
                                                            "${drug.displayName}（$form）",
                                                            "",
                                                            "mg",
                                                            form,
                                                            drug,
                                                        )
                                                    },
                                                    enabled = enabled,
                                                )
                                            }
                                        }
                                    } else {
                                        QuietPrimaryButton(
                                            text = "加入个人药物",
                                            onClick = {
                                                onAddMedication(drug.displayName, "", "mg", drug.dosageForm, drug)
                                            },
                                            enabled = enabled,
                                        )
                                    }
                                }

                                QuietSegmentedRow(
                                    index = 0,
                                    count = 1,
                                    title = "药代动力学参数（目录）",
                                    value = if (catalogProfiles.isEmpty()) "未配置" else "${catalogProfiles.size} 组配置",
                                    valueColor = if (catalogProfiles.isNotEmpty()) c.inkBlue else c.inkSecondary,
                                    expandedContent = {
                                        if (catalogProfiles.isNotEmpty()) {
                                            Row(
                                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            ) {
                                                catalogProfiles.forEach { p ->
                                                    val tag = listOfNotNull(p.route.zhLabel(), p.formulation).joinToString(" · ")
                                                    QuietPill(
                                                        text = tag,
                                                        highlighted = selectedProfileId == p.id,
                                                        onClick = {
                                                            selectedProfileId = p.id
                                                            pkRoute = p.route
                                                        },
                                                    )
                                                }
                                                QuietPill(
                                                    text = "+ 新剂型",
                                                    rose = selectedProfileId == null,
                                                    onClick = { selectedProfileId = null },
                                                )
                                            }
                                        }
                                        QuietPkProfileEditor(
                                            source = PkParameterSource.CATALOG_BUNDLED,
                                            route = pkRoute,
                                            onRouteChange = { pkRoute = it },
                                            catalogDrugId = drug.id,
                                            initial = selectedProfile,
                                            onSave = { profile ->
                                                scope.launch {
                                                    onSaveCatalogPkProfile(profile)
                                                    val refreshed = onLoadCatalogPkProfiles(drug.id)
                                                    catalogProfiles = refreshed
                                                    selectedProfileId = refreshed.firstOrNull {
                                                        it.route == profile.route &&
                                                            it.formulation?.trim()?.lowercase() == profile.formulation?.trim()?.lowercase()
                                                    }?.id ?: profile.id
                                                }
                                            },
                                        )
                                    },
                                )

                                // Collapsible DDI enzyme & PD profile editor
                                val ddi = drug.ddiProfile
                                val ddiSummary = if (ddi == null || ddi.isEmpty()) {
                                    "未配置"
                                } else {
                                    listOfNotNull(
                                        ddi.substrates.size.takeIf { it > 0 }?.let { "底物 $it" },
                                        ddi.modifiers.size.takeIf { it > 0 }?.let { "抑/诱 $it" },
                                        ddi.pdRiskTags.size.takeIf { it > 0 }?.let { "PD $it" },
                                    ).joinToString(" · ").ifEmpty { "已配置" }
                                }
                                QuietSegmentedRow(
                                    index = 0,
                                    count = 1,
                                    title = "代谢酶与 DDI 属性（目录）",
                                    value = ddiSummary,
                                    valueColor = if (ddi != null && !ddi.isEmpty()) c.inkBlue else c.inkSecondary,
                                    expandedContent = {
                                        QuietDdiProfileEditor(
                                            initial = drug.ddiProfile,
                                            enabled = enabled,
                                            onSave = { updatedDdi ->
                                                val updatedDrug = drug.copy(
                                                    ddiProfile = updatedDdi,
                                                    updatedAt = RecordedTime.now(),
                                                )
                                                onSaveCatalogDrug(updatedDrug) { saved ->
                                                    catalogMode = CatalogMode.Detail(saved)
                                                }
                                            },
                                        )
                                    },
                                )
                            }
                        }

                        // Plate 3: Pharmacology
                        item {
                            QuietPlate {
                                Text("药理学", style = MaterialTheme.typography.titleLarge, color = c.ink)
                                Text(
                                    text = drug.pharmacology.markdown ?: "暂无记录",
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = if (drug.pharmacology.markdown != null) c.ink else c.inkTertiary,
                                )
                                drug.pharmacology.targets.forEach { t ->
                                    val meta = listOfNotNull(t.type, t.action, t.affinity).joinToString(" · ")
                                    Text(
                                        text = if (meta.isNotEmpty()) "${t.name}（$meta）" else t.name,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = c.inkSecondary,
                                    )
                                }
                            }
                        }

                        // Plate 4: Toxicology
                        item {
                            QuietPlate {
                                Text("毒理学", style = MaterialTheme.typography.titleLarge, color = c.ink)
                                Text(
                                    text = drug.toxicology.markdown ?: "暂无记录",
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = if (drug.toxicology.markdown != null) c.ink else c.inkTertiary,
                                )
                            }
                        }

                        // Plate 5: Effects
                        item {
                            QuietPlate {
                                Text("效应", style = MaterialTheme.typography.titleLarge, color = c.ink)
                                Text(
                                    text = drug.effects.markdown ?: "暂无记录",
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = if (drug.effects.markdown != null) c.ink else c.inkTertiary,
                                )
                                drug.effects.entries.forEach { e ->
                                    Text(
                                        text = "${e.name}" + (e.description?.let { " · $it" } ?: ""),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = c.inkSecondary,
                                    )
                                }
                            }
                        }
                    }

                    is CatalogMode.Edit -> {
                        val editing = mode.editing
                        item {
                            var displayName by remember(editing) { mutableStateOf(editing?.displayName.orEmpty()) }
                            var genericName by remember(editing) { mutableStateOf(editing?.genericName.orEmpty()) }
                            var systematicName by remember(editing) { mutableStateOf(editing?.systematicName.orEmpty()) }
                            var casNumber by remember(editing) { mutableStateOf(editing?.casNumber.orEmpty()) }
                            var dosageForm by remember(editing) { mutableStateOf(editing?.dosageForm.orEmpty()) }
                            var aliasesCsv by remember(editing) {
                                mutableStateOf(editing?.aliases?.joinToString(", ") { it.alias }.orEmpty())
                            }
                            var classesCsv by remember(editing) {
                                mutableStateOf(editing?.activityClasses?.joinToString(", ").orEmpty())
                            }
                            var pharmacologyMd by remember(editing) {
                                mutableStateOf(editing?.pharmacology?.markdown.orEmpty())
                            }
                            var toxicologyMd by remember(editing) {
                                mutableStateOf(editing?.toxicology?.markdown.orEmpty())
                            }
                            var effectsMd by remember(editing) {
                                mutableStateOf(editing?.effects?.markdown.orEmpty())
                            }

                            QuietPlate {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        if (editing == null) "新建词条" else "编辑词条",
                                        style = MaterialTheme.typography.titleLarge,
                                        color = c.ink,
                                    )
                                    QuietTonalButton(
                                        text = "取消",
                                        onClick = {
                                            catalogMode = if (editing != null) CatalogMode.Detail(editing) else CatalogMode.Browse
                                        },
                                    )
                                }
                                QuietTextField(displayName, { displayName = it }, "名称")
                                QuietTextField(genericName, { genericName = it }, "通用名")
                                QuietTextField(systematicName, { systematicName = it }, "系统命名 / IUPAC")
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    QuietTextField(casNumber, { casNumber = it }, "CAS 号", Modifier.weight(1f))
                                    QuietTextField(dosageForm, { dosageForm = it }, "剂型", Modifier.weight(1f))
                                }
                                QuietTextField(aliasesCsv, { aliasesCsv = it }, "别名（逗号分隔）")
                                QuietTextField(classesCsv, { classesCsv = it }, "活性类别（逗号分隔）")
                                QuietTextField(pharmacologyMd, { pharmacologyMd = it }, "药理学 (Markdown)", singleLine = false, minLines = 3)
                                QuietTextField(toxicologyMd, { toxicologyMd = it }, "毒理学 (Markdown)", singleLine = false, minLines = 3)
                                QuietTextField(effectsMd, { effectsMd = it }, "效应 (Markdown)", singleLine = false, minLines = 3)

                                QuietPrimaryButton(
                                    text = "保存词条",
                                    onClick = {
                                        val updated = CatalogDrug(
                                            id = editing?.id ?: EntityId.random(),
                                            genericName = genericName.trim(),
                                            displayName = displayName.trim(),
                                            systematicName = systematicName.trim().ifBlank { null },
                                            casNumber = casNumber.trim().ifBlank { null },
                                            dosageForm = dosageForm.trim().ifBlank { null },
                                            aliases = aliasesCsv.split(",").map { it.trim() }.filter { it.isNotEmpty() }.map { DrugAlias(it) },
                                            activityClasses = classesCsv.split(",").map { it.trim() }.filter { it.isNotEmpty() }.distinct(),
                                            pharmacology = PharmacologyProfile(
                                                markdown = pharmacologyMd.trim().ifBlank { null },
                                                targets = editing?.pharmacology?.targets.orEmpty(),
                                            ),
                                            toxicology = ToxicologyProfile(markdown = toxicologyMd.trim().ifBlank { null }),
                                            effects = EffectsProfile(
                                                markdown = effectsMd.trim().ifBlank { null },
                                                entries = editing?.effects?.entries.orEmpty(),
                                            ),
                                            ddiProfile = editing?.ddiProfile,
                                            evidenceSources = editing?.evidenceSources.orEmpty(),
                                            updatedAt = RecordedTime.now(),
                                        )
                                        onSaveCatalogDrug(updated) { saved -> catalogMode = CatalogMode.Detail(saved) }
                                    },
                                    enabled = enabled && displayName.isNotBlank() && genericName.isNotBlank(),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }

                    CatalogMode.ImportJson -> {
                        item {
                            var jsonText by remember { mutableStateOf("") }
                            QuietPlate {
                                QuietSectionHeading(
                                    title = "JSON 批量导入",
                                    trailing = {
                                        QuietTonalButton(text = "返回", onClick = { catalogMode = CatalogMode.Browse })
                                    },
                                )
                                Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    if (nativeFilePicker.isSupported) {
                                        QuietTonalButton(
                                            text = "选择 JSON 文件",
                                            onClick = {
                                                scope.launch {
                                                    val picked = nativeFilePicker.openTextFile(
                                                        title = "选择药物目录 JSON 文件",
                                                        extensions = listOf("json"),
                                                        mimeTypes = listOf("application/json", "text/plain", "*/*"),
                                                    )
                                                    if (picked != null) {
                                                        jsonText = picked.content
                                                    }
                                                }
                                            },
                                            enabled = enabled,
                                        )
                                    }
                                    QuietTonalButton(text = "加载模板", onClick = { jsonText = onLoadSchemaTemplate() })
                                    QuietPrimaryButton(
                                        text = "导入目录",
                                        onClick = { onImportCatalogJson(jsonText) { catalogMode = CatalogMode.Browse } },
                                        enabled = enabled && jsonText.isNotBlank(),
                                    )
                                }
                                QuietTextField(
                                    value = jsonText,
                                    onValueChange = { jsonText = it },
                                    label = "数据包 JSON",
                                    singleLine = false,
                                    minLines = 10,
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

@Composable
private fun BasicInfoLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = QLColors.inkSecondary)
        Text(value, style = MaterialTheme.typography.bodySmall, color = QLColors.ink)
    }
}

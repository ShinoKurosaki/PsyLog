package org.shinokurosaki.psylog.ui

import org.shinokurosaki.psylog.core.domain.model.AdministrationRoute
import org.shinokurosaki.psylog.core.domain.model.DoseRecordStatus
import org.shinokurosaki.psylog.core.domain.model.EnzymeModifierAction
import org.shinokurosaki.psylog.core.domain.model.HealthRecordType
import org.shinokurosaki.psylog.core.domain.model.MedicationStatus
import org.shinokurosaki.psylog.core.domain.model.ObservedEffectCategory
import org.shinokurosaki.psylog.core.domain.model.ParameterProvenance
import org.shinokurosaki.psylog.core.domain.model.PdRiskTag
import org.shinokurosaki.psylog.core.domain.model.PlanStatus
import org.shinokurosaki.psylog.core.domain.model.ReportVisibility
import org.shinokurosaki.psylog.core.domain.model.SubstrateRole
import org.shinokurosaki.psylog.engine.pk.DdiProvenance
import org.shinokurosaki.psylog.engine.pk.DdiSeverity
import kotlin.math.round

internal fun AdministrationRoute.zhLabel(): String = when (this) {
    AdministrationRoute.ORAL -> "口服"
    AdministrationRoute.SUBLINGUAL -> "舌下"
    AdministrationRoute.INTRANASAL -> "鼻黏膜"
    AdministrationRoute.INJECTION -> "注射"
    AdministrationRoute.TRANSDERMAL -> "透皮"
    AdministrationRoute.INHALATION -> "吸入"
    AdministrationRoute.OTHER -> "其他"
}

internal fun MedicationStatus.zhLabel(): String = when (this) {
    MedicationStatus.ACTIVE -> "使用中"
    MedicationStatus.PAUSED -> "暂停"
    MedicationStatus.DISCONTINUED -> "停用"
    MedicationStatus.ARCHIVED -> "归档"
}

internal fun DoseRecordStatus.zhLabel(): String = when (this) {
    DoseRecordStatus.TAKEN -> "已服"
    DoseRecordStatus.NOT_TAKEN -> "未服"
    DoseRecordStatus.UNKNOWN -> "未知"
    DoseRecordStatus.CORRECTED -> "已修正"
}

internal fun PlanStatus.zhLabel(): String = when (this) {
    PlanStatus.ACTIVE -> "进行中"
    PlanStatus.PAUSED -> "暂停"
    PlanStatus.COMPLETED -> "已完成"
    PlanStatus.CANCELLED -> "已取消"
}

internal fun ObservedEffectCategory.zhLabel(): String = when (this) {
    ObservedEffectCategory.THERAPEUTIC -> "疗效"
    ObservedEffectCategory.SUBJECTIVE -> "体感"
    ObservedEffectCategory.ADVERSE -> "不良反应"
    ObservedEffectCategory.WITHDRAWAL -> "撤药反应"
    ObservedEffectCategory.OTHER -> "其他"
}

internal fun HealthRecordType.zhLabel(): String = when (this) {
    HealthRecordType.LAB -> "化验"
    HealthRecordType.VITAL -> "体征"
    HealthRecordType.SYMPTOM_SCORE -> "量表"
    HealthRecordType.OTHER -> "其他"
}

internal fun ReportVisibility.zhLabel(): String = when (this) {
    ReportVisibility.PRIVATE -> "私密"
    ReportVisibility.UNLISTED -> "链接可见"
    ReportVisibility.PUBLIC -> "公开"
}

internal fun ParameterProvenance.zhLabel(): String = when (this) {
    ParameterProvenance.CALIBRATED_FROM_LAB -> "化验校准"
    ParameterProvenance.LITERATURE_MEASURED -> "文献实测"
    ParameterProvenance.USER_ENTERED -> "自定义"
    ParameterProvenance.DERIVED_FROM_NCA -> "NCA 反推"
    ParameterProvenance.ESTIMATED_EMPIRICAL -> "经验估算"
}

internal fun SubstrateRole.zhLabel(): String = when (this) {
    SubstrateRole.MAJOR -> "主要底物"
    SubstrateRole.MINOR -> "次要底物"
}

internal fun EnzymeModifierAction.zhLabel(): String = when (this) {
    EnzymeModifierAction.STRONG_INHIBITOR -> "强抑制"
    EnzymeModifierAction.MODERATE_INHIBITOR -> "中度抑制"
    EnzymeModifierAction.WEAK_INHIBITOR -> "弱抑制"
    EnzymeModifierAction.STRONG_INDUCER -> "强诱导"
    EnzymeModifierAction.MODERATE_INDUCER -> "中度诱导"
    EnzymeModifierAction.WEAK_INDUCER -> "弱诱导"
}

internal fun PdRiskTag.zhLabel(): String = when (this) {
    PdRiskTag.SEROTONERGIC -> "5-羟色胺能"
    PdRiskTag.QTC_PROLONGATION -> "QTc 延长"
    PdRiskTag.CNS_DEPRESSION -> "中枢镇静"
    PdRiskTag.SEIZURE_THRESHOLD_LOWERING -> "降癫痫阈值"
    PdRiskTag.ANTICHOLINERGIC -> "抗胆碱能"
    PdRiskTag.BLEEDING_RISK -> "出血风险"
    PdRiskTag.HYPONATREMIA -> "低钠血症"
    PdRiskTag.ORTHOSTATIC_HYPOTENSION -> "体位性低血压"
    PdRiskTag.OTHER -> "其他叠加"
}

internal fun DdiSeverity.zhLabel(): String = when (this) {
    DdiSeverity.HIGH -> "显著参考"
    DdiSeverity.MODERATE -> "中度参考"
    DdiSeverity.LOW -> "轻度参考"
}

internal fun DdiProvenance.zhLabel(): String = when (this) {
    DdiProvenance.DYNAMIC_KI -> "Ki 动态估算"
    DdiProvenance.LITERATURE_FOLD -> "文献倍数"
    DdiProvenance.FDA_CLASS_DEFAULT -> "FDA 分级默认"
    DdiProvenance.PD_TAG_OVERLAP -> "药效重叠"
}

internal fun fmtNum(value: Double): String {
    val scaled = round(value * 100.0) / 100.0
    return if (scaled == scaled.toLong().toDouble()) {
        scaled.toLong().toString()
    } else {
        scaled.toString()
    }
}

internal fun fmtSignedPct(value: Double): String {
    val scaled = round(value * 10.0) / 10.0
    return if (scaled > 0.0) "+$scaled%" else "$scaled%"
}

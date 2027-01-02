package org.shinokurosaki.psylog.engine.pk

import org.shinokurosaki.psylog.core.common.EntityId
import org.shinokurosaki.psylog.core.domain.model.DrugDdiProfile
import org.shinokurosaki.psylog.core.domain.model.DrugEnzymeModifier
import org.shinokurosaki.psylog.core.domain.model.EnzymeModifierAction
import org.shinokurosaki.psylog.core.domain.model.PdRiskTag
import org.shinokurosaki.psylog.core.domain.model.SubstrateRole
import kotlin.math.abs
import kotlin.math.roundToInt

enum class DdiFindingKind {
    PK_ENZYME_INHIBITION,
    PK_ENZYME_INDUCTION,
    PK_PRODRUG_ACTIVATION_RISK,
    PD_RISK_OVERLAP
}

enum class DdiSeverity {
    HIGH,
    MODERATE,
    LOW
}

enum class DdiProvenance {
    DYNAMIC_KI,
    LITERATURE_FOLD,
    FDA_CLASS_DEFAULT,
    PD_TAG_OVERLAP
}

data class DdiActiveDrugInput(
    val medicationId: EntityId,
    val displayName: String,
    val ddiProfile: DrugDdiProfile?,
    val currentConcentrationMgPerLiter: Double? = null,
    val isActive: Boolean = true
)

data class DdiInteractionFinding(
    val kind: DdiFindingKind,
    val severity: DdiSeverity,
    val provenance: DdiProvenance,
    val perpetratorIds: List<EntityId>,
    val perpetratorNames: List<String>,
    val victimId: EntityId? = null,
    val victimName: String? = null,
    val enzyme: String? = null,
    val pdRiskTag: PdRiskTag? = null,
    val clMultiplier: Double? = null,
    val aucRatio: Double? = null,
    val summary: String,
    val detail: String
)

data class DdiEvaluationResult(
    val findings: List<DdiInteractionFinding>,
    val victimClMultipliers: Map<EntityId, Double>,
    val victimProvenances: Map<EntityId, DdiProvenance>
) {
    val hasPkModulation: Boolean
        get() = victimClMultipliers.isNotEmpty()
}

/**
 * Pure-Kotlin Drug-Drug Interaction (DDI) reference & mechanistic PK clearance modulation engine.
 *
 * Implements the FDA / Rowland-Matin net clearance ratio model:
 * `CL_ddi / CL_base = (1 - sum(fm_k)) + sum(fm_k * A_k)`
 * where `A_k` is the net enzyme activity multiplier for enzyme `k`:
 * - Dynamic reversible inhibition (when `Ki` and perpetrator concentration `C` in mg/L are available):
 *   `A = 1 / (1 + C / Ki)`
 * - Literature intrinsic fold effect (when `foldEffect` is specified)
 * - Conservative FDA strength-tier defaults otherwise.
 *
 * Outputs are strictly pharmacological reference estimates, never clinical dosing advice.
 */
object DdiEngine {

    const val MIN_CL_MULTIPLIER = 0.08
    const val MAX_CL_MULTIPLIER = 6.0
    private const val MIN_ENZYME_ACTIVITY = 0.05
    private const val MAX_ENZYME_ACTIVITY = 6.0
    private const val SIGNIFICANT_DELTA = 0.03

    private data class PerpetratorModifier(
        val perpetrator: DdiActiveDrugInput,
        val modifier: DrugEnzymeModifier
    )

    private data class EvaluatedPathway(
        val enzyme: String,
        val fm: Double,
        val enzymeActivity: Double,
        val provenance: DdiProvenance,
        val perpetrators: List<PerpetratorModifier>
    )

    fun evaluate(inputs: List<DdiActiveDrugInput>): DdiEvaluationResult {
        val active = inputs.filter { it.isActive && it.ddiProfile != null }
        if (active.size < 2) {
            return DdiEvaluationResult(
                findings = emptyList(),
                victimClMultipliers = emptyMap(),
                victimProvenances = emptyMap()
            )
        }

        val findings = mutableListOf<DdiInteractionFinding>()
        val victimClMultipliers = linkedMapOf<EntityId, Double>()
        val victimProvenances = linkedMapOf<EntityId, DdiProvenance>()

        // 1. PK metabolic enzyme / transporter interactions
        for (victim in active) {
            val victimProfile = victim.ddiProfile ?: continue
            if (victimProfile.substrates.isEmpty()) continue

            val otherModifiersByEnzyme = linkedMapOf<String, MutableList<PerpetratorModifier>>()
            for (perpetrator in active) {
                if (perpetrator.medicationId == victim.medicationId) continue
                val perpProfile = perpetrator.ddiProfile ?: continue
                for (mod in perpProfile.modifiers) {
                    val key = normalizeEnzyme(mod.enzyme)
                    if (key.isEmpty()) continue
                    otherModifiersByEnzyme.getOrPut(key) { mutableListOf() } += PerpetratorModifier(perpetrator, mod)
                }
            }
            if (otherModifiersByEnzyme.isEmpty()) continue

            val evaluatedPathways = mutableListOf<EvaluatedPathway>()

            for (substrate in victimProfile.substrates) {
                val enzymeKey = normalizeEnzyme(substrate.enzyme)
                if (enzymeKey.isEmpty()) continue
                val matchingMods = otherModifiersByEnzyme[enzymeKey] ?: continue

                if (substrate.isProdrugActivation) {
                    val hasInhibitor = matchingMods.any { it.modifier.action.isInhibitor }
                    val hasStrongInhibitor = matchingMods.any { it.modifier.action == EnzymeModifierAction.STRONG_INHIBITOR }
                    val perpNames = matchingMods.map { it.perpetrator.displayName }.distinct()
                    val perpIds = matchingMods.map { it.perpetrator.medicationId }.distinct()
                    val severity = when {
                        hasStrongInhibitor -> DdiSeverity.HIGH
                        hasInhibitor -> DdiSeverity.MODERATE
                        else -> DdiSeverity.MODERATE
                    }
                    val summary = if (hasInhibitor) {
                        "${perpNames.joinToString(" / ")} 可能抑制 $enzymeKey，减弱 ${victim.displayName} 前药活化"
                    } else {
                        "${perpNames.joinToString(" / ")} 可能诱导 $enzymeKey，改变 ${victim.displayName} 活性代谢物生成"
                    }
                    val detail = "该途径标记为前药活化途径（isProdrugActivation=true），出于药理安全性，系统不自动将母药清除率按毒性蓄积缩放，仅作参考提示。"
                    findings += DdiInteractionFinding(
                        kind = DdiFindingKind.PK_PRODRUG_ACTIVATION_RISK,
                        severity = severity,
                        provenance = DdiProvenance.FDA_CLASS_DEFAULT,
                        perpetratorIds = perpIds,
                        perpetratorNames = perpNames,
                        victimId = victim.medicationId,
                        victimName = victim.displayName,
                        enzyme = substrate.enzyme.trim(),
                        clMultiplier = null,
                        aucRatio = null,
                        summary = summary,
                        detail = detail
                    )
                    continue
                }

                val fm = substrate.fm
                    ?.takeIf { it.isFinite() && it > 0.0 }
                    ?.coerceIn(0.05, 0.98)
                    ?: when (substrate.role) {
                        SubstrateRole.MAJOR -> 0.70
                        SubstrateRole.MINOR -> 0.25
                    }

                var combinedActivity = 1.0
                var bestProvenance = DdiProvenance.FDA_CLASS_DEFAULT

                for (pm in matchingMods) {
                    val (factor, prov) = resolveModifierActivityFactor(
                        modifier = pm.modifier,
                        perpetratorConcMgPerLiter = pm.perpetrator.currentConcentrationMgPerLiter
                    )
                    combinedActivity *= factor
                    bestProvenance = strongerProvenance(bestProvenance, prov)
                }

                val clampedActivity = combinedActivity.coerceIn(MIN_ENZYME_ACTIVITY, MAX_ENZYME_ACTIVITY)
                evaluatedPathways += EvaluatedPathway(
                    enzyme = substrate.enzyme.trim(),
                    fm = fm,
                    enzymeActivity = clampedActivity,
                    provenance = bestProvenance,
                    perpetrators = matchingMods
                )
            }

            if (evaluatedPathways.isEmpty()) continue

            // Normalize sum(fm) <= 0.98 so residual non-affected clearance fraction stays >= 0.02
            val rawFmSum = evaluatedPathways.sumOf { it.fm }
            val fmScale = if (rawFmSum > 0.98) 0.98 / rawFmSum else 1.0
            val unaffectedFraction = 1.0 - rawFmSum * fmScale
            val netClMultiplier = (
                unaffectedFraction + evaluatedPathways.sumOf { (it.fm * fmScale) * it.enzymeActivity }
            ).coerceIn(MIN_CL_MULTIPLIER, MAX_CL_MULTIPLIER)

            var victimBestProv = DdiProvenance.FDA_CLASS_DEFAULT

            for (pathway in evaluatedPathways) {
                val effectiveFm = pathway.fm * fmScale
                val pathwayClMult = ((1.0 - effectiveFm) + effectiveFm * pathway.enzymeActivity)
                    .coerceIn(MIN_CL_MULTIPLIER, MAX_CL_MULTIPLIER)
                if (abs(pathwayClMult - 1.0) < SIGNIFICANT_DELTA) continue

                val aucRatio = 1.0 / pathwayClMult
                val isInhibition = pathwayClMult < 1.0
                val severity = when {
                    aucRatio >= 2.5 || aucRatio <= 0.40 -> DdiSeverity.HIGH
                    aucRatio >= 1.5 || aucRatio <= 0.67 -> DdiSeverity.MODERATE
                    else -> DdiSeverity.LOW
                }
                val perpNames = pathway.perpetrators.map { it.perpetrator.displayName }.distinct()
                val perpIds = pathway.perpetrators.map { it.perpetrator.medicationId }.distinct()
                val direction = if (isInhibition) "抑制" else "诱导"
                val effectText = if (isInhibition) {
                    "CL ≈ ×${format2(pathwayClMult)}，预计暴露量 AUC ≈ ×${format2(aucRatio)}"
                } else {
                    "CL ≈ ×${format2(pathwayClMult)}，预计暴露量 AUC ≈ ×${format2(aucRatio)}"
                }
                val summary = "${perpNames.joinToString(" / ")} $direction ${pathway.enzyme} → ${victim.displayName}（$effectText）"
                val provText = when (pathway.provenance) {
                    DdiProvenance.DYNAMIC_KI -> "机制 Ki 动态估算"
                    DdiProvenance.LITERATURE_FOLD -> "文献倍数外推"
                    DdiProvenance.FDA_CLASS_DEFAULT -> "FDA 分级默认估算"
                    DdiProvenance.PD_TAG_OVERLAP -> "药效重叠参考"
                }
                val detail = "底物贡献 fm=${format2(effectiveFm)} · 途径活性系数 ${format2(pathway.enzymeActivity)} · 来源：$provText"

                findings += DdiInteractionFinding(
                    kind = if (isInhibition) DdiFindingKind.PK_ENZYME_INHIBITION else DdiFindingKind.PK_ENZYME_INDUCTION,
                    severity = severity,
                    provenance = pathway.provenance,
                    perpetratorIds = perpIds,
                    perpetratorNames = perpNames,
                    victimId = victim.medicationId,
                    victimName = victim.displayName,
                    enzyme = pathway.enzyme,
                    clMultiplier = pathwayClMult,
                    aucRatio = aucRatio,
                    summary = summary,
                    detail = detail
                )
                victimBestProv = strongerProvenance(victimBestProv, pathway.provenance)
            }

            if (abs(netClMultiplier - 1.0) >= SIGNIFICANT_DELTA) {
                victimClMultipliers[victim.medicationId] = netClMultiplier
                victimProvenances[victim.medicationId] = victimBestProv
            }
        }

        // 2. Pharmacodynamic (PD) risk tag overlaps across active drugs
        val drugsByPdTag = linkedMapOf<PdRiskTag, MutableList<DdiActiveDrugInput>>()
        for (drug in active) {
            val tags = drug.ddiProfile?.pdRiskTags.orEmpty().distinct()
            for (tag in tags) {
                drugsByPdTag.getOrPut(tag) { mutableListOf() } += drug
            }
        }

        for ((tag, drugs) in drugsByPdTag) {
            if (drugs.size < 2) continue
            val names = drugs.map { it.displayName }
            val ids = drugs.map { it.medicationId }
            val severity = when (tag) {
                PdRiskTag.SEROTONERGIC, PdRiskTag.QTC_PROLONGATION -> DdiSeverity.HIGH
                PdRiskTag.CNS_DEPRESSION,
                PdRiskTag.SEIZURE_THRESHOLD_LOWERING,
                PdRiskTag.BLEEDING_RISK -> if (drugs.size >= 3) DdiSeverity.HIGH else DdiSeverity.MODERATE
                PdRiskTag.ANTICHOLINERGIC,
                PdRiskTag.HYPONATREMIA,
                PdRiskTag.ORTHOSTATIC_HYPOTENSION,
                PdRiskTag.OTHER -> if (drugs.size >= 3) DdiSeverity.MODERATE else DdiSeverity.LOW
            }
            val tagLabel = pdTagZhLabel(tag)
            findings += DdiInteractionFinding(
                kind = DdiFindingKind.PD_RISK_OVERLAP,
                severity = severity,
                provenance = DdiProvenance.PD_TAG_OVERLAP,
                perpetratorIds = ids,
                perpetratorNames = names,
                pdRiskTag = tag,
                summary = "$tagLabel 风险叠加：${names.joinToString(" + ")}",
                detail = "当前有 ${drugs.size} 种活跃药物共同带有「$tagLabel」药效风险标签，建议留意相关体感与体征变化（仅供参考，不构成临床诊断）。"
            )
        }

        val sortedFindings = findings.sortedWith(
            compareBy<DdiInteractionFinding> { it.severity.ordinal }
                .thenBy { if (it.kind == DdiFindingKind.PD_RISK_OVERLAP) 1 else 0 }
                .thenBy { it.victimName ?: it.summary }
        )

        return DdiEvaluationResult(
            findings = sortedFindings,
            victimClMultipliers = victimClMultipliers,
            victimProvenances = victimProvenances
        )
    }

    private fun resolveModifierActivityFactor(
        modifier: DrugEnzymeModifier,
        perpetratorConcMgPerLiter: Double?
    ): Pair<Double, DdiProvenance> {
        val ki = modifier.kiMgPerLiter?.takeIf { it.isFinite() && it > 0.0 }
        val conc = perpetratorConcMgPerLiter?.takeIf { it.isFinite() && it >= 0.0 }

        if (modifier.action.isInhibitor && ki != null && conc != null) {
            val dynamicFactor = (1.0 / (1.0 + conc / ki)).coerceIn(MIN_ENZYME_ACTIVITY, 1.0)
            return dynamicFactor to DdiProvenance.DYNAMIC_KI
        }

        val fold = modifier.foldEffect?.takeIf { it.isFinite() && it > 0.0 }
        if (fold != null) {
            val normalizedFold = when {
                modifier.action.isInhibitor && fold > 1.0 -> 1.0 / fold
                modifier.action.isInducer && fold < 1.0 -> 1.0 / fold
                else -> fold
            }.coerceIn(MIN_ENZYME_ACTIVITY, MAX_ENZYME_ACTIVITY)
            return normalizedFold to DdiProvenance.LITERATURE_FOLD
        }

        val fdaDefault = when (modifier.action) {
            EnzymeModifierAction.STRONG_INHIBITOR -> 0.15
            EnzymeModifierAction.MODERATE_INHIBITOR -> 0.40
            EnzymeModifierAction.WEAK_INHIBITOR -> 0.75
            EnzymeModifierAction.STRONG_INDUCER -> 3.0
            EnzymeModifierAction.MODERATE_INDUCER -> 1.8
            EnzymeModifierAction.WEAK_INDUCER -> 1.3
        }
        return fdaDefault to DdiProvenance.FDA_CLASS_DEFAULT
    }

    private fun strongerProvenance(a: DdiProvenance, b: DdiProvenance): DdiProvenance {
        fun rank(p: DdiProvenance) = when (p) {
            DdiProvenance.DYNAMIC_KI -> 3
            DdiProvenance.LITERATURE_FOLD -> 2
            DdiProvenance.FDA_CLASS_DEFAULT -> 1
            DdiProvenance.PD_TAG_OVERLAP -> 0
        }
        return if (rank(b) > rank(a)) b else a
    }

    internal fun normalizeEnzyme(raw: String): String {
        val compact = raw.trim().uppercase().replace(" ", "")
        return when (compact) {
            "PGP", "P-GP", "MDR1", "ABCB1" -> "P-GP"
            else -> compact
        }
    }

    private fun pdTagZhLabel(tag: PdRiskTag): String = when (tag) {
        PdRiskTag.SEROTONERGIC -> "5-羟色胺能"
        PdRiskTag.QTC_PROLONGATION -> "QTc 间期延长"
        PdRiskTag.CNS_DEPRESSION -> "中枢抑制/镇静"
        PdRiskTag.SEIZURE_THRESHOLD_LOWERING -> "癫痫阈值降低"
        PdRiskTag.ANTICHOLINERGIC -> "抗胆碱能负荷"
        PdRiskTag.BLEEDING_RISK -> "出血风险"
        PdRiskTag.HYPONATREMIA -> "低钠血症风险"
        PdRiskTag.ORTHOSTATIC_HYPOTENSION -> "体位性低血压"
        PdRiskTag.OTHER -> "其他药效重叠"
    }

    private fun format2(value: Double): String {
        val scaled = (value * 100.0).roundToInt() / 100.0
        val whole = scaled.toInt()
        val frac = ((scaled - whole) * 100.0).roundToInt().let { kotlin.math.abs(it) }
        return "$whole.${frac.toString().padStart(2, '0')}"
    }
}

package org.shinokurosaki.psylog.core.domain.model

import org.shinokurosaki.psylog.core.common.EntityId

enum class SubstrateRole {
    MAJOR,
    MINOR
}

/**
 * Metabolic enzyme / transporter substrate specification for a catalog drug.
 * [fm] is the fraction metabolized via [enzyme] in (0.0, 1.0].
 * When [isProdrugActivation] is true, inhibiting [enzyme] reduces active metabolite formation
 * rather than causing parent-drug accumulation toxicity.
 */
data class DrugEnzymeSubstrate(
    val enzyme: String,
    val fm: Double? = null,
    val role: SubstrateRole = SubstrateRole.MAJOR,
    val isProdrugActivation: Boolean = false
)

enum class EnzymeModifierAction {
    STRONG_INHIBITOR,
    MODERATE_INHIBITOR,
    WEAK_INHIBITOR,
    STRONG_INDUCER,
    MODERATE_INDUCER,
    WEAK_INDUCER;

    val isInhibitor: Boolean
        get() = this == STRONG_INHIBITOR || this == MODERATE_INHIBITOR || this == WEAK_INHIBITOR

    val isInducer: Boolean
        get() = this == STRONG_INDUCER || this == MODERATE_INDUCER || this == WEAK_INDUCER
}

/**
 * Enzyme / transporter inhibition or induction profile when this drug acts as a perpetrator.
 * - [kiMgPerLiter]: optional inhibition constant Ki (mg/L) for concentration-dependent 1 / (1 + C / Ki) modeling.
 * - [foldEffect]: optional literature intrinsic enzyme activity multiplier (< 1 for inhibition, > 1 for induction)
 *   when [kiMgPerLiter] is unavailable.
 */
data class DrugEnzymeModifier(
    val enzyme: String,
    val action: EnzymeModifierAction,
    val kiMgPerLiter: Double? = null,
    val foldEffect: Double? = null
)

enum class PdRiskTag {
    SEROTONERGIC,
    QTC_PROLONGATION,
    CNS_DEPRESSION,
    SEIZURE_THRESHOLD_LOWERING,
    ANTICHOLINERGIC,
    BLEEDING_RISK,
    HYPONATREMIA,
    ORTHOSTATIC_HYPOTENSION,
    OTHER
}

/**
 * Structured drug-drug interaction (DDI) reference profile stored on a catalog drug.
 */
data class DrugDdiProfile(
    val substrates: List<DrugEnzymeSubstrate> = emptyList(),
    val modifiers: List<DrugEnzymeModifier> = emptyList(),
    val pdRiskTags: List<PdRiskTag> = emptyList(),
    val evidenceSourceId: EntityId? = null,
    val notes: String? = null
) {
    fun isEmpty(): Boolean =
        substrates.isEmpty() && modifiers.isEmpty() && pdRiskTags.isEmpty() && notes.isNullOrBlank()
}

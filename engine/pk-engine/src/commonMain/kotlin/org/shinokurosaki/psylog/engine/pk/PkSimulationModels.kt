package org.shinokurosaki.psylog.engine.pk

import org.shinokurosaki.psylog.core.domain.model.AdministrationRoute
import org.shinokurosaki.psylog.core.domain.model.ParameterProvenance
import org.shinokurosaki.psylog.core.domain.model.PkConfidenceTier
import org.shinokurosaki.psylog.core.domain.model.PkObservation
import org.shinokurosaki.psylog.core.domain.model.PkParameterProfile

data class PkDoseEvent(
    val timeHours: Double,
    val doseMg: Double,
    val route: AdministrationRoute = AdministrationRoute.ORAL,
    val infusionDurationHours: Double? = null
)

data class PkPatientCovariates(
    val bodyWeightKg: Double = 70.0
)

data class PkSimulationRequest(
    val profile: PkParameterProfile,
    val doses: List<PkDoseEvent>,
    val covariates: PkPatientCovariates = PkPatientCovariates(),
    val startHours: Double = 0.0,
    val endHours: Double = 48.0,
    val sampleCount: Int = 200,
    val monteCarloSamples: Int = 150,
    val enableEmpiricalIivFallback: Boolean = false,
    val isMapCalibrated: Boolean = false,
    val ddiClMultiplier: Double = 1.0,
    val isDdiAdjusted: Boolean = false,
    val randomSeed: Long = 42L
)

data class ResolvedParameterEntry(
    val name: String,
    val value: Double,
    val unit: String,
    val provenance: ParameterProvenance
)

data class PkCurvePoint(
    val timeHours: Double,
    val median: Double,
    val p05: Double? = null,
    val p25: Double? = null,
    val p75: Double? = null,
    val p95: Double? = null,
    val metaboliteMedian: Double? = null
)

data class PkSummaryMetrics(
    val cmax: Double,
    val tmaxHours: Double,
    val ctrough: Double?,
    val aucWindow: Double,
    val cssAvg: Double?,
    val accumulationRatio: Double?
)

data class PkSimulationResult(
    val tier: PkConfidenceTier,
    val confidenceBadge: String,
    val isRelativeMode: Boolean,
    val concentrationUnit: String,
    val points: List<PkCurvePoint>,
    val metrics: PkSummaryMetrics,
    val resolvedParameters: List<ResolvedParameterEntry>,
    val warnings: List<String>
)

/**
 * Extension hook for future MAP Bayesian therapeutic drug monitoring (TDM) individualization.
 */
interface BayesianEstimator {
    fun estimateIndividualized(
        prior: PkParameterProfile,
        doses: List<PkDoseEvent>,
        observations: List<PkObservation>,
        covariates: PkPatientCovariates
    ): PkParameterProfile
}

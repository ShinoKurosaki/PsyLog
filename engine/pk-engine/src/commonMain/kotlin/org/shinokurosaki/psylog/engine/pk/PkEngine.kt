package org.shinokurosaki.psylog.engine.pk

import org.shinokurosaki.psylog.core.domain.model.ParameterProvenance
import org.shinokurosaki.psylog.core.domain.model.PkAbsorptionModel
import org.shinokurosaki.psylog.core.domain.model.PkConfidenceTier
import org.shinokurosaki.psylog.core.domain.model.PkIivParams
import org.shinokurosaki.psylog.core.domain.model.PkMetaboliteParams
import org.shinokurosaki.psylog.core.domain.model.PkNonlinearParams
import org.shinokurosaki.psylog.core.domain.model.PkParameterProfile
import org.shinokurosaki.psylog.core.domain.model.PkParameterSource
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt
import kotlin.random.Random

private data class ResolvedOdeModel(
    val tier: PkConfidenceTier,
    val confidenceBadge: String,
    val isRelativeMode: Boolean,
    val concentrationUnit: String,
    val v1Liters: Double,
    val clLitersPerHour: Double,
    val v2Liters: Double?,
    val q2LitersPerHour: Double?,
    val v3Liters: Double?,
    val q3LitersPerHour: Double?,
    val absorptionModel: PkAbsorptionModel,
    val kaPerHour: Double?,
    val effectiveBioavailabilityF: Double,
    val lagTimeHours: Double,
    val defaultInfusionDurationHours: Double?,
    val transitCount: Int,
    val transitRatePerHour: Double?,
    val metabolite: PkMetaboliteParams?,
    val nonlinear: PkNonlinearParams?,
    val iiv: PkIivParams?,
    val parameters: List<ResolvedParameterEntry>,
    val warnings: List<String>
)

private data class ActiveInfusion(
    val startHours: Double,
    val endHours: Double,
    val rateMgPerHour: Double
)

private data class BolusOrDepotImpulse(
    val timeHours: Double,
    val amountMg: Double,
    val intoCentralDirectly: Boolean
)

private data class TrajectoryOutput(
    val parentConcentrations: DoubleArray,
    val metaboliteConcentrations: DoubleArray?
)

object PkEngine {

    private const val EMPIRICAL_CL_CV_PCT = 30.0
    private const val EMPIRICAL_V1_CV_PCT = 25.0

    fun simulate(request: PkSimulationRequest): PkSimulationResult {
        val profile = request.profile
        val warnings = mutableListOf<String>()

        val validDoses = request.doses
            .filter { it.doseMg.isFinite() && it.doseMg > 0.0 && it.timeHours.isFinite() }
            .sortedBy { it.timeHours }

        val resolved = resolveModel(
            profile = profile,
            bodyWeightKg = request.covariates.bodyWeightKg,
            enableEmpiricalIivFallback = request.enableEmpiricalIivFallback,
            isMapCalibrated = request.isMapCalibrated,
            ddiClMultiplier = request.ddiClMultiplier,
            isDdiAdjusted = request.isDdiAdjusted,
            warnings = warnings
        ) ?: return PkSimulationResult(
            tier = PkConfidenceTier.HALF_LIFE_APPROX,
            confidenceBadge = "参数不足",
            isRelativeMode = true,
            concentrationUnit = "% peak",
            points = emptyList(),
            metrics = PkSummaryMetrics(0.0, 0.0, null, 0.0, null, null),
            resolvedParameters = emptyList(),
            warnings = warnings
        )

        val startH = request.startHours
        val endH = max(request.endHours, startH + 1.0)
        val count = request.sampleCount.coerceIn(10, 2000)
        val grid = DoubleArray(count) { i ->
            startH + (endH - startH) * i / (count - 1).toDouble()
        }

        if (validDoses.isEmpty()) {
            warnings += "No positive dose events in simulation window."
            val emptyPoints = grid.map { PkCurvePoint(timeHours = it, median = 0.0) }
            return PkSimulationResult(
                tier = resolved.tier,
                confidenceBadge = resolved.confidenceBadge,
                isRelativeMode = resolved.isRelativeMode,
                concentrationUnit = resolved.concentrationUnit,
                points = emptyPoints,
                metrics = PkSummaryMetrics(0.0, startH, null, 0.0, null, null),
                resolvedParameters = resolved.parameters,
                warnings = warnings
            )
        }

        // In relative mode, normalize against an unmodulated single-dose peak of the first dose so baseline peak == 100%.
        val safeDdiMult = if (request.isDdiAdjusted && request.ddiClMultiplier.isFinite() && request.ddiClMultiplier > 0.0) {
            request.ddiClMultiplier.coerceIn(DdiEngine.MIN_CL_MULTIPLIER, DdiEngine.MAX_CL_MULTIPLIER)
        } else {
            1.0
        }
        val relativeScale = if (resolved.isRelativeMode) {
            val refDose = validDoses.first().doseMg
            val refDuration = max(24.0, endH - validDoses.first().timeHours)
            val refGrid = DoubleArray(200) { i -> refDuration * i / 199.0 }
            val refTraj = integrateSingleTrajectory(
                model = resolved,
                doses = listOf(PkDoseEvent(0.0, refDose, validDoses.first().route, validDoses.first().infusionDurationHours)),
                grid = refGrid,
                clScale = 1.0 / safeDdiMult,
                v1Scale = 1.0,
                kaScale = 1.0,
                q2Scale = 1.0,
                v2Scale = 1.0
            )
            val refPeak = refTraj.parentConcentrations.maxOrNull() ?: 1.0
            if (refPeak > 1e-12) 100.0 / refPeak else 1.0
        } else {
            PkUnitConverter.mgPerLiterFactorTo(resolved.concentrationUnit) ?: 1_000.0
        }

        val typicalTraj = integrateSingleTrajectory(
            model = resolved,
            doses = validDoses,
            grid = grid,
            clScale = 1.0,
            v1Scale = 1.0,
            kaScale = 1.0,
            q2Scale = 1.0,
            v2Scale = 1.0
        )

        val activeIiv = resolved.iiv
        val hasIiv = activeIiv != null && listOfNotNull(
            activeIiv.clCvPercent,
            activeIiv.v1CvPercent,
            activeIiv.kaCvPercent,
            activeIiv.q2CvPercent,
            activeIiv.v2CvPercent
        ).any { it > 0.0 }

        val points = if (hasIiv && request.monteCarloSamples >= 10) {
            val nSamples = request.monteCarloSamples.coerceIn(10, 1000)
            val rng = Random(request.randomSeed)
            val clOmega = cvToOmega(activeIiv.clCvPercent)
            val v1Omega = cvToOmega(activeIiv.v1CvPercent)
            val kaOmega = cvToOmega(activeIiv.kaCvPercent)
            val q2Omega = cvToOmega(activeIiv.q2CvPercent)
            val v2Omega = cvToOmega(activeIiv.v2CvPercent)

            val matrix = Array(count) { DoubleArray(nSamples) }
            val metMatrix = if (resolved.metabolite != null) Array(count) { DoubleArray(nSamples) } else null

            for (s in 0 until nSamples) {
                val clFactor = if (clOmega > 0.0) exp(clOmega * nextGaussian(rng)) else 1.0
                val v1Factor = if (v1Omega > 0.0) exp(v1Omega * nextGaussian(rng)) else 1.0
                val kaFactor = if (kaOmega > 0.0) exp(kaOmega * nextGaussian(rng)) else 1.0
                val q2Factor = if (q2Omega > 0.0) exp(q2Omega * nextGaussian(rng)) else 1.0
                val v2Factor = if (v2Omega > 0.0) exp(v2Omega * nextGaussian(rng)) else 1.0

                val traj = integrateSingleTrajectory(
                    model = resolved,
                    doses = validDoses,
                    grid = grid,
                    clScale = clFactor,
                    v1Scale = v1Factor,
                    kaScale = kaFactor,
                    q2Scale = q2Factor,
                    v2Scale = v2Factor
                )
                for (i in 0 until count) {
                    matrix[i][s] = traj.parentConcentrations[i] * relativeScale
                    if (metMatrix != null && traj.metaboliteConcentrations != null) {
                        metMatrix[i][s] = traj.metaboliteConcentrations[i] * relativeScale
                    }
                }
            }

            List(count) { i ->
                val sorted = matrix[i].apply { sort() }
                val metMed = metMatrix?.get(i)?.let { arr ->
                    arr.sort()
                    quantile(arr, 0.50)
                }
                PkCurvePoint(
                    timeHours = grid[i],
                    median = quantile(sorted, 0.50),
                    p05 = quantile(sorted, 0.05),
                    p25 = quantile(sorted, 0.25),
                    p75 = quantile(sorted, 0.75),
                    p95 = quantile(sorted, 0.95),
                    metaboliteMedian = metMed
                )
            }
        } else {
            List(count) { i ->
                PkCurvePoint(
                    timeHours = grid[i],
                    median = typicalTraj.parentConcentrations[i] * relativeScale,
                    metaboliteMedian = typicalTraj.metaboliteConcentrations?.get(i)?.times(relativeScale)
                )
            }
        }

        val metrics = computeMetrics(
            points = points,
            doses = validDoses,
            resolved = resolved,
            relativeScale = relativeScale
        )

        return PkSimulationResult(
            tier = resolved.tier,
            confidenceBadge = resolved.confidenceBadge,
            isRelativeMode = resolved.isRelativeMode,
            concentrationUnit = resolved.concentrationUnit,
            points = points,
            metrics = metrics,
            resolvedParameters = resolved.parameters,
            warnings = warnings
        )
    }

    /**
     * Internal helper for MAP Bayesian calibration: evaluates predicted parent concentrations (in mg/L)
     * at exact observation timestamps for candidate (clScale, v1Scale) multipliers.
     */
    internal fun evaluateMgPerLiterAtTimes(
        profile: PkParameterProfile,
        doses: List<PkDoseEvent>,
        covariates: PkPatientCovariates,
        queryTimesHours: DoubleArray,
        clScale: Double = 1.0,
        v1Scale: Double = 1.0
    ): Pair<ResolvedModelSummary, DoubleArray>? {
        if (queryTimesHours.isEmpty()) return null
        val warnings = mutableListOf<String>()
        val resolved = resolveModel(
            profile = profile,
            bodyWeightKg = covariates.bodyWeightKg,
            enableEmpiricalIivFallback = false,
            isMapCalibrated = false,
            ddiClMultiplier = 1.0,
            isDdiAdjusted = false,
            warnings = warnings
        ) ?: return null
        val validDoses = doses
            .filter { it.doseMg.isFinite() && it.doseMg > 0.0 && it.timeHours.isFinite() }
            .sortedBy { it.timeHours }
        if (validDoses.isEmpty()) return null

        val sortedUniqueTimes = queryTimesHours.distinct().sorted().toDoubleArray()
        val traj = integrateSingleTrajectory(
            model = resolved,
            doses = validDoses,
            grid = sortedUniqueTimes,
            clScale = clScale,
            v1Scale = v1Scale,
            kaScale = 1.0,
            q2Scale = 1.0,
            v2Scale = 1.0
        )
        val lookup = HashMap<Double, Double>(sortedUniqueTimes.size)
        for (i in sortedUniqueTimes.indices) {
            lookup[sortedUniqueTimes[i]] = traj.parentConcentrations[i]
        }
        val mapped = DoubleArray(queryTimesHours.size) { i -> lookup[queryTimesHours[i]] ?: 0.0 }
        val summary = ResolvedModelSummary(
            isRelativeMode = resolved.isRelativeMode,
            v1Liters = resolved.v1Liters,
            clLitersPerHour = resolved.clLitersPerHour,
            kaPerHour = resolved.kaPerHour,
            absorptionModel = resolved.absorptionModel,
            concentrationUnit = resolved.concentrationUnit,
            clCvPercent = resolved.iiv?.clCvPercent,
            v1CvPercent = resolved.iiv?.v1CvPercent
        )
        return summary to mapped
    }

    private fun resolveModel(
        profile: PkParameterProfile,
        bodyWeightKg: Double,
        enableEmpiricalIivFallback: Boolean,
        isMapCalibrated: Boolean,
        ddiClMultiplier: Double,
        isDdiAdjusted: Boolean,
        warnings: MutableList<String>
    ): ResolvedOdeModel? {
        val safeDdiMultiplier = if (isDdiAdjusted && ddiClMultiplier.isFinite() && ddiClMultiplier > 0.0) {
            ddiClMultiplier.coerceIn(DdiEngine.MIN_CL_MULTIPLIER, DdiEngine.MAX_CL_MULTIPLIER)
        } else {
            1.0
        }
        val ddiActive = isDdiAdjusted && kotlin.math.abs(safeDdiMultiplier - 1.0) >= 0.01
        val baseProvenance = when {
            isMapCalibrated -> ParameterProvenance.CALIBRATED_FROM_LAB
            profile.source == PkParameterSource.USER_CUSTOM -> ParameterProvenance.USER_ENTERED
            else -> ParameterProvenance.LITERATURE_MEASURED
        }
        val params = mutableListOf<ResolvedParameterEntry>()
        if (ddiActive) {
            val rounded = kotlin.math.round(safeDdiMultiplier * 100.0) / 100.0
            params += ResolvedParameterEntry("DDI CL 系数", rounded, "×", ParameterProvenance.ESTIMATED_EMPIRICAL)
            warnings += "DDI_ESTIMATED: 清除率 CL 已按合用酶抑/酶诱估算系数 ×$rounded 调制（文献外推，仅供参考，不构成临床剂量建议）。"
        }
        val safeWeight = if (bodyWeightKg.isFinite() && bodyWeightKg > 0.0) bodyWeightKg else 70.0
        val refWeight = if (profile.referenceWeightKg.isFinite() && profile.referenceWeightKg > 0.0) {
            profile.referenceWeightKg
        } else {
            70.0
        }
        val clWeightFactor = (safeWeight / refWeight).pow(0.75)
        val vWeightFactor = (safeWeight / refWeight).pow(1.0)

        val directV1 = profile.compartment.v1Liters?.takeIf { it.isFinite() && it > 0.0 }
        val directCl = profile.compartment.clLitersPerHour?.takeIf { it.isFinite() && it > 0.0 }
        val directV2 = profile.compartment.v2Liters?.takeIf { it.isFinite() && it > 0.0 }
        val directQ2 = profile.compartment.q2LitersPerHour?.takeIf { it.isFinite() && it > 0.0 }
        val directV3 = profile.compartment.v3Liters?.takeIf { it.isFinite() && it > 0.0 }
        val directQ3 = profile.compartment.q3LitersPerHour?.takeIf { it.isFinite() && it > 0.0 }
        val directKa = profile.absorption.kaPerHour?.takeIf { it.isFinite() && it > 0.0 }

        val ncaInversion = NcaParameterSolver.invert(profile.nca)
        ncaInversion?.notes?.let { warnings += it }

        val concUnit = profile.nca.concentrationUnit.trim().ifEmpty { "ng/mL" }
        val lag = profile.absorption.lagTimeHours?.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0
        val transitCount = profile.absorption.transitCount?.takeIf { it > 0 } ?: 0
        val transitRate = profile.absorption.transitRatePerHour?.takeIf { it.isFinite() && it > 0.0 }
        val infusionDur = profile.absorption.infusionDurationHours?.takeIf { it.isFinite() && it > 0.0 }
        val effectiveF = if (profile.compartment.isApparentOverF) {
            1.0
        } else {
            profile.absorption.bioavailabilityF?.takeIf { it.isFinite() && it > 0.0 && it <= 1.0 } ?: 1.0
        }

        val profileIiv = profile.iiv
        val hasLiteratureIiv = profileIiv != null && listOfNotNull(
            profileIiv.clCvPercent,
            profileIiv.v1CvPercent,
            profileIiv.kaCvPercent,
            profileIiv.q2CvPercent,
            profileIiv.v2CvPercent
        ).any { it > 0.0 }

        val effectiveIiv = when {
            hasLiteratureIiv -> profileIiv
            enableEmpiricalIivFallback -> {
                warnings += "ESTIMATED_IIV: Confidence band uses empirical CV% (CL ${EMPIRICAL_CL_CV_PCT}%, V1 ${EMPIRICAL_V1_CV_PCT}%), not literature PopPK data."
                params += ResolvedParameterEntry("IIV CL (CV%)", EMPIRICAL_CL_CV_PCT, "%", ParameterProvenance.ESTIMATED_EMPIRICAL)
                params += ResolvedParameterEntry("IIV V1 (CV%)", EMPIRICAL_V1_CV_PCT, "%", ParameterProvenance.ESTIMATED_EMPIRICAL)
                PkIivParams(clCvPercent = EMPIRICAL_CL_CV_PCT, v1CvPercent = EMPIRICAL_V1_CV_PCT)
            }
            else -> null
        }

        // Tier 1 / Tier 2 (Direct physiological compartment parameters)
        if (directV1 != null && directCl != null) {
            val scaledV1 = directV1 * vWeightFactor
            val scaledCl = directCl * clWeightFactor * safeDdiMultiplier
            val scaledV2 = directV2?.times(vWeightFactor)
            val scaledQ2 = directQ2?.times(clWeightFactor)
            val scaledV3 = directV3?.times(vWeightFactor)
            val scaledQ3 = directQ3?.times(clWeightFactor)

            params += ResolvedParameterEntry(
                if (profile.compartment.isApparentOverF) "V1/F" else "V1",
                scaledV1,
                "L",
                baseProvenance
            )
            params += ResolvedParameterEntry(
                if (profile.compartment.isApparentOverF) "CL/F" else "CL",
                scaledCl,
                "L/h",
                baseProvenance
            )
            if (scaledV2 != null && scaledQ2 != null) {
                params += ResolvedParameterEntry("V2", scaledV2, "L", baseProvenance)
                params += ResolvedParameterEntry("Q2", scaledQ2, "L/h", baseProvenance)
            }
            if (scaledV3 != null && scaledQ3 != null) {
                params += ResolvedParameterEntry("V3", scaledV3, "L", baseProvenance)
                params += ResolvedParameterEntry("Q3", scaledQ3, "L/h", baseProvenance)
            }

            val effectiveAbsModel = resolveAbsorptionModel(
                requested = profile.absorption.model,
                ka = directKa ?: ncaInversion?.kaPerHour,
                infusionDuration = infusionDur,
                transitCount = transitCount,
                transitRate = transitRate
            )

            val resolvedKa = when (effectiveAbsModel) {
                PkAbsorptionModel.FIRST_ORDER -> directKa ?: ncaInversion?.kaPerHour
                PkAbsorptionModel.TRANSIT_COMPARTMENTS -> directKa
                PkAbsorptionModel.ZERO_ORDER, PkAbsorptionModel.INSTANT_BOLUS -> null
            }
            if (effectiveAbsModel == PkAbsorptionModel.TRANSIT_COMPARTMENTS && transitRate != null) {
                params += ResolvedParameterEntry("ktr", transitRate, "1/h", baseProvenance)
            }
            if (resolvedKa != null) {
                params += ResolvedParameterEntry(
                    "ka",
                    resolvedKa,
                    "1/h",
                    if (directKa != null) baseProvenance else ParameterProvenance.DERIVED_FROM_NCA
                )
            }

            if (hasLiteratureIiv) {
                profileIiv.clCvPercent?.let { params += ResolvedParameterEntry("IIV CL (CV%)", it, "%", baseProvenance) }
                profileIiv.v1CvPercent?.let { params += ResolvedParameterEntry("IIV V1 (CV%)", it, "%", baseProvenance) }
            }

            val tier = when {
                isMapCalibrated -> PkConfidenceTier.MAP_BAYESIAN_CALIBRATED
                hasLiteratureIiv -> PkConfidenceTier.POP_PK_LITERATURE
                else -> PkConfidenceTier.DETERMINISTIC_COMPARTMENT
            }
            val badge = when {
                isMapCalibrated && ddiActive -> "化验校准 + DDI 估算"
                isMapCalibrated -> "化验校准 (MAP 贝叶斯)"
                ddiActive -> "DDI 估算（文献外推）"
                hasLiteratureIiv && profile.source == PkParameterSource.USER_CUSTOM -> "PopPK 自定义"
                hasLiteratureIiv -> "PopPK 文献级"
                else -> "确定性房室模型"
            }

            return ResolvedOdeModel(
                tier = tier,
                confidenceBadge = badge,
                isRelativeMode = false,
                concentrationUnit = concUnit,
                v1Liters = scaledV1,
                clLitersPerHour = scaledCl,
                v2Liters = if (scaledV2 != null && scaledQ2 != null) scaledV2 else null,
                q2LitersPerHour = if (scaledV2 != null && scaledQ2 != null) scaledQ2 else null,
                v3Liters = if (scaledV3 != null && scaledQ3 != null) scaledV3 else null,
                q3LitersPerHour = if (scaledV3 != null && scaledQ3 != null) scaledQ3 else null,
                absorptionModel = effectiveAbsModel,
                kaPerHour = resolvedKa,
                effectiveBioavailabilityF = effectiveF,
                lagTimeHours = lag,
                defaultInfusionDurationHours = infusionDur,
                transitCount = if (effectiveAbsModel == PkAbsorptionModel.TRANSIT_COMPARTMENTS) transitCount else 0,
                transitRatePerHour = transitRate,
                metabolite = profile.metabolite,
                nonlinear = profile.nonlinear,
                iiv = effectiveIiv,
                parameters = params,
                warnings = warnings
            )
        }

        // Tier 2 (NCA inverted absolute concentration)
        if (ncaInversion != null && ncaInversion.vdOverFLiters != null && ncaInversion.clOverFLitersPerHour != null) {
            val scaledV1 = ncaInversion.vdOverFLiters * vWeightFactor
            val scaledCl = ncaInversion.clOverFLitersPerHour * clWeightFactor * safeDdiMultiplier
            val resolvedKa = directKa ?: ncaInversion.kaPerHour

            profile.nca.halfLifeHours?.let {
                params += ResolvedParameterEntry("t1/2", it, "h", baseProvenance)
            }
            profile.nca.tmaxHours?.let {
                params += ResolvedParameterEntry("Tmax", it, "h", baseProvenance)
            }
            params += ResolvedParameterEntry("ke", ncaInversion.kePerHour, "1/h", ParameterProvenance.DERIVED_FROM_NCA)
            if (resolvedKa != null) {
                params += ResolvedParameterEntry(
                    "ka",
                    resolvedKa,
                    "1/h",
                    if (directKa != null) baseProvenance else ParameterProvenance.DERIVED_FROM_NCA
                )
            }
            params += ResolvedParameterEntry("Vd/F", scaledV1, "L", ParameterProvenance.DERIVED_FROM_NCA)
            params += ResolvedParameterEntry("CL/F", scaledCl, "L/h", ParameterProvenance.DERIVED_FROM_NCA)

            val effectiveAbsModel = resolveAbsorptionModel(
                requested = profile.absorption.model,
                ka = resolvedKa,
                infusionDuration = infusionDur,
                transitCount = transitCount,
                transitRate = transitRate
            )

            return ResolvedOdeModel(
                tier = PkConfidenceTier.NCA_INVERTED,
                confidenceBadge = if (ddiActive) "DDI 估算（文献外推）" else "说明书 NCA 反推",
                isRelativeMode = false,
                concentrationUnit = concUnit,
                v1Liters = scaledV1,
                clLitersPerHour = scaledCl,
                v2Liters = null,
                q2LitersPerHour = null,
                v3Liters = null,
                q3LitersPerHour = null,
                absorptionModel = effectiveAbsModel,
                kaPerHour = resolvedKa,
                effectiveBioavailabilityF = 1.0,
                lagTimeHours = lag,
                defaultInfusionDurationHours = infusionDur,
                transitCount = if (effectiveAbsModel == PkAbsorptionModel.TRANSIT_COMPARTMENTS) transitCount else 0,
                transitRatePerHour = transitRate,
                metabolite = profile.metabolite,
                nonlinear = profile.nonlinear,
                iiv = effectiveIiv,
                parameters = params,
                warnings = warnings
            )
        }

        // Tier 3 (Relative trend mode: t1/2 + Tmax / ka, no Vd/Cmax/AUC)
        if (ncaInversion != null && (directKa != null || ncaInversion.kaPerHour != null)) {
            val resolvedKa = directKa ?: ncaInversion.kaPerHour!!
            profile.nca.halfLifeHours?.let {
                params += ResolvedParameterEntry("t1/2", it, "h", baseProvenance)
            }
            profile.nca.tmaxHours?.let {
                params += ResolvedParameterEntry("Tmax", it, "h", baseProvenance)
            }
            params += ResolvedParameterEntry("ke", ncaInversion.kePerHour, "1/h", ParameterProvenance.DERIVED_FROM_NCA)
            params += ResolvedParameterEntry(
                "ka",
                resolvedKa,
                "1/h",
                if (directKa != null) baseProvenance else ParameterProvenance.DERIVED_FROM_NCA
            )
            warnings += "Relative concentration mode (% of single-dose peak): Vd/F, Cmax, and AUC are unavailable."

            return ResolvedOdeModel(
                tier = PkConfidenceTier.RELATIVE_TREND,
                confidenceBadge = if (ddiActive) "DDI 估算（相对趋势）" else "相对趋势估算",
                isRelativeMode = true,
                concentrationUnit = "% peak",
                v1Liters = 1.0,
                clLitersPerHour = ncaInversion.kePerHour * safeDdiMultiplier,
                v2Liters = null,
                q2LitersPerHour = null,
                v3Liters = null,
                q3LitersPerHour = null,
                absorptionModel = PkAbsorptionModel.FIRST_ORDER,
                kaPerHour = resolvedKa,
                effectiveBioavailabilityF = 1.0,
                lagTimeHours = lag,
                defaultInfusionDurationHours = null,
                transitCount = 0,
                transitRatePerHour = null,
                metabolite = null,
                nonlinear = null,
                iiv = effectiveIiv,
                parameters = params,
                warnings = warnings
            )
        }

        // Tier 4 (Half-life only: instantaneous bolus decay approximation)
        if (ncaInversion != null) {
            profile.nca.halfLifeHours?.let {
                params += ResolvedParameterEntry("t1/2", it, "h", baseProvenance)
            }
            params += ResolvedParameterEntry("ke", ncaInversion.kePerHour, "1/h", ParameterProvenance.DERIVED_FROM_NCA)
            warnings += "Half-life-only bolus approximation (% of single-dose peak): Tmax and distribution parameters are unavailable."

            return ResolvedOdeModel(
                tier = PkConfidenceTier.HALF_LIFE_APPROX,
                confidenceBadge = if (ddiActive) "DDI 估算（半衰期近似）" else "半衰期近似",
                isRelativeMode = true,
                concentrationUnit = "% peak",
                v1Liters = 1.0,
                clLitersPerHour = ncaInversion.kePerHour * safeDdiMultiplier,
                v2Liters = null,
                q2LitersPerHour = null,
                v3Liters = null,
                q3LitersPerHour = null,
                absorptionModel = PkAbsorptionModel.INSTANT_BOLUS,
                kaPerHour = null,
                effectiveBioavailabilityF = 1.0,
                lagTimeHours = 0.0,
                defaultInfusionDurationHours = null,
                transitCount = 0,
                transitRatePerHour = null,
                metabolite = null,
                nonlinear = null,
                iiv = effectiveIiv,
                parameters = params,
                warnings = warnings
            )
        }

        warnings += "Insufficient PK parameters: provide at least half-life (t1/2) or CL & V1."
        return null
    }

    private fun resolveAbsorptionModel(
        requested: PkAbsorptionModel,
        ka: Double?,
        infusionDuration: Double?,
        transitCount: Int,
        transitRate: Double?
    ): PkAbsorptionModel {
        return when (requested) {
            PkAbsorptionModel.TRANSIT_COMPARTMENTS ->
                if (transitCount > 0 && transitRate != null) PkAbsorptionModel.TRANSIT_COMPARTMENTS
                else if (ka != null) PkAbsorptionModel.FIRST_ORDER
                else PkAbsorptionModel.INSTANT_BOLUS

            PkAbsorptionModel.ZERO_ORDER ->
                if (infusionDuration != null) PkAbsorptionModel.ZERO_ORDER
                else if (ka != null) PkAbsorptionModel.FIRST_ORDER
                else PkAbsorptionModel.INSTANT_BOLUS

            PkAbsorptionModel.FIRST_ORDER ->
                if (ka != null) PkAbsorptionModel.FIRST_ORDER else PkAbsorptionModel.INSTANT_BOLUS

            PkAbsorptionModel.INSTANT_BOLUS -> PkAbsorptionModel.INSTANT_BOLUS
        }
    }

    private fun integrateSingleTrajectory(
        model: ResolvedOdeModel,
        doses: List<PkDoseEvent>,
        grid: DoubleArray,
        clScale: Double,
        v1Scale: Double,
        kaScale: Double,
        q2Scale: Double,
        v2Scale: Double
    ): TrajectoryOutput {
        val v1 = model.v1Liters * v1Scale
        val cl = model.clLitersPerHour * clScale
        val v2 = model.v2Liters?.times(v2Scale)
        val q2 = model.q2LitersPerHour?.times(q2Scale)
        val v3 = model.v3Liters
        val q3 = model.q3LitersPerHour
        val ka = model.kaPerHour?.times(kaScale)
        val k10 = cl / v1
        val k12 = if (q2 != null) q2 / v1 else 0.0
        val k21 = if (q2 != null && v2 != null) q2 / v2 else 0.0
        val k13 = if (q3 != null) q3 / v1 else 0.0
        val k31 = if (q3 != null && v3 != null) q3 / v3 else 0.0

        val transitRateVal = model.transitRatePerHour
        val useTransit = model.absorptionModel == PkAbsorptionModel.TRANSIT_COMPARTMENTS &&
            model.transitCount > 0 && transitRateVal != null
        val transitN = if (useTransit) model.transitCount else 0
        val ktr = if (useTransit) transitRateVal * kaScale else 0.0

        // Supports both standard FIRST_ORDER depot and dual-rate Savic TRANSIT -> DEPOT (ktr ramp + slow ka tail)
        val hasDepot = (model.absorptionModel == PkAbsorptionModel.FIRST_ORDER || useTransit) && ka != null
        val hasPeriph2 = v2 != null && q2 != null
        val hasPeriph3 = v3 != null && q3 != null
        val met = model.metabolite
        val nonlinear = model.nonlinear

        // State vector layout:
        // [depot? | transit_0..transit_(N-1) | central | periph2? | periph3? | metabolite?]
        var idx = 0
        val idxDepot = if (hasDepot) idx++ else -1
        val idxTransitStart = if (transitN > 0) idx else -1
        idx += transitN
        val idxCentral = idx++
        val idxPeriph2 = if (hasPeriph2) idx++ else -1
        val idxPeriph3 = if (hasPeriph3) idx++ else -1
        val idxMetabolite = if (met != null) idx++ else -1
        val stateSize = idx

        val impulses = mutableListOf<BolusOrDepotImpulse>()
        val infusions = mutableListOf<ActiveInfusion>()

        for (dose in doses) {
            val dur = dose.infusionDurationHours ?: model.defaultInfusionDurationHours
            when {
                model.absorptionModel == PkAbsorptionModel.ZERO_ORDER && dur != null && dur > 0.0 -> {
                    val start = dose.timeHours + model.lagTimeHours
                    val totalAmount = dose.doseMg * model.effectiveBioavailabilityF
                    infusions += ActiveInfusion(
                        startHours = start,
                        endHours = start + dur,
                        rateMgPerHour = totalAmount / dur
                    )
                }
                model.absorptionModel == PkAbsorptionModel.INSTANT_BOLUS || (!hasDepot && transitN == 0) -> {
                    impulses += BolusOrDepotImpulse(
                        timeHours = dose.timeHours,
                        amountMg = dose.doseMg * model.effectiveBioavailabilityF,
                        intoCentralDirectly = true
                    )
                }
                else -> {
                    impulses += BolusOrDepotImpulse(
                        timeHours = dose.timeHours + model.lagTimeHours,
                        amountMg = dose.doseMg * model.effectiveBioavailabilityF,
                        intoCentralDirectly = false
                    )
                }
            }
        }

        // Collect all breakpoints: earliest dose/infusion start, impulses, infusion boundaries, and grid times.
        val timeSet = mutableSetOf<Double>()
        grid.forEach { timeSet += it }
        impulses.forEach { timeSet += it.timeHours }
        infusions.forEach {
            timeSet += it.startHours
            timeSet += it.endHours
        }
        val minT = min(grid.first(), timeSet.minOrNull() ?: grid.first())
        val maxT = grid.last()
        val timeline = timeSet.filter { it in minT..maxT }.sorted()

        val impulsesByIndex = impulses.sortedBy { it.timeHours }
        var impulseCursor = 0

        val state = DoubleArray(stateSize)
        val outParent = DoubleArray(grid.size)
        val outMet = if (idxMetabolite >= 0) DoubleArray(grid.size) else null

        val derivative: (Double, DoubleArray, DoubleArray) -> Unit = { t, y, dydt ->
            for (i in 0 until stateSize) dydt[i] = 0.0

            // Absorption inflow to central (supports pure FIRST_ORDER, equal-rate TRANSIT, and dual-rate TRANSIT -> DEPOT)
            var inflowToCentral = 0.0
            if (transitN > 0) {
                var transitExit = 0.0
                for (k in 0 until transitN) {
                    val cur = idxTransitStart + k
                    val outFlow = ktr * y[cur]
                    dydt[cur] -= outFlow
                    if (k + 1 < transitN) {
                        dydt[cur + 1] += outFlow
                    } else {
                        transitExit = outFlow
                    }
                }
                if (idxDepot >= 0 && ka != null) {
                    val absRate = ka * y[idxDepot]
                    dydt[idxDepot] = transitExit - absRate
                    inflowToCentral += absRate
                } else {
                    inflowToCentral += transitExit
                }
            } else if (idxDepot >= 0 && ka != null) {
                val absRate = ka * y[idxDepot]
                dydt[idxDepot] = -absRate
                inflowToCentral += absRate
            }

            // Active zero-order infusions
            for (inf in infusions) {
                if (t >= inf.startHours - 1e-12 && t < inf.endHours - 1e-12) {
                    inflowToCentral += inf.rateMgPerHour
                }
            }

            val a1 = y[idxCentral]
            val c1 = a1 / v1
            var centralOutflow = k10 * a1

            if (nonlinear != null && nonlinear.vmaxMgPerHour > 0.0 && nonlinear.kmMgPerLiter > 0.0) {
                centralOutflow += (nonlinear.vmaxMgPerHour * c1) / (nonlinear.kmMgPerLiter + c1)
            }

            var dCentral = inflowToCentral - centralOutflow

            if (idxPeriph2 >= 0) {
                val flux12 = k12 * a1 - k21 * y[idxPeriph2]
                dCentral -= flux12
                dydt[idxPeriph2] = flux12
            }

            if (idxPeriph3 >= 0) {
                val flux13 = k13 * a1 - k31 * y[idxPeriph3]
                dCentral -= flux13
                dydt[idxPeriph3] = flux13
            }

            if (idxMetabolite >= 0 && met != null) {
                val metFormation = met.kMetPerHour * a1
                val metElim = (met.clmLitersPerHour / met.vmLiters) * y[idxMetabolite]
                dCentral -= metFormation
                dydt[idxMetabolite] = metFormation - metElim
            }

            dydt[idxCentral] = dCentral
        }

        var currentT = minT
        var gridIdx = 0

        fun applyImpulsesUpTo(targetT: Double) {
            while (impulseCursor < impulsesByIndex.size && impulsesByIndex[impulseCursor].timeHours <= targetT + 1e-11) {
                val imp = impulsesByIndex[impulseCursor++]
                if (imp.intoCentralDirectly) {
                    state[idxCentral] += imp.amountMg
                } else if (idxTransitStart >= 0) {
                    state[idxTransitStart] += imp.amountMg
                } else if (idxDepot >= 0) {
                    state[idxDepot] += imp.amountMg
                } else {
                    state[idxCentral] += imp.amountMg
                }
            }
        }

        // Apply any impulses strictly before minT (none expected since minT <= earliest impulse)
        for (targetT in timeline) {
            if (targetT > currentT + 1e-12) {
                DormandPrinceRK45Solver.integrateInterval(
                    tStart = currentT,
                    tEnd = targetT,
                    y = state,
                    derivative = derivative
                )
                currentT = targetT
            }
            applyImpulsesUpTo(currentT)

            while (gridIdx < grid.size && grid[gridIdx] <= currentT + 1e-11) {
                outParent[gridIdx] = state[idxCentral] / v1
                if (outMet != null && met != null) {
                    outMet[gridIdx] = state[idxMetabolite] / met.vmLiters
                }
                gridIdx++
            }
        }

        return TrajectoryOutput(outParent, outMet)
    }

    private fun computeMetrics(
        points: List<PkCurvePoint>,
        doses: List<PkDoseEvent>,
        resolved: ResolvedOdeModel,
        relativeScale: Double
    ): PkSummaryMetrics {
        if (points.isEmpty()) {
            return PkSummaryMetrics(0.0, 0.0, null, 0.0, null, null)
        }

        var cmax = -1.0
        var tmax = points.first().timeHours
        for (p in points) {
            if (p.median > cmax) {
                cmax = p.median
                tmax = p.timeHours
            }
        }
        if (cmax < 0.0) cmax = 0.0

        val aucWindow = trapezoidalAuc(points)

        var ctrough: Double? = null
        var cssAvg: Double? = null
        var accumulationRatio: Double? = null

        if (doses.size >= 2) {
            val lastDoseT = doses.last().timeHours
            val prevDoseT = doses[doses.size - 2].timeHours
            val tau = lastDoseT - prevDoseT
            if (tau > 1e-6) {
                // Prefer the interval following the last dose if covered, else the interval preceding it.
                val intervalStart: Double
                val intervalEnd: Double
                if (points.last().timeHours >= lastDoseT + tau - 1e-6) {
                    intervalStart = lastDoseT
                    intervalEnd = lastDoseT + tau
                } else {
                    intervalStart = prevDoseT
                    intervalEnd = lastDoseT
                }
                val intervalPts = points.filter { it.timeHours in intervalStart..intervalEnd }
                if (intervalPts.size >= 2) {
                    ctrough = intervalPts.minOf { it.median }
                    val intervalAuc = trapezoidalAuc(intervalPts)
                    cssAvg = intervalAuc / (intervalPts.last().timeHours - intervalPts.first().timeHours)
                }
            }

            // Accumulation ratio Rac = multi-dose Cmax / single-dose Cmax (same first dose amount)
            val firstDose = doses.first()
            val singleHorizon = max(24.0, (doses.last().timeHours - firstDose.timeHours).coerceAtMost(72.0))
            val singleGrid = DoubleArray(160) { i -> singleHorizon * i / 159.0 }
            val singleTraj = integrateSingleTrajectory(
                model = resolved,
                doses = listOf(PkDoseEvent(0.0, firstDose.doseMg, firstDose.route, firstDose.infusionDurationHours)),
                grid = singleGrid,
                clScale = 1.0,
                v1Scale = 1.0,
                kaScale = 1.0,
                q2Scale = 1.0,
                v2Scale = 1.0
            )
            val singlePeak = (singleTraj.parentConcentrations.maxOrNull() ?: 0.0) * relativeScale
            if (singlePeak > 1e-12) {
                accumulationRatio = cmax / singlePeak
            }
        }

        return PkSummaryMetrics(
            cmax = cmax,
            tmaxHours = tmax,
            ctrough = ctrough,
            aucWindow = aucWindow,
            cssAvg = cssAvg,
            accumulationRatio = accumulationRatio
        )
    }

    private fun trapezoidalAuc(points: List<PkCurvePoint>): Double {
        var auc = 0.0
        for (i in 0 until points.size - 1) {
            val dt = points[i + 1].timeHours - points[i].timeHours
            if (dt > 0.0) {
                auc += 0.5 * (points[i].median + points[i + 1].median) * dt
            }
        }
        return auc
    }

    private fun cvToOmega(cvPercent: Double?): Double {
        if (cvPercent == null || !cvPercent.isFinite() || cvPercent <= 0.0) return 0.0
        val cv = cvPercent / 100.0
        return sqrt(ln(1.0 + cv * cv))
    }

    private fun nextGaussian(rng: Random): Double {
        val u1 = max(1e-12, rng.nextDouble())
        val u2 = rng.nextDouble()
        return sqrt(-2.0 * ln(u1)) * cos(2.0 * PI * u2)
    }

    private fun quantile(sorted: DoubleArray, q: Double): Double {
        if (sorted.isEmpty()) return 0.0
        if (sorted.size == 1) return sorted[0]
        val pos = q.coerceIn(0.0, 1.0) * (sorted.size - 1)
        val lo = pos.toInt()
        val hi = min(sorted.size - 1, lo + 1)
        val frac = pos - lo
        return sorted[lo] * (1.0 - frac) + sorted[hi] * frac
    }
}

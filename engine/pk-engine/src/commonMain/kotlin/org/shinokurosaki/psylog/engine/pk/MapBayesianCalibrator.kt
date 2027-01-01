package org.shinokurosaki.psylog.engine.pk

import org.shinokurosaki.psylog.core.common.RecordedTime
import org.shinokurosaki.psylog.core.domain.model.PkAbsorptionModel
import org.shinokurosaki.psylog.core.domain.model.PkCompartmentParams
import org.shinokurosaki.psylog.core.domain.model.PkIivParams
import org.shinokurosaki.psylog.core.domain.model.PkObservation
import org.shinokurosaki.psylog.core.domain.model.PkParameterProfile
import org.shinokurosaki.psylog.core.domain.model.PkParameterSource
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

internal data class ResolvedModelSummary(
    val isRelativeMode: Boolean,
    val v1Liters: Double,
    val clLitersPerHour: Double,
    val kaPerHour: Double?,
    val absorptionModel: PkAbsorptionModel,
    val concentrationUnit: String,
    val clCvPercent: Double?,
    val v1CvPercent: Double?
)

/**
 * MAP (Maximum A Posteriori) Bayesian TDM calibrator.
 *
 * Optimizes individual random effects eta = (eta_CL, eta_V1) via:
 *   J(eta) = (eta_CL / omega_CL)^2 + (eta_V1 / omega_V1)^2
 *          + sum_j ((C_obs,j - C_hat,j(eta)) / sigma_j)^2
 * using a coarse 2D grid followed by Nelder-Mead simplex refinement and a 2x2 Laplace Hessian
 * to compute shrunken posterior IIV uncertainty.
 *
 * For Tier 3/4 relative profiles (no prior Vd/F or Cmax), anchors apparent Vd/F from the lab
 * observations first, upgrading the model to an absolute lab-calibrated concentration curve.
 */
object MapBayesianCalibrator : BayesianEstimator {

    private const val DEFAULT_PRIOR_CL_CV_PCT = 30.0
    private const val DEFAULT_PRIOR_V1_CV_PCT = 25.0
    private const val ETA_BOUND = 2.0 // exp(-2)=0.135x .. exp(+2)=7.39x

    override fun estimateIndividualized(
        prior: PkParameterProfile,
        doses: List<PkDoseEvent>,
        observations: List<PkObservation>,
        covariates: PkPatientCovariates
    ): PkParameterProfile {
        if (doses.isEmpty() || observations.isEmpty()) return prior
        // Without an epoch baseline in this raw interface, treat observation timestamps relative to first observation at 0 if needed.
        val firstObsMillis = observations.minOf { it.sampledAt.epochMillis }
        val obsPoints = observations.mapNotNull { obs ->
            val raw = obs.concentration.value.raw.toDoubleOrNull() ?: return@mapNotNull null
            val mgPerL = PkUnitConverter.toMgPerLiter(raw, obs.concentration.unit) ?: return@mapNotNull null
            val tH = (obs.sampledAt.epochMillis - firstObsMillis) / 3_600_000.0
            PkObservationPoint(
                timeHours = tH,
                concentrationMgPerLiter = mgPerL,
                displayConcentration = raw,
                displayUnit = obs.concentration.unit,
                observationId = obs.id.value
            )
        }
        return calibrate(
            PkCalibrationRequest(
                priorProfile = prior,
                doses = doses,
                observations = obsPoints,
                covariates = covariates
            )
        ).calibratedProfile
    }

    fun calibrate(request: PkCalibrationRequest): PkCalibrationResult {
        val warnings = mutableListOf<String>()
        val validDoses = request.doses
            .filter { it.doseMg.isFinite() && it.doseMg > 0.0 && it.timeHours.isFinite() }
            .sortedBy { it.timeHours }
        if (validDoses.isEmpty()) {
            warnings += "Cannot calibrate without at least one positive dose event."
            return uncalibrated(request.priorProfile, warnings)
        }

        val earliestDoseT = validDoses.first().timeHours
        val validObs = request.observations
            .filter {
                it.timeHours.isFinite() &&
                    it.timeHours >= earliestDoseT - 1e-6 &&
                    it.concentrationMgPerLiter.isFinite() &&
                    it.concentrationMgPerLiter > 0.0
            }
            .sortedBy { it.timeHours }

        if (validObs.isEmpty()) {
            warnings += "No valid positive laboratory observations occurring after the first dose."
            return uncalibrated(request.priorProfile, warnings)
        }

        val obsTimes = DoubleArray(validObs.size) { validObs[it].timeHours }
        val priorEval = PkEngine.evaluateMgPerLiterAtTimes(
            profile = request.priorProfile,
            doses = validDoses,
            covariates = request.covariates,
            queryTimesHours = obsTimes
        )
        if (priorEval == null) {
            warnings += "Prior PK profile lacks minimum parameters (provide at least half-life t1/2 or V1 & CL)."
            return uncalibrated(request.priorProfile, warnings)
        }

        var (summary, priorPredsMgPerL) = priorEval
        var workingProfile = request.priorProfile
        var anchoredFromRelative = false

        // If prior is Tier 3/4 relative mode (unit volume V1=1 L), anchor apparent Vd/F from lab measurements first!
        if (summary.isRelativeMode) {
            val ratios = validObs.indices.mapNotNull { i ->
                val predUnit = priorPredsMgPerL[i]
                val obsVal = validObs[i].concentrationMgPerLiter
                if (predUnit > 1e-12 && obsVal > 1e-12) predUnit / obsVal else null
            }
            if (ratios.isEmpty()) {
                warnings += "Predicted concentration is zero at all observation times; check dosing/sampling times."
                return uncalibrated(request.priorProfile, warnings)
            }
            // Geometric mean of apparent Vd/F across observations
            val anchoredVdL = exp(ratios.map { ln(it) }.average())
            val ke = summary.clLitersPerHour / summary.v1Liters
            val anchoredClLPerH = ke * anchoredVdL
            val targetUnit = validObs.first().displayUnit.ifBlank { "ng/mL" }

            // Reverse body-weight allometric scaling back to reference weight so stored profile stays normalized!
            val safeWeight = request.covariates.bodyWeightKg.takeIf { it.isFinite() && it > 0.0 } ?: 70.0
            val refWeight = workingProfile.referenceWeightKg.takeIf { it.isFinite() && it > 0.0 } ?: 70.0
            val clWeightFactor = (safeWeight / refWeight).pow(0.75)
            val vWeightFactor = (safeWeight / refWeight).pow(1.0)

            workingProfile = workingProfile.copy(
                compartment = workingProfile.compartment.copy(
                    v1Liters = anchoredVdL / vWeightFactor,
                    clLitersPerHour = anchoredClLPerH / clWeightFactor,
                    isApparentOverF = true
                ),
                absorption = workingProfile.absorption.copy(
                    model = summary.absorptionModel,
                    kaPerHour = summary.kaPerHour
                ),
                nca = workingProfile.nca.copy(concentrationUnit = targetUnit),
                updatedAt = RecordedTime.now()
            )
            anchoredFromRelative = true
            warnings += "RELATIVE_ANCHORED: Anchored apparent Vd/F (${round2(anchoredVdL)} L) from lab observation(s)."

            val reEval = PkEngine.evaluateMgPerLiterAtTimes(
                profile = workingProfile,
                doses = validDoses,
                covariates = request.covariates,
                queryTimesHours = obsTimes
            ) ?: return uncalibrated(request.priorProfile, warnings)
            summary = reEval.first
            priorPredsMgPerL = reEval.second
        } else if (workingProfile.compartment.v1Liters == null || workingProfile.compartment.clLitersPerHour == null) {
            // Materialize NCA-inverted V1/CL onto the working profile so we can cleanly scale them.
            val safeWeight = request.covariates.bodyWeightKg.takeIf { it.isFinite() && it > 0.0 } ?: 70.0
            val refWeight = workingProfile.referenceWeightKg.takeIf { it.isFinite() && it > 0.0 } ?: 70.0
            val clWeightFactor = (safeWeight / refWeight).pow(0.75)
            val vWeightFactor = (safeWeight / refWeight).pow(1.0)
            workingProfile = workingProfile.copy(
                compartment = workingProfile.compartment.copy(
                    v1Liters = summary.v1Liters / vWeightFactor,
                    clLitersPerHour = summary.clLitersPerHour / clWeightFactor,
                    isApparentOverF = true
                ),
                absorption = workingProfile.absorption.copy(
                    model = summary.absorptionModel,
                    kaPerHour = summary.kaPerHour ?: workingProfile.absorption.kaPerHour
                )
            )
        }

        val hasPriorIiv = (summary.clCvPercent ?: 0.0) > 0.0 || (summary.v1CvPercent ?: 0.0) > 0.0
        val priorClCv = summary.clCvPercent?.takeIf { it > 0.0 } ?: DEFAULT_PRIOR_CL_CV_PCT
        val priorV1Cv = summary.v1CvPercent?.takeIf { it > 0.0 } ?: DEFAULT_PRIOR_V1_CV_PCT
        if (!hasPriorIiv) {
            warnings += "PRIOR_IIV_ESTIMATED: Prior profile lacked IIV CV%; MAP shrinkage used default priors (CL ${DEFAULT_PRIOR_CL_CV_PCT}%, V1 ${DEFAULT_PRIOR_V1_CV_PCT}%)."
        }

        val omegaCl = cvToOmega(priorClCv)
        val omegaV1 = cvToOmega(priorV1Cv)
        val propErr = request.assayProportionalError.coerceIn(0.02, 0.50)

        // Fixed observation-referenced sigma avoids variance-inflation bias in MAP objective.
        val sigmas = DoubleArray(validObs.size) { i ->
            max(propErr * validObs[i].concentrationMgPerLiter, 1e-6)
        }

        fun objective(etaCl: Double, etaV1: Double): Double {
            if (abs(etaCl) > ETA_BOUND || abs(etaV1) > ETA_BOUND) {
                return 1e18 + (etaCl * etaCl + etaV1 * etaV1) * 1e6
            }
            val clScale = exp(etaCl)
            val v1Scale = exp(etaV1)
            val eval = PkEngine.evaluateMgPerLiterAtTimes(
                profile = workingProfile,
                doses = validDoses,
                covariates = request.covariates,
                queryTimesHours = obsTimes,
                clScale = clScale,
                v1Scale = v1Scale
            ) ?: return 1e18
            val preds = eval.second

            var loss = (etaCl * etaCl) / (omegaCl * omegaCl) + (etaV1 * etaV1) / (omegaV1 * omegaV1)
            for (i in validObs.indices) {
                val residual = validObs[i].concentrationMgPerLiter - preds[i]
                val weighted = residual / sigmas[i]
                loss += weighted * weighted
            }
            return loss
        }

        val priorObjective = objective(0.0, 0.0)

        // Stage 1: Coarse 7x7 grid search on [-1.2, 1.2]^2 to locate global basin reliably.
        var bestEtaCl = 0.0
        var bestEtaV1 = 0.0
        var bestLoss = priorObjective
        val gridValues = doubleArrayOf(-1.2, -0.8, -0.4, 0.0, 0.4, 0.8, 1.2)
        for (gCl in gridValues) {
            for (gV1 in gridValues) {
                val loss = objective(gCl, gV1)
                if (loss < bestLoss) {
                    bestLoss = loss
                    bestEtaCl = gCl
                    bestEtaV1 = gV1
                }
            }
        }

        // Stage 2: 2D Nelder-Mead simplex refinement around best grid point.
        val (optEtaCl, optEtaV1, optLoss) = nelderMead2D(
            startX = bestEtaCl,
            startY = bestEtaV1,
            initialStep = 0.25,
            objective = ::objective
        )

        val clMultiplier = exp(optEtaCl)
        val v1Multiplier = exp(optEtaV1)

        val postEval = PkEngine.evaluateMgPerLiterAtTimes(
            profile = workingProfile,
            doses = validDoses,
            covariates = request.covariates,
            queryTimesHours = obsTimes,
            clScale = clMultiplier,
            v1Scale = v1Multiplier
        ) ?: return uncalibrated(request.priorProfile, warnings)
        val postPredsMgPerL = postEval.second

        // Compute Laplace 2x2 numerical Hessian to estimate shrunken posterior uncertainty.
        val posteriorIiv = if (request.usePosteriorUncertainty) {
            computePosteriorIiv(
                etaCl = optEtaCl,
                etaV1 = optEtaV1,
                omegaClPrior = omegaCl,
                omegaV1Prior = omegaV1,
                existingIiv = workingProfile.iiv,
                objective = ::objective
            )
        } else {
            workingProfile.iiv
        }

        val displayUnit = summary.concentrationUnit
        val fits = validObs.indices.map { i ->
            val obs = validObs[i]
            val obsDisplay = PkUnitConverter.fromMgPerLiter(obs.concentrationMgPerLiter, displayUnit)
            val priorDisplay = PkUnitConverter.fromMgPerLiter(priorPredsMgPerL[i], displayUnit)
            val postDisplay = PkUnitConverter.fromMgPerLiter(postPredsMgPerL[i], displayUnit)
            val priorErrPct = if (obsDisplay > 1e-12) ((priorDisplay - obsDisplay) / obsDisplay) * 100.0 else 0.0
            val postErrPct = if (obsDisplay > 1e-12) ((postDisplay - obsDisplay) / obsDisplay) * 100.0 else 0.0
            PkObservationFit(
                timeHours = obs.timeHours,
                observedDisplay = obsDisplay,
                predictedPriorDisplay = priorDisplay,
                predictedPosteriorDisplay = postDisplay,
                displayUnit = displayUnit,
                priorErrorPercent = priorErrPct,
                posteriorErrorPercent = postErrPct
            )
        }

        if (abs(optEtaCl) >= ETA_BOUND - 0.15 || abs(optEtaV1) >= ETA_BOUND - 0.15) {
            warnings += "EXTREME_SHIFT: Calibration hit physiological parameter bounds (CL x${round2(clMultiplier)}, V1 x${round2(v1Multiplier)}); verify dose history, sampling time, and concentration units."
        }
        if (fits.any { abs(it.posteriorErrorPercent) > 40.0 }) {
            warnings += "HIGH_RESIDUAL: One or more lab observations still deviate >40% after MAP calibration; check for outliers, unit mismatch, or missed doses."
        }

        val baseV1 = workingProfile.compartment.v1Liters ?: summary.v1Liters
        val baseCl = workingProfile.compartment.clLitersPerHour ?: summary.clLitersPerHour
        val calibratedProfile = workingProfile.copy(
            source = PkParameterSource.USER_CUSTOM,
            compartment = PkCompartmentParams(
                v1Liters = baseV1 * v1Multiplier,
                clLitersPerHour = baseCl * clMultiplier,
                v2Liters = workingProfile.compartment.v2Liters,
                q2LitersPerHour = workingProfile.compartment.q2LitersPerHour,
                v3Liters = workingProfile.compartment.v3Liters,
                q3LitersPerHour = workingProfile.compartment.q3LitersPerHour,
                isApparentOverF = workingProfile.compartment.isApparentOverF
            ),
            iiv = posteriorIiv,
            notes = buildString {
                if (!workingProfile.notes.isNullOrBlank()) {
                    append(workingProfile.notes)
                    append(" | ")
                }
                append("MAP calibrated (${validObs.size} lab pts: CL x${round2(clMultiplier)}, V1 x${round2(v1Multiplier)})")
                if (anchoredFromRelative) append(" [anchored from relative]")
            },
            updatedAt = RecordedTime.now()
        )

        return PkCalibrationResult(
            calibrated = true,
            calibratedProfile = calibratedProfile,
            etaCl = optEtaCl,
            etaV1 = optEtaV1,
            clMultiplier = clMultiplier,
            v1Multiplier = v1Multiplier,
            priorObjective = priorObjective,
            posteriorObjective = optLoss,
            observationFits = fits,
            warnings = warnings
        )
    }

    private fun computePosteriorIiv(
        etaCl: Double,
        etaV1: Double,
        omegaClPrior: Double,
        omegaV1Prior: Double,
        existingIiv: PkIivParams?,
        objective: (Double, Double) -> Double
    ): PkIivParams {
        val h = 1e-2
        val f00 = objective(etaCl, etaV1)
        val fpx = objective(etaCl + h, etaV1)
        val fmx = objective(etaCl - h, etaV1)
        val fpy = objective(etaCl, etaV1 + h)
        val fmy = objective(etaCl, etaV1 - h)
        val fpp = objective(etaCl + h, etaV1 + h)
        val fpm = objective(etaCl + h, etaV1 - h)
        val fmp = objective(etaCl - h, etaV1 + h)
        val fmm = objective(etaCl - h, etaV1 - h)

        // J = -2 * log posterior => Posterior precision matrix P = 0.5 * Hessian(J)
        val p11 = max(0.5 * (fpx - 2.0 * f00 + fmx) / (h * h), 1.0 / (omegaClPrior * omegaClPrior))
        val p22 = max(0.5 * (fpy - 2.0 * f00 + fmy) / (h * h), 1.0 / (omegaV1Prior * omegaV1Prior))
        val p12 = 0.5 * (fpp - fpm - fmp + fmm) / (4.0 * h * h)

        val det = p11 * p22 - p12 * p12
        val omegaClPost: Double
        val omegaV1Post: Double
        if (det > 1e-9 && p11 > 0.0 && p22 > 0.0) {
            omegaClPost = min(omegaClPrior, sqrt(max(1e-6, p22 / det)))
            omegaV1Post = min(omegaV1Prior, sqrt(max(1e-6, p11 / det)))
        } else {
            omegaClPost = min(omegaClPrior, sqrt(1.0 / p11))
            omegaV1Post = min(omegaV1Prior, sqrt(1.0 / p22))
        }

        return (existingIiv ?: PkIivParams()).copy(
            clCvPercent = omegaToCvPercent(omegaClPost),
            v1CvPercent = omegaToCvPercent(omegaV1Post)
        )
    }

    private data class Point2D(val x: Double, val y: Double, val f: Double)

    private fun nelderMead2D(
        startX: Double,
        startY: Double,
        initialStep: Double,
        objective: (Double, Double) -> Double,
        maxIter: Int = 120,
        tol: Double = 1e-5
    ): Triple<Double, Double, Double> {
        val simplex = arrayOf(
            Point2D(startX, startY, objective(startX, startY)),
            Point2D(startX + initialStep, startY, objective(startX + initialStep, startY)),
            Point2D(startX, startY + initialStep, objective(startX, startY + initialStep))
        )

        repeat(maxIter) {
            simplex.sortBy { it.f }
            val best = simplex[0]
            val second = simplex[1]
            val worst = simplex[2]

            val spread = max(abs(worst.x - best.x), abs(worst.y - best.y))
            if (spread < tol && abs(worst.f - best.f) < tol) {
                return Triple(best.x, best.y, best.f)
            }

            val cx = 0.5 * (best.x + second.x)
            val cy = 0.5 * (best.y + second.y)

            // Reflection
            val rx = cx + (cx - worst.x)
            val ry = cy + (cy - worst.y)
            val rf = objective(rx, ry)

            if (rf < best.f) {
                // Expansion
                val ex = cx + 2.0 * (rx - cx)
                val ey = cy + 2.0 * (ry - cy)
                val ef = objective(ex, ey)
                simplex[2] = if (ef < rf) Point2D(ex, ey, ef) else Point2D(rx, ry, rf)
            } else if (rf < second.f) {
                simplex[2] = Point2D(rx, ry, rf)
            } else {
                // Contraction
                val contX = if (rf < worst.f) cx + 0.5 * (rx - cx) else cx + 0.5 * (worst.x - cx)
                val contY = if (rf < worst.f) cy + 0.5 * (ry - cy) else cy + 0.5 * (worst.y - cy)
                val contF = objective(contX, contY)
                if (contF < min(rf, worst.f)) {
                    simplex[2] = Point2D(contX, contY, contF)
                } else {
                    // Shrink toward best
                    val nx1 = best.x + 0.5 * (second.x - best.x)
                    val ny1 = best.y + 0.5 * (second.y - best.y)
                    val nx2 = best.x + 0.5 * (worst.x - best.x)
                    val ny2 = best.y + 0.5 * (worst.y - best.y)
                    simplex[1] = Point2D(nx1, ny1, objective(nx1, ny1))
                    simplex[2] = Point2D(nx2, ny2, objective(nx2, ny2))
                }
            }
        }

        simplex.sortBy { it.f }
        return Triple(simplex[0].x, simplex[0].y, simplex[0].f)
    }

    private fun uncalibrated(prior: PkParameterProfile, warnings: List<String>): PkCalibrationResult {
        return PkCalibrationResult(
            calibrated = false,
            calibratedProfile = prior,
            etaCl = 0.0,
            etaV1 = 0.0,
            clMultiplier = 1.0,
            v1Multiplier = 1.0,
            priorObjective = 0.0,
            posteriorObjective = 0.0,
            observationFits = emptyList(),
            warnings = warnings
        )
    }

    private fun cvToOmega(cvPercent: Double): Double {
        val cv = max(1.0, cvPercent) / 100.0
        return sqrt(ln(1.0 + cv * cv))
    }

    private fun omegaToCvPercent(omega: Double): Double {
        return sqrt(max(0.0, exp(omega * omega) - 1.0)) * 100.0
    }

    private fun round2(v: Double): String = (kotlin.math.round(v * 100.0) / 100.0).toString()
}

package org.shinokurosaki.psylog.engine.pk

import org.shinokurosaki.psylog.core.domain.model.PkParameterProfile

data class PkObservationPoint(
    val timeHours: Double,
    val concentrationMgPerLiter: Double,
    val displayConcentration: Double,
    val displayUnit: String,
    val observationId: String? = null
)

data class PkCalibrationRequest(
    val priorProfile: PkParameterProfile,
    val doses: List<PkDoseEvent>,
    val observations: List<PkObservationPoint>,
    val covariates: PkPatientCovariates = PkPatientCovariates(),
    val assayProportionalError: Double = 0.15,
    val usePosteriorUncertainty: Boolean = true
)

data class PkObservationFit(
    val timeHours: Double,
    val observedDisplay: Double,
    val predictedPriorDisplay: Double,
    val predictedPosteriorDisplay: Double,
    val displayUnit: String,
    val priorErrorPercent: Double,
    val posteriorErrorPercent: Double
)

data class PkCalibrationResult(
    val calibrated: Boolean,
    val calibratedProfile: PkParameterProfile,
    val etaCl: Double,
    val etaV1: Double,
    val clMultiplier: Double,
    val v1Multiplier: Double,
    val priorObjective: Double,
    val posteriorObjective: Double,
    val observationFits: List<PkObservationFit>,
    val warnings: List<String>
)

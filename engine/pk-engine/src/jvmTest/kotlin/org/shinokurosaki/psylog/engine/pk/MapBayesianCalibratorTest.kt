package org.shinokurosaki.psylog.engine.pk

import org.shinokurosaki.psylog.core.common.EntityId
import org.shinokurosaki.psylog.core.common.RecordedTime
import org.shinokurosaki.psylog.core.domain.model.AdministrationRoute
import org.shinokurosaki.psylog.core.domain.model.ParameterProvenance
import org.shinokurosaki.psylog.core.domain.model.PkAbsorptionModel
import org.shinokurosaki.psylog.core.domain.model.PkAbsorptionParams
import org.shinokurosaki.psylog.core.domain.model.PkCompartmentParams
import org.shinokurosaki.psylog.core.domain.model.PkConfidenceTier
import org.shinokurosaki.psylog.core.domain.model.PkIivParams
import org.shinokurosaki.psylog.core.domain.model.PkNcaParams
import org.shinokurosaki.psylog.core.domain.model.PkParameterProfile
import org.shinokurosaki.psylog.core.domain.model.PkParameterSource
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class MapBayesianCalibratorTest {

    private val now = RecordedTime(1_700_000_000_000L, "UTC")

    @Test
    fun calibratesFastMetabolizerPeakAndTroughAndShrinksPosteriorUncertainty() {
        val prior = PkParameterProfile(
            id = EntityId("pop-prior"),
            source = PkParameterSource.CATALOG_BUNDLED,
            route = AdministrationRoute.ORAL,
            compartment = PkCompartmentParams(v1Liters = 50.0, clLitersPerHour = 5.0),
            absorption = PkAbsorptionParams(model = PkAbsorptionModel.FIRST_ORDER, kaPerHour = 1.2),
            nca = PkNcaParams(concentrationUnit = "ng/mL"),
            iiv = PkIivParams(clCvPercent = 35.0, v1CvPercent = 30.0),
            updatedAt = now
        )
        val doses = listOf(
            PkDoseEvent(0.0, 50.0),
            PkDoseEvent(12.0, 50.0),
            PkDoseEvent(24.0, 50.0)
        )

        // Generate ground-truth lab samples from an individual with CL = 1.6x, V1 = 0.8x
        val trueEval = PkEngine.evaluateMgPerLiterAtTimes(
            profile = prior,
            doses = doses,
            covariates = PkPatientCovariates(70.0),
            queryTimesHours = doubleArrayOf(26.0, 35.5),
            clScale = 1.6,
            v1Scale = 0.8
        )
        assertNotNull(trueEval)
        val trueMgPerL = trueEval.second
        val observations = listOf(
            PkObservationPoint(26.0, trueMgPerL[0], trueMgPerL[0] * 1000.0, "ng/mL"),
            PkObservationPoint(35.5, trueMgPerL[1], trueMgPerL[1] * 1000.0, "ng/mL")
        )

        val result = MapBayesianCalibrator.calibrate(
            PkCalibrationRequest(
                priorProfile = prior,
                doses = doses,
                observations = observations,
                assayProportionalError = 0.10
            )
        )

        assertTrue(result.calibrated)
        assertTrue(result.clMultiplier > 1.25, "Expected CL multiplier > 1.25, got ${result.clMultiplier}")
        assertTrue(result.v1Multiplier < 0.95, "Expected V1 multiplier < 0.95, got ${result.v1Multiplier}")
        assertTrue(result.posteriorObjective < result.priorObjective)
        assertEquals(2, result.observationFits.size)
        result.observationFits.forEach { fit ->
            assertTrue(
                abs(fit.posteriorErrorPercent) < abs(fit.priorErrorPercent),
                "Posterior error (${fit.posteriorErrorPercent}%) should beat prior (${fit.priorErrorPercent}%)"
            )
            assertTrue(abs(fit.posteriorErrorPercent) < 15.0)
        }

        val postClCv = result.calibratedProfile.iiv?.clCvPercent
        val postV1Cv = result.calibratedProfile.iiv?.v1CvPercent
        assertNotNull(postClCv)
        assertNotNull(postV1Cv)
        assertTrue(postClCv < 35.0, "Posterior CL CV% ($postClCv) should shrink below prior 35%")
        assertTrue(postV1Cv < 30.0, "Posterior V1 CV% ($postV1Cv) should shrink below prior 30%")

        val sim = PkEngine.simulate(
            PkSimulationRequest(
                profile = result.calibratedProfile,
                doses = doses,
                endHours = 48.0,
                monteCarloSamples = 40,
                isMapCalibrated = true
            )
        )
        assertEquals(PkConfidenceTier.MAP_BAYESIAN_CALIBRATED, sim.tier)
        assertTrue(sim.resolvedParameters.any { it.provenance == ParameterProvenance.CALIBRATED_FROM_LAB })
    }

    @Test
    fun singleTroughSampleRegularizesV1WhileAdjustingCl() {
        val prior = PkParameterProfile(
            id = EntityId("trough-prior"),
            source = PkParameterSource.CATALOG_BUNDLED,
            route = AdministrationRoute.ORAL,
            compartment = PkCompartmentParams(v1Liters = 40.0, clLitersPerHour = 4.0),
            absorption = PkAbsorptionParams(kaPerHour = 1.0),
            nca = PkNcaParams(concentrationUnit = "ng/mL"),
            iiv = PkIivParams(clCvPercent = 30.0, v1CvPercent = 25.0),
            updatedAt = now
        )
        val doses = listOf(PkDoseEvent(0.0, 20.0), PkDoseEvent(12.0, 20.0))

        // True slow metabolizer: CL = 0.65x -> noticeably higher trough at t=23.5h
        val trueTrough = PkEngine.evaluateMgPerLiterAtTimes(
            profile = prior,
            doses = doses,
            covariates = PkPatientCovariates(70.0),
            queryTimesHours = doubleArrayOf(23.5),
            clScale = 0.65,
            v1Scale = 1.0
        )!!.second[0]

        val result = MapBayesianCalibrator.calibrate(
            PkCalibrationRequest(
                priorProfile = prior,
                doses = doses,
                observations = listOf(PkObservationPoint(23.5, trueTrough, trueTrough * 1000.0, "ng/mL"))
            )
        )

        assertTrue(result.calibrated)
        assertTrue(result.clMultiplier < 0.88, "Single high trough should lower CL; got ${result.clMultiplier}")
        assertTrue(result.v1Multiplier in 0.75..1.25, "Prior penalty should keep V1 regularized; got ${result.v1Multiplier}")
    }

    @Test
    fun relativeTier3ProfileAnchorsToAbsoluteConcentrationFromSingleLabResult() {
        val tier3Profile = PkParameterProfile(
            id = EntityId("rel-tier3"),
            source = PkParameterSource.USER_CUSTOM,
            route = AdministrationRoute.ORAL,
            nca = PkNcaParams(halfLifeHours = 8.0, tmaxHours = 2.0, concentrationUnit = "ng/mL"),
            updatedAt = now
        )
        val doses = listOf(PkDoseEvent(0.0, 25.0))
        val observedNgPerMl = 180.0

        val result = MapBayesianCalibrator.calibrate(
            PkCalibrationRequest(
                priorProfile = tier3Profile,
                doses = doses,
                observations = listOf(
                    PkObservationPoint(
                        timeHours = 2.0,
                        concentrationMgPerLiter = observedNgPerMl / 1000.0,
                        displayConcentration = observedNgPerMl,
                        displayUnit = "ng/mL"
                    )
                )
            )
        )

        assertTrue(result.calibrated)
        assertTrue(result.warnings.any { it.contains("RELATIVE_ANCHORED") })
        assertNotNull(result.calibratedProfile.compartment.v1Liters)
        assertNotNull(result.calibratedProfile.compartment.clLitersPerHour)

        val sim = PkEngine.simulate(
            PkSimulationRequest(
                profile = result.calibratedProfile,
                doses = doses,
                endHours = 24.0,
                isMapCalibrated = true
            )
        )
        assertTrue(!sim.isRelativeMode)
        assertEquals("ng/mL", sim.concentrationUnit)
        assertTrue(abs(sim.metrics.cmax - observedNgPerMl) < 10.0, "Expected peak ~180 ng/mL, got ${sim.metrics.cmax}")
    }

    @Test
    fun extremeOutlierTriggersWarningInsteadOfSilentCorruption() {
        val prior = PkParameterProfile(
            id = EntityId("outlier-prior"),
            source = PkParameterSource.CATALOG_BUNDLED,
            route = AdministrationRoute.ORAL,
            compartment = PkCompartmentParams(v1Liters = 50.0, clLitersPerHour = 5.0),
            absorption = PkAbsorptionParams(kaPerHour = 1.2),
            nca = PkNcaParams(concentrationUnit = "ng/mL"),
            updatedAt = now
        )
        val doses = listOf(PkDoseEvent(0.0, 10.0))
        // Expected peak is ~160 ng/mL; feed an extreme 20x higher lab value (3200 ng/mL)
        val result = MapBayesianCalibrator.calibrate(
            PkCalibrationRequest(
                priorProfile = prior,
                doses = doses,
                observations = listOf(PkObservationPoint(2.0, 3.2, 3200.0, "ng/mL"))
            )
        )

        assertTrue(result.calibrated)
        assertTrue(
            result.warnings.any { it.contains("EXTREME_SHIFT") || it.contains("HIGH_RESIDUAL") },
            "Expected outlier warning, got ${result.warnings}"
        )
    }
}

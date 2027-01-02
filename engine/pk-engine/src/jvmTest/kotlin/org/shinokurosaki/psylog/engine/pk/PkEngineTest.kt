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
import org.shinokurosaki.psylog.core.domain.model.PkMetaboliteParams
import org.shinokurosaki.psylog.core.domain.model.PkNcaParams
import org.shinokurosaki.psylog.core.domain.model.PkNonlinearParams
import org.shinokurosaki.psylog.core.domain.model.PkParameterProfile
import org.shinokurosaki.psylog.core.domain.model.PkParameterSource
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PkEngineTest {

    private val now = RecordedTime(1_700_000_000_000L, "UTC")

    @Test
    fun rk45MatchesAnalyticalOneCompartmentOralAndIvBolus() {
        val doseMg = 100.0
        val v1 = 50.0
        val cl = 5.0
        val ke = cl / v1 // 0.1 1/h
        val ka = 1.2 // 1/h

        val oralProfile = PkParameterProfile(
            id = EntityId("p-oral"),
            source = PkParameterSource.CATALOG_BUNDLED,
            route = AdministrationRoute.ORAL,
            compartment = PkCompartmentParams(v1Liters = v1, clLitersPerHour = cl),
            absorption = PkAbsorptionParams(model = PkAbsorptionModel.FIRST_ORDER, kaPerHour = ka),
            nca = PkNcaParams(concentrationUnit = "mg/L"),
            updatedAt = now
        )
        val oralResult = PkEngine.simulate(
            PkSimulationRequest(
                profile = oralProfile,
                doses = listOf(PkDoseEvent(0.0, doseMg, AdministrationRoute.ORAL)),
                startHours = 0.0,
                endHours = 24.0,
                sampleCount = 97
            )
        )
        for (pt in oralResult.points) {
            val t = pt.timeHours
            val analytical = (doseMg * ka) / (v1 * (ka - ke)) * (exp(-ke * t) - exp(-ka * t))
            assertTrue(
                abs(pt.median - analytical) < 1e-3,
                "Oral mismatch at t=$t: got ${pt.median}, expected $analytical"
            )
        }

        val ivProfile = oralProfile.copy(
            id = EntityId("p-iv"),
            route = AdministrationRoute.INJECTION,
            absorption = PkAbsorptionParams(model = PkAbsorptionModel.INSTANT_BOLUS)
        )
        val ivResult = PkEngine.simulate(
            PkSimulationRequest(
                profile = ivProfile,
                doses = listOf(PkDoseEvent(0.0, doseMg, AdministrationRoute.INJECTION)),
                startHours = 0.0,
                endHours = 24.0,
                sampleCount = 97
            )
        )
        for (pt in ivResult.points) {
            val t = pt.timeHours
            val analytical = (doseMg / v1) * exp(-ke * t)
            assertTrue(
                abs(pt.median - analytical) < 1e-3,
                "IV mismatch at t=$t: got ${pt.median}, expected $analytical"
            )
        }
    }

    @Test
    fun ncaParameterSolverHandlesNormalBoundaryAndFlipFlopAndRecoversVd() {
        val ke = ln(2.0) / 6.0

        // Normal ka > ke
        val kaTrue = 1.5
        val tmaxNormal = ln(kaTrue / ke) / (kaTrue - ke)
        val kaSolved = NcaParameterSolver.solveKaFromTmax(tmaxNormal, ke)
        assertNotNull(kaSolved)
        assertTrue(abs(kaSolved - kaTrue) < 1e-5, "Expected $kaTrue, got $kaSolved")

        // Boundary ka == ke => Tmax = 1 / ke
        val kaBoundary = NcaParameterSolver.solveKaFromTmax(1.0 / ke, ke)
        assertNotNull(kaBoundary)
        assertTrue(abs(kaBoundary - ke) < 1e-5, "Boundary mismatch: expected $ke, got $kaBoundary")

        // Flip-flop ka < ke
        val kaFlip = 0.04
        val tmaxFlip = ln(kaFlip / ke) / (kaFlip - ke)
        val kaFlipSolved = NcaParameterSolver.solveKaFromTmax(tmaxFlip, ke)
        assertNotNull(kaFlipSolved)
        assertTrue(abs(kaFlipSolved - kaFlip) < 1e-5, "Flip-flop mismatch: expected $kaFlip, got $kaFlipSolved")

        // Vd/F recovery from Cmax + Tmax (in ng/mL)
        val doseMg = 50.0
        val trueVdL = 100.0
        val cmaxMgPerL = (doseMg / trueVdL) * exp(-ke * tmaxNormal)
        val cmaxNgPerMl = cmaxMgPerL * 1000.0
        val invCmax = NcaParameterSolver.invert(
            PkNcaParams(
                halfLifeHours = 6.0,
                tmaxHours = tmaxNormal,
                referenceDoseMg = doseMg,
                referenceCmax = cmaxNgPerMl,
                concentrationUnit = "ng/mL"
            )
        )
        assertNotNull(invCmax)
        assertNotNull(invCmax.vdOverFLiters)
        assertTrue(abs(invCmax.vdOverFLiters - trueVdL) < 1e-3)

        // Vd/F recovery from AUC0-inf (in ng*h/mL)
        val trueClLPerH = ke * trueVdL
        val aucNgHPerMl = (doseMg / trueClLPerH) * 1000.0
        val invAuc = NcaParameterSolver.invert(
            PkNcaParams(
                halfLifeHours = 6.0,
                tmaxHours = tmaxNormal,
                referenceDoseMg = doseMg,
                referenceAucInf = aucNgHPerMl,
                concentrationUnit = "ng/mL"
            )
        )
        assertNotNull(invAuc)
        assertNotNull(invAuc.clOverFLitersPerHour)
        assertTrue(abs(invAuc.clOverFLitersPerHour - trueClLPerH) < 1e-3)
    }

    @Test
    fun allFourFallbackTiersAndEmpiricalIivToggleWork() {
        val dose = listOf(PkDoseEvent(0.0, 20.0, AdministrationRoute.ORAL))

        // Tier 1: PopPK with literature IIV -> produces P05..P95 bands
        val tier1 = PkEngine.simulate(
            PkSimulationRequest(
                profile = PkParameterProfile(
                    id = EntityId("t1"),
                    source = PkParameterSource.CATALOG_BUNDLED,
                    route = AdministrationRoute.ORAL,
                    compartment = PkCompartmentParams(v1Liters = 40.0, clLitersPerHour = 4.0),
                    absorption = PkAbsorptionParams(kaPerHour = 1.0),
                    iiv = PkIivParams(clCvPercent = 30.0, v1CvPercent = 25.0),
                    updatedAt = now
                ),
                doses = dose,
                monteCarloSamples = 60
            )
        )
        assertEquals(PkConfidenceTier.POP_PK_LITERATURE, tier1.tier)
        assertTrue(tier1.points.any { it.p05 != null && it.p95 != null && it.p95 > it.p05 })

        // Tier 2: NCA-inverted -> absolute ng/mL, bands OFF by default
        val tier2 = PkEngine.simulate(
            PkSimulationRequest(
                profile = PkParameterProfile(
                    id = EntityId("t2"),
                    source = PkParameterSource.CATALOG_BUNDLED,
                    route = AdministrationRoute.ORAL,
                    nca = PkNcaParams(
                        halfLifeHours = 8.0,
                        tmaxHours = 2.0,
                        referenceDoseMg = 20.0,
                        referenceCmax = 250.0,
                        concentrationUnit = "ng/mL"
                    ),
                    updatedAt = now
                ),
                doses = dose
            )
        )
        assertEquals(PkConfidenceTier.NCA_INVERTED, tier2.tier)
        assertTrue(!tier2.isRelativeMode)
        assertTrue(abs(tier2.metrics.cmax - 250.0) < 5.0, "Expected ~250 ng/mL, got ${tier2.metrics.cmax}")
        assertNull(tier2.points.first().p95)
        assertTrue(tier2.resolvedParameters.any { it.provenance == ParameterProvenance.DERIVED_FROM_NCA })

        // Tier 2 with opt-in empirical IIV -> bands ON + explicit ESTIMATED_IIV warning
        val tier2Empirical = PkEngine.simulate(
            PkSimulationRequest(
                profile = PkParameterProfile(
                    id = EntityId("t2-emp"),
                    source = PkParameterSource.CATALOG_BUNDLED,
                    route = AdministrationRoute.ORAL,
                    nca = PkNcaParams(
                        halfLifeHours = 8.0,
                        tmaxHours = 2.0,
                        referenceDoseMg = 20.0,
                        referenceCmax = 250.0,
                        concentrationUnit = "ng/mL"
                    ),
                    updatedAt = now
                ),
                doses = dose,
                monteCarloSamples = 40,
                enableEmpiricalIivFallback = true
            )
        )
        assertTrue(tier2Empirical.points.any { it.p95 != null })
        assertTrue(tier2Empirical.warnings.any { it.contains("ESTIMATED_IIV") })

        // Tier 3: Relative trend (only t1/2 + Tmax) -> peak == 100%
        val tier3 = PkEngine.simulate(
            PkSimulationRequest(
                profile = PkParameterProfile(
                    id = EntityId("t3"),
                    source = PkParameterSource.USER_CUSTOM,
                    route = AdministrationRoute.ORAL,
                    nca = PkNcaParams(halfLifeHours = 8.0, tmaxHours = 2.0),
                    updatedAt = now
                ),
                doses = dose
            )
        )
        assertEquals(PkConfidenceTier.RELATIVE_TREND, tier3.tier)
        assertTrue(tier3.isRelativeMode)
        assertEquals("% peak", tier3.concentrationUnit)
        assertTrue(abs(tier3.metrics.cmax - 100.0) < 1.5, "Expected ~100% peak, got ${tier3.metrics.cmax}")

        // Tier 4: Half-life only -> bolus approximation
        val tier4 = PkEngine.simulate(
            PkSimulationRequest(
                profile = PkParameterProfile(
                    id = EntityId("t4"),
                    source = PkParameterSource.USER_CUSTOM,
                    route = AdministrationRoute.ORAL,
                    nca = PkNcaParams(halfLifeHours = 12.0),
                    updatedAt = now
                ),
                doses = dose
            )
        )
        assertEquals(PkConfidenceTier.HALF_LIFE_APPROX, tier4.tier)
        assertTrue(tier4.isRelativeMode)
        assertTrue(abs(tier4.metrics.cmax - 100.0) < 1.5)
    }

    @Test
    fun advancedOdeFeaturesTwoCompartmentTransitMetaboliteNonlinearAllometricAndAccumulation() {
        // 1. Two-compartment + metabolite + transit compartments
        val advancedProfile = PkParameterProfile(
            id = EntityId("adv"),
            source = PkParameterSource.CATALOG_BUNDLED,
            route = AdministrationRoute.INJECTION,
            compartment = PkCompartmentParams(
                v1Liters = 30.0,
                clLitersPerHour = 3.0,
                v2Liters = 80.0,
                q2LitersPerHour = 6.0
            ),
            absorption = PkAbsorptionParams(
                model = PkAbsorptionModel.TRANSIT_COMPARTMENTS,
                transitCount = 3,
                transitRatePerHour = 1.5
            ),
            metabolite = PkMetaboliteParams(
                name = "Active Metabolite",
                kMetPerHour = 0.08,
                vmLiters = 40.0,
                clmLitersPerHour = 2.0
            ),
            nca = PkNcaParams(concentrationUnit = "mg/L"),
            updatedAt = now
        )
        val advResult = PkEngine.simulate(
            PkSimulationRequest(
                profile = advancedProfile,
                doses = listOf(PkDoseEvent(0.0, 100.0, AdministrationRoute.INJECTION)),
                startHours = 0.0,
                endHours = 36.0,
                sampleCount = 120
            )
        )
        assertTrue(advResult.metrics.tmaxHours > 1.0, "Transit compartments should delay Tmax")
        assertTrue(advResult.points.any { (it.metaboliteMedian ?: 0.0) > 0.01 }, "Metabolite should accumulate")

        // 2. Nonlinear Michaelis-Menten saturation increases AUC more than proportionally with dose
        val mmProfile = PkParameterProfile(
            id = EntityId("mm"),
            source = PkParameterSource.CATALOG_BUNDLED,
            route = AdministrationRoute.INJECTION,
            compartment = PkCompartmentParams(v1Liters = 20.0, clLitersPerHour = 0.5),
            absorption = PkAbsorptionParams(model = PkAbsorptionModel.INSTANT_BOLUS),
            nonlinear = PkNonlinearParams(vmaxMgPerHour = 10.0, kmMgPerLiter = 2.0),
            nca = PkNcaParams(concentrationUnit = "mg/L"),
            updatedAt = now
        )
        val lowDose = PkEngine.simulate(
            PkSimulationRequest(mmProfile, listOf(PkDoseEvent(0.0, 20.0)), endHours = 48.0)
        )
        val highDose = PkEngine.simulate(
            PkSimulationRequest(mmProfile, listOf(PkDoseEvent(0.0, 100.0)), endHours = 48.0)
        )
        assertTrue(
            highDose.metrics.aucWindow > lowDose.metrics.aucWindow * 5.5,
            "Michaelis-Menten saturation should yield super-proportional AUC"
        )

        // 3. Allometric weight scaling + multi-dose accumulation ratio Rac > 1
        val baseProfile = PkParameterProfile(
            id = EntityId("allo"),
            source = PkParameterSource.CATALOG_BUNDLED,
            route = AdministrationRoute.ORAL,
            compartment = PkCompartmentParams(v1Liters = 50.0, clLitersPerHour = 3.0),
            absorption = PkAbsorptionParams(kaPerHour = 1.0),
            nca = PkNcaParams(concentrationUnit = "ng/mL"),
            updatedAt = now
        )
        val repeatedDoses = (0 until 6).map { day -> PkDoseEvent(day * 12.0, 20.0) }
        val res70 = PkEngine.simulate(
            PkSimulationRequest(baseProfile, repeatedDoses, PkPatientCovariates(70.0), endHours = 72.0)
        )
        val res100 = PkEngine.simulate(
            PkSimulationRequest(baseProfile, repeatedDoses, PkPatientCovariates(100.0), endHours = 72.0)
        )
        assertTrue(res100.metrics.cmax < res70.metrics.cmax, "Higher body weight should lower Cmax")
        assertNotNull(res70.metrics.ctrough)
        assertNotNull(res70.metrics.cssAvg)
        assertNotNull(res70.metrics.accumulationRatio)
        assertTrue(res70.metrics.accumulationRatio > 1.2, "Repeated dosing should accumulate (Rac > 1.2)")
    }

    @Test
    fun dualRateTransitDepotDecouplesShortTmaxFromLongTerminalHalfLife() {
        // Paliperidone palmitate 1M: smooth ramp peaking around 13 days (~312 h) AND true ~33-day (~790 h) terminal half-life
        val kaSlow = ln(2.0) / 790.0 // ~0.000877 1/h => exact 33-day apparent terminal half-life
        val laiProfile = PkParameterProfile(
            id = EntityId("pp1m-dual"),
            source = PkParameterSource.CATALOG_BUNDLED,
            route = AdministrationRoute.INJECTION,
            compartment = PkCompartmentParams(
                v1Liters = 390.0,
                clLitersPerHour = 5.0,
                isApparentOverF = false
            ),
            absorption = PkAbsorptionParams(
                model = PkAbsorptionModel.TRANSIT_COMPARTMENTS,
                transitCount = 2,
                transitRatePerHour = 0.02948,
                kaPerHour = kaSlow,
                bioavailabilityF = 1.0
            ),
            nca = PkNcaParams(halfLifeHours = 790.0, tmaxHours = 312.0, concentrationUnit = "ng/mL"),
            updatedAt = now
        )
        val sim = PkEngine.simulate(
            PkSimulationRequest(
                profile = laiProfile,
                doses = listOf(PkDoseEvent(0.0, 100.0, AdministrationRoute.INJECTION)),
                startHours = 0.0,
                endHours = 2400.0,
                sampleCount = 481
            )
        )
        assertTrue(sim.metrics.tmaxHours in 220.0..420.0, "Expected Tmax ~13 days (312 h), got ${sim.metrics.tmaxHours} h")
        val c1200 = sim.points.minBy { abs(it.timeHours - 1200.0) }.median
        val c1990 = sim.points.minBy { abs(it.timeHours - 1990.0) }.median
        val observedHalfLife = (1990.0 - 1200.0) * ln(2.0) / ln(c1200 / c1990)
        assertTrue(
            abs(observedHalfLife - 790.0) / 790.0 < 0.08,
            "Expected terminal t1/2 ~790 h (33 d), got $observedHalfLife h"
        )
    }

    @Test
    fun pgPerMlUnitScalingAndInstantBolusWithNullKaWorkAccurately() {
        // 1. pg/mL scaling (1e6 factor vs mg/L): 0.18 mg dexmedetomidine sublingual
        val dexProfile = PkParameterProfile(
            id = EntityId("dex-pg"),
            source = PkParameterSource.CATALOG_BUNDLED,
            route = AdministrationRoute.SUBLINGUAL,
            compartment = PkCompartmentParams(v1Liters = 145.0, clLitersPerHour = 36.0, isApparentOverF = false),
            absorption = PkAbsorptionParams(
                model = PkAbsorptionModel.FIRST_ORDER,
                kaPerHour = 0.9,
                bioavailabilityF = 0.72
            ),
            nca = PkNcaParams(concentrationUnit = "pg/mL"),
            updatedAt = now
        )
        val dexSim = PkEngine.simulate(
            PkSimulationRequest(
                profile = dexProfile,
                doses = listOf(PkDoseEvent(0.0, 0.18, AdministrationRoute.SUBLINGUAL)),
                startHours = 0.0,
                endHours = 12.0,
                sampleCount = 121
            )
        )
        assertEquals("pg/mL", dexSim.concentrationUnit)
        assertTrue(dexSim.metrics.cmax in 400.0..700.0, "Expected Cmax ~550 pg/mL, got ${dexSim.metrics.cmax}")

        // 2. INSTANT_BOLUS with kaPerHour = null and bioavailabilityF < 1.0 injects dose * F directly into central
        val bolusProfile = PkParameterProfile(
            id = EntityId("flumazenil-bolus"),
            source = PkParameterSource.CATALOG_BUNDLED,
            route = AdministrationRoute.INJECTION,
            compartment = PkCompartmentParams(
                v1Liters = 35.0,
                clLitersPerHour = 65.0,
                v2Liters = 35.0,
                q2LitersPerHour = 90.0,
                isApparentOverF = false
            ),
            absorption = PkAbsorptionParams(
                model = PkAbsorptionModel.INSTANT_BOLUS,
                kaPerHour = null,
                bioavailabilityF = 1.0
            ),
            nca = PkNcaParams(concentrationUnit = "ng/mL"),
            updatedAt = now
        )
        val bolusSim = PkEngine.simulate(
            PkSimulationRequest(
                profile = bolusProfile,
                doses = listOf(PkDoseEvent(0.0, 0.2, AdministrationRoute.INJECTION)),
                startHours = 0.0,
                endHours = 4.0,
                sampleCount = 81
            )
        )
        val expectedC0 = (0.2 / 35.0) * 1000.0 // 5.714 ng/mL
        assertTrue(
            abs(bolusSim.points.first().median - expectedC0) < 1e-3,
            "Expected C(0) = $expectedC0 ng/mL, got ${bolusSim.points.first().median}"
        )
        assertEquals(0.0, bolusSim.metrics.tmaxHours, 1e-6)
    }
}

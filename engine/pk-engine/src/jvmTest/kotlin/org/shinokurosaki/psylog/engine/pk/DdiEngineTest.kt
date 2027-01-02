package org.shinokurosaki.psylog.engine.pk

import org.shinokurosaki.psylog.core.common.EntityId
import org.shinokurosaki.psylog.core.common.RecordedTime
import org.shinokurosaki.psylog.core.domain.model.AdministrationRoute
import org.shinokurosaki.psylog.core.domain.model.DrugDdiProfile
import org.shinokurosaki.psylog.core.domain.model.DrugEnzymeModifier
import org.shinokurosaki.psylog.core.domain.model.DrugEnzymeSubstrate
import org.shinokurosaki.psylog.core.domain.model.EnzymeModifierAction
import org.shinokurosaki.psylog.core.domain.model.PdRiskTag
import org.shinokurosaki.psylog.core.domain.model.PkAbsorptionModel
import org.shinokurosaki.psylog.core.domain.model.PkAbsorptionParams
import org.shinokurosaki.psylog.core.domain.model.PkCompartmentParams
import org.shinokurosaki.psylog.core.domain.model.PkNcaParams
import org.shinokurosaki.psylog.core.domain.model.PkParameterProfile
import org.shinokurosaki.psylog.core.domain.model.PkParameterSource
import org.shinokurosaki.psylog.core.domain.model.SubstrateRole
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DdiEngineTest {

    @Test
    fun strongInhibitorReducesVictimClearanceAndRaisesSimulatedAuc() {
        val inhibitorId = EntityId("med-inhibitor")
        val victimId = EntityId("med-victim")

        // Synthetic strong CYP1A2 inhibitor (FDA default activity = 0.15) + major CYP1A2 substrate (fm = 0.80)
        val result = DdiEngine.evaluate(
            listOf(
                DdiActiveDrugInput(
                    medicationId = inhibitorId,
                    displayName = "Inhibitor-A",
                    ddiProfile = DrugDdiProfile(
                        modifiers = listOf(
                            DrugEnzymeModifier(
                                enzyme = "CYP1A2",
                                action = EnzymeModifierAction.STRONG_INHIBITOR
                            )
                        )
                    )
                ),
                DdiActiveDrugInput(
                    medicationId = victimId,
                    displayName = "Victim-B",
                    ddiProfile = DrugDdiProfile(
                        substrates = listOf(
                            DrugEnzymeSubstrate(
                                enzyme = "CYP1A2",
                                fm = 0.80,
                                role = SubstrateRole.MAJOR
                            )
                        )
                    )
                )
            )
        )

        // Expected CL multiplier = (1 - 0.80) + 0.80 * 0.15 = 0.32
        val clMult = result.victimClMultipliers[victimId]
        assertNotNull(clMult)
        assertTrue(abs(clMult - 0.32) < 1e-6, "Expected CL multiplier 0.32, got $clMult")
        assertEquals(DdiProvenance.FDA_CLASS_DEFAULT, result.victimProvenances[victimId])
        assertEquals(1, result.findings.size)
        assertEquals(DdiFindingKind.PK_ENZYME_INHIBITION, result.findings.first().kind)
        assertEquals(DdiSeverity.HIGH, result.findings.first().severity)

        // Verify PkEngine.simulate actually elevates Cmax & AUC when ddiClMultiplier is applied
        val profile = PkParameterProfile(
            id = EntityId("pk-victim"),
            source = PkParameterSource.CATALOG_BUNDLED,
            route = AdministrationRoute.ORAL,
            compartment = PkCompartmentParams(v1Liters = 50.0, clLitersPerHour = 10.0, isApparentOverF = true),
            absorption = PkAbsorptionParams(model = PkAbsorptionModel.FIRST_ORDER, kaPerHour = 1.2),
            nca = PkNcaParams(concentrationUnit = "ng/mL"),
            updatedAt = RecordedTime.now()
        )
        val doses = listOf(PkDoseEvent(0.0, 100.0), PkDoseEvent(12.0, 100.0), PkDoseEvent(24.0, 100.0))

        val baseline = PkEngine.simulate(
            PkSimulationRequest(profile = profile, doses = doses, startHours = 0.0, endHours = 48.0, monteCarloSamples = 0)
        )
        val inhibited = PkEngine.simulate(
            PkSimulationRequest(
                profile = profile,
                doses = doses,
                startHours = 0.0,
                endHours = 48.0,
                monteCarloSamples = 0,
                ddiClMultiplier = clMult,
                isDdiAdjusted = true
            )
        )

        assertTrue(inhibited.metrics.aucWindow > baseline.metrics.aucWindow * 1.8)
        assertTrue(inhibited.metrics.cmax > baseline.metrics.cmax * 1.2)
        assertEquals("DDI 估算（文献外推）", inhibited.confidenceBadge)
        assertTrue(inhibited.warnings.any { it.startsWith("DDI_ESTIMATED:") })
    }

    @Test
    fun dynamicKiModelUsesPerpetratorConcentrationWhenAvailable() {
        val perpId = EntityId("med-perp")
        val victimId = EntityId("med-victim")

        // Ki = 0.05 mg/L, perpetrator C = 0.15 mg/L => enzyme activity = 1 / (1 + 3) = 0.25
        // Victim fm = 0.60 => CL mult = 0.40 + 0.60 * 0.25 = 0.55
        val result = DdiEngine.evaluate(
            listOf(
                DdiActiveDrugInput(
                    medicationId = perpId,
                    displayName = "Perp-Ki",
                    ddiProfile = DrugDdiProfile(
                        modifiers = listOf(
                            DrugEnzymeModifier(
                                enzyme = "CYP2D6",
                                action = EnzymeModifierAction.STRONG_INHIBITOR,
                                kiMgPerLiter = 0.05
                            )
                        )
                    ),
                    currentConcentrationMgPerLiter = 0.15
                ),
                DdiActiveDrugInput(
                    medicationId = victimId,
                    displayName = "Victim-2D6",
                    ddiProfile = DrugDdiProfile(
                        substrates = listOf(
                            DrugEnzymeSubstrate(enzyme = "cyp 2d6", fm = 0.60)
                        )
                    )
                )
            )
        )

        val clMult = result.victimClMultipliers[victimId]
        assertNotNull(clMult)
        assertTrue(abs(clMult - 0.55) < 1e-6, "Expected dynamic Ki CL multiplier 0.55, got $clMult")
        assertEquals(DdiProvenance.DYNAMIC_KI, result.victimProvenances[victimId])
    }

    @Test
    fun strongInducerIncreasesClearanceAndLowersExposure() {
        val inducerId = EntityId("med-inducer")
        val victimId = EntityId("med-victim")

        // Literature foldEffect = 2.5 on CYP3A4, victim fm = 0.80 => CL mult = 0.20 + 0.80 * 2.5 = 2.20
        val result = DdiEngine.evaluate(
            listOf(
                DdiActiveDrugInput(
                    medicationId = inducerId,
                    displayName = "Inducer-3A4",
                    ddiProfile = DrugDdiProfile(
                        modifiers = listOf(
                            DrugEnzymeModifier(
                                enzyme = "CYP3A4",
                                action = EnzymeModifierAction.STRONG_INDUCER,
                                foldEffect = 2.5
                            )
                        )
                    )
                ),
                DdiActiveDrugInput(
                    medicationId = victimId,
                    displayName = "Victim-3A4",
                    ddiProfile = DrugDdiProfile(
                        substrates = listOf(
                            DrugEnzymeSubstrate(enzyme = "CYP3A4", fm = 0.80)
                        )
                    )
                )
            )
        )

        val clMult = result.victimClMultipliers[victimId]
        assertNotNull(clMult)
        assertTrue(abs(clMult - 2.20) < 1e-6, "Expected CL multiplier 2.20, got $clMult")
        assertEquals(DdiFindingKind.PK_ENZYME_INDUCTION, result.findings.first().kind)
        assertEquals(DdiProvenance.LITERATURE_FOLD, result.findings.first().provenance)
    }

    @Test
    fun prodrugActivationPathwayWarnsWithoutScalingParentClearance() {
        val perpId = EntityId("med-inhib")
        val prodrugId = EntityId("med-prodrug")

        val result = DdiEngine.evaluate(
            listOf(
                DdiActiveDrugInput(
                    medicationId = perpId,
                    displayName = "Strong-2D6-Inhib",
                    ddiProfile = DrugDdiProfile(
                        modifiers = listOf(
                            DrugEnzymeModifier(enzyme = "CYP2D6", action = EnzymeModifierAction.STRONG_INHIBITOR)
                        )
                    )
                ),
                DdiActiveDrugInput(
                    medicationId = prodrugId,
                    displayName = "Prodrug-X",
                    ddiProfile = DrugDdiProfile(
                        substrates = listOf(
                            DrugEnzymeSubstrate(
                                enzyme = "CYP2D6",
                                fm = 0.70,
                                role = SubstrateRole.MAJOR,
                                isProdrugActivation = true
                            )
                        )
                    )
                )
            )
        )

        assertNull(result.victimClMultipliers[prodrugId])
        assertEquals(1, result.findings.size)
        assertEquals(DdiFindingKind.PK_PRODRUG_ACTIVATION_RISK, result.findings.first().kind)
        assertEquals(DdiSeverity.HIGH, result.findings.first().severity)
    }

    @Test
    fun detectsPdRiskTagOverlapAcrossMultipleActiveDrugs() {
        val result = DdiEngine.evaluate(
            listOf(
                DdiActiveDrugInput(
                    medicationId = EntityId("m1"),
                    displayName = "Drug-1",
                    ddiProfile = DrugDdiProfile(pdRiskTags = listOf(PdRiskTag.SEROTONERGIC, PdRiskTag.CNS_DEPRESSION))
                ),
                DdiActiveDrugInput(
                    medicationId = EntityId("m2"),
                    displayName = "Drug-2",
                    ddiProfile = DrugDdiProfile(pdRiskTags = listOf(PdRiskTag.SEROTONERGIC))
                )
            )
        )

        assertEquals(1, result.findings.size)
        assertEquals(DdiFindingKind.PD_RISK_OVERLAP, result.findings.first().kind)
        assertEquals(PdRiskTag.SEROTONERGIC, result.findings.first().pdRiskTag)
        assertEquals(DdiSeverity.HIGH, result.findings.first().severity)
        assertTrue(result.victimClMultipliers.isEmpty())
    }
}

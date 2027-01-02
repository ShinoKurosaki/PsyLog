package org.shinokurosaki.psylog

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.shinokurosaki.psylog.core.common.EntityId
import org.shinokurosaki.psylog.core.common.RecordedTime
import org.shinokurosaki.psylog.core.data.PsyLogDataContainer
import org.shinokurosaki.psylog.core.database.JvmDatabaseDriverFactory
import org.shinokurosaki.psylog.core.domain.model.AdministrationRoute
import org.shinokurosaki.psylog.core.domain.model.MedicationInstance
import org.shinokurosaki.psylog.core.domain.model.MedicationStatus
import org.shinokurosaki.psylog.engine.pk.DdiActiveDrugInput
import org.shinokurosaki.psylog.engine.pk.DdiEngine
import org.shinokurosaki.psylog.engine.pk.DdiFindingKind
import org.shinokurosaki.psylog.engine.pk.DdiSeverity
import org.shinokurosaki.psylog.engine.pk.PkDoseEvent
import org.shinokurosaki.psylog.engine.pk.PkEngine
import org.shinokurosaki.psylog.engine.pk.PkPatientCovariates
import org.shinokurosaki.psylog.engine.pk.PkSimulationRequest
import org.shinokurosaki.psylog.integration.drugcatalog.BundledCatalogSeedLoader
import org.shinokurosaki.psylog.integration.drugcatalog.CatalogImportPackage
import org.shinokurosaki.psylog.integration.drugcatalog.DrugCatalogJsonImporter
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BundledCatalogValidationTest {

    private val json = Json {
        ignoreUnknownKeys = false
        isLenient = false
    }

    @Test
    fun bundledCatalogResourceIsReadableAndValid() = runBlocking {
        val raw = loadBundledCatalogResource()
        assertNotNull(raw, "catalog/bundled_catalog.json must be packaged in app:shared resources")
        validateCatalogPackage(raw, allowEmptyItems = true)
    }

    @Test
    fun fullReferenceTemplateParsesImportsAndSimulatesCleanly() = runBlocking {
        val templateFile = File("../../docs/drug_catalog_full_template.json")
        assertTrue(templateFile.exists(), "Expected full template at ${templateFile.absolutePath}")
        val raw = templateFile.readText(Charsets.UTF_8)
        validateCatalogPackage(raw, allowEmptyItems = false)
    }

    @Test
    fun bundledSeedLoaderIsIdempotentAcrossRebootsAndUpdatesOnVersionBump() = runBlocking {
        val container = PsyLogDataContainer(JvmDatabaseDriverFactory.inMemory())
        val importer = DrugCatalogJsonImporter(container.drugCatalogRepository, container.pkProfileRepository)
        val loader = BundledCatalogSeedLoader(importer, container.drugCatalogRepository)

        val templateRaw = File("../../docs/drug_catalog_full_template.json").readText(Charsets.UTF_8)

        // First launch imports all items and PK profiles
        val firstReport = loader.loadBundledJsonIfNewer(templateRaw)
        assertNotNull(firstReport)
        assertTrue(firstReport.errors.isEmpty(), "Unexpected import errors: ${firstReport.errors}")
        assertEquals(2, firstReport.importedCount)
        assertEquals(4, firstReport.importedPkProfileCount)

        // Second launch with same version skips re-importing
        val secondReport = loader.loadBundledJsonIfNewer(templateRaw)
        assertNull(secondReport, "Identical (sourceName, sourceVersion, itemCount) should be skipped")
        assertEquals(1, container.drugCatalogRepository.getImportBatches().size)

        // Bumping sourceVersion triggers a clean CAS-deduplicated update
        val bumpedRaw = templateRaw.replace("\"sourceVersion\": \"0.1.0\"", "\"sourceVersion\": \"0.2.0\"")
        val thirdReport = loader.loadBundledJsonIfNewer(bumpedRaw)
        assertNotNull(thirdReport)
        assertEquals(2, thirdReport.importedCount)
        assertEquals(2, container.drugCatalogRepository.getAll().size, "CAS dedup must prevent duplicate drugs")
        assertEquals(2, container.drugCatalogRepository.getImportBatches().size)
    }

    @Test
    fun bundledCatalogAutoHealsMissingFormulationsAndResolvesDistinctCurves(): Unit = runBlocking {
        val raw = loadBundledCatalogResource()
        assertNotNull(raw)
        val pkg = json.decodeFromString(CatalogImportPackage.serializer(), raw)
        if (pkg.items.isEmpty()) return@runBlocking

        val container = PsyLogDataContainer(JvmDatabaseDriverFactory.inMemory())
        val importer = DrugCatalogJsonImporter(container.drugCatalogRepository, container.pkProfileRepository)
        val loader = BundledCatalogSeedLoader(
            importer = importer,
            repository = container.drugCatalogRepository,
            pkProfileRepository = container.pkProfileRepository,
        )

        val expectedPkTotal = pkg.items.sumOf { it.pkProfiles.size }.toLong()
        assertNotNull(loader.loadBundledJsonIfNewer(raw))
        assertEquals(expectedPkTotal, container.pkProfileRepository.countCatalogProfiles())

        // Simulate a v0.1.0/v0.1.1 DB missing a second formulation on a multi-formulation drug
        val multiDrug = container.drugCatalogRepository.getAll().firstOrNull { d ->
            container.pkProfileRepository.getCatalogProfiles(d.id).count { it.route == AdministrationRoute.ORAL } >= 2
        }
        if (multiDrug != null) {
            val profilesBefore = container.pkProfileRepository.getCatalogProfiles(multiDrug.id)
                .filter { it.route == AdministrationRoute.ORAL }
            container.pkProfileRepository.deleteCatalogProfile(profilesBefore.last().id)
            assertTrue(container.pkProfileRepository.countCatalogProfiles() < expectedPkTotal)

            // Same sourceVersion must auto-heal and restore the missing formulation!
            val healed = loader.loadBundledJsonIfNewer(raw)
            assertNotNull(healed, "Seed loader must auto-heal when catalog PK profiles are missing")
            assertEquals(expectedPkTotal, container.pkProfileRepository.countCatalogProfiles())

            // Verify two MedicationInstances with different formulations resolve distinct PK profiles & Tmax
            val restoredProfiles = container.pkProfileRepository.getCatalogProfiles(multiDrug.id)
                .filter { it.route == AdministrationRoute.ORAL }
            assertTrue(restoredProfiles.size >= 2)
            val p1 = restoredProfiles[0]
            val p2 = restoredProfiles[1]
            val now = RecordedTime.now()
            val med1 = MedicationInstance(
                id = EntityId.random(),
                catalogDrugId = multiDrug.id,
                displayName = "${multiDrug.displayName}（${p1.formulation}）",
                ingredientSnapshot = multiDrug.genericName,
                strengthSnapshot = null,
                dosageForm = p1.formulation,
                createdAt = now,
                status = MedicationStatus.ACTIVE,
            )
            val med2 = MedicationInstance(
                id = EntityId.random(),
                catalogDrugId = multiDrug.id,
                displayName = "${multiDrug.displayName}（${p2.formulation}）",
                ingredientSnapshot = multiDrug.genericName,
                strengthSnapshot = null,
                dosageForm = p2.formulation,
                createdAt = now,
                status = MedicationStatus.ACTIVE,
            )
            container.medicationRepository.insert(med1)
            container.medicationRepository.insert(med2)

            val r1 = container.pkProfileRepository.resolveEffectiveProfile(med1.id, multiDrug.id, AdministrationRoute.ORAL, med1.dosageForm)
            val r2 = container.pkProfileRepository.resolveEffectiveProfile(med2.id, multiDrug.id, AdministrationRoute.ORAL, med2.dosageForm)
            assertNotNull(r1)
            assertNotNull(r2)
            assertTrue(r1.id != r2.id, "Distinct formulations must resolve to distinct PK profiles")

            val sim1 = PkEngine.simulate(
                PkSimulationRequest(
                    profile = r1,
                    doses = listOf(PkDoseEvent(0.0, 100.0, AdministrationRoute.ORAL)),
                    covariates = PkPatientCovariates(70.0),
                    startHours = 0.0,
                    endHours = 24.0,
                    sampleCount = 80,
                    monteCarloSamples = 20,
                )
            )
            val sim2 = PkEngine.simulate(
                PkSimulationRequest(
                    profile = r2,
                    doses = listOf(PkDoseEvent(0.0, 100.0, AdministrationRoute.ORAL)),
                    covariates = PkPatientCovariates(70.0),
                    startHours = 0.0,
                    endHours = 24.0,
                    sampleCount = 80,
                    monteCarloSamples = 20,
                )
            )
            assertTrue(
                sim1.metrics.tmaxHours != sim2.metrics.tmaxHours || sim1.metrics.cmax != sim2.metrics.cmax,
                "Distinct formulations must produce distinct PK curves",
            )
        }
    }

    @Test
    fun bundledCatalogDdiProfilesImportAndTriggerRealWorldInteractions(): Unit = runBlocking {
        val raw = loadBundledCatalogResource()
        assertNotNull(raw)

        val container = PsyLogDataContainer(JvmDatabaseDriverFactory.inMemory())
        val importer = DrugCatalogJsonImporter(container.drugCatalogRepository, container.pkProfileRepository)
        val report = importer.importJson(raw)
        assertTrue(report.errors.isEmpty(), "Unexpected import errors: ${report.errors}")

        val allDrugs = container.drugCatalogRepository.getAll()
        assertTrue(allDrugs.isNotEmpty())
        allDrugs.forEach { drug ->
            assertNotNull(drug.ddiProfile, "Expected ddiProfile on bundled drug ${drug.displayName} (${drug.id.value})")
        }

        val byId = allDrugs.associateBy { it.id.value }
        fun activeInput(id: String): DdiActiveDrugInput {
            val drug = byId[id] ?: error("Missing bundled drug $id")
            return DdiActiveDrugInput(
                medicationId = drug.id,
                displayName = drug.displayName,
                ddiProfile = drug.ddiProfile,
                isActive = true,
            )
        }

        // 1. Fluvoxamine + Clozapine -> strong CYP1A2 inhibition
        val fluvCloz = DdiEngine.evaluate(listOf(activeInput("catalog-fluvoxamine"), activeInput("catalog-clozapine")))
        val clozMult = fluvCloz.victimClMultipliers[EntityId("catalog-clozapine")]
        assertNotNull(clozMult, "Fluvoxamine must reduce Clozapine clearance")
        assertTrue(clozMult < 0.55, "Expected Clozapine CL multiplier < 0.55, got $clozMult")
        assertTrue(fluvCloz.findings.any { it.kind == DdiFindingKind.PK_ENZYME_INHIBITION && it.enzyme == "CYP1A2" })

        // 2. Valproate + Lamotrigine -> strong UGT1A4 inhibition (~2x AUC)
        val valLam = DdiEngine.evaluate(listOf(activeInput("catalog-valproate"), activeInput("catalog-lamotrigine")))
        val lamMult = valLam.victimClMultipliers[EntityId("catalog-lamotrigine")]
        assertNotNull(lamMult, "Valproate must reduce Lamotrigine clearance")
        assertTrue(lamMult in 0.40..0.60, "Expected Lamotrigine CL multiplier ~0.49, got $lamMult")

        // 3. Carbamazepine + Quetiapine -> strong CYP3A4 induction
        val cbzQuet = DdiEngine.evaluate(listOf(activeInput("catalog-carbamazepine"), activeInput("catalog-quetiapine")))
        val quetMult = cbzQuet.victimClMultipliers[EntityId("catalog-quetiapine")]
        assertNotNull(quetMult, "Carbamazepine must induce Quetiapine clearance")
        assertTrue(quetMult > 2.5, "Expected Quetiapine CL multiplier > 2.5, got $quetMult")

        // 4. Sertraline + Escitalopram -> SEROTONERGIC PD overlap
        val ssriPair = DdiEngine.evaluate(listOf(activeInput("catalog-sertraline"), activeInput("catalog-escitalopram")))
        assertTrue(
            ssriPair.findings.any { it.kind == DdiFindingKind.PD_RISK_OVERLAP && it.severity == DdiSeverity.HIGH },
            "Expected high-severity serotonergic PD overlap between Sertraline and Escitalopram",
        )
    }

    private suspend fun validateCatalogPackage(rawJson: String, allowEmptyItems: Boolean) {
        val pkg = json.decodeFromString(CatalogImportPackage.serializer(), rawJson)
        assertTrue(pkg.sourceName.isNotBlank(), "sourceName must not be blank")
        if (!allowEmptyItems) {
            assertTrue(pkg.items.isNotEmpty(), "Catalog package must contain at least one item")
        }
        if (pkg.items.isEmpty()) return

        // Validate unique CAS numbers
        val seenCas = mutableSetOf<String>()
        pkg.items.forEachIndexed { idx, item ->
            assertTrue(item.displayName.isNotBlank(), "Item[$idx] displayName must not be blank")
            assertTrue(item.genericName.isNotBlank(), "Item[$idx] genericName must not be blank")
            val cas = item.casNumber?.trim()?.takeIf { it.isNotEmpty() }
            if (cas != null) {
                assertTrue(seenCas.add(cas), "Duplicate casNumber '$cas' found at Item[$idx]")
            }
            item.pkProfiles.forEachIndexed { pIdx, p ->
                p.v1Liters?.let { assertTrue(it > 0.0, "Item[$idx].pk[$pIdx].v1Liters must be > 0") }
                p.clLitersPerHour?.let { assertTrue(it > 0.0, "Item[$idx].pk[$pIdx].clLitersPerHour must be > 0") }
                p.v2Liters?.let { assertTrue(it > 0.0, "Item[$idx].pk[$pIdx].v2Liters must be > 0") }
                p.q2LitersPerHour?.let { assertTrue(it > 0.0, "Item[$idx].pk[$pIdx].q2LitersPerHour must be > 0") }
                p.v3Liters?.let { assertTrue(it > 0.0, "Item[$idx].pk[$pIdx].v3Liters must be > 0") }
                p.q3LitersPerHour?.let { assertTrue(it > 0.0, "Item[$idx].pk[$pIdx].q3LitersPerHour must be > 0") }
                p.kaPerHour?.let { assertTrue(it > 0.0, "Item[$idx].pk[$pIdx].kaPerHour must be > 0") }
                p.bioavailabilityF?.let { assertTrue(it in 0.0..1.0 && it > 0.0, "Item[$idx].pk[$pIdx].bioavailabilityF must be in (0, 1]") }
                p.nca.halfLifeHours?.let { assertTrue(it > 0.0, "Item[$idx].pk[$pIdx].nca.halfLifeHours must be > 0") }
                p.nca.tmaxHours?.let { assertTrue(it > 0.0, "Item[$idx].pk[$pIdx].nca.tmaxHours must be > 0") }
                p.nca.referenceDoseMg?.let { assertTrue(it > 0.0, "Item[$idx].pk[$pIdx].nca.referenceDoseMg must be > 0") }
            }
        }

        // Import into an in-memory SQLite DB and verify every PK profile simulates cleanly
        val container = PsyLogDataContainer(JvmDatabaseDriverFactory.inMemory())
        val importer = DrugCatalogJsonImporter(container.drugCatalogRepository, container.pkProfileRepository)
        val report = importer.importJson(rawJson)
        assertTrue(report.errors.isEmpty(), "Import reported errors: ${report.errors}")
        assertEquals(pkg.items.size, report.importedCount)

        val drugs = container.drugCatalogRepository.getAll()
        for (drug in drugs) {
            val profiles = container.pkProfileRepository.getCatalogProfiles(drug.id)
            for (profile in profiles) {
                val sim = PkEngine.simulate(
                    PkSimulationRequest(
                        profile = profile,
                        doses = listOf(PkDoseEvent(timeHours = 0.0, doseMg = profile.nca.referenceDoseMg ?: 10.0, route = profile.route)),
                        covariates = PkPatientCovariates(bodyWeightKg = 70.0),
                        startHours = 0.0,
                        endHours = 48.0,
                        sampleCount = 60,
                        monteCarloSamples = 20,
                    )
                )
                assertTrue(sim.points.isNotEmpty(), "Simulation returned empty points for ${drug.displayName} (${profile.route})")
                assertTrue(
                    sim.points.all { it.median.isFinite() && it.median >= 0.0 },
                    "Non-finite or negative concentration for ${drug.displayName} (${profile.route})"
                )
            }
        }
    }
}

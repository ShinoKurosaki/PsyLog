package org.shinokurosaki.psylog

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.shinokurosaki.psylog.core.data.PsyLogDataContainer
import org.shinokurosaki.psylog.core.database.JvmDatabaseDriverFactory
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

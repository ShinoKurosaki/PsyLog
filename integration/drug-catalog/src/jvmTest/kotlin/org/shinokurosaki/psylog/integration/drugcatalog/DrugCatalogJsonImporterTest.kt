package org.shinokurosaki.psylog.integration.drugcatalog

import kotlinx.coroutines.runBlocking
import org.shinokurosaki.psylog.core.data.PsyLogDataContainer
import org.shinokurosaki.psylog.core.database.JvmDatabaseDriverFactory
import org.shinokurosaki.psylog.core.domain.model.EnzymeModifierAction
import org.shinokurosaki.psylog.core.domain.model.PdRiskTag
import org.shinokurosaki.psylog.core.domain.model.SubstrateRole
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DrugCatalogJsonImporterTest {

    @Test
    fun importsTwoSyntheticEntriesAndDeduplicatesByCasOnReimport() = runBlocking {
        val container = PsyLogDataContainer(JvmDatabaseDriverFactory.inMemory())
        val importer = DrugCatalogJsonImporter(container.drugCatalogRepository)

        val initialJson = """
            {
              "sourceName": "synthetic-pack",
              "sourceVersion": "1.0",
              "items": [
                {
                  "displayName": "Entry One",
                  "genericName": "Generic One",
                  "systematicName": "Systematic-1",
                  "casNumber": "1111-11-1",
                  "dosageForm": "Tablet",
                  "aliases": [
                    { "alias": "E1", "type": "ABBREVIATION", "language": "en" }
                  ],
                  "activityClasses": ["ClassAlpha", "ClassBeta"],
                  "pharmacology": {
                    "markdown": "Pharmacology notes 1",
                    "targets": [
                      { "name": "Target-A", "type": "Receptor", "action": "Modulator" }
                    ]
                  },
                  "toxicology": { "markdown": "Toxicology notes 1" },
                  "effects": {
                    "markdown": "Effects notes 1",
                    "entries": [
                      { "category": "THERAPEUTIC", "name": "Effect-A" }
                    ]
                  }
                },
                {
                  "displayName": "Entry Two",
                  "genericName": "Generic Two",
                  "casNumber": "2222-22-2",
                  "activityClasses": ["ClassGamma"]
                }
              ]
            }
        """.trimIndent()

        val firstReport = importer.importJson(initialJson)
        assertEquals(2, firstReport.importedCount)
        assertTrue(firstReport.errors.isEmpty())
        assertNotNull(firstReport.batch)
        assertEquals(2, container.drugCatalogRepository.getAll().size)

        val reimportJson = """
            {
              "sourceName": "synthetic-pack",
              "sourceVersion": "1.1",
              "items": [
                {
                  "displayName": "Entry One Revised",
                  "genericName": "Generic One",
                  "casNumber": "1111-11-1",
                  "activityClasses": ["ClassAlpha", "ClassUpdated"],
                  "toxicology": { "markdown": "Updated toxicology notes" }
                }
              ]
            }
        """.trimIndent()

        val secondReport = importer.importJson(reimportJson)
        assertEquals(1, secondReport.importedCount)
        assertTrue(secondReport.errors.isEmpty())

        val all = container.drugCatalogRepository.getAll()
        assertEquals(2, all.size)
        val updated = container.drugCatalogRepository.getByCasNumber("1111-11-1")
        assertNotNull(updated)
        assertEquals("Entry One Revised", updated.displayName)
        assertEquals("Updated toxicology notes", updated.toxicology.markdown)
        assertEquals(listOf("ClassAlpha", "ClassUpdated"), updated.activityClasses)
    }

    @Test
    fun malformedJsonReturnsErrorReportWithoutCrashing() = runBlocking {
        val container = PsyLogDataContainer(JvmDatabaseDriverFactory.inMemory())
        val importer = DrugCatalogJsonImporter(container.drugCatalogRepository)

        val report = importer.importJson("{ not valid json")
        assertNull(report.batch)
        assertEquals(0, report.importedCount)
        assertTrue(report.errors.isNotEmpty())
    }

    @Test
    fun schemaTemplateJsonIsValidJsonStructure() {
        val container = PsyLogDataContainer(JvmDatabaseDriverFactory.inMemory())
        val importer = DrugCatalogJsonImporter(container.drugCatalogRepository, container.pkProfileRepository)
        val template = importer.schemaTemplateJson()
        assertTrue(template.contains("\"items\""))
        assertTrue(template.contains("\"casNumber\""))
        assertTrue(template.contains("\"pharmacology\""))
        assertTrue(template.contains("\"ddiProfile\""))
        assertTrue(template.contains("\"pkProfiles\""))
    }

    @Test
    fun importsBundledPkProfilesWithDrugCatalogEntries() = runBlocking {
        val container = PsyLogDataContainer(JvmDatabaseDriverFactory.inMemory())
        val importer = DrugCatalogJsonImporter(container.drugCatalogRepository, container.pkProfileRepository)
        val seedLoader = BundledCatalogSeedLoader(importer)

        val jsonPack = """
            {
              "sourceName": "pre-release-seed",
              "sourceVersion": "1.0",
              "items": [
                {
                  "displayName": "Synthetic PK Entry",
                  "genericName": "Synthetic PK Generic",
                  "casNumber": "5555-55-5",
                  "pkProfiles": [
                    {
                      "route": "ORAL",
                      "v1Liters": 40.0,
                      "clLitersPerHour": 4.0,
                      "kaPerHour": 1.2,
                      "nca": {
                        "halfLifeHours": 7.0,
                        "tmaxHours": 2.0,
                        "concentrationUnit": "ng/mL"
                      },
                      "iiv": {
                        "clCvPercent": 25.0,
                        "v1CvPercent": 20.0
                      }
                    }
                  ]
                }
              ]
            }
        """.trimIndent()

        val report = seedLoader.loadBundledJsonIfPresent(jsonPack)
        assertNotNull(report)
        assertEquals(1, report.importedCount)
        assertEquals(1, report.importedPkProfileCount)

        val drug = container.drugCatalogRepository.getByCasNumber("5555-55-5")
        assertNotNull(drug)
        val profiles = container.pkProfileRepository.getCatalogProfiles(drug.id)
        assertEquals(1, profiles.size)
        assertEquals(40.0, profiles.first().compartment.v1Liters)
        assertEquals(25.0, profiles.first().iiv?.clCvPercent)
    }

    @Test
    fun importsAndPersistsDdiProfileRoundTrip(): Unit = runBlocking {
        val container = PsyLogDataContainer(JvmDatabaseDriverFactory.inMemory())
        val importer = DrugCatalogJsonImporter(container.drugCatalogRepository, container.pkProfileRepository)

        val jsonPack = """
            {
              "sourceName": "ddi-test-pack",
              "sourceVersion": "1.0",
              "items": [
                {
                  "displayName": "DDI Test Drug",
                  "genericName": "ddi-test-generic",
                  "casNumber": "9999-99-9",
                  "ddiProfile": {
                    "substrates": [
                      { "enzyme": "CYP1A2", "fm": 0.75, "role": "MAJOR", "isProdrugActivation": false },
                      { "enzyme": "CYP2D6", "fm": 0.20, "role": "MINOR", "isProdrugActivation": true }
                    ],
                    "modifiers": [
                      { "enzyme": "CYP2C19", "action": "STRONG_INHIBITOR", "kiMgPerLiter": 0.04, "foldEffect": 0.15 }
                    ],
                    "pdRiskTags": ["SEROTONERGIC", "QTC_PROLONGATION"],
                    "notes": "Synthetic DDI round-trip test"
                  }
                }
              ]
            }
        """.trimIndent()

        val report = importer.importJson(jsonPack)
        assertEquals(1, report.importedCount)
        assertTrue(report.errors.isEmpty())

        val loaded = container.drugCatalogRepository.getByCasNumber("9999-99-9")
        assertNotNull(loaded)
        val ddi = loaded.ddiProfile
        assertNotNull(ddi)
        assertEquals(2, ddi.substrates.size)
        assertEquals("CYP1A2", ddi.substrates[0].enzyme)
        assertEquals(0.75, ddi.substrates[0].fm)
        assertEquals(SubstrateRole.MAJOR, ddi.substrates[0].role)
        assertTrue(ddi.substrates[1].isProdrugActivation)
        assertEquals(1, ddi.modifiers.size)
        assertEquals(EnzymeModifierAction.STRONG_INHIBITOR, ddi.modifiers[0].action)
        assertEquals(0.04, ddi.modifiers[0].kiMgPerLiter)
        assertEquals(listOf(PdRiskTag.SEROTONERGIC, PdRiskTag.QTC_PROLONGATION), ddi.pdRiskTags)
        assertEquals("Synthetic DDI round-trip test", ddi.notes)
    }
}

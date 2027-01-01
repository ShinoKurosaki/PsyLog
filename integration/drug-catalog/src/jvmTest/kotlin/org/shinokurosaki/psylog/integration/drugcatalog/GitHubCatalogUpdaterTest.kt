package org.shinokurosaki.psylog.integration.drugcatalog

import kotlinx.coroutines.runBlocking
import org.shinokurosaki.psylog.core.data.PsyLogDataContainer
import org.shinokurosaki.psylog.core.database.JvmDatabaseDriverFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GitHubCatalogUpdaterTest {

    @Test
    fun normalizesGitHubShorthandBlobAndRawUrls() {
        assertEquals(
            "https://raw.githubusercontent.com/alice/PsyLog/main/$DEFAULT_GITHUB_CATALOG_PATH",
            GitHubCatalogUpdater.normalizeCatalogUrl("alice/PsyLog"),
        )
        assertEquals(
            "https://raw.githubusercontent.com/alice/PsyLog/main/$DEFAULT_GITHUB_CATALOG_PATH",
            GitHubCatalogUpdater.normalizeCatalogUrl("https://github.com/alice/PsyLog"),
        )
        assertEquals(
            "https://raw.githubusercontent.com/alice/PsyLog/dev/custom/catalog.json",
            GitHubCatalogUpdater.normalizeCatalogUrl("https://github.com/alice/PsyLog/blob/dev/custom/catalog.json"),
        )
        assertEquals(
            "https://cdn.jsdelivr.net/gh/alice/PsyLog@main/catalog.json",
            GitHubCatalogUpdater.normalizeCatalogUrl("https://cdn.jsdelivr.net/gh/alice/PsyLog@main/catalog.json"),
        )
        assertNull(GitHubCatalogUpdater.normalizeCatalogUrl("not a url"))
    }

    @Test
    fun comparesSemanticVersionsAccurately() {
        assertTrue(GitHubCatalogUpdater.compareVersions("0.1.10", "0.1.2") > 0)
        assertTrue(GitHubCatalogUpdater.compareVersions("v1.0.0", "0.9.9") > 0)
        assertEquals(0, GitHubCatalogUpdater.compareVersions("v0.2.0", "0.2.0"))
        assertTrue(GitHubCatalogUpdater.compareVersions("0.1.0", "0.2.0") < 0)
        assertTrue(GitHubCatalogUpdater.compareVersions("0.1.0", null) > 0)
    }

    @Test
    fun pullsNewerVersionSkipsSameAndHandles304AndErrors(): Unit = runBlocking {
        val container = PsyLogDataContainer(JvmDatabaseDriverFactory.inMemory())
        val importer = DrugCatalogJsonImporter(container.drugCatalogRepository, container.pkProfileRepository)

        val v1Json = """
            {
              "sourceName": "psylog-bundled-catalog",
              "sourceVersion": "0.1.0",
              "items": [
                {
                  "displayName": "Compound One",
                  "genericName": "compound-one",
                  "casNumber": "111-11-1"
                }
              ]
            }
        """.trimIndent()

        val v2Json = """
            {
              "sourceName": "psylog-bundled-catalog",
              "sourceVersion": "0.2.0",
              "items": [
                {
                  "displayName": "Compound One Updated",
                  "genericName": "compound-one",
                  "casNumber": "111-11-1"
                },
                {
                  "displayName": "Compound Two",
                  "genericName": "compound-two",
                  "casNumber": "222-22-2"
                }
              ]
            }
        """.trimIndent()

        var nextResponse: RemoteFetchResponse = RemoteFetchResponse.Ok(v1Json, etag = "\"etag-v1\"")
        var receivedEtag: String? = null
        val updater = GitHubCatalogUpdater(
            importer = importer,
            repository = container.drugCatalogRepository,
            fetcher = RemoteTextFetcher { _, etag ->
                receivedEtag = etag
                nextResponse
            },
        )

        // 1. Initial pull imports v0.1.0
        val r1 = updater.checkAndUpdate("alice/PsyLog")
        val updated1 = assertIs<CatalogUpdateResult.Updated>(r1)
        assertEquals("0.1.0", updated1.sourceVersion)
        assertEquals(1, updated1.importedCount)
        assertEquals("\"etag-v1\"", updated1.etag)

        // 2. 304 Not Modified returns AlreadyUpToDate without re-importing
        nextResponse = RemoteFetchResponse.NotModified("\"etag-v1\"")
        val r2 = updater.checkAndUpdate("alice/PsyLog", previousEtag = updated1.etag)
        val upToDate2 = assertIs<CatalogUpdateResult.AlreadyUpToDate>(r2)
        assertEquals("\"etag-v1\"", receivedEtag)
        assertEquals("0.1.0", upToDate2.currentVersion)

        // 3. Same version payload is also skipped
        nextResponse = RemoteFetchResponse.Ok(v1Json, etag = "\"etag-v1b\"")
        val r3 = updater.checkAndUpdate("alice/PsyLog")
        assertIs<CatalogUpdateResult.AlreadyUpToDate>(r3)

        // 4. Newer version v0.2.0 merges via CAS dedup without duplicating Compound One
        nextResponse = RemoteFetchResponse.Ok(v2Json, etag = "\"etag-v2\"")
        val r4 = updater.checkAndUpdate("alice/PsyLog", previousEtag = updated1.etag)
        val updated4 = assertIs<CatalogUpdateResult.Updated>(r4)
        assertEquals("0.2.0", updated4.sourceVersion)
        assertEquals(2, updated4.importedCount)
        val allDrugs = container.drugCatalogRepository.getAll()
        assertEquals(2, allDrugs.size)
        assertEquals("Compound One Updated", allDrugs.first { it.casNumber == "111-11-1" }.displayName)

        // 5. Empty remote catalog reports EmptyRemote cleanly
        nextResponse = RemoteFetchResponse.Ok(
            """{"sourceName":"psylog-bundled-catalog","sourceVersion":"0.3.0","items":[]}""",
            etag = "\"etag-empty\"",
        )
        assertIs<CatalogUpdateResult.EmptyRemote>(updater.checkAndUpdate("alice/PsyLog"))

        // 6. Network failure returns Failed cleanly
        nextResponse = RemoteFetchResponse.Error("HTTP 404", statusCode = 404)
        assertIs<CatalogUpdateResult.Failed>(updater.checkAndUpdate("alice/PsyLog"))
    }
}

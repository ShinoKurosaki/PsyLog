package org.shinokurosaki.psylog.integration.drugcatalog

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.shinokurosaki.psylog.core.domain.repository.DrugCatalogRepository
import org.shinokurosaki.psylog.core.domain.repository.PkProfileRepository

const val DEFAULT_GITHUB_CATALOG_PATH =
    "app/shared/src/commonMain/resources/catalog/bundled_catalog.json"

const val DEFAULT_GITHUB_CATALOG_URL =
    "https://raw.githubusercontent.com/ShinoKurosaki/PsyLog/main/$DEFAULT_GITHUB_CATALOG_PATH"

@Serializable
data class CatalogUpdateConfig(
    val repoOrUrl: String = DEFAULT_GITHUB_CATALOG_URL,
    val autoCheckOnLaunch: Boolean = true,
    val lastEtag: String? = null,
) {
    fun toJson(): String = CONFIG_JSON.encodeToString(serializer(), this)

    companion object {
        private val CONFIG_JSON = Json {
            ignoreUnknownKeys = true
            isLenient = true
            encodeDefaults = true
        }

        fun fromJson(raw: String?): CatalogUpdateConfig {
            if (raw.isNullOrBlank()) return CatalogUpdateConfig()
            return runCatching {
                CONFIG_JSON.decodeFromString(serializer(), raw)
            }.getOrElse { CatalogUpdateConfig() }
        }
    }
}

sealed interface RemoteFetchResponse {
    data class Ok(val body: String, val etag: String?) : RemoteFetchResponse
    data class NotModified(val etag: String?) : RemoteFetchResponse
    data class Error(val message: String, val statusCode: Int? = null) : RemoteFetchResponse
}

fun interface RemoteTextFetcher {
    suspend fun fetch(url: String, etag: String?): RemoteFetchResponse
}

expect fun createDefaultRemoteTextFetcher(): RemoteTextFetcher

sealed interface CatalogUpdateResult {
    data class Updated(
        val sourceVersion: String?,
        val importedCount: Int,
        val importedPkProfileCount: Int,
        val etag: String?,
    ) : CatalogUpdateResult

    data class AlreadyUpToDate(
        val currentVersion: String?,
        val etag: String?,
    ) : CatalogUpdateResult

    data class EmptyRemote(
        val sourceVersion: String?,
        val etag: String?,
    ) : CatalogUpdateResult

    data class Failed(
        val reason: String,
    ) : CatalogUpdateResult
}

/**
 * Checks a GitHub repository (or raw/mirror URL) for a newer `bundled_catalog.json`
 * and merges it into `drug_catalog.sqlite` via CAS-deduplicated batch upsert without
 * affecting local personal medication records.
 */
class GitHubCatalogUpdater(
    private val importer: DrugCatalogJsonImporter,
    private val repository: DrugCatalogRepository,
    private val pkProfileRepository: PkProfileRepository? = null,
    private val fetcher: RemoteTextFetcher = createDefaultRemoteTextFetcher(),
) {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    suspend fun checkAndUpdate(
        repoOrUrl: String,
        previousEtag: String? = null,
        force: Boolean = false,
    ): CatalogUpdateResult {
        val resolvedUrl = normalizeCatalogUrl(repoOrUrl)
            ?: return CatalogUpdateResult.Failed("无效的 GitHub 仓库或链接格式")

        val response = runCatching {
            fetcher.fetch(resolvedUrl, etag = if (force) null else previousEtag)
        }.getOrElse { err ->
            return CatalogUpdateResult.Failed(err.message ?: "网络请求失败")
        }

        val (body, newEtag) = when (response) {
            is RemoteFetchResponse.NotModified -> {
                val localVer = latestLocalVersion(null)
                return CatalogUpdateResult.AlreadyUpToDate(localVer, response.etag ?: previousEtag)
            }
            is RemoteFetchResponse.Error -> {
                return CatalogUpdateResult.Failed(response.message)
            }
            is RemoteFetchResponse.Ok -> response.body to response.etag
        }

        val parsed = runCatching {
            json.decodeFromString(CatalogImportPackage.serializer(), body)
        }.getOrElse { err ->
            return CatalogUpdateResult.Failed("远端 JSON 解析失败：${err.message ?: "格式错误"}")
        }

        val remoteVersion = parsed.sourceVersion?.trim()?.ifEmpty { null }
        if (parsed.items.isEmpty()) {
            return CatalogUpdateResult.EmptyRemote(remoteVersion, newEtag)
        }

        val sourceName = parsed.sourceName.trim().ifEmpty { "manual-json" }
        val matchingBatches = repository.getImportBatches()
            .filter { it.sourceName == sourceName }

        val expectedPkCount = parsed.items.sumOf { it.pkProfiles.size }.toLong()
        val missingPkProfiles = pkProfileRepository != null &&
            expectedPkCount > 0L &&
            pkProfileRepository.countCatalogProfiles() < expectedPkCount

        if (!force && !missingPkProfiles && matchingBatches.isNotEmpty()) {
            val latestBatch = matchingBatches.maxWithOrNull { a, b ->
                val verCmp = compareVersions(a.sourceVersion, b.sourceVersion)
                if (verCmp != 0) verCmp else a.importedAt.epochMillis.compareTo(b.importedAt.epochMillis)
            }
            val latestVersion = latestBatch?.sourceVersion
            val cmp = compareVersions(remoteVersion, latestVersion)
            val sameCount = latestBatch?.itemCount == parsed.items.size
            if (cmp < 0 || (cmp == 0 && sameCount)) {
                return CatalogUpdateResult.AlreadyUpToDate(latestVersion ?: remoteVersion, newEtag)
            }
        }

        val report = importer.importJson(body)
        if (report.importedCount == 0 && report.errors.isNotEmpty()) {
            return CatalogUpdateResult.Failed(report.errors.joinToString("；"))
        }

        return CatalogUpdateResult.Updated(
            sourceVersion = remoteVersion,
            importedCount = report.importedCount,
            importedPkProfileCount = report.importedPkProfileCount,
            etag = newEtag,
        )
    }

    private suspend fun latestLocalVersion(sourceName: String?): String? {
        val batches = repository.getImportBatches()
            .let { list -> if (sourceName == null) list else list.filter { it.sourceName == sourceName } }
        return batches.maxWithOrNull { a, b ->
            val verCmp = compareVersions(a.sourceVersion, b.sourceVersion)
            if (verCmp != 0) verCmp else a.importedAt.epochMillis.compareTo(b.importedAt.epochMillis)
        }?.sourceVersion
    }

    companion object {
        private val OWNER_REPO_REGEX = Regex("^([A-Za-z0-9_.-]+)/([A-Za-z0-9_.-]+)$")
        private val GITHUB_BLOB_REGEX = Regex("^https?://github\\.com/([^/]+)/([^/]+)/blob/([^/]+)/(.+)$")
        private val GITHUB_REPO_REGEX = Regex("^https?://github\\.com/([^/]+)/([^/]+?)(?:\\.git)?/?$")

        /**
         * Accepts:
         * - `owner/repo` shorthand
         * - `https://github.com/owner/repo`
         * - `https://github.com/owner/repo/blob/<branch>/<path>`
         * - Direct `https://raw.githubusercontent.com/...` or custom mirror URLs (e.g. jsDelivr)
         */
        fun normalizeCatalogUrl(rawInput: String): String? {
            val trimmed = rawInput.trim()
            if (trimmed.isEmpty()) return null

            OWNER_REPO_REGEX.matchEntire(trimmed)?.let { m ->
                val owner = m.groupValues[1]
                val repo = m.groupValues[2].removeSuffix(".git")
                return "https://raw.githubusercontent.com/$owner/$repo/main/$DEFAULT_GITHUB_CATALOG_PATH"
            }

            GITHUB_BLOB_REGEX.matchEntire(trimmed)?.let { m ->
                val owner = m.groupValues[1]
                val repo = m.groupValues[2]
                val branch = m.groupValues[3]
                val path = m.groupValues[4]
                return "https://raw.githubusercontent.com/$owner/$repo/$branch/$path"
            }

            GITHUB_REPO_REGEX.matchEntire(trimmed)?.let { m ->
                val owner = m.groupValues[1]
                val repo = m.groupValues[2]
                return "https://raw.githubusercontent.com/$owner/$repo/main/$DEFAULT_GITHUB_CATALOG_PATH"
            }

            return if (trimmed.startsWith("https://") || trimmed.startsWith("http://")) {
                trimmed
            } else {
                null
            }
        }

        /**
         * Compares semantic versions (e.g. `v0.1.10` > `0.1.2` > `0.1.0`), falling back to
         * lexical comparison when versions are non-numeric.
         */
        fun compareVersions(a: String?, b: String?): Int {
            val left = a?.trim()?.removePrefix("v")?.removePrefix("V")?.takeIf { it.isNotEmpty() }
            val right = b?.trim()?.removePrefix("v")?.removePrefix("V")?.takeIf { it.isNotEmpty() }
            if (left == null && right == null) return 0
            if (left == null) return -1
            if (right == null) return 1
            if (left == right) return 0

            val leftNums = left.split(".").map { it.toIntOrNull() }
            val rightNums = right.split(".").map { it.toIntOrNull() }
            if (leftNums.all { it != null } && rightNums.all { it != null }) {
                val maxLen = maxOf(leftNums.size, rightNums.size)
                for (i in 0 until maxLen) {
                    val lv = leftNums.getOrNull(i) ?: 0
                    val rv = rightNums.getOrNull(i) ?: 0
                    if (lv != rv) return lv.compareTo(rv)
                }
                return 0
            }
            return left.compareTo(right)
        }
    }
}

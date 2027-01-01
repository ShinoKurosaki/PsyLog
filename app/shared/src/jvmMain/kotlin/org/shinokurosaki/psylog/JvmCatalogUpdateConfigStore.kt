package org.shinokurosaki.psylog

import org.shinokurosaki.psylog.integration.drugcatalog.CatalogUpdateConfig
import java.io.File

class JvmCatalogUpdateConfigStore(
    private val configFile: File = defaultConfigFile(),
) : CatalogUpdateConfigStore {
    override fun load(): CatalogUpdateConfig {
        if (!configFile.exists()) return CatalogUpdateConfig()
        val raw = runCatching { configFile.readText(Charsets.UTF_8) }.getOrNull()
        return CatalogUpdateConfig.fromJson(raw)
    }

    override fun save(config: CatalogUpdateConfig) {
        try {
            configFile.parentFile?.mkdirs()
            configFile.writeText(config.toJson(), Charsets.UTF_8)
        } catch (_: Exception) {
            // Keep local-first flow resilient if user home directory is read-only.
        }
    }

    companion object {
        fun defaultConfigFile(): File {
            val userHome = System.getProperty("user.home") ?: "."
            return File(File(userHome, ".psylog"), "catalog_update_config.json")
        }
    }
}

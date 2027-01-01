package org.shinokurosaki.psylog

import org.shinokurosaki.psylog.integration.drugcatalog.CatalogUpdateConfig

interface CatalogUpdateConfigStore {
    fun load(): CatalogUpdateConfig
    fun save(config: CatalogUpdateConfig)
}

class InMemoryCatalogUpdateConfigStore(
    initial: CatalogUpdateConfig = CatalogUpdateConfig(),
) : CatalogUpdateConfigStore {
    private var current: CatalogUpdateConfig = initial
    override fun load(): CatalogUpdateConfig = current
    override fun save(config: CatalogUpdateConfig) {
        current = config
    }
}

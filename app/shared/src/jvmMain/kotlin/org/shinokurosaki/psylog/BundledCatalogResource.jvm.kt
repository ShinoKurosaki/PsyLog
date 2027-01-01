package org.shinokurosaki.psylog

private const val BUNDLED_CATALOG_RESOURCE_PATH = "catalog/bundled_catalog.json"

actual fun loadBundledCatalogResource(): String? {
    val stream = Thread.currentThread().contextClassLoader
        ?.getResourceAsStream(BUNDLED_CATALOG_RESOURCE_PATH)
        ?: object {}.javaClass.classLoader?.getResourceAsStream(BUNDLED_CATALOG_RESOURCE_PATH)
        ?: return null
    return stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
}

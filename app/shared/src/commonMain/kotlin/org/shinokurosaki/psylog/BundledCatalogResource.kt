package org.shinokurosaki.psylog

/**
 * Reads the pre-release bundled drug catalog JSON packaged inside app resources
 * (`catalog/bundled_catalog.json`), or returns null if absent.
 */
expect fun loadBundledCatalogResource(): String?

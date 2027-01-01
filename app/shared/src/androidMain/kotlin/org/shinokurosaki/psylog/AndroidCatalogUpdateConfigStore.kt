package org.shinokurosaki.psylog

import android.content.Context
import org.shinokurosaki.psylog.integration.drugcatalog.CatalogUpdateConfig

class AndroidCatalogUpdateConfigStore(
    context: Context,
) : CatalogUpdateConfigStore {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun load(): CatalogUpdateConfig {
        val raw = prefs.getString(KEY_CONFIG_JSON, null)
        return CatalogUpdateConfig.fromJson(raw)
    }

    override fun save(config: CatalogUpdateConfig) {
        prefs.edit().putString(KEY_CONFIG_JSON, config.toJson()).apply()
    }

    private companion object {
        const val PREFS_NAME = "psylog_catalog_update"
        const val KEY_CONFIG_JSON = "config_json"
    }
}

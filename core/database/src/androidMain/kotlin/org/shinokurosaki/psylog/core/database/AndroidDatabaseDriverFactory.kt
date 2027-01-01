package org.shinokurosaki.psylog.core.database

import android.content.Context
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.android.AndroidSqliteDriver
import org.shinokurosaki.psylog.core.database.catalog.DrugCatalogDatabase
import org.shinokurosaki.psylog.core.database.personal.PersonalDatabase

class AndroidDatabaseDriverFactory(
    private val context: Context
) : DatabaseDriverFactory {

    override fun createPersonalDriver(): SqlDriver {
        return AndroidSqliteDriver(
            schema = PersonalDatabase.Schema,
            context = context.applicationContext,
            name = "personal.sqlite"
        )
    }

    override fun createCatalogDriver(): SqlDriver {
        return AndroidSqliteDriver(
            schema = DrugCatalogDatabase.Schema,
            context = context.applicationContext,
            name = "drug_catalog.sqlite"
        )
    }
}

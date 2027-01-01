package org.shinokurosaki.psylog.core.database

import app.cash.sqldelight.db.SqlDriver
import org.shinokurosaki.psylog.core.database.catalog.DrugCatalogDatabase
import org.shinokurosaki.psylog.core.database.personal.PersonalDatabase

interface DatabaseDriverFactory {
    fun createPersonalDriver(): SqlDriver
    fun createCatalogDriver(): SqlDriver
}

data class PsyLogDatabases(
    val personal: PersonalDatabase,
    val catalog: DrugCatalogDatabase
)

fun createPsyLogDatabases(driverFactory: DatabaseDriverFactory): PsyLogDatabases {
    return PsyLogDatabases(
        personal = PersonalDatabase(driverFactory.createPersonalDriver()),
        catalog = DrugCatalogDatabase(driverFactory.createCatalogDriver())
    )
}

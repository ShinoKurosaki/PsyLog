package org.shinokurosaki.psylog.core.database

import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.db.SqlSchema
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import org.shinokurosaki.psylog.core.database.catalog.DrugCatalogDatabase
import org.shinokurosaki.psylog.core.database.personal.PersonalDatabase
import java.io.File
import java.util.Properties

class JvmDatabaseDriverFactory(
    private val baseDir: File = defaultDatabaseDir(),
    private val inMemory: Boolean = false
) : DatabaseDriverFactory {

    override fun createPersonalDriver(): SqlDriver {
        return createDriver(
            file = File(baseDir, "personal.sqlite"),
            schema = PersonalDatabase.Schema
        )
    }

    override fun createCatalogDriver(): SqlDriver {
        return createDriver(
            file = File(baseDir, "drug_catalog.sqlite"),
            schema = DrugCatalogDatabase.Schema
        )
    }

    private fun createDriver(
        file: File,
        schema: SqlSchema<QueryResult.Value<Unit>>
    ): SqlDriver {
        val properties = Properties().apply {
            put("foreign_keys", "true")
        }
        val driver = if (inMemory) {
            JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY, properties)
        } else {
            baseDir.mkdirs()
            JdbcSqliteDriver("jdbc:sqlite:${file.absolutePath}", properties)
        }
        ensureSchemaCreated(driver, schema)
        return driver
    }

    private fun ensureSchemaCreated(
        driver: SqlDriver,
        schema: SqlSchema<QueryResult.Value<Unit>>
    ) {
        val currentVersion = driver.executeQuery(
            identifier = null,
            sql = "PRAGMA user_version;",
            mapper = { cursor ->
                val value = if (cursor.next().value) {
                    cursor.getLong(0) ?: 0L
                } else {
                    0L
                }
                QueryResult.Value(value)
            },
            parameters = 0
        ).value

        if (currentVersion == 0L) {
            schema.create(driver)
            driver.execute(null, "PRAGMA user_version = ${schema.version};", 0)
        } else if (currentVersion < schema.version) {
            schema.migrate(driver, currentVersion, schema.version)
            driver.execute(null, "PRAGMA user_version = ${schema.version};", 0)
        }
    }

    companion object {
        fun inMemory(): JvmDatabaseDriverFactory = JvmDatabaseDriverFactory(inMemory = true)

        fun defaultDatabaseDir(): File {
            val userHome = System.getProperty("user.home") ?: "."
            return File(File(userHome, ".psylog"), "databases")
        }
    }
}

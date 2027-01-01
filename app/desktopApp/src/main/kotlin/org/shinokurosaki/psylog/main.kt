package org.shinokurosaki.psylog

import androidx.compose.runtime.remember
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import org.shinokurosaki.psylog.core.data.PsyLogDataContainer
import org.shinokurosaki.psylog.core.database.JvmDatabaseDriverFactory
import org.shinokurosaki.psylog.core.security.AppLockManager
import org.shinokurosaki.psylog.core.security.FieldEncryptor
import org.shinokurosaki.psylog.core.security.JvmAppLockStore
import org.shinokurosaki.psylog.core.security.JvmMasterKeyStore

fun main() = application {
    val dataContainer = remember {
        val masterKeyStore = JvmMasterKeyStore()
        PsyLogDataContainer(
            driverFactory = JvmDatabaseDriverFactory(),
            fieldEncryptor = FieldEncryptor(masterKeyStore),
        )
    }
    val updateConfigStore = remember { JvmCatalogUpdateConfigStore() }
    val nativeFilePicker = remember { JvmNativeFilePicker() }
    val appLockManager = remember { AppLockManager(JvmAppLockStore()) }
    Window(
        onCloseRequest = ::exitApplication,
        title = "PsyLog",
    ) {
        App(
            dataContainer = dataContainer,
            catalogUpdateConfigStore = updateConfigStore,
            nativeFilePicker = nativeFilePicker,
            appLockManager = appLockManager,
        )
    }
}

package org.shinokurosaki.psylog

import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import org.shinokurosaki.psylog.core.data.PsyLogDataContainer
import org.shinokurosaki.psylog.core.database.JvmDatabaseDriverFactory
import org.shinokurosaki.psylog.core.security.AppLockManager
import org.shinokurosaki.psylog.core.security.FieldEncryptor
import org.shinokurosaki.psylog.core.security.JvmAppLockStore
import org.shinokurosaki.psylog.core.security.JvmMasterKeyStore
import javax.imageio.ImageIO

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
    val reminderScheduler = remember { JvmPlanReminderScheduler() }
    DisposableEffect(Unit) {
        onDispose { reminderScheduler.shutdown() }
    }
    val windowIcon = remember {
        val stream = Thread.currentThread().contextClassLoader?.getResourceAsStream("icon.png")
        stream?.use { ImageIO.read(it) }?.toComposeImageBitmap()?.let(::BitmapPainter)
    }
    Window(
        onCloseRequest = {
            reminderScheduler.shutdown()
            exitApplication()
        },
        title = "PsyLog",
        icon = windowIcon,
    ) {
        App(
            dataContainer = dataContainer,
            catalogUpdateConfigStore = updateConfigStore,
            nativeFilePicker = nativeFilePicker,
            appLockManager = appLockManager,
            planReminderScheduler = reminderScheduler,
        )
    }
}

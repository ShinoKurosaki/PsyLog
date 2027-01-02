package org.shinokurosaki.psylog

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import org.shinokurosaki.psylog.core.data.PsyLogDataContainer
import org.shinokurosaki.psylog.core.database.AndroidDatabaseDriverFactory
import org.shinokurosaki.psylog.core.security.AndroidAppLockStore
import org.shinokurosaki.psylog.core.security.AndroidKeystoreMasterKeyStore
import org.shinokurosaki.psylog.core.security.AppLockManager
import org.shinokurosaki.psylog.core.security.FieldEncryptor

class MainActivity : ComponentActivity() {
    private val dataContainer by lazy {
        val masterKeyStore = AndroidKeystoreMasterKeyStore(applicationContext)
        PsyLogDataContainer(
            driverFactory = AndroidDatabaseDriverFactory(applicationContext),
            fieldEncryptor = FieldEncryptor(masterKeyStore),
        )
    }
    private val updateConfigStore by lazy {
        AndroidCatalogUpdateConfigStore(applicationContext)
    }
    private val appLockManager by lazy {
        AppLockManager(AndroidAppLockStore(applicationContext))
    }
    private lateinit var nativeFilePicker: AndroidNativeFilePicker
    private lateinit var reminderScheduler: AndroidPlanReminderScheduler

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        nativeFilePicker = AndroidNativeFilePicker(this)
        reminderScheduler = AndroidPlanReminderScheduler(this)

        setContent {
            App(
                dataContainer = dataContainer,
                catalogUpdateConfigStore = updateConfigStore,
                nativeFilePicker = nativeFilePicker,
                appLockManager = appLockManager,
                planReminderScheduler = reminderScheduler,
            )
        }
    }
}

@Preview
@Composable
fun AppAndroidPreview() {
    App()
}

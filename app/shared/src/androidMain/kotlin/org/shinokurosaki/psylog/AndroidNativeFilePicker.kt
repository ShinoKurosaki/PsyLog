package org.shinokurosaki.psylog

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Android Storage Access Framework (SAF) file picker registered on [ComponentActivity].
 * Must be instantiated before the activity reaches STARTED (e.g. during `onCreate`).
 */
class AndroidNativeFilePicker(
    private val activity: ComponentActivity,
) : NativeFilePicker {
    override val isSupported: Boolean = true

    private var pendingOpen: CompletableDeferred<Uri?>? = null
    private var pendingSave: CompletableDeferred<Uri?>? = null

    private val openLauncher = activity.registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        pendingOpen?.complete(uri)
        pendingOpen = null
    }

    private val saveLauncher = activity.registerForActivityResult(
        ActivityResultContracts.CreateDocument("*/*")
    ) { uri ->
        pendingSave?.complete(uri)
        pendingSave = null
    }

    override suspend fun openTextFile(
        title: String,
        extensions: List<String>,
        mimeTypes: List<String>,
    ): PickedTextFile? {
        pendingOpen?.cancel()
        val deferred = CompletableDeferred<Uri?>()
        pendingOpen = deferred
        val types = mimeTypes.ifEmpty { listOf("*/*") }.toTypedArray()
        withContext(Dispatchers.Main.immediate) {
            openLauncher.launch(types)
        }
        val uri = deferred.await() ?: return null
        return withContext(Dispatchers.IO) {
            runCatching {
                val text = activity.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use {
                    it.readText()
                } ?: return@runCatching null
                val name = resolveDisplayName(uri) ?: "imported.txt"
                PickedTextFile(fileName = name, content = text)
            }.getOrNull()
        }
    }

    override suspend fun saveTextFile(
        title: String,
        suggestedName: String,
        content: String,
        mimeType: String,
    ): String? {
        pendingSave?.cancel()
        val deferred = CompletableDeferred<Uri?>()
        pendingSave = deferred
        withContext(Dispatchers.Main.immediate) {
            saveLauncher.launch(suggestedName)
        }
        val uri = deferred.await() ?: return null
        return withContext(Dispatchers.IO) {
            runCatching {
                activity.contentResolver.openOutputStream(uri, "wt")?.bufferedWriter(Charsets.UTF_8)?.use {
                    it.write(content)
                } ?: return@runCatching null
                resolveDisplayName(uri) ?: suggestedName
            }.getOrNull()
        }
    }

    private fun resolveDisplayName(uri: Uri): String? {
        return runCatching {
            activity.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull()
    }
}

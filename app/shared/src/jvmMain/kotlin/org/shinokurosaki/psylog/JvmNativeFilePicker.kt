package org.shinokurosaki.psylog

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import java.io.FilenameFilter
import javax.swing.SwingUtilities
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine

class JvmNativeFilePicker : NativeFilePicker {
    override val isSupported: Boolean = true

    override suspend fun openTextFile(
        title: String,
        extensions: List<String>,
        mimeTypes: List<String>,
    ): PickedTextFile? {
        val chosen = showNativeDialog(
            title = title,
            mode = FileDialog.LOAD,
            suggestedName = null,
            extensions = extensions,
        ) ?: return null

        return withContext(Dispatchers.IO) {
            runCatching {
                PickedTextFile(
                    fileName = chosen.name,
                    content = chosen.readText(Charsets.UTF_8),
                )
            }.getOrNull()
        }
    }

    override suspend fun saveTextFile(
        title: String,
        suggestedName: String,
        content: String,
        mimeType: String,
    ): String? {
        val ext = suggestedName.substringAfterLast('.', missingDelimiterValue = "")
        val chosen = showNativeDialog(
            title = title,
            mode = FileDialog.SAVE,
            suggestedName = suggestedName,
            extensions = if (ext.isNotEmpty()) listOf(ext) else emptyList(),
        ) ?: return null

        val finalFile = if (ext.isNotEmpty() && !chosen.name.contains('.')) {
            File(chosen.parentFile, "${chosen.name}.$ext")
        } else {
            chosen
        }

        return withContext(Dispatchers.IO) {
            runCatching {
                finalFile.writeText(content, Charsets.UTF_8)
                finalFile.absolutePath
            }.getOrNull()
        }
    }

    private suspend fun showNativeDialog(
        title: String,
        mode: Int,
        suggestedName: String?,
        extensions: List<String>,
    ): File? = suspendCancellableCoroutine { cont ->
        val normalizedExts = extensions.map { it.trimStart('.').lowercase() }.filter { it.isNotEmpty() }
        SwingUtilities.invokeLater {
            val dialog = FileDialog(null as Frame?, title, mode)
            if (!suggestedName.isNullOrBlank()) {
                dialog.file = suggestedName
            }
            if (normalizedExts.isNotEmpty()) {
                dialog.filenameFilter = FilenameFilter { _, name ->
                    val lower = name.lowercase()
                    normalizedExts.any { lower.endsWith(".$it") }
                }
            }
            dialog.isVisible = true
            val dir = dialog.directory
            val file = dialog.file
            dialog.dispose()
            val result = if (dir != null && file != null) File(dir, file) else null
            if (cont.isActive) cont.resume(result)
        }
    }
}

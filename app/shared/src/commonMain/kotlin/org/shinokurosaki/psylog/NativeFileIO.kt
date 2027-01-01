package org.shinokurosaki.psylog

data class PickedTextFile(
    val fileName: String,
    val content: String,
)

/**
 * Platform-native open/save dialog bridge for UTF-8 text files (JSON, CSV, Markdown).
 */
interface NativeFilePicker {
    val isSupported: Boolean

    suspend fun openTextFile(
        title: String,
        extensions: List<String>,
        mimeTypes: List<String>,
    ): PickedTextFile?

    suspend fun saveTextFile(
        title: String,
        suggestedName: String,
        content: String,
        mimeType: String,
    ): String?
}

object NoOpNativeFilePicker : NativeFilePicker {
    override val isSupported: Boolean = false

    override suspend fun openTextFile(
        title: String,
        extensions: List<String>,
        mimeTypes: List<String>,
    ): PickedTextFile? = null

    override suspend fun saveTextFile(
        title: String,
        suggestedName: String,
        content: String,
        mimeType: String,
    ): String? = null
}

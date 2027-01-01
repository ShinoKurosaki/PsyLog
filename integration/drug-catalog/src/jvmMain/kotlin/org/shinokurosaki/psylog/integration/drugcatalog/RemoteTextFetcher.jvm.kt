package org.shinokurosaki.psylog.integration.drugcatalog

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URI

private const val MAX_CATALOG_BYTES = 10 * 1024 * 1024 // 10 MB safety cap

actual fun createDefaultRemoteTextFetcher(): RemoteTextFetcher = RemoteTextFetcher { url, etag ->
    withContext(Dispatchers.IO) {
        var connection: HttpURLConnection? = null
        try {
            connection = (URI(url).toURL().openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10_000
                readTimeout = 15_000
                instanceFollowRedirects = true
                setRequestProperty("Accept", "application/json, text/plain")
                setRequestProperty("User-Agent", "PsyLog-CatalogUpdater/1.0")
                if (!etag.isNullOrBlank()) {
                    setRequestProperty("If-None-Match", etag)
                }
            }

            val code = connection.responseCode
            val responseEtag = connection.getHeaderField("ETag")
            when (code) {
                HttpURLConnection.HTTP_NOT_MODIFIED -> RemoteFetchResponse.NotModified(responseEtag)
                in 200..299 -> {
                    val body = connection.inputStream.use { input ->
                        val buffer = ByteArrayOutputStream()
                        val chunk = ByteArray(8192)
                        var total = 0
                        while (true) {
                            val read = input.read(chunk)
                            if (read <= 0) break
                            total += read
                            if (total > MAX_CATALOG_BYTES) {
                                return@withContext RemoteFetchResponse.Error("远端药库文件超过 10 MB 上限")
                            }
                            buffer.write(chunk, 0, read)
                        }
                        buffer.toString(Charsets.UTF_8.name())
                    }
                    RemoteFetchResponse.Ok(body = body, etag = responseEtag)
                }
                HttpURLConnection.HTTP_NOT_FOUND ->
                    RemoteFetchResponse.Error("未找到远端药库文件 (HTTP 404)", statusCode = code)
                else ->
                    RemoteFetchResponse.Error("远端服务返回异常 (HTTP $code)", statusCode = code)
            }
        } catch (err: Exception) {
            RemoteFetchResponse.Error("无法连接 GitHub：${err.message ?: err::class.simpleName}")
        } finally {
            connection?.disconnect()
        }
    }
}

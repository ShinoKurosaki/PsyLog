package org.shinokurosaki.psylog.core.security

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

@Serializable
data class EncryptedBackupEnvelope(
    val format: String = FORMAT_ID,
    val version: Int = 1,
    val kdf: String = "PBKDF2WithHmacSHA256",
    val iterations: Int = DEFAULT_PBKDF2_ITERATIONS,
    val cipher: String = "AES-256-GCM",
    val saltBase64: String,
    val ivBase64: String,
    val ciphertextBase64: String,
) {
    companion object {
        const val FORMAT_ID = "psylog-encrypted-backup"
        const val DEFAULT_PBKDF2_ITERATIONS = 210_000
    }
}

@OptIn(ExperimentalEncodingApi::class)
object EncryptedBackupCipher {
    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        isLenient = true
        encodeDefaults = true
    }

    private val AAD = "psylog-encrypted-backup:v1".encodeToByteArray()

    fun isEncryptedBackup(raw: String): Boolean {
        val trimmed = raw.trim()
        if (!trimmed.startsWith("{") || !trimmed.contains(EncryptedBackupEnvelope.FORMAT_ID)) return false
        return runCatching {
            val env = json.decodeFromString(EncryptedBackupEnvelope.serializer(), trimmed)
            env.format == EncryptedBackupEnvelope.FORMAT_ID && env.ciphertextBase64.isNotBlank()
        }.getOrDefault(false)
    }

    fun encrypt(
        plaintextJson: String,
        passphrase: String,
        iterations: Int = EncryptedBackupEnvelope.DEFAULT_PBKDF2_ITERATIONS,
    ): String {
        require(passphrase.isNotEmpty()) { "备份加密口令不能为空" }
        val salt = CryptoPrimitives.randomBytes(16)
        val iv = CryptoPrimitives.randomBytes(12)
        val passChars = passphrase.toCharArray()
        val key = CryptoPrimitives.pbkdf2Sha256(passChars, salt, iterations, keyLengthBytes = 32)
        return try {
            val ct = CryptoPrimitives.aesGcmEncrypt(
                key = key,
                iv = iv,
                plaintext = plaintextJson.encodeToByteArray(),
                aad = AAD,
            )
            val envelope = EncryptedBackupEnvelope(
                iterations = iterations,
                saltBase64 = Base64.encode(salt),
                ivBase64 = Base64.encode(iv),
                ciphertextBase64 = Base64.encode(ct),
            )
            json.encodeToString(EncryptedBackupEnvelope.serializer(), envelope)
        } finally {
            passChars.wipe()
            key.wipe()
        }
    }

    fun decrypt(
        encryptedJson: String,
        passphrase: String,
    ): Result<String> {
        if (passphrase.isEmpty()) {
            return Result.failure(IllegalArgumentException("该备份已加密，请输入解密口令"))
        }
        val envelope = runCatching {
            json.decodeFromString(EncryptedBackupEnvelope.serializer(), encryptedJson.trim())
        }.getOrElse {
            return Result.failure(IllegalArgumentException("无法解析加密备份格式"))
        }
        if (envelope.format != EncryptedBackupEnvelope.FORMAT_ID ||
            envelope.cipher != "AES-256-GCM" ||
            envelope.kdf != "PBKDF2WithHmacSHA256"
        ) {
            return Result.failure(IllegalArgumentException("不支持或已被篡改的加密备份头"))
        }
        val salt = runCatching { Base64.decode(envelope.saltBase64) }.getOrElse {
            return Result.failure(IllegalArgumentException("加密备份盐值损坏"))
        }
        val iv = runCatching { Base64.decode(envelope.ivBase64) }.getOrElse {
            return Result.failure(IllegalArgumentException("加密备份 IV 损坏"))
        }
        val ct = runCatching { Base64.decode(envelope.ciphertextBase64) }.getOrElse {
            return Result.failure(IllegalArgumentException("加密备份密文损坏"))
        }
        val passChars = passphrase.toCharArray()
        val key = runCatching {
            CryptoPrimitives.pbkdf2Sha256(passChars, salt, envelope.iterations, keyLengthBytes = 32)
        }.getOrElse {
            passChars.wipe()
            return Result.failure(IllegalArgumentException("密钥派生失败：${it.message}"))
        }
        return try {
            val plainBytes = CryptoPrimitives.aesGcmDecrypt(
                key = key,
                iv = iv,
                ciphertextWithTag = ct,
                aad = AAD,
            )
            Result.success(plainBytes.decodeToString())
        } catch (_: Exception) {
            Result.failure(IllegalArgumentException("解密失败：口令错误或备份文件已被篡改"))
        } finally {
            passChars.wipe()
            key.wipe()
        }
    }
}

package org.shinokurosaki.psylog.core.security

import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

data class MasterKeyInfo(
    val providerName: String,
    val osProtected: Boolean,
    val keyFingerprintHex: String,
)

/**
 * Platform-backed 256-bit master key provider (Android Keystore / Windows DPAPI).
 */
interface PlatformMasterKeyStore {
    fun getOrCreateMasterKey(): ByteArray
    fun describe(): MasterKeyInfo
}

class InMemoryMasterKeyStore(
    private val key: ByteArray = CryptoPrimitives.randomBytes(32),
) : PlatformMasterKeyStore {
    init {
        require(key.size == 32) { "Master key must be 32 bytes" }
    }

    override fun getOrCreateMasterKey(): ByteArray = key.copyOf()

    override fun describe(): MasterKeyInfo = MasterKeyInfo(
        providerName = "In-Memory KeyStore",
        osProtected = false,
        keyFingerprintHex = CryptoPrimitives.sha256Hex(key).take(16),
    )
}

/**
 * Application-layer AES-256-GCM field encryptor for sensitive personal SQLite columns.
 * Uses per-column AAD to prevent cross-column ciphertext substitution and reads legacy
 * unencrypted rows transparently for zero-downtime migration.
 */
@OptIn(ExperimentalEncodingApi::class)
class FieldEncryptor(
    private val masterKeyStore: PlatformMasterKeyStore,
) {
    private val cachedKey: ByteArray by lazy { masterKeyStore.getOrCreateMasterKey() }

    fun describeKeyStore(): MasterKeyInfo = masterKeyStore.describe()

    fun isEncrypted(value: String?): Boolean = value != null && value.startsWith(PREFIX)

    fun encrypt(plaintext: String, columnAad: String): String {
        if (plaintext.startsWith(PREFIX)) return plaintext
        val iv = CryptoPrimitives.randomBytes(12)
        val ct = CryptoPrimitives.aesGcmEncrypt(
            key = cachedKey,
            iv = iv,
            plaintext = plaintext.encodeToByteArray(),
            aad = columnAad.encodeToByteArray(),
        )
        val combined = ByteArray(iv.size + ct.size)
        iv.copyInto(combined, destinationOffset = 0)
        ct.copyInto(combined, destinationOffset = iv.size)
        return PREFIX + Base64.encode(combined)
    }

    fun encryptNullable(plaintext: String?, columnAad: String): String? {
        if (plaintext == null) return null
        return encrypt(plaintext, columnAad)
    }

    fun decryptOrPlaintext(stored: String, columnAad: String): String {
        if (!stored.startsWith(PREFIX)) return stored
        val payload = runCatching { Base64.decode(stored.removePrefix(PREFIX)) }.getOrNull() ?: return stored
        if (payload.size <= 12 + 16) return stored
        val iv = payload.copyOfRange(0, 12)
        val ct = payload.copyOfRange(12, payload.size)
        return runCatching {
            CryptoPrimitives.aesGcmDecrypt(
                key = cachedKey,
                iv = iv,
                ciphertextWithTag = ct,
                aad = columnAad.encodeToByteArray(),
            ).decodeToString()
        }.getOrElse {
            "[已加密记录 · 无法使用当前密钥解密]"
        }
    }

    fun decryptNullable(stored: String?, columnAad: String): String? {
        if (stored == null) return null
        return decryptOrPlaintext(stored, columnAad)
    }

    companion object {
        const val PREFIX = "enc:v1:"
    }
}

/**
 * Redacts personal health/medication text before any diagnostic logging.
 */
object PrivacyLogRedactor {
    fun redactPayload(entityType: String, action: String): String =
        "$entityType:$action [redacted]"
}

package org.shinokurosaki.psylog.core.security

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

@Serializable
data class AppLockVerifier(
    val version: Int = 1,
    val iterations: Int = 210_000,
    val saltBase64: String,
    val hashBase64: String,
) {
    fun toJson(): String = LOCK_JSON.encodeToString(serializer(), this)

    companion object {
        private val LOCK_JSON = Json {
            ignoreUnknownKeys = true
            isLenient = true
            encodeDefaults = true
        }

        fun fromJson(raw: String?): AppLockVerifier? {
            if (raw.isNullOrBlank()) return null
            return runCatching { LOCK_JSON.decodeFromString(serializer(), raw) }.getOrNull()
        }
    }
}

interface AppLockStore {
    fun load(): AppLockVerifier?
    fun save(verifier: AppLockVerifier?)
}

class InMemoryAppLockStore(
    private var current: AppLockVerifier? = null,
) : AppLockStore {
    override fun load(): AppLockVerifier? = current
    override fun save(verifier: AppLockVerifier?) {
        current = verifier
    }
}

/**
 * Optional local passcode lock backed by salted PBKDF2-HMAC-SHA256 verification.
 * Never persists the plaintext passcode.
 */
@OptIn(ExperimentalEncodingApi::class)
class AppLockManager(
    private val store: AppLockStore,
) {
    fun isLockEnabled(): Boolean = store.load() != null

    fun setPasscode(newPasscode: String) {
        require(newPasscode.length >= 4) { "应用锁口令至少需要 4 位字符" }
        val salt = CryptoPrimitives.randomBytes(16)
        val chars = newPasscode.toCharArray()
        val hash = try {
            CryptoPrimitives.pbkdf2Sha256(chars, salt, DEFAULT_ITERATIONS, 32)
        } finally {
            chars.wipe()
        }
        try {
            store.save(
                AppLockVerifier(
                    iterations = DEFAULT_ITERATIONS,
                    saltBase64 = Base64.encode(salt),
                    hashBase64 = Base64.encode(hash),
                )
            )
        } finally {
            hash.wipe()
        }
    }

    fun verify(candidate: String): Boolean {
        val verifier = store.load() ?: return true
        val salt = runCatching { Base64.decode(verifier.saltBase64) }.getOrNull() ?: return false
        val expected = runCatching { Base64.decode(verifier.hashBase64) }.getOrNull() ?: return false
        val chars = candidate.toCharArray()
        val computed = try {
            CryptoPrimitives.pbkdf2Sha256(chars, salt, verifier.iterations, expected.size)
        } finally {
            chars.wipe()
        }
        return try {
            constantTimeEquals(computed, expected)
        } finally {
            computed.wipe()
        }
    }

    fun disableLock(currentPasscode: String): Boolean {
        if (!verify(currentPasscode)) return false
        store.save(null)
        return true
    }

    private companion object {
        const val DEFAULT_ITERATIONS = 210_000
    }
}

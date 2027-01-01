package org.shinokurosaki.psylog.core.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Android Keystore hardware/OS-backed master key provider.
 * Generates a non-exportable AES-256-GCM Key-Encryption-Key inside `AndroidKeyStore`
 * to wrap a random 256-bit Data-Encryption-Key stored in app-private SharedPreferences.
 */
class AndroidKeystoreMasterKeyStore(
    context: Context,
) : PlatformMasterKeyStore {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    @Volatile
    private var cachedKey: ByteArray? = null

    @Synchronized
    override fun getOrCreateMasterKey(): ByteArray {
        cachedKey?.let { return it.copyOf() }

        val kek = getOrCreateKeystoreKek()
        val storedWrapped = prefs.getString(KEY_WRAPPED_DEK, null)
        val storedIv = prefs.getString(KEY_WRAPPED_IV, null)

        if (!storedWrapped.isNullOrBlank() && !storedIv.isNullOrBlank()) {
            val unwrapped = runCatching {
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(
                    Cipher.DECRYPT_MODE,
                    kek,
                    GCMParameterSpec(128, Base64.decode(storedIv, Base64.NO_WRAP)),
                )
                cipher.doFinal(Base64.decode(storedWrapped, Base64.NO_WRAP))
            }.getOrNull()
            if (unwrapped != null && unwrapped.size == 32) {
                cachedKey = unwrapped.copyOf()
                return unwrapped
            }
        }

        val freshDek = CryptoPrimitives.randomBytes(32)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, kek)
        val wrapped = cipher.doFinal(freshDek)
        val iv = cipher.iv

        prefs.edit()
            .putString(KEY_WRAPPED_DEK, Base64.encodeToString(wrapped, Base64.NO_WRAP))
            .putString(KEY_WRAPPED_IV, Base64.encodeToString(iv, Base64.NO_WRAP))
            .apply()

        cachedKey = freshDek.copyOf()
        return freshDek
    }

    override fun describe(): MasterKeyInfo {
        val key = getOrCreateMasterKey()
        return try {
            MasterKeyInfo(
                providerName = "Android Keystore (AES-256-GCM)",
                osProtected = true,
                keyFingerprintHex = CryptoPrimitives.sha256Hex(key).take(16),
            )
        } finally {
            key.wipe()
        }
    }

    private fun getOrCreateKeystoreKek(): SecretKey {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = ks.getKey(KEK_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEK_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val KEK_ALIAS = "psylog_master_kek_v1"
        const val PREFS_NAME = "psylog_keystore_vault"
        const val KEY_WRAPPED_DEK = "wrapped_dek_v1"
        const val KEY_WRAPPED_IV = "wrapped_iv_v1"
    }
}

class AndroidAppLockStore(
    context: Context,
) : AppLockStore {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun load(): AppLockVerifier? =
        AppLockVerifier.fromJson(prefs.getString(KEY_VERIFIER, null))

    override fun save(verifier: AppLockVerifier?) {
        if (verifier == null) {
            prefs.edit().remove(KEY_VERIFIER).apply()
        } else {
            prefs.edit().putString(KEY_VERIFIER, verifier.toJson()).apply()
        }
    }

    private companion object {
        const val PREFS_NAME = "psylog_app_lock"
        const val KEY_VERIFIER = "lock_verifier_v1"
    }
}

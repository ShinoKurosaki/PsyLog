package org.shinokurosaki.psylog.core.security

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class SecurityCryptoTest {

    @Test
    fun aesGcmEncryptDecryptAndRejectsTamperingOrWrongAad() {
        val key = CryptoPrimitives.randomBytes(32)
        val iv = CryptoPrimitives.randomBytes(12)
        val plain = "Sensitive clinical note · 敏感健康记录".encodeToByteArray()
        val aad = "dose_record:notes".encodeToByteArray()

        val ct = CryptoPrimitives.aesGcmEncrypt(key, iv, plain, aad)
        val decrypted = CryptoPrimitives.aesGcmDecrypt(key, iv, ct, aad)
        assertEquals(plain.decodeToString(), decrypted.decodeToString())

        // Wrong AAD must fail GCM authentication
        assertFails {
            CryptoPrimitives.aesGcmDecrypt(key, iv, ct, "other_column".encodeToByteArray())
        }

        // Flipping 1 bit of ciphertext must fail GCM authentication
        val tampered = ct.copyOf()
        tampered[0] = (tampered[0].toInt() xor 0x01).toByte()
        assertFails {
            CryptoPrimitives.aesGcmDecrypt(key, iv, tampered, aad)
        }
    }

    @Test
    fun fieldEncryptorProtectsSensitiveFieldsAndReadsLegacyPlaintext() {
        val encryptor = FieldEncryptor(InMemoryMasterKeyStore())

        val cipher = encryptor.encrypt("夜间轻度嗜睡", "effect_record:description")
        assertTrue(encryptor.isEncrypted(cipher))
        assertFalse(cipher.contains("夜间"))
        assertEquals("夜间轻度嗜睡", encryptor.decryptOrPlaintext(cipher, "effect_record:description"))

        // Legacy plaintext rows remain readable seamlessly
        assertEquals("legacy plaintext", encryptor.decryptOrPlaintext("legacy plaintext", "effect_record:description"))

        // Cross-column ciphertext substitution is rejected
        val wrongColumn = encryptor.decryptOrPlaintext(cipher, "report:title")
        assertNotEquals("夜间轻度嗜睡", wrongColumn)
    }

    @Test
    fun encryptedBackupCipherRoundTripsAndDetectsWrongPassphraseOrTampering() {
        val payload = """{"appName":"PsyLog","personalDataJson":"{\"doses\":[]}"}"""
        val encrypted = EncryptedBackupCipher.encrypt(payload, "StrongPass!2027", iterations = 20_000)

        assertTrue(EncryptedBackupCipher.isEncryptedBackup(encrypted))
        assertFalse(encrypted.contains("personalDataJson"))

        val ok = EncryptedBackupCipher.decrypt(encrypted, "StrongPass!2027")
        assertTrue(ok.isSuccess)
        assertEquals(payload, ok.getOrThrow())

        val wrongPass = EncryptedBackupCipher.decrypt(encrypted, "WrongPass")
        assertTrue(wrongPass.isFailure)

        // Tamper with ciphertextBase64 directly
        val ctMarker = "\"ciphertextBase64\": \""
        val idx = encrypted.indexOf(ctMarker)
        assertTrue(idx >= 0)
        val charPos = idx + ctMarker.length + 2
        val replacementChar = if (encrypted[charPos] == 'A') 'B' else 'A'
        val tampered = encrypted.substring(0, charPos) + replacementChar + encrypted.substring(charPos + 1)
        assertTrue(EncryptedBackupCipher.decrypt(tampered, "StrongPass!2027").isFailure)
    }

    @Test
    fun appLockManagerVerifiesAndDisablesWithPasscode() {
        val manager = AppLockManager(InMemoryAppLockStore())
        assertFalse(manager.isLockEnabled())

        manager.setPasscode("246810")
        assertTrue(manager.isLockEnabled())
        assertTrue(manager.verify("246810"))
        assertFalse(manager.verify("000000"))

        assertFalse(manager.disableLock("wrong"))
        assertTrue(manager.isLockEnabled())

        assertTrue(manager.disableLock("246810"))
        assertFalse(manager.isLockEnabled())
    }
}

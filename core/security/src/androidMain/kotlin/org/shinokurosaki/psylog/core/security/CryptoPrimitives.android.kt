package org.shinokurosaki.psylog.core.security

import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

private val androidSecureRandom = SecureRandom()

internal actual fun platformRandomBytes(length: Int): ByteArray {
    require(length > 0) { "length must be positive" }
    return ByteArray(length).also { androidSecureRandom.nextBytes(it) }
}

internal actual fun platformPbkdf2Sha256(
    passphrase: CharArray,
    salt: ByteArray,
    iterations: Int,
    keyLengthBytes: Int,
): ByteArray {
    require(iterations >= 10_000) { "PBKDF2 iterations too low" }
    val spec = PBEKeySpec(passphrase, salt, iterations, keyLengthBytes * 8)
    return try {
        SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
    } finally {
        spec.clearPassword()
    }
}

internal actual fun platformAesGcmEncrypt(
    key: ByteArray,
    iv: ByteArray,
    plaintext: ByteArray,
    aad: ByteArray?,
): ByteArray {
    require(key.size == 32) { "AES-256 key must be 32 bytes" }
    require(iv.size == 12) { "GCM IV must be 12 bytes" }
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
    if (aad != null && aad.isNotEmpty()) {
        cipher.updateAAD(aad)
    }
    return cipher.doFinal(plaintext)
}

internal actual fun platformAesGcmDecrypt(
    key: ByteArray,
    iv: ByteArray,
    ciphertextWithTag: ByteArray,
    aad: ByteArray?,
): ByteArray {
    require(key.size == 32) { "AES-256 key must be 32 bytes" }
    require(iv.size == 12) { "GCM IV must be 12 bytes" }
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
    if (aad != null && aad.isNotEmpty()) {
        cipher.updateAAD(aad)
    }
    return cipher.doFinal(ciphertextWithTag)
}

internal actual fun platformSha256Hex(bytes: ByteArray): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
    val hex = StringBuilder(digest.size * 2)
    for (b in digest) {
        hex.append(((b.toInt() ushr 4) and 0xF).toString(16))
        hex.append((b.toInt() and 0xF).toString(16))
    }
    return hex.toString()
}

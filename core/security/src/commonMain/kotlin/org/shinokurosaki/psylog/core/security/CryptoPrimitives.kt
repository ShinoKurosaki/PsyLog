package org.shinokurosaki.psylog.core.security

/**
 * Platform cryptographic primitives backed by JDK / Android JCA (`javax.crypto`).
 */
object CryptoPrimitives {
    fun randomBytes(length: Int): ByteArray = platformRandomBytes(length)

    /**
     * PBKDF2-HMAC-SHA256 key derivation.
     */
    fun pbkdf2Sha256(
        passphrase: CharArray,
        salt: ByteArray,
        iterations: Int,
        keyLengthBytes: Int = 32,
    ): ByteArray = platformPbkdf2Sha256(passphrase, salt, iterations, keyLengthBytes)

    /**
     * AES-256-GCM encryption returning ciphertext concatenated with the 16-byte authentication tag.
     */
    fun aesGcmEncrypt(
        key: ByteArray,
        iv: ByteArray,
        plaintext: ByteArray,
        aad: ByteArray? = null,
    ): ByteArray = platformAesGcmEncrypt(key, iv, plaintext, aad)

    /**
     * AES-256-GCM decryption & authentication tag verification. Throws on tampering or wrong key.
     */
    fun aesGcmDecrypt(
        key: ByteArray,
        iv: ByteArray,
        ciphertextWithTag: ByteArray,
        aad: ByteArray? = null,
    ): ByteArray = platformAesGcmDecrypt(key, iv, ciphertextWithTag, aad)

    fun sha256Hex(bytes: ByteArray): String = platformSha256Hex(bytes)
}

internal expect fun platformRandomBytes(length: Int): ByteArray

internal expect fun platformPbkdf2Sha256(
    passphrase: CharArray,
    salt: ByteArray,
    iterations: Int,
    keyLengthBytes: Int,
): ByteArray

internal expect fun platformAesGcmEncrypt(
    key: ByteArray,
    iv: ByteArray,
    plaintext: ByteArray,
    aad: ByteArray?,
): ByteArray

internal expect fun platformAesGcmDecrypt(
    key: ByteArray,
    iv: ByteArray,
    ciphertextWithTag: ByteArray,
    aad: ByteArray?,
): ByteArray

internal expect fun platformSha256Hex(bytes: ByteArray): String

fun ByteArray.wipe() {
    fill(0)
}

fun CharArray.wipe() {
    fill('\u0000')
}

fun constantTimeEquals(a: ByteArray, b: ByteArray): Boolean {
    if (a.size != b.size) return false
    var diff = 0
    for (i in a.indices) {
        diff = diff or (a[i].toInt() xor b[i].toInt())
    }
    return diff == 0
}

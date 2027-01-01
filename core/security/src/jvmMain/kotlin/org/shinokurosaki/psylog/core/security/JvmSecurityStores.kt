package org.shinokurosaki.psylog.core.security

import java.io.File
import java.util.Base64
import java.util.concurrent.TimeUnit

/**
 * Windows DPAPI-protected 256-bit master key store for Desktop JVM.
 * Uses `System.Security.Cryptography.ProtectedData` (`CurrentUser` scope) on Windows,
 * and falls back to an owner-only local key file on non-Windows desktop OSes.
 */
class JvmMasterKeyStore(
    private val securityDir: File = defaultSecurityDir(),
) : PlatformMasterKeyStore {

    private val dpapiKeyFile = File(securityDir, "master.key.dpapi")
    private val rawKeyFile = File(securityDir, "master.key")
    private val isWindows = System.getProperty("os.name").orEmpty().lowercase().contains("win")

    @Volatile
    private var cachedKey: ByteArray? = null

    @Volatile
    private var dpapiActive: Boolean = false

    @Synchronized
    override fun getOrCreateMasterKey(): ByteArray {
        cachedKey?.let { return it.copyOf() }
        securityDir.mkdirs()

        // 1. Try existing Windows DPAPI key first
        if (isWindows && dpapiKeyFile.exists()) {
            val protectedB64 = runCatching { dpapiKeyFile.readText(Charsets.UTF_8).trim() }.getOrNull()
            if (!protectedB64.isNullOrEmpty()) {
                val unprotected = unprotectWithWindowsDpapi(protectedB64)
                if (unprotected != null && unprotected.size == 32) {
                    cachedKey = unprotected.copyOf()
                    dpapiActive = true
                    return unprotected
                }
            }
        }

        // 2. Try existing fallback key file
        if (rawKeyFile.exists()) {
            val loaded = runCatching {
                Base64.getDecoder().decode(rawKeyFile.readText(Charsets.UTF_8).trim())
            }.getOrNull()
            if (loaded != null && loaded.size == 32) {
                cachedKey = loaded.copyOf()
                dpapiActive = false
                return loaded
            }
        }

        // 3. Generate a fresh 256-bit master key and protect it
        val freshKey = CryptoPrimitives.randomBytes(32)
        if (isWindows) {
            val protectedB64 = protectWithWindowsDpapi(freshKey)
            if (protectedB64 != null) {
                dpapiKeyFile.writeText(protectedB64, Charsets.UTF_8)
                restrictFilePermissions(dpapiKeyFile)
                cachedKey = freshKey.copyOf()
                dpapiActive = true
                return freshKey
            }
        }

        rawKeyFile.writeText(Base64.getEncoder().encodeToString(freshKey), Charsets.UTF_8)
        restrictFilePermissions(rawKeyFile)
        cachedKey = freshKey.copyOf()
        dpapiActive = false
        return freshKey
    }

    override fun describe(): MasterKeyInfo {
        val key = getOrCreateMasterKey()
        return try {
            MasterKeyInfo(
                providerName = if (dpapiActive) "Windows DPAPI (CurrentUser)" else "本地受限密钥文件",
                osProtected = dpapiActive,
                keyFingerprintHex = CryptoPrimitives.sha256Hex(key).take(16),
            )
        } finally {
            key.wipe()
        }
    }

    private fun protectWithWindowsDpapi(rawBytes: ByteArray): String? {
        val inputB64 = Base64.getEncoder().encodeToString(rawBytes)
        val script = """
            Add-Type -AssemblyName System.Security
            ${'$'}bytes = [Convert]::FromBase64String('${inputB64}')
            ${'$'}enc = [System.Security.Cryptography.ProtectedData]::Protect(${'$'}bytes, ${'$'}null, [System.Security.Cryptography.DataProtectionScope]::CurrentUser)
            [Console]::Out.Write([Convert]::ToBase64String(${'$'}enc))
        """.trimIndent()
        return runPowerShell(script)?.takeIf { it.isNotBlank() }
    }

    private fun unprotectWithWindowsDpapi(protectedB64: String): ByteArray? {
        val safeB64 = protectedB64.replace(Regex("[^A-Za-z0-9+/=]"), "")
        if (safeB64.isEmpty()) return null
        val script = """
            Add-Type -AssemblyName System.Security
            ${'$'}enc = [Convert]::FromBase64String('${safeB64}')
            ${'$'}dec = [System.Security.Cryptography.ProtectedData]::Unprotect(${'$'}enc, ${'$'}null, [System.Security.Cryptography.DataProtectionScope]::CurrentUser)
            [Console]::Out.Write([Convert]::ToBase64String(${'$'}dec))
        """.trimIndent()
        val outB64 = runPowerShell(script) ?: return null
        return runCatching { Base64.getDecoder().decode(outB64.trim()) }.getOrNull()
    }

    private fun runPowerShell(script: String): String? {
        return runCatching {
            val encoded = Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
            val proc = ProcessBuilder(
                "powershell.exe",
                "-NoProfile",
                "-NonInteractive",
                "-ExecutionPolicy", "Bypass",
                "-EncodedCommand", encoded,
            ).redirectErrorStream(false).start()
            val finished = proc.waitFor(8, TimeUnit.SECONDS)
            if (!finished) {
                proc.destroyForcibly()
                return null
            }
            if (proc.exitValue() != 0) return null
            proc.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }.trim()
        }.getOrNull()
    }

    private fun restrictFilePermissions(file: File) {
        file.setReadable(false, false)
        file.setWritable(false, false)
        file.setReadable(true, true)
        file.setWritable(true, true)
    }

    companion object {
        fun defaultSecurityDir(): File {
            val userHome = System.getProperty("user.home") ?: "."
            return File(File(userHome, ".psylog"), "security")
        }
    }
}

class JvmAppLockStore(
    private val lockFile: File = File(JvmMasterKeyStore.defaultSecurityDir(), "app_lock.json"),
) : AppLockStore {
    override fun load(): AppLockVerifier? {
        if (!lockFile.exists()) return null
        return AppLockVerifier.fromJson(runCatching { lockFile.readText(Charsets.UTF_8) }.getOrNull())
    }

    override fun save(verifier: AppLockVerifier?) {
        try {
            if (verifier == null) {
                if (lockFile.exists()) lockFile.delete()
            } else {
                lockFile.parentFile?.mkdirs()
                lockFile.writeText(verifier.toJson(), Charsets.UTF_8)
            }
        } catch (_: Exception) {
            // Keep resilient if directory is read-only.
        }
    }
}

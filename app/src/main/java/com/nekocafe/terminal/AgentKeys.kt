package com.nekocafe.terminal

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * API keys for AI agents (`neko agent key ...`), kept as environment variables for new sessions.
 *
 * Each key is encrypted with AES-GCM under a key that lives in the Android Keystore (in the
 * phone's secure hardware where it has one) and never leaves it, so the files in
 * files/agent-keys are useless if copied off the phone. New sessions get the keys as
 * environment variables, e.g. GEMINI_API_KEY, which is how the agents read them.
 */
object AgentKeys {
    private const val KEYSTORE = "AndroidKeyStore"
    private const val ALIAS = "neko-agent-keys"
    private const val GCM_TAG_BITS = 128
    private val NAME = Regex("[A-Z_][A-Z0-9_]{0,63}")

    /** Variables the terminal itself needs; a key with one of these names would break sessions. */
    private val RESERVED = setOf(
        "PATH", "HOME", "PREFIX", "TMPDIR", "SHELL", "ENV", "TERM", "COLORTERM", "LANG", "PWD", "USER",
        "LD_PRELOAD", "LD_LIBRARY_PATH", "LD_AUDIT", "CLASSPATH", "BOOTCLASSPATH",
    )

    fun isValidName(name: String) = NAME.matches(name) && name !in RESERVED &&
        !name.startsWith("NEKO_") && !name.startsWith("ANDROID_") && !name.startsWith("LD_")

    private fun dir(context: Context) = File(context.filesDir, "agent-keys")

    /** Names of the stored keys, sorted. */
    fun names(context: Context): List<String> =
        dir(context).listFiles()?.map { it.name }?.filter { isValidName(it) }?.sorted() ?: emptyList()

    fun set(context: Context, name: String, value: String) {
        require(isValidName(name)) { "not a valid variable name: $name" }
        require(value.isNotEmpty() && value.length <= 4096 && value.none { it == '\n' || it == '\u0000' }) {
            "the key must be one line of text"
        }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val iv = cipher.iv
        val sealed = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        val d = dir(context).apply { mkdirs() }
        val tmp = File(d, ".$name.new")
        tmp.writeBytes(byteArrayOf(iv.size.toByte()) + iv + sealed)
        if (!tmp.renameTo(File(d, name))) {
            tmp.delete()
            throw IllegalStateException("could not save the key")
        }
    }

    fun delete(context: Context, name: String): Boolean =
        isValidName(name) && File(dir(context), name).delete()

    /** All stored keys, decrypted; a key that cannot be read (e.g. after a restore) is left out. */
    fun all(context: Context): Map<String, String> {
        val names = names(context)
        if (names.isEmpty()) return emptyMap()
        val key = try {
            secretKey()
        } catch (_: Exception) {
            return emptyMap()
        }
        val result = LinkedHashMap<String, String>()
        for (name in names) {
            try {
                val data = File(dir(context), name).readBytes()
                val ivLen = data[0].toInt()
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, data, 1, ivLen))
                result[name] = String(cipher.doFinal(data, 1 + ivLen, data.size - 1 - ivLen), Charsets.UTF_8)
            } catch (_: Exception) {
                // Unreadable: skip it; `neko agent key` can store it again.
            }
        }
        return result
    }

    private fun secretKey(): SecretKey {
        val ks = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }
}

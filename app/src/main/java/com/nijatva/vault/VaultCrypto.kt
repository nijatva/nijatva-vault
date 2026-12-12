package com.nijatva.vault

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.CipherInputStream
import javax.crypto.CipherOutputStream
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * The cryptography, and nothing else.
 *
 * Every item is sealed with AES-256-GCM under one master key that lives in the Android
 * Keystore and never leaves it. Files are written as:
 *
 *     "NIJV1" | 12-byte IV | ciphertext + 128-bit tag
 *
 * Backups use a different key, derived from a passphrase with PBKDF2, because a Keystore
 * key cannot be restored onto another device.
 */
object VaultCrypto {

    private const val KEYSTORE = "AndroidKeyStore"
    private const val ALIAS = "nijatva.vault.master"
    private val MAGIC = byteArrayOf('N'.code.toByte(), 'I'.code.toByte(), 'J'.code.toByte(),
        'V'.code.toByte(), '1'.code.toByte())
    private const val IV_BYTES = 12
    private const val TAG_BITS = 128
    private const val BUFFER = 64 * 1024

    const val PBKDF2_ROUNDS = 120_000

    private val rng = SecureRandom()

    fun masterKey(): SecretKey {
        val ks = KeyStore.getInstance(KEYSTORE)
        ks.load(null)
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }

        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        gen.init(
            KeyGenParameterSpec.Builder(
                ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return gen.generateKey()
    }

    /** Copies [input] into [output] as a sealed vault file; returns the plaintext length. */
    fun seal(input: InputStream, output: OutputStream, key: SecretKey): Long {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key)
        output.write(MAGIC)
        output.write(cipher.iv)

        val sealed = CipherOutputStream(output, cipher)
        val buf = ByteArray(BUFFER)
        var total = 0L
        while (true) {
            val n = input.read(buf)
            if (n <= 0) break
            sealed.write(buf, 0, n)
            total += n
        }
        sealed.close() // writes the tag and closes the sink
        return total
    }

    /** Opens a sealed vault file. Reading fails if it was tampered with. */
    fun unseal(input: InputStream, key: SecretKey): InputStream {
        val magic = ByteArray(MAGIC.size)
        readFully(input, magic)
        if (!magic.contentEquals(MAGIC)) throw IOException("Not a Nijatva Vault file")

        val iv = ByteArray(IV_BYTES)
        readFully(input, iv)

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
        return CipherInputStream(input, cipher)
    }

    fun sealBytes(plain: ByteArray, key: SecretKey): ByteArray {
        val out = ByteArrayOutputStream(plain.size + 64)
        seal(ByteArrayInputStream(plain), out, key)
        return out.toByteArray()
    }

    fun unsealBytes(sealed: ByteArray, key: SecretKey): ByteArray {
        val input = unseal(ByteArrayInputStream(sealed), key)
        val out = ByteArrayOutputStream(sealed.size)
        input.use { it.copyTo(out) }
        return out.toByteArray()
    }

    /** AES-256 key for a backup passphrase. The salt must be stored next to the backup. */
    fun passphraseKey(passphrase: String, salt: ByteArray, rounds: Int): SecretKey {
        val spec = PBEKeySpec(passphrase.toCharArray(), salt, rounds, 256)
        try {
            val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            return SecretKeySpec(factory.generateSecret(spec).encoded, "AES")
        } finally {
            spec.clearPassword()
        }
    }

    fun randomBytes(n: Int): ByteArray = ByteArray(n).also { rng.nextBytes(it) }

    fun digest(value: String, salt: ByteArray, rounds: Int): ByteArray {
        val spec = PBEKeySpec(value.toCharArray(), salt, rounds, 256)
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                .generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    private fun readFully(input: InputStream, buf: ByteArray) {
        var off = 0
        while (off < buf.size) {
            val n = input.read(buf, off, buf.size - off)
            if (n < 0) throw IOException("Truncated vault file")
            off += n
        }
    }
}

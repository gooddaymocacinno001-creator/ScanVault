package com.example.data.crypto

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

data class EncryptedPayload(
    val ciphertextBase64: String,
    val ivBase64: String
)

data class DerivedPassphraseKey(
    val secretKey: SecretKey,
    val saltBase64: String,
    val keyVerifierHash: String,
    val iterations: Int
)

/**
 * End-to-End Encryption engine using AES-256-GCM.
 * Supports both hardware-backed AndroidKeyStore default sealing and
 * user-controlled PBKDF2-HMAC-SHA256 Master Passphrase keys for true zero-knowledge E2EE.
 */
class VaultCryptoManager {

    private val random = SecureRandom()

    @Volatile
    private var activePassphraseKey: SecretKey? = null

    fun hasActivePassphraseKey(): Boolean = activePassphraseKey != null

    fun lockPassphraseKey() {
        activePassphraseKey = null
    }

    fun deriveNewPassphraseKey(passphrase: String, iterations: Int = DEFAULT_ITERATIONS): DerivedPassphraseKey {
        require(passphrase.length >= 4) { "Kata sandi brankas minimal 4 karakter" }
        val salt = ByteArray(16)
        random.nextBytes(salt)
        val key = deriveKeyBytes(passphrase, salt, iterations)
        val verifier = computeVerifierHash(key)
        val secretKey = SecretKeySpec(key, "AES")
        activePassphraseKey = secretKey
        return DerivedPassphraseKey(
            secretKey = secretKey,
            saltBase64 = Base64.encodeToString(salt, Base64.NO_WRAP),
            keyVerifierHash = verifier,
            iterations = iterations
        )
    }

    fun unlockWithPassphrase(
        passphrase: String,
        saltBase64: String,
        expectedVerifierHash: String,
        iterations: Int = DEFAULT_ITERATIONS
    ): Boolean {
        return try {
            val salt = Base64.decode(saltBase64, Base64.NO_WRAP)
            val keyBytes = deriveKeyBytes(passphrase, salt, iterations)
            val candidateVerifier = computeVerifierHash(keyBytes)
            if (MessageDigest.isEqual(candidateVerifier.toByteArray(), expectedVerifierHash.toByteArray())) {
                activePassphraseKey = SecretKeySpec(keyBytes, "AES")
                true
            } else {
                false
            }
        } catch (_: Exception) {
            false
        }
    }

    fun encryptString(plaintext: String, usePassphraseIfAvailable: Boolean = true): EncryptedPayload {
        val encrypted = encryptBytes(plaintext.toByteArray(Charsets.UTF_8), usePassphraseIfAvailable)
        return EncryptedPayload(
            ciphertextBase64 = Base64.encodeToString(encrypted.first, Base64.NO_WRAP),
            ivBase64 = Base64.encodeToString(encrypted.second, Base64.NO_WRAP)
        )
    }

    fun decryptString(
        ciphertextBase64: String,
        ivBase64: String,
        cipherUsed: String = "AES-256-GCM"
    ): String? {
        return try {
            val cipherBytes = Base64.decode(ciphertextBase64, Base64.NO_WRAP)
            val iv = Base64.decode(ivBase64, Base64.NO_WRAP)
            val plain = decryptBytes(cipherBytes, iv, cipherUsed) ?: return null
            String(plain, Charsets.UTF_8)
        } catch (_: Exception) {
            null
        }
    }

    fun encryptBytes(plainBytes: ByteArray, usePassphraseIfAvailable: Boolean = true): Pair<ByteArray, ByteArray> {
        val key = resolveEncryptionKey(usePassphraseIfAvailable)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        if (usePassphraseIfAvailable && activePassphraseKey != null) {
            val iv = ByteArray(GCM_IV_LENGTH)
            random.nextBytes(iv)
            cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            return cipher.doFinal(plainBytes) to iv
        } else {
            // AndroidKeyStore generates a secure random IV internally when none is passed
            cipher.init(Cipher.ENCRYPT_MODE, key)
            val encrypted = cipher.doFinal(plainBytes)
            return encrypted to cipher.iv
        }
    }

    fun decryptBytes(cipherBytes: ByteArray, iv: ByteArray, cipherUsed: String = "AES-256-GCM"): ByteArray? {
        return try {
            val key = if (cipherUsed == "AES-256-GCM" && activePassphraseKey != null) {
                activePassphraseKey!!
            } else if (cipherUsed == "DEVICE_KEYSTORE") {
                getOrCreateKeystoreKey()
            } else {
                activePassphraseKey ?: getOrCreateKeystoreKey()
            }
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            cipher.doFinal(cipherBytes)
        } catch (_: Exception) {
            null
        }
    }

    fun currentCipherName(vaultProtected: Boolean): String =
        if (vaultProtected && activePassphraseKey != null) "AES-256-GCM" else "DEVICE_KEYSTORE"

    fun keyFingerprint(): String {
        val key = activePassphraseKey ?: getOrCreateKeystoreKey()
        val encoded = key.encoded ?: "ANDROID_KEYSTORE_HARDWARE_KEY".toByteArray()
        val digest = MessageDigest.getInstance("SHA-256").digest(encoded)
        return digest.take(8).joinToString(":") { "%02X".format(it) }
    }

    private fun resolveEncryptionKey(usePassphraseIfAvailable: Boolean): SecretKey {
        if (usePassphraseIfAvailable) {
            activePassphraseKey?.let { return it }
        }
        return getOrCreateKeystoreKey()
    }

    private fun deriveKeyBytes(passphrase: String, salt: ByteArray, iterations: Int): ByteArray {
        val spec = PBEKeySpec(passphrase.toCharArray(), salt, iterations, 256)
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        return factory.generateSecret(spec).encoded
    }

    private fun computeVerifierHash(keyBytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update("SCANVAULT_E2EE_VERIFIER_V1".toByteArray(Charsets.UTF_8))
        digest.update(keyBytes)
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun getOrCreateKeystoreKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getKey(KEYSTORE_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEYSTORE_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val KEYSTORE_ALIAS = "ScanVaultMasterWrapKey"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val GCM_IV_LENGTH = 12
        const val GCM_TAG_BITS = 128
        const val DEFAULT_ITERATIONS = 120_000
    }
}

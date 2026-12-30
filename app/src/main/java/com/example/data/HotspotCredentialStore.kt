package com.example.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Encrypts and stores the car stereo hotspot WPA2 passphrase locally using AndroidKeyStore
 * (AES/GCM/NoPadding) inside `noBackupFilesDir` so credentials are never persisted in plaintext
 * or included in cloud backups.
 */
class HotspotCredentialStore(context: Context) {

    private val encryptedFile = File(context.noBackupFilesDir, ENCRYPTED_FILE_NAME)

    suspend fun savePassphrase(passphrase: String) = withContext(Dispatchers.IO) {
        if (passphrase.isEmpty()) {
            clearPassphrase()
            return@withContext
        }
        val secretKey = getOrCreateKey()
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey)
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(passphrase.toByteArray(Charsets.UTF_8))

        val payload = ByteArray(2 + iv.size + ciphertext.size)
        payload[0] = FORMAT_VERSION
        payload[1] = iv.size.toByte()
        System.arraycopy(iv, 0, payload, 2, iv.size)
        System.arraycopy(ciphertext, 0, payload, 2 + iv.size, ciphertext.size)

        val tempFile = File(encryptedFile.parentFile, "$ENCRYPTED_FILE_NAME.tmp")
        tempFile.writeBytes(payload)
        if (!tempFile.renameTo(encryptedFile)) {
            encryptedFile.writeBytes(payload)
            tempFile.delete()
        }
    }

    suspend fun loadPassphrase(): String = withContext(Dispatchers.IO) {
        if (!encryptedFile.exists()) return@withContext ""
        return@withContext try {
            val payload = encryptedFile.readBytes()
            if (payload.size < 3 || payload[0] != FORMAT_VERSION) return@withContext ""
            val ivLen = payload[1].toInt() and 0xFF
            if (ivLen !in 12..16 || payload.size <= 2 + ivLen) return@withContext ""

            val iv = payload.copyOfRange(2, 2 + ivLen)
            val ciphertext = payload.copyOfRange(2 + ivLen, payload.size)
            val secretKey = getExistingKey() ?: return@withContext ""
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv))
            String(cipher.doFinal(ciphertext), Charsets.UTF_8)
        } catch (_: Exception) {
            ""
        }
    }

    suspend fun clearPassphrase() = withContext(Dispatchers.IO) {
        try {
            if (encryptedFile.exists()) encryptedFile.delete()
        } catch (_: Exception) {
        }
    }

    fun hasSavedPassphrase(): Boolean = encryptedFile.exists() && encryptedFile.length() > 2L

    private fun getExistingKey(): SecretKey? {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        return keyStore.getKey(KEY_ALIAS, null) as? SecretKey
    }

    private fun getOrCreateKey(): SecretKey {
        getExistingKey()?.let { return it }
        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .build()
        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "velo_peer_wifi_aes_key"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_LENGTH_BITS = 128
        private const val FORMAT_VERSION: Byte = 1
        private const val ENCRYPTED_FILE_NAME = "hotspot_passphrase.enc"
    }
}

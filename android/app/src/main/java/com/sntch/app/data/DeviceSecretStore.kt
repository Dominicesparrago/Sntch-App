package com.sntch.app.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.nio.ByteBuffer
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Encrypted, device-local credentials backed by a non-exportable Android Keystore AES key. */
interface SecretStore {
    fun get(name: String): String?
    fun put(name: String, secret: String)
    fun remove(name: String)
    fun getOrCreateHex(name: String, byteCount: Int = 32): String
}

class DeviceSecretStore(context: Context) : SecretStore {
    private val prefs = context.getSharedPreferences("sntch-secure-secrets", Context.MODE_PRIVATE)
    private val random = SecureRandom()

    @Synchronized
    override fun get(name: String): String? {
        val encoded = prefs.getString(key(name), null) ?: return null
        val bytes = try {
            Base64.decode(encoded, Base64.NO_WRAP)
        } catch (error: IllegalArgumentException) {
            throw SecretStoreException("Stored credential data is damaged.", error)
        }
        if (bytes.size < IV_BYTES + TAG_BYTES) throw SecretStoreException("Stored credential data is incomplete.")
        return try {
            val buffer = ByteBuffer.wrap(bytes)
            val iv = ByteArray(IV_BYTES).also(buffer::get)
            val ciphertext = ByteArray(buffer.remaining()).also(buffer::get)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, aesKey(name), GCMParameterSpec(TAG_BITS, iv))
            cipher.doFinal(ciphertext).toString(Charsets.UTF_8)
        } catch (error: Exception) {
            throw SecretStoreException("Credential could not be decrypted by this device.", error)
        }
    }

    @Synchronized
    override fun put(name: String, secret: String) {
        require(secret.isNotEmpty()) { "Credential must not be empty." }
        try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, aesKey(name))
            val encrypted = cipher.doFinal(secret.toByteArray(Charsets.UTF_8))
            val value = ByteBuffer.allocate(cipher.iv.size + encrypted.size)
                .put(cipher.iv)
                .put(encrypted)
                .array()
            check(prefs.edit().putString(key(name), Base64.encodeToString(value, Base64.NO_WRAP)).commit()) {
                "Credential storage failed."
            }
        } catch (error: Exception) {
            throw SecretStoreException("Credential storage failed.", error)
        }
    }

    @Synchronized
    override fun remove(name: String) {
        prefs.edit().remove(key(name)).commit()
        runCatching {
            val store = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
            store.deleteEntry(alias(name))
        }
    }

    /** Create a stable random lowercase hex credential once, then reuse it for this installation. */
    @Synchronized
    override fun getOrCreateHex(name: String, byteCount: Int): String {
        require(byteCount in 16..64)
        get(name)?.let { return it }
        val bytes = ByteArray(byteCount).also(random::nextBytes)
        return bytes.joinToString("") { "%02x".format(it) }.also { put(name, it) }
    }

    private fun aesKey(name: String): SecretKey {
        val store = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        (store.getKey(alias(name), null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        generator.init(
            KeyGenParameterSpec.Builder(
                alias(name),
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build(),
        )
        return generator.generateKey()
    }

    private fun key(name: String): String {
        require(name.matches(Regex("[a-zA-Z0-9._-]{1,64}"))) { "Invalid secure credential name." }
        return "secret:$name"
    }

    private fun alias(name: String): String = "com.sntch.secret.${key(name).removePrefix("secret:")}"

    companion object {
        private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val IV_BYTES = 12
        private const val TAG_BITS = 128
        private const val TAG_BYTES = TAG_BITS / 8
    }
}

class SecretStoreException(message: String, cause: Throwable? = null) : Exception(message, cause)

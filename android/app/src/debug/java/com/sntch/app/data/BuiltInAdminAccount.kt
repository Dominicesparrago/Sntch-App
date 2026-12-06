package com.sntch.app.data

import java.security.MessageDigest
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/** Local debug-only app-admin gate. It grants no academic or controller access. */
object BuiltInAdminAccount {
    val isEnabled: Boolean = true

    private const val USERNAME = "admin"
    private const val ITERATIONS = 210_000
    private const val HASH_BITS = 256
    private val salt = "7c96d350a5e1f00ab82e58a363ddc5c4".hexBytes()
    private val verifier = "062027f37b3c466fe200e970ab42b71fac9a5dcd8a8cc60f7d9b3a19c849f40f".hexBytes()

    fun authenticate(username: String, password: CharArray): Boolean {
        return try {
            if (!username.trim().equals(USERNAME, ignoreCase = true)) {
                false
            } else {
                val spec = PBEKeySpec(password, salt, ITERATIONS, HASH_BITS)
                try {
                    val candidate = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                        .generateSecret(spec)
                        .encoded
                    MessageDigest.isEqual(candidate, verifier)
                } finally {
                    spec.clearPassword()
                }
            }
        } finally {
            password.fill('\u0000')
        }
    }

    private fun String.hexBytes(): ByteArray =
        chunked(2).map { it.toInt(16).toByte() }.toByteArray()
}

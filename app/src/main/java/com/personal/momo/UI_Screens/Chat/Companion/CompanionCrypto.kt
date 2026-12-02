package com.personal.momo.UI_Screens.Chat.Companion

import android.util.Base64
import com.personal.momo.SecurityConfig
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

object CompanionCrypto {
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val GCM_IV_LENGTH = 12
    private const val GCM_TAG_BITS = 128
    private const val CODE_ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"
    private val secureRandom = SecureRandom()

    fun deriveBootstrapKey(): SecretKeySpec {
        val digest = MessageDigest.getInstance("SHA-256")
        val keyBytes = digest.digest("MOMO_COMPANION_BOOT_V1|${SecurityConfig.SALT}".toByteArray(Charsets.UTF_8))
        return SecretKeySpec(keyBytes, "AES")
    }

    fun deriveSessionKey(token: String): SecretKeySpec {
        val digest = MessageDigest.getInstance("SHA-256")
        val keyBytes = digest.digest("$token|MOMO_COMPANION_SESSION_V1|${SecurityConfig.SALT}".toByteArray(Charsets.UTF_8))
        return SecretKeySpec(keyBytes, "AES")
    }

    fun generatePairingCode(length: Int = 6): String {
        val chars = CharArray(length)
        for (i in 0 until length) {
            chars[i] = CODE_ALPHABET[secureRandom.nextInt(CODE_ALPHABET.length)]
        }
        return String(chars)
    }

    fun generateSessionToken(): String {
        val bytes = ByteArray(32)
        secureRandom.nextBytes(bytes)
        return Base64.encodeToString(bytes, Base64.NO_WRAP)
    }

    fun constantTimeEquals(a: String, b: String): Boolean {
        return MessageDigest.isEqual(
            a.toByteArray(Charsets.UTF_8),
            b.toByteArray(Charsets.UTF_8)
        )
    }

    fun encrypt(plainBytes: ByteArray, key: SecretKeySpec): ByteArray {
        val iv = ByteArray(GCM_IV_LENGTH)
        secureRandom.nextBytes(iv)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        val cipherBytes = cipher.doFinal(plainBytes)
        val combined = ByteArray(GCM_IV_LENGTH + cipherBytes.size)
        System.arraycopy(iv, 0, combined, 0, GCM_IV_LENGTH)
        System.arraycopy(cipherBytes, 0, combined, GCM_IV_LENGTH, cipherBytes.size)
        return combined
    }

    fun decrypt(encryptedBytes: ByteArray, key: SecretKeySpec): ByteArray {
        if (encryptedBytes.size <= GCM_IV_LENGTH + 16) {
            throw IllegalArgumentException("Encrypted frame too short")
        }
        val iv = encryptedBytes.copyOfRange(0, GCM_IV_LENGTH)
        val cipherBody = encryptedBytes.copyOfRange(GCM_IV_LENGTH, encryptedBytes.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        return cipher.doFinal(cipherBody)
    }
}

package com.abolfazl.onlineradios

import android.util.Base64
import org.json.JSONObject
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Encrypts the backup on the phone before it is uploaded, with a password only the user knows.
 * A GitHub "secret" gist is not private (anyone with its link can read it), so the content itself
 * must be unreadable: AES-256-GCM with a key made from the password by PBKDF2-HMAC-SHA256.
 * The password is never uploaded.
 */
object CryptoBox {

    class WrongPasswordException : Exception("Wrong password, or the backup is damaged")

    private const val ITERATIONS = 150_000
    private val random = SecureRandom()

    const val MIN_PASSWORD_LENGTH = 8

    // PBKDF2 written out by hand, because the SHA-256 version of it exists only from Android 8.
    private fun pbkdf2(password: String, salt: ByteArray, iterations: Int): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(password.toByteArray(Charsets.UTF_8), "HmacSHA256"))
        mac.update(salt)
        mac.update(byteArrayOf(0, 0, 0, 1))
        var u = mac.doFinal()
        val result = u.copyOf()
        for (i in 1 until iterations) {
            u = mac.doFinal(u)
            for (j in result.indices) result[j] = (result[j].toInt() xor u[j].toInt()).toByte()
        }
        return result
    }

    fun encrypt(plainText: String, password: String): String {
        val salt = ByteArray(16).also { random.nextBytes(it) }
        val iv = ByteArray(12).also { random.nextBytes(it) }
        val key = pbkdf2(password, salt, ITERATIONS)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
        val encrypted = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
        return JSONObject()
            .put("v", 1)
            .put("kdf", "pbkdf2-hmac-sha256")
            .put("iter", ITERATIONS)
            .put("salt", Base64.encodeToString(salt, Base64.NO_WRAP))
            .put("iv", Base64.encodeToString(iv, Base64.NO_WRAP))
            .put("data", Base64.encodeToString(encrypted, Base64.NO_WRAP))
            .toString()
    }

    fun decrypt(packed: String, password: String): String {
        val json = try {
            JSONObject(packed)
        } catch (e: Exception) {
            throw WrongPasswordException()
        }
        try {
            val salt = Base64.decode(json.getString("salt"), Base64.NO_WRAP)
            val iv = Base64.decode(json.getString("iv"), Base64.NO_WRAP)
            val data = Base64.decode(json.getString("data"), Base64.NO_WRAP)
            val iterations = json.optInt("iter", ITERATIONS).coerceIn(10_000, 1_000_000)
            val key = pbkdf2(password, salt, iterations)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
            return String(cipher.doFinal(data), Charsets.UTF_8)
        } catch (e: Exception) {
            // GCM refuses to decrypt when the password is wrong, so a wrong password ends here.
            throw WrongPasswordException()
        }
    }
}

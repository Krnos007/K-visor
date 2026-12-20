package com.kronosempire.kvisor.trash

import android.content.Context
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

class TrashPinSecurity(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("kvisor_trash_security", Context.MODE_PRIVATE)

    fun hasPin(): Boolean = prefs.contains("pin_hash") && prefs.contains("pin_salt")

    fun setPin(pin: String) {
        require(pin.length in 6..12 && pin.all(Char::isDigit)) { "El PIN debe tener entre 6 y 12 dígitos" }
        val salt = ByteArray(16).also(SecureRandom()::nextBytes)
        val hash = derive(pin, salt)
        prefs.edit()
            .putString("pin_salt", salt.toHex())
            .putString("pin_hash", hash.toHex())
            .apply()
    }

    fun verifyPin(pin: String): Boolean {
        if (pin.length !in 6..12 || !pin.all(Char::isDigit)) return false
        val salt = prefs.getString("pin_salt", null)?.fromHex() ?: return false
        val expected = prefs.getString("pin_hash", null)?.fromHex() ?: return false
        return MessageDigest.isEqual(expected, derive(pin, salt))
    }

    private fun derive(pin: String, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(pin.toCharArray(), salt, 180_000, 256)
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    private fun ByteArray.toHex() = joinToString("") { "%02x".format(it) }
    private fun String.fromHex(): ByteArray = chunked(2).map { it.toInt(16).toByte() }.toByteArray()
}

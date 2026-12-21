package com.kronosempire.kvisor.vault

import android.content.Context
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/** PIN protection dedicated to the private vault; it never changes the trash PIN. */
internal class VaultPinSecurity(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("kvisor_vault_security", Context.MODE_PRIVATE)

    fun hasPin(): Boolean = prefs.contains("pin_hash") && prefs.contains("pin_salt")

    fun setPin(pin: String) {
        require(pin.length in 6..12 && pin.all(Char::isDigit))
        val salt = ByteArray(16).also(SecureRandom()::nextBytes)
        val hash = derive(pin, salt)
        prefs.edit()
            .putString("pin_salt", salt.toHex())
            .putString("pin_hash", hash.toHex())
            .remove("pin_failures")
            .remove("pin_lock_until")
            .apply()
    }

    fun verifyPin(pin: String): Boolean {
        if (lockoutRemainingMillis() > 0L || pin.length !in 6..12 || !pin.all(Char::isDigit)) return false
        val salt = prefs.getString("pin_salt", null)?.fromHex() ?: return false
        val expected = prefs.getString("pin_hash", null)?.fromHex() ?: return false
        val valid = MessageDigest.isEqual(expected, derive(pin, salt))
        if (valid) {
            prefs.edit().remove("pin_failures").remove("pin_lock_until").apply()
        } else {
            val failures = prefs.getInt("pin_failures", 0) + 1
            if (failures >= 5) prefs.edit().putInt("pin_failures", 0)
                .putLong("pin_lock_until", System.currentTimeMillis() + 60_000L).apply()
            else prefs.edit().putInt("pin_failures", failures).apply()
        }
        return valid
    }

    fun lockoutRemainingMillis(): Long =
        (prefs.getLong("pin_lock_until", 0L) - System.currentTimeMillis()).coerceAtLeast(0L)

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

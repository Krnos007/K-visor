package com.kronosempire.kvisor.ui

import android.content.Context
import android.net.Uri
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.security.KeyStore
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.CipherInputStream
import javax.crypto.CipherOutputStream
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Keeps the first, untouched bytes of an image in app-private encrypted storage.
 * AES-GCM keys are non-exportable and protected by Android Keystore.
 */
internal class OriginalImageBackupStore(context: Context) {
    private val appContext = context.applicationContext
    private val directory = File(appContext.filesDir, "image_originals").apply { mkdirs() }
    private val preferences = appContext.getSharedPreferences("kvisor_image_originals", Context.MODE_PRIVATE)

    fun hasBackup(uri: Uri): Boolean = backupFile(uri).isFile &&
        preferences.contains(uri.toString())

    @Synchronized
    fun createBackupIfAbsent(uri: Uri) {
        if (hasBackup(uri)) {
            // Upgrade backups created by older app versions without losing recoverability.
            migrateLegacyBackupIfNeeded(backupFile(uri))
            return
        }
        val source = appContext.contentResolver.openInputStream(uri)
            ?: error("No se pudo leer la imagen original para protegerla.")
        val destination = backupFile(uri)
        val temporary = File(destination.parentFile, "${destination.name}.tmp")
        try {
            source.use { input -> encryptToFile(input, temporary) }
            val originalDigest = appContext.contentResolver.openInputStream(uri)?.use(::sha256)
                ?: error("No se pudo verificar la imagen original después de cifrarla.")
            val encryptedDigest = openBackupInputStream(temporary).use(::sha256)
            check(MessageDigest.isEqual(originalDigest, encryptedDigest)) {
                "No se pudo verificar la copia cifrada de la imagen original."
            }
            if (destination.exists()) check(destination.delete()) {
                "No se pudo reemplazar una copia temporal anterior."
            }
            check(temporary.renameTo(destination)) { "No se pudo conservar la copia original cifrada." }
            check(preferences.edit().putString(uri.toString(), destination.name).commit()) {
                "No se pudo registrar la copia original de forma segura."
            }
        } catch (failure: Throwable) {
            temporary.delete()
            throw failure
        }
    }

    /**
     * Rewrites the protected original bytes but deliberately keeps the encrypted backup.
     * Used as a rollback if an edit fails partway through writing to MediaStore.
     */
    @Synchronized
    fun restoreBytesKeepingBackup(uri: Uri) {
        val backup = backupFile(uri)
        check(hasBackup(uri)) { "No existe una copia original para esta imagen." }
        migrateLegacyBackupIfNeeded(backup)
        // Authenticate the complete GCM payload before opening the destination;
        // a damaged backup must never truncate the user's current image.
        openBackupInputStream(backup).use(::sha256)
        val output = appContext.contentResolver.openOutputStream(uri, "wt")
            ?: error("Android no permitió recuperar la imagen original.")
        openBackupInputStream(backup).use { input ->
            output.use { target -> input.copyTo(target); target.flush() }
        }
    }

    @Synchronized
    fun restore(uri: Uri) {
        val backup = backupFile(uri)
        restoreBytesKeepingBackup(uri)

        // Do not retire the recovery record until the provider confirms that
        // the restored bytes match the protected original exactly.
        val restoredDigest = appContext.contentResolver.openInputStream(uri)?.use(::sha256)
            ?: error("No se pudo verificar la imagen restaurada. La copia original sigue protegida.")
        val backupDigest = openBackupInputStream(backup).use(::sha256)
        check(MessageDigest.isEqual(backupDigest, restoredDigest)) {
            "La verificación de la restauración falló. La copia original se conserva para volver a intentarlo."
        }

        check(preferences.edit().remove(uri.toString()).commit()) {
            "La imagen se restauró, pero no se pudo actualizar el registro. La copia original se conserva."
        }
        // A leftover encrypted file is harmless and can be cleaned later; losing the
        // only recovery copy before committing metadata would not be.
        backup.delete()
    }

    /**
     * Old releases stored plaintext .original files. Encrypt them in place through
     * a verified temporary file, preserving the old file until the new one is valid.
     */
    private fun migrateLegacyBackupIfNeeded(file: File) {
        if (!file.isFile) return
        val header = ByteArray(MAGIC.size)
        FileInputStream(file).use { input ->
            var offset = 0
            while (offset < header.size) {
                val count = input.read(header, offset, header.size - offset)
                if (count < 0) break
                offset += count
            }
        }
        if (header.contentEquals(MAGIC)) return

        val temporary = File(file.parentFile, "${file.name}.encrypted.tmp")
        val legacy = File(file.parentFile, "${file.name}.legacy.tmp")
        try {
            file.inputStream().use { encryptToFile(it, temporary) }
            val legacyDigest = file.inputStream().use(::sha256)
            val encryptedDigest = openBackupInputStream(temporary).use(::sha256)
            check(MessageDigest.isEqual(legacyDigest, encryptedDigest)) {
                "No se pudo verificar la migración cifrada de la copia original."
            }
            check(file.renameTo(legacy)) { "No se pudo preparar la migración de la copia original." }
            if (!temporary.renameTo(file)) {
                legacy.renameTo(file)
                error("No se pudo activar la copia original cifrada.")
            }
            legacy.delete()
        } catch (failure: Throwable) {
            temporary.delete()
            if (legacy.exists() && !file.exists()) legacy.renameTo(file)
            throw failure
        }
    }

    private fun encryptToFile(input: InputStream, target: File) {
        val cipher = newCipher(Cipher.ENCRYPT_MODE)
        val iv = cipher.iv
        check(iv.size == GCM_IV_BYTES) { "Android devolvió un IV no válido para la copia cifrada." }
        target.outputStream().use { raw ->
            raw.write(MAGIC)
            raw.write(iv)
            CipherOutputStream(raw, cipher).use { encrypted -> input.copyTo(encrypted) }
        }
    }

    private fun openBackupInputStream(file: File): InputStream {
        val input = FileInputStream(file)
        val header = ByteArray(MAGIC.size)
        var offset = 0
        while (offset < header.size) {
            val count = input.read(header, offset, header.size - offset)
            if (count < 0) {
                input.close()
                throw IllegalStateException("La copia original está incompleta.")
            }
            offset += count
        }
        if (!header.contentEquals(MAGIC)) {
            input.close()
            throw IllegalStateException("La copia original no está cifrada o tiene un formato desconocido.")
        }
        val iv = ByteArray(GCM_IV_BYTES)
        var ivOffset = 0
        while (ivOffset < iv.size) {
            val count = input.read(iv, ivOffset, iv.size - ivOffset)
            if (count < 0) {
                input.close()
                throw IllegalStateException("La copia cifrada está incompleta.")
            }
            ivOffset += count
        }
        return try {
            CipherInputStream(input, newCipher(Cipher.DECRYPT_MODE, iv))
        } catch (failure: Throwable) {
            input.close()
            throw failure
        }
    }

    private fun newCipher(mode: Int, iv: ByteArray? = null): Cipher {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(mode, getOrCreateKey(), iv?.let { GCMParameterSpec(128, it) })
        return cipher
    }

    private fun getOrCreateKey(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            ).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }

    private fun sha256(input: InputStream): ByteArray {
        input.use { stream ->
            val digest = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(16 * 1024)
            while (true) {
                val count = stream.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
            return digest.digest()
        }
    }

    private fun backupFile(uri: Uri): File {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(uri.toString().toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        return File(directory, "$digest.original")
    }

    companion object {
        private val MAGIC = byteArrayOf(0x4b, 0x56, 0x4f, 0x31) // KVO1
        private const val GCM_IV_BYTES = 12
        private const val KEY_ALIAS = "kvisor.image.originals.aes.v1"
    }
}

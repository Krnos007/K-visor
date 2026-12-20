package com.kronosempire.kvisor.ui

import android.content.Context
import android.net.Uri
import java.io.File
import java.security.MessageDigest

/**
 * Keeps the first, untouched bytes of an image in app-private storage.
 * The backup survives process death and device restarts.
 */
internal class OriginalImageBackupStore(context: Context) {
    private val appContext = context.applicationContext
    private val directory = File(appContext.filesDir, "image_originals").apply { mkdirs() }
    private val preferences = appContext.getSharedPreferences("kvisor_image_originals", Context.MODE_PRIVATE)

    fun hasBackup(uri: Uri): Boolean = backupFile(uri).isFile &&
        preferences.contains(uri.toString())

    @Synchronized
    fun createBackupIfAbsent(uri: Uri) {
        if (hasBackup(uri)) return
        val source = appContext.contentResolver.openInputStream(uri)
            ?: error("No se pudo leer la imagen original para protegerla.")
        val destination = backupFile(uri)
        val temporary = File(destination.parentFile, "${destination.name}.tmp")
        try {
            source.use { input -> temporary.outputStream().use { output -> input.copyTo(output) } }
            check(temporary.length() > 0L) { "La copia original está vacía." }
            if (destination.exists()) destination.delete()
            check(temporary.renameTo(destination)) { "No se pudo conservar la copia original." }
            check(preferences.edit().putString(uri.toString(), destination.name).commit()) {
                "No se pudo registrar la copia original de forma segura."
            }
        } catch (failure: Throwable) {
            temporary.delete()
            destination.delete()
            throw failure
        }
    }

    /**
     * Rewrites the protected original bytes but deliberately keeps the backup.
     * Used as a rollback if an edit fails partway through writing to MediaStore.
     */
    fun restoreBytesKeepingBackup(uri: Uri) {
        val backup = backupFile(uri)
        check(hasBackup(uri)) { "No existe una copia original para esta imagen." }
        val output = appContext.contentResolver.openOutputStream(uri, "wt")
            ?: error("Android no permitió recuperar la imagen original.")
        backup.inputStream().use { input -> output.use { input.copyTo(it); it.flush() } }
    }

    fun restore(uri: Uri) {
        val backup = backupFile(uri)
        restoreBytesKeepingBackup(uri)

        // Do not retire the recovery record until the provider confirms that
        // the restored bytes match the protected original exactly.
        val restoredDigest = appContext.contentResolver.openInputStream(uri)?.use(::sha256)
            ?: error("No se pudo verificar la imagen restaurada. La copia original sigue protegida.")
        val backupDigest = backup.inputStream().use(::sha256)
        check(MessageDigest.isEqual(backupDigest, restoredDigest)) {
            "La verificación de la restauración falló. La copia original se conserva para volver a intentarlo."
        }

        check(preferences.edit().remove(uri.toString()).commit()) {
            "La imagen se restauró, pero no se pudo actualizar el registro. La copia original se conserva."
        }
        // A leftover file is harmless and can be cleaned later; losing the
        // only recovery copy before committing metadata would not be.
        backup.delete()
    }

    private fun sha256(input: java.io.InputStream): ByteArray {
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
}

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
        restoreBytesKeepingBackup(uri)
        val backup = backupFile(uri)
        check(backup.delete()) { "La imagen se restauró, pero no se pudo limpiar la copia de seguridad." }
        check(preferences.edit().remove(uri.toString()).commit()) {
            "La imagen se restauró, pero no se pudo actualizar el registro de la copia."
        }
    }

    private fun backupFile(uri: Uri): File {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(uri.toString().toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        return File(directory, "$digest.original")
    }
}

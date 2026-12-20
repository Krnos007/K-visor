package com.kronosempire.kvisor.trash

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.CipherInputStream
import javax.crypto.CipherOutputStream
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * App-private encrypted recycle bin. Files are archived and verified before the
 * original MediaStore item is deleted. A failed delete leaves a recoverable
 * archive and is reported to the caller.
 */
data class TrashEntry(
    val id: String,
    val originalUri: String,
    val displayName: String,
    val mimeType: String,
    val relativePath: String,
    val dateTaken: Long,
    val deletedAt: Long,
    val expiresAt: Long,
    val encryptedFile: String,
    val sourceDeleted: Boolean
) {
    val remainingMillis: Long get() = (expiresAt - System.currentTimeMillis()).coerceAtLeast(0L)
}

data class TrashResult(val entry: TrashEntry, val originalDeleted: Boolean)

class TrashStore private constructor(context: Context) : SQLiteOpenHelper(
    context.applicationContext, "kvisor_trash.db", null, 1
) {
    private val app = context.applicationContext
    private val trashDir = File(app.filesDir, "private_trash").apply { mkdirs() }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE trash (
                id TEXT PRIMARY KEY,
                original_uri TEXT NOT NULL,
                display_name TEXT NOT NULL,
                mime_type TEXT NOT NULL,
                relative_path TEXT NOT NULL,
                date_taken INTEGER NOT NULL,
                deleted_at INTEGER NOT NULL,
                expires_at INTEGER NOT NULL,
                encrypted_file TEXT NOT NULL,
                source_deleted INTEGER NOT NULL DEFAULT 0
            )"""
        )
        db.execSQL("CREATE INDEX idx_trash_expiry ON trash(expires_at)")
        db.execSQL("CREATE INDEX idx_trash_uri ON trash(original_uri)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    fun archiveAndDelete(
        uri: Uri,
        displayName: String,
        mimeType: String,
        relativePath: String,
        dateTaken: Long,
        retentionDays: Int = DEFAULT_RETENTION_DAYS
    ): TrashResult {
        require(retentionDays in 1..365)
        val id = UUID.randomUUID().toString()
        val encryptedName = "$id.kvtr"
        val target = File(trashDir, encryptedName)
        val deletedAt = System.currentTimeMillis()
        val expiresAt = deletedAt + retentionDays * DAY_MILLIS
        var databaseCommitted = false
        try {
            val input = app.contentResolver.openInputStream(uri)
                ?: throw IllegalStateException("No se pudo leer la imagen original")
            input.use { source ->
                val cipher = newCipher(Cipher.ENCRYPT_MODE)
                val iv = cipher.iv
                target.outputStream().use { raw ->
                    raw.write(iv)
                    CipherOutputStream(raw, cipher).use { encrypted -> source.copyTo(encrypted) }
                }
            }
            // Verify the encrypted archive can be decrypted before touching the source.
            openDecrypted(target).use { input ->
                val buffer = ByteArray(8192)
                var total = 0L
                while (true) { val read = input.read(buffer); if (read < 0) break; total += read }
                if (total == 0L) throw IllegalStateException("La imagen está vacía o no se pudo verificar")
            }
            val values = ContentValues().apply {
                put("id", id)
                put("original_uri", uri.toString())
                put("display_name", displayName)
                put("mime_type", mimeType.ifBlank { "image/jpeg" })
                put("relative_path", relativePath)
                put("date_taken", dateTaken)
                put("deleted_at", deletedAt)
                put("expires_at", expiresAt)
                put("encrypted_file", encryptedName)
                put("source_deleted", 0)
            }
            writableDatabase.insertOrThrow("trash", null, values)
            databaseCommitted = true
            val deleted = runCatching { app.contentResolver.delete(uri, null, null) > 0 }.getOrDefault(false)
            if (deleted) {
                writableDatabase.update(
                    "trash", ContentValues().apply { put("source_deleted", 1) },
                    "id=?", arrayOf(id)
                )
            }
            return TrashResult(get(id) ?: error("No se pudo registrar la papelera"), deleted)
        } catch (error: Exception) {
            // Once the database row is committed, keep the encrypted archive even if
            // a later MediaStore operation fails: the original may already be gone.
            if (!databaseCommitted) target.delete()
            throw error
        }
    }

    fun list(now: Long = System.currentTimeMillis()): List<TrashEntry> {
        val result = mutableListOf<TrashEntry>()
        readableDatabase.query("trash", null, "expires_at>?", arrayOf(now.toString()), null, null, "expires_at ASC")
            .use { cursor ->
                while (cursor.moveToNext()) result += cursor.toEntry()
            }
        return result
    }

    fun markSourceDeleted(uri: Uri) {
        writableDatabase.update("trash", ContentValues().apply { put("source_deleted", 1) }, "original_uri=?", arrayOf(uri.toString()))
    }

    fun containsOriginal(uri: Uri): Boolean =
        readableDatabase.query("trash", arrayOf("id"), "original_uri=?", arrayOf(uri.toString()), null, null, null, "1")
            .use { it.moveToFirst() }

    fun restore(id: String): Uri {
        val entry = get(id) ?: throw IllegalArgumentException("La imagen ya no está en la papelera")
        if (entry.expiresAt <= System.currentTimeMillis()) throw IllegalStateException("El plazo de restauración ha vencido")
        if (!entry.sourceDeleted) {
            val original = Uri.parse(entry.originalUri)
            val stillExists = runCatching {
                app.contentResolver.query(original, arrayOf(MediaStore.Images.Media._ID), null, null, null)
                    ?.use { it.moveToFirst() } == true
            }.getOrDefault(false)
            if (stillExists) {
                removeEntry(entry)
                return original
            }
        }
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, entry.displayName)
            put(MediaStore.Images.Media.MIME_TYPE, entry.mimeType)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && entry.relativePath.isNotBlank()) {
                put(MediaStore.Images.Media.RELATIVE_PATH, entry.relativePath)
            }
            if (entry.dateTaken > 0L) put(MediaStore.Images.Media.DATE_TAKEN, entry.dateTaken)
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val destination = app.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: throw IllegalStateException("Android no permitió crear la imagen restaurada")
        try {
            app.contentResolver.openOutputStream(destination, "w")?.use { output ->
                openDecrypted(File(trashDir, entry.encryptedFile)).use { input -> input.copyTo(output) }
            } ?: throw IllegalStateException("No se pudo escribir la imagen restaurada")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                app.contentResolver.update(destination, ContentValues().apply {
                    put(MediaStore.Images.Media.IS_PENDING, 0)
                }, null, null)
            }
            removeEntry(entry)
            return destination
        } catch (error: Exception) {
            app.contentResolver.delete(destination, null, null)
            throw error
        }
    }

    fun deletePermanently(id: String): Boolean {
        val entry = get(id) ?: return false
        removeEntry(entry)
        return true
    }

    fun purgeExpired(now: Long = System.currentTimeMillis()): Int {
        val expired = readableDatabase.query("trash", null, "expires_at<=?", arrayOf(now.toString()), null, null, null)
        val entries = mutableListOf<TrashEntry>()
        expired.use { cursor -> while (cursor.moveToNext()) entries += cursor.toEntry() }
        entries.forEach(::removeEntry)
        return entries.size
    }

    private fun get(id: String): TrashEntry? =
        readableDatabase.query("trash", null, "id=?", arrayOf(id), null, null, null)
            .use { if (it.moveToFirst()) it.toEntry() else null }

    private fun removeEntry(entry: TrashEntry) {
        val encrypted = File(trashDir, entry.encryptedFile)
        if (encrypted.exists() && !encrypted.delete()) return
        writableDatabase.delete("trash", "id=?", arrayOf(entry.id))
    }

    private fun openDecrypted(file: File): java.io.InputStream {
        val input = file.inputStream()
        val iv = ByteArray(12)
        if (input.read(iv) != iv.size) {
            input.close()
            throw IllegalStateException("Archivo de papelera dañado")
        }
        return CipherInputStream(input, newCipher(Cipher.DECRYPT_MODE, iv))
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

    private fun android.database.Cursor.toEntry() = TrashEntry(
        id = getString(getColumnIndexOrThrow("id")),
        originalUri = getString(getColumnIndexOrThrow("original_uri")),
        displayName = getString(getColumnIndexOrThrow("display_name")),
        mimeType = getString(getColumnIndexOrThrow("mime_type")),
        relativePath = getString(getColumnIndexOrThrow("relative_path")),
        dateTaken = getLong(getColumnIndexOrThrow("date_taken")),
        deletedAt = getLong(getColumnIndexOrThrow("deleted_at")),
        expiresAt = getLong(getColumnIndexOrThrow("expires_at")),
        encryptedFile = getString(getColumnIndexOrThrow("encrypted_file")),
        sourceDeleted = getInt(getColumnIndexOrThrow("source_deleted")) == 1
    )

    companion object {
        const val DEFAULT_RETENTION_DAYS = 30
        private const val DAY_MILLIS = 86_400_000L
        private const val KEY_ALIAS = "kvisor.trash.aes.v1"
        @Volatile private var instance: TrashStore? = null
        fun get(context: Context): TrashStore =
            instance ?: synchronized(this) {
                instance ?: TrashStore(context).also { instance = it }
            }
    }
}

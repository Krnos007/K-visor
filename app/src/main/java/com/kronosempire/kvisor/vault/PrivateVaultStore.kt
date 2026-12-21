package com.kronosempire.kvisor.vault

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.net.Uri
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import java.io.FileInputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.security.KeyStore
import java.security.MessageDigest
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.CipherInputStream
import javax.crypto.CipherOutputStream
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import org.json.JSONObject

/**
 * Encrypted, app-private image storage for the future private vault UI.
 * Neither source URIs nor readable filenames are stored in the database.
 */
internal class PrivateVaultStore(context: Context) {
    private val app = context.applicationContext
    private val directory = File(app.filesDir, "private_vault").apply { mkdirs() }
    private val database = VaultDatabase(app)

    init {
        recoverInterruptedOperations()
    }

    data class Item(
        val id: String,
        val displayName: String,
        val mimeType: String,
        val addedAt: Long,
        val byteCount: Long
    )

    /** Imports a copy. The source is never modified or deleted. */
    @Synchronized
    fun importImage(source: Uri, displayName: String, mimeType: String): Item {
        val id = UUID.randomUUID().toString()
        val encryptedFile = encryptedFile(id)
        val temporary = File(directory, "$id.tmp")
        val input = app.contentResolver.openInputStream(source)
            ?: throw IllegalStateException("No se pudo leer la imagen para importarla al baúl.")
        try {
            input.use { encryptStream(it, temporary) }
            val verifiedBytes = openDecryptedFile(temporary).use(::sha256)
            check(verifiedBytes > 0L) { "La imagen está vacía o no se pudo verificar." }

            val safeName = displayName.substringAfterLast('/').take(180).ifBlank { "Imagen" }
            val safeMime = mimeType.substringBefore(';').trim().lowercase().take(100)
                .ifBlank { "application/octet-stream" }
            val item = Item(id, safeName, safeMime, System.currentTimeMillis(), verifiedBytes)
            val encryptedMetadata = encryptMetadata(item)
            check(temporary.renameTo(encryptedFile)) {
                "No se pudo guardar la imagen cifrada en el baúl."
            }
            try {
                val values = ContentValues().apply {
                    put("id", id)
                    put("payload", encryptedMetadata)
                }
                database.writableDatabase.insertOrThrow("vault_items", null, values)
            } catch (failure: Throwable) {
                encryptedFile.delete()
                throw failure
            }
            return item
        } catch (failure: Throwable) {
            temporary.delete()
            throw failure
        }
    }

    @Synchronized
    fun list(): List<Item> {
        val items = mutableListOf<Item>()
        database.readableDatabase.query(
            "vault_items", arrayOf("id", "payload"), null, null, null, null, null
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val id = cursor.getString(0)
                val payload = cursor.getBlob(1)
                val item = runCatching { decryptMetadata(payload) }.getOrNull()
                    ?: continue
                if (item.id == id && encryptedFile(id).isFile) items += item
            }
        }
        return items.sortedByDescending { it.addedAt }
    }

    /** Caller must close the stream. Plain image bytes exist only while being read. */
    @Synchronized
    fun openImage(id: String): InputStream {
        requireKnownId(id)
        val file = encryptedFile(id)
        check(file.isFile) { "La imagen cifrada no está disponible." }
        // Bitmap decoders may stop before EOF. Drain on close so GCM verifies
        // the authentication tag even when a consumer reads only image headers.
        return authenticatedStream(openDecryptedFile(file))
    }

    private fun authenticatedStream(source: InputStream): InputStream =
        object : FilterInputStream(source) {
            override fun close() {
                var failure: IOException? = null
                try {
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        val count = read(buffer)
                        if (count < 0) break
                        if (count == 0 && read() < 0) break
                    }
                } catch (readFailure: IOException) {
                    failure = readFailure
                }
                try {
                    super.close()
                } catch (closeFailure: IOException) {
                    if (failure == null) failure = closeFailure else failure.addSuppressed(closeFailure)
                }
                failure?.let { throw it }
            }
        }

    @Synchronized
    fun delete(id: String): Boolean {
        requireKnownId(id)
        val file = encryptedFile(id)
        val tombstone = File(directory, "$id.delete.tmp")
        if (tombstone.exists() && !tombstone.delete()) return false

        // Hide the encrypted payload reversibly before removing its database row.
        // If the database transaction fails, put the payload back so the item
        // remains usable instead of leaving a broken entry in the vault.
        val moved = file.exists()
        if (moved && !file.renameTo(tombstone)) return false
        try {
            val db = database.writableDatabase
            db.beginTransaction()
            try {
                val deleted = db.delete("vault_items", "id=?", arrayOf(id))
                check(deleted == 1) { "No se pudo eliminar el registro del baúl." }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        } catch (failure: Throwable) {
            if (moved && tombstone.exists() && !tombstone.renameTo(file)) {
                failure.addSuppressed(IllegalStateException("No se pudo devolver el archivo cifrado a su ubicación original."))
            }
            throw failure
        }

        // A failed cleanup leaves only an encrypted orphan, never a visible item
        // whose image has disappeared. It can be safely cleaned on a later pass.
        if (moved) tombstone.delete()
        return true
    }

    /**
     * Repairs interrupted imports/deletions after process death. Database rows
     * decide whether a delete tombstone is restored or discarded; encrypted
     * payloads without a row are unreachable and can be safely removed.
     */
    @Synchronized
    private fun recoverInterruptedOperations() {
        val db = database.writableDatabase
        val knownIds = mutableSetOf<String>()
        db.query("vault_items", arrayOf("id"), null, null, null, null, null).use { cursor ->
            while (cursor.moveToNext()) knownIds += cursor.getString(0)
        }

        directory.listFiles().orEmpty().forEach { file ->
            val name = file.name
            when {
                name.endsWith(".delete.tmp") -> {
                    val id = name.removeSuffix(".delete.tmp")
                    if (id.matches(Regex("[0-9a-fA-F-]{36}"))) {
                        val target = encryptedFile(id)
                        if (id in knownIds) {
                            if (!target.exists()) {
                                // The DB row survived the interrupted delete: restore its payload.
                                file.renameTo(target)
                            } else {
                                // A previous recovery already restored the payload; remove stale tombstone.
                                file.delete()
                            }
                        } else {
                            // The DB row was committed as deleted; discard the encrypted tombstone.
                            file.delete()
                        }
                    }
                }
                name.endsWith(".tmp") -> file.delete()
                name.endsWith(".kvv") -> {
                    val id = name.removeSuffix(".kvv")
                    if (id !in knownIds) file.delete()
                }
            }
        }
    }

    private fun requireKnownId(id: String) {
        require(id.matches(Regex("[0-9a-fA-F-]{36}"))) { "Identificador del baúl no válido." }
        val exists = database.readableDatabase.query(
            "vault_items", arrayOf("id"), "id=?", arrayOf(id), null, null, null, "1"
        ).use { it.moveToFirst() }
        check(exists) { "La imagen no existe en el baúl." }
    }

    private fun encryptStream(input: InputStream, target: File) {
        val cipher = newCipher(Cipher.ENCRYPT_MODE)
        val iv = cipher.iv
        check(iv.size == IV_LENGTH) { "Android devolvió un IV no válido." }
        target.outputStream().use { raw ->
            raw.write(MAGIC)
            raw.write(iv)
            CipherOutputStream(raw, cipher).use { encrypted -> input.copyTo(encrypted) }
        }
    }

    private fun openDecryptedFile(file: File): InputStream {
        val raw = FileInputStream(file)
        val magic = ByteArray(MAGIC.size)
        readFully(raw, magic)
        check(magic.contentEquals(MAGIC)) {
            raw.close()
            "El archivo del baúl tiene un formato no válido."
        }
        val iv = ByteArray(IV_LENGTH)
        readFully(raw, iv)
        return try {
            CipherInputStream(raw, newCipher(Cipher.DECRYPT_MODE, iv))
        } catch (failure: Throwable) {
            raw.close()
            throw failure
        }
    }

    private fun readFully(input: InputStream, target: ByteArray) {
        var offset = 0
        while (offset < target.size) {
            val count = input.read(target, offset, target.size - offset)
            if (count < 0) {
                input.close()
                throw IllegalStateException("El archivo cifrado está incompleto.")
            }
            offset += count
        }
    }

    private fun encryptMetadata(item: Item): ByteArray {
        val json = JSONObject().apply {
            put("id", item.id)
            put("name", item.displayName)
            put("mime", item.mimeType)
            put("added", item.addedAt)
            put("bytes", item.byteCount)
        }.toString().toByteArray(Charsets.UTF_8)
        val cipher = newCipher(Cipher.ENCRYPT_MODE)
        return cipher.iv + cipher.doFinal(json)
    }

    private fun decryptMetadata(payload: ByteArray): Item {
        require(payload.size > IV_LENGTH)
        val iv = payload.copyOfRange(0, IV_LENGTH)
        val encrypted = payload.copyOfRange(IV_LENGTH, payload.size)
        val cipher = newCipher(Cipher.DECRYPT_MODE, iv)
        val json = JSONObject(cipher.doFinal(encrypted).toString(Charsets.UTF_8))
        return Item(
            id = json.getString("id"),
            displayName = json.getString("name"),
            mimeType = json.getString("mime"),
            addedAt = json.getLong("added"),
            byteCount = json.getLong("bytes")
        )
    }

    private fun newCipher(mode: Int, iv: ByteArray? = null): Cipher {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(mode, getOrCreateKey(), iv?.let { GCMParameterSpec(128, it) })
        return cipher
    }

    private fun getOrCreateKey(): SecretKey = synchronized(KEY_LOCK) {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return@synchronized it }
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
        generator.generateKey()
    }

    private fun sha256(input: InputStream): Long {
        input.use { stream ->
            val digest = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(16 * 1024)
            var total = 0L
            while (true) {
                val count = stream.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
                total += count
            }
            // Force evaluation so CipherInputStream verifies the GCM authentication tag.
            digest.digest()
            return total
        }
    }

    private fun encryptedFile(id: String) = File(directory, "$id.kvv")

    private class VaultDatabase(context: Context) : SQLiteOpenHelper(
        context, "kvisor_private_vault.db", null, 1
    ) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE vault_items (" +
                    "id TEXT PRIMARY KEY NOT NULL, " +
                    "payload BLOB NOT NULL)"
            )
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
    }

    companion object {
        private val MAGIC = byteArrayOf(0x4b, 0x56, 0x56, 0x31) // KVV1
        private const val IV_LENGTH = 12
        private const val KEY_ALIAS = "kvisor.private.vault.aes.v1"
        private val KEY_LOCK = Any()
    }
}

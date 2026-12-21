package com.kronosempire.kvisor.vault

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.graphics.BitmapFactory
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.util.concurrent.atomic.AtomicBoolean
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import java.security.KeyStore
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

/**
 * OCR for private-vault images. Source bytes are read through the vault's
 * authenticated decrypting stream; recognized text is stored only as an
 * AES-GCM encrypted payload in an app-private SQLite database.
 */
internal class VaultOcrEngine(
    context: Context,
    private val vault: PrivateVaultStore
) {
    private val app = context.applicationContext
    private val db = OcrDatabase(app)

    suspend fun recognize(itemId: String): String? = withContext(Dispatchers.IO) {
        getCached(itemId)?.let { return@withContext it }

        val bitmap = vault.openImage(itemId).use { input ->
            BitmapFactory.decodeStream(input)
                ?: throw IllegalStateException("No se pudo decodificar la imagen privada.")
        }
        try {
            val image = InputImage.fromBitmap(bitmap, 0)
            val text = recognizeWithMlKit(image)
            if (!text.isNullOrBlank()) putCached(itemId, text)
            text
        } finally {
            bitmap.recycle()
        }
    }

    private suspend fun recognizeWithMlKit(image: InputImage): String? =
        suspendCancellableCoroutine { continuation ->
            val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            val closed = AtomicBoolean(false)
            val completed = AtomicBoolean(false)
            fun close() {
                if (closed.compareAndSet(false, true)) recognizer.close()
            }
            continuation.invokeOnCancellation {
                completed.set(true)
                close()
            }
            try {
                recognizer.process(image)
                    .addOnSuccessListener { result ->
                        if (completed.compareAndSet(false, true)) {
                            continuation.resume(result.text.takeIf(String::isNotBlank))
                        }
                        close()
                    }
                    .addOnFailureListener { failure ->
                        if (completed.compareAndSet(false, true)) {
                            continuation.resumeWith(Result.failure(failure))
                        }
                        close()
                    }
            } catch (failure: Exception) {
                if (completed.compareAndSet(false, true)) {
                    continuation.resumeWith(Result.failure(failure))
                }
                close()
            }
        }

    @Synchronized
    private fun getCached(id: String): String? {
        val payload = db.readableDatabase.query(
            "vault_ocr", arrayOf("payload"), "item_id=?", arrayOf(id),
            null, null, null, "1"
        ).use { cursor -> if (cursor.moveToFirst()) cursor.getBlob(0) else null }
            ?: return null
        return runCatching { decrypt(payload, id) }.getOrNull()
    }

    /** Searches only previously recognized, encrypted OCR entries. */
    suspend fun search(query: String, itemIds: List<String>): Set<String> = withContext(Dispatchers.IO) {
        val needle = query.trim()
        if (needle.isEmpty()) return@withContext emptySet()
        val coroutineContext = currentCoroutineContext()
        buildSet {
            itemIds.forEach { id ->
                coroutineContext.ensureActive()
                if (getCached(id)?.contains(needle, ignoreCase = true) == true) add(id)
            }
        }
    }

    @Synchronized
    fun delete(itemId: String) {
        db.writableDatabase.delete("vault_ocr", "item_id=?", arrayOf(itemId))
    }

    @Synchronized
    private fun putCached(id: String, text: String) {
        val values = android.content.ContentValues().apply {
            put("item_id", id)
            put("payload", encrypt(text, id))
        }
        db.writableDatabase.insertWithOnConflict(
            "vault_ocr", null, values, SQLiteDatabase.CONFLICT_REPLACE
        )
    }

    private fun encrypt(text: String, id: String): ByteArray {
        val cipher = cipher(Cipher.ENCRYPT_MODE)
        cipher.updateAAD(id.toByteArray(Charsets.UTF_8))
        return cipher.iv + cipher.doFinal(text.toByteArray(Charsets.UTF_8))
    }

    private fun decrypt(payload: ByteArray, id: String): String {
        require(payload.size > IV_SIZE)
        val iv = payload.copyOfRange(0, IV_SIZE)
        val encrypted = payload.copyOfRange(IV_SIZE, payload.size)
        val cipher = cipher(Cipher.DECRYPT_MODE, iv)
        cipher.updateAAD(id.toByteArray(Charsets.UTF_8))
        return cipher.doFinal(encrypted).toString(Charsets.UTF_8)
    }

    private fun cipher(mode: Int, iv: ByteArray? = null): Cipher =
        Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(mode, key(), iv?.let { GCMParameterSpec(128, it) })
        }

    private fun key(): SecretKey = synchronized(KEY_LOCK) {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return@synchronized it }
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

    private class OcrDatabase(context: Context) :
        SQLiteOpenHelper(context, "kvisor_private_vault_ocr.db", null, 1) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE vault_ocr (" +
                    "item_id TEXT PRIMARY KEY NOT NULL, " +
                    "payload BLOB NOT NULL)"
            )
        }
        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
    }

    companion object {
        private const val IV_SIZE = 12
        private const val KEY_ALIAS = "kvisor.private.vault.ocr.aes.v1"
        private val KEY_LOCK = Any()
    }
}

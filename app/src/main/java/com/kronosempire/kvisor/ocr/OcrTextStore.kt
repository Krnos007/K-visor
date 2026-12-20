package com.kronosempire.kvisor.ocr

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Local OCR index. Text payloads are encrypted with an Android Keystore AES-GCM key;
 * only URI and modification metadata remain queryable in SQLite.
 */
class OcrTextStore(context: Context) {
    private val helper = StoreDb(context.applicationContext)

    fun get(uri: String, modified: Long): String? {
        val db = helper.readableDatabase
        db.query(
            "ocr_text",
            arrayOf("payload"),
            "uri = ? AND modified = ?",
            arrayOf(uri, modified.toString()),
            null,
            null,
            null
        ).use { cursor ->
            if (!cursor.moveToFirst()) return null
            val payload = cursor.getBlob(0) ?: return null
            return runCatching { decrypt(payload) }.getOrNull()
        }
    }

    fun put(uri: String, modified: Long, text: String) {
        val values = ContentValues().apply {
            put("uri", uri)
            put("modified", modified)
            put("payload", encrypt(text))
        }
        helper.writableDatabase.insertWithOnConflict(
            "ocr_text",
            null,
            values,
            SQLiteDatabase.CONFLICT_REPLACE
        )
    }

    fun searchUris(query: String): Set<String> {
        val term = query.trim()
        if (term.isEmpty()) return emptySet()
        val matches = linkedSetOf<String>()
        helper.readableDatabase.query(
            "ocr_text",
            arrayOf("uri", "payload"),
            null,
            null,
            null,
            null,
            null,
            "10000"
        ).use { cursor ->
            val uriColumn = cursor.getColumnIndexOrThrow("uri")
            val payloadColumn = cursor.getColumnIndexOrThrow("payload")
            while (cursor.moveToNext()) {
                val uri = cursor.getString(uriColumn)
                val text = runCatching { decrypt(cursor.getBlob(payloadColumn)) }.getOrNull()
                if (text != null && text.contains(term, ignoreCase = true)) matches += uri
            }
        }
        return matches
    }

    private fun encrypt(value: String): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val encrypted = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        return cipher.iv + encrypted
    }

    private fun decrypt(payload: ByteArray): String {
        require(payload.size > IV_LENGTH)
        val iv = payload.copyOfRange(0, IV_LENGTH)
        val encrypted = payload.copyOfRange(IV_LENGTH, payload.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
        return cipher.doFinal(encrypted).toString(Charsets.UTF_8)
    }

    private fun getOrCreateKey(): SecretKey = synchronized(KEY_LOCK) {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return@synchronized it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        generator.generateKey()
    }

    private class StoreDb(context: Context) : SQLiteOpenHelper(
        context,
        "kvisor_ocr_index.db",
        null,
        1
    ) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE ocr_text (" +
                    "uri TEXT PRIMARY KEY NOT NULL, " +
                    "modified INTEGER NOT NULL, " +
                    "payload BLOB NOT NULL)"
            )
            db.execSQL("CREATE INDEX idx_ocr_modified ON ocr_text(modified)")
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            // No released schema exists yet; future versions must migrate without dropping user data.
        }
    }

    companion object {
        private const val KEY_ALIAS = "kvisor.ocr.index.aes.v1"
        private const val IV_LENGTH = 12
        private val KEY_LOCK = Any()
    }
}

package com.kronosempire.kvisor.ocr

import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.util.LinkedHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

/**
 * OCR engine for gallery images. The bounded memory cache is backed by an
 * encrypted local index so recognized text remains searchable between launches.
 */
class TextRecognitionEngine {
    private val cache = object : LinkedHashMap<String, String>(128, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean =
            size > 128
    }

    private val storeLock = Any()
    @Volatile private var textStore: OcrTextStore? = null

    private fun store(context: Context): OcrTextStore =
        textStore ?: synchronized(storeLock) {
            textStore ?: OcrTextStore(context.applicationContext).also { textStore = it }
        }

    suspend fun recognize(context: Context, uri: Uri): String? {
        val appContext = context.applicationContext
        val modified = withContext(Dispatchers.IO) { readModifiedTime(appContext, uri) }
        val cacheKey = "$uri#$modified"
        synchronized(cache) { cache[cacheKey] }?.let { return it }

        val persisted = withContext(Dispatchers.IO) {
            runCatching { store(appContext).get(uri.toString(), modified) }.getOrNull()
        }
        if (!persisted.isNullOrBlank()) {
            synchronized(cache) { cache[cacheKey] = persisted }
            return persisted
        }

        val input = withContext(Dispatchers.IO) {
            InputImage.fromFilePath(appContext, uri)
        }
        val recognized = suspendCancellableCoroutine<String?> { continuation ->
            val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            val closed = AtomicBoolean(false)
            val completed = AtomicBoolean(false)

            fun closeRecognizer() {
                if (closed.compareAndSet(false, true)) recognizer.close()
            }

            continuation.invokeOnCancellation {
                completed.set(true)
                closeRecognizer()
            }

            try {
                recognizer.process(input)
                    .addOnSuccessListener { result ->
                        if (completed.compareAndSet(false, true)) {
                            continuation.resume(result.text.takeIf { it.isNotBlank() })
                        }
                        closeRecognizer()
                    }
                    .addOnFailureListener { error ->
                        if (completed.compareAndSet(false, true)) {
                            continuation.resumeWith(Result.failure(error))
                        }
                        closeRecognizer()
                    }
            } catch (error: Exception) {
                if (completed.compareAndSet(false, true)) {
                    continuation.resumeWith(Result.failure(error))
                }
                closeRecognizer()
            }
        }

        if (!recognized.isNullOrBlank()) {
            synchronized(cache) { cache[cacheKey] = recognized }
            withContext(Dispatchers.IO) {
                runCatching { store(appContext).put(uri.toString(), modified, recognized) }
            }
        }
        return recognized
    }

    private fun readModifiedTime(context: Context, uri: Uri): Long = runCatching {
        context.contentResolver.query(
            uri,
            arrayOf(MediaStore.MediaColumns.DATE_MODIFIED),
            null,
            null,
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getLong(0) else 0L
        } ?: 0L
    }.getOrDefault(0L)
}

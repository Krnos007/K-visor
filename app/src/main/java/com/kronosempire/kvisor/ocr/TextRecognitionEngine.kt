package com.kronosempire.kvisor.ocr

import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.util.LinkedHashMap
import kotlin.coroutines.resumeWithException

/**
 * One-shot OCR engine. Each request owns and closes its recognizer,
 * so cancelling a viewer request cannot leak the ML Kit client.
 */
class TextRecognitionEngine {
    private val cache = object : LinkedHashMap<String, String>(128, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean =
            size > 128
    }


    @OptIn(ExperimentalCoroutinesApi::class)
    suspend fun recognize(context: Context, uri: Uri): String? {
        val cacheKey = withContext(Dispatchers.IO) { buildCacheKey(context, uri) }
        synchronized(cache) { cache[cacheKey] }?.let { return it }

        val input = withContext(Dispatchers.IO) {
            InputImage.fromFilePath(context, uri)
        }
        return suspendCancellableCoroutine { continuation ->
            val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            val closed = AtomicBoolean(false)

            fun closeRecognizer() {
                if (closed.compareAndSet(false, true)) recognizer.close()
            }

            continuation.invokeOnCancellation { closeRecognizer() }

            try {
                recognizer.process(input)
                    .addOnSuccessListener { result ->
                        val recognized = result.text.takeIf { it.isNotBlank() }
                        if (recognized != null) synchronized(cache) { cache[cacheKey] = recognized }
                        val token = continuation.tryResume(recognized)
                        if (token != null) continuation.completeResume(token)
                        closeRecognizer()
                    }
                    .addOnFailureListener { error ->
                        val token = continuation.tryResumeWithException(error)
                        if (token != null) continuation.completeResume(token)
                        closeRecognizer()
                    }
            } catch (error: Exception) {
                val token = continuation.tryResumeWithException(error)
                if (token != null) continuation.completeResume(token)
                closeRecognizer()
            }
        }
    }

    private fun buildCacheKey(context: Context, uri: Uri): String {
        val modified = runCatching {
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
        return "$uri#$modified"
    }
}

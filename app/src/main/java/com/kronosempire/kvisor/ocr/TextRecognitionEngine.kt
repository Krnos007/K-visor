package com.kronosempire.kvisor.ocr

import android.content.Context
import android.net.Uri
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resumeWithException

/**
 * One-shot OCR engine. Each request owns and closes its recognizer,
 * so cancelling a viewer request cannot leak the ML Kit client.
 */
class TextRecognitionEngine {

    @OptIn(ExperimentalCoroutinesApi::class)
    suspend fun recognize(context: Context, uri: Uri): String? {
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
                        val token = continuation.tryResume(result.text.takeIf { it.isNotBlank() })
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
}

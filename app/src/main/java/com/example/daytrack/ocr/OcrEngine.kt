package com.example.daytrack.ocr

import android.graphics.Bitmap
import android.os.SystemClock
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine

/** What recognition found in one photo. [millis] is the time the recognizer needed. */
data class OcrResult(val text: String, val lines: List<String>, val millis: Long) {
    val lineCount: Int get() = lines.size
}

/**
 * Reads the text in a photo with ML Kit Text Recognition v2 and its bundled Latin model.
 * The model is inside the APK, so this works offline (no download, no INTERNET permission).
 * Photos are never sent anywhere and the recognized text is never logged.
 */
class OcrEngine {
    private val recognizer: TextRecognizer by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }

    /** Recognizes the text in [bitmap], which must already be upright (photos saved by PhotoStore are). */
    suspend fun recognize(bitmap: Bitmap): OcrResult = suspendCancellableCoroutine { cont ->
        val started = SystemClock.elapsedRealtime()
        recognizer.process(InputImage.fromBitmap(bitmap, 0))
            .addOnSuccessListener { result ->
                val lines = result.textBlocks.flatMap { block -> block.lines.map { it.text } }
                cont.resume(OcrResult(result.text, lines, SystemClock.elapsedRealtime() - started))
            }
            .addOnFailureListener { cont.resumeWithException(it) }
    }

    /** Frees the recognizer. */
    fun close() {
        recognizer.close()
    }
}

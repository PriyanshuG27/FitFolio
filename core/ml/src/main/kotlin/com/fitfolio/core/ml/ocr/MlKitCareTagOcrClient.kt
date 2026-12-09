package com.fitfolio.core.ml.ocr

import android.graphics.Bitmap
import com.fitfolio.core.model.CareTagInfo
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Offline on-device care-label & hang-tag OCR backed by `com.google.mlkit:text-recognition:16.0.1`
 * (bundled Latin recognizer, zero network calls) running off the main thread.
 */
@Singleton
class MlKitCareTagOcrClient @Inject constructor() : CareTagOcrClient {

    override suspend fun recognizeAndParse(bitmap: Bitmap): CareTagInfo =
        withContext(Dispatchers.Default) {
            if (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) {
                return@withContext CareTagInfo()
            }
            val recognizer = try {
                TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                return@withContext CareTagInfo()
            }
            try {
                val inputImage = InputImage.fromBitmap(bitmap, 0)
                val visionText = recognizer.process(inputImage).await()
                val raw = visionText.text.orEmpty()
                CareTagParser.parse(raw)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                CareTagInfo()
            } finally {
                runCatching { recognizer.close() }
            }
        }
}

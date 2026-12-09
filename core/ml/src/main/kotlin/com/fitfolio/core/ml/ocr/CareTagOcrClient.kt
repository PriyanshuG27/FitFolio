package com.fitfolio.core.ml.ocr

import android.graphics.Bitmap
import com.fitfolio.core.model.CareTagInfo

/**
 * 100% offline inner care-label / hang-tag OCR client contract exposed to feature modules.
 */
interface CareTagOcrClient {
    suspend fun recognizeAndParse(bitmap: Bitmap): CareTagInfo
}

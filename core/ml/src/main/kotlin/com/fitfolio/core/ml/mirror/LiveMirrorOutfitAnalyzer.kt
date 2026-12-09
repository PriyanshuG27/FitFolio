package com.fitfolio.core.ml.mirror

import android.graphics.Bitmap
import com.fitfolio.core.model.Garment
import com.fitfolio.core.model.GarmentEmbedding
import com.fitfolio.core.model.LiveMirrorCheckResult
import com.fitfolio.core.model.ScoringContext

/**
 * End-to-end offline Live Mirror Outfit Check contract exposed to `feature:mirror` (or UI).
 */
interface LiveMirrorOutfitAnalyzer {
    suspend fun analyzeMirrorPhoto(
        bitmap: Bitmap,
        closetGarments: List<Garment>,
        closetEmbeddings: List<GarmentEmbedding>,
        scoringContext: ScoringContext,
    ): LiveMirrorCheckResult
}

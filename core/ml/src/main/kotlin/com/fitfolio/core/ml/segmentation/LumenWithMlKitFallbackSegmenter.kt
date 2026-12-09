package com.fitfolio.core.ml.segmentation

import android.graphics.Bitmap
import com.fitfolio.core.ml.models.ModelKind
import com.fitfolio.core.ml.models.ModelManager
import kotlinx.coroutines.CancellationException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Progressive foreground segmenter that uses verified on-device `Lumen Cutout` via LiteRT 2.4
 * whenever enabled (auto-activated by [ModelManager] once verified on disk unless explicitly
 * disabled by the user), automatically falling back to ML Kit Subject Segmentation whenever Lumen
 * is disabled, not downloaded, fails SHA-256 verification, or fails inference.
 */
@Singleton
class LumenWithMlKitFallbackSegmenter internal constructor(
    private val modelManager: ModelManager,
    private val lumenBackend: LumenCutoutBackend,
    private val mlKitFallback: ForegroundSegmenter,
) : ForegroundSegmenter {

    @Inject
    constructor(
        modelManager: ModelManager,
        lumenBackend: LumenCutoutBackend,
        mlKitFallback: MlKitForegroundSegmenter,
    ) : this(
        modelManager = modelManager,
        lumenBackend = lumenBackend,
        mlKitFallback = mlKitFallback as ForegroundSegmenter,
    )

    override suspend fun segmentForeground(sourceBitmap: Bitmap): Bitmap? {
        if (modelManager.isLumenCutoutEnabled() && !modelManager.isLumenCutoutDisabledByUser()) {
            val verifiedFile = modelManager.resolveVerifiedModelFile(
                kind = ModelKind.LUMEN_CUTOUT,
                verifyChecksum = true,
            )
            if (verifiedFile != null) {
                val lumenBitmap = try {
                    lumenBackend.segmentMask(verifiedFile, sourceBitmap)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Throwable) {
                    null
                }
                if (lumenBitmap != null && lumenBitmap.width > 0 && lumenBitmap.height > 0) {
                    return lumenBitmap
                }
                lumenBitmap?.recycle()
            }
        }
        return mlKitFallback.segmentForeground(sourceBitmap)
    }
}

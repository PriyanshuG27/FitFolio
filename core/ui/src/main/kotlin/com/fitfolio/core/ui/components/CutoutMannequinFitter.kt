package com.fitfolio.core.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import com.fitfolio.core.model.Garment
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.MannequinAnchorOffset
import com.fitfolio.core.ui.theme.rememberCutoutsDir
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

private const val MAX_ANALYSIS_SAMPLE_DIM = 96
private const val DEFAULT_ALPHA_THRESHOLD = 20
private const val ROTATION_IMPROVEMENT_MARGIN = 0.04f
private const val SYMMETRY_GRID_SIZE = 20

/**
 * Candidate rotation variant computed for a garment cutout on a mannequin slot band.
 */
@Immutable
data class CutoutRotationVariant(
    val rotationDegrees: Float,
    val score: Float,
    val autoOffsetX: Float,
    val autoOffsetY: Float,
    val autoScale: Float,
    val spineCenterX: Float,
    val isRecommended: Boolean = false,
)

/**
 * Full cutout alpha analysis result with auto-picked rotation and normalized variant list.
 */
@Immutable
data class CutoutAlphaFitResult(
    val bestRotationDegrees: Float,
    val variants: List<CutoutRotationVariant>,
    val bestVariant: CutoutRotationVariant,
)

/**
 * Final resolved normalized transform inside a mannequin slot box.
 */
@Immutable
data class ResolvedMannequinSlotTransform(
    val slotOffsetX: Float,
    val slotOffsetY: Float,
    val stageOffsetX: Float,
    val stageOffsetY: Float,
    val scale: Float,
    val rotationDegrees: Float,
    val recommendedRotationDegrees: Float,
    val isAutoRotationApplied: Boolean,
)

/**
 * Normalized opaque silhouette bounds and center-trim transform for standalone garment frames.
 */
@Immutable
data class CutoutOpaqueBounds(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val trimScale: Float,
    val offsetXFraction: Float,
    val offsetYFraction: Float,
) {
    companion object {
        val IDENTITY = CutoutOpaqueBounds(
            left = 0f,
            top = 0f,
            right = 1f,
            bottom = 1f,
            trimScale = 1f,
            offsetXFraction = 0f,
            offsetYFraction = 0f,
        )
    }
}

private data class SampledCutoutAlphaMask(
    val alphas: IntArray,
    val width: Int,
    val height: Int,
    val sourceWidth: Int,
    val sourceHeight: Int,
)

private object CutoutAlphaSampleCache {
    private val cache = LruCache<String, SampledCutoutAlphaMask>(64)

    fun getOrLoad(file: File): SampledCutoutAlphaMask? {
        val key = "${file.absolutePath}|${file.length()}|${file.lastModified()}"
        synchronized(cache) {
            cache.get(key)?.let { return it }
        }
        val decoded = decodeSampledAlphaMask(file) ?: return null
        synchronized(cache) {
            cache.put(key, decoded)
        }
        return decoded
    }
}

private fun decodeSampledAlphaMask(file: File): SampledCutoutAlphaMask? = runCatching {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.absolutePath, bounds)
    val srcW = bounds.outWidth
    val srcH = bounds.outHeight
    if (srcW <= 0 || srcH <= 0) return@runCatching null

    var sampleSize = 1
    while (max(srcW / sampleSize, srcH / sampleSize) > MAX_ANALYSIS_SAMPLE_DIM) {
        sampleSize *= 2
    }

    val decodeOpts = BitmapFactory.Options().apply {
        inSampleSize = sampleSize
        inPreferredConfig = Bitmap.Config.ARGB_8888
    }
    val bitmap = BitmapFactory.decodeFile(file.absolutePath, decodeOpts) ?: return@runCatching null
    try {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= 0 || h <= 0) return@runCatching null
        val argb = IntArray(w * h)
        bitmap.getPixels(argb, 0, w, 0, 0, w, h)
        val alphas = IntArray(argb.size) { idx -> (argb[idx] ushr 24) and 0xFF }
        SampledCutoutAlphaMask(
            alphas = alphas,
            width = w,
            height = h,
            sourceWidth = srcW,
            sourceHeight = srcH,
        )
    } finally {
        bitmap.recycle()
    }
}.getOrNull()

/**
 * Candidate rotation angles inspected automatically per [GarmentSlot].
 */
fun candidateRotationsForSlot(slot: GarmentSlot): List<Float> = when (slot) {
    GarmentSlot.FOOTWEAR -> listOf(-32f, -20f, -12f, -6f, 0f, 6f, 12f, 20f, 32f)
    GarmentSlot.BOTTOM -> listOf(-10f, -5f, -2.5f, 0f, 2.5f, 5f, 10f)
    GarmentSlot.TOP,
    GarmentSlot.LAYER,
    GarmentSlot.ONE_PIECE,
    -> listOf(-12f, -6f, -3f, 0f, 3f, 6f, 12f)
    GarmentSlot.ACCESSORY -> listOf(-12f, -6f, 0f, 6f, 12f)
}

/**
 * Evaluates all candidate rotations from a packed ARGB cutout raster and recommends the best alignment.
 */
fun analyzeCutoutFitFromArgb(
    argbPixels: IntArray,
    width: Int,
    height: Int,
    slot: GarmentSlot,
    boxAspect: Float = 1f,
    alphaThreshold: Int = DEFAULT_ALPHA_THRESHOLD,
): CutoutAlphaFitResult {
    val alphas = IntArray(argbPixels.size) { idx -> (argbPixels[idx] ushr 24) and 0xFF }
    return analyzeCutoutFitFromAlpha(
        alphas = alphas,
        width = width,
        height = height,
        slot = slot,
        boxAspect = boxAspect,
        alphaThreshold = alphaThreshold,
    )
}

/**
 * Evaluates candidate rotations across a cutout's alpha raster, selecting the cleanest upright angle
 * and returning normalized auto-trim, spine centering, and rotation variants for a picker UI.
 */
fun analyzeCutoutFitFromAlpha(
    alphas: IntArray,
    width: Int,
    height: Int,
    slot: GarmentSlot,
    boxAspect: Float = 1f,
    alphaThreshold: Int = DEFAULT_ALPHA_THRESHOLD,
): CutoutAlphaFitResult {
    val rawCandidates = candidateRotationsForSlot(slot).map { angle ->
        evaluateRotationVariantFromAlpha(
            alphas = alphas,
            width = width,
            height = height,
            slot = slot,
            rotationDegrees = angle,
            boxAspect = boxAspect,
            alphaThreshold = alphaThreshold,
        )
    }
    val zeroCandidate = rawCandidates.firstOrNull { abs(it.rotationDegrees) < 0.01f }
        ?: evaluateRotationVariantFromAlpha(
            alphas = alphas,
            width = width,
            height = height,
            slot = slot,
            rotationDegrees = 0f,
            boxAspect = boxAspect,
            alphaThreshold = alphaThreshold,
        )
    val bestRaw = rawCandidates.maxByOrNull { it.score } ?: zeroCandidate
    val chosenAngle = if (
        abs(bestRaw.rotationDegrees) > 0.01f &&
        bestRaw.score >= zeroCandidate.score + ROTATION_IMPROVEMENT_MARGIN
    ) {
        bestRaw.rotationDegrees
    } else {
        0f
    }

    val marked = rawCandidates.map { candidate ->
        candidate.copy(isRecommended = abs(candidate.rotationDegrees - chosenAngle) < 0.01f)
    }
    val bestVariant = marked.firstOrNull { it.isRecommended } ?: zeroCandidate.copy(isRecommended = true)
    return CutoutAlphaFitResult(
        bestRotationDegrees = bestVariant.rotationDegrees,
        variants = marked,
        bestVariant = bestVariant,
    )
}

/**
 * Computes exact normalized auto-trim, vertical anchor, spine alignment, and fit quality
 * when [alphas] (`width x height`) is drawn inside a slot container of [boxAspect] (`w / h`)
 * rotated around the slot center by [rotationDegrees].
 */
fun evaluateRotationVariantFromAlpha(
    alphas: IntArray,
    width: Int,
    height: Int,
    slot: GarmentSlot,
    rotationDegrees: Float,
    boxAspect: Float = 1f,
    alphaThreshold: Int = DEFAULT_ALPHA_THRESHOLD,
): CutoutRotationVariant {
    val safeBoxAspect = boxAspect.coerceIn(0.25f, 4f)
    if (width <= 0 || height <= 0 || alphas.isEmpty()) {
        return neutralVariant(rotationDegrees)
    }

    val bitmapAspect = (width.toFloat() / height.toFloat()).coerceIn(0.15f, 6f)
    val drawW: Float
    val drawH: Float
    if (bitmapAspect > safeBoxAspect) {
        drawW = 1f
        drawH = safeBoxAspect / bitmapAspect
    } else {
        drawH = 1f
        drawW = bitmapAspect / safeBoxAspect
    }
    val drawLeft = (1f - drawW) * 0.5f
    val drawTop = when (slot) {
        GarmentSlot.FOOTWEAR -> 1f - drawH
        GarmentSlot.ACCESSORY -> (1f - drawH) * 0.5f
        else -> 0f
    }

    val rad = rotationDegrees.toDouble() * (PI / 180.0)
    val cosA = cos(rad).toFloat()
    val sinA = sin(rad).toFloat()
    val centerPxX = 0.5f * safeBoxAspect
    val centerPxY = 0.5f

    val limit = min(alphas.size, width * height)
    var opaqueCount = 0
    for (i in 0 until limit) {
        if (alphas[i] > alphaThreshold) opaqueCount++
    }
    if (opaqueCount < 4) {
        return neutralVariant(rotationDegrees)
    }

    val rxArr = FloatArray(opaqueCount)
    val ryArr = FloatArray(opaqueCount)
    val aArr = FloatArray(opaqueCount)
    var minX = Float.POSITIVE_INFINITY
    var maxX = Float.NEGATIVE_INFINITY
    var minY = Float.POSITIVE_INFINITY
    var maxY = Float.NEGATIVE_INFINITY

    var outIdx = 0
    var xIdx = 0
    var yIdx = 0
    for (i in 0 until limit) {
        val alpha = alphas[i]
        if (alpha > alphaThreshold) {
            val u = drawLeft + ((xIdx + 0.5f) / width.toFloat()) * drawW
            val v = drawTop + ((yIdx + 0.5f) / height.toFloat()) * drawH
            val pxX = u * safeBoxAspect - centerPxX
            val pxY = v - centerPxY
            val rx = (centerPxX + (pxX * cosA - pxY * sinA)) / safeBoxAspect
            val ry = centerPxY + (pxX * sinA + pxY * cosA)
            rxArr[outIdx] = rx
            ryArr[outIdx] = ry
            aArr[outIdx] = alpha.toFloat()
            if (rx < minX) minX = rx
            if (rx > maxX) maxX = rx
            if (ry < minY) minY = ry
            if (ry > maxY) maxY = ry
            outIdx++
        }
        xIdx++
        if (xIdx == width) {
            xIdx = 0
            yIdx++
        }
    }

    val spanX = (maxX - minX).coerceAtLeast(0.05f)
    val spanY = (maxY - minY).coerceAtLeast(0.05f)

    val anchorCutoff = when (slot) {
        GarmentSlot.TOP, GarmentSlot.LAYER, GarmentSlot.ONE_PIECE -> 0.40f
        GarmentSlot.BOTTOM -> 0.35f
        GarmentSlot.FOOTWEAR, GarmentSlot.ACCESSORY -> 1.0f
    }
    var weightedX = 0.0
    var totalW = 0.0
    val symmetryOccupied = BooleanArray(SYMMETRY_GRID_SIZE * SYMMETRY_GRID_SIZE)
    var leftCollarTop = 1f
    var rightCollarTop = 1f
    var hasLeftCollar = false
    var hasRightCollar = false
    var leftHemBottom = 0f
    var rightHemBottom = 0f
    var hasLeftHem = false
    var hasRightHem = false
    var leftSoleBottom = 0f
    var rightSoleBottom = 0f
    var hasLeftSole = false
    var hasRightSole = false

    for (k in 0 until outIdx) {
        val normU = ((rxArr[k] - minX) / spanX).coerceIn(0f, 1f)
        val normV = ((ryArr[k] - minY) / spanY).coerceIn(0f, 1f)
        val w = aArr[k].toDouble() * if (normV <= anchorCutoff) 2.2 else 0.45
        weightedX += rxArr[k] * w
        totalW += w

        val gx = (normU * (SYMMETRY_GRID_SIZE - 1)).toInt().coerceIn(0, SYMMETRY_GRID_SIZE - 1)
        val gy = (normV * (SYMMETRY_GRID_SIZE - 1)).toInt().coerceIn(0, SYMMETRY_GRID_SIZE - 1)
        symmetryOccupied[gy * SYMMETRY_GRID_SIZE + gx] = true

        // Sample inner shoulders & bottom hem (avoids one bent sleeve flipping levelness)
        if (normU in 0.24f..0.44f && normV < leftCollarTop) {
            leftCollarTop = normV
            hasLeftCollar = true
        }
        if (normU in 0.56f..0.76f && normV < rightCollarTop) {
            rightCollarTop = normV
            hasRightCollar = true
        }
        if (normU in 0.24f..0.44f && normV > leftHemBottom) {
            leftHemBottom = normV
            hasLeftHem = true
        }
        if (normU in 0.56f..0.76f && normV > rightHemBottom) {
            rightHemBottom = normV
            hasRightHem = true
        }
        if (normU in 0.10f..0.42f && normV > leftSoleBottom) {
            leftSoleBottom = normV
            hasLeftSole = true
        }
        if (normU in 0.58f..0.90f && normV > rightSoleBottom) {
            rightSoleBottom = normV
            hasRightSole = true
        }
    }

    val anchorSlotX = if (totalW > 0.0) (weightedX / totalW).toFloat() else (minX + maxX) * 0.5f
    val spineLocalX = ((anchorSlotX - minX) / spanX).coerceIn(0f, 1f)

    // Evaluate bilateral symmetry inside the anchor zone
    val maxRow = when (slot) {
        GarmentSlot.TOP, GarmentSlot.LAYER -> (SYMMETRY_GRID_SIZE * 0.60f).toInt()
        GarmentSlot.ONE_PIECE -> (SYMMETRY_GRID_SIZE * 0.65f).toInt()
        GarmentSlot.BOTTOM -> (SYMMETRY_GRID_SIZE * 0.50f).toInt()
        GarmentSlot.FOOTWEAR, GarmentSlot.ACCESSORY -> SYMMETRY_GRID_SIZE
    }
    var intersection = 0
    var union = 0
    val centerCol = (spineLocalX * (SYMMETRY_GRID_SIZE - 1)).toInt().coerceIn(0, SYMMETRY_GRID_SIZE - 1)
    for (gy in 0 until maxRow) {
        for (gx in 0 until SYMMETRY_GRID_SIZE) {
            val mirroredX = (2 * centerCol - gx)
            val occ = symmetryOccupied[gy * SYMMETRY_GRID_SIZE + gx]
            val occMir = if (mirroredX in 0 until SYMMETRY_GRID_SIZE) {
                symmetryOccupied[gy * SYMMETRY_GRID_SIZE + mirroredX]
            } else {
                false
            }
            if (occ || occMir) union++
            if (occ && occMir) intersection++
        }
    }
    val symmetryScore = if (union > 0) intersection.toFloat() / union.toFloat() else 0f

    val levelScore = when (slot) {
        GarmentSlot.FOOTWEAR -> {
            val soleDiff = if (hasLeftSole && hasRightSole) abs(leftSoleBottom - rightSoleBottom) else 0.5f
            val flatness = (1f - soleDiff * 3.0f).coerceIn(0f, 1f)
            val wideStance = (spanX / spanY).coerceIn(0.6f, 2.5f) / 2.5f
            0.70f * flatness + 0.30f * wideStance
        }
        GarmentSlot.TOP,
        GarmentSlot.LAYER,
        GarmentSlot.ONE_PIECE,
        GarmentSlot.ACCESSORY,
        -> {
            val topDiff = if (hasLeftCollar && hasRightCollar) abs(leftCollarTop - rightCollarTop) else 0.4f
            val hemDiff = if (hasLeftHem && hasRightHem) abs(leftHemBottom - rightHemBottom) else 0.4f
            val topFlat = (1f - topDiff * 3.5f).coerceIn(0f, 1f)
            val hemFlat = (1f - hemDiff * 4.5f).coerceIn(0f, 1f)
            0.40f * topFlat + 0.60f * hemFlat
        }
        GarmentSlot.BOTTOM -> {
            val topDiff = if (hasLeftCollar && hasRightCollar) abs(leftCollarTop - rightCollarTop) else 0.4f
            (1f - topDiff * 3.5f).coerceIn(0f, 1f)
        }
    }

    val anglePenalty = abs(rotationDegrees) * if (slot == GarmentSlot.FOOTWEAR) 0.0025f else 0.0085f
    val score = (0.55f * symmetryScore) + (0.45f * levelScore) - anglePenalty

    val trimScale = when (slot) {
        GarmentSlot.TOP, GarmentSlot.LAYER -> {
            val raw = min(0.92f / spanX.coerceAtLeast(0.25f), 0.96f / spanY.coerceAtLeast(0.25f))
            raw.coerceIn(0.96f, 1.18f)
        }
        GarmentSlot.ONE_PIECE -> {
            val raw = min(0.92f / spanX.coerceAtLeast(0.25f), 0.97f / spanY.coerceAtLeast(0.30f))
            raw.coerceIn(0.96f, 1.18f)
        }
        GarmentSlot.BOTTOM -> {
            val raw = min(0.90f / spanX.coerceAtLeast(0.25f), 0.97f / spanY.coerceAtLeast(0.30f))
            raw.coerceIn(0.96f, 1.16f)
        }
        GarmentSlot.FOOTWEAR -> {
            val raw = min(0.92f / spanX.coerceAtLeast(0.20f), 0.90f / spanY.coerceAtLeast(0.20f))
            raw.coerceIn(0.96f, 1.22f)
        }
        GarmentSlot.ACCESSORY -> {
            val raw = min(0.88f / spanX.coerceAtLeast(0.20f), 0.88f / spanY.coerceAtLeast(0.20f))
            raw.coerceIn(0.92f, 1.16f)
        }
    }

    val scaledTop = 0.5f + (minY - 0.5f) * trimScale
    val scaledBottom = 0.5f + (maxY - 0.5f) * trimScale
    val scaledAnchorX = 0.5f + (anchorSlotX - 0.5f) * trimScale
    val autoOffsetX = (0.5f - scaledAnchorX).coerceIn(-0.22f, 0.22f)
    val autoOffsetY = when (slot) {
        GarmentSlot.FOOTWEAR -> (0.97f - scaledBottom).coerceIn(-0.22f, 0.22f)
        GarmentSlot.ACCESSORY -> (0.5f - (scaledTop + scaledBottom) * 0.5f).coerceIn(-0.22f, 0.22f)
        else -> (0.02f - scaledTop).coerceIn(-0.22f, 0.22f)
    }

    return CutoutRotationVariant(
        rotationDegrees = rotationDegrees,
        score = score,
        autoOffsetX = autoOffsetX,
        autoOffsetY = autoOffsetY,
        autoScale = trimScale,
        spineCenterX = spineLocalX,
        isRecommended = false,
    )
}

private fun neutralVariant(rotationDegrees: Float): CutoutRotationVariant = CutoutRotationVariant(
    rotationDegrees = rotationDegrees,
    score = 0f,
    autoOffsetX = 0f,
    autoOffsetY = 0f,
    autoScale = 1f,
    spineCenterX = 0.5f,
    isRecommended = false,
)

/**
 * Resolves the combined auto-fit + manual [Garment.mannequinOffset] transform off the main thread.
 */
@Composable
fun rememberResolvedMannequinSlotTransform(
    garment: Garment,
    slotBoxAspect: Float,
    manualOverrideOffset: MannequinAnchorOffset? = null,
    preferAutoBestWhenIdentity: Boolean = true,
): ResolvedMannequinSlotTransform {
    val cutoutsDir = rememberCutoutsDir()
    val effectiveManual = manualOverrideOffset ?: garment.mannequinOffset
    val useAutoRotation = preferAutoBestWhenIdentity && effectiveManual == MannequinAnchorOffset.IDENTITY

    val safeFile = resolveSafeCutoutFile(cutoutsDir, garment.imageCutoutPath)
    val analysis by produceState<CutoutAlphaFitResult?>(
        initialValue = null,
        key1 = safeFile?.absolutePath,
        key2 = garment.slot,
        key3 = slotBoxAspect,
    ) {
        value = if (safeFile == null) {
            null
        } else {
            withContext(Dispatchers.Default) {
                val mask = CutoutAlphaSampleCache.getOrLoad(safeFile) ?: return@withContext null
                analyzeCutoutFitFromAlpha(
                    alphas = mask.alphas,
                    width = mask.width,
                    height = mask.height,
                    slot = garment.slot,
                    boxAspect = slotBoxAspect,
                )
            }
        }
    }

    val chosenRotation = if (useAutoRotation) {
        analysis?.bestRotationDegrees ?: 0f
    } else {
        effectiveManual.rotationDegrees
    }

    val selectedVariant by produceState<CutoutRotationVariant?>(
        initialValue = null,
        key1 = safeFile?.absolutePath,
        key2 = analysis,
        key3 = chosenRotation,
    ) {
        val currentAnalysis = analysis
        value = if (currentAnalysis != null) {
            currentAnalysis.variants.firstOrNull { abs(it.rotationDegrees - chosenRotation) < 0.05f }
                ?: if (safeFile != null) {
                    withContext(Dispatchers.Default) {
                        val mask = CutoutAlphaSampleCache.getOrLoad(safeFile) ?: return@withContext null
                        evaluateRotationVariantFromAlpha(
                            alphas = mask.alphas,
                            width = mask.width,
                            height = mask.height,
                            slot = garment.slot,
                            rotationDegrees = chosenRotation,
                            boxAspect = slotBoxAspect,
                        )
                    }
                } else {
                    null
                }
        } else {
            null
        }
    }

    val variant = selectedVariant ?: analysis?.bestVariant
    return ResolvedMannequinSlotTransform(
        slotOffsetX = variant?.autoOffsetX ?: 0f,
        slotOffsetY = variant?.autoOffsetY ?: 0f,
        stageOffsetX = effectiveManual.offsetX,
        stageOffsetY = effectiveManual.offsetY,
        scale = (variant?.autoScale ?: 1f) * effectiveManual.scale,
        rotationDegrees = chosenRotation,
        recommendedRotationDegrees = analysis?.bestRotationDegrees ?: 0f,
        isAutoRotationApplied = useAutoRotation && abs(chosenRotation) > 0.01f,
    )
}

/**
 * Loads ranked rotation variant candidates off the main thread for the Calibration Picker UI.
 */
@Composable
fun rememberCutoutRotationVariants(
    imageCutoutPath: String,
    slot: GarmentSlot,
    slotBoxAspect: Float,
): List<CutoutRotationVariant> {
    val cutoutsDir = rememberCutoutsDir()
    val safeFile = resolveSafeCutoutFile(cutoutsDir, imageCutoutPath)
    val variants by produceState<List<CutoutRotationVariant>>(
        initialValue = emptyList(),
        key1 = safeFile?.absolutePath,
        key2 = slot,
        key3 = slotBoxAspect,
    ) {
        value = if (safeFile == null) {
            candidateRotationsForSlot(slot).map { deg ->
                neutralVariant(deg).copy(isRecommended = deg == 0f)
            }
        } else {
            withContext(Dispatchers.Default) {
                val mask = CutoutAlphaSampleCache.getOrLoad(safeFile) ?: return@withContext emptyList()
                analyzeCutoutFitFromAlpha(
                    alphas = mask.alphas,
                    width = mask.width,
                    height = mask.height,
                    slot = slot,
                    boxAspect = slotBoxAspect,
                ).variants
            }
        }
    }
    return variants
}

/**
 * Computes normalized opaque silhouette bounds and a clean center-framing transform (`1f..1.85f`)
 * from packed ARGB pixels while trimming isolated `< 1%` edge noise/slivers safely.
 */
fun computeCutoutOpaqueBoundsFromArgb(
    argbPixels: IntArray,
    width: Int,
    height: Int,
    targetFillFraction: Float = 0.80f,
    alphaThreshold: Int = DEFAULT_ALPHA_THRESHOLD,
): CutoutOpaqueBounds {
    val alphas = IntArray(argbPixels.size) { idx -> (argbPixels[idx] ushr 24) and 0xFF }
    return computeCutoutOpaqueBoundsFromAlpha(
        alphas = alphas,
        width = width,
        height = height,
        targetFillFraction = targetFillFraction,
        alphaThreshold = alphaThreshold,
    )
}

/**
 * Computes normalized opaque silhouette bounds and a clean center-framing transform (`1f..1.85f`)
 * from an alpha raster (`width x height`), ignoring sparse corner artifacts cleanly.
 */
fun computeCutoutOpaqueBoundsFromAlpha(
    alphas: IntArray,
    width: Int,
    height: Int,
    targetFillFraction: Float = 0.80f,
    alphaThreshold: Int = DEFAULT_ALPHA_THRESHOLD,
): CutoutOpaqueBounds {
    if (width <= 0 || height <= 0 || alphas.isEmpty()) return CutoutOpaqueBounds.IDENTITY
    val limit = min(alphas.size, width * height)
    val colCounts = IntArray(width)
    val rowCounts = IntArray(height)
    var opaqueCount = 0
    var x = 0
    var y = 0
    for (i in 0 until limit) {
        if (alphas[i] > alphaThreshold) {
            colCounts[x]++
            rowCounts[y]++
            opaqueCount++
        }
        x++
        if (x == width) {
            x = 0
            y++
        }
    }
    if (opaqueCount < 16) return CutoutOpaqueBounds.IDENTITY

    val lowCut = (opaqueCount * 0.015f).toInt().coerceAtLeast(1)
    val highCut = (opaqueCount - lowCut).coerceAtLeast(lowCut + 1)

    var minCol = 0
    var colAcc = 0
    while (minCol < width - 1) {
        colAcc += colCounts[minCol]
        if (colAcc >= lowCut) break
        minCol++
    }
    var maxCol = width - 1
    var colRightAcc = 0
    while (maxCol > minCol) {
        colRightAcc += colCounts[maxCol]
        if (colRightAcc >= lowCut) break
        maxCol--
    }

    var minRow = 0
    var rowAcc = 0
    while (minRow < height - 1) {
        rowAcc += rowCounts[minRow]
        if (rowAcc >= lowCut) break
        minRow++
    }
    var maxRow = height - 1
    var rowBottomAcc = 0
    while (maxRow > minRow) {
        rowBottomAcc += rowCounts[maxRow]
        if (rowBottomAcc >= lowCut) break
        maxRow--
    }
    if (colAcc + colRightAcc > highCut && maxCol <= minCol) {
        minCol = 0
        maxCol = width - 1
    }
    if (rowAcc + rowBottomAcc > highCut && maxRow <= minRow) {
        minRow = 0
        maxRow = height - 1
    }

    val left = (minCol.toFloat() / width.toFloat()).coerceIn(0f, 0.9f)
    val right = ((maxCol + 1).toFloat() / width.toFloat()).coerceIn(left + 0.05f, 1f)
    val top = (minRow.toFloat() / height.toFloat()).coerceIn(0f, 0.9f)
    val bottom = ((maxRow + 1).toFloat() / height.toFloat()).coerceIn(top + 0.05f, 1f)

    val spanX = (right - left).coerceAtLeast(0.18f)
    val spanY = (bottom - top).coerceAtLeast(0.18f)
    val safeFill = targetFillFraction.coerceIn(0.60f, 0.90f)
    val rawScale = min(safeFill / spanX, safeFill / spanY)
    val trimScale = rawScale.coerceIn(1f, 1.85f)

    val centerX = (left + right) * 0.5f
    val centerY = (top + bottom) * 0.5f
    val maxAllowedShift = ((trimScale - 1f) / (2f * trimScale)).coerceAtLeast(0f)
    val offsetX = (0.5f - centerX).coerceIn(-maxAllowedShift, maxAllowedShift)
    val offsetY = (0.5f - centerY).coerceIn(-maxAllowedShift, maxAllowedShift)

    return CutoutOpaqueBounds(
        left = left,
        top = top,
        right = right,
        bottom = bottom,
        trimScale = trimScale,
        offsetXFraction = offsetX,
        offsetYFraction = offsetY,
    )
}

/**
 * Resolves [CutoutOpaqueBounds] off the main thread for standalone cutout stage framing.
 */
@Composable
fun rememberCutoutOpaqueBounds(
    imageCutoutPath: String,
    enabled: Boolean = true,
): CutoutOpaqueBounds {
    val cutoutsDir = rememberCutoutsDir()
    val safeFile = if (enabled) resolveSafeCutoutFile(cutoutsDir, imageCutoutPath) else null
    val bounds by produceState(
        initialValue = CutoutOpaqueBounds.IDENTITY,
        key1 = safeFile?.absolutePath,
        key2 = enabled,
    ) {
        value = if (!enabled || safeFile == null) {
            CutoutOpaqueBounds.IDENTITY
        } else {
            withContext(Dispatchers.Default) {
                val mask = CutoutAlphaSampleCache.getOrLoad(safeFile)
                    ?: return@withContext CutoutOpaqueBounds.IDENTITY
                computeCutoutOpaqueBoundsFromAlpha(
                    alphas = mask.alphas,
                    width = mask.width,
                    height = mask.height,
                )
            }
        }
    }
    return bounds
}

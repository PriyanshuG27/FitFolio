package com.fitfolio.core.ml.segmentation

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.PointF
import android.media.FaceDetector
import com.fitfolio.core.ml.color.CielabColorExtractor
import com.fitfolio.core.ml.face.FaceLandmarkDetector
import kotlinx.coroutines.CancellationException
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.max
import kotlin.math.min

/**
 * Post-segmentation refinement pipeline that strips faces, heads, hair, and exposed neck/skin
 * so isolated garment cutouts showcase ONLY clothing, tightly centered inside a clean frame.
 *
 * Works in two tiers:
 * 1. When `segformer_b0_clothes` (`[OutfitPartSegmenter.extractClothesLabelMap]`) is available on disk,
 *    applies pixel-level ATR clothing filtering (keeping Upper-clothes, Dresses, Bottoms, Footwear
 *    while zeroing Face, Hair, Hat, Sunglasses, Arms, and Legs).
 * 2. Always enforces face/head/neck removal via MediaPipe `FaceLandmarker` (if downloaded) and/or
 *    Android's built-in offline `FaceDetector`, sculpturing a clean U-shaped neckline & cheek-sampled
 *    skin trim so flat-lay beige/tan garments are never falsely erased while portraits drop faces.
 */
@Singleton
class GarmentOnlyMaskRefiner internal constructor(
    private val outfitPartSegmenter: OutfitPartSegmenter?,
    private val faceLandmarkDetector: FaceLandmarkDetector?,
    private val faceDetectorOverride: ((Bitmap) -> List<DetectedFaceBounds>)? = null,
) {
    @Inject
    constructor(
        outfitPartSegmenter: OutfitPartSegmenter,
        faceLandmarkDetector: FaceLandmarkDetector,
    ) : this(
        outfitPartSegmenter = outfitPartSegmenter,
        faceLandmarkDetector = faceLandmarkDetector,
        faceDetectorOverride = null,
    )

    internal data class DetectedFaceBounds(
        val left: Float,
        val top: Float,
        val right: Float,
        val bottom: Float,
        val eyeMidX: Float,
        val eyeMidY: Float,
    ) {
        val width: Float get() = max(1f, right - left)
        val height: Float get() = max(1f, bottom - top)
        val centerX: Float get() = (left + right) * 0.5f
    }

    /**
     * Refines [foregroundBitmap] against [uprightBitmap], removing faces/heads/non-garment body
     * pixels and returning a tightly auto-cropped `ARGB_8888` cutout containing only clothing.
     * Returns `null` if `< 0.8%` foreground garment remains after face removal.
     */
    suspend fun refineCutout(
        uprightBitmap: Bitmap,
        foregroundBitmap: Bitmap,
        precomputedClothesInference: SegformerInferenceResult? = null,
    ): Bitmap? {
        val w = foregroundBitmap.width
        val h = foregroundBitmap.height
        if (w <= 0 || h <= 0) return null

        val pixels = IntArray(w * h)
        foregroundBitmap.getPixels(pixels, 0, w, 0, 0, w, h)

        val inference = precomputedClothesInference ?: try {
            outfitPartSegmenter?.extractClothesInference(uprightBitmap)
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            null
        }
        val labelMap = if (inference != null) {
            SegformerPostProcessor.computeArgmaxLabels(inference.logitsNchw)
        } else {
            try {
                outfitPartSegmenter?.extractClothesLabelMap(uprightBitmap)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                null
            }
        }
        val appliedSegformer = if (labelMap != null) {
            SegformerPostProcessor.applySingleGarmentFilter(
                pixelsArgb = pixels,
                width = w,
                height = h,
                labelMap128 = labelMap,
                letterbox = inference?.letterbox ?: SegformerPostProcessor.LetterboxSpec.FULL_FRAME,
            )
        } else {
            false
        }

        val faces = detectFacesNormalized(uprightBitmap)
        if (faces.isNotEmpty()) {
            val scaleX = w.toFloat() / max(1, uprightBitmap.width).toFloat()
            val scaleY = h.toFloat() / max(1, uprightBitmap.height).toFloat()
            val scaledFaces = faces.map { f ->
                DetectedFaceBounds(
                    left = f.left * scaleX,
                    top = f.top * scaleY,
                    right = f.right * scaleX,
                    bottom = f.bottom * scaleY,
                    eyeMidX = f.eyeMidX * scaleX,
                    eyeMidY = f.eyeMidY * scaleY,
                )
            }
            eraseFacesAndNeck(
                pixels = pixels,
                width = w,
                height = h,
                faces = scaledFaces,
                trimNeckSkin = !appliedSegformer,
            )
        }

        return cropToGarmentBounds(pixels, w, h)
    }

    /**
     * Strips any detected face/head pixels from an already-cropped garment cutout (e.g., an upper
     * garment extracted by Outfit Split) and re-crops tightly if trimmed.
     */
    suspend fun stripFacesFromCutout(cutoutBitmap: Bitmap): Bitmap {
        val w = cutoutBitmap.width
        val h = cutoutBitmap.height
        if (w <= 0 || h <= 0) return cutoutBitmap

        val faces = detectFacesNormalized(cutoutBitmap)
        if (faces.isEmpty()) return cropOrReturn(cutoutBitmap)

        val pixels = IntArray(w * h)
        cutoutBitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        eraseFacesAndNeck(
            pixels = pixels,
            width = w,
            height = h,
            faces = faces,
            trimNeckSkin = true,
        )
        return cropToGarmentBounds(pixels, w, h) ?: cutoutBitmap
    }

    private suspend fun detectFacesNormalized(bitmap: Bitmap): List<DetectedFaceBounds> {
        faceDetectorOverride?.let { detector ->
            return detector(bitmap)
        }
        val results = ArrayList<DetectedFaceBounds>(2)

        // 1. High-accuracy 478-point MediaPipe landmarks (when downloaded)
        val landmarks = try {
            faceLandmarkDetector?.detectLandmarks(bitmap)
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            null
        }
        if (!landmarks.isNullOrEmpty()) {
            var minX = Float.MAX_VALUE
            var maxX = 0f
            var minY = Float.MAX_VALUE
            var maxY = 0f
            val w = bitmap.width.toFloat()
            val h = bitmap.height.toFloat()
            for (lm in landmarks) {
                val px = lm.x * w
                val py = lm.y * h
                if (px < minX) minX = px
                if (px > maxX) maxX = px
                if (py < minY) minY = py
                if (py > maxY) maxY = py
            }
            if (maxX > minX && maxY > minY) {
                val faceW = maxX - minX
                val faceH = maxY - minY
                results.add(
                    DetectedFaceBounds(
                        left = minX,
                        top = (minY - faceH * 0.18f).coerceAtLeast(0f),
                        right = maxX,
                        bottom = maxY,
                        eyeMidX = (minX + maxX) * 0.5f,
                        eyeMidY = minY + faceH * 0.32f,
                    ),
                )
            }
        }

        // 2. Always-available built-in offline Android FaceDetector
        if (results.isEmpty()) {
            results.addAll(detectAndroidFrameworkFaces(bitmap))
        }
        return results
    }

    private fun detectAndroidFrameworkFaces(sourceBitmap: Bitmap): List<DetectedFaceBounds> =
        runCatching {
            val origW = sourceBitmap.width
            val origH = sourceBitmap.height
            if (origW < 16 || origH < 16) return emptyList()

            val targetScale = min(1f, MAX_FACE_DETECTOR_DIM.toFloat() / max(origW, origH).toFloat())
            var scanW = max(16, (origW * targetScale).toInt())
            if (scanW % 2 != 0) scanW = (scanW - 1).coerceAtLeast(16)
            val scanH = max(16, ((origH * (scanW.toFloat() / origW.toFloat()))).toInt())

            val rgb565 = Bitmap.createBitmap(scanW, scanH, Bitmap.Config.RGB_565)
            try {
                Canvas(rgb565).drawColor(Color.WHITE)
                val scaled = if (scanW == origW && scanH == origH) {
                    sourceBitmap
                } else {
                    Bitmap.createScaledBitmap(sourceBitmap, scanW, scanH, true)
                }
                try {
                    Canvas(rgb565).drawBitmap(scaled, 0f, 0f, null)
                } finally {
                    if (scaled !== sourceBitmap && !scaled.isRecycled) {
                        scaled.recycle()
                    }
                }

                val faces = arrayOfNulls<FaceDetector.Face>(MAX_FACES)
                val count = FaceDetector(scanW, scanH, MAX_FACES).findFaces(rgb565, faces)
                if (count <= 0) return emptyList()

                val invX = origW.toFloat() / scanW.toFloat()
                val invY = origH.toFloat() / scanH.toFloat()
                val out = ArrayList<DetectedFaceBounds>(count)
                val mid = PointF()
                for (i in 0 until count) {
                    val face = faces[i] ?: continue
                    if (face.confidence() < MIN_FACE_CONFIDENCE) continue
                    val eyesDist = face.eyesDistance()
                    if (eyesDist <= 2f) continue
                    face.getMidPoint(mid)

                    val eyeX = mid.x * invX
                    val eyeY = mid.y * invY
                    val d = eyesDist * invX
                    val halfW = d * 1.15f
                    val top = (eyeY - d * 1.35f).coerceAtLeast(0f)
                    val bottom = (eyeY + d * 1.80f).coerceAtMost(origH.toFloat())
                    out.add(
                        DetectedFaceBounds(
                            left = (eyeX - halfW).coerceAtLeast(0f),
                            top = top,
                            right = (eyeX + halfW).coerceAtMost(origW.toFloat()),
                            bottom = bottom,
                            eyeMidX = eyeX,
                            eyeMidY = eyeY,
                        ),
                    )
                }
                out
            } finally {
                if (!rgb565.isRecycled) rgb565.recycle()
            }
        }.getOrDefault(emptyList())

    private fun eraseFacesAndNeck(
        pixels: IntArray,
        width: Int,
        height: Int,
        faces: List<DetectedFaceBounds>,
        trimNeckSkin: Boolean,
    ) {
        for (face in faces) {
            val w = face.width
            val h = face.height
            val cx = face.centerX
            val skinSample = if (trimNeckSkin) sampleFaceSkinLab(pixels, width, height, face) else null

            // Clear hair/head column above forehead, elliptical face dome, and U-shaped collar neck
            val hairColLeft = max(0, (cx - w * 1.15f).toInt())
            val hairColRight = min(width - 1, (cx + w * 1.15f).toInt())
            val foreheadCutoffY = min(height - 1, (face.top + h * 0.25f).toInt())
            for (y in 0..foreheadCutoffY) {
                val row = y * width
                for (x in hairColLeft..hairColRight) {
                    pixels[row + x] = Color.TRANSPARENT
                }
            }

            val domeCenterY = face.top + h * 0.45f
            val rx = max(1f, w * 0.78f)
            val ry = max(1f, h * 0.72f)
            val domeFeather = max(0.08f, 3.5f / min(rx, ry))
            val ovalLeft = max(0, (cx - rx * 1.12f).toInt())
            val ovalRight = min(width - 1, (cx + rx * 1.12f).toInt())
            val ovalTop = max(0, (domeCenterY - ry * 1.12f).toInt())
            val ovalBot = min(height - 1, (domeCenterY + ry * 1.12f).toInt())
            for (y in ovalTop..ovalBot) {
                val dy = (y - domeCenterY) / ry
                val dy2 = dy * dy
                val row = y * width
                for (x in ovalLeft..ovalRight) {
                    val dx = (x - cx) / rx
                    val dist = kotlin.math.sqrt(dx * dx + dy2)
                    if (dist <= 1f) {
                        pixels[row + x] = Color.TRANSPARENT
                    } else if (dist < 1f + domeFeather) {
                        val factor = ((dist - 1f) / domeFeather).coerceIn(0f, 1f)
                        attenuatePixelAlpha(pixels, row + x, factor)
                    }
                }
            }

            // Smooth U-shaped neck scoop below chin with anti-aliased edge feathering
            val neckTop = max(0, (face.eyeMidY).toInt())
            val neckBot = min(height - 1, (face.bottom + h * 0.34f).toInt())
            val neckRx = max(1f, w * 0.43f)
            val neckRy = max(1f, (neckBot - neckTop).toFloat())
            val neckFeatherPx = max(3f, neckRx * 0.12f)
            for (y in neckTop..neckBot) {
                val ny = ((y - neckTop).toFloat() / neckRy).coerceIn(0f, 1f)
                val halfSpan = neckRx * kotlin.math.sqrt(max(0f, 1f - ny * ny))
                val x0 = max(0, (cx - halfSpan - neckFeatherPx).toInt())
                val x1 = min(width - 1, (cx + halfSpan + neckFeatherPx).toInt())
                val row = y * width
                for (x in x0..x1) {
                    val distOut = kotlin.math.abs(x - cx) - halfSpan
                    if (distOut <= 0f) {
                        pixels[row + x] = Color.TRANSPARENT
                    } else if (distOut < neckFeatherPx) {
                        attenuatePixelAlpha(pixels, row + x, distOut / neckFeatherPx)
                    }
                }
            }

            if (skinSample != null) {
                floodEraseConnectedNeckSkin(pixels, width, height, face, skinSample)
            }
        }
    }

    private fun attenuatePixelAlpha(pixels: IntArray, idx: Int, keepFactor: Float) {
        val orig = pixels[idx]
        val origA = (orig ushr 24) and 0xFF
        if (origA <= 0) return
        val nextA = (origA * keepFactor.coerceIn(0f, 1f)).toInt().coerceIn(0, 255)
        pixels[idx] = if (nextA <= 16) Color.TRANSPARENT else (nextA shl 24) or (orig and 0x00FFFFFF)
    }

    private fun sampleFaceSkinLab(
        pixels: IntArray,
        width: Int,
        height: Int,
        face: DetectedFaceBounds,
    ): CielabColorExtractor.LabColor? {
        val x0 = max(0, (face.centerX - face.width * 0.25f).toInt())
        val x1 = min(width - 1, (face.centerX + face.width * 0.25f).toInt())
        val y0 = max(0, (face.eyeMidY + face.height * 0.05f).toInt())
        val y1 = min(height - 1, (face.bottom - face.height * 0.12f).toInt())
        if (x1 <= x0 || y1 <= y0) return null

        var sumL = 0.0
        var sumA = 0.0
        var sumB = 0.0
        var count = 0
        for (y in y0..y1 step 2) {
            val row = y * width
            for (x in x0..x1 step 2) {
                val argb = pixels[row + x]
                if ((argb ushr 24) and 0xFF <= 180) continue
                val lab = CielabColorExtractor.rgbToLab(
                    ((argb ushr 16) and 0xFF).toDouble(),
                    ((argb ushr 8) and 0xFF).toDouble(),
                    (argb and 0xFF).toDouble(),
                )
                sumL += lab.l
                sumA += lab.a
                sumB += lab.b
                count++
            }
        }
        return if (count >= 4) {
            CielabColorExtractor.LabColor(sumL / count, sumA / count, sumB / count)
        } else {
            null
        }
    }

    private fun floodEraseConnectedNeckSkin(
        pixels: IntArray,
        width: Int,
        height: Int,
        face: DetectedFaceBounds,
        skinLab: CielabColorExtractor.LabColor,
    ) {
        val boundLeft = max(0, (face.centerX - face.width * 0.85f).toInt())
        val boundRight = min(width - 1, (face.centerX + face.width * 0.85f).toInt())
        val boundTop = max(0, (face.bottom - face.height * 0.05f).toInt())
        val boundBot = min(height - 1, (face.bottom + face.height * 0.58f).toInt())
        val boxW = boundRight - boundLeft + 1
        val boxH = boundBot - boundTop + 1
        if (boxW <= 2 || boxH <= 2) return

        val visited = BooleanArray(boxW * boxH)
        val queue = IntArray(boxW * boxH)
        var head = 0
        var tail = 0

        val seedTop = max(boundTop, (face.bottom - 2f).toInt())
        val seedBot = min(boundBot, (face.bottom + face.height * 0.16f).toInt())
        for (sy in seedTop..seedBot) {
            for (sx in max(boundLeft, (face.centerX - face.width * 0.4f).toInt())..min(boundRight, (face.centerX + face.width * 0.4f).toInt())) {
                val idx = (sy - boundTop) * boxW + (sx - boundLeft)
                if (!visited[idx]) {
                    val argb = pixels[sy * width + sx]
                    if ((argb ushr 24) and 0xFF > 40) {
                        visited[idx] = true
                        queue[tail++] = sy * width + sx
                    }
                }
            }
        }

        while (head < tail) {
            val pos = queue[head++]
            val x = pos % width
            val y = pos / width
            val argb = pixels[pos]
            if ((argb ushr 24) and 0xFF <= 40) continue

            val lab = CielabColorExtractor.rgbToLab(
                ((argb ushr 16) and 0xFF).toDouble(),
                ((argb ushr 8) and 0xFF).toDouble(),
                (argb and 0xFF).toDouble(),
            )
            if (lab.squaredDistanceTo(skinLab) > MAX_SKIN_DELTA_E_SQ) continue

            pixels[pos] = Color.TRANSPARENT
            val neighbors = intArrayOf(x - 1, y, x + 1, y, x, y - 1, x, y + 1)
            for (k in 0 until 4) {
                val nx = neighbors[k * 2]
                val ny = neighbors[k * 2 + 1]
                if (nx in boundLeft..boundRight && ny in boundTop..boundBot) {
                    val vIdx = (ny - boundTop) * boxW + (nx - boundLeft)
                    if (!visited[vIdx]) {
                        visited[vIdx] = true
                        queue[tail++] = ny * width + nx
                    }
                }
            }
        }
    }

    private fun cropToGarmentBounds(
        pixels: IntArray,
        width: Int,
        height: Int,
    ): Bitmap? {
        var minX = width
        var minY = height
        var maxX = -1
        var maxY = -1
        var opaqueCount = 0

        for (y in 0 until height) {
            val row = y * width
            for (x in 0 until width) {
                val alpha = (pixels[row + x] ushr 24) and 0xFF
                if (alpha > CielabColorExtractor.FOREGROUND_ALPHA_THRESHOLD) {
                    opaqueCount++
                }
                if (alpha > CROP_ALPHA_THRESHOLD) {
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                }
            }
        }

        val minRequired = max(
            MIN_ABSOLUTE_GARMENT_PIXELS,
            (width * height * MIN_GARMENT_FRACTION).toInt(),
        )
        if (opaqueCount < minRequired || maxX <= minX || maxY <= minY) return null

        val spanW = maxX - minX + 1
        val spanH = maxY - minY + 1
        val pad = max(2, (max(spanW, spanH) * CROP_PADDING_FRACTION).toInt())
        val left = max(0, minX - pad)
        val top = max(0, minY - pad)
        val right = min(width, maxX + 1 + pad)
        val bottom = min(height, maxY + 1 + pad)
        val outW = right - left
        val outH = bottom - top

        val outPixels = IntArray(outW * outH)
        for (cy in 0 until outH) {
            System.arraycopy(pixels, (top + cy) * width + left, outPixels, cy * outW, outW)
        }
        return Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888).apply {
            setPixels(outPixels, 0, outW, 0, 0, outW, outH)
        }
    }

    private fun cropOrReturn(bitmap: Bitmap): Bitmap {
        val w = bitmap.width
        val h = bitmap.height
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        return cropToGarmentBounds(pixels, w, h) ?: bitmap
    }

    companion object {
        val NoOp: GarmentOnlyMaskRefiner = GarmentOnlyMaskRefiner(
            outfitPartSegmenter = null,
            faceLandmarkDetector = null,
            faceDetectorOverride = null,
        )

        private const val MAX_FACE_DETECTOR_DIM = 512
        private const val MAX_FACES = 3
        private const val MIN_FACE_CONFIDENCE = 0.42f
        private const val MAX_SKIN_DELTA_E_SQ = 360.0
        private const val CROP_ALPHA_THRESHOLD = 20
        private const val CROP_PADDING_FRACTION = 0.05f
        private const val MIN_ABSOLUTE_GARMENT_PIXELS = 32
        private const val MIN_GARMENT_FRACTION = 0.008f
    }
}

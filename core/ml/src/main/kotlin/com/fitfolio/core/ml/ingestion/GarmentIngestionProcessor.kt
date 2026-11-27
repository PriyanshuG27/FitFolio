package com.fitfolio.core.ml.ingestion

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import androidx.exifinterface.media.ExifInterface
import com.fitfolio.core.database.storage.CutoutPathValidator
import com.fitfolio.core.database.storage.StoragePaths
import com.fitfolio.core.ml.capture.CameraTempFileHelper
import com.fitfolio.core.ml.color.CielabColorExtractor
import com.fitfolio.core.ml.segmentation.ForegroundSegmenter
import com.fitfolio.core.model.CategoryDefault
import com.fitfolio.core.model.CategoryDefaults
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Layer 1 sequential ingestion pipeline enforcing:
 * - Single `Mutex` guard (never holds multiple vision sessions or high-res bitmaps in RAM).
 * - Bounds decode + downscaling to `<= 1024 px` max dimension before segmentation.
 * - Stream-based EXIF orientation baking followed by fresh pixel-only WebP compression
 *   so all EXIF GPS/device/timestamp tags are completely stripped.
 * - Deterministic `Bitmap.recycle()` + immediate `camera_temp/` cleanup in `finally`.
 */
class GarmentIngestionProcessor(
    private val context: Context,
    private val storagePaths: StoragePaths,
    private val foregroundSegmenter: ForegroundSegmenter,
    private val cameraTempFileHelper: CameraTempFileHelper,
    private val clockMs: () -> Long = System::currentTimeMillis,
) {
    private val pipelineMutex = Mutex()
    private val defaultPreset: CategoryDefault =
        CategoryDefaults.findBySubCategory(DEFAULT_SUBCATEGORY) ?: CategoryDefaults.all.first()

    suspend fun processImage(
        sourceUri: Uri,
        garmentId: String = generateSafeGarmentId(),
    ): IngestionResult = pipelineMutex.withLock {
        withContext(Dispatchers.IO) {
            storagePaths.ensureDirectories()
            var destinationFile: File? = null
            var uprightBitmap: Bitmap? = null
            var segmentedBitmap: Bitmap? = null
            try {
                val safeCutoutName = CutoutPathValidator.validateRelativeCutoutName(
                    rawPath = "$garmentId.webp",
                    allowEmpty = false,
                )
                val targetFile = CutoutPathValidator.resolveCutoutFile(
                    cutoutsDir = storagePaths.cutoutsDir,
                    relativeName = safeCutoutName,
                )
                destinationFile = targetFile

                uprightBitmap = decodeScaledUprightBitmap(sourceUri)
                segmentedBitmap = foregroundSegmenter.segmentForeground(uprightBitmap)
                    ?: throw GarmentIngestionException("Unable to isolate garment subject from image")

                val width = segmentedBitmap.width
                val height = segmentedBitmap.height
                val pixels = IntArray(width * height)
                segmentedBitmap.getPixels(pixels, 0, width, 0, 0, width, height)

                val colorSummary = CielabColorExtractor.extractColors(pixels, width, height)

                writeStrippedWebp(segmentedBitmap, targetFile)

                IngestionResult(
                    garmentId = garmentId,
                    imageCutoutPath = safeCutoutName,
                    primaryColor = colorSummary.primaryColor,
                    secondaryColor = colorSummary.secondaryColor,
                    top3ColorCandidates = colorSummary.top3Candidates,
                    lightnessTier = colorSummary.lightnessTier,
                    suggestedPreset = defaultPreset,
                )
            } catch (e: GarmentIngestionException) {
                destinationFile?.delete()
                throw e
            } catch (e: SecurityException) {
                destinationFile?.delete()
                throw e
            } catch (e: IllegalArgumentException) {
                destinationFile?.delete()
                throw e
            } catch (e: Throwable) {
                destinationFile?.delete()
                throw GarmentIngestionException("Garment ingestion failed", e)
            } finally {
                if (segmentedBitmap != null && segmentedBitmap !== uprightBitmap) {
                    segmentedBitmap.recycle()
                }
                uprightBitmap?.recycle()
                cameraTempFileHelper.deleteIfOwnedTempUri(context, sourceUri)
                cameraTempFileHelper.cleanupStaleTempFiles(nowEpochMs = clockMs())
            }
        }
    }

    suspend fun processBatch(sourceUris: List<Uri>): List<Result<IngestionResult>> {
        val results = ArrayList<Result<IngestionResult>>(sourceUris.size)
        for (uri in sourceUris) {
            results.add(runCatching { processImage(uri) })
        }
        return results
    }

    /**
     * Deletes an unsaved cutout file when the user cancels out of the ingestion confirmation sheet.
     */
    suspend fun discardCutout(imageCutoutPath: String) {
        if (imageCutoutPath.isBlank()) return
        withContext(Dispatchers.IO) {
            val file = runCatching {
                CutoutPathValidator.resolveCutoutFile(storagePaths.cutoutsDir, imageCutoutPath)
            }.getOrNull()
            if (file != null && file.exists()) {
                file.delete()
            }
        }
    }

    private fun decodeScaledUprightBitmap(sourceUri: Uri): Bitmap {
        val orientation = readExifOrientation(sourceUri)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        openUriStream(sourceUri).use { stream ->
            BitmapFactory.decodeStream(stream, null, bounds)
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            throw GarmentIngestionException("Invalid or unreadable image dimensions")
        }

        val sampleSize = computePowerOfTwoSampleSize(
            width = bounds.outWidth,
            height = bounds.outHeight,
            maxDimension = MAX_DIMENSION_PX,
        )
        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
            inMutable = false
        }
        var workingBitmap: Bitmap? = openUriStream(sourceUri).use { stream ->
            BitmapFactory.decodeStream(stream, null, decodeOpts)
        } ?: throw GarmentIngestionException("Failed to decode garment image")

        return try {
            val decoded = workingBitmap!!
            val maxDecoded = max(decoded.width, decoded.height)
            if (maxDecoded > MAX_DIMENSION_PX) {
                val scale = MAX_DIMENSION_PX.toFloat() / maxDecoded.toFloat()
                val targetW = max(1, (decoded.width * scale).roundToInt())
                val targetH = max(1, (decoded.height * scale).roundToInt())
                val downscaled = Bitmap.createScaledBitmap(decoded, targetW, targetH, true)
                if (downscaled !== decoded) {
                    decoded.recycle()
                    workingBitmap = downscaled
                }
            }

            val oriented = applyExifOrientation(workingBitmap!!, orientation)
            workingBitmap = null
            oriented
        } finally {
            workingBitmap?.recycle()
        }
    }

    private fun readExifOrientation(sourceUri: Uri): Int =
        runCatching {
            openUriStream(sourceUri).use { stream ->
                ExifInterface(stream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL,
                )
            }
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

    private fun openUriStream(uri: Uri) =
        context.contentResolver.openInputStream(uri)
            ?: throw GarmentIngestionException("Unable to open image stream")

    private fun applyExifOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.postScale(-1f, 1f)
            }
            else -> return bitmap
        }

        val transformed = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        if (transformed !== bitmap) {
            bitmap.recycle()
        }
        return transformed
    }

    private fun writeStrippedWebp(bitmap: Bitmap, destinationFile: java.io.File) {
        val format = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Bitmap.CompressFormat.WEBP_LOSSY
        } else {
            @Suppress("DEPRECATION")
            Bitmap.CompressFormat.WEBP
        }
        FileOutputStream(destinationFile).use { out ->
            val ok = bitmap.compress(format, WEBP_QUALITY, out)
            if (!ok) {
                throw GarmentIngestionException("Failed to compress cutout to WebP")
            }
            out.fd.sync()
        }
    }

    private fun computePowerOfTwoSampleSize(width: Int, height: Int, maxDimension: Int): Int {
        var sampleSize = 1
        var currentMax = max(width, height)
        while (currentMax / 2 >= maxDimension) {
            currentMax /= 2
            sampleSize *= 2
        }
        return sampleSize
    }

    companion object {
        const val MAX_DIMENSION_PX = 1024
        const val WEBP_QUALITY = 88
        private const val DEFAULT_SUBCATEGORY = "Solid Crewneck Tee"

        fun generateSafeGarmentId(): String =
            "g_${UUID.randomUUID().toString().replace("-", "")}"
    }
}

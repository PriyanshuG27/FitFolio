package com.fitfolio.core.ml.capture

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Shared RAM-only URI decoder that downscales bitmaps to `<= maxDimensionPx` and bakes
 * stream EXIF orientation upright without copying source metadata or writing any files.
 */
internal object BitmapExifDecoder {
    const val DEFAULT_MAX_DIMENSION_PX = 1024

    fun decodeScaledUprightBitmap(
        context: Context,
        sourceUri: Uri,
        maxDimensionPx: Int = DEFAULT_MAX_DIMENSION_PX,
        onError: (String) -> RuntimeException = { IllegalStateException(it) },
    ): Bitmap {
        val orientation = readExifOrientation(context, sourceUri, onError)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        openUriStream(context, sourceUri, onError).use { stream ->
            BitmapFactory.decodeStream(stream, null, bounds)
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            throw onError("Invalid or unreadable image dimensions")
        }

        val sampleSize = computePowerOfTwoSampleSize(
            width = bounds.outWidth,
            height = bounds.outHeight,
            maxDimension = maxDimensionPx,
        )
        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
            inMutable = false
        }
        var workingBitmap: Bitmap = openUriStream(context, sourceUri, onError).use { stream ->
            BitmapFactory.decodeStream(stream, null, decodeOpts)
        } ?: throw onError("Failed to decode image stream")

        var handedOff = false
        return try {
            val maxDecoded = max(workingBitmap.width, workingBitmap.height)
            if (maxDecoded > maxDimensionPx) {
                val scale = maxDimensionPx.toFloat() / maxDecoded.toFloat()
                val targetW = max(1, (workingBitmap.width * scale).roundToInt())
                val targetH = max(1, (workingBitmap.height * scale).roundToInt())
                val downscaled = Bitmap.createScaledBitmap(workingBitmap, targetW, targetH, true)
                if (downscaled !== workingBitmap) {
                    workingBitmap.recycle()
                    workingBitmap = downscaled
                }
            }

            val oriented = applyExifOrientation(workingBitmap, orientation)
            handedOff = true
            oriented
        } finally {
            if (!handedOff && !workingBitmap.isRecycled) {
                workingBitmap.recycle()
            }
        }
    }

    private fun readExifOrientation(
        context: Context,
        sourceUri: Uri,
        onError: (String) -> RuntimeException,
    ): Int = runCatching {
        openUriStream(context, sourceUri, onError).use { stream ->
            ExifInterface(stream).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL,
            )
        }
    }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

    private fun openUriStream(
        context: Context,
        uri: Uri,
        onError: (String) -> RuntimeException,
    ) = context.contentResolver.openInputStream(uri)
        ?: throw onError("Unable to open image stream")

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

    private fun computePowerOfTwoSampleSize(width: Int, height: Int, maxDimension: Int): Int {
        var sampleSize = 1
        var currentMax = max(width, height)
        while (currentMax / 2 >= maxDimension) {
            currentMax /= 2
            sampleSize *= 2
        }
        return sampleSize
    }
}

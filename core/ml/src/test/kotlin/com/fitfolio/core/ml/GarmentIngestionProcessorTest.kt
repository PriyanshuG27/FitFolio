package com.fitfolio.core.ml

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import androidx.test.core.app.ApplicationProvider
import com.fitfolio.core.database.storage.StoragePaths
import com.fitfolio.core.ml.capture.CameraTempFileHelper
import com.fitfolio.core.ml.ingestion.GarmentIngestionException
import com.fitfolio.core.ml.ingestion.GarmentIngestionProcessor
import com.fitfolio.core.ml.segmentation.ForegroundSegmenter
import com.fitfolio.core.model.CategoryDefaults
import com.fitfolio.core.model.ColorBucket
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class GarmentIngestionProcessorTest {

    private lateinit var context: Context
    private lateinit var storagePaths: StoragePaths
    private lateinit var tempHelper: CameraTempFileHelper

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        storagePaths = StoragePaths.fromContext(context, databaseName = "ml_test.db")
            .apply { ensureDirectories() }
        tempHelper = CameraTempFileHelper(storagePaths)
    }

    private fun createJpegWithExif(
        targetFile: File,
        width: Int,
        height: Int,
        topColor: Int,
        bottomColor: Int = topColor,
        orientation: Int = ExifInterface.ORIENTATION_NORMAL,
    ) {
        targetFile.parentFile?.mkdirs()
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(topColor)
        if (bottomColor != topColor) {
            val paint = android.graphics.Paint().apply { color = bottomColor }
            canvas.drawRect(0f, height * 0.72f, width.toFloat(), height.toFloat(), paint)
        }
        FileOutputStream(targetFile).use { out ->
            bmp.compress(Bitmap.CompressFormat.JPEG, 95, out)
        }
        bmp.recycle()

        val exif = ExifInterface(targetFile.absolutePath)
        exif.setAttribute(ExifInterface.TAG_MAKE, "FitTestCam")
        exif.setAttribute(ExifInterface.TAG_MODEL, "TestDevice9")
        exif.setAttribute(ExifInterface.TAG_GPS_LATITUDE, "37/1,46/1,30/1")
        exif.setAttribute(ExifInterface.TAG_GPS_LATITUDE_REF, "N")
        exif.setAttribute(ExifInterface.TAG_GPS_LONGITUDE, "122/1,25/1,10/1")
        exif.setAttribute(ExifInterface.TAG_GPS_LONGITUDE_REF, "W")
        exif.setAttribute(ExifInterface.TAG_ORIENTATION, orientation.toString())
        exif.saveAttributes()
    }

    private class RecordingSegmenter(
        private val delayMs: Long = 0L,
        private val returnNull: Boolean = false,
    ) : ForegroundSegmenter {
        val activeCount = AtomicInteger(0)
        val maxConcurrent = AtomicInteger(0)
        val observedDimensions = mutableListOf<Pair<Int, Int>>()

        override suspend fun segmentForeground(sourceBitmap: Bitmap): Bitmap? {
            val active = activeCount.incrementAndGet()
            maxConcurrent.updateAndGet { prev -> maxOf(prev, active) }
            try {
                observedDimensions.add(sourceBitmap.width to sourceBitmap.height)
                if (delayMs > 0L) delay(delayMs)
                if (returnNull) return null
                // Return an alpha-masked copy so transparent edge pixels are ignored
                val out = Bitmap.createBitmap(sourceBitmap.width, sourceBitmap.height, Bitmap.Config.ARGB_8888)
                val w = sourceBitmap.width
                val h = sourceBitmap.height
                val pixels = IntArray(w * h)
                sourceBitmap.getPixels(pixels, 0, w, 0, 0, w, h)
                for (y in 0 until h) {
                    for (x in 0 until w) {
                        val onBorder = x < 3 || y < 3 || x >= w - 3 || y >= h - 3
                        if (onBorder) {
                            pixels[y * w + x] = Color.TRANSPARENT
                        }
                    }
                }
                out.setPixels(pixels, 0, w, 0, 0, w, h)
                return out
            } finally {
                activeCount.decrementAndGet()
            }
        }
    }

    @Test
    fun `exifStrippingAndColorSnap`() = runBlocking {
        val tempInput = File(storagePaths.cameraTempDir, "capture_test.jpg")
        createJpegWithExif(
            targetFile = tempInput,
            width = 2048,
            height = 1024,
            topColor = Color.rgb(0xF4, 0xF4, 0xF4),
            bottomColor = Color.rgb(0x1B, 0x2A, 0x4A),
            orientation = ExifInterface.ORIENTATION_ROTATE_90,
        )
        val beforeExif = ExifInterface(tempInput.absolutePath)
        assertEquals("FitTestCam", beforeExif.getAttribute(ExifInterface.TAG_MAKE))
        assertEquals("37/1,46/1,30/1", beforeExif.getAttribute(ExifInterface.TAG_GPS_LATITUDE))

        val segmenter = RecordingSegmenter()
        val processor = GarmentIngestionProcessor(context, storagePaths, segmenter, tempHelper)

        val result = processor.processImage(Uri.fromFile(tempInput), garmentId = "g_test_1")

        // Scaled <= 1024px and rotated upright (2048x1024 rotated 90 deg -> 512x1024)
        val (segW, segH) = segmenter.observedDimensions.single()
        assertTrue("Expected max dimension <= 1024, got ${segW}x$segH", maxOf(segW, segH) <= 1024)
        assertTrue("Expected upright portrait after 90-deg EXIF rotation, got ${segW}x$segH", segH > segW)

        // Saved cutout exists in private cutoutsDir with zero EXIF GPS/device/orientation tags
        val savedCutout = File(storagePaths.cutoutsDir, result.imageCutoutPath)
        assertTrue(savedCutout.exists())
        val afterExif = savedCutout.inputStream().use { stream -> ExifInterface(stream) }
        assertNull(afterExif.getAttribute(ExifInterface.TAG_GPS_LATITUDE))
        assertNull(afterExif.getAttribute(ExifInterface.TAG_GPS_LONGITUDE))
        assertNull(afterExif.getAttribute(ExifInterface.TAG_MAKE))
        assertNull(afterExif.getAttribute(ExifInterface.TAG_MODEL))

        // Camera temp source file was deleted in finally
        assertFalse(tempInput.exists())

        // Color extraction & draft garment mapping
        assertEquals(ColorBucket.WHITE, result.primaryColor)
        assertEquals(ColorBucket.NAVY, result.secondaryColor)
        assertEquals(3, result.top3ColorCandidates.size)
        val hoodiePreset = CategoryDefaults.findBySubCategory("Hoodie")!!
        val draft = result.toDraftGarment(preset = hoodiePreset, stockCount = 25, nowEpochMs = 9_999L)
        assertEquals(10, draft.stockCount)
        assertEquals("Hoodie", draft.subCategory)

        // Discard deletes unsaved cutout
        processor.discardCutout(result.imageCutoutPath)
        assertFalse(savedCutout.exists())
    }

    @Test
    fun `mutexSequentialAndCleanup`() = runBlocking {
        val outsideKeep = File(storagePaths.cutoutsDir, "keep_me.webp").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        tempHelper.deleteIfOwnedTempUri(context, Uri.fromFile(outsideKeep))
        assertTrue("Must never delete non-camera_temp files", outsideKeep.exists())

        val input1 = File(storagePaths.cameraTempDir, "c1.jpg")
        val input2 = File(storagePaths.cameraTempDir, "c2.jpg")
        createJpegWithExif(input1, 128, 128, Color.rgb(0x14, 0x14, 0x14))
        createJpegWithExif(input2, 128, 128, Color.rgb(0x55, 0x6B, 0x2F))

        val segmenter = RecordingSegmenter(delayMs = 40L)
        val processor = GarmentIngestionProcessor(context, storagePaths, segmenter, tempHelper)

        val job1 = async { processor.processImage(Uri.fromFile(input1), garmentId = "g_seq_1") }
        val job2 = async { processor.processImage(Uri.fromFile(input2), garmentId = "g_seq_2") }
        val results = awaitAll(job1, job2)

        assertEquals(1, segmenter.maxConcurrent.get())
        assertEquals(ColorBucket.BLACK, results[0].primaryColor)
        assertEquals(ColorBucket.OLIVE, results[1].primaryColor)
        assertFalse(input1.exists())
        assertFalse(input2.exists())

        // Null segmentation fails cleanly and still cleans temp file
        val failInput = File(storagePaths.cameraTempDir, "c_fail.jpg")
        createJpegWithExif(failInput, 128, 128, Color.rgb(0x14, 0x14, 0x14))
        val failingProcessor = GarmentIngestionProcessor(
            context,
            storagePaths,
            RecordingSegmenter(returnNull = true),
            tempHelper,
        )
        try {
            failingProcessor.processImage(Uri.fromFile(failInput), garmentId = "g_fail")
            fail("Expected GarmentIngestionException")
        } catch (_: GarmentIngestionException) {
            // expected
        }
        assertFalse(failInput.exists())
        assertFalse(File(storagePaths.cutoutsDir, "g_fail.webp").exists())

        // Invalid garmentId still cleans up owned camera_temp source in finally
        val badIdInput = File(storagePaths.cameraTempDir, "c_bad_id.jpg")
        createJpegWithExif(badIdInput, 64, 64, Color.rgb(0x14, 0x14, 0x14))
        try {
            processor.processImage(Uri.fromFile(badIdInput), garmentId = "../evil")
            fail("Expected IllegalArgumentException for unsafe garmentId")
        } catch (_: IllegalArgumentException) {
            // expected
        }
        assertFalse(badIdInput.exists())
    }
}

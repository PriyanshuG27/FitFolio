package com.fitfolio.core.ml

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.fitfolio.core.database.storage.StoragePaths
import com.fitfolio.core.ml.capture.CameraTempFileHelper
import com.fitfolio.core.ml.face.CielabFaceSkinAnalyzer
import com.fitfolio.core.ml.face.EphemeralFaceScanProcessor
import com.fitfolio.core.ml.face.FaceLandmarkDetector
import com.fitfolio.core.ml.face.FaceScanOutcome
import com.fitfolio.core.ml.face.NormalizedFaceLandmark
import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.ColorProfileSource
import com.fitfolio.core.model.SkinDepth
import com.fitfolio.core.model.Undertone
import com.fitfolio.core.model.ValueContrast
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FaceUndertoneAndEphemeralScanTest {

    private lateinit var context: Context
    private lateinit var storagePaths: StoragePaths
    private lateinit var tempHelper: CameraTempFileHelper

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        storagePaths = StoragePaths.fromContext(context, databaseName = "face_test.db").apply {
            filesDir.deleteRecursively()
            cameraTempDir.deleteRecursively()
            ensureDirectories()
        }
        tempHelper = CameraTempFileHelper(storagePaths)
    }

    /**
     * Builds a canonical 478-landmark layout inside `[0f, 1f]` matching MediaPipe FaceLandmarker
     * face regions (forehead, left/right upper malar cheeks, eyes, eyebrows, lips, and hairline).
     */
    private fun buildSynthetic478Landmarks(): List<NormalizedFaceLandmark> {
        val list = MutableList(478) { NormalizedFaceLandmark(0.50f, 0.50f, 0f) }

        fun set(idx: Int, x: Float, y: Float) {
            list[idx] = NormalizedFaceLandmark(x, y, 0f)
        }

        // Forehead polygon [10, 338, 297, 337, 151, 108, 67, 109] -> x in [0.36..0.64], y in [0.22..0.34]
        set(10, 0.50f, 0.22f)
        set(109, 0.40f, 0.23f)
        set(67, 0.36f, 0.27f)
        set(108, 0.42f, 0.33f)
        set(151, 0.50f, 0.34f)
        set(337, 0.58f, 0.33f)
        set(297, 0.64f, 0.27f)
        set(338, 0.60f, 0.23f)

        // Left eyebrow [70, 63, 105, 66, 107, 55, 65, 52, 53, 46] -> y ~ 0.37
        listOf(70, 63, 105, 66, 107, 55, 65, 52, 53, 46).forEachIndexed { i, idx ->
            set(idx, 0.28f + i * 0.015f, 0.37f)
        }
        // Right eyebrow [300, 293, 334, 296, 336, 285, 295, 282, 283, 276] -> y ~ 0.37
        listOf(300, 293, 334, 296, 336, 285, 295, 282, 283, 276).forEachIndexed { i, idx ->
            set(idx, 0.56f + i * 0.015f, 0.37f)
        }

        // Left eye exclusion [33..246] -> x in [0.31..0.42], y in [0.41..0.46]
        val leftEye = intArrayOf(33, 7, 163, 144, 145, 153, 154, 155, 133, 173, 157, 158, 159, 160, 161, 246)
        leftEye.forEachIndexed { i, idx ->
            val angle = (2.0 * Math.PI * i) / leftEye.size
            set(idx, (0.365 + 0.045 * Math.cos(angle)).toFloat(), (0.435 + 0.022 * Math.sin(angle)).toFloat())
        }
        // Right eye exclusion -> x in [0.58..0.69], y in [0.41..0.46]
        val rightEye = intArrayOf(362, 382, 381, 380, 374, 373, 390, 249, 263, 466, 388, 387, 386, 385, 384, 398)
        rightEye.forEachIndexed { i, idx ->
            val angle = (2.0 * Math.PI * i) / rightEye.size
            set(idx, (0.635 + 0.045 * Math.cos(angle)).toFloat(), (0.435 + 0.022 * Math.sin(angle)).toFloat())
        }

        // Left cheek malar polygon [117, 118, 119, 100, 101, 50, 123] -> x in [0.27..0.43], y in [0.49..0.60]
        set(117, 0.27f, 0.50f)
        set(118, 0.33f, 0.49f)
        set(119, 0.40f, 0.49f)
        set(100, 0.43f, 0.54f)
        set(101, 0.40f, 0.59f)
        set(50, 0.32f, 0.60f)
        set(123, 0.27f, 0.56f)

        // Right cheek malar polygon [346, 347, 348, 329, 330, 280, 352] -> x in [0.57..0.73], y in [0.49..0.60]
        set(346, 0.73f, 0.50f)
        set(347, 0.67f, 0.49f)
        set(348, 0.60f, 0.49f)
        set(329, 0.57f, 0.54f)
        set(330, 0.60f, 0.59f)
        set(280, 0.68f, 0.60f)
        set(352, 0.73f, 0.56f)

        // Lips exclusion -> x in [0.42..0.58], y in [0.68..0.76]
        val lips = intArrayOf(61, 146, 91, 181, 84, 17, 314, 405, 321, 375, 291, 409, 270, 269, 267, 0, 37, 39, 40, 185)
        lips.forEachIndexed { i, idx ->
            val angle = (2.0 * Math.PI * i) / lips.size
            set(idx, (0.50 + 0.08 * Math.cos(angle)).toFloat(), (0.72 + 0.03 * Math.sin(angle)).toFloat())
        }

        return list
    }

    private fun renderSyntheticFaceBitmap(
        width: Int = 240,
        height: Int = 240,
        skinColor: Int,
        hairAndBrowColor: Int,
        paintDistractors: Boolean = true,
    ): Bitmap {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(skinColor)

        val paint = Paint()
        // Hairline band (y in [0..0.20]) and eyebrow band (y in [0.35..0.39])
        paint.color = hairAndBrowColor
        canvas.drawRect(0f, 0f, width.toFloat(), height * 0.20f, paint)
        canvas.drawRect(width * 0.25f, height * 0.355f, width * 0.44f, height * 0.385f, paint)
        canvas.drawRect(width * 0.55f, height * 0.355f, width * 0.74f, height * 0.385f, paint)

        if (paintDistractors) {
            // Bright non-skin eyes, red lips, and dark lower beard zone to prove strict polygon exclusion
            paint.color = Color.rgb(15, 160, 240)
            canvas.drawRect(width * 0.31f, height * 0.41f, width * 0.42f, height * 0.46f, paint)
            canvas.drawRect(width * 0.58f, height * 0.41f, width * 0.69f, height * 0.46f, paint)
            paint.color = Color.rgb(210, 45, 70)
            canvas.drawRect(width * 0.41f, height * 0.67f, width * 0.59f, height * 0.77f, paint)
            paint.color = Color.rgb(18, 18, 18)
            canvas.drawRect(0f, height * 0.64f, width.toFloat(), height.toFloat(), paint)
        }
        return bmp
    }

    @Test
    fun `cielabAnalyzerExtractsSkinDepthUndertoneAndContrastAndIgnoresEyesLipsBeard`() {
        val landmarks = buildSynthetic478Landmarks()

        // 1. Fair cool rosy skin + dark hair -> LIGHT / COOL / HIGH contrast
        val fairCoolBmp = renderSyntheticFaceBitmap(
            skinColor = Color.rgb(235, 198, 194),
            hairAndBrowColor = Color.rgb(28, 24, 24),
        )
        val fairPixels = IntArray(fairCoolBmp.width * fairCoolBmp.height)
        fairCoolBmp.getPixels(fairPixels, 0, fairCoolBmp.width, 0, 0, fairCoolBmp.width, fairCoolBmp.height)
        fairCoolBmp.recycle()

        val fairRes = CielabFaceSkinAnalyzer.analyze(fairPixels, 240, 240, landmarks)
        assertNotNull(fairRes)
        assertEquals(SkinDepth.LIGHT, fairRes!!.profile.skinDepth)
        assertEquals(Undertone.COOL, fairRes.profile.undertone)
        assertEquals(ValueContrast.HIGH, fairRes.profile.valueContrast)
        assertEquals(20, fairRes.colorProfiles.size)
        assertTrue(fairRes.colorProfiles.all { it.source == ColorProfileSource.AUTO_SCAN })
        assertTrue(fairRes.colorProfiles.all { it.faceModifier in -0.8..0.8 })
        val byBucketFair = fairRes.colorProfiles.associateBy { it.colorBucket }
        assertTrue(byBucketFair.getValue(ColorBucket.WHITE).faceModifier > 0.0)

        // 2. Medium warm golden skin + light golden brown hair -> MEDIUM / WARM / LOW contrast
        val medWarmBmp = renderSyntheticFaceBitmap(
            skinColor = Color.rgb(194, 150, 108),
            hairAndBrowColor = Color.rgb(155, 120, 88),
        )
        val medPixels = IntArray(medWarmBmp.width * medWarmBmp.height)
        medWarmBmp.getPixels(medPixels, 0, medWarmBmp.width, 0, 0, medWarmBmp.width, medWarmBmp.height)
        medWarmBmp.recycle()

        val medRes = CielabFaceSkinAnalyzer.analyze(medPixels, 240, 240, landmarks)
        assertNotNull(medRes)
        assertEquals(SkinDepth.MEDIUM, medRes!!.profile.skinDepth)
        assertEquals(Undertone.WARM, medRes.profile.undertone)
        assertEquals(ValueContrast.LOW, medRes.profile.valueContrast)
        val byBucketWarm = medRes.colorProfiles.associateBy { it.colorBucket }
        assertTrue(byBucketWarm.getValue(ColorBucket.OLIVE).faceModifier > 0.0)
        assertTrue(byBucketWarm.getValue(ColorBucket.RUST_TERRACOTTA).faceModifier > 0.0)

        // 3. Deep cool skin -> DEEP / COOL
        val deepCoolBmp = renderSyntheticFaceBitmap(
            skinColor = Color.rgb(96, 68, 70),
            hairAndBrowColor = Color.rgb(18, 16, 18),
        )
        val deepPixels = IntArray(deepCoolBmp.width * deepCoolBmp.height)
        deepCoolBmp.getPixels(deepPixels, 0, deepCoolBmp.width, 0, 0, deepCoolBmp.width, deepCoolBmp.height)
        deepCoolBmp.recycle()

        val deepRes = CielabFaceSkinAnalyzer.analyze(deepPixels, 240, 240, landmarks)
        assertNotNull(deepRes)
        assertEquals(SkinDepth.DEEP, deepRes!!.profile.skinDepth)
        assertEquals(Undertone.COOL, deepRes.profile.undertone)

        // 4. Too few landmarks returns null cleanly
        assertNull(CielabFaceSkinAnalyzer.analyze(deepPixels, 240, 240, landmarks.take(100)))
    }

    @Test
    fun `ephemeralFaceScanDeletesTempFilesRecyclesBitmapAndWritesZeroFilesToFilesDir`() = runBlocking {
        val landmarks = buildSynthetic478Landmarks()
        val workingDetector = object : FaceLandmarkDetector {
            override fun isAvailable(): Boolean = true
            override suspend fun detectLandmarks(bitmap: Bitmap): List<NormalizedFaceLandmark> = landmarks
        }
        val processor = EphemeralFaceScanProcessor(context, tempHelper, workingDetector)

        // 1. Success via camera_temp JPEG URI: deletes temp file, writes zero files in filesDir/cutoutsDir
        val selfieFile = File(storagePaths.cameraTempDir, "selfie_capture.jpg")
        val srcBmp = renderSyntheticFaceBitmap(
            skinColor = Color.rgb(194, 150, 108),
            hairAndBrowColor = Color.rgb(32, 26, 22),
        )
        FileOutputStream(selfieFile).use { out -> srcBmp.compress(Bitmap.CompressFormat.JPEG, 95, out) }
        srcBmp.recycle()
        assertTrue(selfieFile.exists())

        val success = processor.processSelfieUri(Uri.fromFile(selfieFile))
        assertTrue(success is FaceScanOutcome.Success)
        assertFalse("Selfie temp file MUST be deleted in finally", selfieFile.exists())
        assertEquals(
            "Raw selfie must NEVER persist to filesDir",
            0,
            storagePaths.filesDir.walkTopDown().count { it.isFile },
        )
        assertEquals(
            "Raw selfie must NEVER persist to cutoutsDir",
            0,
            storagePaths.cutoutsDir.listFiles().orEmpty().size,
        )

        // 2. Direct Bitmap analysis recycles input Bitmap in finally
        val directBmp = renderSyntheticFaceBitmap(
            skinColor = Color.rgb(235, 198, 194),
            hairAndBrowColor = Color.rgb(25, 22, 22),
        )
        val directOutcome = processor.analyzeBitmapEphemerally(directBmp, recycleInput = true)
        assertTrue(directOutcome is FaceScanOutcome.Success)
        assertTrue("Direct selfie bitmap must be recycled in finally", directBmp.isRecycled)

        // 3. Error / throwing detector STILL deletes camera_temp file & recycles Bitmap in finally
        val failSelfie = File(storagePaths.cameraTempDir, "selfie_error.jpg")
        val tmp = renderSyntheticFaceBitmap(
            skinColor = Color.rgb(200, 160, 120),
            hairAndBrowColor = Color.rgb(30, 25, 25),
        )
        FileOutputStream(failSelfie).use { out -> tmp.compress(Bitmap.CompressFormat.JPEG, 95, out) }
        tmp.recycle()

        val throwingDetector = object : FaceLandmarkDetector {
            override fun isAvailable(): Boolean = true
            override suspend fun detectLandmarks(bitmap: Bitmap): List<NormalizedFaceLandmark> {
                throw IllegalStateException("Simulated MediaPipe failure")
            }
        }
        val failingProcessor = EphemeralFaceScanProcessor(context, tempHelper, throwingDetector)
        val errOutcome = failingProcessor.processSelfieUri(Uri.fromFile(failSelfie))
        assertTrue(errOutcome is FaceScanOutcome.Error)
        assertFalse("Temp selfie MUST be deleted even on detector error", failSelfie.exists())

        val directFailBmp = renderSyntheticFaceBitmap(
            skinColor = Color.rgb(200, 160, 120),
            hairAndBrowColor = Color.rgb(30, 25, 25),
        )
        val directErrOutcome = failingProcessor.analyzeBitmapEphemerally(directFailBmp, recycleInput = true)
        assertTrue(directErrOutcome is FaceScanOutcome.Error)
        assertTrue("Direct bitmap MUST be recycled even on error", directFailBmp.isRecycled)

        // 4. Missing face_landmarker.task returns ModelUnavailable AND cleans owned temp file
        val unavailFile = File(storagePaths.cameraTempDir, "selfie_unavail.jpg")
        unavailFile.parentFile?.mkdirs()
        unavailFile.writeBytes(byteArrayOf(1, 2, 3))
        val unavailDetector = object : FaceLandmarkDetector {
            override fun isAvailable(): Boolean = false
            override suspend fun detectLandmarks(bitmap: Bitmap): List<NormalizedFaceLandmark>? = null
        }
        val unavailProcessor = EphemeralFaceScanProcessor(context, tempHelper, unavailDetector)
        val unavailOutcome = unavailProcessor.processSelfieUri(Uri.fromFile(unavailFile))
        assertEquals(FaceScanOutcome.ModelUnavailable, unavailOutcome)
        assertFalse("Temp file MUST be deleted when model unavailable", unavailFile.exists())
        assertEquals(0, storagePaths.filesDir.walkTopDown().count { it.isFile })
    }
}

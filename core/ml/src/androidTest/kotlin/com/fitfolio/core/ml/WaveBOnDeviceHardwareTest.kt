package com.fitfolio.core.ml

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Build
import android.os.SystemClock
import android.util.Log
import androidx.test.core.app.ApplicationProvider
import com.fitfolio.core.database.storage.StoragePaths
import com.fitfolio.core.database.util.Float16Codec
import com.fitfolio.core.ml.audio.DefaultMoonshineSpeechAdapter
import com.fitfolio.core.ml.audio.HybridSpeechCaptureClient
import com.fitfolio.core.ml.audio.SpeechCaptureStatus
import com.fitfolio.core.ml.color.CielabColorExtractor
import com.fitfolio.core.ml.color.StudioLightingNormalizer
import com.fitfolio.core.ml.edgeai.AndroidAiCoreCapabilityProbe
import com.fitfolio.core.ml.edgeai.LiteRtLmGenAiClient
import com.fitfolio.core.ml.models.DefaultModelManager
import com.fitfolio.core.ml.models.ModelFileDownloader
import com.fitfolio.core.ml.neural.LiteRtVictorCompatibilityScorer
import com.fitfolio.core.ml.neural.LiteRtVictorHeadBackend
import com.fitfolio.core.ml.ocr.MlKitCareTagOcrClient
import com.fitfolio.core.ml.segmentation.LumenCutoutPostProcessor
import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.EdgeAiCapability
import com.fitfolio.core.model.FabricClass
import com.fitfolio.core.model.Garment
import com.fitfolio.core.model.GarmentEmbedding
import com.fitfolio.core.model.GarmentFit
import com.fitfolio.core.model.GarmentPattern
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.NeuralOutfitPrediction
import com.fitfolio.core.model.NeuralOutfitTuple
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.OutfitTransformerInput
import com.fitfolio.core.model.OutfitTransformerSlot
import com.fitfolio.core.model.WarmthTier
import com.google.ai.edge.litert.Accelerator
import com.google.ai.edge.litert.CompiledModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4
import java.io.File
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * On-device instrumentation benchmarks and hardware verification suite for Pixel 10a (`Tensor G4`).
 * Run via `:core:ml:connectedDebugAndroidTest` and inspect `logcat -s WaveBDeviceTest` / XML stdout.
 */
@RunWith(JUnit4::class)
class WaveBOnDeviceHardwareTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        val socModel = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Build.SOC_MODEL.orEmpty() else "n/a"
        logMetric(
            "device=${Build.MANUFACTURER} ${Build.MODEL} sdk=${Build.VERSION.SDK_INT} " +
                "abis=${Build.SUPPORTED_ABIS.joinToString()} hardware=${Build.HARDWARE} board=${Build.BOARD} socModel=$socModel",
        )
    }

    @Test
    fun d65StudioNormalization_benchmarkAndDeterminismOnDevice() {
        val bitmap512 = buildWarmTungstenGarmentBitmap(512)
        val bitmap1024 = buildWarmTungstenGarmentBitmap(1024)
        try {
            val pixels512Template = IntArray(512 * 512).also { bitmap512.getPixels(it, 0, 512, 0, 0, 512, 512) }
            val pixels1024Template = IntArray(1024 * 1024).also { bitmap1024.getPixels(it, 0, 1024, 0, 0, 1024, 1024) }

            // Determinism + correctness verification on 512x512 bitmap
            val outA = StudioLightingNormalizer.normalizeCutoutBitmap(bitmap512, inPlaceIfMutable = false)
            val outB = StudioLightingNormalizer.normalizeCutoutBitmap(bitmap512, inPlaceIfMutable = false)
            try {
                val outAPixels = IntArray(512 * 512).also { outA.getPixels(it, 0, 512, 0, 0, 512, 512) }
                val outBPixels = IntArray(512 * 512).also { outB.getPixels(it, 0, 512, 0, 0, 512, 512) }
                assertArrayEquals("D65 normalization must be bit-exact deterministic", outAPixels, outBPixels)

                for (i in pixels512Template.indices) {
                    assertEquals(
                        "Alpha byte must be preserved bit-for-bit at pixel $i",
                        (pixels512Template[i] ushr 24) and 0xFF,
                        (outAPixels[i] ushr 24) and 0xFF,
                    )
                }

                val highlightIdx = (512 * 3 / 4) * 512 + 256
                val beforePx = pixels512Template[highlightIdx]
                val afterPx = outAPixels[highlightIdx]
                val labBefore = CielabColorExtractor.rgbToLab(
                    ((beforePx ushr 16) and 0xFF).toDouble(),
                    ((beforePx ushr 8) and 0xFF).toDouble(),
                    (beforePx and 0xFF).toDouble(),
                )
                val labAfter = CielabColorExtractor.rgbToLab(
                    ((afterPx ushr 16) and 0xFF).toDouble(),
                    ((afterPx ushr 8) and 0xFF).toDouble(),
                    (afterPx and 0xFF).toDouble(),
                )
                assertTrue(
                    "Expected warm tungsten b* cast reduction toward D65 neutral: ${labBefore.b} -> ${labAfter.b}",
                    abs(labAfter.b) < abs(labBefore.b),
                )

                val checkPixels = pixels512Template.copyOf()
                val checkResult = StudioLightingNormalizer.normalizeCutoutPixelsInPlace(checkPixels, 512, 512)
                assertTrue("Expected illuminant adaptation on shaded warm tungsten cutout", checkResult.illuminantAdapted)
                assertTrue("Expected shadow lift on dynamic-range tungsten cutout", checkResult.shadowLiftApplied)
                logMetric(
                    "d65_check illuminantAdapted=${checkResult.illuminantAdapted} " +
                        "shadowLiftApplied=${checkResult.shadowLiftApplied} " +
                        "lmsGains=${checkResult.appliedLmsGains.joinToString(prefix = "[", postfix = "]") { fmt(it.toDouble()) }} " +
                        "bStar=${fmt(labBefore.b)}->${fmt(labAfter.b)}",
                )
            } finally {
                outA.recycle()
                outB.recycle()
            }

            // Warmup + 5 timed iterations on 512x512 (Bitmap API + in-place pixel API)
            repeat(2) {
                StudioLightingNormalizer.normalizeCutoutBitmap(bitmap512, inPlaceIfMutable = false).recycle()
                StudioLightingNormalizer.normalizeCutoutPixelsInPlace(pixels512Template.copyOf(), 512, 512)
            }

            val bitmap512TimesMs = DoubleArray(BENCH_ITERATIONS)
            val inPlace512TimesMs = DoubleArray(BENCH_ITERATIONS)
            for (iter in 0 until BENCH_ITERATIONS) {
                val bmpStartNs = SystemClock.elapsedRealtimeNanos()
                val normalized = StudioLightingNormalizer.normalizeCutoutBitmap(bitmap512, inPlaceIfMutable = false)
                val bmpEndNs = SystemClock.elapsedRealtimeNanos()
                normalized.recycle()
                bitmap512TimesMs[iter] = (bmpEndNs - bmpStartNs) / 1_000_000.0

                val buf = pixels512Template.copyOf()
                val pxStartNs = SystemClock.elapsedRealtimeNanos()
                StudioLightingNormalizer.normalizeCutoutPixelsInPlace(buf, 512, 512)
                val pxEndNs = SystemClock.elapsedRealtimeNanos()
                inPlace512TimesMs[iter] = (pxEndNs - pxStartNs) / 1_000_000.0
            }

            // Warmup + 5 timed iterations on 1024x1024 (Bitmap API + in-place pixel API)
            repeat(2) {
                StudioLightingNormalizer.normalizeCutoutBitmap(bitmap1024, inPlaceIfMutable = false).recycle()
                StudioLightingNormalizer.normalizeCutoutPixelsInPlace(pixels1024Template.copyOf(), 1024, 1024)
            }

            val bitmap1024TimesMs = DoubleArray(BENCH_ITERATIONS)
            val inPlace1024TimesMs = DoubleArray(BENCH_ITERATIONS)
            for (iter in 0 until BENCH_ITERATIONS) {
                val bmpStartNs = SystemClock.elapsedRealtimeNanos()
                val normalized = StudioLightingNormalizer.normalizeCutoutBitmap(bitmap1024, inPlaceIfMutable = false)
                val bmpEndNs = SystemClock.elapsedRealtimeNanos()
                normalized.recycle()
                bitmap1024TimesMs[iter] = (bmpEndNs - bmpStartNs) / 1_000_000.0

                val buf = pixels1024Template.copyOf()
                val pxStartNs = SystemClock.elapsedRealtimeNanos()
                StudioLightingNormalizer.normalizeCutoutPixelsInPlace(buf, 1024, 1024)
                val pxEndNs = SystemClock.elapsedRealtimeNanos()
                inPlace1024TimesMs[iter] = (pxEndNs - pxStartNs) / 1_000_000.0
            }

            val avgBitmap512Ms = bitmap512TimesMs.average()
            val avgInPlace512Ms = inPlace512TimesMs.average()
            val avgBitmap1024Ms = bitmap1024TimesMs.average()
            val avgInPlace1024Ms = inPlace1024TimesMs.average()

            logMetric(
                "d65_benchmark " +
                    "512x512_bitmap_avg_ms=${fmt(avgBitmap512Ms)} (runs=${bitmap512TimesMs.joinToString(",") { fmt(it) }}) " +
                    "512x512_inplace_avg_ms=${fmt(avgInPlace512Ms)} " +
                    "1024x1024_bitmap_avg_ms=${fmt(avgBitmap1024Ms)} (runs=${bitmap1024TimesMs.joinToString(",") { fmt(it) }}) " +
                    "1024x1024_inplace_avg_ms=${fmt(avgInPlace1024Ms)}",
            )

            assertTrue(
                "Expected < 15.0 ms avg on 512x512 StudioLightingNormalizer, got ${fmt(avgBitmap512Ms)} ms",
                avgBitmap512Ms < 15.0,
            )
            assertTrue(
                "Expected < 15.0 ms avg in-place on 512x512, got ${fmt(avgInPlace512Ms)} ms",
                avgInPlace512Ms < 15.0,
            )
        } finally {
            bitmap512.recycle()
            bitmap1024.recycle()
        }
    }

    @Test
    fun lumenPostProcessor_softAlphaAndSpillOnDevice() {
        // Verify analytical smoothstep ramp contract (0..20 -> 0, 20..56 -> smoothstep, 56..255 -> linear)
        assertEquals(0, LumenCutoutPostProcessor.softAlphaRamp(0))
        assertEquals(0, LumenCutoutPostProcessor.softAlphaRamp(20))
        val smoothMid = LumenCutoutPostProcessor.softAlphaRamp(38)
        assertTrue("Expected smoothstep midpoint in 24..32 for rawAlpha=38, got $smoothMid", smoothMid in 24..32)
        assertEquals(56, LumenCutoutPostProcessor.softAlphaRamp(56))
        assertEquals(128, LumenCutoutPostProcessor.softAlphaRamp(128))
        assertEquals(255, LumenCutoutPostProcessor.softAlphaRamp(255))

        val side = 1024
        val count = side * side
        val srcPixels = IntArray(count)
        val quantizedMask = ByteArray(count)
        val rawAlphas = IntArray(count)

        val bgGreen = 0xFF00E000.toInt()
        val mixedEdge = 0xFF009090.toInt() // 50% green spill + 50% blue foreground
        val fgBlue = 0xFF1030E0.toInt()

        for (y in 0 until side) {
            val rowOffset = y * side
            for (x in 0 until side) {
                val idx = rowOffset + x
                val inside256 = x in 256 until 768 && y in 256 until 768
                val softRing = inside256 && (x == 256 || x == 767 || y == 256 || y == 767)
                val linearSpillRing = inside256 && !softRing && (x == 257 || x == 766 || y == 257 || y == 766)
                when {
                    !inside256 -> {
                        srcPixels[idx] = bgGreen
                        quantizedMask[idx] = (-128).toByte() // rawAlpha = 0
                        rawAlphas[idx] = 0
                    }
                    softRing -> {
                        srcPixels[idx] = mixedEdge
                        quantizedMask[idx] = (-90).toByte() // (38/256)*255 ~= 38
                        rawAlphas[idx] = 38
                    }
                    linearSpillRing -> {
                        srcPixels[idx] = mixedEdge
                        quantizedMask[idx] = 0.toByte() // (128/256)*255 ~= 128
                        rawAlphas[idx] = 128
                    }
                    else -> {
                        srcPixels[idx] = fgBlue
                        quantizedMask[idx] = 127.toByte() // (255/256)*255 ~= 254
                        rawAlphas[idx] = 254
                    }
                }
            }
        }

        val srcBitmap = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888).apply {
            setPixels(srcPixels, 0, side, 0, 0, side, side)
        }
        try {
            // Warmup
            repeat(2) {
                LumenCutoutPostProcessor.applyInt8MaskToBitmap(srcBitmap, quantizedMask, side)?.recycle()
            }

            // Benchmark full 1024x1024 applyInt8MaskToBitmap (bilinear mask decode + softAlphaRamp + spill decontamination)
            val fullPipelineTimesMs = DoubleArray(BENCH_ITERATIONS)
            var lastOutBitmap: Bitmap? = null
            for (iter in 0 until BENCH_ITERATIONS) {
                lastOutBitmap?.recycle()
                val startNs = SystemClock.elapsedRealtimeNanos()
                lastOutBitmap = LumenCutoutPostProcessor.applyInt8MaskToBitmap(srcBitmap, quantizedMask, side)
                val endNs = SystemClock.elapsedRealtimeNanos()
                fullPipelineTimesMs[iter] = (endNs - startNs) / 1_000_000.0
                assertNotNull("applyInt8MaskToBitmap returned null at iter $iter", lastOutBitmap)
            }

            val outBitmap = lastOutBitmap!!
            try {
                val bgOut = outBitmap.getPixel(254, 512)
                val softOut = outBitmap.getPixel(256, 512)
                val linearEdgeOut = outBitmap.getPixel(257, 512)
                val solidOut = outBitmap.getPixel(512, 512)

                assertEquals("Background alpha must be 0", 0, Color.alpha(bgOut))
                val softAlpha = Color.alpha(softOut)
                assertTrue(
                    "Soft smoothstep boundary alpha should be translucent in 20..55, got $softAlpha",
                    softAlpha in 20..55,
                )
                val linearEdgeAlpha = Color.alpha(linearEdgeOut)
                assertTrue(
                    "Linear edge alpha should be near 128, got $linearEdgeAlpha",
                    linearEdgeAlpha in 125..130,
                )
                val edgeG = Color.green(linearEdgeOut)
                val edgeB = Color.blue(linearEdgeOut)
                assertTrue(
                    "Expected green background spill reduction below 0x90 (144), got $edgeG",
                    edgeG < 80,
                )
                assertTrue(
                    "Expected blue foreground restoration above 0x90 (144), got $edgeB",
                    edgeB > 180,
                )
                assertEquals("Solid interior alpha should stay >= 254", 254, Color.alpha(solidOut))
                assertEquals("Solid interior blue should remain untouched", 0xE0, Color.blue(solidOut))

                // Also benchmark direct 1024x1024 RGBA buffer softAlphaRamp + decontaminateBoundarySpill
                val rgbaOut = IntArray(count)
                repeat(2) {
                    applyRgbaRampAndSpill(srcPixels, rawAlphas, rgbaOut, side, side)
                }
                val rgbaTimesMs = DoubleArray(BENCH_ITERATIONS)
                for (iter in 0 until BENCH_ITERATIONS) {
                    val startNs = SystemClock.elapsedRealtimeNanos()
                    applyRgbaRampAndSpill(srcPixels, rawAlphas, rgbaOut, side, side)
                    val endNs = SystemClock.elapsedRealtimeNanos()
                    rgbaTimesMs[iter] = (endNs - startNs) / 1_000_000.0
                }
                val directEdgePx = rgbaOut[512 * side + 257]
                val directEdgeG = (directEdgePx ushr 8) and 0xFF
                val directEdgeB = directEdgePx and 0xFF
                assertTrue("Direct RGBA spill pass should reduce green spill (<80), got $directEdgeG", directEdgeG < 80)
                assertTrue("Direct RGBA spill pass should boost blue (>180), got $directEdgeB", directEdgeB > 180)

                logMetric(
                    "lumen_1024x1024_benchmark " +
                        "applyInt8MaskToBitmap_avg_ms=${fmt(fullPipelineTimesMs.average())} " +
                        "(runs=${fullPipelineTimesMs.joinToString(",") { fmt(it) }}) " +
                        "rgbaRampAndSpill_avg_ms=${fmt(rgbaTimesMs.average())} " +
                        "(runs=${rgbaTimesMs.joinToString(",") { fmt(it) }}) " +
                        "softEdgeAlpha=$softAlpha linearEdgeAlpha=$linearEdgeAlpha " +
                        "spillShift_rgb=(0,144,144)->(${Color.red(linearEdgeOut)},$edgeG,$edgeB)",
                )
            } finally {
                outBitmap.recycle()
            }
        } finally {
            srcBitmap.recycle()
        }
    }

    @Test
    fun careTagOcr_recognizesLinenCottonAndSuedeOffLineOnDevice() = runBlocking {
        val ocrClient = MlKitCareTagOcrClient()
        val tag1Bitmap = renderCareTagBitmap(
            lines = listOf("ZARA", "60% LINEN", "40% COTTON", "$148.00"),
            width = 800,
            height = 400,
        )
        val tag2Bitmap = renderCareTagBitmap(
            lines = listOf("100% SUEDE", "DRY CLEAN ONLY"),
            width = 800,
            height = 400,
        )
        try {
            val t1StartNs = SystemClock.elapsedRealtimeNanos()
            val info1 = ocrClient.recognizeAndParse(tag1Bitmap)
            val t1Ms = (SystemClock.elapsedRealtimeNanos() - t1StartNs) / 1_000_000.0

            val t2StartNs = SystemClock.elapsedRealtimeNanos()
            val info2 = ocrClient.recognizeAndParse(tag2Bitmap)
            val t2Ms = (SystemClock.elapsedRealtimeNanos() - t2StartNs) / 1_000_000.0

            logMetric("ocr_tag1 ms=${fmt(t1Ms)} raw=\"${info1.rawText.replace("\n", " | ")}\" parsed=$info1")
            logMetric("ocr_tag2 ms=${fmt(t2Ms)} raw=\"${info2.rawText.replace("\n", " | ")}\" parsed=$info2")

            assertTrue(
                "Expected Linen fiber in OCR result, got ${info1.fibers} (raw=${info1.rawText})",
                info1.fibers.any { it.material.equals("Linen", ignoreCase = true) && it.percentage == 60 },
            )
            assertTrue(
                "Expected Cotton fiber in OCR result, got ${info1.fibers} (raw=${info1.rawText})",
                info1.fibers.any { it.material.equals("Cotton", ignoreCase = true) && it.percentage == 40 },
            )
            assertEquals(
                "Expected CHINO_TWILL inferred from 60% Linen / 40% Cotton",
                FabricClass.CHINO_TWILL,
                info1.inferredFabric,
            )
            assertNotNull("Expected retailPriceAmount parsed from $148.00", info1.retailPriceAmount)
            assertEquals(148.0, info1.retailPriceAmount!!, 0.01)

            assertEquals(
                "Expected suede care tag to infer rainSensitive == true",
                true,
                info2.inferredRainSensitive,
            )
            assertEquals(
                "Expected LEATHER_SUEDE inferred from 100% Suede",
                FabricClass.LEATHER_SUEDE,
                info2.inferredFabric,
            )
        } finally {
            tag1Bitmap.recycle()
            tag2Bitmap.recycle()
        }
    }

    @Test
    fun aicoreCapabilityAndSpeechBehaviorOnDevice() = runBlocking {
        val storagePaths = StoragePaths.fromContext(context)
        val downloader = ModelFileDownloader(
            storagePaths = storagePaths,
            okHttpClient = ModelFileDownloader.defaultOkHttpClient(),
        )
        val modelManager = DefaultModelManager(context, storagePaths, downloader)
        val aiCoreProbe = AndroidAiCoreCapabilityProbe(context, modelManager)

        val aiCoreInstalled = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(
                    AndroidAiCoreCapabilityProbe.AICORE_PACKAGE,
                    android.content.pm.PackageManager.PackageInfoFlags.of(0L),
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(AndroidAiCoreCapabilityProbe.AICORE_PACKAGE, 0)
            }
            true
        }.getOrDefault(false)

        val probeStartNs = SystemClock.elapsedRealtimeNanos()
        val capability: EdgeAiCapability = aiCoreProbe.probeCapability()
        val probeMs = (SystemClock.elapsedRealtimeNanos() - probeStartNs) / 1_000_000.0

        val moonshineAdapter = DefaultMoonshineSpeechAdapter(modelManager)
        val speechClient = HybridSpeechCaptureClient(context, moonshineAdapter)

        val speechStartNs = SystemClock.elapsedRealtimeNanos()
        val speechAvailable = speechClient.isAvailable()
        val speechProbeMs = (SystemClock.elapsedRealtimeNanos() - speechStartNs) / 1_000_000.0
        val engineAfterProbe = speechClient.activeEngine

        val statuses = ArrayList<SpeechCaptureStatus>()
        var caughtException: String? = null
        var timedOut = false
        try {
            val completed = withTimeoutOrNull(2500L) {
                speechClient.listen().collect { status ->
                    statuses.add(status)
                }
                true
            }
            timedOut = completed == null
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            caughtException = "${t::class.java.simpleName}: ${t.message}"
        } finally {
            runCatching { speechClient.stop() }
        }

        val statusSummary = statuses.mapIndexed { idx, s ->
            "#$idx(engine=${s.engine},isListening=${s.isListening}," +
                "partial=\"${s.partialTranscript}\",final=${s.finalTranscript},err=${s.errorMessage})"
        }.joinToString("; ")

        logMetric(
            "aicore_and_speech " +
                "isGoogleTensorSoc=${LiteRtLmGenAiClient.isGoogleTensorSoc()} " +
                "aicorePkgInstalled=$aiCoreInstalled " +
                "capability=$capability probeMs=${fmt(probeMs)} " +
                "speechAvailable=$speechAvailable activeEngine=$engineAfterProbe " +
                "speechProbeMs=${fmt(speechProbeMs)} timedOut=$timedOut " +
                "caughtException=$caughtException " +
                "statusCount=${statuses.size} statuses=[$statusSummary]",
        )

        assertTrue("EdgeAiCapability must resolve cleanly", capability in EdgeAiCapability.entries)
        assertEquals("Expected null uncaught exception", null, caughtException)
        val onGoogleTensorHardware = Build.MANUFACTURER.equals("google", ignoreCase = true) && (
            Build.HARDWARE.contains("stallion", ignoreCase = true) ||
                Build.BOARD.contains("stallion", ignoreCase = true) ||
                (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && Build.SOC_MODEL.orEmpty().contains("tensor", ignoreCase = true))
            )
        if (onGoogleTensorHardware) {
            assertTrue("Expected isGoogleTensorSoc() == true on Google Tensor device", LiteRtLmGenAiClient.isGoogleTensorSoc())
        }
        if (!speechAvailable) {
            assertTrue("Expected terminal status when speech is unavailable", statuses.isNotEmpty())
        }
        if (statuses.any { !it.errorMessage.isNullOrBlank() } && statuses.none { !it.finalTranscript.isNullOrBlank() }) {
            assertNotNull("Expected terminal status to preserve lastErrorMessage", statuses.last().errorMessage)
        }
    }

    @Test
    fun liteRtHardwareInferenceIfStagedInTmp() {
        val victorFile = File("/data/local/tmp/victor_mtl_head.tflite")
        val transformerFile = File("/data/local/tmp/outfit_transformer_lite.tflite")

        val victorReadable = victorFile.exists() && victorFile.isFile && victorFile.canRead()
        val transformerReadable = transformerFile.exists() && transformerFile.isFile && transformerFile.canRead()

        logMetric(
            "litert_tmp_probe " +
                "victor(exists=${victorFile.exists()},readable=$victorReadable,bytes=${if (victorReadable) victorFile.length() else -1}) " +
                "transformer(exists=${transformerFile.exists()},readable=$transformerReadable,bytes=${if (transformerReadable) transformerFile.length() else -1})",
        )

        if (!victorReadable && !transformerReadable) {
            logMetric("litert_tmp_probe skipping cleanly: neither staged model in /data/local/tmp/ is readable")
            Assume.assumeTrue(
                "Staged LiteRT models not pushed/readable in /data/local/tmp/; skipping hardware inference",
                false,
            )
            return
        }

        val dim = Float16Codec.EMBEDDING_DIMENSIONS
        val topGarment = makeTestGarment("g_top", GarmentSlot.TOP, ColorBucket.WHITE)
        val bottomGarment = makeTestGarment("g_bottom", GarmentSlot.BOTTOM, ColorBucket.NAVY)
        val footwearGarment = makeTestGarment("g_shoe", GarmentSlot.FOOTWEAR, ColorBucket.WHITE)
        val layerGarment = makeTestGarment("g_layer", GarmentSlot.LAYER, ColorBucket.BEIGE_KHAKI)
        val accessoryGarment = makeTestGarment("g_acc", GarmentSlot.ACCESSORY, ColorBucket.BROWN_TAN)
        val onePieceGarment = makeTestGarment("g_dress", GarmentSlot.ONE_PIECE, ColorBucket.BLACK)

        val embMap = mapOf(
            topGarment.id to makeGarmentEmbedding(topGarment.id, 1),
            bottomGarment.id to makeGarmentEmbedding(bottomGarment.id, 2),
            footwearGarment.id to makeGarmentEmbedding(footwearGarment.id, 3),
            layerGarment.id to makeGarmentEmbedding(layerGarment.id, 4),
            accessoryGarment.id to makeGarmentEmbedding(accessoryGarment.id, 5),
            onePieceGarment.id to makeGarmentEmbedding(onePieceGarment.id, 6),
        )

        if (victorReadable) {
            probeAcceleratorsOnModel(victorFile, isTransformer = false, dim = dim)
            LiteRtVictorHeadBackend(victorFile, expectedEmbeddingDim = dim).use { backend ->
                assertTrue("Expected victor_mtl_head.tflite to load", backend.isLoaded)
                assertFalse("Expected victor_mtl_head.tflite to run in legacy 4-slot mode", backend.isTransformerLite)

                val slotEmb = FloatArray(4 * dim)
                unitFloatVec(1, dim).copyInto(slotEmb, 0)
                unitFloatVec(2, dim).copyInto(slotEmb, dim)
                unitFloatVec(3, dim).copyInto(slotEmb, dim * 2)
                unitFloatVec(4, dim).copyInto(slotEmb, dim * 3)
                val slotMask = floatArrayOf(1f, 1f, 1f, 1f)

                repeat(2) {
                    assertNotNull(backend.infer(slotEmb, slotMask))
                }
                val timesMs = DoubleArray(LITERT_BENCH_ITERATIONS)
                var lastOut = backend.infer(slotEmb, slotMask)
                for (i in 0 until LITERT_BENCH_ITERATIONS) {
                    val startNs = SystemClock.elapsedRealtimeNanos()
                    val out = backend.infer(slotEmb, slotMask)
                    val endNs = SystemClock.elapsedRealtimeNanos()
                    timesMs[i] = (endNs - startNs) / 1_000_000.0
                    assertNotNull("Legacy 4-slot inference returned null at iter $i", out)
                    assertTrue(out!!.compatScore.isFinite())
                    assertEquals(4, out.mismatchProbs.size)
                    lastOut = out
                }

                val scorer = LiteRtVictorCompatibilityScorer(backend)
                val tuple = NeuralOutfitTuple(
                    top = topGarment,
                    bottom = bottomGarment,
                    footwear = footwearGarment,
                    layer = layerGarment,
                )
                val pred = scorer.scoreOutfit(tuple, embMap)
                assertNotNull(pred)
                assertEquals(NeuralOutfitPrediction.DEFAULT_MODEL_ARCHITECTURE, pred!!.modelArchitecture)

                logMetric(
                    "litert_victor_4slot_bench iters=$LITERT_BENCH_ITERATIONS " +
                        "avg_ms=${fmt(timesMs.average())} min_ms=${fmt(timesMs.min())} max_ms=${fmt(timesMs.max())} " +
                        "compatScore=${lastOut!!.compatScore} " +
                        "mismatchProbs=${lastOut.mismatchProbs.joinToString(prefix = "[", postfix = "]") { fmt(it.toDouble()) }} " +
                        "scorerPrediction=${pred.neuralScore}",
                )
            }
        }

        if (transformerReadable) {
            probeAcceleratorsOnModel(transformerFile, isTransformer = true, dim = dim)
            LiteRtVictorHeadBackend(transformerFile, expectedEmbeddingDim = dim).use { backend ->
                assertTrue("Expected outfit_transformer_lite.tflite to load", backend.isLoaded)
                assertTrue("Expected outfit_transformer_lite.tflite to run in 6-token mode", backend.isTransformerLite)

                val decodedVecs = mapOf(
                    topGarment.id to unitFloatVec(1, dim),
                    bottomGarment.id to unitFloatVec(2, dim),
                    footwearGarment.id to unitFloatVec(3, dim),
                    layerGarment.id to unitFloatVec(4, dim),
                    accessoryGarment.id to unitFloatVec(5, dim),
                    onePieceGarment.id to unitFloatVec(6, dim),
                )
                val twoPieceTuple = NeuralOutfitTuple(
                    top = topGarment,
                    bottom = bottomGarment,
                    footwear = footwearGarment,
                    layer = layerGarment,
                    accessory = accessoryGarment,
                    isOnePiece = false,
                )
                val transformerInput = OutfitTransformerInput.fromTuple(
                    tuple = twoPieceTuple,
                    embeddingsById = decodedVecs,
                    dim = dim,
                )
                val flatEmb = transformerInput.flattenTokens()
                val flatMask = transformerInput.floatSlotMask()

                repeat(2) {
                    assertNotNull(backend.inferTransformer(flatEmb, flatMask, isOnePiece = false))
                }
                val timesMs = DoubleArray(LITERT_BENCH_ITERATIONS)
                var lastOut = backend.inferTransformer(flatEmb, flatMask, isOnePiece = false)
                for (i in 0 until LITERT_BENCH_ITERATIONS) {
                    val startNs = SystemClock.elapsedRealtimeNanos()
                    val out = backend.inferTransformer(flatEmb, flatMask, isOnePiece = false)
                    val endNs = SystemClock.elapsedRealtimeNanos()
                    timesMs[i] = (endNs - startNs) / 1_000_000.0
                    assertNotNull("6-token OutfitTransformerLite inference returned null at iter $i", out)
                    assertTrue(out!!.compatScore.isFinite())
                    assertEquals(OutfitTransformerSlot.TOKEN_COUNT, out.mismatchProbs.size)
                    lastOut = out
                }

                val scorer = LiteRtVictorCompatibilityScorer(backend)
                val twoPiecePred = scorer.scoreOutfit(twoPieceTuple, embMap)
                assertNotNull(twoPiecePred)
                assertEquals(NeuralOutfitPrediction.TRANSFORMER_LITE_ARCHITECTURE, twoPiecePred!!.modelArchitecture)

                val onePieceTuple = NeuralOutfitTuple(
                    top = onePieceGarment,
                    bottom = onePieceGarment,
                    footwear = footwearGarment,
                    layer = layerGarment,
                    accessory = accessoryGarment,
                    isOnePiece = true,
                )
                val onePiecePred = scorer.scoreOutfit(onePieceTuple, embMap)
                assertNotNull(onePiecePred)
                assertFalse(onePiecePred!!.slotMismatchProbs.containsKey(GarmentSlot.BOTTOM))

                logMetric(
                    "litert_transformer_6token_bench iters=$LITERT_BENCH_ITERATIONS " +
                        "avg_ms=${fmt(timesMs.average())} min_ms=${fmt(timesMs.min())} max_ms=${fmt(timesMs.max())} " +
                        "compatScore=${lastOut!!.compatScore} " +
                        "mismatchProbs=${lastOut.mismatchProbs.joinToString(prefix = "[", postfix = "]") { fmt(it.toDouble()) }} " +
                        "twoPieceScore=${twoPiecePred.neuralScore} onePieceScore=${onePiecePred.neuralScore}",
                )
            }
        }
    }

    private fun probeAcceleratorsOnModel(modelFile: File, isTransformer: Boolean, dim: Int) {
        val accelerators = listOf(Accelerator.NPU, Accelerator.GPU, Accelerator.CPU)
        val numSlots = if (isTransformer) OutfitTransformerSlot.TOKEN_COUNT else LiteRtVictorHeadBackend.LEGACY_NUM_SLOTS
        val dummyEmb = FloatArray(numSlots * dim) { 0.05f }
        val dummyMask = FloatArray(numSlots) { 1.0f }

        for (acc in accelerators) {
            var compiled: CompiledModel? = null
            try {
                val initStartNs = SystemClock.elapsedRealtimeNanos()
                val options = when (acc) {
                    Accelerator.CPU -> CompiledModel.Options.CPU
                    else -> CompiledModel.Options(acc)
                }
                compiled = CompiledModel.create(modelFile.absolutePath, options)
                val initMs = (SystemClock.elapsedRealtimeNanos() - initStartNs) / 1_000_000.0

                val sig = LiteRtVictorHeadBackend.SIGNATURE_KEY
                val embBuf = compiled.createInputBuffer(LiteRtVictorHeadBackend.INPUT_EMBEDDINGS_NAME, sig)
                val maskBuf = compiled.createInputBuffer(LiteRtVictorHeadBackend.INPUT_MASK_NAME, sig)
                val onePieceBuf = if (isTransformer) {
                    compiled.createInputBuffer(LiteRtVictorHeadBackend.INPUT_IS_ONE_PIECE_NAME, sig)
                } else {
                    null
                }
                val compatBuf = compiled.createOutputBuffer(LiteRtVictorHeadBackend.OUTPUT_COMPAT_NAME, sig)
                val midBuf = compiled.createOutputBuffer(LiteRtVictorHeadBackend.OUTPUT_MISMATCH_NAME, sig)
                try {
                    val inputs = LinkedHashMap<String, com.google.ai.edge.litert.TensorBuffer>().apply {
                        put(LiteRtVictorHeadBackend.INPUT_EMBEDDINGS_NAME, embBuf)
                        put(LiteRtVictorHeadBackend.INPUT_MASK_NAME, maskBuf)
                        if (onePieceBuf != null) {
                            put(LiteRtVictorHeadBackend.INPUT_IS_ONE_PIECE_NAME, onePieceBuf)
                        }
                    }
                    val outputs = linkedMapOf(
                        LiteRtVictorHeadBackend.OUTPUT_COMPAT_NAME to compatBuf,
                        LiteRtVictorHeadBackend.OUTPUT_MISMATCH_NAME to midBuf,
                    )
                    embBuf.writeFloat(dummyEmb)
                    maskBuf.writeFloat(dummyMask)
                    onePieceBuf?.writeFloat(floatArrayOf(0.0f))
                    // Warmup + 20 runs on this delegate
                    repeat(2) { compiled.run(inputs, outputs, sig) }
                    val times = DoubleArray(LITERT_BENCH_ITERATIONS)
                    for (i in 0 until LITERT_BENCH_ITERATIONS) {
                        val t0 = SystemClock.elapsedRealtimeNanos()
                        compiled.run(inputs, outputs, sig)
                        times[i] = (SystemClock.elapsedRealtimeNanos() - t0) / 1_000_000.0
                    }
                    val compat = compatBuf.readFloat().firstOrNull()
                    logMetric(
                        "litert_delegate_probe file=${modelFile.name} accel=${acc.name} " +
                            "status=OK init_ms=${fmt(initMs)} avg_20_ms=${fmt(times.average())} compat=$compat",
                    )
                } finally {
                    runCatching { embBuf.close() }
                    runCatching { maskBuf.close() }
                    runCatching { onePieceBuf?.close() }
                    runCatching { compatBuf.close() }
                    runCatching { midBuf.close() }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                logMetric(
                    "litert_delegate_probe file=${modelFile.name} accel=${acc.name} " +
                        "status=UNAVAILABLE error=${t::class.java.simpleName}: ${t.message}",
                )
            } finally {
                runCatching { compiled?.close() }
            }
        }
    }

    private fun applyRgbaRampAndSpill(
        srcPixels: IntArray,
        rawAlphas: IntArray,
        outPixels: IntArray,
        width: Int,
        height: Int,
    ) {
        val total = width * height
        for (i in 0 until total) {
            val softAlpha = LumenCutoutPostProcessor.softAlphaRamp(rawAlphas[i])
            outPixels[i] = if (softAlpha > 0) {
                (softAlpha shl 24) or (srcPixels[i] and 0x00FFFFFF)
            } else {
                Color.TRANSPARENT
            }
        }
        LumenCutoutPostProcessor.decontaminateBoundarySpill(
            srcPixels = srcPixels,
            outPixels = outPixels,
            width = width,
            height = height,
        )
    }

    private fun buildWarmTungstenGarmentBitmap(size: Int): Bitmap {
        val pixels = IntArray(size * size)
        val margin = size / 8
        val fgHeight = (size - 2 * margin).coerceAtLeast(1)
        for (y in 0 until size) {
            val inY = y in margin until (size - margin)
            val rowOffset = y * size
            val yFrac = if (inY) (y - margin).toFloat() / fgHeight.toFloat() else 0f
            val shade = 0.22f + 0.78f * yFrac
            for (x in 0 until size) {
                val inX = x in margin until (size - margin)
                if (!inX || !inY) {
                    pixels[rowOffset + x] = Color.TRANSPARENT
                } else {
                    val weave = (((x * 7 + y * 13) and 15) - 8) * 0.6f
                    val r = (248f * shade + weave).roundToInt().coerceIn(0, 255)
                    val g = (212f * shade + weave * 0.85f).roundToInt().coerceIn(0, 255)
                    val b = (165f * shade + weave * 0.65f).roundToInt().coerceIn(0, 255)
                    pixels[rowOffset + x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                }
            }
        }
        return Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).apply {
            setPixels(pixels, 0, size, 0, 0, size, size)
        }
    }

    private fun renderCareTagBitmap(
        lines: List<String>,
        width: Int,
        height: Int,
    ): Bitmap {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 48f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val lineStep = 72f
        val totalHeight = (lines.size - 1) * lineStep
        var y = (height - totalHeight) / 2f + 16f
        for (line in lines) {
            canvas.drawText(line, 64f, y, paint)
            y += lineStep
        }
        return bitmap
    }

    private fun unitFloatVec(axisSeed: Int, dim: Int): FloatArray {
        val raw = FloatArray(dim) { idx ->
            if (idx % 16 == (axisSeed % 16)) 1.0f else 0.05f
        }
        return Float16Codec.l2Normalize(raw)
    }

    private fun makeGarmentEmbedding(garmentId: String, axisSeed: Int): GarmentEmbedding =
        GarmentEmbedding(
            garmentId = garmentId,
            vectorFp16 = Float16Codec.encode(unitFloatVec(axisSeed, Float16Codec.EMBEDDING_DIMENSIONS)),
        )

    private fun makeTestGarment(
        id: String,
        slot: GarmentSlot,
        color: ColorBucket,
    ): Garment = Garment(
        id = id,
        name = id,
        slot = slot,
        subCategory = when (slot) {
            GarmentSlot.TOP -> "Casual Solid Shirt"
            GarmentSlot.BOTTOM -> "Straight-Fit Trousers"
            GarmentSlot.FOOTWEAR -> "Minimalist Sneaker"
            GarmentSlot.LAYER -> "Wool/Structured Jacket"
            GarmentSlot.ONE_PIECE -> "Midi Shirt Dress"
            GarmentSlot.ACCESSORY -> "Minimalist Watch"
        },
        primaryColor = color,
        lightnessTier = color.defaultLightness,
        formality = 3,
        fit = GarmentFit.REGULAR,
        pattern = GarmentPattern.SOLID,
        fabric = when (slot) {
            GarmentSlot.FOOTWEAR -> FabricClass.LEATHER_DRESS
            GarmentSlot.BOTTOM -> FabricClass.CHINO_TWILL
            else -> FabricClass.COTTON_KNIT
        },
        warmth = WarmthTier.MID,
        occasions = setOf(OccasionLane.REGULAR, OccasionLane.OUTING),
    )

    private fun fmt(value: Double): String = String.format(Locale.US, "%.3f", value)

    private fun logMetric(message: String) {
        Log.i(TAG, message)
        println("[$TAG] $message")
    }

    companion object {
        private const val TAG = "WaveBDeviceTest"
        private const val BENCH_ITERATIONS = 5
        private const val LITERT_BENCH_ITERATIONS = 20
    }
}

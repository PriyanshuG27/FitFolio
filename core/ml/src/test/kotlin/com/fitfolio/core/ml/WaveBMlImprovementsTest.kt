package com.fitfolio.core.ml

import com.fitfolio.core.database.util.Float16Codec
import com.fitfolio.core.ml.audio.HybridSpeechCaptureClient
import com.fitfolio.core.ml.audio.MoonshineSpeechAdapter
import com.fitfolio.core.ml.audio.SpeechCaptureEngineKind
import com.fitfolio.core.ml.audio.SpeechCaptureStatus
import com.fitfolio.core.ml.color.CielabColorExtractor
import com.fitfolio.core.ml.color.StudioLightingNormalizer
import com.fitfolio.core.ml.edgeai.LiteRtLmGenAiClient
import com.fitfolio.core.ml.edgeai.LiteRtLmGenAiClient.Companion.LiteRtBackendKind
import com.fitfolio.core.ml.mirror.DefaultLiveMirrorOutfitAnalyzer
import com.fitfolio.core.ml.mirror.MediaPipePoseFramingDetector
import com.fitfolio.core.ml.mirror.MediaPipePoseFramingDetector.PosePoint
import com.fitfolio.core.ml.models.ModelCatalog
import com.fitfolio.core.ml.neural.LiteRtVictorCompatibilityScorer
import com.fitfolio.core.ml.neural.VictorHeadBackend
import com.fitfolio.core.ml.neural.VictorRawOutput
import com.fitfolio.core.ml.ocr.CareTagParser
import com.fitfolio.core.ml.segmentation.LiteRtLumenCutoutBackend
import com.fitfolio.core.ml.segmentation.LumenCutoutPostProcessor
import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.FabricClass
import com.fitfolio.core.model.Garment
import com.fitfolio.core.model.GarmentEmbedding
import com.fitfolio.core.model.GarmentFit
import com.fitfolio.core.model.GarmentPattern
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.LightnessTier
import com.fitfolio.core.model.MirrorMatchedPiece
import com.fitfolio.core.model.NeuralOutfitPrediction
import com.fitfolio.core.model.NeuralOutfitTuple
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.OutfitTransformerSlot
import com.fitfolio.core.model.ScoringContext
import com.fitfolio.core.model.WarmthTier
import com.google.ai.edge.litert.Accelerator
import com.google.ai.edge.litertlm.Backend
import com.google.mlkit.genai.common.GenAiException
import com.google.mlkit.genai.speechrecognition.SpeechRecognizerResponse
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.abs

class WaveBMlImprovementsTest {

    @Test
    fun `lumen soft alpha ramp transitions smoothly at 20 and 56 without step jump`() {
        assertEquals(0, LumenCutoutPostProcessor.softAlphaRamp(0))
        assertEquals(0, LumenCutoutPostProcessor.softAlphaRamp(20))
        val mid = LumenCutoutPostProcessor.softAlphaRamp(38)
        assertTrue(mid in 24..32, "Expected smoothstep midpoint around 28, got $mid")
        assertEquals(56, LumenCutoutPostProcessor.softAlphaRamp(56))
        assertEquals(128, LumenCutoutPostProcessor.softAlphaRamp(128))
        assertEquals(254, LumenCutoutPostProcessor.softAlphaRamp(254))
    }

    @Test
    fun `lumen boundary spill decontamination unmixes opaque background bleed and skips synthetic black`() {
        // 3x1 pixels: [bg opaque green in src but masked out, boundary pixel 50% mix, interior solid blue]
        val w = 3
        val h = 1
        val bgGreen = 0xFF00FF00.toInt()
        val mixedEdge = 0xFF008080.toInt() // observed 50% green bg + 50% blue fg
        val fgBlue = 0xFF0000FF.toInt()

        val srcPixels = intArrayOf(bgGreen, mixedEdge, fgBlue)
        val outPixels = intArrayOf(0x00000000, (128 shl 24) or (mixedEdge and 0x00FFFFFF), fgBlue)

        LumenCutoutPostProcessor.decontaminateBoundarySpill(srcPixels, outPixels, w, h)
        val cleaned = outPixels[1]
        val alpha = (cleaned ushr 24) and 0xFF
        val g = (cleaned ushr 8) and 0xFF
        val b = cleaned and 0xFF
        assertEquals(128, alpha)
        assertTrue(g < 20, "Green spill should be subtracted near zero, got $g")
        assertTrue(b > 220, "True blue foreground should be restored near 255, got $b")

        // Synthetic test background (srcAlpha == 0) must NOT unmix black
        val synSrc = intArrayOf(0x00000000, 0xFF204080.toInt(), 0xFF204080.toInt())
        val synOut = intArrayOf(0x00000000, (128 shl 24) or 0x00204080, 0xFF204080.toInt())
        LumenCutoutPostProcessor.decontaminateBoundarySpill(synSrc, synOut, w, h)
        assertEquals((128 shl 24) or 0x00204080, synOut[1])
    }

    @Test
    fun `lumen backend attempts NPU then GPU then CPU sequential fallback and propagates cancellation`() {
        val attempts = ArrayList<Accelerator>()
        val selected = LiteRtLumenCutoutBackend.openWithAcceleratorFallback { acc ->
            attempts.add(acc)
            when (acc) {
                Accelerator.NPU -> throw IllegalStateException("No NPU delegate on host")
                Accelerator.GPU -> throw UnsatisfiedLinkError("No OpenCL")
                Accelerator.CPU -> "cpu_compiled_model"
                else -> throw AssertionError("Unexpected accelerator: $acc")
            }
        }
        assertEquals("cpu_compiled_model", selected)
        assertEquals(listOf(Accelerator.NPU, Accelerator.GPU, Accelerator.CPU), attempts)

        assertThrows(CancellationException::class.java) {
            LiteRtLumenCutoutBackend.openWithAcceleratorFallback { acc ->
                if (acc == Accelerator.NPU) throw CancellationException("cancelled")
                "unreachable"
            }
        }
    }

    @Test
    fun `studio lighting normalizer preserves saturated solids, removes warm cast deterministically, and finishes under 15 ms`() {
        // 1. Flat saturated crimson (#D02020) is untouched
        val redW = 64
        val redH = 64
        val crimsonArgb = 0xFFD02020.toInt()
        val redPixels = IntArray(redW * redH) { crimsonArgb }
        val redRes = StudioLightingNormalizer.normalizeCutoutPixelsInPlace(redPixels, redW, redH)
        assertFalse(redRes.illuminantAdapted)
        assertEquals(crimsonArgb, redPixels[0])

        // 2. Flat beige khaki (#D4C4A8) and folded mid-value olive (#5C6450) stay true without graywashing
        val beigeArgb = 0xFFD4C4A8.toInt()
        val beigePixels = IntArray(redW * redH) { beigeArgb }
        val beigeRes = StudioLightingNormalizer.normalizeCutoutPixelsInPlace(beigePixels, redW, redH)
        assertFalse(beigeRes.illuminantAdapted)
        assertEquals(beigeArgb, beigePixels[0])

        val foldedOlivePixels = IntArray(redW * redH) { idx ->
            if ((idx % redW) < 16) 0xFF424839.toInt() else 0xFF5C6450.toInt()
        }
        val foldedOliveRes = StudioLightingNormalizer.normalizeCutoutPixelsInPlace(foldedOlivePixels, redW, redH)
        assertFalse(foldedOliveRes.illuminantAdapted)
        assertEquals(0xFF5C6450.toInt(), foldedOlivePixels[redW / 2])

        // 3. Shaded warm-lit white/neutral cutout adapts cleanly, lifts shadows, preserves alpha bit-for-bit, and is deterministic
        val w = 768
        val h = 768
        val template = IntArray(w * h)
        for (y in 0 until h) {
            val shade = 0.25f + 0.75f * (y.toFloat() / h.toFloat())
            val r = (248f * shade).toInt().coerceIn(0, 255)
            val g = (212f * shade).toInt().coerceIn(0, 255)
            val b = (165f * shade).toInt().coerceIn(0, 255)
            for (x in 0 until w) {
                val idx = y * w + x
                val alpha = if (x in 64 until (w - 64) && y in 32 until (h - 32)) 255 else if (x == 63) 140 else 0
                template[idx] = (alpha shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
        val run1 = template.copyOf()
        val run2 = template.copyOf()
        // Warm up HotSpot C2 JIT once across typical cutout sizes
        repeat(3) {
            StudioLightingNormalizer.normalizeCutoutPixelsInPlace(template.copyOf(), 512, 512)
        }

        val cutout512 = IntArray(512 * 512) { template[it] }
        val res512 = StudioLightingNormalizer.normalizeCutoutPixelsInPlace(cutout512, 512, 512)
        assertTrue(res512.elapsedMs < 15.0, "Expected < 15 ms studio pass on 512x512 cutout, took ${res512.elapsedMs} ms")

        val res1 = StudioLightingNormalizer.normalizeCutoutPixelsInPlace(run1, w, h)
        val res2 = StudioLightingNormalizer.normalizeCutoutPixelsInPlace(run2, w, h)
        assertTrue(res1.illuminantAdapted)
        assertTrue(res1.shadowLiftApplied)
        assertArrayEquals(run1, run2)
        assertTrue(res1.elapsedMs < 15.0, "Expected < 15 ms studio pass on 768x768, took ${res1.elapsedMs} ms")

        // Alpha bytes strictly preserved
        for (i in run1.indices) {
            assertEquals((template[i] ushr 24) and 0xFF, (run1[i] ushr 24) and 0xFF)
        }
        // Chromaticity b* of highlight moved closer to D65 neutral (0.0)
        val beforeSample = template[(h * 3 / 4) * w + (w / 2)]
        val afterSample = run1[(h * 3 / 4) * w + (w / 2)]
        val labBefore = CielabColorExtractor.rgbToLab(
            ((beforeSample ushr 16) and 0xFF).toDouble(),
            ((beforeSample ushr 8) and 0xFF).toDouble(),
            (beforeSample and 0xFF).toDouble(),
        )
        val labAfter = CielabColorExtractor.rgbToLab(
            ((afterSample ushr 16) and 0xFF).toDouble(),
            ((afterSample ushr 8) and 0xFF).toDouble(),
            (afterSample and 0xFF).toDouble(),
        )
        assertTrue(abs(labAfter.b) < abs(labBefore.b), "Expected D65 warm cast reduction: ${labBefore.b} -> ${labAfter.b}")
    }

    @Test
    fun `victor scorer dispatches 6-token OutfitTransformerLite with accessory & onePiece and preserves 4-slot fallback`() {
        var lastEmbSize = -1
        var lastMask: FloatArray? = null
        var lastOnePiece: Boolean? = null

        val transformerBackend = object : VictorHeadBackend {
            override val isLoaded: Boolean = true
            override val isTransformerLite: Boolean = true
            override fun infer(slotEmbeddings: FloatArray, slotMask: FloatArray): VictorRawOutput? = null
            override fun inferTransformer(
                slotEmbeddings: FloatArray,
                slotMask: FloatArray,
                isOnePiece: Boolean,
            ): VictorRawOutput {
                lastEmbSize = slotEmbeddings.size
                lastMask = slotMask.copyOf()
                lastOnePiece = isOnePiece
                return VictorRawOutput(
                    compatScore = 88.5f,
                    mismatchProbs = floatArrayOf(0f, 0.05f, 0.0f, 0.12f, 0.08f, 0.67f),
                )
            }
        }
        val scorer = LiteRtVictorCompatibilityScorer(transformerBackend)
        val embMap = mapOf(
            "g_dress" to unitEmbedding(1),
            "g_shoe" to unitEmbedding(2),
            "g_coat" to unitEmbedding(3),
            "g_bag" to unitEmbedding(4),
        )
        val dressTuple = NeuralOutfitTuple(
            top = makeGarment("g_dress", GarmentSlot.ONE_PIECE, ColorBucket.BLACK),
            bottom = makeGarment("g_dress", GarmentSlot.ONE_PIECE, ColorBucket.BLACK),
            footwear = makeGarment("g_shoe", GarmentSlot.FOOTWEAR, ColorBucket.WHITE),
            layer = makeGarment("g_coat", GarmentSlot.LAYER, ColorBucket.BEIGE_KHAKI),
            accessory = makeGarment("g_bag", GarmentSlot.ACCESSORY, ColorBucket.BROWN_TAN),
            isOnePiece = true,
        )

        val pred = scorer.scoreOutfit(dressTuple, embMap)
        assertNotNull(pred)
        assertEquals(6 * Float16Codec.EMBEDDING_DIMENSIONS, lastEmbSize)
        assertEquals(true, lastOnePiece)
        assertArrayEquals(floatArrayOf(1f, 1f, 0f, 1f, 1f, 1f), lastMask)
        assertEquals(NeuralOutfitPrediction.TRANSFORMER_LITE_ARCHITECTURE, pred!!.modelArchitecture)
        assertEquals(88.5, pred.neuralScore, 1e-4)
        assertEquals(0.67, pred.slotMismatchProbs[GarmentSlot.ACCESSORY]!!, 1e-4)
        assertFalse(pred.slotMismatchProbs.containsKey(GarmentSlot.BOTTOM))

        // Legacy 4-slot backend continues working identically
        var legacyCalled = false
        val legacyBackend = object : VictorHeadBackend {
            override val isLoaded: Boolean = true
            override fun infer(slotEmbeddings: FloatArray, slotMask: FloatArray): VictorRawOutput {
                legacyCalled = slotEmbeddings.size == 4 * Float16Codec.EMBEDDING_DIMENSIONS && slotMask.size == 4
                return VictorRawOutput(77.0f, floatArrayOf(0.1f, 0.2f, 0.1f, 0f))
            }
        }
        val legacyScorer = LiteRtVictorCompatibilityScorer(legacyBackend)
        val twoPiece = NeuralOutfitTuple(
            top = makeGarment("g_dress", GarmentSlot.TOP, ColorBucket.WHITE),
            bottom = makeGarment("g_shoe", GarmentSlot.BOTTOM, ColorBucket.NAVY),
            footwear = makeGarment("g_coat", GarmentSlot.FOOTWEAR, ColorBucket.WHITE),
        )
        val legacyEmb = mapOf(
            "g_dress" to unitEmbedding(1),
            "g_shoe" to unitEmbedding(2),
            "g_coat" to unitEmbedding(3),
        )
        val legacyPred = legacyScorer.scoreOutfit(twoPiece, legacyEmb)
        assertTrue(legacyCalled)
        assertEquals(NeuralOutfitPrediction.DEFAULT_MODEL_ARCHITECTURE, legacyPred!!.modelArchitecture)
    }

    @Test
    fun `litertlm selects GOOGLE_TENSOR before NPU GPU CPU and catalog entries match honest metadata`() {
        val tensorOrder = LiteRtLmGenAiClient.selectBackendOrder(
            preferGoogleTensor = true,
            allowNpu = true,
            allowGpu = true,
        )
        assertEquals(
            listOf(
                LiteRtBackendKind.GOOGLE_TENSOR,
                LiteRtBackendKind.NPU,
                LiteRtBackendKind.GPU,
                LiteRtBackendKind.CPU,
            ),
            tensorOrder,
        )
        // Must safely catch LinkageError/UnsupportedClassVersionError when host JVM lacks newer class version
        LiteRtLmGenAiClient.instantiateBackend(LiteRtBackendKind.GOOGLE_TENSOR)

        assertTrue(LiteRtLmGenAiClient.isGoogleTensorSoc(hardware = "zuma", board = "shiba", manufacturer = "Google"))
        assertTrue(
            LiteRtLmGenAiClient.isGoogleTensorSoc(
                hardware = "stallion",
                board = "stallion",
                manufacturer = "Google",
                socModel = "Tensor G4",
            ),
        )
        assertTrue(
            LiteRtLmGenAiClient.isGoogleTensorSoc(
                hardware = "unknown",
                board = "unknown",
                manufacturer = "google",
                socModel = "Tensor G4",
            ),
        )
        assertTrue(LiteRtLmGenAiClient.isGoogleTensorSoc(hardware = "tegu", board = "tegu", manufacturer = "Google", socModel = ""))
        assertTrue(LiteRtLmGenAiClient.isGoogleTensorSoc(hardware = "mustang", board = "blazer", manufacturer = "Google", socModel = ""))
        assertTrue(LiteRtLmGenAiClient.isGoogleTensorSoc(hardware = "rango", board = "rango", manufacturer = "Google", socModel = ""))
        assertFalse(
            LiteRtLmGenAiClient.isGoogleTensorSoc(
                hardware = "stallion",
                board = "stallion",
                manufacturer = "samsung",
                socModel = "Tensor G4",
            ),
        )
        assertFalse(LiteRtLmGenAiClient.isGoogleTensorSoc(hardware = "qcom", board = "kalama", manufacturer = "samsung"))

        assertTrue(ModelCatalog.GEMMA_4_E2B.maxDownloadBytes > ModelCatalog.MAX_MODEL_DOWNLOAD_BYTES)
        assertFalse(ModelCatalog.GEMMA_4_E2B.isChecksumVerified)
        assertFalse(ModelCatalog.FUNCTION_GEMMA_270M.isChecksumVerified)
        assertFalse(ModelCatalog.MOONSHINE_TINY.isChecksumVerified)
        assertFalse(ModelCatalog.POSE_LANDMARKER.isChecksumVerified)
        assertEquals(ModelCatalog.UNVERIFIED_SHA256_PLACEHOLDER, ModelCatalog.GEMMA_4_E2B.primaryChecksum.sha256Hex)
    }

    @Test
    fun `care tag parser extracts fibers, rain sensitivity, brand, and price deterministically`() {
        val linenMix = CareTagParser.parse("COS\n60% Linen / 40% Cotton\nHand wash cold\n$120")
        assertEquals(2, linenMix.fibers.size)
        assertEquals("Linen", linenMix.fibers[0].material)
        assertEquals(60, linenMix.fibers[0].percentage)
        assertEquals(FabricClass.CHINO_TWILL, linenMix.inferredFabric)
        assertEquals("COS", linenMix.brandName)
        assertEquals(120.0, linenMix.retailPriceAmount)
        assertEquals("USD", linenMix.retailCurrencyCode)

        val suedeTag = CareTagParser.parse("EVERLANE\n100% Suede\nDry Clean Only\n€245.50")
        assertEquals(FabricClass.LEATHER_SUEDE, suedeTag.inferredFabric)
        assertEquals(true, suedeTag.inferredRainSensitive)
        assertEquals(245.5, suedeTag.retailPriceAmount)
        assertEquals("EUR", suedeTag.retailCurrencyCode)
        assertTrue(suedeTag.careWarnings.contains("Dry clean only"))

        val cottonTag = CareTagParser.parse("100% Cotton\nMachine wash cold")
        assertEquals(FabricClass.COTTON_KNIT, cottonTag.inferredFabric)
        assertEquals(false, cottonTag.inferredRainSensitive)
    }

    @Test
    fun `hybrid speech client routes AICore primary, falls back to Moonshine, and handles unavailable cleanly`() = runTest {
        val aiCoreClient = HybridSpeechCaptureClient(
            sdkIntProvider = { 35 },
            genAiAvailabilityProbe = { true },
            genAiStreamFactory = {
                flowOf(
                    SpeechCaptureStatus(SpeechCaptureEngineKind.GENAI_AICORE, isListening = true, partialTranscript = "white"),
                    SpeechCaptureStatus(SpeechCaptureEngineKind.GENAI_AICORE, isListening = false, finalTranscript = "white linen shirt"),
                )
            },
            genAiStopAction = {},
            moonshineAdapter = fakeMoonshineAdapter(ready = false),
        )
        assertTrue(aiCoreClient.isAvailable())
        assertEquals(SpeechCaptureEngineKind.GENAI_AICORE, aiCoreClient.activeEngine)
        val events = aiCoreClient.listen().toList()
        assertEquals("white linen shirt", events.last().finalTranscript)

        val moonshineClient = HybridSpeechCaptureClient(
            sdkIntProvider = { 24 },
            genAiAvailabilityProbe = { true },
            genAiStreamFactory = { flowOf() },
            genAiStopAction = {},
            moonshineAdapter = fakeMoonshineAdapter(ready = true),
        )
        assertTrue(moonshineClient.isAvailable())
        assertEquals(SpeechCaptureEngineKind.MOONSHINE_TINY, moonshineClient.activeEngine)
        assertEquals("black jeans", moonshineClient.listen().toList().last().finalTranscript)

        val noneClient = HybridSpeechCaptureClient(
            sdkIntProvider = { 34 },
            genAiAvailabilityProbe = { false },
            genAiStreamFactory = { flowOf() },
            genAiStopAction = {},
            moonshineAdapter = fakeMoonshineAdapter(ready = false),
        )
        assertFalse(noneClient.isAvailable())
        assertEquals(SpeechCaptureEngineKind.UNAVAILABLE, noneClient.activeEngine)
        val unavailableEvents = noneClient.listen().toList()
        assertEquals(1, unavailableEvents.size)
        assertFalse(unavailableEvents.single().isListening)
        assertEquals(SpeechCaptureEngineKind.UNAVAILABLE, unavailableEvents.single().engine)
    }

    @Test
    fun `hybrid speech client enforces API 31 threshold and catches SecurityException cleanly`() = runTest {
        var probeInvokedOnApi30 = false
        val api30MoonshineClient = HybridSpeechCaptureClient(
            sdkIntProvider = { 30 },
            genAiAvailabilityProbe = {
                probeInvokedOnApi30 = true
                true
            },
            genAiStreamFactory = { flowOf() },
            genAiStopAction = {},
            moonshineAdapter = fakeMoonshineAdapter(ready = true),
        )
        assertTrue(api30MoonshineClient.isAvailable())
        assertFalse(probeInvokedOnApi30)
        assertEquals(SpeechCaptureEngineKind.MOONSHINE_TINY, api30MoonshineClient.activeEngine)
        assertEquals("black jeans", api30MoonshineClient.listen().toList().last().finalTranscript)
        assertFalse(probeInvokedOnApi30)

        val api30UnavailableClient = HybridSpeechCaptureClient(
            sdkIntProvider = { 30 },
            genAiAvailabilityProbe = {
                probeInvokedOnApi30 = true
                true
            },
            genAiStreamFactory = { flowOf() },
            genAiStopAction = {},
            moonshineAdapter = fakeMoonshineAdapter(ready = false),
        )
        assertFalse(api30UnavailableClient.isAvailable())
        assertFalse(probeInvokedOnApi30)
        assertEquals(SpeechCaptureEngineKind.UNAVAILABLE, api30UnavailableClient.activeEngine)
        assertEquals(SpeechCaptureEngineKind.UNAVAILABLE, api30UnavailableClient.listen().toList().single().engine)

        val api31Client = HybridSpeechCaptureClient(
            sdkIntProvider = { 31 },
            genAiAvailabilityProbe = { true },
            genAiStreamFactory = {
                flowOf(SpeechCaptureStatus(SpeechCaptureEngineKind.GENAI_AICORE, isListening = false, finalTranscript = "navy blazer"))
            },
            genAiStopAction = {},
            moonshineAdapter = fakeMoonshineAdapter(ready = false),
        )
        assertTrue(api31Client.isAvailable())
        assertEquals(SpeechCaptureEngineKind.GENAI_AICORE, api31Client.activeEngine)
        assertEquals("navy blazer", api31Client.listen().toList().single().finalTranscript)

        val probeThrowsSecurityClient = HybridSpeechCaptureClient(
            sdkIntProvider = { 34 },
            genAiAvailabilityProbe = { throw SecurityException("RECORD_AUDIO not granted") },
            genAiStreamFactory = { flowOf() },
            genAiStopAction = {},
            moonshineAdapter = fakeMoonshineAdapter(ready = true),
        )
        assertTrue(probeThrowsSecurityClient.isAvailable())
        assertEquals(SpeechCaptureEngineKind.MOONSHINE_TINY, probeThrowsSecurityClient.activeEngine)
        assertEquals("black jeans", probeThrowsSecurityClient.listen().toList().last().finalTranscript)

        val streamThrowsSecurityClient = HybridSpeechCaptureClient(
            sdkIntProvider = { 34 },
            genAiAvailabilityProbe = { true },
            genAiStreamFactory = { kotlinx.coroutines.flow.flow { throw SecurityException("RECORD_AUDIO missing") } },
            genAiStopAction = {},
            moonshineAdapter = fakeMoonshineAdapter(ready = false),
        )
        val securityErrorEvents = streamThrowsSecurityClient.listen().toList()
        assertEquals(1, securityErrorEvents.size)
        assertFalse(securityErrorEvents.single().isListening)
        assertEquals(SpeechCaptureEngineKind.GENAI_AICORE, securityErrorEvents.single().engine)
        assertEquals("RECORD_AUDIO missing", securityErrorEvents.single().errorMessage)
    }

    @Test
    fun `hybrid speech GenAI mapper preserves permission error across CompletedResponse and clears on PartialTextResponse`() = runTest {
        val permissionDeniedFlow = flowOf(
            SpeechRecognizerResponse.ErrorResponse(
                GenAiException(
                    "Speech failure: ERROR_TYPE_INSUFFICIENT_PERMISSION",
                    null,
                    GenAiException.ErrorCode.NOT_AVAILABLE,
                ),
            ),
            SpeechRecognizerResponse.CompletedResponse,
        )
        val permissionStatuses = HybridSpeechCaptureClient.mapGenAiResponses(permissionDeniedFlow).toList()
        assertEquals(2, permissionStatuses.size)
        val expectedPermissionMsg = "Voice input unavailable (microphone permission disabled)."
        assertFalse(permissionStatuses[0].isListening)
        assertEquals(expectedPermissionMsg, permissionStatuses[0].errorMessage)
        assertFalse(permissionStatuses[1].isListening)
        assertEquals(expectedPermissionMsg, permissionStatuses[1].errorMessage)

        val recoveryFlow = flowOf(
            SpeechRecognizerResponse.PartialTextResponse("white"),
            SpeechRecognizerResponse.ErrorResponse(
                GenAiException("Transient audio hiccup", null, GenAiException.ErrorCode.UNKNOWN),
            ),
            SpeechRecognizerResponse.PartialTextResponse("white linen"),
            SpeechRecognizerResponse.FinalTextResponse("white linen", emptyList()),
            SpeechRecognizerResponse.CompletedResponse,
        )
        val recoveryStatuses = HybridSpeechCaptureClient.mapGenAiResponses(recoveryFlow).toList()
        assertEquals(5, recoveryStatuses.size)
        assertEquals("Transient audio hiccup", recoveryStatuses[1].errorMessage)
        assertTrue(recoveryStatuses[2].isListening)
        assertNull(recoveryStatuses[2].errorMessage)
        assertEquals("white linen", recoveryStatuses[3].finalTranscript)
        assertNull(recoveryStatuses[3].errorMessage)
        assertFalse(recoveryStatuses[4].isListening)
        assertEquals("white linen", recoveryStatuses[4].finalTranscript)
        assertNull(recoveryStatuses[4].errorMessage)
    }

    @Test
    fun `live mirror cosine matching, best swap suggestion, and pose framing threshold work cleanly`() {
        val vecA = orthogonalUnitVector(0)
        val vecB = orthogonalUnitVector(1)
        val top1 = makeGarment("top_1", GarmentSlot.TOP, ColorBucket.WHITE, title = "White Oxford")
        val shoeBad = makeGarment("shoe_bad", GarmentSlot.FOOTWEAR, ColorBucket.BRIGHT_RED_ORANGE, formality = 1, title = "Neon Slides")
        val shoeGood = makeGarment("shoe_good", GarmentSlot.FOOTWEAR, ColorBucket.WHITE, formality = 3, title = "White Leather Sneaker")
        val bottom1 = makeGarment("bot_1", GarmentSlot.BOTTOM, ColorBucket.NAVY, formality = 3, title = "Navy Chinos")
        val closet = listOf(top1, bottom1, shoeBad, shoeGood)
        val embMap = mapOf("top_1" to vecA, "bot_1" to vecB)

        val exactMatch = DefaultLiveMirrorOutfitAnalyzer.findBestClosetMatch(
            queryEmbedding = vecA,
            targetSlot = GarmentSlot.TOP,
            closetGarments = closet,
            closetEmbeddingsByGarmentId = embMap,
        )
        assertTrue(exactMatch.matchedCloset)
        assertEquals("top_1", exactMatch.matchedGarmentId)
        assertTrue(exactMatch.cosineSimilarity >= 0.84f)

        val miss = DefaultLiveMirrorOutfitAnalyzer.findBestClosetMatch(
            queryEmbedding = vecB, // orthogonal to top_1
            targetSlot = GarmentSlot.TOP,
            closetGarments = closet,
            closetEmbeddingsByGarmentId = embMap,
        )
        assertFalse(miss.matchedCloset)
        assertNull(miss.matchedGarmentId)

        val result = DefaultLiveMirrorOutfitAnalyzer.evaluateOutfitAndBestSwap(
            matchedPieces = listOf(
                MirrorMatchedPiece(GarmentSlot.TOP, top1.id, top1.name, 0.95f, true),
                MirrorMatchedPiece(GarmentSlot.BOTTOM, bottom1.id, bottom1.name, 0.92f, true),
                MirrorMatchedPiece(GarmentSlot.FOOTWEAR, shoeBad.id, shoeBad.name, 0.90f, true),
            ),
            resolvedSlotGarment = mapOf(
                GarmentSlot.TOP to top1,
                GarmentSlot.BOTTOM to bottom1,
                GarmentSlot.FOOTWEAR to shoeBad,
            ),
            closetGarments = closet,
            scoringContext = ScoringContext(lane = OccasionLane.OUTING),
            warnings = emptyList(),
            isFullBodyFraming = true,
            neuralScorer = null,
        )
        assertTrue(result.overallScore in 0.0..100.0)
        assertNotNull(result.swapSuggestion)
        assertEquals(GarmentSlot.FOOTWEAR, result.swapSuggestion!!.slotToSwap)
        assertEquals("shoe_good", result.swapSuggestion!!.suggestedGarmentId)
        assertTrue(result.swapSuggestion!!.scoreDelta > 0.0)

        // Pose framing boundary validation
        val fullPose = MutableList(33) { PosePoint(0.5f, 0.5f, 0.95f) }
        fullPose[11] = PosePoint(0.42f, 0.25f, 0.95f)
        fullPose[12] = PosePoint(0.58f, 0.25f, 0.95f)
        fullPose[23] = PosePoint(0.44f, 0.55f, 0.95f)
        fullPose[24] = PosePoint(0.56f, 0.55f, 0.95f)
        fullPose[27] = PosePoint(0.45f, 0.90f, 0.92f)
        fullPose[28] = PosePoint(0.55f, 0.90f, 0.92f)
        assertTrue(MediaPipePoseFramingDetector.evaluateFullBodyFraming(fullPose).isFullBodyVisible)

        fullPose[27] = PosePoint(0.45f, 0.99f, 0.05f)
        fullPose[28] = PosePoint(0.55f, 0.99f, 0.05f)
        assertFalse(MediaPipePoseFramingDetector.evaluateFullBodyFraming(fullPose).isFullBodyVisible)
    }

    private fun fakeMoonshineAdapter(ready: Boolean): MoonshineSpeechAdapter = object : MoonshineSpeechAdapter {
        override fun isModelReady(): Boolean = ready
        override fun listen(): Flow<SpeechCaptureStatus> = flowOf(
            SpeechCaptureStatus(
                engine = SpeechCaptureEngineKind.MOONSHINE_TINY,
                isListening = false,
                finalTranscript = "black jeans",
            ),
        )
        override fun stop() {}
    }

    private fun unitEmbedding(seedByte: Int): GarmentEmbedding {
        val vec = FloatArray(Float16Codec.EMBEDDING_DIMENSIONS) { idx ->
            if (idx == (seedByte % Float16Codec.EMBEDDING_DIMENSIONS)) 1.0f else 0.05f
        }
        return GarmentEmbedding(
            garmentId = "g_$seedByte",
            vectorFp16 = Float16Codec.encode(Float16Codec.l2Normalize(vec)),
        )
    }

    private fun orthogonalUnitVector(axis: Int): FloatArray =
        FloatArray(Float16Codec.EMBEDDING_DIMENSIONS) { idx -> if (idx == axis) 1.0f else 0.0f }

    private fun makeGarment(
        id: String,
        slot: GarmentSlot,
        color: ColorBucket,
        formality: Int = 3,
        title: String = id,
    ): Garment = Garment(
        id = id,
        name = title,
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
        formality = formality,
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
}

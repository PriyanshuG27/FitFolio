package com.fitfolio.core.ml.models

import java.util.Locale

enum class ModelKind {
    FASHION_SIGLIP_Q4F16,
    FASHION_SIGLIP_INT8,
    SEGFORMER_B0_CLOTHES,
    YOLO_FASHION_SEG,
    SEGFORMER_B3_FASHION,
    LUMEN_CUTOUT,
    FACE_LANDMARKER,
    POSE_LANDMARKER,
    SMOLVLM2_500M,
    FUNCTION_GEMMA_270M,
    GEMMA_4_E2B,
    MOONSHINE_TINY,
}

data class ModelVariantChecksum(
    val expectedSizeBytes: Long,
    val sha256Hex: String,
) {
    init {
        require(expectedSizeBytes > 0L) { "expectedSizeBytes must be > 0" }
        require(SHA256_REGEX.matches(sha256Hex)) { "Invalid SHA-256 hex: $sha256Hex" }
    }

    fun sha256Bytes(): ByteArray = decodeHex(sha256Hex)

    companion object {
        private val SHA256_REGEX = Regex("^[0-9a-f]{64}$")

        fun decodeHex(hex: String): ByteArray {
            val clean = hex.trim().lowercase(Locale.ROOT)
            require(SHA256_REGEX.matches(clean)) { "Invalid SHA-256 hex: $hex" }
            return ByteArray(32) { idx ->
                clean.substring(idx * 2, idx * 2 + 2).toInt(16).toByte()
            }
        }
    }
}

data class ModelSpec(
    val kind: ModelKind,
    val displayName: String,
    val fileName: String,
    val downloadUrl: String,
    val primaryChecksum: ModelVariantChecksum,
    val acceptedPreStagedVariants: List<ModelVariantChecksum> = emptyList(),
    val isChecksumVerified: Boolean = true,
    val bundledAssetPath: String? = null,
    val maxDownloadBytes: Long = maxOf(
        ModelCatalog.MAX_MODEL_DOWNLOAD_BYTES,
        primaryChecksum.expectedSizeBytes,
    ),
) {
    init {
        require(maxDownloadBytes >= primaryChecksum.expectedSizeBytes) {
            "maxDownloadBytes ($maxDownloadBytes) must be >= expectedSizeBytes (${primaryChecksum.expectedSizeBytes})"
        }
    }

    val allAcceptedChecksums: List<ModelVariantChecksum> =
        listOf(primaryChecksum) + acceptedPreStagedVariants
}

/**
 * Pinned Hugging Face & bundled SOTA model artifacts and verified SHA-256 checksums.
 */
object ModelCatalog {
    const val MAX_MODEL_DOWNLOAD_BYTES = 512L * 1024L * 1024L

    const val MARQO_REVISION = "c56244cc94f92419e8369fa71efdaf403b124ce8"
    const val XENOVA_SEGFORMER_REVISION = "a2489ea8e7ec1ee912190546bad31a4906ccca76"
    const val YOLO_FASHION_REVISION = "5e8198f5c082bcca11250df560386e87274e3130"
    const val SEGFORMER_B3_REVISION = "e2474a9e7643d349ac6c525549b736b736e7e216"
    const val LUMEN_CUTOUT_REVISION = "857cd3bd0918c17abf4690d265dc36f51cf01931"
    const val FACE_LANDMARKER_REVISION = "cfb66f449dc5cb9f8dada3d52174d4cdae1c9ef1"
    const val SMOLVLM2_REVISION = "0243cfa30742de1eb0d43e143199439b32e99260"
    const val UNVERIFIED_SHA256_PLACEHOLDER = "0000000000000000000000000000000000000000000000000000000000000000"

    val FASHION_SIGLIP_Q4F16 = ModelSpec(
        kind = ModelKind.FASHION_SIGLIP_Q4F16,
        displayName = "Marqo FashionSigLIP Vision (Q4F16)",
        fileName = "vision_model_q4f16.onnx",
        downloadUrl = "https://huggingface.co/Marqo/marqo-fashionSigLIP/resolve/$MARQO_REVISION/onnx/vision_model_q4f16.onnx",
        primaryChecksum = ModelVariantChecksum(
            expectedSizeBytes = 53_686_874L,
            sha256Hex = "988c55937d35228f860bcc90742940ec3efe8d00054518249f6c82b66e1b4a7c",
        ),
    )

    val FASHION_SIGLIP_INT8 = ModelSpec(
        kind = ModelKind.FASHION_SIGLIP_INT8,
        displayName = "Marqo FashionSigLIP Vision (INT8)",
        fileName = "vision_model_int8.onnx",
        downloadUrl = "https://huggingface.co/Marqo/marqo-fashionSigLIP/resolve/$MARQO_REVISION/onnx/vision_model_int8.onnx",
        primaryChecksum = ModelVariantChecksum(
            expectedSizeBytes = 93_973_410L,
            sha256Hex = "dae6e934667af50590c3d0ca69c7b14edc71f4df1b4f670e5ba6bc623495b691",
        ),
    )

    val SEGFORMER_B0_CLOTHES = ModelSpec(
        kind = ModelKind.SEGFORMER_B0_CLOTHES,
        displayName = "SegFormer B0 Clothes Splitter (INT8)",
        fileName = "segformer_b0_clothes_int8.onnx",
        downloadUrl = "https://huggingface.co/Xenova/segformer_b0_clothes/resolve/$XENOVA_SEGFORMER_REVISION/onnx/model_quantized.onnx",
        primaryChecksum = ModelVariantChecksum(
            expectedSizeBytes = 4_384_537L,
            sha256Hex = "4f9d3e4fcf3e0b677ee0cf9810ebccdc7f478f9c69a60d38267bad598799ef73",
        ),
        acceptedPreStagedVariants = listOf(
            ModelVariantChecksum(
                expectedSizeBytes = 4_133_711L,
                sha256Hex = "90a0f0cc5896dea3f9217cbed784933153dc6aed5f1585de57b27f9352012fb0",
            ),
        ),
    )

    val LUMEN_CUTOUT = ModelSpec(
        kind = ModelKind.LUMEN_CUTOUT,
        displayName = "Lumen Cutout High-Res (INT8 LiteRT)",
        fileName = "lumen_cutout_1024_int8.tflite",
        downloadUrl = "https://huggingface.co/subhashhhhhh/lumen-cutout/resolve/$LUMEN_CUTOUT_REVISION/lumen_cutout_1024_int8.tflite",
        primaryChecksum = ModelVariantChecksum(
            expectedSizeBytes = 63_641_984L,
            sha256Hex = "fd14395fb39086a7299767108c3395248c90f913e5bca9f091c80ebf286b6eb3",
        ),
    )

    val FACE_LANDMARKER = ModelSpec(
        kind = ModelKind.FACE_LANDMARKER,
        displayName = "MediaPipe Face Landmarker (478-pt)",
        fileName = "face_landmarker.task",
        downloadUrl = "https://huggingface.co/litert-community/MediaPipe-FaceLandmarker/resolve/$FACE_LANDMARKER_REVISION/face_landmarker.task",
        primaryChecksum = ModelVariantChecksum(
            expectedSizeBytes = 3_758_596L,
            sha256Hex = "64184e229b263107bc2b804c6625db1341ff2bb731874b0bcc2fe6544e0bc9ff",
        ),
    )

    val YOLO_FASHION_SEG = ModelSpec(
        kind = ModelKind.YOLO_FASHION_SEG,
        displayName = "YOLOv8s-Seg Fashionpedia Instance Splitter",
        fileName = "yolov8s_seg_fashionpedia_sel_int8.onnx",
        downloadUrl = "https://huggingface.co/Samuel77/YOLOv8s-seg-fashionpedia/resolve/$YOLO_FASHION_REVISION/fp13_from_df2/best.pt",
        primaryChecksum = ModelVariantChecksum(
            expectedSizeBytes = 20_527_014L,
            sha256Hex = "04a3fcecc48ce63c18f29b48b34f4e4b891555a04edbb95f213b2005b572ba4b",
        ),
        bundledAssetPath = "models/yolov8s_seg_fashionpedia_sel_int8.onnx",
    )

    val SEGFORMER_B3_FASHION = ModelSpec(
        kind = ModelKind.SEGFORMER_B3_FASHION,
        displayName = "SegFormer B3 Fashion Parser (47-class INT8)",
        fileName = "segformer_b3_fashion_int8.onnx",
        downloadUrl = "https://huggingface.co/sayeed99/segformer-b3-fashion/resolve/$SEGFORMER_B3_REVISION/model.safetensors",
        primaryChecksum = ModelVariantChecksum(
            expectedSizeBytes = 90_130_966L,
            sha256Hex = "65d9469a7cf04e9a429f147e13fd61a07f7304db4fd8f9f8af43e5ba0d627ce4",
        ),
        bundledAssetPath = "models/segformer_b3_fashion_int8.onnx",
    )

    val SMOLVLM2_500M = ModelSpec(
        kind = ModelKind.SMOLVLM2_500M,
        displayName = "SmolVLM2-500M Multimodal Edge-VLM (LiteRT-LM)",
        fileName = "SmolVLM2-500M.litertlm",
        downloadUrl = "https://huggingface.co/litert-community/SmolVLM2-500M/resolve/$SMOLVLM2_REVISION/SmolVLM2-500M.litertlm",
        primaryChecksum = ModelVariantChecksum(
            expectedSizeBytes = 363_085_824L,
            sha256Hex = "7b432bbc0a5c54ba15ecb2f039a7711c1cfb1fe38badec01397a076b5043f74e",
        ),
        maxDownloadBytes = 512L * 1024L * 1024L,
    )

    val FUNCTION_GEMMA_270M = ModelSpec(
        kind = ModelKind.FUNCTION_GEMMA_270M,
        displayName = "FunctionGemma 270M-it (LiteRT-LM JSON Tool Router)",
        fileName = "functiongemma-270m-it.litertlm",
        downloadUrl = "https://huggingface.co/google/functiongemma-270m-it/resolve/main/functiongemma-270m-it.litertlm",
        primaryChecksum = ModelVariantChecksum(
            expectedSizeBytes = 285_000_000L,
            sha256Hex = UNVERIFIED_SHA256_PLACEHOLDER,
        ),
        isChecksumVerified = false,
        maxDownloadBytes = 512L * 1024L * 1024L,
    )

    val GEMMA_4_E2B = ModelSpec(
        kind = ModelKind.GEMMA_4_E2B,
        displayName = "Gemma 4 E2B-it Multimodal Vision+Audio (LiteRT-LM)",
        fileName = "gemma-4-E2B-it.litertlm",
        downloadUrl = "https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/resolve/main/gemma-4-E2B-it.litertlm",
        primaryChecksum = ModelVariantChecksum(
            expectedSizeBytes = 1_580_000_000L,
            sha256Hex = UNVERIFIED_SHA256_PLACEHOLDER,
        ),
        isChecksumVerified = false,
        maxDownloadBytes = 3_000_000_000L,
    )

    val MOONSHINE_TINY = ModelSpec(
        kind = ModelKind.MOONSHINE_TINY,
        displayName = "Moonshine Tiny Offline ASR",
        fileName = "moonshine_tiny_int8.onnx",
        downloadUrl = "https://huggingface.co/UsefulSensors/moonshine/resolve/main/onnx/merged/tiny/quantized/encoder_model.onnx",
        primaryChecksum = ModelVariantChecksum(
            expectedSizeBytes = 28_000_000L,
            sha256Hex = UNVERIFIED_SHA256_PLACEHOLDER,
        ),
        isChecksumVerified = false,
        maxDownloadBytes = 128L * 1024L * 1024L,
    )

    val POSE_LANDMARKER = ModelSpec(
        kind = ModelKind.POSE_LANDMARKER,
        displayName = "MediaPipe Pose Landmarker (Lite)",
        fileName = "pose_landmarker_lite.task",
        downloadUrl = "https://huggingface.co/litert-community/MediaPipe-PoseLandmarker/resolve/main/pose_landmarker_lite.task",
        primaryChecksum = ModelVariantChecksum(
            expectedSizeBytes = 5_800_000L,
            sha256Hex = UNVERIFIED_SHA256_PLACEHOLDER,
        ),
        isChecksumVerified = false,
        maxDownloadBytes = 64L * 1024L * 1024L,
    )

    private val byKind: Map<ModelKind, ModelSpec> = mapOf(
        ModelKind.FASHION_SIGLIP_Q4F16 to FASHION_SIGLIP_Q4F16,
        ModelKind.FASHION_SIGLIP_INT8 to FASHION_SIGLIP_INT8,
        ModelKind.SEGFORMER_B0_CLOTHES to SEGFORMER_B0_CLOTHES,
        ModelKind.YOLO_FASHION_SEG to YOLO_FASHION_SEG,
        ModelKind.SEGFORMER_B3_FASHION to SEGFORMER_B3_FASHION,
        ModelKind.LUMEN_CUTOUT to LUMEN_CUTOUT,
        ModelKind.FACE_LANDMARKER to FACE_LANDMARKER,
        ModelKind.POSE_LANDMARKER to POSE_LANDMARKER,
        ModelKind.SMOLVLM2_500M to SMOLVLM2_500M,
        ModelKind.FUNCTION_GEMMA_270M to FUNCTION_GEMMA_270M,
        ModelKind.GEMMA_4_E2B to GEMMA_4_E2B,
        ModelKind.MOONSHINE_TINY to MOONSHINE_TINY,
    )

    fun specFor(kind: ModelKind): ModelSpec = byKind.getValue(kind)

    fun isAllowedHuggingFaceHost(host: String): Boolean {
        val normalized = host.trim().lowercase(Locale.ROOT)
        return normalized == "huggingface.co" ||
            normalized == "hf.co" ||
            normalized.endsWith(".huggingface.co") ||
            normalized.endsWith(".hf.co")
    }
}

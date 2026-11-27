# 03 — Vision, Perceptual Color & On-Device ML Pipeline

This document specifies Layers 1, 2, and 3—including how FitFolio leverages the latest November 2026 edge-AI runtimes while respecting strict offline, zero-cost, and single-model-in-RAM constraints.

---

## 1. Layer 1: Clean Capture, Cutout & True-Color Extraction

*Executes once per garment at ingestion (or ephemerally in Store Scanner mode).*

### 1.1 Image Ingestion & Downscaling
- **Live Camera:** **CameraX `1.6.2`** (`CameraPipe` backend) with a subtle alignment overlay and sharpness/exposure check (`>= 512×512 px` subject area).
- **Gallery Batch Import:** Android **System Photo Picker** (`PickMultipleVisualMedia`) — zero storage permissions required.
- **Downscaling Guard:** Resize incoming 12–50 MP images using `BitmapFactory.Options.inSampleSize` / `ImageDecoder` so max dimension is **`1024 px`** prior to segmentation, preventing OOM spikes.

### 1.2 Subject Segmentation (2-Tier Strategy)
1. **Universal Default — ML Kit Subject Segmentation (`play-services-mlkit-subject-segmentation`):**
   - ~200 KB APK impact (Play Services downloads ~10 MB on first use).
   - Works reliably across all Snapdragon, MediaTek Dimensity, Exynos, and Google Tensor SoCs.
   - Strips bedsheets, floor tiles, and room walls into a clean alpha-masked foreground PNG/WebP.
2. **Optional High-Res Pro Mode — Lumen Cutout (`subhashhhhhh/lumen-cutout`):**
   - Open-source **INT8 (`A8W8`) Quantization-Aware Distilled BiRefNet-lite** (`lumen_cutout_1024_int8.tflite`, `~61 MB`).
   - Rewritten without unsupported 5D/6D ops, deformable convolutions, or cyclic rolls so it runs **100% on-NPU** via LiteRT AOT binaries on supported Snapdragon chips (`~23.7 ms` on Snapdragon 8 Elite Gen 5, `~31.1 ms` on Snapdragon 8 Elite, `~182 ms` on Snapdragon 7 Gen 1).
   - Kept **strictly optional** in Settings because AOT NPU binaries are Snapdragon-specific (skip SM8250) and MediaTek compilers reject its per-head attention.

### 1.3 Perceptual CIELAB / OKLCH Color Extraction
Warm indoor bedroom bulbs turn white tees yellow/cream in raw RGB. FitFolio fixes this mathematically:
1. **Mask & Trim:** Read only foreground pixels (`alpha > 200`); discard the outer 2px border and lowest 10% luminance fringe pixels to ignore cast shadows.
2. **Mild Grey-World White Balance:** Normalize foreground RGB channels gently (`scale clamped to [0.85, 1.15]`) so pure whites don't drift into `BEIGE_KHAKI` under 2700K LEDs while preserving true warm-toned garments.
3. **CIELAB Conversion & K-Means (`K=3`):** Convert balanced pixels to **CIELAB** (`L*, a*, b*`). Run fast 10-iteration K-Means (`K=3`) on downsampled (`128×128`) masked pixels.
4. **20-Bucket Vocabulary Snap:**
   - Primary cluster (`largest pixel weight`, ignoring tiny logo patches `< 8%`) snaps via minimum ΔE (CIELAB Euclidean distance) to the **20-Color Fashion Vocabulary**.
   - Secondary cluster (`>= 18%` coverage and distinct bucket) populates `secondary_color` (critical for two-tone sneakers like *White & Blue* or *White & Black* and striped shirts).
   - **1-Tap UI Swatch Override:** Ingestion confirmation shows the top 3 nearest color chips so the user can fix lighting edge cases in 1 tap.

---

## 2. Layer 2: Fashion-Native Vision Auto-Tagger

### 2.1 Why `Marqo-FashionSigLIP` (Vision Tower Only)
- **Model:** `Marqo/marqo-fashionSigLIP` (150M params, Apache 2.0), trained with Generalized Contrastive Learning across 7 fashion modalities (titles, descriptions, colors, materials, categories, details, keywords).
- Beats FashionCLIP 2.0 by **+57% recall@1** (text-to-image), **+11% precision@1** (category), and **+13% precision@1** (sub-category), and avoids MobileCLIP2's restrictive `apple-amlr` license.
- **Vision-Only Optimization:** Shipping `text_model.onnx` wastes ~441 MB on-device for static labels. Instead, a PC build script pre-computes all text embeddings once.

### 2.2 Build-Time Pre-Baked Attribute Matrix (`~250 KB`)
On your development PC (`scripts/export_attribute_matrix.py`):
1. Define ~120–140 structured fashion prompts grouped by schema axis:
   - **Slot & Subcategory:** `"a photo of a solid crewneck t-shirt"`, `"a photo of an oversized hoodie"`, `"a photo of wide-leg pleated trousers"`, `"a photo of dark wash straight jeans"`, `"a photo of minimalist white leather sneakers"`, `"a photo of running sports shoes"`, etc.
   - **Fabric:** `"heavyweight cotton fleece"`, `"athletic polyester mesh"`, `"structured raw denim"`, `"woven chino twill"`, `"oxford cotton poplin"`, `"ribbed knit sweater"`.
   - **Pattern:** `"solid plain unpatterned garment"`, `"subtle thin stripes or micro-check"`, `"bold large graphic print or loud pattern"`.
   - **Fit:** `"slim tailored fit"`, `"regular standard fit"`, `"oversized boxy relaxed baggy fit"`.
2. Encode all prompts through `Marqo-FashionSigLIP` text tower, L2-normalize each vector (`512-dim`), and serialize as a compact binary file **`fashion_prompts_fp16.bin`** (`130 × 512 × 2 bytes ≈ 133 KB`) + JSON label manifest in `app/src/main/assets/`.

### 2.3 On-Device Inference via ONNX Runtime Mobile (`QNN` + `XNNPACK`)
1. **Canvas Normalization:** Composite the alpha cutout onto a pure `#FFFFFF` canvas (matching Marqo's e-commerce training distribution) and resize/normalize to `224×224` (SigLIP `[0.5, 0.5, 0.5]` mean/std).
2. **Execution Provider Selection:**
   - **Snapdragon SoCs:** Use **`onnxruntime-android-qnn`** targeting the Hexagon HTP NPU backend (recall: **NNAPI is deprecated in Android 15+**).
   - **Non-Snapdragon / Fallback:** Fall back cleanly to **XNNPACK CPU** multi-threaded execution.
   - Compare `vision_model_q4f16.onnx` (`53.7 MB`) vs `vision_model_int8.onnx` (`94 MB`) during Phase 2 SoC benchmarking before locking default.
3. **Zero-Typing Auto-Fill:**
   - Run vision forward pass → obtain L2-normalized `512-dim` vector `v_i`.
   - Single matrix multiply `scores = v_i · M_prompts^T` (`< 1 ms` in Kotlin/NDK).
   - Take argmax per axis, apply **Category-Driven Smart Defaults** (see Doc 05), store `v_i` as a `1024-byte` `float16` BLOB in Room, and **immediately close the ORT session**.

---

## 3. Layer 3: On-Device Facial Undertone & Contrast Calibration

*Runs once during onboarding (or re-calibrated in Settings) in natural daylight.*

1. **Capture Prompt:** Front-facing camera prompt instructing *"Face a window in even natural daylight; avoid yellow room bulbs."*
2. **MediaPipe Face Landmarker (`com.google.mediapipe:tasks-vision`):**
   - Extracts **478 3D facial landmarks** locally on CPU/GPU.
   - Defines safe polygon masks on **left cheek, right cheek, and center forehead** (strictly excluding under-eye shadows, eyebrows, beard/stubble zones if detected via texture variance, and lips) plus a **hairline/eyebrow sample**.
3. **CIELAB Trait Extraction:**
   - Compute median `L*, a*, b*` across cheek/forehead skin polygons (median resists specular highlights/acne spots).
   - **`skin_depth`:** From `L*` (`Light`, `Medium`, `Deep`).
   - **`undertone`:** From `a* / b*` warmth balance & hue angle `arctan2(b*, a*)` (`Warm`, `Cool`, `Neutral`).
   - **`value_contrast`:** `|L*_skin - L*_hair_or_brow|` (`Low`, `Medium`, `High`).
4. **Mapping to `user_color_profile`:**
   - Populate initial `face_modifier ∈ [-0.8, +0.8]` across the 20 color buckets (applied **exclusively to Tops and Outer Layers**, never bottoms or shoes).
   - Expose a 2-minute visual calibration screen where the user can tap `+1 Flatters me / 0 Neutral / -1 Washes me out` (`USER_OVERRIDE` takes precedence over `AUTO_SCAN`).

---

## 4. Optional Nov 2026 Zero-Cost Edge-LLM Tier (`AICore` / `LiteRT-LM`)

While FitFolio's core matching is **100% deterministic + SigLIP + `<3 MB` VICTOR**, late-2026 Android introduces **free, completely offline on-device LLMs** via two paths. FitFolio treats these as **strictly optional, progressive enhancements** (graceful degradation on mid-range phones):

| Path | Availability | Runtime Footprint |
| :--- | :--- | :--- |
| **ML Kit GenAI (`Prompt API` / `Image Description`) via `AICore` (Gemini Nano)** | Supported Pixels & flagships | **0 MB in APK / app storage** (system-managed by `AICore`, zero internet for inference) |
| **LiteRT-LM `0.12.0` (`Gemma 4 E2B` / `Qwen` `.litertlm`)** | Opt-in power-user download on 8GB+ RAM phones | ~1.5–2.5 GB private storage, MTP GPU/NPU decode |

### The 3 High-Value Edge-LLM Hooks (Never Daily Ranking!)
1. **Ambiguous Ingestion Fallback:** If `Marqo-FashionSigLIP` softmax confidence margin on `subcategory` is below threshold (`< 0.08`, e.g., cultural wear like *kurta*, *nehru jacket*, or complex layered pieces), offer a 1-tap **"Ask On-Device AI"** button using ML Kit GenAI Prompt API (multimodal) to classify fabric/formality/fit once.
2. **Natural-Language Wildcard Occasion & Trip Parser:** On the Outfit / Packing screen, let users type *"Rooftop mixer in 29°C humidity, smart-casual"* and run constrained JSON decoding to compile a structured `Context` (`lane`, `formality_min/max`, `warmth_cap`, `preferred_fabrics`) that the **deterministic engine** then solves exhaustively.
3. **On-Tap Styling Nuance & Gap Critique:** On an outfit detail card or Store Scanner result, optionally generate 1–2 lines of micro-styling advice (*"Leave the blue shacket unbuttoned over the black tee; tuck or half-tuck if wearing pleated trousers"*).

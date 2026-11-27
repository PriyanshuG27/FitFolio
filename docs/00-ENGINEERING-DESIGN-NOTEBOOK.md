# Engineering Design Notebook: Local-First, On-Device Android Wardrobe Intelligence Engine

**Document Version:** 1.1 (Late-November 2026 Specification — Updated with Phase 0 Empirical Learnings & Verified Nov 2026 Android/Edge-AI Stack)  
**Target Platform:** Native Android (`Kotlin 2.2+` + `Jetpack Compose BOM 2026.11.01` + `Room 3.0.3` + On-Device ML)  
**Core Mandate:** Deliver state-of-the-art, personally calibrated outfit matching and closet utilization at **\$0 recurring cost**, **0 cloud LLM dependencies**, **0 image-generation APIs**, and **100% on-device privacy**.

> [!NOTE]
> This master notebook preserves the full Architecture Decision Record (ADR) and system blueprint while incorporating two major November 2026 upgrades:
> 1. **Phase 0 Real-Closet Validated Rules:** Fixes discovered during live testing on a 27-archetype Gen-Z/college wardrobe (tailored-relaxed silhouettes, all-black texture monochrome, hoodie-layer clash vetoes, brown-knit vs. brown-shoe differentiation, and greedy diversity reranking).
> 2. **Verified Late-2026 Tech Stack:** Updated to Android 17 (`compileSdk 37`), Jetpack Compose `2026.11.01` (**Material 3 Expressive**), **Navigation 3**, **Room 3.0.3** (`androidx.room3`), **CameraX 1.6.2** (CameraPipe), **Glance 1.2.0**, **LiteRT 2.4.0** (`CompiledModel` API), **ONNX Runtime 1.32.0 / QNN EP** (replacing deprecated NNAPI), and **optional** zero-cost on-device GenAI via **ML Kit GenAI (`AICore` / Gemini Nano)** or **LiteRT-LM `0.12.0`**.

---

## 1. Problem Definition, Scope & Constraints

### 1.1 The Core Problem
Human wardrobe bottlenecks at 8:00 AM are rarely about lacking clothes—they are **combinatorial recall failures**. Users default to the same 20% of their closet because they forget which shirts pair cleanly with which jeans, trousers, layers, and shoes. Most DIY non-LLM matchers fail because they treat fashion as naive color-wheel geometry or misuse visual similarity models.

### 1.2 Target User Lanes & Objectives
The system is scoped to **5 grounded daily lanes** rather than editorial high fashion:
1. **College** (everyday smart-casual / relaxed streetwear)
2. **Regular** (errands, casual hanging out)
3. **Gym** (strictly partitioned athletic wear)
4. **Dates** (sharper fits, higher formality floor, flattering face-proximity colors)
5. **Friends Outings** (elevated casual / relaxed streetwear)

**Primary Goals:**
- **High-Precision Combinatorial Coverage:** Exhaustively evaluate all clean combinations in a personal closet (typically 30–150 active items, yielding 1,000–15,000 outfits) in **under 30 milliseconds** so forgotten, high-scoring combinations surface reliably.
- **Novelty With Guardrails:** Actively recommend *untried* combinations, strictly gated so the system never outputs rule-breaking or embarrassing outfits, and deduplicated/diversified so black-heavy closets don't bury variety.
- **"Looks Good On Me" Verification:** Acknowledge upfront that **no offline model can judge body drape, shoulder fit, or fabric hang from flat-lay garment photos alone**. Solve this by separating *Objective Styling Rules* (Day 1) from *Personal Calibration* (on-device skin undertone/contrast analysis + mirror-verified feedback graph).
- **Minimal, Progressive Friction:** Zero multi-hour cataloging marathons; ~10 seconds per item via lazy ingestion, Android Photo Picker batch import, local auto-tagging, and category-driven smart defaults.

### 1.3 Non-Negotiable Technical Constraints
- **Zero Paid APIs:** No OpenAI, cloud Gemini, Claude, or paid vision/try-on endpoints.
- **Zero Cloud Lock-In:** All garment photos, embeddings, and wear logs stay inside private Android storage.
- **On-Device Compute Only:** All segmentation, embedding, face-undertone, compatibility, and optional edge-LLM inference execute strictly on phone CPU/GPU/NPU.
- **External Network Scope:** Strictly optional lightweight weather GET call (cached locally for 6 hours).

---

## 2. Architecture Decision Record (ADR): Late-November 2026 Stack

| Subsystem | Selected Solution (Nov 2026) | Rejected Alternatives | Exact Rationale |
| :--- | :--- | :--- | :--- |
| **App Form Factor** | **Native Android (`Kotlin 2.2+`, `compileSdk 37`, Compose BOM `2026.11.01`)** | Mobile PWA; Desktop Web; Capacitor Hybrid | PWAs risk IndexedDB eviction, OOM WebGPU crashes on 50–100 MB ML models + high-res photos, and lack native **Glance** widgets or **AICore** access. |
| **UI & Navigation** | **Material 3 Expressive + Jetpack Navigation 3** | Legacy Fragment Nav / Nav 2 | **Material 3 Expressive** delivers fluid modern layouts; **Navigation 3** owns the back stack as declarative Compose state with native adaptive multi-pane support. |
| **Persistence** | **Room `3.0.3` (`androidx.room3` + KSP)** | Legacy Room 2.x / Realm / Raw SQLite | Room 3.0.3 is Kotlin-first with KSP codegen, clean `FloatArray` / `ByteArray` converters for `float16` embeddings, and zero-overhead local queries. |
| **Camera & Media** | **CameraX `1.6.2` (CameraPipe) + System Photo Picker + Coil `3.6.3`** | Legacy Camera1/2; broad `READ_MEDIA_IMAGES` permission | CameraPipe improves shot-to-cutout latency; Photo Picker avoids invasive storage permissions; Coil 3 gives fast coroutine WebP decoding. |
| **Background Removal** | **ML Kit Subject Segmentation** (default) + optional **Lumen Cutout** (`subhashhhhhh/lumen-cutout`) | remove.bg API; WASM rembg | remove.bg shuts down standalone / moves to Canva Dec 1, 2026 and is cloud/paid. ML Kit (~200 KB APK) works universally; Lumen Cutout (61 MB INT8 BiRefNet-lite) runs 1024×1024 in **23.7 ms** on Snapdragon 8 Elite Gen 5 NPU. |
| **Vision Encoder & Auto-Tagging** | **Marqo-FashionSigLIP Vision Tower (`q4f16` 53.7 MB / `int8` 94 MB)** + **250 KB Pre-Baked Attribute Matrix** | Full Dual-Encoder; FashionCLIP 2.0; General SigLIP 2; MobileCLIP2 | Skipping the 441 MB text encoder cuts footprint drastically while preserving +57% recall@1 over FashionCLIP 2.0 under Apache 2.0. |
| **On-Device ML Runtimes** | **ONNX Runtime Mobile `1.32.0` (`onnxruntime-android-qnn` + XNNPACK)** + **LiteRT `2.4.0` (`CompiledModel` API)** | **NNAPI**; Legacy TFLite `Interpreter` | **NNAPI was officially deprecated in Android 15**; **QNN EP** targets Qualcomm Hexagon NPU directly, while **LiteRT 2.4.0 `CompiledModel`** replaces legacy `Interpreter` across CPU/GPU/NPU. |
| **Optional Edge LLM (Hybrid Edges)** | **ML Kit GenAI (`AICore` / Gemini Nano)** or **LiteRT-LM `0.12.0`** (opt-in only) | Mandatory Cloud LLM; LLM for daily outfit ranking | Zero-cost and 100% offline. Strictly limited to ambiguous garment tagging fallback, natural-language `Context` parsing, and optional styling tips—never daily combinatorial ranking. |
| **Color Representation** | **CIELAB / OKLCH Foreground K-Means** + Grey-World WB → **20 Discrete Color Buckets** | Raw RGB/Hex Distance; Naive Color-Wheel Math | Eliminates bedroom LED color shifts and avoids "traffic-cone" complementary-hue clashes. |
| **Compatibility Scoring** | **4-Signal Hybrid Ensemble + Diversity Reranker** | Cosine Similarity; Pure Rules; Uncapped Neural Model | Cosine similarity matches *similar* items rather than *compatible* ones; uncapped neural models inherit Polyvore womenswear bias. |
| **Face Calibration** | **MediaPipe Tasks Vision Face Landmarker** (478 3D landmarks) | Cloud selfie APIs (Style DNA) | 100% local cheek/forehead/hairline CIELAB sampling; never uploads selfies. |
| **Weather Context** | **Open-Meteo** (non-commercial) / **WeatherAPI.com** (commercial) | OpenWeatherMap subscription | Open-Meteo is free CC BY 4.0 (10k/day) for personal/open-source; WeatherAPI.com gives 100k/mo free for commercial apps. |
| **Home Widget** | **Jetpack Glance `1.2.0` (`glance-material3`)** | Legacy RemoteViews XML | Native Compose-style morning outfit card with 1-tap **Shuffle** and **Wore It**. |

---

## 3. High-Level 5-Layer Pipeline

```mermaid
flowchart LR
    A["Layer 1: Capture & Cutout<br/>CameraX 1.6.2 / Photo Picker<br/>ML Kit / Lumen Cutout<br/>CIELAB 20-Color Snap"] --> B["Layer 2: Vision Brain<br/>Marqo-FashionSigLIP (QNN/CPU)<br/>250KB Prompt Matrix -> 512d fp16<br/>Optional AICore Fallback"]
    B --> DB[(Room 3.0.3 SQLite<br/>+ WebP Cutouts)]
    C["Layer 3: Context & Face<br/>MediaPipe 478 Landmarks<br/>Open-Meteo 6h Cache"] --> D["Layer 4: 4-Signal Ensemble (<30ms)<br/>1. Hard Vetoes<br/>2. Rules + 20x20 Color + Silhouettes<br/>3. LiteRT 2.4.0 VICTOR/MID (<=30%)<br/>4. Pairwise Taste Graph + UCB1 + MMR"]
    DB --> D
    D --> E["Layer 5: Daily Action Shell<br/>Morning Feed & Lock-One-Item<br/>Store Scanner & Trip Packing<br/>Glance 1.2.0 Widget"]
    E -->|Wore / Swap / Never Pair| DB
```

---

## 4. Deep-Dive Document Index

Rather than crowding all implementation details into a single file, every subsystem is specified in full in its own dedicated document:

1. **[01-COMPETITIVE-AUDIT-AND-MOAT.md](01-COMPETITIVE-AUDIT-AND-MOAT.md)** — Late-2026 competitive matrix, pricing ceilings, licensing risks (SHIFT15M / Polyvore / Open-Meteo), and FitFolio's defensible moat.
2. **[02-ANDROID-APP-ARCHITECTURE-AND-STACK.md](02-ANDROID-APP-ARCHITECTURE-AND-STACK.md)** — Module graph, Gradle dependencies, Material 3 Expressive + Navigation 3 patterns, RAM/APK/storage budgets, and `QNN` packaging rules.
3. **[03-VISION-COLOR-AND-ML-PIPELINE.md](03-VISION-COLOR-AND-ML-PIPELINE.md)** — Segmentation pipelines, CIELAB extraction, Marqo-FashionSigLIP pre-baked text matrix generation, MediaPipe face undertone math, and optional AICore/LiteRT-LM edge integrations.
4. **[04-SCORING-ENGINE-AND-TASTE-GRAPH.md](04-SCORING-ENGINE-AND-TASTE-GRAPH.md)** — Complete Stage 1–4 equations, `20×20` color matrix rules, Phase 0 fixes, greedy MMR diversity reranker, `VICTOR`/`MID` training spec, and UCB1 exploration.
5. **[05-DATA-MODEL-AND-STORAGE.md](05-DATA-MODEL-AND-STORAGE.md)** — Room 3.0.3 SQLite DDL, duplicate/stock-count handling, expanded smart defaults, and local ZIP backup schema.
6. **[06-UX-FLOWS-WIDGETS-AND-SOLVERS.md](06-UX-FLOWS-WIDGETS-AND-SOLVERS.md)** — Every user flow, Store Scanner logic, automatic laundry cooldowns, Set-Cover Trip Packing solver, and Glance 1.2.0 widget spec.
7. **[07-TESTING-BENCHMARKS-AND-ROADMAP.md](07-TESTING-BENCHMARKS-AND-ROADMAP.md)** — Phase 0 validation results, SoC benchmark matrix, test strategy, and Phases 1–3 roadmap.

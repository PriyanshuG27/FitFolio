# 07 — Testing Strategy, Benchmarks & Phased Roadmap

## 1. Phase 0 Falsification Smoke Test — Completed & Passed

Before creating any Android module, Phase 0 tested Stage 1 vetoes and Stage 2 rules in [`phase0_smoke_test/`](../phase0_smoke_test/).

### Verified Test Runs (`Python 3.13.3`)

| Test Target | Combos Evaluated | Passed Vetoes | Latency | Key Findings |
| :--- | :---: | :---: | :---: | :--- |
| **`sample_closet.json` (18 items, `COLLEGE` 21°C)** | 384 | 102 | **5.07 ms** | Caught and fixed `Navy + Navy` top/layer crowding and `HEAVY` wool jacket crowding at 21°C. |
| **`sample_closet.json` (18 items, `DATE` 15°C)** | 384 | 54 | **2.76 ms** | Verified 8/8 hard veto assertions (`lane_lock`, `double_denim_low_contrast`, `pattern_clash`, bridge `formality_band`, `rain_sensitive_footwear`, `weather_requires_warm_layer`, `fabric_clash`). |
| **`user_closet.json` (27 archetypes w/ 5 real shoes, `COLLEGE` 21°C)** | 1,440 | 976 | **37.86 ms** | Blocked `Black Sports Shoes` via `lane_lock` (288 combos); added `bulky_hoodie_layer`, tailored-relaxed `Korean Pants` silhouettes, `BROWN_TAN` top-vs-shoe split, and greedy diversity reranking. |
| **`user_closet.json` (`DATE` 18°C)** | 1,440 | 180 | **9.30 ms** | Cleanly surfaced shirts, brown/green pullovers, straight/baggy trousers, Korean pants, and two-tone/grey sneakers across all 15 slots. |
| **Scale Stress Benchmark (54 items)** | **25,920** | 6,318 | **323.19 ms** | ~12.4 µs/combo in pure Python → confirms native Kotlin bitmask evaluation will comfortably stay **`< 30 ms`** for 15,000 combos. |

---

## 2. Phase 1–3 Verification & Benchmarking Matrix

### 2.1 Automated Test Suite (Android)
1. **`:core:scoring` Pure JVM Unit Tests:**
   - Port all 8+ Phase 0 guardrail assertions + greedy MMR diversity + Set-Cover Packing + Pairwise Graph updates to JUnit 5 / Kotest (`0` Android dependencies, runs in `< 2s`).
2. **`:core:database` Room `3.0.3` Tests:**
   - In-memory SQLite DAO tests covering `float16` BLOB round-trips, `item_pair_graph` lexicographical key ordering, cooldown expiration queries, and ZIP backup/restore integrity.
3. **Sequential RAM & Lifecycle Tests:**
   - Assert via `Mutex` / instrumentation memory snapshots that ML Kit Segmentation and ONNX Runtime Vision sessions are **never resident concurrently**.

### 2.2 Required On-Device SoC Benchmarks (Before Locking Phase 2/3 Defaults)
Because real phone latency varies sharply across Qualcomm, MediaTek, and Tensor silicon, Phase 2/3 must measure on target hardware:

| Component | Variants to Benchmark | Target Metric |
| :--- | :--- | :--- |
| **Marqo-FashionSigLIP Vision** | `vision_model_q4f16.onnx` (53.7 MB) vs `vision_model_int8.onnx` (94 MB) on **ONNX Runtime QNN EP** vs **XNNPACK CPU** | `< 800 ms` per garment ingestion; check embedding cosine drift `< 0.02` vs FP32 reference. |
| **Segmentation** | **ML Kit Subject Segmentation** vs **Lumen Cutout** (`lumen_cutout_1024_int8.tflite`) | Cutout quality on dark clothes on dark bedsheets + `< 300 ms` latency. |
| **Stage 3 Neural Head** | **LiteRT `2.4.0` `CompiledModel`** (`Accelerator.CPU` vs `GPU`) on 1,000-outfit batch | `< 10 ms` total batch latency. |
| **Menswear Dataset Audit** | Filtered counts in **SHIFT15M** + **Polyvore Outfits** | Verify clean menswear/unisex outfit count before training `VICTOR[MTL]`. |

---

## 3. Phased Execution Roadmap

### Phase 0: Falsification Smoke Test — **DONE**
- Pure Python Stage 1 + Stage 2 rules validated against synthetic and real 27-archetype wardrobes.

### Phase 1: Core Android App & Feedback Loop (MVP)
- Scaffold multi-module Android project (`compileSdk 37`, Kotlin `2.2+`, Compose BOM `2026.11.01`, Material 3 Expressive, Navigation 3, Room `3.0.3`, Hilt `2.60.1+`).
- Port validated Phase 0 scoring engine + diversity reranker + pairwise taste graph + UCB1 radar to `:core:scoring`.
- Integrate CameraX `1.6.2` + System Photo Picker + ML Kit Subject Segmentation + CIELAB 20-color snapping + Category Smart Defaults.
- Ship Morning Feed, Lock-One-Item builder, 3-button feedback, Auto-Laundry cooldowns (`stock_count`), and 1-tap local ZIP backup.

### Phase 2: Zero-Typing Vision Brain, Weather & Store Scanner
- Add Wi-Fi WorkManager downloader (SHA-256 verified) for `Marqo-FashionSigLIP` vision tower + pre-baked 250 KB attribute matrix on **ONNX Runtime `onnxruntime-android-qnn`** / XNNPACK fallback.
- Integrate Open-Meteo (6-hour `weather_cache`) + rain/warmth gating.
- Ship **"Should I Buy This?"** Store Rack Scanner.

### Phase 3: The Unbeatable Moat & Nov 2026 Polish
- Integrate **MediaPipe Face Landmarker** (478 landmarks) for local daylight undertone/contrast calibration.
- Train and deploy `< 3 MB` `VICTOR[MTL]` compatibility + weakest-piece diagnosis head via **LiteRT `2.4.0` `CompiledModel`**.
- Ship **Jetpack Glance `1.2.0`** Home-Screen Widget and **Set-Cover Trip Packing Solver**.
- Add optional progressive enhancements: **Lumen Cutout** high-res NPU toggle + **ML Kit GenAI (`AICore` / Gemini Nano)** or **LiteRT-LM** edge hooks for wildcard occasion parsing and ambiguous cultural garment tagging.

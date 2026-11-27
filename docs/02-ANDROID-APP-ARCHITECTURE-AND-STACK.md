# 02 — Android App Architecture & Late-2026 Tech Stack

## 1. Verified Toolchain & Dependencies (November 2026)

FitFolio targets **Android 17 (`compileSdk = 37`, `targetSdk = 37`)** with **`minSdk = 24`** (required by LiteRT `2.4.0`), built on **Kotlin `2.2+`**, **JDK 17+**, and **AGP `9.x`** (minimum `8.9.0-rc01` for API 37).

### Recommended `gradle/libs.versions.toml` Blueprint

```toml
[versions]
kotlin = "2.2.20"
agp = "9.3.0"
composeBom = "2026.11.01"        # Maps Core Compose 1.13.x + Material 3 Expressive
room3 = "3.0.3"                  # Kotlin-first androidx.room3 (KSP only)
camerax = "1.6.2"                # CameraPipe capture backend
glance = "1.2.0"                 # Material 3 App Widgets
navigation3 = "1.3.0-alpha05"    # Declarative state-owned Compose navigation (pin latest stable/RC at build time)
work = "2.11.2"
coil = "3.6.3"
hilt = "2.60.1"                  # 2.60.1+ required for Kotlin 2.2/2.4 metadata compatibility
litert = "2.4.0"                 # CompiledModel API
ortQnn = "1.29.0"                # Align with latest compatible onnxruntime-android / -qnn AAR (core ORT 1.32.0)
mediapipe = "0.10.21"            # com.google.mediapipe:tasks-vision
mlkitSeg = "16.0.0-beta1"        # play-services-mlkit-subject-segmentation
litertLm = "0.12.0"              # Optional offline Edge-LLM orchestration
kotlinxSerialization = "1.8.0"

[libraries]
compose-bom = { group = "androidx.compose", name = "compose-bom", version.ref = "composeBom" }
compose-ui = { group = "androidx.compose.ui", name = "ui" }
compose-material3 = { group = "androidx.compose.material3", name = "material3" }

room3-runtime = { group = "androidx.room3", name = "room3-runtime", version.ref = "room3" }
room3-compiler = { group = "androidx.room3", name = "room3-compiler", version.ref = "room3" }

camerax-core = { group = "androidx.camera", name = "camera-core", version.ref = "camerax" }
camerax-camera2 = { group = "androidx.camera", name = "camera-camera2", version.ref = "camerax" }
camerax-lifecycle = { group = "androidx.camera", name = "camera-lifecycle", version.ref = "camerax" }
camerax-view = { group = "androidx.camera", name = "camera-view", version.ref = "camerax" }

glance-appwidget = { group = "androidx.glance", name = "glance-appwidget", version.ref = "glance" }
glance-material3 = { group = "androidx.glance", name = "glance-material3", version.ref = "glance" }

nav3-ui = { group = "androidx.navigation3", name = "navigation3-ui", version.ref = "navigation3" }
nav3-core = { group = "androidx.navigation3", name = "navigation3-core", version.ref = "navigation3" }

work-ktx = { group = "androidx.work", name = "work-runtime-ktx", version.ref = "work" }
coil-compose = { group = "io.coil-kt.coil3", name = "coil-compose", version.ref = "coil" }
coil-okhttp = { group = "io.coil-kt.coil3", name = "coil-network-okhttp", version.ref = "coil" }

hilt-android = { group = "com.google.dagger", name = "hilt-android", version.ref = "hilt" }
hilt-compiler = { group = "com.google.dagger", name = "hilt-compiler", version.ref = "hilt" }

litert = { group = "com.google.ai.edge.litert", name = "litert", version.ref = "litert" }
litert-gpu = { group = "com.google.ai.edge.litert", name = "litert-gpu", version.ref = "litert" }
onnxruntime-qnn = { group = "com.microsoft.onnxruntime", name = "onnxruntime-android-qnn", version.ref = "ortQnn" }
mediapipe-vision = { group = "com.google.mediapipe", name = "tasks-vision", version.ref = "mediapipe" }
mlkit-subject-seg = { group = "com.google.android.gms", name = "play-services-mlkit-subject-segmentation", version.ref = "mlkitSeg" }
litert-lm = { group = "com.google.ai.edge.litertlm", name = "litertlm-android", version.ref = "litertLm" }
```

> [!IMPORTANT]
> **Critical 2026 Build Pitfalls to Avoid:**
> 1. **Do NOT mix bundled LiteRT (`com.google.ai.edge.litert:litert`) with Play Services LiteRT (`play-services-litert`)** in the same build variant—this causes APK bloat and runtime conflicts.
> 2. **QNN `.so` Packaging:** When bundling `onnxruntime-android-qnn`, configure `packaging { jniLibs { useLegacyPackaging = true } }` in `app/build.gradle.kts` so Qualcomm QNN HTP native libraries extract properly for `dlopen`.
> 3. **Never use `addNnapi()` on Android 15+:** NNAPI was officially deprecated in Android 15. Route ONNX Runtime to **QNN EP** (Snapdragon Hexagon NPU) with **XNNPACK CPU** fallback, and route `.tflite` heads to **LiteRT `CompiledModel` (`Accelerator.GPU` / `CPU` / `NPU`)**.
> 4. **Hilt `2.60.1+`:** Required when compiling alongside libraries emitting Kotlin 2.4-era metadata (`Provided Metadata instance has version 2.4.0`).

---

## 2. Clean Multi-Module Architecture

```
FitFolio/
├── app/                         # Application entry, Hilt graph, Nav3 root host, WorkManager init
├── core/
│   ├── model/                   # Pure Kotlin domain models (Garment, Outfit, Context, ColorBucket20)
│   ├── database/                # Room 3.0.3 entities, DAOs, TypeConverters (fp16 BLOB, bitmasks), ZIP backup
│   ├── scoring/                 # Pure-Kotlin Stage 1 Vetoes, Stage 2 Rules, Stage 4 Pairwise Graph, MMR, Packing Solver
│   ├── ml/                      # Sequential pipeline: ML Kit / Lumen Cutout, CIELAB K-Means, ORT Vision, MediaPipe, LiteRT VICTOR, optional AICore/LiteRT-LM
│   └── weather/                 # Open-Meteo / WeatherAPI client + 6-hour local cache
├── feature/
│   ├── morningfeed/             # Daily top picks, Untried Match badges, Weakest-Piece card, 3-button feedback
│   ├── wardrobe/                # Closet grid, lazy ingestion (CameraX + Photo Picker), Lock-One-Item, Laundry reset
│   ├── scanner/                 # "Should I Buy This?" store rack scanner
│   ├── packing/                 # Trip Packing Set-Cover UI
│   └── onboarding/              # Daylight face-undertone scan + manual color override chips
└── widget/                      # Jetpack Glance 1.2.0 Material 3 home-screen widget
```

**Architectural Boundary Rule:** `:core:scoring` must remain **100% pure Kotlin (`kotlin-stdlib` only, zero `android.*` imports)** so the exact scoring engine can be unit-tested on the JVM in milliseconds and kept 1:1 with [`phase0_smoke_test/scorer.py`](../phase0_smoke_test/scorer.py).

---

## 3. Navigation 3 & Material 3 Expressive UI

- **Navigation 3 (`androidx.navigation3`):** Instead of opaque string routes inside `NavController`, FitFolio owns its back stack as an observable `SnapshotStateList<NavKey>` (`@Serializable` keys like `MorningFeedKey`, `GarmentDetailKey(id)`, `LockItemBuilderKey(id)`, `StoreScannerKey`, `PackingKey`). This gives automatic process-death restoration and adaptive list-detail multi-pane layouts on foldables/tablets.
- **Material 3 Expressive (`compose-bom:2026.11.01`):**
  - High-contrast garment cutout cards on neutral `#F7F7F5` / `#141414` surfaces so garment colors read accurately.
  - Tactile spring physics on **"Wore This" / "Swap One Piece" / "Never Pair"** sheets.
  - Zero-permission **Android Photo Picker** (`ActivityResultContracts.PickMultipleVisualMedia`) for importing existing wardrobe flat-lays without requesting `READ_MEDIA_IMAGES`.

---

## 4. Runtime Memory, Storage & Download Engineering

| Resource / Budget | Target Ceiling | Enforcement Policy |
| :--- | :--- | :--- |
| **Base APK Size** | `< 25 MB` | ML Kit Subject Segmentation (~200 KB APK impact; ~10 MB Play Services dynamic download); MediaPipe Face Landmarker (~4 MB); pre-baked 120-prompt `float16` matrix (~250 KB); Stage 3 `VICTOR` head (`< 3 MB`). |
| **First-Launch Model Download** | `~54–94 MB` once on Wi-Fi | Download `vision_model_q4f16.onnx` (`53.7 MB`) or `vision_model_int8.onnx` (`94 MB`) via **WorkManager `2.11.2`** (`NetworkType.UNMETERED`) into `context.filesDir/models/` with **SHA-256 verification**. Never bundle inside the APK. |
| **Peak ML RAM (Critical)** | **1 vision model in RAM max** | Ingestion runs as a strict sequential `CoroutineWorker` / `Mutex`-guarded pipeline: **(1)** Decode scaled bitmap (`<= 1024 px`) → run ML Kit / Lumen Cutout → write alpha WebP → close segmenter & recycle bitmaps → **(2)** Open ONNX Runtime session → extract `512-dim` `float16` BLOB → close ORT session immediately. |
| **Daily Generation Latency** | `< 30 ms` for `15,000` tuples | Zero image decoding and zero vision encoder runs during daily matching. Operates solely on in-memory metadata + cached `1 KB` `float16` embeddings + `< 3 MB` `CompiledModel`. |
| **User Storage (100 Items)** | `< 30 MB` total | 100 compressed WebP cutouts (`~15–25 MB`) + 100 `fp16` embeddings (`100 KB`) + Room 3 SQLite DB (`< 2 MB`). |

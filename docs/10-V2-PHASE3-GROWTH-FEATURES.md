# 10 — V2 Phase 3: Onboarding Quiz, Outfit Calendar, Batch Import, Expanded Slots & Scanner Wishlist

**Status:** Design Specification (Pre-Implementation)  
**Selected Scope (Options 1, 2, 5, 6, 7):**
1. First-Run Onboarding + 10-Card Style Swipe Quiz
2. Outfit Calendar, Wear History & Multi-Day Weather Planner (+ Favorite Looks)
3. Batch Gallery Ingestion Queue
4. One-Piece Outfits (`ONE_PIECE`) + Accessories Slot (`ACCESSORY`)
5. Store Scanner Wishlist & Side-by-Side Comparison

---

## 1. Feature 1: First-Run Onboarding & 10-Card Style Swipe Quiz

### 1.1 Current Gap
- [`FitFolioNavHost.kt`](../app/src/main/kotlin/com/fitfolio/navigation/FitFolioNavHost.kt#L77) boots straight into `MorningFeedKey`.
- [`OnboardingScreen.kt`](../feature/onboarding/src/main/kotlin/com/fitfolio/feature/onboarding/OnboardingScreen.kt) only covers `FACE_SCAN` and `COLOR_CALIBRATION`, and is currently reachable only via Settings.

### 1.2 Architecture & Flow
1. **First-Run Gate (`hasCompletedOnboarding` preference):**
   - Store a lightweight boolean in `DataStore` / `SharedPreferences` (`FitFolioOnboardingPreferences`). On cold start when `false`, push `OnboardingKey` as the initial screen with a visible **"Skip"** action.
2. **3-Step Progressive Onboarding (`OnboardingStep`):**
   - `WELCOME`: 1-screen privacy pledge (`$0`, offline, zero uploads) + optional Wi-Fi model download trigger.
   - `STYLE_QUIZ` *(new)*: **10-card archetype swipe/tap deck** built from pure-Kotlin synthetic outfit presets (no user photos required yet!), spanning contrasting fit, color, formality, and layering archetypes (e.g., *Oversized Monochrome Streetwear* vs. *Tailored Smart-Casual*, *Earth-Tone Layering* vs. *Clean Minimalist*).
   - `FACE_SCAN` / `COLOR_CALIBRATION`: Existing daylight MediaPipe undertone scan or manual 2-minute check.
3. **Cold-Start Seeding (`LinUCB`):**
   - Each quiz choice (`Pass / Like / Love`) generates a synthetic `(OutfitCandidate, OccasionLane)` feature vector and feeds **Phase 1's `PersonalTasteBandit`** (`LinUCB`), setting initial non-zero `updateCount` (`~10`) on Day 1 without inserting fake garments or fake `WORE` logs into the user's closet.

---

## 2. Feature 2: Outfit Calendar, Wear History & Multi-Day Planner

### 2.1 Current Gap
- `outfit_logs` ([`OutfitLogDao.kt`](../core/database/src/main/kotlin/com/fitfolio/core/database/dao/OutfitLogDao.kt)) already records every `WORE` event with `logged_at`, `lane`, and `temp_c`, **but no UI screen surfaces past wears, scheduled future looks, or saved favorites**.

### 2.2 Architecture & Data Model
1. **New Room Tables (`:core:database`):**
   - `planned_outfits`:
     - `date_iso` (`TEXT PRIMARY KEY`, e.g., `"2026-12-03"`)
     - `top_id`, `bottom_id`, `footwear_id`, `layer_id`, `one_piece_id`, `accessory_ids_json`
     - `lane` (`OccasionLane`), `target_temp_c`, `notes`, `updated_at`
   - `favorite_outfits`:
     - `id`, `title`, `top_id`, `bottom_id`, `footwear_id`, `layer_id`, `one_piece_id`, `accessory_ids_json`, `lane`, `created_at`
2. **7-Day Open-Meteo Forecast Extension ([`:core:weather`](../core/weather/src/main/kotlin/com/fitfolio/core/weather/OpenMeteoClient.kt)):**
   - Extend `OpenMeteoClient` with `fetchWeeklyForecast(location)` requesting `daily=temperature_2m_max,temperature_2m_min,precipitation_probability_max&forecast_days=7` inside the same bounded HTTPS GET (`<= 256 KB`), cached locally in `weather_cache` / `daily_weather_cache`.
3. **UI Integration (`CalendarScreen` + Home Integration):**
   - **Entry point:** Add a Calendar icon pill on `MorningFeedScreen` top bar (or merge `Backup` into `Settings` so the bottom dock stays at 4 clean tabs + center `+` orb: **Feed**, **Closet**, **Calendar**, **Scanner**).
   - **Past Days:** Render daily thumbnails from `outfit_logs` (`action = WORE`) showing what was actually worn and preventing accidental same-week repeats.
   - **Upcoming 7 Days:** Display Open-Meteo daily high/low + rain badge; let users tap **"Auto-Plan Day"** (calls `OutfitScoringEngine.generateOutfits` with that day's forecast, respecting laundry cooldown projection!) or pick a **Favorite Look** / jump to **Mannequin Studio**.
   - **Morning Promotion:** When today has a `planned_outfits` entry, surface it as Card #0 (`"Planned for Today"`) on `MorningFeedScreen` with a 1-tap `Wore This` button.

---

## 3. Feature 5: Batch Gallery Ingestion Queue

### 3.1 Current Gap
- [`AddGarmentScreen.kt`](../feature/wardrobe/src/main/kotlin/com/fitfolio/feature/wardrobe/add/AddGarmentScreen.kt) processes one selection at a time interactively, creating setup friction when importing 20–50 existing wardrobe photos.

### 3.2 Architecture (Strict Single-Model-in-RAM Invariant)
1. **Zero-Permission Multi-Select:**
   - Launch `ActivityResultContracts.PickMultipleVisualMedia(maxItems = 30)` from `AddGarmentScreen` ("Batch Import").
2. **Background `CoroutineWorker` (`BatchIngestionWorker` via Hilt + WorkManager `2.11.2`):**
   - Persist picked URIs safely via temporary staged files inside `camera_temp/` (or persistable URI permissions) and enqueue a unique sequential `WorkManager` job.
   - Delegate each item through [`GarmentIngestionProcessor.processImage(...)`](../core/ml/src/main/kotlin/com/fitfolio/core/ml/ingestion/GarmentIngestionProcessor.kt#L72), whose existing `pipelineMutex` (`Mutex`) guarantees **at most 1 segmentation/vision model and 1 resized `<= 1024 px` bitmap live in RAM at any instant**, plus deterministic `Bitmap.recycle()`.
3. **Draft Staging & Swipe Review Deck:**
   - Save finished items into a `pending_garment_drafts` table (or `is_draft = 1` flag on `garments` so drafts never leak into `MorningFeed` scoring until confirmed!).
   - Show a compact progress pill on `WardrobeGridScreen` (`"Processed 12/20 items — Review Drafts"`), opening a fast **Tinder-style / card-by-card review carousel** where users confirm auto-filled tags, fix edge-case colors in 1 tap, or discard duplicates.

---

## 4. Feature 6: One-Piece Outfits (`ONE_PIECE`) & Accessories (`ACCESSORY`)

### 4.1 Current Hooks Already Present in FitFolio
- [`SegformerPostProcessor.kt`](../core/ml/src/main/kotlin/com/fitfolio/core/ml/segmentation/SegformerPostProcessor.kt#L31-L43) **already** defines ATR label indices for `LABEL_DRESS (7)`, `LABEL_BELT (8)`, `LABEL_BAG (16)`, `LABEL_SCARF (17)`, `LABEL_HAT (1)`, and `LABEL_SUNGLASSES (3)`.
- [`ScoringContext`](../core/model/src/main/kotlin/com/fitfolio/core/model/ScoringModels.kt#L10) **already** includes `val accessoryAccent: ColorBucket? = null`.

### 4.2 Schema, Scoring & Mannequin Changes
1. **`GarmentSlot` Expansion ([`Enums.kt`](../core/model/src/main/kotlin/com/fitfolio/core/model/Enums.kt#L6)):**
   - Add `ONE_PIECE` (Dresses, Jumpsuits, Kurta-sets, Co-ords) and `ACCESSORY` (Bags, Belts, Watches, Scarves, Hats, Sunglasses) with smart defaults in [`CategoryDefaults.kt`](../core/model/src/main/kotlin/com/fitfolio/core/model/CategoryDefaults.kt).
2. **`OutfitCandidate` & Scoring Updates ([`:core:scoring`](../core/scoring/src/main/kotlin/com/fitfolio/core/scoring/OutfitScoringEngine.kt)):**
   - Update `OutfitCandidate` so an outfit consists of either:
     - Standard tuple: `(top, bottom, footwear, layer?, accessory?)`, **OR**
     - One-piece tuple: `(onePiece, footwear, layer?, accessory?)` (`top` and `bottom` nullable when `onePiece != null`).
   - **Stage 1 Vetoes:** `Stage1VetoChecker` validates `onePiece` warmth, lane lock, formality, pattern clash, and pair vetoes uniformly without requiring a separate `top + bottom`.
   - **Stage 2 Rules:**
     - `S_color` evaluates pairs across `{onePiece, footwear, layer?, accessory?}`.
     - `S_silhouette` evaluates `onePiece.fit` (e.g., relaxed dress + structured layer) + footwear pairing.
     - `S_footwear` automatically binds `accessoryAccent = accessory?.primaryColor` (activating the existing `secondary_color` echo bonus on sneakers!).
   - **Stage 3 (`victor_mtl_head.tflite`) Compatibility:**
     - Until a 5-slot `VICTOR` checkpoint is exported, map `ONE_PIECE` into **both** the `TOP` and `BOTTOM` slots (with `slotMask = [1, 1, 1, hasLayer]`) so the existing `4`-slot `CompiledModel` scores one-piece outfits cleanly with zero tensor-shape breaks!
3. **Ingestion & Mannequin Support:**
   - Update [`SegformerPostProcessor.kt`](../core/ml/src/main/kotlin/com/fitfolio/core/ml/segmentation/SegformerPostProcessor.kt) so `LABEL_DRESS` routes to `ONE_PIECE` (instead of `BOTTOM`) and `LABEL_BAG` / `LABEL_BELT` / `LABEL_SCARF` optionally offer `ACCESSORY` extraction in Outfit Split mode.
   - Update Phase 2's `MannequinStage` (`0.17H..0.85H` anchor for `ONE_PIECE`; dedicated neck/hip/wrist accessory anchors for `ACCESSORY`).

---

## 5. Feature 7: Store Scanner Wishlist & Side-by-Side Comparison

### 5.1 Current Gap
- [`StoreScannerScreen.kt`](../feature/scanner/src/main/kotlin/com/fitfolio/feature/scanner/StoreScannerScreen.kt) runs [`StoreScannerSimulator`](../feature/scanner/src/main/kotlin/com/fitfolio/feature/scanner/StoreScannerSimulator.kt) ephemerally on one item at a time; once you scan a second item or leave the screen, the previous evaluation is lost.

### 5.2 Architecture & Flow
1. **Local Wishlist Persistence (`store_wishlist` table + `filesDir/wishlist/`):**
   - Store saved candidate cutouts inside `filesDir/wishlist/` (validated with the same strict path containment rules as [`CutoutPathValidator`](../core/database/src/main/kotlin/com/fitfolio/core/database/storage/CutoutPathValidator.kt)) and store attributes + `embedding_fp16` + optional `price` + `store_note` in Room table `store_wishlist`.
   - Keep `store_wishlist` strictly isolated from `garments` so unbought items **never** appear in `MorningFeed` or `PackingScreen`.
2. **Dynamic Closet Re-Scoring:**
   - When opening the Wishlist tab inside `StoreScannerScreen`, dynamically re-run `StoreScannerSimulator.simulate(...)` against the user's *current* closet + Phase 1 `LinUCB` taste model (`< 15 ms` per item) so `unlocked82PlusCount`, `topComboPreviews`, and `redundantMatches` stay up to date as your closet evolves.
3. **Side-by-Side Comparison & 1-Tap Purchase Conversion:**
   - **Compare View (2-up split card):** Select any two wishlist candidates (e.g., *Olive Overshirt* vs. *Navy Bomber*) to compare:
     - **New Outfits Unlocked (`>= 82` Match)**
     - **Personal Fit (`LinUCB` Affinity Score)**
     - **Closet Redundancy Warning** (cosine `> 0.90` matches)
     - **Gap Fill Indicator** (e.g., *"Fills missing Light Neutral Layer"*)
   - **"Bought This" Action:** Moves the `previewCutout` from `filesDir/wishlist/` to `filesDir/cutouts/`, inserts the item into `garments` (preserving its `embedding_fp16`), and removes the wishlist row atomically.

---

## 6. Recommended Phase 3 Implementation Order & Dependencies

| Sub-Milestone | Scope | Schema / Migration Impact |
| :--- | :--- | :--- |
| **3A — Batch Import + Onboarding Quiz** | `PickMultipleVisualMedia` + `BatchIngestionWorker` + `OnboardingStep.STYLE_QUIZ` | `garments.is_draft` flag (or `pending_garment_drafts` table) + `FitFolioOnboardingPreferences`. |
| **3B — Outfit Calendar & Multi-Day Weather** | `planned_outfits` + `favorite_outfits` + 7-day `OpenMeteoClient` + Calendar UI | New tables `planned_outfits`, `favorite_outfits` + `daily_weather_cache`. |
| **3C — Store Scanner Wishlist & Compare** | `store_wishlist` + `filesDir/wishlist/` + 2-item comparison + "Bought This" | New table `store_wishlist` + `BackupRestoreManager` whitelist update. |
| **3D — `ONE_PIECE` & `ACCESSORY` Slots** | `GarmentSlot` enum + `OutfitCandidate` union + `Stage1/2` updates + Mannequin anchors | Nullable `top_id`/`bottom_id` + `one_piece_id`/`accessory_ids_json` across `outfit_logs`, `planned_outfits`, `favorite_outfits`. |

*Tip:* Implementing **3D (`ONE_PIECE` / `ACCESSORY`)** cleanly before or alongside **3B (`planned_outfits`)** avoids migrating `planned_outfits` columns twice.

---

## 7. Verification Plan

1. **Database & Backup Integrity (`:core:database`):**
   - Migration tests covering all new tables/columns (`planned_outfits`, `favorite_outfits`, `store_wishlist`, `is_draft`, `one_piece_id`), plus `BackupRestoreManagerTest` enforcing Zip-Slip/path validation for `wishlist/` alongside `cutouts/`.
2. **Pure Scoring & Ingestion Tests (`:core:scoring`, `:core:ml`):**
   - `OnePieceAndAccessoryScoringTest` verifying `ONE_PIECE` bypasses top+bottom pairing rules while preserving warmth, lane, pattern, and formality vetoes, and `ACCESSORY` populates `accessoryAccent`.
   - `BatchIngestionWorkerTest` asserting sequential `Mutex` execution and `Bitmap.recycle()` under simulated 20-image batches.
3. **Feature Tests (`:feature:onboarding`, `:feature:scanner`, `:feature:morningfeed`):**
   - Verify Style Quiz seeds `UserTasteModelState` without polluting `garments` or `outfit_logs`.
   - Verify Store Scanner Wishlist compare view accurately ranks Candidate A vs. Candidate B and `"Bought This"` moves the item atomically to `garments`.

# 09 — V2 Phase 2: 2D Layered Mannequin & Swipe-to-Change Studio

**Status:** Design Specification (Pre-Implementation)  
**Dependencies:** Builds on FitFolio's existing transparent cutouts (`filesDir/cutouts/`), [`CutoutImage`](../core/ui/src/main/kotlin/com/fitfolio/core/ui/components/CutoutImage.kt), [`GarmentOnlyMaskRefiner`](../core/ml/src/main/kotlin/com/fitfolio/core/ml/segmentation/GarmentOnlyMaskRefiner.kt), and Phase 1's tap-rating / `LinUCB` loop ([`08-V2-PHASE1-RATING-AND-LINUCB.md`](08-V2-PHASE1-RATING-AND-LINUCB.md)).

---

## 1. Objectives & Realistic Scope

1. **Mannequin View on `Today's Outfits`:** Allow users to switch the lookbook stage between the existing **Editorial Flat-Lay** (`EditorialFlatLayCollage`) and a **Layered Mannequin** view (`MannequinStage`) without bloating the home feed.
2. **Interactive Swipe-to-Change Studio:** Provide a dedicated "Clueless-style" mix-and-match studio where users swipe horizontally across individual body zones (**Layer**, **Top**, **Bottom**, **Footwear**) to dress the mannequin and watch FitFolio's Match score and rule guardrails update live in `< 5 ms`.
3. **Zero Cloud / Zero Heavy VTON Cost:** Deliver 60–120 FPS interactive rendering on `minSdk = 24+` with zero network calls and zero multi-GB diffusion/GAN try-on weights.

---

## 2. Technology Choices & Rendering Pipeline

### 2.1 Selected Stack

| Layer | Technology | Rationale |
| :--- | :--- | :--- |
| **Base Form** | **Jetpack Compose Vector / `Canvas` Mannequin Silhouette** | Clean minimalist tailor/atelier silhouette (`#E6DDD0` light / `#2E2822` dark) with subtle head/neck/shoulder/hip/ankle proportion guides; optional skin-tone tint derived locally from `UserColorProfile` / `FaceUndertoneProfile`. |
| **Garment Layering** | **Compose `BoxWithConstraints` + Z-ordered [`CutoutImage`](../core/ui/src/main/kotlin/com/fitfolio/core/ui/components/CutoutImage.kt)** | FitFolio already crops transparent WebPs tightly and strips heads/skin via [`GarmentOnlyMaskRefiner`](../core/ml/src/main/kotlin/com/fitfolio/core/ml/segmentation/GarmentOnlyMaskRefiner.kt). Placing cutouts in anatomical z-order yields instant, lag-free composition. |
| **Per-Zone Swiping** | **Stacked `HorizontalPager` bands** (1 pager per zone) | Each slot (`LAYER`, `TOP`, `BOTTOM`, `FOOTWEAR`) sits in a bounded interactive swipe strip with subtle `<` `>` edge hints on active focus and optional **Lock (`🔒`)** toggle. |
| **Optional Tier-2 Polish (2D Silhouette Fit)** | **Android `Canvas.drawVertices`** (`minSdk 24+`) + optional **AGSL `RuntimeShader`** (`API 33+`) | An $8 \times 8$ triangular vertex mesh gently tapers/aligns shoulder and hem corners onto the mannequin's torso/leg box; AGSL adds soft drop-shadow/fabric sheen on Android 13+ with zero impact on older APIs. |

### 2.2 Intentionally Excluded Approaches

- **Generative / Diffusion VTON (IDM-VTON, CatVTON, Warp-GAN):** Requires multi-GB VRAM or paid cloud servers; violates FitFolio's `$0` offline `< 30 ms` architecture.
- **Live Camera `PoseLandmarker`:** [`mediapipe:tasks-vision`](../gradle/libs.versions.toml#L113) is already present for face landmarks, and `PoseLandmarker` is only required if a future phase adds *"Overlay on my own mirror photo"*. For a standardized studio mannequin, the anatomical coordinates are known constants.

---

## 3. Anatomical Coordinate System & Z-Ordering

### 3.1 Normalized Mannequin Anchor Map (`0.0f..1.0f` of Stage Height/Width)

On a `2:3` vertical stage (`BoxWithConstraints` width $W$, height $H$):

| Z-Index | Slot | Vertical Band (`yTop..yBottom`) | Width Box | Alignment & Nuance |
| :---: | :--- | :---: | :---: | :--- |
| `0` | **Mannequin Base** | `0.03H .. 0.96H` | `0.48W` | Centered tailor form silhouette with subtle neck, shoulder (`0.18H`), waist (`0.43H`), hip (`0.50H`), and ankle (`0.88H`) landmarks. |
| `1` | **`FOOTWEAR`** | `0.83H .. 0.96H` | `0.34W` | Bottom-aligned (`Alignment.BottomCenter`), slight soft contact shadow under soles. |
| `2` | **`BOTTOM`** | `0.42H .. 0.87H` | `0.44W` | Waistline anchored at `0.42H`; overlaps footwear tops cleanly at `0.83H..0.87H`. |
| `3` | **`TOP`** | `0.17H .. 0.50H` | `0.50W` | Collar/shoulder top anchored at `0.17H`, hem lightly overlapping `BOTTOM` waist (`0.42H..0.50H`). `RELAXED_OVERSIZED` tops widen to `0.56W`. |
| `4` | **`LAYER`** *(optional)* | `0.16H .. 0.54H` | `0.58W` | Slightly wider & taller than `TOP` (`0.58W`), rendered with subtle elevation shadow + optional `"Open Overlay"` alpha/offset reveal (`+6.dp` X-shift or slightly reduced center opacity option) so the inner `TOP` remains visible! *(Includes a `"No Layer"` page at index `0` in Studio mode.)* |

*(Phase 3 compatibility hook: `ONE_PIECE` spans `0.17H .. 0.85H` at z-index `2`, replacing `TOP + BOTTOM`; `ACCESSORY` sits in dedicated badge/corner slots around neck `0.15H` or side hip `0.48H`.)*

### 3.2 Handling Real-World Cutout Imperfections

Because user photos vary (flat-lays, hangers, cropped torso shots):
1. **Ingestion Trim & Aspect Normalization:** [`GarmentOnlyMaskRefiner`](../core/ml/src/main/kotlin/com/fitfolio/core/ml/segmentation/GarmentOnlyMaskRefiner.kt) already crops tightly around opaque pixels. Add a lightweight alpha-center-of-mass horizontal alignment helper (`computeOpaqueCenterX`) so asymmetrical cutouts (e.g., an angled shoe or coat sleeve) visually center over the mannequin spine.
2. **Optional Per-Garment Nudge (`Garment` fit adjustment):** Allow a 2-finger pinch/drag inside a `"Adjust Fit"` sheet (or on [`GarmentDetailScreen.kt`](../feature/wardrobe/src/main/kotlin/com/fitfolio/feature/wardrobe/detail/GarmentDetailScreen.kt)) that persists `mannequinOffsetX`, `mannequinOffsetY`, and `mannequinScale` (`0.75f..1.35f`, default `1.0f`) on `GarmentEntity`.

---

## 4. Two-Surface UX Integration

### 4.1 Surface A: Home Card Toggle (`Today's Outfits`)
- Add a single compact segmented icon toggle in [`MorningFeedScreen.kt`](../feature/morningfeed/src/main/kotlin/com/fitfolio/feature/morningfeed/MorningFeedScreen.kt) top-right actions (or stage corner): **Flat-Lay** ↔ **Mannequin** (persisted via `DataStore` / `SharedPreferences` alongside `FitFolioThemePreferences`).
- In **Mannequin** mode, [`OutfitCandidateCard.kt`](../core/ui/src/main/kotlin/com/fitfolio/core/ui/components/OutfitCandidateCard.kt) swaps `EditorialFlatLayCollage` for a compact **read-only `MannequinStage`** (tapping any garment zone still opens `GarmentDetailKey(id)`), preserving the outer `HorizontalPager` for swiping whole looks cleanly.
- Add a compact **"Customize on Mannequin"** pill or route from `Swap 1` → **"Open Mix & Match Studio"**.

### 4.2 Surface B: Interactive `MannequinStudioScreen` (Per-Slot Swipe Builder)

Dedicated screen reached from `MorningFeed` (*"Studio"* action on a card or `LockItemBuilderScreen`), where the outer whole-outfit pager is replaced by **per-slot horizontal swiping**:

```text
┌─────────────────────────────────────────────┐
│ ←  Mannequin Studio       [89 Match]  [?V]  │  <- Live score + veto status pill
├─────────────────────────────────────────────┤
│  Lane: [College ▾]       Weather: [18°C]    │
├─────────────────────────────────────────────┤
│     ┌─────────────────────────────────┐     │
│  🔒 │  ◄ [     Layer Pager      ] ►   │     │  <- Zone 1: Layer (incl. "None")
│     ├─────────────────────────────────┤     │
│     │  ◄ [      Top Pager       ] ►   │     │  <- Zone 2: Top (horizontal swipe)
│     ├─────────────────────────────────┤     │
│  🔒 │  ◄ [     Bottom Pager     ] ►   │     │  <- Zone 3: Bottom (locked example)
│     ├─────────────────────────────────┤     │
│     │  ◄ [    Footwear Pager    ] ►   │     │  <- Zone 4: Footwear
│     └─────────────────────────────────┘     │
│   Active: Navy Shacket + White Tee + ...    │  <- Concise 1-line live piece bar
├─────────────────────────────────────────────┤
│   Rate: [Pass] [Meh] [Good] [Love]          │  <- Feeds Phase 1 LinUCB + Pair Graph
│   [ Randomize Clean ]   [ ✓ Wore This ]     │
└─────────────────────────────────────────────┘
```

#### Studio Capabilities
1. **Per-Slot Lock (`🔒`):** Users can lock any piece (e.g., lock *Korean Pleated Trousers*) and swipe freely across Tops/Layers/Shoes—directly generalizing [`LockItemBuilderScreen.kt`](../feature/wardrobe/src/main/kotlin/com/fitfolio/feature/wardrobe/lock/LockItemBuilderScreen.kt).
2. **Valid-First Ordering + Live Guardrail Banner:**
   - Each slot's `HorizontalPager` sorts garments supporting the selected `OccasionLane` first (clean items before laundry-cooldown items, with a subtle laundry tint badge on cooldown items).
   - On every page settle, `MannequinStudioViewModel` evaluates:
     - `OutfitScoringEngine.checkVeto(top, bottom, footwear, layer, context)`
     - `OutfitScoringEngine.scoreOutfit(top, bottom, footwear, layer, context, neuralScorer)`
   - If a combination triggers a Stage 1 veto (e.g., `DOUBLE_DENIM_LOW_CONTRAST`, `RAIN_SENSITIVE_FOOTWEAR`, `PERMANENT_PAIR_VETO`), the score pill smoothly shifts to an amber/coral warning (`"Veto: Suede shoes in rain"` or `"Pair marked Never Pair"`), instead of hiding the user's manual mix!
3. **Full Feedback Integration:**
   - Rating pills (`Pass / Meh / Good / Love`), `Wore This`, and `Never Pair` invoke the exact same [`OutfitActionHelper`](../core/ui/src/main/kotlin/com/fitfolio/core/ui/components/OutfitActionHelper.kt) & Phase 1 `LinUCB` + `TasteGraphEngine` pipeline, turning exploratory dress-up play into high-signal personalization data.
4. **"Randomize Clean" Button:** Picks a random top-20 rule-valid (`S_rules >= 75`) outfit honoring any locked (`🔒`) slots.

---

## 5. Exact Codebase Integration Map

| Module | File(s) | Exact Changes |
| :--- | :--- | :--- |
| `:core:model` | [`Garment.kt`](../core/model/src/main/kotlin/com/fitfolio/core/model/Garment.kt) | Add `MannequinAnchorOffset(offsetX: Float = 0f, offsetY: Float = 0f, scale: Float = 1f)` (optional field defaulting to identity). |
| `:core:database` | [`GarmentEntity.kt`](../core/database/src/main/kotlin/com/fitfolio/core/database/entity/GarmentEntity.kt), [`EntityMappers.kt`](../core/database/src/main/kotlin/com/fitfolio/core/database/mapper/EntityMappers.kt), [`FitFolioDatabase.kt`](../core/database/src/main/kotlin/com/fitfolio/core/database/FitFolioDatabase.kt) | Add `mannequin_offset_x REAL DEFAULT 0.0`, `mannequin_offset_y REAL DEFAULT 0.0`, `mannequin_scale REAL DEFAULT 1.0` in migration (`v2 -> v3` or bundled with `v2` if Phase 1 & 2 ship together). |
| `:core:ui` | New `MannequinStage.kt`, [`OutfitCandidateCard.kt`](../core/ui/src/main/kotlin/com/fitfolio/core/ui/components/OutfitCandidateCard.kt), [`FitFolioThemePreferences`](../core/ui/src/main/kotlin/com/fitfolio/core/ui/theme/FitFolioTheme.kt) | Build `MannequinSilhouetteVector` + `MannequinStage` (supports both static display mode and interactive per-slot pager overlay); add `DisplayStageMode` (`FLAT_LAY`, `MANNEQUIN`) preference. |
| `:feature:morningfeed` | [`MorningFeedScreen.kt`](../feature/morningfeed/src/main/kotlin/com/fitfolio/feature/morningfeed/MorningFeedScreen.kt), new `studio/MannequinStudioScreen.kt` + `MannequinStudioViewModel.kt` | Add `Flat-Lay / Mannequin` toggle on `MorningFeedScreen` and `"Studio"` launch action from cards; implement `MannequinStudioScreen` with per-slot `HorizontalPager`s, slot locks, live scoring, and veto badges. |
| `:feature:wardrobe` | [`GarmentDetailScreen.kt`](../feature/wardrobe/src/main/kotlin/com/fitfolio/feature/wardrobe/detail/GarmentDetailScreen.kt), [`LockItemBuilderScreen.kt`](../feature/wardrobe/src/main/kotlin/com/fitfolio/feature/wardrobe/lock/LockItemBuilderScreen.kt) | Add `"Adjust Mannequin Fit"` modal on garment detail; add `"Open in Mannequin Studio"` shortcut with that item pre-locked. |
| `:app` | [`FitFolioNavKeys.kt`](../app/src/main/kotlin/com/fitfolio/navigation/FitFolioNavKeys.kt), [`FitFolioNavHost.kt`](../app/src/main/kotlin/com/fitfolio/navigation/FitFolioNavHost.kt) | Register `@Serializable data class MannequinStudioKey(val seedTopId: String? = null, val seedBottomId: String? = null, val seedFootwearId: String? = null, val seedLayerId: String? = null, val lockedSlot: GarmentSlot? = null)`. |

---

## 6. Verification Plan

1. **Performance & Scoring Tests:**
   - Benchmark rapid consecutive slot changes in `MannequinStudioViewModelTest` confirming `checkVeto + scoreOutfit` completes in `< 5 ms` per swipe with zero main-thread bitmap decoding (`Coil` caches `WebP` cutouts asynchronously).
2. **Veto & Lock State Tests:**
   - Assert locked slots stay invariant under `"Randomize Clean"` and lane changes, and verify every `VetoReason` surfaces a human-readable warning banner while still allowing manual preview.
3. **Compose UI Tests:**
   - Verify `Flat-Lay` ↔ `Mannequin` toggle preserves card pagination index, and verify independent horizontal swipes in Top vs. Bottom bands update the corresponding garment without mutating locked slots.

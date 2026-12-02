# 08 — V2 Phase 1: Home UI Declutter, Tap-Rating Loop & On-Device LinUCB Personalization

**Status:** Design Specification (Pre-Implementation)  
**Architectural Constraints:** 100% on-device, `$0` cloud cost, `< 30 ms` combinatorial feed generation, `:core:scoring` remains pure Kotlin (`kotlin-stdlib` only).

---

## 1. Objectives

1. **Declutter the Home Page (`Today's Outfits`):** Reduce visual noise on [`MorningFeedScreen.kt`](../feature/morningfeed/src/main/kotlin/com/fitfolio/feature/morningfeed/MorningFeedScreen.kt) and [`OutfitCandidateCard.kt`](../core/ui/src/main/kotlin/com/fitfolio/core/ui/components/OutfitCandidateCard.kt) so the outfit preview, rating pills, and primary actions sit cleanly above the fold.
2. **Add Always-On Explicit Rating (Without Laundry Side-Effects):** Replace the hidden swap-only rating dependency with an always-visible **4-level / 5-star tap pill bar (no horizontal slider)** so users can train FitFolio while browsing without falsely logging wears or triggering 5-day laundry cooldowns.
3. **Generalize Taste Beyond Exact Garment IDs:** Pair the existing `item_pair_graph` (`TasteGraphEngine`) with a **pure-Kotlin `LinUCB` contextual bandit** over `Marqo-FashionSigLIP` embeddings and garment/context features so FitFolio learns *transferable* style preferences (supporting brand-new garments and `StoreScannerScreen`).

---

## 2. Home Page UI Decluttering Blueprint

### 2.1 Current Clutter Audit (`MorningFeedScreen` + `OutfitCandidateCard`)

Today, the Home screen stacks too many competing controls around each lookbook card:
- **Header (`AtelierTopHeader`):** Displays `"Buy Check"` pill (duplicating the bottom dock's `SCANNER` tab), `WeatherPill`, and `Settings` icon, plus an engineering latency subtitle (`"College • 976 clean in 37.9 ms"`).
- **Filter Strip:** On AICore-enabled devices, `EdgeAiWildcardFilterBar` renders a permanent full-width `OutlinedTextField` + `Filter` button above the feed.
- **Carousel Navigation Duplication:** Renders **both** a top `LOOK 1 OF 15` + `< / >` stepper row **and** bottom pagination dots + `"Show different look"` button + a horizontally scrollable `#1 • 92`, `#2 • 88` chip strip.
- **Inside `OutfitCandidateCard`:**
  - Duplicates garment names in a horizontal **Garment Legend Pills** strip even though cutout images are already tappable.
  - Always shows 5 **Score Metric Pills** (`Color`, `Fit`, `Shoes`, `Face`, `Neural`) on every card.
  - Renders a full-width rectangular **`Never Pair`** button below **`Swap 1`** and **`Wore This`**, pushing content down.

### 2.2 Target Decluttered Layout

| Screen Zone | Current Element | V2 Adjustment |
| :--- | :--- | :--- |
| **Top Bar** | `"Buy Check"` pill + `WeatherPill` + `Settings` + latency ms subtitle | Remove `"Buy Check"` (already in bottom dock). Keep `WeatherPill` + `Settings` (reserving 1 slot for Phase 2's **Mannequin/Flat-Lay toggle**). Simplify subtitle to `"College • 15 curated looks"`. |
| **Lane & AI Filter** | `OccasionLaneSelector` + permanent `EdgeAiWildcardFilterBar` | Keep `OccasionLaneSelector` pills; collapse `EdgeAiWildcardFilterBar` into a compact **sparkle filter pill** at the start/end of the lane strip that expands `AnimatedVisibility` only when tapped or active. |
| **Carousel Controls** | Top `LOOK X OF Y` + arrows **AND** bottom dots + `"Show different look"` + `#1..#15` pills | Keep **one** clean header row (`LOOK 1 OF 15` + compact `<` / `>` steppers) and subtle animated **pagination dots** below the card. Remove the redundant `"Show different look"` button and the horizontal `#1 • 92` jump strip. |
| **Card Header** | `"92 Match"` + `"Untried Match"` + `"4 pieces"` | Keep `"92 Match"` (now **tappable** to toggle score breakdown) + optional `"Untried Match"` pill. |
| **Card Stage** | `EditorialFlatLayCollage` + title + 2-line subtitle | Keep flat-lay stage + serif title; cap subtitle to 1 concise line (`maxLines = 1`). |
| **Legend & Score Pills** | Always-visible Garment Legend strip + 5 score breakdown pills | **Remove** the Garment Legend strip (tapping a cutout still opens `GarmentDetailKey(id)`, and optional piece tooltip/caption shows inside the expandable breakdown). **Hide** the 5 score breakdown pills (`Color`, `Fit`, `Shoes`, `Face`, `Neural`) inside an `AnimatedVisibility` drawer toggled by tapping the `"92 Match"` badge. |
| **Rating Bar (New)** | Hidden until after `Swap 1` (`Looks Better` / `Original Better`) | Add a single-row **4-level / 5-star tap pill bar** directly under the stage (see Section 3). When a `SwappedLookPin` is active, temporarily swap this row cleanly for `Looks Better` / `Original Better`. |
| **Action Bar** | `Swap 1` + `Wore This` + full-width `Never Pair` below | Keep `Swap 1` + `Wore This` side-by-side, and demote `Never Pair` to a compact trailing icon button (`ic_fitfolio_block`) on the action row (with confirmation dialog unchanged), reclaiming ~52 dp of vertical space. |

```text
┌─────────────────────────────────────────────┐
│ FITFOLIO              [18°C•Dry] [⚙]        │  <- No duplicate "Buy Check"
│ Today's Outfits       College • 15 looks    │
├─────────────────────────────────────────────┤
│ [✨] [College] [Regular] [Gym] [Dates] ...  │  <- AI filter collapses to [✨]
│ LOOK 1 OF 15                        [<] [>] │
├─────────────────────────────────────────────┤
│ ┌─────────────────────────────────────────┐ │
│ │ [92 Match ▾] [Untried]         4 pieces │ │  <- Tap [92 Match ▾] for Color/Fit/Face
│ │   ┌───────────────────────────────┐     │ │
│ │   │    Editorial Flat-Lay Stage   │     │ │
│ │   │      "Crisp Linen Smart"      │     │ │
│ │   └───────────────────────────────┘     │ │
│ │   Rate: [Pass] [Meh] [Good] [Love]      │ │  <- Tap-only pills (no slider)
│ │   [Swap 1]   [ ✓ Wore This ]      [⊘]   │ │  <- Compact Never-Pair icon [⊘]
│ └─────────────────────────────────────────┘ │
│                 • ━━ • • •                  │  <- Dots only (no jump strip)
└─────────────────────────────────────────────┘
```

---

## 3. Home Page Tap-Rating UX (No Slider)

### 3.1 Interaction Design
- **Control Type:** Tap-only segmented pill bar (no `Slider`, avoiding horizontal gesture conflicts inside `MorningFeedScreen`'s `HorizontalPager`).
- **4-Level Default Preset** (or configurable 5-star tap row):
  - `Pass` ($r = -0.80$)
  - `Meh` ($r = -0.25$)
  - `Good` ($r = +0.45$)
  - `Love` ($r = +0.90$)
- **Immediate Visual Feedback:**
  - Tapping a pill triggers subtle `HapticFeedbackType.TextHandleMove` / `LongPress`, highlights the selected pill for the current `outfitKey`, and persists asynchronously without moving the user off the current card.
  - Tapping the same pill again toggles/undoes the rating if accidental, or tapping a different pill updates the delta cleanly.
  - Displays a non-intrusive status chip (e.g., `"Saved to personal taste"`), without shifting `wearsSinceWash`, `totalWears`, or `cooldownUntilEpochMs`.

---

## 4. On-Device Training Architecture: Pair Graph + `LinUCB` Bandit

### 4.1 Why Pair Graph Alone Is Not Enough
Currently, [`TasteGraphEngine`](../core/scoring/src/main/kotlin/com/fitfolio/core/scoring/TasteGraphEngine.kt) stores edges keyed by `(itemAId, itemBId)` in `item_pair_graph`, while [`victor_mtl_head.tflite`](../app/src/main/assets/victor_mtl_head.tflite) runs frozen inference via [`LiteRtVictorHeadBackend`](../core/ml/src/main/kotlin/com/fitfolio/core/ml/neural/LiteRtVictorHeadBackend.kt). Pair edges memorize *specific garments* but cannot generalize to newly added items or prospective purchases in [`StoreScannerScreen`](../feature/scanner/src/main/kotlin/com/fitfolio/feature/scanner/StoreScannerScreen.kt).

### 4.2 Feature Vector $x(O, C) \in \mathbb{R}^D$ (`D = 48`, Pure Kotlin)

To update in `< 0.2 ms` per rating and score `15,000` tuples well inside `< 30 ms`, construct a compact fixed-dimension L2-normalized feature vector $x(O, C)$:

1. **Projected Visual Embedding (`24 dims`):**
   - Each garment stores a `768-dim` L2-normalized `Marqo-FashionSigLIP` vector (`Float16Codec.EMBEDDING_DIMENSIONS = 768`).
   - Use a deterministic fixed Rademacher/Gaussian random projection matrix $P \in \mathbb{R}^{16 \times 768}$ (seeded deterministically in `:core:scoring` so it needs zero model file):
     - Compute pooled upper embedding (`layer ?: top`) + `bottom` + `footwear` projected to `16` shared visual style dims + `8` slot-contrast summary dims (top-bottom cosine, upper-footwear cosine, warmth/formality visual variance).
     - When `embeddingFp16 == null` (before optional SigLIP download), these `24 dims` safely zero-fill so the bandit still learns from attribute/context features!
2. **Context & Occasion (`7 dims`):**
   - One-hot `OccasionLane` (`5 dims`: `GYM`, `REGULAR`, `COLLEGE`, `OUTING`, `DATE`).
   - Temperature tier (`< 16°C`, `16–24°C`, `> 24°C` mapped to `[-1, 0, +1]`) + `isRainy` (`precipProb > 50%`).
3. **Fit, Silhouette & Layering (`9 dims`):**
   - Upper fit (`4 dims`: `SLIM`, `REGULAR`, `RELAXED_OVERSIZED`, `ATHLETIC`).
   - Bottom fit (`4 dims`).
   - `hasLayer` (`1 dim`).
4. **Color, Pattern & Formality (`8 dims`):**
   - Upper & bottom `ColorGroup` counts (`CORE_NEUTRAL`, `DENIM_NEUTRAL`, `MUTED_ACCENT`, `STATEMENT_ACCENT` — `4 dims`).
   - Pattern mix (`hasSubtle`, `hasBusy` — `2 dims`).
   - Mean formality normalized `(avgFormality - 1.0) / 4.0` + lightness contrast `|L_upper - L_bottom| / 2.0` (`2 dims`).

### 4.3 Incremental Sherman-Morrison `LinUCB` Update (`< 0.1 ms`)

Maintain per-user state `(A_inv: FloatArray[D*D], b: FloatArray[D], updateCount: Int)` initialized to $A^{-1} = \frac{1}{\lambda} I$ ($\lambda = 1.0$) and $b = 0$:

1. **On Feedback Event** $(O, C, r)$ where $r \in [-1.0, +1.0]$:
   - Apply optional mild exponential forgetting $\gamma = 0.995$ before update (`A_inv /= gamma`, `b *= gamma`, clamped against numerical drift) so style preferences adapt over semesters/seasons.
   - Compute $u = A^{-1} x$ and scalar $denom = 1.0 + x^T u$.
   - Rank-1 Sherman-Morrison update (avoids matrix inversion completely):
     $$A^{-1}_{\text{new}} = A^{-1} - \frac{u u^T}{denom}, \qquad b_{\text{new}} = b + r \cdot x$$
   - Derive weights $\hat{\theta} = A^{-1}_{\text{new}} b_{\text{new}}$.
2. **At Scoring Time** (precompute $\hat{\theta}$ once per `generateOutfits` call!):
   - Expected preference score: $\mu(O, C) = \hat{\theta}^T x(O, C)$, mapped cleanly to `[0, 100]` via $50.0 + 50.0 \cdot \tanh(1.5 \cdot \mu)$.
   - Uncertainty bonus (only gated when `S_rules >= 75.0`):
     $$\sigma(O, C) = \alpha_{\text{lin}} \sqrt{x(O, C)^T A^{-1} x(O, C)}$$
   - **Performance guard:** During `generateOutfits`, compute $S_{\text{bandit}}$ for all rule-passing outfits using a fast dot product $\hat{\theta}^T x$ (`O(D)` per outfit), and compute the quadratic uncertainty $\sqrt{x^T A^{-1} x}$ only for the top ~`150` rule/base-ranked candidates (matching `neuralBatchLimit` in [`OutfitScoringEngine`](../core/scoring/src/main/kotlin/com/fitfolio/core/scoring/OutfitScoringEngine.kt#L35)) to guarantee `< 30 ms` total runtime!

### 4.4 Updated `S_personal` & Pairwise Graph Integration

- **Dual Personal Signal:**
  - `S_pair`: existing average pairwise affinity from `item_pair_graph` (`computePersonalScore`).
  - `S_bandit`: `LinUCB` generalized preference score (`[0.0, 100.0]`).
  - Combine into `S_personal`:
    $$S_{\text{personal}} = (1 - \beta) \cdot S_{\text{pair}} + \beta \cdot S_{\text{bandit}}$$
    where $\beta = \min(0.60,\ \text{banditUpdates} / 25.0 \cdot 0.60)$, so early ratings steer via exact pairs and smoothly shift up to `60%` of `S_personal` toward generalized `LinUCB` style as ratings accumulate.
- **Pair-Graph Updates on Home Rating:**
  - Map rating $r$ to scaled pair delta $\Delta_{\text{pair}} = 0.30 \cdot r$ (clamped in `[-2.0, +2.0]`), without touching `pairWearCount` or garment laundry counters.
  - Note: For `Pass` ($r = -0.80$), do **not** permanently veto pairs (`vetoed = false`), keeping permanent vetoes reserved for `Never Pair`.

---

## 5. Exact Codebase Integration Map

| Module | File(s) | Exact Changes |
| :--- | :--- | :--- |
| `:core:model` | [`Enums.kt`](../core/model/src/main/kotlin/com/fitfolio/core/model/Enums.kt), [`ScoringModels.kt`](../core/model/src/main/kotlin/com/fitfolio/core/model/ScoringModels.kt), [`TasteAndContextModels.kt`](../core/model/src/main/kotlin/com/fitfolio/core/model/TasteAndContextModels.kt) | Add `OutfitAction.RATED`, `OutfitRatingLevel` (`PASS`, `MEH`, `GOOD`, `LOVE`), `UserTasteModelState` (`weights: FloatArray`, `covInv: FloatArray`, `updateCount: Int`), and `banditState` on `ScoringContext`. |
| `:core:database` | [`OutfitLogEntity.kt`](../core/database/src/main/kotlin/com/fitfolio/core/database/entity/OutfitLogEntity.kt), new `UserTasteModelEntity.kt` + `UserTasteModelDao.kt`, [`FitFolioDatabase.kt`](../core/database/src/main/kotlin/com/fitfolio/core/database/FitFolioDatabase.kt), [`RoomWardrobeRepository.kt`](../core/database/src/main/kotlin/com/fitfolio/core/database/repository/RoomWardrobeRepository.kt), [`BackupRestoreManager.kt`](../core/database/src/main/kotlin/com/fitfolio/core/database/backup/BackupRestoreManager.kt) | Bump `SCHEMA_VERSION` `1 -> 2` with Room `Migration(1, 2)` adding `rating_value REAL` to `outfit_logs` and creating `user_taste_model` (`id = 1`, `theta_blob`, `cov_inv_blob`, `update_count`, `updated_at`). Add `recordOutfitRating(...)` transaction to `WardrobeRepository` and include `user_taste_model` in `REQUIRED_TABLES` + backup validation. |
| `:core:scoring` | [`TasteGraphEngine.kt`](../core/scoring/src/main/kotlin/com/fitfolio/core/scoring/TasteGraphEngine.kt), new `PersonalTasteBandit.kt`, [`OutfitScoringEngine.kt`](../core/scoring/src/main/kotlin/com/fitfolio/core/scoring/OutfitScoringEngine.kt) | Implement pure-Kotlin feature extractor, Sherman-Morrison `LinUCB` updater, `recordOutfitRating(...)`, and pre-extracted per-garment feature caching inside `generateOutfits` for `< 30 ms` speed. |
| `:core:ui` | [`OutfitCandidateCard.kt`](../core/ui/src/main/kotlin/com/fitfolio/core/ui/components/OutfitCandidateCard.kt), [`OutfitActionHelper.kt`](../core/ui/src/main/kotlin/com/fitfolio/core/ui/components/OutfitActionHelper.kt) | Declutter card (collapsible score breakdown, remove legend strip, compact `Never Pair` icon), add 4-level tap-rating bar (`onRateOutfit`), and share `recordOutfitRating(...)` helper across `MorningFeed` and `LockItemBuilder`. |
| `:feature:morningfeed` | [`MorningFeedScreen.kt`](../feature/morningfeed/src/main/kotlin/com/fitfolio/feature/morningfeed/MorningFeedScreen.kt), [`MorningFeedViewModel.kt`](../feature/morningfeed/src/main/kotlin/com/fitfolio/feature/morningfeed/MorningFeedViewModel.kt) | Declutter top header/AI filter bar/bottom controls; track `ratedOutfitsByKey` in `MorningFeedUiState`; pass `UserTasteModelState` into `ScoringContext` and persist rating actions. |
| `:feature:scanner` | [`StoreScannerViewModel.kt`](../feature/scanner/src/main/kotlin/com/fitfolio/feature/scanner/StoreScannerViewModel.kt) | Include `UserTasteModelState` in `StoreScannerSimulator` `ScoringContext` so prospective purchases reflect learned style taste. |

---

## 6. Verification Plan

1. **Pure JVM Tests (`:core:scoring`):**
   - `PersonalTasteBanditTest`: verify Sherman-Morrison matrix update matches exact ridge solution, numerical stability over `1,000` sequential updates, cold-start generalization to unseen garments sharing fit/color/embedding similarity, and `< 30 ms` latency benchmark on `15,000` combinations.
   - `TasteGraphEngineTest`: verify `recordOutfitRating` updates `affinityScore` without incrementing `wearsSinceWash` or cooldowns.
2. **Persistence & Migration Tests (`:core:database`):**
   - Room `Migration(1, 2)` test verifying existing v1 rows migrate intact and `BackupRestoreManagerTest` round-trips `user_taste_model` + `rating_value` cleanly.
3. **UI & ViewModel Tests (`:feature:morningfeed`):**
   - Verify `MorningFeedScreenTest` asserts zero overlapping/duplicate legend controls, collapsible score details on tapping `Match`, and tapping `Love`/`Pass` updates `ratedOutfitsByKey` without triggering laundry cooldowns.

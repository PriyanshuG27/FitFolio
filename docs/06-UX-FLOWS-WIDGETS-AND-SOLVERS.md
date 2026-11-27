# 06 — Daily UX Flows, Solvers & Glance Home-Screen Widget

## 1. Zero-Burnout 14-Day Lazy Ingestion

Forcing users to photograph 50 clothes on Day 1 causes immediate churn. FitFolio starts empty:
1. **Wear-or-Fold Capture:** Snap items as you wear them or fold laundry (~10 seconds/item via CameraX 1.6.2 or System Photo Picker batch selection).
2. **Instant Cutout + Auto-Fill:** ML Kit Subject Segmentation isolates the garment, CIELAB K-Means populates top-3 color chips, and (in Phase 2) `Marqo-FashionSigLIP` + Smart Defaults fill Slot, Subcategory, Formality, Fit, Pattern, Fabric, Warmth, and Lanes.
3. **1-Tap Confirm:** User only fixes edge-case overrides (e.g., tapping a different color chip under warm lights or toggling `stock_count` for multi-pack tees).

---

## 2. 8:00 AM Morning Outfit Feed & Feedback Loop

- **Lane Switcher:** Material 3 Expressive segmented chips for `College`, `Regular`, `Gym`, `Dates`, `Outings` (auto-defaults to day-of-week heuristic, e.g., `College` Mon–Fri morning).
- **Weather Pill:** Shows cached Open-Meteo temp & rain status (e.g., `18°C • Dry`) with automatic warmth/rain filtering.
- **Outfit Card Anatomy:**
  - Clean cutout stack (`Layer` + `Top` + `Bottom` + `Footwear`).
  - Score badge + **`Untried Match`** chip when `S_rules >= 75` and `pair_wear_count == 0`.
  - **Weakest-Piece Diagnosis Banner (Phase 3):** When `MID` head flags one piece (`p_i > 0.65`), highlights that slot with *"Strong base — swap these shoes?"* and 2 instant swap chips.
- **3-Button Feedback Bar:**
  1. **`Wore This`:** Logs `WORE`, boosts all pairwise edges (`+0.25`), increments wear counts, triggers laundry cooldown if `wears_since_wash >= stock_count * wear_limit`.
  2. **`Swap One Piece`:** Opens single-slot replacement sheet (`Top`, `Bottom`, `Footwear`, or `Layer`) sorted by instant re-scoring (`< 5 ms`); applies `-0.35` only to edges touching the rejected piece.
  3. **`Never Pair`:** Prompts which 2 items clashed and sets `vetoed = 1` permanently.

---

## 3. Core Utility Workflows

### 3.1 "Lock One Item" Builder (`< 15 ms`)
- Tap any garment in the Wardrobe Grid (*"I want to wear my Brown Pullover today"*).
- Locks that item's slot and runs `generate_outfits` across the remaining slots in `< 15 ms`, returning the highest-scoring clean completions.

### 3.2 "Should I Buy This?" Store Rack Scanner
1. Snap a shirt/jacket/shoe on a store hanger via CameraX.
2. Sequential pipeline (~1s total): ML Kit cutout → CIELAB color snap → `Marqo-FashionSigLIP` 512-dim embedding + Smart Defaults → temporary in-memory `CandidateGarment`.
3. Runs exhaustive simulation against your **entire owned closet** (ignoring current laundry cooldowns):
   - **Compatibility Report:** *"Unlocks **14 new outfits** scoring `>= 82` with your existing bottoms & shoes (best pairs: Dark Indigo Jeans, Black Korean Pants, White & Black Sneakers)."*
   - **Redundancy Check:** Flags if you already own `>= 2` items with cosine similarity `> 0.90` and identical color/formality (*"You already own 2 similar black tees — skip unless replacing"*).

### 3.3 Zero-Chore Automatic Laundry
- Every worn item tracks `wears_since_wash`. Once `wears_since_wash >= stock_count * wear_limit`, `cooldown_until_epoch = now + 5 days` hides it automatically.
- **Global `"Did Laundry"` Button:** 1 tap resets all active cooldowns.
- **Per-Item `"Clean Now"` Toggle:** Overrides cooldown immediately if a specific shirt was washed early.

### 3.4 Set-Cover Trip Packing Solver
- **Inputs:** `days` (e.g., `4`), `target_temp_c` (or weather range), and requested lane counts (e.g., `2 College/Day, 1 Date Night, 1 Gym`).
- **Algorithm (Local Greedy + Local Swap Refinement):**
  1. Filter closet by `target_temp_c` and requested lanes.
  2. Iteratively select the next garment that maximizes **`marginal_new_high_scoring_outfits_unlocked / bag_slot_cost`**, weighted to satisfy minimum lane coverage (`>= 1` outfit per requested day/lane, reusing bottoms/shoes/layers heavily).
  3. Output minimal packing checklist (e.g., *3 tops, 2 bottoms, 1 layer, 2 shoes → 11 distinct high-scoring outfits across 4 days*).

---

## 4. Jetpack Glance `1.2.0` Home-Screen Widget

- Built with `androidx.glance:glance-appwidget:1.2.0` and `glance-material3:1.2.0`.
- **Morning Refresh:** `WorkManager` schedules a lightweight periodic refresh at ~7:30 AM (pure Kotlin scoring, zero ML model loading).
- **Widget Layout:**
  - Compact 4×2 / 4×3 adaptive card showing today's #1 weather-filtered `Top + Bottom + Footwear (+ Layer)` thumbnails, lane label, and score.
  - **1-Tap `Shuffle`:** Cycles to the next diverse top pick in `GlanceStateDefinition` (`DataStore`).
  - **1-Tap `Wore It`:** Executes `LogWearActionCallback` directly from the launcher without opening the app.

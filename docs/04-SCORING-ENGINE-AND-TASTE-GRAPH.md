# 04 — 4-Signal Scoring Engine, Diversity Reranker & Taste Graph

This specification matches and extends the Phase 0 reference implementation in [`phase0_smoke_test/scorer.py`](../phase0_smoke_test/scorer.py), which was validated on both synthetic and real 27-archetype wardrobes.

---

## 1. Execution Flow (`< 30 ms` Budget)

For every active outfit tuple `(Top, Bottom, Footwear, Optional Layer)`:
1. **Stage 1 — Hard Vetoes:** Binary discard if any rule breaks (0% weight, 100% authority).
2. **Stage 2 — `S_rules ∈ [0, 100]`:** Deterministic styling, color, silhouette, footwear, and face-undertone score.
3. **Stage 3 — `S_neural ∈ [0, 100]`:** `< 3 MB` `VICTOR`/`OutfitTransformer` set compatibility & mismatch diagnosis (hard-capped at `30%`).
4. **Stage 4 — `S_personal ∈ [0, 100]`:** Local SQLite `item_pair_graph` + UCB1 Untried Match exploration bonus.
5. **Feed Diversity Reranker (Greedy MMR):** Prevents monochrome or duplicate staples from crowding all top slots.

---

## 2. Stage 1: Hard Vetoes (Binary Gate)

An outfit is discarded immediately if **any** condition holds:

| Veto Name | Exact Condition | Rationale & Exceptions |
| :--- | :--- | :--- |
| `cooldown` | Any item has `cooldown_until_epoch > now` or `is_available == false`. | Enforces automatic laundry rotation. |
| `lane_lock` | Requested `lane` bit missing from any item's `lanes_bitmask`. | Prevents `GYM` tees or `BLACK SPORTS SHOES` from leaking into `COLLEGE` or `DATE`. |
| `permanent_pair_veto` | Any pair `(i, j)` in the outfit has `vetoed == 1` in `item_pair_graph`. | Honors permanent user **"Never Pair"** decisions. |
| `formality_band` | `max(non_bridge_formalities) - min(non_bridge_formalities) > 1`, OR a bridge item pairs with items outside `[2, 4]`. | **`is_versatile_bridge = true`** items (e.g., clean white/black leather sneakers, grey/beige minimal sneakers) bridge levels `2–4` without failing spread checks. |
| `pattern_clash` | Count of items with `pattern == BUSY` exceeds `1`. | Blocks graphic tee + loud plaid/patterned footwear. |
| `double_denim_low_contrast` | `bottom.is_denim` AND `(top.is_denim OR layer.is_denim)` AND `|lightness(upper_denim) - lightness(bottom)| < 2`. | Allows crisp light-denim jacket + black/dark jeans; blocks matching mid-blue Canadian tuxedos. |
| `fabric_clash` | `POLY_ATHLETIC` paired with any of `{WOOL, LEATHER_DRESS, OXFORD_POPLIN}`. | Prevents gym poly tops/trainers mixing with tailored wool trousers or oxford shirts. |
| `weather_too_warm_for_heavy_layer` | `temp_c > 24.0` AND `layer.warmth == HEAVY`. | Never recommends winter wool jackets in warm weather. |
| `weather_requires_warm_layer` | `temp_c < 16.0` AND `max(top.warmth, layer.warmth) < MID`. | *(Phase 0 fix)* Allows solo `MID`-warmth hoodies/sweatshirts/pullovers at 15°C while requiring a layer over thin tees/shirts. |
| `rain_sensitive_footwear` | `rain_prob > 50%` AND `footwear.rain_sensitive == true`. | Protects suede boots/canvas sneakers on rainy days. |
| `bulky_hoodie_layer` | *(Phase 0 fix)* `layer != null` AND `top.subcategory == Hoodie` AND `layer.fit != RELAXED_OVERSIZED`. | Prevents stuffing a fleece hoodie under a slim/regular structured jacket. |

---

## 3. Stage 2: Deterministic Styling Score (`S_rules ∈ [0, 100]`)

```
S_rules_raw = 0.35 * S_color + 0.25 * S_silhouette + 0.20 * S_footwear + 0.20 * S_face
S_rules     = S_rules_raw - (5.0 if layer.warmth == HEAVY and temp_c >= 20.0 else 0.0)
```

### 3.1 Color Harmony (`S_color` — 35% of `S_rules`)
1. **20×20 Symmetric Color Matrix (`C(c_a, c_b) ∈ [-1.0, +1.0]`):**
   - Average `C` across all `3` (or `6` with layer) item pairs, mapped via `(avg + 1.0) * 50.0`.
   - Encodes high-confidence anchors (`NAVY + BEIGE = +1.0`, `WHITE + DARK_DENIM = +1.0`, `OLIVE + BLACK = +0.9`, `BLACK + BLACK = +0.85`), neutral/muted pairings (`+0.65`), and clashes (`BLACK + NAVY = -0.6`, `OLIVE + FOREST_GREEN = -0.45`, `BRIGHT + BRIGHT = -0.8`).
   - *(Phase 0 fix)* `BLACK + BROWN_TAN` is `+0.4` in the matrix so **Brown Pullover + Black Korean Pants** scores cleanly; the classic black-pants/brown-dress-shoe clash is handled specifically in `S_footwear`.
2. **Lightness Contrast & Monochrome Bonus:**
   - Let `upper = layer ?: top`. Compute `l_diff = |rank(upper.lightness) - rank(bottom.lightness)|`.
   - `+10.0` if `l_diff == 2` OR all items are neutral in the same lightness tier (`all_neutral_mono`).
   - `+5.0` if `l_diff == 1` OR intentional all-black base (`upper == BLACK && bottom == BLACK`).
   - `-8.0` otherwise (muddy same-tier dark-navy/charcoal collisions).
3. **Top-vs-Layer Separation Penalty *(Phase 0 fix)*:**
   - `-10.0` if `layer != null && layer.primary_color == top.primary_color && layer.primary_color != BLACK` (prevents `Navy Polo + Navy Chore Jacket` outranking contrasting shirts under navy).
4. **Color Anchor Rule:**
   - `-18.0 * max(0, count(distinct non_neutral colors) - 1)`.

### 3.2 Silhouette & Proportion Balance (`S_silhouette` — 25% of `S_rules`)
Evaluated on `(upper_fit, bottom_fit)` where `upper_fit = layer?.fit ?: top.fit`:
- **Universal Vetoes/Penalties:**
  - `RELAXED_OVERSIZED` upper + `SLIM` bottom → `25.0` (top-heavy mushroom silhouette).
  - `RELAXED_OVERSIZED` bottom + formal `LEATHER_DRESS` (`formality >= 4`) → `25.0`.
- **Lane-Conditioned Proportion Matrix *(Updated with Phase 0 Real-Closet Tuning)*:**

| `(upper_fit, bottom_fit)` | `COLLEGE` | `DATE` | `REGULAR` / `OUTING` |
| :--- | :---: | :---: | :---: |
| `REGULAR + REGULAR` | `92` | `92` | `88` |
| `SLIM + REGULAR` | `90` | `90` | `82` |
| `SLIM + SLIM` | `88` | `88` | `75` |
| `REGULAR + RELAXED_OVERSIZED` *(e.g., Shirt/Knit + Korean Pleated/Baggy)* | **`86`** | **`84`** | `85` |
| `REGULAR + SLIM` | `85` | `85` | `74` |
| `RELAXED_OVERSIZED + RELAXED_OVERSIZED` | **`84`** | `70` | **`92`** |
| `RELAXED_OVERSIZED + REGULAR` | `82` | `74` | **`90`** |

### 3.3 Footwear Cohesion (`S_footwear` — 20% of `S_rules`)
- **Broad Neutrals (`WHITE`, `OFF_WHITE_CREAM`, `BLACK`, `CHARCOAL`, `LIGHT_GRAY`):** Base `90.0`.
  - *(Phase 0 two-tone sneaker upgrade)* If `footwear.secondary_color != null`: `+4.0` if `secondary_color` echoes `top`, `bottom`, `layer`, or `accessory_accent`; `-6.0` if `secondary_color` is an unrelated non-neutral accent.
- **Brown Leather vs. Black Formal Bottoms:** If `footwear == BROWN_TAN && bottom == BLACK && bottom.formality >= 3` → `35.0`.
- **Non-Neutral / Earth Sneakers (`BEIGE_KHAKI`, `BROWN_TAN`, `OLIVE`, etc.):** `92.0` if echoing top/layer/bottom/accessory; `84.0` for versatile `BEIGE_KHAKI` sneakers with core wardrobe neutrals/earth tones; `45.0` if introducing an unrelated 3rd/4th color.

### 3.4 Face-Proximity Undertone (`S_face` — 20% of `S_rules`)
- Uses `δ_face ∈ [-1.0, +1.0]` from `user_color_profile` for `face_item = layer ?: top`:
  `S_face = (δ_face + 1.0) * 50.0` (defaults to `50.0` when `δ_face = 0.0`).

---

## 4. Stage 3: Tiny Neural Compatibility & Mismatch Head (`S_neural`, Hard-Capped at 30%)

- **Architecture:** Compact **2-layer Transformer** (`< 3 MB` exported to `.tflite`, executed via **LiteRT `2.4.0` `CompiledModel` API**).
- **Inputs:** Frozen `512-dim` `Marqo-FashionSigLIP` vectors `{v_1, ..., v_k}` + learned slot embeddings (`TOP`, `BOTTOM`, `LAYER`, `FOOTWEAR`).
- **Multi-Task Training (`VICTOR[MTL]`):**
  1. **Outfit Compatibility Regression (`OCr`):** MSE loss predicting continuous set harmony `y ∈ [0, 1]`.
  2. **Mismatching Item Detection (`MID`):** Per-token binary cross-entropy predicting mismatch probability `p_i ∈ [0, 1]`, trained using synthetic hard-negative swaps (Polyvore-MISFITs method).
- **UX Payoff (Weakest-Piece Diagnosis):** When `S_neural` flags `p_i > 0.65` on one slot, the UI displays *"Shirt + Korean pants are a 91% match; swap these shoes"* and surfaces top-2 swap candidates.
- **Strict 30% Cap:** Prevents dataset skew (SHIFT15M Japanese street style / Polyvore womenswear) from overriding deterministic rules or user taste.

---

## 5. Stage 4: Personal Taste Graph, Exploration & Feed Diversity

### 5.1 Pairwise Affinity Graph (`item_pair_graph`)
Every unordered pair `(min(id_a, id_b), max(id_a, id_b))` stores `affinity_score ∈ [-2.0, +2.0]`, initialized at `0.0`:
- **"Wore This":** All pairs in outfit `+= 0.25` (clamped); increment `pair_wear_count` and trigger garment laundry cooldowns.
- **"Swap One Piece" (on slot `X`):** Pairs touching `X` `+= -0.35`; remaining kept pairs untouched (or `+0.05`). Far higher signal-to-noise than whole-outfit rejection.
- **"Never Pair":** Sets `vetoed = 1` permanently between the conflicting pair.

Normalized into `S_personal ∈ [0, 100]` using average pairwise `affinity_score`: `((avg_affinity / 2.0) + 1.0) * 50.0`.

### 5.2 Untried Match Radar (UCB1 Exploration Bonus)
Triggered **only** when `S_rules >= 75.0` (safety floor):
$$\text{Bonus}_{\text{novelty}}(O) = \alpha \cdot \sqrt{\frac{\ln(N_{\text{total}} + 1)}{1 + \text{pair\_wear\_count}(T, B)}} + \beta \cdot \mathbb{I}[\text{untried\_high\_rule\_match}(O)]$$
Surfaces high-scoring forgotten combinations with an **"Untried Match"** badge.

### 5.3 Cold-Start to Mature Ensemble Schedule
- **Cold Start (`< 10` logged wears, Phase 1 before Stage 3):** `0.85 * S_rules + 0.15 * S_novelty`
- **Cold Start (`< 10` logged wears, Phase 3 with Stage 3):** `0.60 * S_rules + 0.30 * S_neural + 0.10 * S_novelty`
- **Mature (`>= 30` logged wears):** `0.35 * S_rules + 0.30 * S_neural + 0.35 * S_personal` (linearly interpolated between 10 and 30 wears).

### 5.4 Greedy Diversity Reranker (Validated in Phase 0)
Without reranking, closets heavy in one color (e.g., 6 black tops + 4 black bottoms) fill the Top 15 with minor variations of the same fit. FitFolio applies a greedy MMR selection pass over the sorted candidates:
```kotlin
effectiveScore = outfit.score - 4.5 * seenTopCount[top.id] - 3.0 * seenColorPairCount[top.color, bottom.color]
```
This guarantees tees, pullovers, hoodies, shirts, and layered fits all appear in the morning Top 15 while preserving rule quality.

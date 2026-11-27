# 05 — Data Model, Room 3.0.3 Schema & Local Storage

## 1. Minimal Viable Garment Schema (6 Core + 2 Physical Guardrails)

1. **Slot:** `TOP | BOTTOM | LAYER | FOOTWEAR`
2. **Color Buckets (20-Color Vocabulary):** `primary_color`, `secondary_color` (nullable), plus derived `is_neutral`, `is_denim`, `lightness_tier` (`DARK | MID | LIGHT`)
3. **Formality (`1–5`):** `1` Gym/Lounge → `2` Casual/College → `3` Smart-Casual/Outing → `4` Date/Sharp → `5` Formal (plus `is_versatile_bridge` for levels `2–4`)
4. **Fit / Silhouette:** `SLIM | REGULAR | RELAXED_OVERSIZED | ATHLETIC`
5. **Pattern:** `SOLID | SUBTLE | BUSY`
6. **Occasion Lanes (bitmask):** `GYM (1)`, `REGULAR (2)`, `COLLEGE (4)`, `OUTING (8)`, `DATE (16)`
7. **Warmth Tier:** `LIGHT | MID | HEAVY`
8. **Fabric Class:** `COTTON_KNIT | DENIM | CHINO_TWILL | OXFORD_POPLIN | FLEECE | POLY_ATHLETIC | LEATHER_SUEDE | CANVAS | WOOL | LEATHER_DRESS`

### The 20-Color Fashion Vocabulary
- **Core Neutrals (8):** `WHITE`, `OFF_WHITE_CREAM`, `LIGHT_GRAY`, `CHARCOAL`, `BLACK`, `BEIGE_KHAKI`, `BROWN_TAN`, `NAVY`
- **Denim Neutrals (3):** `LIGHT_DENIM`, `MID_DENIM`, `DARK_DENIM`
- **Muted Earth & Everyday Accents (6):** `OLIVE`, `FOREST_GREEN`, `MAROON_BURGUNDY`, `RUST_TERRACOTTA`, `PASTEL_BLUE`, `DUSTY_PINK_LAVENDER`
- **High-Saturation / Statement Accents (3):** `BRIGHT_RED_ORANGE`, `BRIGHT_YELLOW_MUSTARD`, `BRIGHT_BLUE_GREEN`

---

## 2. Expanded Category-Driven Smart Defaults

Selecting a subcategory during ingestion auto-populates 5+ fields so the user only confirms or edits exceptions (~10s/item):

| Subcategory | Slot | Formality | Default Fit | Default Warmth | Default Fabric | Default Lanes | Wear Limit |
| :--- | :--- | :---: | :--- | :--- | :--- | :--- | :---: |
| **Gym Tee / Tank** | `TOP` | 1 | `ATHLETIC` | `LIGHT` | `POLY_ATHLETIC` | Gym | 1 |
| **Solid Crewneck Tee** | `TOP` | 2 | `REGULAR` | `LIGHT` | `COTTON_KNIT` | Regular, College, Outing | 1 |
| **Oversized / Boxy Tee** | `TOP` | 2 | `RELAXED_OVERSIZED` | `LIGHT` | `COTTON_KNIT` | Regular, College, Outing | 1 |
| **Polo / Knit Shirt** | `TOP` | 3 | `REGULAR` | `LIGHT` | `COTTON_KNIT` | College, Outing, Date | 1 |
| **Oxford / Casual Shirt** | `TOP` | 3–4 | `REGULAR` | `LIGHT` | `OXFORD_POPLIN` | College, Outing, Date | 1 |
| **Hoodie / Sweatshirt** | `TOP` | 2 | `RELAXED_OVERSIZED` | `MID` | `FLEECE` | Regular, College, Outing | 3 |
| **Knit Pullover** | `TOP` | 3 | `REGULAR` | `MID` | `COTTON_KNIT` | College, Outing, Date | 3 |
| **Dark Straight/Slim Jeans** | `BOTTOM` | 3 | `REGULAR` | `MID` | `DENIM` | Regular, College, Outing, Date | 4 |
| **Baggy / Relaxed Jeans** | `BOTTOM` | 2 | `RELAXED_OVERSIZED` | `MID` | `DENIM` | Regular, College, Outing | 4 |
| **Korean Pleated / Wide Trousers** | `BOTTOM` | 3–4 | `RELAXED_OVERSIZED` | `MID` | `WOOL` / `CHINO_TWILL` | College, Outing, Date | 4 |
| **Cargo Pants** | `BOTTOM` | 2 | `RELAXED_OVERSIZED` | `MID` | `CHINO_TWILL` | Regular, College, Outing | 3 |
| **Minimalist / Two-Tone Sneaker** | `FOOTWEAR` | 3 *(bridge)* | `REGULAR` | `LIGHT` | `LEATHER_SUEDE` | Regular, College, Outing, Date | 0 *(unlimited)* |
| **Sports / Running Shoes** | `FOOTWEAR` | 1 | `ATHLETIC` | `LIGHT` | `POLY_ATHLETIC` | Gym, Regular | 0 |
| **Overshirt / Shacket / Bomber** | `LAYER` | 3 | `RELAXED_OVERSIZED` | `MID` | `CHINO_TWILL` | Regular, College, Outing, Date | 5 |
| **Wool / Structured Jacket** | `LAYER` | 4 | `REGULAR` | `HEAVY` | `WOOL` | College, Outing, Date | 6 |

---

## 3. Room `3.0.3` (`androidx.room3`) SQLite Schema

In addition to the four core tables, `v1.1` adds `stock_count` / `clean_stock_count` (for multi-pack staples discovered in Phase 0, e.g., `3–4 black normal-fit tees` sharing one archetype entry without cluttering the closet or losing rotation!) plus `weather_cache` and `trip_packs`.

```sql
CREATE TABLE garments (
    id TEXT PRIMARY KEY,
    image_cutout_path TEXT NOT NULL,
    slot TEXT NOT NULL,                 -- TOP | BOTTOM | LAYER | FOOTWEAR
    subcategory TEXT NOT NULL,
    primary_color TEXT NOT NULL,        -- 20-bucket enum
    secondary_color TEXT,
    lightness_tier TEXT NOT NULL,       -- DARK | MID | LIGHT
    is_neutral INTEGER NOT NULL,
    is_denim INTEGER NOT NULL,
    formality INTEGER NOT NULL,         -- 1..5
    is_versatile_bridge INTEGER DEFAULT 0,
    fit TEXT NOT NULL,                  -- SLIM | REGULAR | RELAXED_OVERSIZED | ATHLETIC
    pattern TEXT NOT NULL,              -- SOLID | SUBTLE | BUSY
    fabric TEXT NOT NULL,
    warmth TEXT NOT NULL,               -- LIGHT | MID | HEAVY
    rain_sensitive INTEGER DEFAULT 0,
    lanes_bitmask INTEGER NOT NULL,
    stock_count INTEGER DEFAULT 1,      -- e.g. 4 for "4x identical black crewneck tees"
    embedding_fp16 BLOB,                -- 512 * 2 bytes = 1024 bytes (Marqo-FashionSigLIP)
    wears_since_wash INTEGER DEFAULT 0,
    wear_limit INTEGER DEFAULT 1,       -- Total clean wears = stock_count * wear_limit
    cooldown_until_epoch INTEGER DEFAULT 0,
    total_wears INTEGER DEFAULT 0,
    created_at INTEGER NOT NULL
);

CREATE TABLE item_pair_graph (
    item_a_id TEXT NOT NULL,            -- lexicographically smaller ID
    item_b_id TEXT NOT NULL,
    affinity_score REAL DEFAULT 0.0,    -- clamped [-2.0, +2.0]
    pair_wear_count INTEGER DEFAULT 0,
    vetoed INTEGER DEFAULT 0,           -- 1 = permanent "Never Pair"
    updated_at INTEGER NOT NULL,
    PRIMARY KEY (item_a_id, item_b_id)
);

CREATE TABLE outfit_logs (
    id TEXT PRIMARY KEY,
    top_id TEXT NOT NULL,
    bottom_id TEXT NOT NULL,
    footwear_id TEXT NOT NULL,
    layer_id TEXT,
    lane TEXT NOT NULL,
    temp_c REAL,
    action TEXT NOT NULL,               -- WORE | SWAPPED | REJECTED
    swapped_slot TEXT,
    rule_score REAL,
    neural_score REAL,
    personal_score REAL,
    logged_at INTEGER NOT NULL
);

CREATE TABLE user_color_profile (
    color_bucket TEXT PRIMARY KEY,
    face_modifier REAL DEFAULT 0.0,     -- [-1.0, +1.0] from Face Landmarker + manual overrides
    source TEXT NOT NULL                -- AUTO_SCAN | USER_OVERRIDE
);

CREATE TABLE weather_cache (
    id INTEGER PRIMARY KEY CHECK (id = 1),
    temp_c REAL NOT NULL,
    apparent_temp_c REAL NOT NULL,
    precip_prob REAL NOT NULL,
    humidity REAL NOT NULL,
    fetched_at_epoch INTEGER NOT NULL
);

CREATE TABLE trip_packs (
    id TEXT PRIMARY KEY,
    title TEXT NOT NULL,
    days INTEGER NOT NULL,
    target_temp_c REAL NOT NULL,
    garment_ids_json TEXT NOT NULL,
    created_at INTEGER NOT NULL
);
```

---

## 4. Multi-Pack Staple Rotation (`stock_count`)

Phase 0 revealed a common real-world closet pattern: owning **3–4 identical black normal-fit tees** or **2 pairs of identical blue jeans**.
- **Problem:** Storing 4 separate rows pollutes the closet grid and creates 4 duplicate outfit cards; storing 1 row with `wear_limit = 1` hides all 4 tees for 5 days after wearing just one.
- **Clean Solution:** One garment row with `stock_count = 4` and `wear_limit = 1` allows `4` wears before triggering the 5-day laundry cooldown, while keeping a single visual archetype in the ranking feed. **"Did Laundry"** resets `wears_since_wash = 0` and `cooldown_until_epoch = 0`.

---

## 5. Privacy & 1-Tap Local Backup / Migration

- **Disable Android Auto Backup Cloud Sync:** Set `android:allowBackup="false"` (and `dataExtractionRules` excluding `files/cutouts/` and `databases/`) in `AndroidManifest.xml` so Google Drive backups never silently upload garment photos or face profiles.
- **1-Tap Local ZIP Export:** Exports `fitfolio_backup_YYYYMMDD.zip` via Android Storage Access Framework (`CreateDocument`) containing:
  - `manifest.json` (schema version, app version, checksums)
  - `database/fitfolio.db` (WAL checkpointed before copy)
  - `cutouts/*.webp` (compressed 512–1024 px alpha WebPs)

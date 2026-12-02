# 11 — V2 Execution Prompts (`gravitas` Skill + Antigravity `/swarm`)

Ready-to-paste prompts for executing V2 Phases 1–3 in **Antigravity** using **`/swarm`** orchestration and the **`gravitas`** engineering reliability skill (`C:\Users\pri27\.agents\skills\gravitas\SKILL.md`).

> [!TIP]
> **How to use this playbook:**
> 1. Run one phase prompt per fresh conversation (keeps context crisp and avoids cross-phase Room migration collisions).
> 2. Each prompt triggers `/swarm`, enforces `gravitas` **deep** policy + task contract + baseline regression check, assigns **disjoint `workspace:"share"` write scopes** per worker, merges finished branches back into the coordinator before calling `swarm(kill)`, and finishes with an independent read-only `verifier` issuing `VERDICT: PASS`.

---

## Prompt 1 — V2 Phase 1: Home UI Declutter + Tap-Rating Loop + `LinUCB` Personalization

Paste everything inside the code block into a new Antigravity chat:

```text
/swarm Use the gravitas skill (C:\Users\pri27\.agents\skills\gravitas\SKILL.md) with profile=deep/team to implement FitFolio V2 Phase 1 strictly according to docs/08-V2-PHASE1-RATING-AND-LINUCB.md.

## 1. Gravitas Protocol & Task Contract (Coordinator First)
Before spawning any editing worker:
1. Read C:\Users\pri27\.agents\skills\gravitas\SKILL.md, references/task-contract.md, references/delegation.md, and references/verification.md.
2. Read docs/08-V2-PHASE1-RATING-AND-LINUCB.md completely, plus the existing target files and tests in :core:model, :core:scoring, :core:database, :core:ui, :feature:morningfeed, and :feature:scanner.
3. Emit the Gravitas Policy Record (`planning: "deep"`, `context_depth: "dependency"`, `verification_depth: "suite"`, `delegation: "team"`) and record baseline unit tests + lint on Windows using .\gradlew.bat:
   .\gradlew.bat :core:model:test :core:scoring:test :core:database:testDebugUnitTest :core:ui:testDebugUnitTest :feature:morningfeed:testDebugUnitTest :feature:scanner:testDebugUnitTest
4. Establish an explicit Task Contract with these non-negotiable constraints:
   - Rating UI MUST be a tap-only 4-level pill bar (Pass / Meh / Good / Love) — NO horizontal Slider.
   - Rating MUST NOT modify wearsSinceWash, totalWears, or laundry cooldowns.
   - :core:scoring MUST remain 100% pure Kotlin (kotlin-stdlib only, zero android.* imports) and stay < 30 ms for 15,000 outfit tuples.
   - Stage 3 neural weight cap (<= 30%) and Stage 1 hard vetoes MUST remain intact.
   - Room schema v1 -> v2 migration + BackupRestoreManager ZIP backup/restore compatibility MUST pass.

## 2. Swarm Topology & Disjoint Write Scopes
Set swarm title: "FitFolio V2 Phase 1 — Rating & LinUCB"

### Wave 1 (Shared Contract — Coordinator or single worker `model-contract` with workspace:"share")
- Scope: ONLY core/model/**
- Add OutfitAction.RATED, OutfitRatingLevel (PASS, MEH, GOOD, LOVE with reward mappings), UserTasteModelState (weights, covInv, updateCount), and banditState on ScoringContext.
- Land/merge Wave 1 into coordinator working copy and verify `:core:model:test` before launching Wave 2.

### Wave 2 (Parallel `workspace:"share"` workers — strictly disjoint directories)
1. Worker `scoring-bandit` (allowed_write_scope: `core/scoring/**`):
   - Implement PersonalTasteBandit.kt (pure-Kotlin 48-dim feature extractor + deterministic 768->16 projection + Sherman-Morrison LinUCB incremental updater + forgetting factor).
   - Update TasteGraphEngine.kt (recordOutfitRating) and OutfitScoringEngine.kt (integrate S_bandit + gated LinUCB uncertainty into S_personal with per-garment feature caching).
   - Add JVM unit tests + 15k-combo < 30 ms benchmark tests.
2. Worker `db-taste` (allowed_write_scope: `core/database/**`):
   - Update OutfitLogEntity.kt (rating_value), add UserTasteModelEntity.kt + UserTasteModelDao.kt, bump FitFolioDatabase SCHEMA_VERSION 1 -> 2 with explicit Migration(1, 2), update RoomWardrobeRepository.kt (recordOutfitRating transaction), WardrobeRepository.kt, and BackupRestoreManager.kt (REQUIRED_TABLES + backup/restore tests).
   - Add Room migration & repository tests.
3. Worker `ui-card` (allowed_write_scope: `core/ui/**`):
   - Declutter OutfitCandidateCard.kt per docs/08 Section 2.2 (remove duplicate Garment Legend strip, make Match badge toggle expandable 5-pill breakdown, replace full-width Never Pair button with compact action icon, add always-visible 4-level tap-rating bar that swaps cleanly to Looks Better / Original Better during SwappedLookPin).
   - Update OutfitActionHelper.kt with shared recordOutfitRating helper.
   - Add/update Compose UI unit tests.

Land/merge all Wave 2 branches cleanly into coordinator, resolve any integration issues, run affected tests, then kill Wave 2 workers.

### Wave 3 (Parallel `workspace:"share"` feature wiring)
1. Worker `feed-wiring` (allowed_write_scope: `feature/morningfeed/**`):
   - Declutter MorningFeedScreen.kt per docs/08 Section 2.2 (remove duplicate "Buy Check" top pill & ms latency subtitle, collapse EdgeAiWildcardFilterBar behind a compact sparkle chip, keep 1 carousel counter row + bottom dots only, remove redundant "Show different look" button and #1..#15 jump strip).
   - Update MorningFeedViewModel.kt & MorningFeedUiState (ratedOutfitsByKey, UserTasteModelState wiring, onRateOutfit).
   - Update FakeMorningFeedRepository, MorningFeedViewModelTest, MorningFeedScreenTest.
2. Worker `scanner-wiring` (allowed_write_scope: `feature/scanner/**`):
   - Update StoreScannerViewModel.kt so StoreScannerSimulator receives UserTasteModelState in ScoringContext.
   - Update StoreScanner tests.

Land/merge Wave 3 branches into coordinator and kill Wave 3 workers.

### Wave 4 (Independent Gravitas Verifier — `workspace:"inherit"`, read-only)
Spawn `verifier` to run the full regression suite + lint + debug assemble after the final merge:
- .\gradlew.bat :core:model:test :core:scoring:test testDebugUnitTest lintDebug assembleDebug
- Verify every acceptance criterion from docs/08 with fresh post-edit output. End with VERDICT: PASS or VERDICT: FAIL.

## 3. Output Format (Required)
Report strictly using Gravitas sections:
- ## What Changed
- ## Evidence (exact Gradle pass counts vs baseline, lint, assembleDebug)
- ## Why
- ## Unverified (explicitly note anything requiring a physical Android device, e.g., visual tactile feel)
- VERDICT: PASS / FAIL
```

---

## Prompt 2 — V2 Phase 2: 2D Layered Mannequin & Swipe-to-Change Studio

Paste everything inside the code block into a new Antigravity chat (after Phase 1 is merged & green):

```text
/swarm Use the gravitas skill (C:\Users\pri27\.agents\skills\gravitas\SKILL.md) with profile=deep/team to implement FitFolio V2 Phase 2 strictly according to docs/09-V2-PHASE2-MANNEQUIN-STUDIO.md.

## 1. Gravitas Protocol & Task Contract (Coordinator First)
Before spawning any editing worker:
1. Read C:\Users\pri27\.agents\skills\gravitas\SKILL.md, references/task-contract.md, references/delegation.md, and references/verification.md.
2. Read docs/09-V2-PHASE2-MANNEQUIN-STUDIO.md completely plus current code in :core:model, :core:database, :core:ui, :feature:morningfeed, :feature:wardrobe, and :app.
3. Emit the Gravitas Policy Record (`planning: "deep"`, `context_depth: "dependency"`, `verification_depth: "suite"`, `delegation: "team"`) and run baseline regression tests:
   .\gradlew.bat :core:model:test :core:scoring:test testDebugUnitTest
4. Enforce Task Contract constraints:
   - Strictly 2D layered Compose mannequin (optional Canvas.drawVertices 2D silhouette fit / API 33+ AGSL shading); NO heavy diffusion VTON or live camera PoseLandmarker.
   - Mannequin rendering MUST NOT run bitmap decoding on the main thread (reuse Coil CutoutImage + filesDir/cutouts safety validation).
   - Interactive Studio slot swiping MUST evaluate OutfitScoringEngine.checkVeto + scoreOutfit in < 5 ms per settle, show human-readable veto warnings without hiding manual mixes, and preserve Phase 1 tap-rating + Wore This + Never Pair behavior.
   - Room migration (adding mannequin_offset_x, mannequin_offset_y, mannequin_scale to garments) + BackupRestoreManager integrity MUST pass.

## 2. Swarm Topology & Disjoint Write Scopes
Set swarm title: "FitFolio V2 Phase 2 — Mannequin Studio"

### Wave 1 (Sequential / Shared Foundations — `workspace:"share"`)
1. Worker `model-db-anchors` (allowed_write_scope: `core/model/**`, `core/database/**`):
   - Add MannequinAnchorOffset to Garment.kt.
   - Add mannequin_offset_x, mannequin_offset_y, mannequin_scale columns to GarmentEntity.kt + EntityMappers.kt + FitFolioDatabase schema migration (v2 -> v3) + BackupRestoreManager validation & migration tests.
Land/merge Wave 1 into coordinator and verify `:core:model:test :core:database:testDebugUnitTest` before Wave 2.

### Wave 2 (Parallel `workspace:"share"` workers — strictly disjoint directories)
1. Worker `ui-mannequin` (allowed_write_scope: `core/ui/**`):
   - Create MannequinStage.kt with normalized 2:3 silhouette vector/Canvas form (optional UserColorProfile tint), z-ordered CutoutImage slots (Mannequin -> Footwear -> Bottom -> Top -> Layer), alpha center-of-mass alignment helper, and both static card mode & interactive per-slot pager band mode.
   - Add DisplayStageMode (FLAT_LAY, MANNEQUIN) preference in FitFolioThemePreferences.
   - Update OutfitCandidateCard.kt to render EditorialFlatLayCollage or MannequinStage cleanly based on DisplayStageMode, plus a compact "Studio" action trigger.
2. Worker `wardrobe-fit` (allowed_write_scope: `feature/wardrobe/**`):
   - Add "Adjust Mannequin Fit" modal (2-finger/slider nudge for offsetX, offsetY, scale) on GarmentDetailScreen.kt + GarmentDetailViewModel.kt.
   - Add "Open in Mannequin Studio" shortcut on LockItemBuilderScreen.kt passing the locked garment.
3. Worker `studio-screen` (allowed_write_scope: `feature/morningfeed/**`):
   - Add Flat-Lay <-> Mannequin toggle pill on MorningFeedScreen.kt.
   - Implement MannequinStudioScreen.kt + MannequinStudioViewModel.kt with independent Layer (with "None" at index 0), Top, Bottom, and Footwear HorizontalPagers, per-slot lock toggles, "Randomize Clean", live veto/score banner, Phase 1 4-level tap rating, Wore This, and Never Pair.
   - Add thorough ViewModel & Compose UI tests (slot lock invariance, veto banner rendering, swipe isolation).

Land/merge all Wave 2 branches into coordinator and kill Wave 2 workers.

### Wave 3 (Navigation Wiring — Coordinator or single worker `app-nav` in `app/**`)
- Register MannequinStudioKey in FitFolioNavKeys.kt and wire MannequinStudioRoute into FitFolioNavHost.kt (from MorningFeed and LockItemBuilder).
- Update FitFolioNavKeysTest / navigation tests.

### Wave 4 (Independent Gravitas Verifier — `workspace:"inherit"`, read-only)
Spawn `verifier` to run:
- .\gradlew.bat :core:model:test :core:scoring:test testDebugUnitTest lintDebug assembleDebug
- End with VERDICT: PASS or VERDICT: FAIL.

## 3. Output Format (Required)
- ## What Changed
- ## Evidence
- ## Why
- ## Unverified (explicitly note physical-device visual/gesture alignment verification if tested only via JVM/Robolectric)
- VERDICT: PASS / FAIL
```

---

## Prompt 3 — V2 Phase 3 (Options 1, 2, 5, 6, 7): Onboarding Quiz, Outfit Calendar, Batch Import, Expanded Slots & Scanner Wishlist

Paste everything inside the code block into a new Antigravity chat (after Phase 2 is merged & green):

```text
/swarm Use the gravitas skill (C:\Users\pri27\.agents\skills\gravitas\SKILL.md) with profile=deep/team to implement FitFolio V2 Phase 3 (Options 1, 2, 5, 6, and 7) strictly according to docs/10-V2-PHASE3-GROWTH-FEATURES.md.

## 1. Gravitas Protocol & Task Contract (Coordinator First)
Before spawning any editing worker:
1. Read C:\Users\pri27\.agents\skills\gravitas\SKILL.md, references/task-contract.md, references/delegation.md, and references/verification.md.
2. Read docs/10-V2-PHASE3-GROWTH-FEATURES.md completely, plus affected files in :core:model, :core:scoring, :core:database, :core:weather, :core:ml, :core:ui, :feature:onboarding, :feature:morningfeed, :feature:wardrobe, :feature:scanner, and :app.
3. Emit the Gravitas Policy Record (`planning: "deep"`, `context_depth: "dependency"`, `verification_depth: "suite"`, `delegation: "team"`) and record baseline regression counts:
   .\gradlew.bat :core:model:test :core:scoring:test testDebugUnitTest
4. Enforce Task Contract invariants:
   - Single-model-in-RAM invariant: BatchIngestionWorker MUST process picked URIs sequentially through GarmentIngestionProcessor.pipelineMutex with deterministic Bitmap.recycle() and <= 1024 px downscaling.
   - Strict path containment: filesDir/wishlist/ cutouts MUST enforce CutoutPathValidator-equivalent containment, and BackupRestoreManager MUST enforce Zip-Slip + schema validation for all new tables/directories.
   - OpenMeteoClient weekly forecast MUST reuse the hardened host-allowlist, no-redirect, <= 256 KB bounded GET guard.
   - :core:scoring MUST remain 100% pure Kotlin (`kotlin-stdlib` only) and preserve Stage 1 vetoes + < 30 ms combinatorial performance.
   - Style quiz MUST seed PersonalTasteBandit without polluting `garments` or `WORE` counts; `is_draft` items MUST never leak into MorningFeed or PackingSolver.

## 2. Phased Swarm Execution Plan (Prevents Schema & Shared-Model Conflicts)
Set swarm title: "FitFolio V2 Phase 3 — Growth Features"

### Sub-Wave A: Shared Domain + Database Migration (`model-db-p3`, `workspace:"share"`)
Perform schema & domain updates once cleanly before parallel feature waves:
- Scope: `core/model/**`, `core/database/**`, `core/weather/**`:
  1. `core/model`: Add `ONE_PIECE` & `ACCESSORY` to `GarmentSlot` + `CategoryDefaults`; extend `OutfitCandidate` for one-piece tuples `(onePiece, footwear, layer?, accessory?)` + `accessory`; add `isDraft: Boolean` on `Garment`; add `PlannedOutfit`, `FavoriteOutfit`, `StoreWishlistItem`, `DailyWeatherForecast` models.
  2. `core/database`: Single unified Room migration (v3 -> v4) adding `is_draft` to `garments`, nullable `top_id`/`bottom_id` + `one_piece_id`/`accessory_ids_json` on `outfit_logs`, and creating `planned_outfits`, `favorite_outfits`, `store_wishlist`, and `daily_weather_cache` tables; add DAOs + repository methods (`confirmDraftGarments`, `promoteWishlistItemToCloset` moving `wishlist/` -> `cutouts/` atomically); update `BackupRestoreManager` + `StoragePaths` (`wishlistDir`) + migration/backup tests.
  3. `core/weather`: Extend `OpenMeteoClient` & `WeatherRepository` with 7-day `fetchWeeklyForecast` + local cache.
Land/merge Sub-Wave A into coordinator and verify `:core:model:test :core:database:testDebugUnitTest :core:weather:testDebugUnitTest`.

### Sub-Wave B: Core Engine & ML Slots (Parallel `workspace:"share"` workers)
1. Worker `scoring-slots` (allowed_write_scope: `core/scoring/**`):
   - Update `Stage1VetoChecker`, `Stage2RuleScorer`, `OutfitScoringEngine`, `DiversityReranker`, and `PersonalTasteBandit` for `ONE_PIECE` (including 4-slot `VICTOR` mapping `[onePiece, onePiece, footwear, layer]`), `ACCESSORY` -> `accessoryAccent`, and `isDraft == false` filtering.
   - Add `OnePieceAndAccessoryScoringTest` + regression tests.
2. Worker `ml-slots-batch` (allowed_write_scope: `core/ml/**`):
   - Update `SegformerPostProcessor` (`LABEL_DRESS` -> `ONE_PIECE`, optional `ACCESSORY` labels) and `GarmentIngestionProcessor` batch support preserving `pipelineMutex`.
   - Add unit tests for `SegformerPostProcessor` one-piece/accessory routing.

Land/merge Sub-Wave B into coordinator and kill Sub-Wave B workers.

### Sub-Wave C: Feature Modules (Parallel `workspace:"share"` workers)
1. Worker `feature-onboarding-quiz` (allowed_write_scope: `feature/onboarding/**`):
   - Add `WELCOME` + `STYLE_QUIZ` (10 synthetic archetype cards) to `OnboardingScreen` / `OnboardingViewModel`, seeding `UserTasteModelState` via `PersonalTasteBandit`, plus `FitFolioOnboardingPreferences` (`hasCompletedOnboarding`).
   - Update Onboarding tests.
2. Worker `feature-batch-wardrobe` (allowed_write_scope: `feature/wardrobe/**`):
   - Add `PickMultipleVisualMedia` batch import + `BatchIngestionWorker` (`WorkManager` + Hilt) + draft swipe-review deck on `AddGarmentScreen` / `WardrobeGridScreen` (also handle `ONE_PIECE` / `ACCESSORY` presets cleanly).
   - Add worker & ViewModel tests.
3. Worker `feature-calendar-feed` (allowed_write_scope: `core/ui/**`, `feature/morningfeed/**`):
   - Update `MannequinStage` & `OutfitCandidateCard` for `ONE_PIECE` & `ACCESSORY` anchors + Favorite (`♥`) save action.
   - Implement `CalendarScreen` / `CalendarViewModel` (past `WORE` history, `favorite_outfits`, 7-day Open-Meteo `Auto-Plan Day`), and promote today's planned look as Card #0 on `MorningFeedScreen`.
   - Update UI & ViewModel tests.
4. Worker `feature-scanner-wishlist` (allowed_write_scope: `feature/scanner/**`):
   - Add Wishlist tab in `StoreScannerScreen` / `StoreScannerViewModel` (`filesDir/wishlist/`), dynamic closet re-simulation, 2-item Side-by-Side Comparison card, and 1-tap `"Bought This"` promotion.
   - Update StoreScanner tests.

Land/merge Sub-Wave C into coordinator, resolve any `:core:ui` / feature boundary issues, and kill Sub-Wave C workers.

### Sub-Wave D: App Navigation & Bottom Dock (`app/**`)
- Add `CalendarKey` to `FitFolioNavKeys.kt`; wire first-run `OnboardingKey` gate (skippable), `CalendarRoute`, and clean 4-tab + center `+` dock (moving `BackupRestoreKey` access into `SettingsRoute` if keeping 4 top-level tabs: Feed, Closet, Calendar, Scanner) in `FitFolioNavHost.kt`.
- Run `FitFolioNavKeysTest` and `FitFolioAppPhase3Test`.

### Sub-Wave E: Independent Gravitas Verifier (`workspace:"inherit"`, read-only)
Spawn `verifier` to run the entire verification chain after final integration:
- .\gradlew.bat :core:model:test :core:scoring:test testDebugUnitTest lintDebug assembleDebug
- Verify every Option (1, 2, 5, 6, 7) acceptance criterion with fresh post-edit output. End with VERDICT: PASS or VERDICT: FAIL.

## 3. Output Format (Required)
- ## What Changed
- ## Evidence
- ## Why
- ## Unverified (explicitly note physical camera / WorkManager real-device checks not run on host JVM)
- VERDICT: PASS / FAIL
```

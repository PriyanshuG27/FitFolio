# 12 — 2026 Waves Execution Prompts (`gravitas` Skill + Antigravity `/swarm`)

Ready-to-paste prompts for executing **Phase 0 ("Warm Editorial Spec" Zero-Slop UI/Copy Reset)** and **Waves A–D** in **Antigravity** using **`/swarm`** orchestration and the **`gravitas`** engineering reliability skill (`C:\Users\pri27\.agents\skills\gravitas\SKILL.md`), sourced from `deep_research_improvements_2026.md` (`C:\Users\pri27\.gemini\antigravity\brain\c423c2dc-e9c7-4723-ba76-ecd9768d0084\deep_research_improvements_2026.md`).

> [!TIP]
> **How to use this playbook:**
> 1. Run one phase/wave prompt per fresh Antigravity conversation (keeps coordinator context bounded and prevents Room migration or `:core:ui` token conflicts).
> 2. **Run Phase 0 first:** Wave A and Wave C build interactive components and agent surfaces directly onto Phase 0's flat editorial grammar (bundled `Instrument Serif`, `"tnum"` tabular telemetry, tightened `FitFolioShapes`, zero pills, zero nested cards, zero decorative gradients, zero sparkles/generic icons, grounded bottom bar).
> 3. Each prompt triggers `/swarm`, enforces `gravitas` **`deep`** policy + baseline verification + explicit Task Contract (`allowed_write_scope`, non-goals, invariants), merges every `workspace:"share"` worker back into the coordinator working copy before calling `swarm(kill)`, and closes with a read-only `verifier` (`workspace:"inherit"`) issuing strict `VERDICT: PASS` or `VERDICT: FAIL`.

---

## Prompt 0 — Phase 0: "Warm Editorial Spec" UI Architecture & Anti-AI-Slop Reset

Paste everything inside the code block into a new Antigravity chat:

```text
/swarm Use the gravitas skill (C:\Users\pri27\.agents\skills\gravitas\SKILL.md) with profile=deep/team to execute Phase 0 ("Warm Editorial Spec" Visual Architecture & Anti-AI-Slop UI/Copy Reset) across all FitFolio UI modules strictly according to Part 2 and Part 6 (Phase 0) of C:\Users\pri27\.gemini\antigravity\brain\c423c2dc-e9c7-4723-ba76-ecd9768d0084\deep_research_improvements_2026.md.

## 1. Gravitas Protocol & Task Contract (Coordinator First)
Before spawning any editing worker:
1. Read C:\Users\pri27\.agents\skills\gravitas\SKILL.md, references/task-contract.md, references/delegation.md, and references/verification.md.
2. Read Part 2 (Sections 2.1, 2.2, 2.3) and Phase 0 of C:\Users\pri27\.gemini\antigravity\brain\c423c2dc-e9c7-4723-ba76-ecd9768d0084\deep_research_improvements_2026.md completely, plus target files in :core:ui, :app, :feature:onboarding, :feature:morningfeed, :feature:wardrobe, :feature:scanner, and :feature:packing.
3. Emit the Gravitas Policy Record (`planning: "deep"`, `context_depth: "dependency"`, `verification_depth: "suite"`, `delegation: "team"`, `reason_codes: ["multiple-files", "shared-module", "design-system-reset"]`) and record exact baseline unit test + lint counts on Windows:
   .\gradlew.bat :core:model:test :core:scoring:test :core:ui:testDebugUnitTest :app:testDebugUnitTest :feature:onboarding:testDebugUnitTest :feature:morningfeed:testDebugUnitTest :feature:wardrobe:testDebugUnitTest :feature:scanner:testDebugUnitTest :feature:packing:testDebugUnitTest lintDebug --console=plain
4. Establish an explicit Task Contract with these non-negotiable constraints:
   - NO purple/violet/indigo hues or decorative gradient dividers/halos (`Brush.*Gradient` restricted solely to natural cutout mask fades).
   - ZERO pill badges (`CircleShape` status chips, `AtelierPillChip`, `AssistChip`, `FilterChip`, `ScoreMetricPill`, `TraitPill`, `"$0"`/`"Offline"`/`"Zero Uploads"`/`"Untried Match"`/`"Planned for Today"`/`"Open in Studio"` capsules); replace with ` · `-separated tabular text ledgers, `2.dp` hairline-underlined tabs, and crisp `RoundedCornerShape(4.dp)` architectural actions (`ColorSwatchPicker` uses crisp `4.dp` ink swatches).
   - NO fake macOS window chrome, 3-dot controls, capsule pager dot strips (`AtelierElasticPagerIndicator` -> `01 / 06` tabular counter or `2.dp` hairline bar), or corner bracket `drawLine` ticks (`AtelierEmptyState` ticks, `editorialCornerTicks`).
   - DELETE `core/ui/src/main/res/drawable/ic_fitfolio_sparkles.xml` and remove ALL `androidx.compose.material.icons.Icons.*` stock rounded glyphs (`148` audit hits); prefer plain text actions or author a unified `1.25.dp`-stroke architectural drawable set in `core/ui/src/main/res/drawable/`.
   - FLATTEN all `AtelierStudioCard` container stacking (`71` audit hits) into full-bleed `#F7F3EE` / `#EFEAE2` (or dark `#171412` / `#221E1A`) sections separated by `1.dp` `outlineVariant` `HorizontalDivider`s with `0.dp` card shadow globally; remove `.perspectiveTiltCard` hover wobble and ALL idle `rememberInfiniteTransition` bobbing/breathing loops (`captureOrbAura`, `atelierEmptyStateEmblem` vertical float, `mannequinSpotlight` scale breathe). Keep infinite animation strictly on active user-triggered waits (`AtelierPulseIndicator`, `AtelierShimmerSurface`, `AtelierScanVeil`, `scannerAnalyzingSteps`).
   - REMOVE background grids, dashed CAD proportion guides (`drawAtelierProportionGuides`), and wireframe silhouette seam lines (`StoreScannerScreen` center `drawLine`).
   - ACTIVATE bundled `Instrument Serif` (`res/font/instrument_serif_regular.ttf` + `italic`) in `FitFolioTypography.kt` (replacing Art-Deco `poiret_one_regular.ttf`), enforce `fontFeatureSettings = "tnum"` on numeric telemetry, and tighten `FitFolioShapes` (`extraSmall = 2.dp`, `small = 4.dp`, `medium = 4.dp`, `large = 6.dp`, `extraLarge = 0.dp`).
   - PURGE AI/pricing hype copy & consent brag blocks under CTAs (`"FITFOLIO ATELIER"`, `"Private Wardrobe AI"`, `"$0"`, `"Free forever"`, `"OFFLINE PRIVACY PLEDGE"`, `"Zero Uploads"`, `"Get Started"` -> calm monograph layout + plain `"Continue"`; `"YOUR PRIVATE ATELIER"` -> `"TODAY"`, `"CURATED LOOK"` -> `"LOOK 01"`, `"CURATED ALTERNATIVES"` -> `"Swap options"`, `"PRIVATE ARCHIVE"` -> `"WARDROBE"`, `"ZERO-CLOUD VAULT"` -> `"LOCAL BACKUP"`, `"STUDIO & ON-DEVICE AI"` -> `"PREFERENCES"`, `LookArchetypeNamer` factual names, remove `"EXIF metadata stripped"` boast) and synchronize affected UI tests (`FitFolioNavChromeTest`, `OnboardingStyleQuizTest`, `MorningFeedScreenTest`, `OutfitCandidateCardTest`, `AtelierMotionComponentsTest`).
   - Non-goal: Do NOT change `:core:model`, `:core:scoring`, `:core:database` schema, or `:core:ml` model pipelines in Phase 0.

## 2. Swarm Topology & Disjoint Write Scopes
Set swarm title: "FitFolio Phase 0 — Warm Editorial Reset"

### Sub-Wave A: Shared Typography, Shapes, Drawables & Primitive Components (`ui-core-reset`, `workspace:"share"`)
- Scope: ONLY `core/ui/**`
- Delete `ic_fitfolio_sparkles.xml`; add unified `1.25.dp`-stroke vector drawables where functional glyphs remain needed.
- Wire `Instrument Serif` + `"tnum"` in `FitFolioTypography.kt` and tighten `FitFolioShapes` (`2–6.dp`, `0.dp` extraLarge) in `FitFolioTheme.kt`.
- Refactor `AtelierChrome.kt`, `CameraPermissionDeniedCard.kt`, `ColorSwatchPicker.kt`, `CutoutImage.kt`, `StockCountStepper.kt`, `WeatherControlBar.kt`, `MannequinStage.kt`, `OutfitCandidateCard.kt`, and `FitFolioMotion.kt` (remove pills, `AtelierStudioCard` nesting/shadows, decorative gradients, proportion guides, spotlight breathing, empty-state bobbing, `.perspectiveTiltCard`, and hype strings). Update `:core:ui` unit tests (`OutfitCandidateCardTest.kt`, `AtelierMotionComponentsTest.kt`, `MannequinStageTest.kt`).
- Land/merge Sub-Wave A into coordinator and verify `.\gradlew.bat :core:ui:testDebugUnitTest :core:ui:lintDebug --console=plain` BEFORE spawning Sub-Wave B.

### Sub-Wave B: Parallel Feature Screen Migrations (`workspace:"share"` — strictly disjoint directories)
1. Worker `reset-onboarding` (allowed_write_scope: `feature/onboarding/**`):
   - Convert `OnboardingScreen.kt` welcome step to the calm Monograph Spread (`20%+` top whitespace, left-aligned `Instrument Serif` headline, `01 / 03` counter, hairline workflow rows, plain `"Continue"` / `"Skip"` footer; strip `"$0"`, `"OFFLINE PRIVACY PLEDGE"`, `"Zero Uploads"`, `"Get Started"`, `TraitPill`, `editorialCornerTicks`, `perspectiveTiltCard`, `AtelierStudioCard` stack, and stock `Icons.Rounded.*`).
   - Update `OnboardingStyleQuizTest.kt`, `OnboardingAiSetupTest.kt`, `OnboardingScreenTest.kt`.
2. Worker `reset-feed-studio` (allowed_write_scope: `feature/morningfeed/**`):
   - Convert `MorningFeedScreen.kt`, `MannequinStudioScreen.kt`, and `CalendarScreen.kt` to flat hairline-divided editorial look spreads, clean fitting stage, and 7-column tabular calendar index (purge `"YOUR PRIVATE ATELIER"`, `"CURATED LOOK"`, `"curated wardrobe"`, sparkles, pills, cards, `Icons.Rounded.*`).
   - Update `MorningFeedScreenTest.kt`, `CalendarScreenTest.kt`, `MannequinStudioScreenTest.kt`.
3. Worker `reset-wardrobe-packing` (allowed_write_scope: `feature/wardrobe/**`, `feature/packing/**`):
   - Convert `WardrobeGridScreen.kt`, `AddGarmentScreen.kt`, `GarmentDetailScreen.kt`, `LockItemBuilderScreen.kt`, `BackupRestoreScreen.kt`, `SettingsScreen.kt`, and `PackingScreen.kt` to borderless `#EFEAE2` 2-column image tiles with caption below cutouts, Swiss care/wear spec tables, flat hairline dividers, `0.dp` shadow, and plain headings (`WARDROBE`, `LOCAL BACKUP`, `PREFERENCES`).
   - Update `Wardrobe1DScreensTest.kt`, `PackingScreenTest.kt`, and related tests.
4. Worker `reset-scanner` (allowed_write_scope: `feature/scanner/**`):
   - Refactor `StoreScannerScreen.kt` & `StoreScannerWishlistSection.kt` to editorial verdict typography (`BUY`, `SLEEP ON IT`, `SKIP`), asymmetric side-by-side comparison over hairline rules, remove center wireframe `drawLine` seam (`1073`), `.perspectiveTiltCard`, pill chips, gradient fills, `AtelierStudioCard` nesting, and `Icons.Rounded.*`. Update `StoreScannerScreenTest.kt`.

Land/merge all Sub-Wave B branches cleanly into coordinator, resolve any conflicts, verify feature unit tests, then kill Sub-Wave B workers.

### Sub-Wave C: Grounded Bottom Bar (`app-nav-bar`, `workspace:"share"` or Coordinator)
- Scope: ONLY `app/**` (plus `widget/**` if removing `"Match"`/`Atelier` copy drift, check first).
- Ground `AtelierFloatingBottomDock` inside `FitFolioNavHost.kt` into a full-bleed edge-to-edge bottom navigation bar (`0.dp` shadow, `0.dp` corner radius, `1.dp` top `outlineVariant` divider, crisp tracked labels, sliding `2.dp` underline in `dock_active_capsule` bounds, flush rectangular camera action without `captureOrbAura` pulsing rings).
- Update `FitFolioNavChromeTest.kt` (remove `dock_capture_orb_aura` assertion, assert grounded bar & tab selection indicator).

### Sub-Wave D: Independent Gravitas Verifier (`verifier`, `workspace:"inherit"`, read-only)
Spawn `verifier` to run post-merge grep invariants + full regression suite:
- Verify zero remaining `ic_fitfolio_sparkles`, zero `Icons.(Rounded|AutoMirrored|Filled|Outlined)` in `core/ui` + `app` + `feature/**`, zero `AtelierPillChip`/`AssistChip`/`FilterChip`/`ScoreMetricPill`/`TraitPill`/`perspectiveTiltCard`/`captureOrbAura`/`drawAtelierProportionGuides`, and zero `"$0"`, `"Free forever"`, `"OFFLINE PRIVACY PLEDGE"`, `"FITFOLIO ATELIER"`, `"YOUR PRIVATE ATELIER"`, `"CURATED LOOK"`, `"CURATED ALTERNATIVES"`, `"ZERO-CLOUD VAULT"`, `"Quiet Luxury"`.
- Run: `.\gradlew.bat :core:model:test :core:scoring:test testDebugUnitTest lintDebug assembleDebug --console=plain`
- End strictly with `VERDICT: PASS` or `VERDICT: FAIL -- [reason]`.

## 3. Output Format (Required)
- ## What Changed
- ## Evidence (before vs after grep counts, full Gradle test counts, `0` lint errors, `assembleDebug`)
- ## Why
- ## Unverified (e.g., physical Pixel 10a display typography & dark-mode visual check pending hardware deploy)
- VERDICT: PASS / FAIL
```

---

## Prompt 1 — Wave A: Material 3 Expressive (`1.5.0`), Purposeful AGSL Optical Shaders, Contact Shadows, Gyroscope, Live Updates & Adaptive Nav3

Paste everything inside the code block into a new Antigravity chat **after Phase 0 is merged & green**:

```text
/swarm Use the gravitas skill (C:\Users\pri27\.agents\skills\gravitas\SKILL.md) with profile=deep/team to implement Wave A strictly according to Part 3 (and strictly conforming to Part 2 "Warm Editorial Spec" Zero-Slop Charter) of C:\Users\pri27\.gemini\antigravity\brain\c423c2dc-e9c7-4723-ba76-ecd9768d0084\deep_research_improvements_2026.md.

## 1. Gravitas Protocol & Task Contract (Coordinator First)
Before spawning any editing worker:
1. Read C:\Users\pri27\.agents\skills\gravitas\SKILL.md, references/task-contract.md, references/delegation.md, and references/verification.md.
2. Read Part 2 (Zero-Slop design rules) and Part 3 (Wave A) of C:\Users\pri27\.gemini\antigravity\brain\c423c2dc-e9c7-4723-ba76-ecd9768d0084\deep_research_improvements_2026.md, plus current files in gradle/libs.versions.toml, core/ui/**, core/ml/models/**, feature/**, widget/**, and app/**.
3. Emit the Gravitas Policy Record (`planning: "deep"`, `context_depth: "dependency"`, `verification_depth: "suite"`, `delegation: "team"`, `reason_codes: ["multiple-modules", "shared-ui-api", "manifest-capabilities"]`) and record baseline unit tests + lint:
   .\gradlew.bat :core:model:test :core:scoring:test testDebugUnitTest lintDebug --console=plain
4. Establish an explicit Task Contract with these non-negotiable constraints:
   - STRICT ANTI-SLOP COMPLIANCE: Bottom bar remains edge-to-edge grounded (`0.dp` shadow, `0.dp` corner radius, `1.dp` top divider); occasion selectors use underlined tabs (NOT expanding pill bubbles); studio utility strip is flush-docked at `0.dp` elevation (NOT floating capsule toolbar); ZERO idle `uBreathe` loops or animated backdrop FBM blobs behind cards; ZERO `.perspectiveTiltCard` hover tilt.
   - Resolve ALL 8 Material 3 `1.5.0` deprecations (`rememberBottomSheetState` x5 across `ColorSwatchPicker`, `OutfitCandidateCard`, `WeatherControlBar`, `GarmentDetailScreen`, `WardrobeGridScreen`; `Slider(state = sliderState)` x3 across `WeatherControlBar`, `PackingScreen`, `GarmentDetailScreen`).
   - Wire `dev.chrisbanes.haze:haze:2.1.0` + `haze-glass:2.1.0` cleanly with pre-API-33 solid scrim fallback preserving `minSdk = 24`; `ProgressiveBlurElement`/`BlurRadiusSpec` scroll edge blur verified safely against Compose `2026.11.01`.
   - Alpha-conforming `#1B1815` silhouette contact shadows (`RenderEffect`/blur API 31+ with clean alpha-offset fallback on API 24–30) behind ALL garment slots (`TOP`, `BOTTOM`, `ONE_PIECE`, `LAYER`, `FOOTWEAR`, `ACCESSORY`) instead of `drawOval` blobs.
   - Gyroscope (`Sensor.TYPE_ROTATION_VECTOR`, EMA `alpha = 0.12f`, `[-4 deg, +4 deg]`) registered ONLY when lifecycle `>= STARTED` and disabled when `rememberPrefersReducedMotion()` is true.
   - Haptics (`SEGMENT_TICK`, `CONFIRM`, `REJECT`) gated safely by Android API level (`>= 30` / `>= 34`) with clean fallback on older APIs.
   - Live Updates (`POST_PROMOTED_NOTIFICATIONS` + `Notification.ProgressStyle` API 36+) in `BatchIngestionWorker` and `ModelDownloadWorker` MUST fall back cleanly to standard notifications below API 36.
   - Responsive `FitFolioWidget` (`SizeMode.Responsive`) MUST load today's pinned `PlannedOutfit` via `repository.getPlannedOutfit(todayIso)` before falling back to morning picks.

## 2. Swarm Topology & Disjoint Write Scopes
Set swarm title: "FitFolio Wave A — Expressive Core, AGSL & Adaptive"

### Wave 1: Version Catalog & Core UI Mechanics (`ui-wave-a`, `workspace:"share"`)
- Scope: ONLY `gradle/libs.versions.toml` and `core/ui/**`
- Add `dev.chrisbanes.haze:haze:2.1.0`, `dev.chrisbanes.haze:haze-glass:2.1.0`, and `androidx.compose.material3.adaptive:adaptive-navigation3:1.3.0`.
- Fix 3 `rememberBottomSheetState` + 1 `Slider(state = ...)` deprecation in `core/ui`; upgrade `Wore This` CTA in `OutfitCandidateCard` to architectural `4.dp` `SplitButtonLayout`; upgrade active processing spinners to `LoadingIndicator` (`LoadingIndicatorDefaults.IndeterminateIndicatorPolygons`).
- Replace `drawOval` cutout shadows in `MannequinStage.kt` with alpha-conforming `CutoutImage` shadow passes across all slots; connect `MANNEQUIN_SHEEN_AGSL` to gyroscope `uTiltOffset` + 2% monochrome paper stock grain (NO idle `uBreathe`); add `AnchoredDraggable` card deck physics (zero `.perspectiveTiltCard`); add lifecycle-aware low-pass rotation sensor + differentiated haptic helpers; add variable `FontWeight` headline scroll interpolation + `BlurRadiusSpec` helper.
- Land/merge Wave 1 into coordinator and verify `.\gradlew.bat :core:ui:testDebugUnitTest :core:ui:lintDebug --console=plain`.

### Wave 2: Parallel Feature, Worker & Widget Upgrades (`workspace:"share"` — disjoint scopes)
1. Worker `wave-a-ml-notif` (allowed_write_scope: `core/ml/**`):
   - Upgrade `ModelDownloadWorker.kt` to emit foreground Live Update progress notifications (`Notification.ProgressStyle` API 36+ / `NotificationCompat` pre-36 fallback) without breaking WorkManager tests.
2. Worker `wave-a-features` (allowed_write_scope: `feature/wardrobe/**`, `feature/morningfeed/**`, `feature/packing/**`):
   - Complete remaining 2 `rememberBottomSheetState` + 2 `Slider(state = ...)` migrations (`GarmentDetailScreen`, `WardrobeGridScreen`, `PackingScreen`).
   - Replace `MorningFeedScreen` active progress spinner with `LoadingIndicator`, upgrade `MannequinStudioScreen` utility strip cleanly (`0.dp` flush bar + `SEGMENT_TICK`/`CONFIRM`/`REJECT` haptics), upgrade `BatchIngestionWorker.kt` with `setRequestPromotedOngoing(true)` (API 36+), and add `WardrobeGridScreen` multi-select flush bottom action bar (Clean / Laundry / Pack / Delete).
3. Worker `wave-a-widget` (allowed_write_scope: `widget/**`):
   - Upgrade `FitFolioWidget.kt`, `WidgetState.kt`, `WidgetActions.kt`, `WidgetRefreshHelper.kt`, `MorningWidgetRefreshWorker.kt` to `SizeMode.Responsive`, add Prev / Next look navigation + persistent on-widget Occasion Lane cycler, and prioritize today's `PlannedOutfit` via `repository.getPlannedOutfit(todayIso)`. Add widget unit tests.

Land/merge all Wave 2 workers into coordinator and kill Wave 2 workers.

### Wave 3: Adaptive Navigation3, Haze Bar & Manifest (`app-wave-a`, `workspace:"share"` or Coordinator)
- Scope: ONLY `app/**`
- Declare `POST_PROMOTED_NOTIFICATIONS` in `app/src/main/AndroidManifest.xml`.
- Wire `haze:2.1.0` + `haze-glass:2.1.0` translucent grounded `0.dp` bottom bar (`Modifier.hazeSource` + `Modifier.hazeGlass` with `1.dp` top divider), `combinedClickable` long-press on the flush capture action (`CONFIRM` haptic opening inline docked command strip — no floating orb), and `rememberListDetailSceneStrategy()` / `rememberSupportingPaneSceneStrategy()` (`adaptive-navigation3:1.3.0`) on `NavDisplay` in `FitFolioNavHost.kt`.
- Update `FitFolioNavChromeTest.kt` + adaptive foldable tests.

### Wave 4: Independent Gravitas Verifier (`verifier`, `workspace:"inherit"`, read-only)
Spawn `verifier` to execute post-merge verification:
- .\gradlew.bat :core:model:test :core:scoring:test testDebugUnitTest lintDebug assembleDebug --console=plain
- Confirm zero Material 3 deprecation warnings remain in touched files, zero regression in unit test counts, `0` lint errors, and clean `assembleDebug`. End strictly with `VERDICT: PASS` or `VERDICT: FAIL -- [reason]`.

## 3. Output Format (Required)
- ## What Changed
- ## Evidence (Gradle test counts before/after, lint warnings/errors before/after, `assembleDebug`)
- ## Why
- ## Unverified (list hardware-only behaviors: 120 Hz Pixel 10a Haze + `BlurRadiusSpec` GPU frame timing, real sensor parallax feel, Android 16 promoted Live Update pill rendering, foldable two-pane layout)
- VERDICT: PASS / FAIL
```

---

## Prompt 2 — Wave B: Cutout Alpha/Spill Quality, D65 Relighting, 6-Slot `OutfitTransformerLite`, Care-Tag OCR, Mirror Check & On-Device Audio/VLM Infrastructure

Paste everything inside the code block into a new Antigravity chat **after Wave A is merged & green**:

```text
/swarm Use the gravitas skill (C:\Users\pri27\.agents\skills\gravitas\SKILL.md) with profile=deep/team to implement Wave B strictly according to Part 4 (Sections 4.1–4.7; excluding Section 4.8 Wave D APK strip/Mobile-VTON) of C:\Users\pri27\.gemini\antigravity\brain\c423c2dc-e9c7-4723-ba76-ecd9768d0084\deep_research_improvements_2026.md.

## 1. Gravitas Protocol & Task Contract (Coordinator First)
Before spawning any editing worker:
1. Read C:\Users\pri27\.agents\skills\gravitas\SKILL.md, references/task-contract.md, references/delegation.md, and references/verification.md.
2. Read Part 4 (Sections 1–7) of C:\Users\pri27\.gemini\antigravity\brain\c423c2dc-e9c7-4723-ba76-ecd9768d0084\deep_research_improvements_2026.md completely, plus target files in gradle/libs.versions.toml, core/model/**, core/scoring/**, core/ml/**, scripts/**, feature/wardrobe/**, and feature/scanner/**.
3. Emit the Gravitas Policy Record (`planning: "deep"`, `context_depth: "dependency"`, `verification_depth: "suite"`, `delegation: "team"`, `reason_codes: ["ml-pipeline", "model-io", "scoring-invariant", "hardware-fallbacks"]`) and record baseline suite:
   .\gradlew.bat :core:model:test :core:scoring:test testDebugUnitTest lintDebug --console=plain
4. Establish an explicit Task Contract with these non-negotiable constraints:
   - LICENSE COMPLIANCE: Keep MIT `lumen_cutout_1024_int8.tflite` — NEVER bundle or reference `CC BY-NC` `RMBG-2.0` or `CC BY-NC-SA` `Mobile-VTON` in commercial app paths.
   - :core:scoring MUST stay 100% pure Kotlin (`kotlin-stdlib` only, zero `android.*` imports) and keep 15,000-combo scoring < 30 ms.
   - `Lumen Cutout` soft-alpha (`0..20 -> 0`, `20..56 -> smoothstep`, `56..255 -> linear`) + boundary spill decontamination (`20 <= alpha <= 235`) + auto-activation when `lumen_cutout_1024_int8.tflite` exists on disk MUST NOT allocate redundant full-size copies unnecessarily or leak bitmaps; NPU backend selection (`NPU -> GPU -> CPU`) falls back gracefully cleanly if `litert-npu-runtime-google-tensor` / NPU delegate is unavailable on host/device.
   - `<15 ms` D65 Studio Pass (`p = 6` Shades-of-Gray foreground `alpha > 200` -> bounded Bradford `[0.82, 1.18]` gains -> `p5..p95` `L*` shadow lift) MUST execute inside `GarmentIngestionProcessor` feeding BOTH saved WebP cutouts AND `FashionSigLipPreprocessor`.
   - `OutfitTransformerLite` supports 6 tokens `[CLS_OUTFIT, TOP_OR_ONEPIECE, BOTTOM, FOOTWEAR, LAYER, ACCESSORY]` + `slot_mask[1, 6]` + `is_one_piece` flag, with clean backward compatibility if legacy `victor_mtl_head.tflite` is loaded.
   - Fixing `MAX_MODEL_DOWNLOAD_BYTES = 512 MiB` MUST preserve strict HTTPS + allowlist + SHA-256 verification and add HTTP `Range` resume + `.callTimeout(10, MINUTES)` + `ComponentCallbacks2` (`onTrimMemory`) + `LiteRtLmGenAiClient.closeEngine()` before acquiring `pipelineMutex`.
   - Offline Care-Tag OCR (`com.google.mlkit:text-recognition:16.0.1`) and Live Mirror Check (`PoseLandmarker` 800 ms stillness -> `SegFormer B3` -> `Marqo` cosine `>= 0.84` matching) run 100% on-device with zero network uploads.
   - Non-goal: Do NOT strip bundled `assets/models/` or ship `Mobile-VTON` in Wave B (explicitly deferred to Wave D after external `.onnx` SHA-256 hosting is verified).

## 2. Swarm Topology & Disjoint Write Scopes
Set swarm title: "FitFolio Wave B — Vision, Cutout, Transformer, OCR & Audio"

### Wave 1: Model & Pure-Kotlin 6-Slot Scoring Contracts (`model-scoring-wave-b`, `workspace:"share"`)
- Scope: ONLY `gradle/libs.versions.toml`, `core/model/**`, `core/scoring/**`
- Add `com.google.mlkit:text-recognition:16.0.1` + optional audio/NPU catalog dependencies cleanly.
- Add parsed care/hang-tag attribute models (`CareTagInfo`: fiber percentages, inferred `rainSensitive`, brand, optional retail price) + Live Mirror Check result + `OutfitTransformerInput` (6-token + `slotMask` + `isOnePiece`).
- Update `OutfitScoringEngine.kt` to pass `ACCESSORY` embeddings + `isOnePiece` flags cleanly into compatibility scoring instead of duplicating `ONE_PIECE` or ignoring `ACCESSORY`. Keep < 30 ms 15k benchmark tests passing.
- Land/merge Wave 1 into coordinator and verify `:core:model:test :core:scoring:test`.

### Wave 2: Parallel ML Pipeline, Training Script & Feature Surfaces (`workspace:"share"` — strictly disjoint)
1. Worker `ml-cutout-lighting-vlm` (allowed_write_scope: `core/ml/**`, `scripts/**`):
   - Upgrade `LumenCutoutPostProcessor.kt` (soft smoothstep alpha ramp + edge spill decontamination), `LiteRtLumenCutoutBackend.kt` (`NPU -> GPU -> CPU` delegation fallback), and `ModelManager.kt` (enable Lumen automatically when present cleanly on disk).
   - Implement `<15 ms` Shades-of-Gray + Bradford D65 + percentile `L*` studio pass in `GarmentIngestionProcessor.kt` / `CielabColorExtractor.kt` + benchmark/determinism tests.
   - Replace `scripts/build_victor_head.py` 4-slot MLP with 2-layer Pre-LN `OutfitTransformerLite` training script targeting `datasets/encoded_cache/` (`polyvore_shard_*.npz`) and upgrade `LiteRtVictorCompatibilityScorer.kt` for 6-slot `[CLS, ...]` + `slot_mask` + `is_one_piece` (preserving legacy fallback).
   - Remove global `512 MiB` limit in `ModelCatalog.kt` / `ModelFileDownloader.kt` (per-`ModelSpec` ceilings, HTTP `Range` resume, 10-min timeout, SHA-256 check), add `ComponentCallbacks2` (`onTrimMemory`) + `closeEngine()` prior to `pipelineMutex`, add `FunctionGemma-270M` & `Gemma 4 E2B` (`audioBackend` / `Backend.GOOGLE_TENSOR()`) catalog specs, Care-Tag OCR regex extractor (`CareTagParser`), and `genai-speech-recognition` / `Moonshine Tiny` speech capture adapter interface + unit tests.
2. Worker `feature-ocr-mirror` (allowed_write_scope: `feature/wardrobe/**`, `feature/scanner/**`, `core/ui/**`):
   - Wire inner neck/care-tag OCR snap/parse into `AddGarmentScreen` / `AddGarmentViewModel` (`60% Linen` -> fabric, `100% Suede` -> `rainSensitive = true`) and hang-tag brand/price OCR into `StoreScannerScreen` / `StoreScannerViewModel`.
   - Implement Live Mirror Outfit Check flow (`PoseLandmarker` framing + 800 ms stillness -> `SegFormer B3` split -> closet cosine match `>= 0.84` -> top score & single swap recommendation) and reusable speech-input binding respecting Phase 0 zero-slop hairline styling.
   - Update feature ViewModel + UI unit tests.

Land/merge all Wave 2 branches cleanly into coordinator, resolve any conflicts, and kill Wave 2 workers.

### Wave 3: Independent Gravitas Verifier (`verifier`, `workspace:"inherit"`, read-only)
Spawn `verifier` to run post-merge verification:
- .\gradlew.bat :core:model:test :core:scoring:test testDebugUnitTest lintDebug assembleDebug --console=plain
- Inspect Python `build_victor_head.py` syntax/dry-run check if local Python + `datasets/encoded_cache/` allows (report explicitly if runtime training took place or stayed static script only).
- End strictly with `VERDICT: PASS` or `VERDICT: FAIL -- [reason]`.

## 3. Output Format (Required)
- ## What Changed
- ## Evidence (Gradle unit test totals before/after, lint, `assembleDebug`, script check if run)
- ## Why
- ## Unverified (list real-hardware NPU speed, real-light D65 studio output quality, on-device AICore speech / `FunctionGemma-270M` RSS benchmarks)
- VERDICT: PASS / FAIL
```

---

## Prompt 3 — Wave C (`AgentX` / `AtelierAgent`): Bounded `ClosetToolSet`, Room `v6`, Jetpack `AppFunctions`, & 6 High-Utility Agent Workflows

Paste everything inside the code block into a new Antigravity chat **after Wave B is merged & green**:

```text
/swarm Use the gravitas skill (C:\Users\pri27\.agents\skills\gravitas\SKILL.md) with profile=deep/team to implement Wave C (`AgentX` / `AtelierAgent`) strictly according to Part 5 (and zero-slop rules in Part 2) of C:\Users\pri27\.gemini\antigravity\brain\c423c2dc-e9c7-4723-ba76-ecd9768d0084\deep_research_improvements_2026.md.

## 1. Gravitas Protocol & Task Contract (Coordinator First)
Before spawning any editing worker:
1. Read C:\Users\pri27\.agents\skills\gravitas\SKILL.md, references/task-contract.md, references/delegation.md, and references/verification.md.
2. Read Part 5 and Part 2 (Rule 7 copy & hairline UI rules) of C:\Users\pri27\.gemini\antigravity\brain\c423c2dc-e9c7-4723-ba76-ecd9768d0084\deep_research_improvements_2026.md, plus `DefaultEdgeAiAdvisor.kt`, `LiteRtLmGenAiClient.kt`, `FitFolioDatabase.kt` (currently `SCHEMA_VERSION = 5`), `BackupRestoreManager.kt`, `StoreScannerSimulator.kt`, `SetCoverPackingSolver.kt`, and `app/src/main/AndroidManifest.xml`.
3. Emit the Gravitas Policy Record (`planning: "deep"`, `context_depth: "dependency"`, `verification_depth: "suite"`, `delegation: "team"`, `reason_codes: ["db-migration-5-6", "agent-toolset", "manifest-appfunctions", "multiple-modules"]`) and record baseline unit tests + lint:
   .\gradlew.bat :core:model:test :core:scoring:test :core:database:testDebugUnitTest testDebugUnitTest lintDebug --console=plain
4. Establish an explicit Task Contract with these non-negotiable constraints:
   - NO CHAT BLOAT & ZERO SILENT DB WRITES: No conversational chat drawer; `AtelierAgent` triggers inline via Long-Press Capture bar, Studio Fix, Store Critic, Batch/Share Import, Morning/Weekly WorkManager, or Jetpack `AppFunctions`. Every suggested closet mutation (`[Mark Clean]`, `[Apply in Studio]`) renders **flush hairline diff rows** and requires explicit user confirmation.
   - `litertlm:0.20.0` SDK INVARIANT: Keep `Engine(EngineConfig(...))` long-lived WITHOUT a `tools` param; register **`tools = listOf(tool(closetToolSet))`** + **`automaticToolCalling = true`** on **`ConversationConfig`** (`ToolSet`, `@Tool`, `@ToolParam`) with strict `maxTurns = 4`. All tool proposals MUST pass deterministic verification (`Stage1VetoChecker`, CIELAB harmony, `OutfitScoringEngine`, `SetCoverPackingSolver`) before surfacing.
   - ZERO-LLM DETERMINISTIC CORE: Use case #2 (Weekly Laundry Unblocker), #4 (6:45 AM Overnight Weather-Shift Sentinel), and deterministic portions of #5 (Near-duplicate `> 0.85` twin matching + `> 60%` single-point dependency check) MUST work 100% locally even with zero VLM/AICore downloaded.
   - ROOM SCHEMA MIGRATION v5 -> v6: Bump `FitFolioDatabase.SCHEMA_VERSION` `5 -> 6` with explicit `MIGRATION_5_6` (`taste_rules`, `agent_briefings`) AND update `REQUIRED_TABLES` in `BackupRestoreManager.kt` so legacy v1–v5 ZIP backups continue migrating cleanly without failing validation.
   - SECURITY CONTAINMENT: Share-sheet `ACTION_SEND` / `ACTION_SEND_MULTIPLE` (`image/*`) URIs MUST stream through `ContentResolver` MIME/size bounds and `pipelineMutex` deduplication (`FashionSigLIP` cross-photo clustering) without path traversal or OOM; `FitFolioAppFunctionService` (`androidx.appfunctions:appfunctions:1.0.0`) declares `BIND_APP_FUNCTION_SERVICE` safely.
   - Preserve Part 2 copy discipline (no sparkles, no `"curated"`, no `"magic"`, no pricing brag copy in briefings or verdict copy).

## 2. Swarm Topology & Disjoint Write Scopes
Set swarm title: "FitFolio Wave C — AtelierAgent & 6 Workflows"

### Wave 1: Domain Models & Room `v5 -> v6` Ledger (`model-db-wave-c`, `workspace:"share"`)
- Scope: ONLY `core/model/**`, `core/database/**`, `core/scoring/**`
- Add agent models (`TasteRule`, `AgentBriefing`, `ClosetToolProposal`, `CrossPhotoCluster`, `FittingRoomVerdict` with `BUY`/`SLEEP_ON_IT`/`SKIP` + near-duplicate + dependency telemetry, `CapsuleAuditReport`) and counterfactual helper hooks in `core/scoring` (`simulateUnblockLaundry`, single-point dependency / rain failure detectors).
- Bump `FitFolioDatabase` `SCHEMA_VERSION = 6`, add `TasteRuleEntity`/`AgentBriefingEntity` + DAOs + `MIGRATION_5_6` + `WardrobeRepository` methods + `BackupRestoreManager` updates + Room migration (v5->v6) & v1-v5 ZIP restore tests.
- Land/merge Wave 1 into coordinator and verify `.\gradlew.bat :core:model:test :core:scoring:test :core:database:testDebugUnitTest --console=plain` BEFORE spawning Wave 2.

### Wave 2: Parallel Agent Runtime & Feature Workflows (`workspace:"share"` — disjoint scopes)
1. Worker `agent-ml-runtime` (allowed_write_scope: `gradle/libs.versions.toml`, `core/ml/**`):
   - Add `androidx.appfunctions:appfunctions:1.0.0` (+ KSP compiler, or verified `koog-agents:1.4.0` / lightweight typed `Strategy -> Node -> Tool` orchestrator cleanly inside `:core:ml`).
   - Implement `ClosetToolSet` (`@Tool`, `@ToolParam`), `AtelierAgent` bounded orchestrator (`maxTurns = 4`, `ConversationConfig` with `tools = listOf(tool(closetToolSet))` + `automaticToolCalling = true`, deterministic judge validation, pure-Kotlin fallback when offline), and cross-photo `FashionSigLIP` batch deduplicator.
   - Add comprehensive unit tests (tool-loop `maxTurns` bound, veto rejection of unsafe LLM slot proposals, deduplication accuracy).
2. Worker `agent-feed-studio` (allowed_write_scope: `feature/morningfeed/**`):
   - Wire One-Shot "Messy Day" / constraint repair diff rows (`[Apply in Studio]`) in `MannequinStudioScreen` + `MorningFeedScreen`; add 6:45 AM Overnight Weather-Shift Sentinel WorkManager (silent unless fresh cache triggers Stage 1 veto on today's `PlannedOutfit`, preloading dry swap) and `Unblock My Closet` `[Mark Clean]` briefing strip + WorkManager + tests.
3. Worker `agent-scanner-packing-wardrobe` (allowed_write_scope: `feature/scanner/**`, `feature/packing/**`, `feature/wardrobe/**`):
   - Upgrade `StoreScannerSimulator` / `StoreScannerScreen` into blunt **BUY / SLEEP ON IT / SKIP** critic showing owned near-duplicates (`> 0.85` side-by-side with `totalWears`), `> 60%` single-point dependency flag, price/wear math + dry-clean OCR risk.
   - Add Itinerary Capsule & single-point rain failure audit in `PackingScreen`, 3-day `0`-wear gem challenge in `WardrobeGridScreen`, and deduplicated multi-photo Swipe-to-Approve import deck in `AddGarmentScreen`.
   - Update/add ViewModel, Worker, and UI tests.

Land/merge all Wave 2 branches into coordinator and kill Wave 2 workers.

### Wave 3: Share-Sheet Entry & Jetpack `AppFunctions` (`app-wave-c`, `workspace:"share"` or Coordinator)
- Scope: ONLY `app/**`
- Update `AndroidManifest.xml` for `ACTION_SEND` / `ACTION_SEND_MULTIPLE` (`image/*`), `BIND_APP_FUNCTION_SERVICE`, and `@xml/app_metadata`.
- Implement `@AndroidEntryPoint @AppFunctionServiceEntryPoint abstract class FitFolioAppFunctionService : AppFunctionService()` in `app/**` cleanly delegating read/plan queries to `AtelierAgent`; wire Share-Sheet URI handoff into Batch Importer and Long-Press Capture inline command strip into `AtelierAgent`.
- Update navigation/manifest/AppFunction unit tests.

### Wave 4: Independent Gravitas Verifier (`verifier`, `workspace:"inherit"`, read-only)
Spawn `verifier` to run post-merge verification:
- .\gradlew.bat :core:model:test :core:scoring:test testDebugUnitTest lintDebug assembleDebug --console=plain
- Verify v5->v6 Room migration tests, v1-v5 ZIP backup restore tests, deterministic fallback when Edge VLM is absent, `0` lint errors, and clean `assembleDebug`. End strictly with `VERDICT: PASS` or `VERDICT: FAIL -- [reason]`.

## 3. Output Format (Required)
- ## What Changed
- ## Evidence (Room v6 migration + backup tests, full suite counts before/after, lint, `assembleDebug`)
- ## Why
- ## Unverified (live `FunctionGemma-270M` / `Gemma 4 E2B` multi-turn device latency, live Pixel/Gemini OS `AppFunctions` handshake, OEM Share-Sheet handoffs)
- VERDICT: PASS / FAIL
```

---

## Prompt 4 — Wave D: APK Slimming (`178.26 MiB` -> `< 65 MiB`) & License-Verified Async `Mobile-VTON`

Paste everything inside the code block into a new Antigravity chat **only after Waves A–C are merged green AND the two upstream hosting/licensing prerequisites below are satisfied**:

```text
/swarm Use the gravitas skill (C:\Users\pri27\.agents\skills\gravitas\SKILL.md) with profile=deep/team to implement Wave D strictly according to Part 4 (Section 8) of C:\Users\pri27\.gemini\antigravity\brain\c423c2dc-e9c7-4723-ba76-ecd9768d0084\deep_research_improvements_2026.md.

## 1. Gravitas Protocol, Pre-Flight Stop-Gates & Task Contract (Coordinator First)
Before spawning any editing worker:
1. Read C:\Users\pri27\.agents\skills\gravitas\SKILL.md, references/task-contract.md, references/delegation.md, and references/verification.md.
2. Read Part 4.8 of C:\Users\pri27\.gemini\antigravity\brain\c423c2dc-e9c7-4723-ba76-ecd9768d0084\deep_research_improvements_2026.md, `core/ml/models/ModelCatalog.kt`, `ModelManager.kt`, `app/build.gradle.kts`, and inspect `app/src/main/assets/models/`.
3. Emit Gravitas Policy Record (`planning: "deep"`, `context_depth: "dependency"`, `verification_depth: "full"`, `delegation: "team"`, `reason_codes: ["release-packaging", "model-hosting-gate", "license-gate"]`) and verify pre-flight gates:
   - GATE 1 (HOSTED ONNX SHA-256 CHECK): Verify `ModelCatalog.kt` `downloadUrl`s for `segformer_b3_fashion_int8.onnx` (`85.96 MiB`) and `yolov8s_seg_fashionpedia_sel_int8.onnx` (`19.58 MiB`) point to downloadable exported `.onnx` assets matching their SHA-256 constants (OR move into Play Asset Delivery `install-time`/`on-demand` asset packs). **IF NOT HOSTED YET, DO NOT DELETE `app/src/main/assets/models/` — pause cleanly and report Gate 1 blocked.**
   - GATE 2 (COMMERCIAL LICENSE CHECK FOR `Mobile-VTON`): Upstream `tmllab/2026_CVPR_Mobile-VTON` weights are **`CC BY-NC-SA 4.0`** (Non-Commercial + ShareAlike). Enable/ship `Mobile-VTON` ONLY if building a verified non-commercial/personal target OR pointing to permissively licensed replacement checkpoints.
4. Enforce Task Contract invariants:
   - ARM64 release APK (`.\gradlew.bat :app:assembleRelease`) MUST shrink below `65 MiB` (verified exact disk byte measurement before vs after) without breaking clean outfit splitting (`buildWifiModelKinds()` + Wi-Fi/on-demand download flow).
   - `Mobile-VTON` (`~415M` INT8) MUST be hardware-gated (`>= 12 GB RAM` + NPU delegate), run asynchronously inside `WorkManager` (`~80s` render budget) with Live Update progress (`Notification.ProgressStyle` / pre-36 fallback), and never block the main feed or UI thread.

## 2. Swarm Topology & Disjoint Write Scopes
Set swarm title: "FitFolio Wave D — Slim APK & Flagship VTON"

### Wave 1: Model Delivery & Background VTON Worker (`workspace:"share"` — disjoint scopes)
1. Worker `ml-slim-vton` (allowed_write_scope: `core/ml/**`, `core/model/**`):
   - Wire verified hosted `.onnx` splitter URLs into `ModelCatalog.kt` + `ModelManager.kt` (`buildWifiModelKinds()`), and cleanly guard Play Asset Delivery / on-demand model status states.
   - Add hardware capability probe (`>= 12 GB RAM` + NPU) and async `MobileVtonWorker` + inference wrapper (`1024x768`) publishing Live Update progress and writing try-on previews safely into app-private storage (`CutoutPathValidator`-contained). Add worker/catalog unit tests.
2. Worker `feature-vton-preview` (allowed_write_scope: `feature/morningfeed/**`, `feature/wardrobe/**`):
   - Expose quiet optional `"Try-On Preview"` action on eligible devices only (zero pill/sparkle slop), rendering async progress & saved preview image cleanly on `#EFEAE2` canvas with fallback guidance when offline/ineligible.
3. Worker `app-packaging` (allowed_write_scope: `app/**`, optional PAD module if configured):
   - Only after Gate 1 passes, strip bundled `segformer_b3_fashion_int8.onnx` & `yolov8s_seg_fashionpedia_sel_int8.onnx` from `app/src/main/assets/models/` (or wire PAD asset packs), configure ABI splits/ProGuard cleanly, and keep release signing config untouched.

Land/merge Wave 1 into coordinator and kill Wave 1 workers.

### Wave 2: Independent Gravitas Verifier (`verifier`, `workspace:"inherit"`, read-only)
Spawn `verifier` to run full verification & byte measurement:
- .\gradlew.bat :core:model:test :core:scoring:test testDebugUnitTest lintDebug assembleDebug :app:assembleRelease --console=plain
- Print exact byte size of generated `app/build/outputs/apk/release/*.apk` (and confirm `< 65 MiB` target if Gate 1 stripped `assets/models/`).
- End strictly with `VERDICT: PASS` or `VERDICT: FAIL -- [reason]`.

## 3. Output Format (Required)
- ## What Changed
- ## Evidence (before/after ARM64 APK byte size, test totals, lint, `assembleRelease`)
- ## Why
- ## Unverified (live ~80s Snapdragon/Tensor NPU Mobile-VTON latency & Play Asset Delivery console bundle install check)
- VERDICT: PASS / FAIL
```
